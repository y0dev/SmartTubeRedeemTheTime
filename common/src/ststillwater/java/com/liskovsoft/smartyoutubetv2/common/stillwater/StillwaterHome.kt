package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.os.SystemClock
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.reactivex.Observable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Home without the YouTube feed: unfinished videos, the approved channels and their latest videos.
 *
 * NOTE: The RSS feeds of YouTube contain the exact dates but most requests to them fail, so the channel pages are used.
 */
object StillwaterHome {
    private const val TAG = "StillwaterHome"
    private const val MAX_CHANNELS = 30
    private const val MAX_VIDEOS = 40
    /** The subscriptions already contain the latest videos of most channels */
    private const val MAX_CHANNELS_SIGNED = 12
    private const val MAX_UNFINISHED = 30
    private const val MAX_REQUESTS = 4
    private val HANDLE_PREFIX = Regex("^@\\S+ • ")
    private val CACHE_TIME_MS = TimeUnit.MINUTES.toMillis(10)

    private val UNFINISHED_PERCENT = 2L..95L

    private class Latest(val timeMs: Long, val items: List<MediaItem>)

    private val cache = ConcurrentHashMap<String, Latest>()

    fun observe(): Observable<List<MediaGroup>> = Observable.defer {
        val policy = policy()
        val channels = channels(policy)

        loadSubscriptions().flatMap { feed ->
            val subscribed = feed.mapNotNull { item -> findChannel(item, channels)?.let { it to toVideo(item, it) } }
            val others = channels - subscribed.mapTo(HashSet()) { it.first }

            Observable.fromIterable(others.take(if (subscribed.isEmpty()) MAX_CHANNELS else MAX_CHANNELS_SIGNED))
                .concatMapEager({ channel -> loadLatest(channel).map { items -> items.map { toVideo(it, channel) } } }, MAX_REQUESTS, 1)
                .toList()
                .toObservable()
                .map { pages -> createRows(filterVideos(subscribed.map { it.second }, policy), pages.map { filterVideos(it, policy) }, channels) }
        }
    }

    fun observeChannels(): Observable<List<MediaGroup>> = Observable.fromCallable {
        listOf(Row(R.string.stillwater_my_channels, channels(policy()).map { toMediaItem(it) }))
    }

    fun observeUnfinished(): Observable<List<MediaGroup>> = Observable.fromCallable { listOf(Row(R.string.stillwater_row_continue, unfinished())) }

    fun hasUnfinished(): Boolean = unfinished().isNotEmpty()

    /** Changes when a video is watched or marked as finished. Lets to find out that the rows are old. */
    @JvmStatic
    fun getUnfinishedId(): String = unfinished().joinToString { it.videoId + it.badgeText }

    private fun policy(): SocialFirewallPolicy = Stillwater.firewall?.getCurrentPolicy() ?: SocialFirewallPolicy()

    private fun channels(policy: SocialFirewallPolicy): List<Channel> =
        policy.activeChannels.sortedBy { it.name?.lowercase() ?: it.id }

    /**
     * From the playback positions that are saved on this device. Works without an account.
     */
    private fun unfinished(): List<MediaItem> {
        val firewall = Stillwater.firewall ?: return emptyList()

        if (!firewall.isPolicyAvailable() || !policy().continueWatchingEnabled) {
            return emptyList()
        }

        val states = VideoStateService.instance(GlobalPreferences.context())?.states?.toList().orEmpty()

        return states.asReversed()
            .filter { state -> !state.video.isLive && state.durationMs > 0 && state.positionMs * 100 / state.durationMs in UNFINISHED_PERCENT }
            // The channel could be blocked after the video was watched
            .filter { firewall.evaluateChannel(it.video.channelId).isAllowed }
            .take(MAX_UNFINISHED)
            .map { state ->
                val minutes = TimeUnit.MILLISECONDS.toMinutes(state.durationMs - state.positionMs).toInt().coerceAtLeast(1)
                SimpleMediaItem.from(state.video.copy().apply {
                    percentWatched = state.positionMs * 100f / state.durationMs
                    badge = GlobalPreferences.context()?.getString(R.string.stillwater_minutes_left, minutes)
                    cardImageUrl = cardImageUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                })
            }
    }

    private fun loadSubscriptions(): Observable<List<MediaItem>> {
        val service = YouTubeServiceManager.instance()

        if (!service.signInService.isSigned) {
            return Observable.just(emptyList())
        }

        return service.contentService.subscriptionsObserve
            .map { it.mediaItems.orEmpty().filterNotNull() }
            .onErrorReturn {
                Log.e(TAG, "Can't load the subscriptions: %s", it)
                emptyList()
            }
    }

    private fun findChannel(item: MediaItem, channels: List<Channel>): Channel? {
        val id = Channel.normalizeId(item.channelId)
        val name = if (id == null) Video.from(item).getAuthor() else null
        return channels.firstOrNull { if (id != null) it.id == id else Channel.isSameName(it.name, name) }
    }

    private fun loadLatest(channel: Channel): Observable<List<MediaItem>> {
        val cached = cache[channel.id]

        if (cached != null && SystemClock.elapsedRealtime() - cached.timeMs < CACHE_TIME_MS) {
            return Observable.just(cached.items)
        }

        return YouTubeServiceManager.instance().contentService.getGroupObserve(toMediaItem(channel))
            .map { it.mediaItems.orEmpty().filterNotNull() }
            .doOnNext { if (it.isNotEmpty()) cache[channel.id] = Latest(SystemClock.elapsedRealtime(), it) }
            .onErrorReturn {
                Log.e(TAG, "Can't load the videos of a channel: %s", it)
                cached?.items.orEmpty()
            }
    }

    private class ChannelVideo(val item: MediaItem, val isShorts: Boolean, val channel: Channel)

    private fun toVideo(item: MediaItem, channel: Channel) = ChannelVideo(
        SimpleMediaItem.from(Video.from(item).apply {
            channelId = item.channelId ?: channel.id
            author = channel.name ?: item.author
            secondTitle = createSubtitle(channel, item.secondTitle)
        }), item.isShorts, channel
    )

    private fun filterVideos(videos: List<ChannelVideo>, policy: SocialFirewallPolicy): List<MediaItem> =
        videos.filter { it.item.videoId != null && !it.item.isUpcoming && (!it.isShorts || policy.shortsEnabled && !it.channel.shortsBlocked) }
            .map { it.item }

    /** YouTube repeats the name of the channel on some pages only, and sometimes with its handle */
    internal fun createSubtitle(channel: Channel, original: CharSequence?): CharSequence? {
        val text = original?.replace(HANDLE_PREFIX, "").orEmpty()
        val name = channel.name

        return if (name == null || text.startsWith(name)) text else YouTubeHelper.createInfo(name, text)
    }

    /**
     * The videos of a channel are sorted, but only have a rough age. So the newest ones of all channels come first, then the second ones.
     */
    private fun createRows(subscribed: List<MediaItem>, videos: List<List<MediaItem>>, channels: List<Channel>): List<MediaGroup> {
        val longest = videos.maxOfOrNull { it.size } ?: 0
        val others = (0 until longest).flatMap { index -> videos.mapNotNull { it.getOrNull(index) } }
        // The subscriptions are sorted by date
        val latest = (subscribed + others).distinctBy { it.videoId }.take(MAX_VIDEOS)

        // NOTE: The list is changed by the presenter
        return mutableListOf<MediaGroup>(
            Row(R.string.stillwater_row_continue, unfinished()),
            Row(R.string.stillwater_row_recent, latest),
            Row(R.string.stillwater_row_channels, channels.map { toMediaItem(it) })
        ).apply { removeAll { it.isEmpty } }
    }

    internal fun toMediaItem(channel: Channel): MediaItem = SimpleMediaItem.from(Video().apply {
        title = channel.name ?: channel.id
        channelId = channel.id
        cardImageUrl = channel.imageUrl
        itemType = MediaItem.TYPE_CHANNEL
    })

    internal class Row(private val name: String?, private val items: List<MediaItem>) : MediaGroup {
        constructor(titleResId: Int, items: List<MediaItem>) : this(GlobalPreferences.context()?.getString(titleResId), items)

        override fun getType(): Int = MediaGroup.TYPE_HOME
        override fun getMediaItems(): List<MediaItem> = items
        override fun getTitle(): String? = name
        override fun getChannelId(): String? = null
        override fun getParams(): String? = null
        override fun getReloadPageKey(): String? = null
        override fun getNextPageKey(): String? = null
        override fun getChannelUrl(): String? = null
        override fun isEmpty(): Boolean = items.isEmpty()
    }
}
