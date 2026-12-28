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
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.reactivex.Observable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Home without the YouTube feed: the latest videos of the approved channels, then the channels.
 *
 * NOTE: The RSS feeds of YouTube contain the exact dates but most requests to them fail, so the channel pages are used.
 */
internal object StillwaterHome {
    private const val TAG = "StillwaterHome"
    private const val MAX_CHANNELS = 30
    private const val MAX_VIDEOS = 40
    private const val MAX_REQUESTS = 4
    private val HANDLE_PREFIX = Regex("^@\\S+ • ")
    private val CACHE_TIME_MS = TimeUnit.MINUTES.toMillis(10)

    private class Latest(val timeMs: Long, val items: List<MediaItem>)

    private val cache = ConcurrentHashMap<String, Latest>()

    fun observe(): Observable<List<MediaGroup>> = Observable.defer {
        val policy = Stillwater.firewall?.getCurrentPolicy() ?: SocialFirewallPolicy()
        val channels = (policy.approvedChannels - policy.blockedChannels).sortedBy { it.name?.lowercase() ?: it.id }

        Observable.fromIterable(channels.take(MAX_CHANNELS))
            .concatMapEager({ channel -> loadLatest(channel).map { toVideos(it, channel, policy) } }, MAX_REQUESTS, 1)
            .toList()
            .toObservable()
            .map { createRows(it, channels) }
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

    private fun toVideos(items: List<MediaItem>, channel: Channel, policy: SocialFirewallPolicy): List<MediaItem> =
        items.filter { it.videoId != null && !it.isUpcoming && (policy.shortsEnabled && !channel.shortsBlocked || !it.isShorts) }
            .map { item ->
                SimpleMediaItem.from(Video.from(item).apply {
                    channelId = item.channelId ?: channel.id
                    author = item.author ?: channel.name
                    secondTitle = createSubtitle(channel, item.secondTitle)
                })
            }

    /** YouTube repeats the name of the channel on some pages only, and sometimes with its handle */
    private fun createSubtitle(channel: Channel, original: CharSequence?): CharSequence? {
        val text = original?.replace(HANDLE_PREFIX, "").orEmpty()
        val name = channel.name

        return if (name == null || text.startsWith(name)) text else YouTubeHelper.createInfo(name, text)
    }

    /**
     * The videos of a channel are sorted, but only have a rough age. So the newest ones of all channels come first, then the second ones.
     */
    private fun createRows(videos: List<List<MediaItem>>, channels: List<Channel>): List<MediaGroup> {
        val longest = videos.maxOfOrNull { it.size } ?: 0
        val latest = (0 until longest).flatMap { index -> videos.mapNotNull { it.getOrNull(index) } }.take(MAX_VIDEOS)

        // NOTE: The list is changed by the presenter
        return mutableListOf<MediaGroup>().apply {
            if (latest.isNotEmpty()) {
                add(Row(R.string.stillwater_row_recent, latest))
            }

            add(Row(R.string.stillwater_row_channels, channels.map { toMediaItem(it) }))
        }
    }

    private fun toMediaItem(channel: Channel): MediaItem = SimpleMediaItem.from(Video().apply {
        title = channel.name ?: channel.id
        channelId = channel.id
        cardImageUrl = channel.imageUrl
        itemType = MediaItem.TYPE_CHANNEL
    })

    private class Row(private val titleResId: Int, private val items: List<MediaItem>) : MediaGroup {
        override fun getType(): Int = MediaGroup.TYPE_HOME
        override fun getMediaItems(): List<MediaItem> = items
        override fun getTitle(): String? = GlobalPreferences.context()?.getString(titleResId)
        override fun getChannelId(): String? = null
        override fun getParams(): String? = null
        override fun getReloadPageKey(): String? = null
        override fun getNextPageKey(): String? = null
        override fun getChannelUrl(): String? = null
        override fun isEmpty(): Boolean = items.isEmpty()
    }
}
