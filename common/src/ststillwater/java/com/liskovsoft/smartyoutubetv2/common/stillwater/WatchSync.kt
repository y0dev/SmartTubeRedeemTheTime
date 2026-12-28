package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import android.os.SystemClock
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.sharedutils.helpers.Helpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.SocialFirewall
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelIndex
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.Surface
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.schedulers.Schedulers
import kotlin.math.abs
import java.util.concurrent.TimeUnit

/**
 * Brings the playback positions of the other devices with the same account to this one.
 *
 * Every device already sends its positions to the YouTube history. The history doesn't tell when a position was changed,
 * so the last seen ones are remembered: one that has changed since then comes from another device, or was sent by this one.
 */
internal object WatchSync {
    private const val TAG = "WatchSync"
    private const val PREFS = "stillwater_watch_sync"
    private const val KEY_SEEN = "seen"
    private const val TOLERANCE_PERCENT = 2
    private const val FINISHED_PERCENT = 95
    private const val MAX_WAIT_SEC = 6L
    private val INTERVAL_MS = TimeUnit.MINUTES.toMillis(1)
    /** The history needs some time to show a position that was just sent */
    private val SENDING_MS = TimeUnit.MINUTES.toMillis(2)

    /** A position on this device. No age if it was saved before the start of the app. */
    internal class Local(val percent: Int, val ageMs: Long?)

    private class Position(val item: MediaItem, val video: Video, val percent: Int)

    /** Called on the main thread after every sync */
    var listener: Runnable? = null

    private var running: Observable<Boolean>? = null
    private var syncedMs = 0L

    /** The newest first */
    @Volatile
    private var history: List<String> = emptyList()
    @Volatile
    private var historyTimeMs = 0L

    /** Doesn't wait too long, and never fails. The sync goes on after that. */
    fun await(): Observable<Boolean> = start().timeout(MAX_WAIT_SEC, TimeUnit.SECONDS, Observable.just(false))

    @Synchronized
    fun start(): Observable<Boolean> {
        running?.let { return it }

        VideoStateService.instance(GlobalPreferences.context())?.states?.let(::dropOutdated)

        val service = YouTubeServiceManager.instance()

        if (syncedMs != 0L && SystemClock.elapsedRealtime() - syncedMs < INTERVAL_MS || !isEnabled() || !service.signInService.isSigned) {
            return Observable.just(false)
        }

        val sync = service.contentService.historyObserve
            .observeOn(Schedulers.io())
            .map { group -> group.mediaItems.orEmpty().filterNotNull().mapNotNull(::toPosition).distinctBy { it.video.videoId } }
            .observeOn(AndroidSchedulers.mainThread()) // same as the player
            .map { apply(it) }
            .onErrorReturn {
                Log.e(TAG, "Can't load the history: %s", it)
                false
            }
            .first(false)
            .toObservable()
            .doOnNext { onFinish() }
            .cache()

        running = sync
        sync.subscribe({ listener?.run() }, { Log.e(TAG, "Sync error: %s", it) })
        return sync
    }

    @Synchronized
    private fun onFinish() {
        running = null
        syncedMs = SystemClock.elapsedRealtime()
    }

    private fun isEnabled(): Boolean =
        Stillwater.firewall?.let { it.isPolicyAvailable() && it.getCurrentPolicy().continueWatchingEnabled } == true

    private fun toPosition(item: MediaItem): Position? =
        if (item.videoId == null || item.percentWatched <= 0 || item.isLive || item.isUpcoming || item.isShorts) null
        else Position(item, Video.from(item), getPercent(item))

    /** The percents of YouTube are for the progress bar. They never go below 10. */
    private fun getPercent(item: MediaItem): Int {
        val startMs = TimeUnit.SECONDS.toMillis(item.startTimeSeconds.toLong())
        return if (startMs in 1 until item.durationMs) (startMs * 100 / item.durationMs).toInt().coerceAtLeast(1) else item.percentWatched
    }

    /**
     * A video is saved twice if it's opened from Continue watching: with the badge "5 min left" it looks like a mix, which is never
     * equal to a regular video. The player would use the older position.
     *
     * @param states the newest last
     */
    internal fun dropOutdated(states: MutableList<State>) {
        val ids = HashSet<String?>()
        val outdated = states.toList().asReversed().filterNot { ids.add(it.video.videoId) }

        if (outdated.isNotEmpty()) {
            Helpers.removeIf(states) { state -> outdated.any { it === state } }
        }
    }

    private fun apply(positions: List<Position>): Boolean {
        val context = GlobalPreferences.context() ?: return false
        val service = VideoStateService.instance(context) ?: return false
        val firewall = Stillwater.firewall ?: return false
        val channels = ChannelIndex(firewall.getCurrentPolicy().activeChannels)
        val seen = readSeen(context)
        val newSeen = LinkedHashMap<String, Int>()
        var isChanged = false

        // The last saved one is the newest
        for (position in positions.asReversed()) {
            val id = position.video.videoId
            val state = service.getByVideoId(id)
            val local = state?.takeIf { it.durationMs > 0 }?.let { toLocal(it, service.sessionStartTimeMs) }

            if (isSending(local)) {
                seen[id]?.let { newSeen[id] = it }
                continue
            }

            newSeen[id] = position.percent
            state?.video?.let { addTitle(it, position.video) }

            if (isNewer(position.percent, local, seen[id])) {
                val newState = createState(position, state, firewall, channels) ?: continue
                service.save(newState)
                isChanged = true
            }
        }

        writeSeen(context, newSeen)
        history = positions.map { it.video.videoId }
        historyTimeMs = System.currentTimeMillis()
        Log.d(TAG, "Synced. Videos: %s, changed: %s", positions.size, isChanged)
        return isChanged
    }

    /** It isn't saved if the video was opened with a link */
    private fun addTitle(video: Video, source: Video) {
        if (video.title.isNullOrEmpty()) {
            video.title = source.title
            video.secondTitle = video.secondTitle ?: source.secondTitle
            video.cardImageUrl = video.cardImageUrl ?: source.cardImageUrl
        }
    }

    private fun toLocal(state: State, sessionStartMs: Long) = Local(
        (state.positionMs * 100 / state.durationMs).toInt(),
        if (state.timestamp > sessionStartMs) System.currentTimeMillis() - state.timestamp else null
    )

    private fun isSending(local: Local?): Boolean = local?.ageMs != null && local.ageMs < SENDING_MS

    /**
     * Whether the position of the history should replace the one of this device
     *
     * @param seen the previous position of the history, if any
     */
    internal fun isNewer(percent: Int, local: Local?, seen: Int?): Boolean = when {
        local == null -> percent < FINISHED_PERCENT
        isSending(local) || abs(percent - local.percent) <= TOLERANCE_PERCENT -> false
        percent >= FINISHED_PERCENT && local.percent >= FINISHED_PERCENT -> false
        // Unknown. The history also contains what this device has sent before its last start.
        seen == null -> local.ageMs == null
        else -> percent != seen
    }

    private fun createState(position: Position, old: State?, firewall: SocialFirewall, channels: ChannelIndex): State? {
        val video = old?.video?.copy() ?: position.video.apply { channelId = findChannelId(this, firewall, channels) ?: return null }
        val startMs = TimeUnit.SECONDS.toMillis(position.item.startTimeSeconds.toLong())
        val durationMs = listOf(old?.durationMs ?: 0, position.item.durationMs, startMs * 100 / position.percent).firstOrNull { it > 0 } ?: return null
        val positionMs = when {
            position.percent >= FINISHED_PERCENT -> durationMs
            startMs in 1 until durationMs -> startMs
            else -> durationMs * position.percent / 100
        }

        // Otherwise, the player would prefer it to the later positions of this device
        video.startTimeSeconds = 0
        video.percentWatched = positionMs * 100f / durationMs

        return State(video, positionMs, durationMs, old?.speed ?: 1.0f)
    }

    /**
     * The history may have only the name, several names, or the second channel of an artist.
     * It's enough to list the video. The real channel is checked before the playback.
     */
    internal fun findChannelId(video: Video, firewall: SocialFirewall, channels: ChannelIndex): String? {
        val id = Channel.normalizeId(video.channelId)
        val decision = id?.let(firewall::evaluateChannel)

        if (decision?.isAllowed == true) {
            return id
        }

        val name = video.getAuthor()

        if (name == null || decision?.reason == Reason.CHANNEL_BLOCKED ||
                firewall.evaluateContent(ContentMetadata(videoId = video.videoId, channelName = name), Surface.LIBRARY).isBlocked) {
            return null
        }

        // The owner comes first
        return (listOf(name) + SEPARATORS.map { name.substringBefore(it) }).firstNotNullOfOrNull { channels.find(null, it) }?.id
    }

    private val SEPARATORS = listOf(" and ", ", ", " & ")

    /** The order of the account, the newest first */
    fun <T> sort(items: List<T>, getId: (T) -> String?, getTimeMs: (T) -> Long): List<T> {
        val timeMs = historyTimeMs
        return if (timeMs == 0L) items else sort(items, history, getId) { getTimeMs(it) > timeMs }
    }

    /**
     * What isn't in the history stays next to its neighbour
     *
     * @param isLater watched here after the history was loaded
     */
    internal fun <T> sort(items: List<T>, history: List<String>, getId: (T) -> String?, isLater: (T) -> Boolean): List<T> {
        val (later, others) = items.partition(isLater)
        val order = history.withIndex().associate { it.value to it.index }
        val groups = ArrayList<Pair<Int, MutableList<T>>>().apply { add(-1 to ArrayList()) }

        for (item in others) {
            val index = order[getId(item)]
            if (index != null) groups.add(index to mutableListOf(item)) else groups.last().second.add(item)
        }

        return later + groups.sortedBy { it.first }.flatMap { it.second }
    }

    private fun readSeen(context: Context): Map<String, Int> = prefs(context).getString(KEY_SEEN, null).orEmpty().split(',')
        .mapNotNull { entry -> entry.substringAfter(':', "").toIntOrNull()?.let { entry.substringBefore(':') to it } }
        .toMap()

    private fun writeSeen(context: Context, seen: Map<String, Int>) =
        prefs(context).edit().putString(KEY_SEEN, seen.entries.joinToString(",") { it.key + ":" + it.value }).apply()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
