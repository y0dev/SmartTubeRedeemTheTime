package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.os.SystemClock
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper
import com.liskovsoft.mediaserviceinterfaces.ContentService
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
import io.github.y0dev.socialfirewall.model.ChannelContent
import io.github.y0dev.socialfirewall.model.ChannelIndex
import io.github.y0dev.socialfirewall.model.HomeList
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.schedulers.Schedulers
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Home without the YouTube feed: unfinished videos, the latest ones of the approved channels, and the lists of the parent.
 * The channels are in the library.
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
    private val VIEWS = Regex("(?<![\\w.,])(\\d[\\d.,]*)[\\s\\u00A0]*(?:([KMB])(?!\\w))?(?:[\\s\\u00A0]*(views?))?(?!\\w)")
    private val HANDLE_PREFIX = Regex("^@\\S+ • ")
    private val CACHE_TIME_MS = TimeUnit.MINUTES.toMillis(10)

    private val UNFINISHED_PERCENT = 2L..95L

    private class Latest(val timeMs: Long, val items: List<MediaItem>)

    private val cache = ConcurrentHashMap<String, Latest>()

    @Volatile
    private var shownUnfinishedId: String? = null

    /** Every row comes as soon as it's ready, in the order of the page */
    fun observe(): Observable<List<MediaGroup>> = Observable.defer {
        val policy = policy()
        val rows = listOf(
            observeUnfinishedRow(),
            observeRecent(policy).map { Row(R.string.stillwater_row_recent, it) },
            observeList(HomeList.MUSIC, policy).map { Row(R.string.stillwater_music, it) },
            observeList(HomeList.FAMILY, policy).map { Row(R.string.stillwater_family, it) }
        )

        Observable.concatEager(rows, rows.size, 1)
            .filter { !it.isEmpty }
            // NOTE: The list is changed by the presenter
            .map<List<MediaGroup>> { mutableListOf(it) }
            .observeOn(AndroidSchedulers.mainThread())
    }

    private fun observeRecent(policy: SocialFirewallPolicy): Observable<List<MediaItem>> {
        val channels = channels(policy)
        val index = ChannelIndex(channels)

        return loadSubscriptions().observeOn(Schedulers.io()).flatMap { feed ->
            val subscribed = feed.mapNotNull { item -> findChannel(item, index)?.let { it to toVideo(item, it) } }
            // Sorted by date
            val videos = filterVideos(subscribed.map { it.second }, policy)

            if (videos.size >= MAX_VIDEOS) {
                return@flatMap Observable.just(videos.take(MAX_VIDEOS)) // the other channels wouldn't fit
            }

            val others = channels - subscribed.mapTo(HashSet()) { it.first }

            load(others.take(if (subscribed.isEmpty()) MAX_CHANNELS else MAX_CHANNELS_SIGNED)) { channel ->
                loadLatest(channel).map { items -> filterVideos(items.map { toVideo(it, channel) }, policy) }
            }.map { pages -> (videos + interleave(pages)).distinctBy { it.videoId }.take(MAX_VIDEOS) }
        }
    }

    /** The channels that the parent has picked for a row */
    private fun observeList(list: HomeList, policy: SocialFirewallPolicy): Observable<List<MediaItem>> {
        val active = policy.activeChannels
        val channels = policy.homeLists[list].orEmpty().filterKeys { it in active }

        return load(channels.keys.toList()) { channel ->
            when (channels[channel]) {
                ChannelContent.PLAYLISTS -> loadPage(channel).map { toPlaylists(it, channel) }
                ChannelContent.POPULAR -> loadPage(channel).map { items ->
                    val own = items.filter { it.videoId != null && belongsTo(it, channel) }.distinctBy { it.videoId }
                    filterVideos(sortByViews(own).map { toVideo(it, channel) }, policy)
                }
                else -> loadLatest(channel).map { items -> filterVideos(items.map { toVideo(it, channel) }, policy) }
            }
        }.map { pages -> interleave(pages).distinctBy { it.videoId ?: it.channelId ?: it.playlistId }.take(MAX_VIDEOS) }
    }

    /** In the order of the channels */
    private fun load(channels: List<Channel>, load: (Channel) -> Observable<List<MediaItem>>): Observable<List<List<MediaItem>>> =
        Observable.fromIterable(channels)
            .concatMapEager({ load(it) }, MAX_REQUESTS, 1)
            .toList()
            .toObservable()

    private fun toPlaylists(items: List<MediaItem>, channel: Channel): List<MediaItem> = items
        .filter { it.videoId == null && it.type == MediaItem.TYPE_PLAYLIST && (it.channelId != null || it.playlistId != null) }
        .map { item ->
            SimpleMediaItem.from(Video.from(item).apply {
                author = channel.name ?: item.author
                secondTitle = createSubtitle(channel, item.secondTitle)
            })
        }

    /** Not every channel has a list of popular videos. In other languages the order stays the same. */
    private fun sortByViews(items: List<MediaItem>): List<MediaItem> = items.sortedByDescending { parseViews(it.secondTitle) ?: 0 }

    /** E.g. "1.2M views • 1 year ago" or "475K  3h ago" */
    internal fun parseViews(text: CharSequence?): Long? {
        val (number, unit, word) = VIEWS.find(text ?: return null)?.destructured ?: return null
        val value = number.replace(",", "").toDoubleOrNull()?.takeIf { unit.isNotEmpty() || word.isNotEmpty() } ?: return null
        return (value * when (unit) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> 1.0 }).toLong()
    }

    fun observeChannels(): Observable<List<MediaGroup>> = Observable.fromCallable {
        val favorites = MyChannels.favorites()
        listOf(Row(R.string.stillwater_my_channels, MyChannels.load(policy()).map { toMediaItem(it, it.id in favorites) }))
    }

    fun observeUnfinished(): Observable<List<MediaGroup>> = observeUnfinishedRow()
        .map<List<MediaGroup>> { listOf(it) }
        .observeOn(AndroidSchedulers.mainThread())

    /** Contains the videos that were started on the other devices of the account */
    private fun observeUnfinishedRow(): Observable<Row> = Observable.defer {
        shownUnfinishedId = null
        WatchSync.await().observeOn(Schedulers.io()).map {
            val items = unfinished()
            shownUnfinishedId = getUnfinishedId(items)
            Row(R.string.stillwater_row_continue, items)
        }
    }

    /** @param listener called on the main thread when the positions of the other devices are here */
    @JvmStatic
    fun setSyncListener(listener: Runnable?) {
        WatchSync.listener = listener
        if (listener != null) {
            WatchSync.start()
        }
    }

    fun hasUnfinished(): Boolean = unfinished().isNotEmpty()

    /** A video was watched or marked as finished, here or on another device. False while the row is loading. */
    @JvmStatic
    fun isUnfinishedOutdated(): Boolean = shownUnfinishedId.let { it != null && it != getUnfinishedId(unfinished()) }

    private fun getUnfinishedId(items: List<MediaItem>): String = items.joinToString { it.videoId + it.badgeText }

    private fun policy(): SocialFirewallPolicy = Stillwater.firewall?.getCurrentPolicy() ?: SocialFirewallPolicy()

    private fun channels(policy: SocialFirewallPolicy): List<Channel> =
        policy.activeChannels.sortedBy { it.name?.lowercase() ?: it.id }

    /**
     * From the playback positions that are saved on this device, see [WatchSync]. Works without an account.
     */
    private fun unfinished(): List<MediaItem> {
        val firewall = Stillwater.firewall ?: return emptyList()

        if (!firewall.isPolicyAvailable() || !policy().continueWatchingEnabled) {
            return emptyList()
        }

        val states = VideoStateService.instance(GlobalPreferences.context())?.states?.toList().orEmpty()

        return WatchSync.sort(states.asReversed().distinctBy { it.video.videoId }, { it.video.videoId }, { it.timestamp })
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

    private fun findChannel(item: MediaItem, channels: ChannelIndex): Channel? =
        if (Channel.normalizeId(item.channelId) != null) channels.find(item.channelId, null) else channels.find(null, Video.from(item).getAuthor())

    private fun loadLatest(channel: Channel) = loadCached(channel.id) {
        getGroupObserve(toMediaItem(channel)).map { it.mediaItems.orEmpty().filterNotNull() }
    }

    /** Everything on the page of the channel: videos, popular ones, playlists. Also contains the videos of others. */
    private fun loadPage(channel: Channel) = loadCached("page " + channel.id) {
        getChannelObserve(channel.id).toList().toObservable()
            .map { parts -> parts.flatten().filterNotNull().flatMap { it.mediaItems.orEmpty().filterNotNull() } }
    }

    private fun loadCached(key: String, load: ContentService.() -> Observable<List<MediaItem>>): Observable<List<MediaItem>> {
        val cached = cache[key]

        if (cached != null && SystemClock.elapsedRealtime() - cached.timeMs < CACHE_TIME_MS) {
            return Observable.just(cached.items)
        }

        return YouTubeServiceManager.instance().contentService.load()
            .doOnNext { if (it.isNotEmpty()) cache[key] = Latest(SystemClock.elapsedRealtime(), it) }
            .onErrorReturn {
                Log.e(TAG, "Can't load the videos of a channel: %s", it)
                cached?.items.orEmpty()
            }
            .observeOn(Schedulers.io()) // slow on a TV
    }

    /** Channels also feature the videos of others. The real channel is checked again before the playback. */
    internal fun belongsTo(item: MediaItem, channel: Channel): Boolean {
        val id = Channel.normalizeId(item.channelId)
        val author = item.author
        return if (id != null) id == channel.id else author == null || Channel.isSameName(author, channel.name)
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
     * The videos of a channel are sorted, but only have a rough age. So the first ones of all channels come first, then the second ones.
     */
    internal fun <T> interleave(lists: List<List<T>>): List<T> =
        (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { index -> lists.mapNotNull { it.getOrNull(index) } }

    internal fun toMediaItem(channel: Channel, isFavorite: Boolean = false): MediaItem = SimpleMediaItem.from(Video().apply {
        title = channel.name ?: channel.id
        channelId = channel.id
        cardImageUrl = channel.imageUrl
        itemType = MediaItem.TYPE_CHANNEL
        badge = if (isFavorite) MyChannels.STAR else null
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
