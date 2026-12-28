package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.os.SystemClock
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
 * The latest videos of the news stations that the parent has picked. Nothing else gets here, whatever its title says.
 */
internal object StillwaterNews {
    private const val TAG = "StillwaterNews"
    private const val MAX_REQUESTS = 4
    /** So that one busy station doesn't hide the others */
    private const val MAX_STATION_VIDEOS = 20
    private const val MAX_ROW_VIDEOS = 60
    private const val DAY_MIN = 24 * 60
    /** YouTube rounds down: "6 days ago" is up to a week */
    private const val WEEK_MIN = 7 * DAY_MIN
    private val CACHE_TIME_MS = TimeUnit.MINUTES.toMillis(10)
    // Both "3h ago" and "3 hours ago" are used by YouTube. NOTE: "3mo ago" is a month
    private val AGE = Regex("(\\d+)[\\s\\u00A0]*(s|sec|second|m|min|minute|h|hr|hour|d|day)s?[\\s\\u00A0]+ago\\b", RegexOption.IGNORE_CASE)

    /**
     * Offered to the parent. None of them is on until the parent picks it.
     */
    val NATIONAL = listOf(
        Channel("UCBi2mrWuNuyYy4gbM6fU18Q", "ABC News"),
        Channel("UC52X5wxOL_s5yw0dQk7NtgA", "Associated Press"),
        Channel("UC16niRr50-MSBwiO3YDb3RA", "BBC News"),
        Channel("UC8p1vwvWtl6T73JiExfWs1g", "CBS News"),
        Channel("UCupvZG-5ko_eiXAupbDfxWw", "CNN"),
        Channel("UCb--64Gl51jIEVE-GLDAVTg", "C-SPAN"),
        Channel("UCXIJgqnII2ZOINSWNOGFThA", "Fox News"),
        Channel("UCeY0bbntWzzVIaj2z3QigXg", "NBC News"),
        Channel("UCCjG8NtOig0USdrT5D1FpxQ", "NewsNation"),
        Channel("UCJnS2EsPfv46u1JR8cnD0NA", "NPR"),
        Channel("UC6ZFN9Tx6xh-skXCuRHCDpQ", "PBS NewsHour"),
        Channel("UChqUTb7kYRX8-EiaN3XFrSQ", "Reuters"),
        Channel("UCP6HGa63sBC7-KHtkme-p-g", "USA TODAY")
    )

    /** @param ageMin null if YouTube didn't tell it in a known form, e.g. in other languages */
    private class Story(val item: MediaItem, val ageMin: Int?)

    private class Latest(val timeMs: Long, val stories: List<Story>)

    private val cache = ConcurrentHashMap<String, Latest>()

    fun observe(): Observable<List<MediaGroup>> = Observable.defer {
        val policy = Stillwater.firewall?.getCurrentPolicy() ?: SocialFirewallPolicy()
        val stations = policy.activeNews.toList()

        Observable.fromIterable(stations)
            .flatMap({ station -> load(station).map { station.id to filter(it, policy) } }, MAX_REQUESTS)
            .toMap({ it.first }, { it.second })
            .toObservable()
            .map { stories ->
                fun of(channels: Set<Channel>) = channels.sortedBy { it.name }.mapNotNull { stories[it.id] }

                val local = createRows(of(policy.localNews), text(R.string.stillwater_news_local_today), text(R.string.stillwater_news_local_week), text(R.string.stillwater_news_local_latest))
                val cities = policy.cityNews.entries.sortedBy { it.key.lowercase() }.flatMap { (city, channels) ->
                    createRows(of(channels), text(R.string.stillwater_news_city_today, city), text(R.string.stillwater_news_city_week, city), text(R.string.stillwater_news_city_latest, city))
                }
                val national = createRows(of(policy.nationalNews), text(R.string.stillwater_news_national_today), text(R.string.stillwater_news_national_week), text(R.string.stillwater_news_national_latest))

                // NOTE: The list is changed by the presenter
                (local + cities + national).toMutableList()
            }
    }

    private fun text(resId: Int, vararg args: Any): String? = GlobalPreferences.context()?.getString(resId, *args)

    private fun createRows(stations: List<List<Story>>, today: String?, week: String?, latest: String?): List<MediaGroup> {
        fun row(title: String?, select: (List<Story>) -> List<Story>): MediaGroup = StillwaterHome.Row(
            title, stations.flatMap { select(it).take(MAX_STATION_VIDEOS) }.sortedBy { it.ageMin ?: 0 }.map { it.item }.take(MAX_ROW_VIDEOS)
        )

        return listOf(
            row(today) { stories -> stories.filter { it.ageMin != null && it.ageMin < DAY_MIN }.sortedBy { it.ageMin } },
            row(week) { stories -> stories.filter { it.ageMin != null && it.ageMin in DAY_MIN until WEEK_MIN }.sortedBy { it.ageMin } },
            row(latest) { stories -> if (stories.any { it.ageMin != null && !it.item.isLive }) emptyList() else stories.filter { it.ageMin == null } }
        ).filterNot { it.isEmpty }
    }

    private fun filter(stories: List<Story>, policy: SocialFirewallPolicy) = stories.filter { policy.shortsEnabled || !it.item.isShorts }

    private fun load(station: Channel): Observable<List<Story>> {
        val cached = cache[station.id]

        if (cached != null && SystemClock.elapsedRealtime() - cached.timeMs < CACHE_TIME_MS) {
            return Observable.just(cached.stories)
        }

        val service = YouTubeServiceManager.instance().contentService
        // The newest ones, usually of today only
        val uploads = service.getGroupObserve(StillwaterHome.toMediaItem(station)).take(1).map { it.mediaItems.orEmpty().filterNotNull() }
        // The picks of the station, go back further
        val page = service.getChannelObserve(station.id).take(1).map { groups -> groups.filterNotNull().flatMap { it.mediaItems.orEmpty().filterNotNull() } }

        return Observable.concatArrayEager(orEmpty(uploads), orEmpty(page))
            .toList()
            .toObservable()
            .map { lists -> toStories(lists.flatten(), station) }
            .doOnNext { if (it.isNotEmpty()) cache[station.id] = Latest(SystemClock.elapsedRealtime(), it) }
            .map { it.ifEmpty { cached?.stories.orEmpty() } }
    }

    private fun orEmpty(items: Observable<List<MediaItem>>): Observable<List<MediaItem>> = items.onErrorReturn {
        Log.e(TAG, "Can't load the videos of a station: %s", it)
        emptyList()
    }

    private fun toStories(items: List<MediaItem>, station: Channel): List<Story> = items
        .filter { it.videoId != null && !it.isUpcoming && belongsTo(it, station) }
        .distinctBy { it.videoId }
        .map { item ->
            val video = Video.from(item).apply {
                channelId = item.channelId ?: station.id
                author = station.name
                secondTitle = StillwaterHome.createSubtitle(station, item.secondTitle)
            }
            Story(SimpleMediaItem.from(video), if (item.isLive) 0 else parseAgeMin(item.secondTitle))
        }

    /** Stations also feature the videos of others. The real channel is checked again before the playback. */
    private fun belongsTo(item: MediaItem, station: Channel): Boolean {
        val id = Channel.normalizeId(item.channelId)
        val author = item.author
        return if (id != null) id == station.id else author == null || Channel.isSameName(author, station.name)
    }

    /** @return the age in minutes if it's below a week or so, or null */
    fun parseAgeMin(text: CharSequence?): Int? {
        val (count, unit) = AGE.find(text ?: return null)?.destructured ?: return null
        val value = count.toIntOrNull() ?: return null

        return when (unit.lowercase().first()) {
            's' -> 0
            'm' -> value
            'h' -> value * 60
            else -> value * DAY_MIN
        }
    }
}
