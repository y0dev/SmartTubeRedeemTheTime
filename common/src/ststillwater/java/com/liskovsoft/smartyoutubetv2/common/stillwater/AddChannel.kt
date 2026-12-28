package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.model.Channel
import io.reactivex.Observable
import io.reactivex.disposables.Disposable

/**
 * Finds a channel for the parent by its name, link, or by a link to one of its videos. The results aren't filtered.
 */
internal object AddChannel {
    private const val TAG = "AddChannel"
    private const val MAX_RESULTS = 20
    private const val MAX_CITY_LENGTH = 40
    private val CHANNEL_ID = Regex("(?<![\\w-])UC[\\w-]{22}(?![\\w-])")
    private val VIDEO_LINK = Regex("(?:youtu\\.be/|[?&]v=|/shorts/|/live/|/embed/)([\\w-]{11})(?![\\w-])")
    private val HANDLE_LINK = Regex("youtube\\.com/(?:c/|user/)?(@?[^/?#\\s]+)")

    /** @param info tells channels with the same name apart, e.g. the number of subscribers */
    class Result(val channel: Channel, val info: CharSequence?)

    private var action: Disposable? = null

    fun start(context: Context, onChannel: (Channel) -> Unit) =
        ask(context, R.string.stillwater_parent_add, R.string.stillwater_parent_add_hint, { it }) { showResults(context, it, onChannel) }

    /** A city is enough to find the stations. The results aren't necessarily news, so the parent has to look. */
    fun searchNews(context: Context, titleResId: Int, hintResId: Int, onResults: (List<Result>) -> Unit) =
        ask(context, titleResId, hintResId, { if (it.contains("news", ignoreCase = true)) it else "$it news" }, onResults)

    /** @param onResults also gets the name of the city */
    fun searchCity(context: Context, onResults: (String, List<Result>) -> Unit) {
        SimpleEditDialog.show(PinDialog.topContext(context), context.getString(R.string.stillwater_news_add_city), context.getString(R.string.stillwater_news_add_city_hint), null) { text ->
            val city = toCityName(text)

            if (city == null) {
                MessageHelpers.showLongMessage(context, R.string.stillwater_news_add_city_hint)
                false
            } else {
                search(context, findByName("$city news")) { onResults(city, it) }
                true
            }
        }
    }

    /** The keyboard of a TV starts with small letters. Returns null if it isn't a name, e.g. a link. */
    internal fun toCityName(text: String): String? = text.trim()
        .replace(Regex("\\s+news$", RegexOption.IGNORE_CASE), "")
        .takeIf { name -> name.any { it.isLetter() } && name.length <= MAX_CITY_LENGTH && name.none { it in "/:@" } }
        ?.split(Regex("\\s+"))?.joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

    private fun ask(context: Context, titleResId: Int, hintResId: Int, toQuery: (String) -> String, onResults: (List<Result>) -> Unit) {
        SimpleEditDialog.show(PinDialog.topContext(context), context.getString(titleResId), context.getString(hintResId), null) {
            search(context, find(it.trim(), toQuery), onResults)
            true
        }
    }

    private fun search(context: Context, results: Observable<List<Result>>, onResults: (List<Result>) -> Unit) {
        MessageHelpers.showMessage(context, R.string.stillwater_parent_loading)
        load(context, results) {
            if (it.isEmpty()) {
                MessageHelpers.showLongMessage(context, R.string.stillwater_parent_not_found)
            } else {
                onResults(it)
            }
        }
    }

    private fun find(text: String, toQuery: (String) -> String): Observable<List<Result>> {
        val channelId = CHANNEL_ID.find(text)?.value
        val videoId = VIDEO_LINK.find(text)?.groupValues?.get(1)

        return when {
            channelId != null -> findById(channelId).map { listOf(Result(it, null)) }
            videoId != null -> findByVideo(videoId)
            else -> findByName(HANDLE_LINK.find(text)?.groupValues?.get(1) ?: toQuery(text))
        }
    }

    /** The name comes from the latest video. A channel without videos gets its id as the name. */
    private fun findById(channelId: String): Observable<Channel> =
        contentService().getRssFeedObserve(channelId)
            .flatMap { group -> findByVideo(group.mediaItems?.firstOrNull()?.videoId.orEmpty()) }
            .map { results -> results.first { it.channel.id == channelId }.channel }
            .onErrorReturn {
                Log.e(TAG, "Can't load the name of the channel: %s", it)
                Channel(channelId)
            }

    private fun findByVideo(videoId: String): Observable<List<Result>> =
        YouTubeServiceManager.instance().mediaItemService.getMetadataObserve(videoId)
            .map { listOfNotNull(createResult(it.channelId, it.author, it.authorImageUrl, it.subscriberCount)) }

    private fun findByName(name: String): Observable<List<Result>> =
        contentService().getSearchObserve(name, SearchOptions.TYPE_CHANNEL)
            .map { groups ->
                groups.filterNotNull().flatMap { it.mediaItems.orEmpty() }
                    .filter { it.videoId == null }
                    .mapNotNull { createResult(it.channelId, it.title, it.cardImageUrl, it.secondTitle) }
                    .distinctBy { it.channel }
                    .take(MAX_RESULTS)
            }

    private fun createResult(id: String?, name: String?, imageUrl: String?, info: CharSequence?): Result? =
        Channel.normalizeId(id)?.let { Result(Channel(it, name, imageUrl = imageUrl), info) }

    private fun showResults(context: Context, results: List<Result>, onChannel: (Channel) -> Unit) {
        if (results.size == 1) {
            onChannel(results.single().channel)
            return
        }

        val title = context.getString(R.string.stillwater_parent_add)
        val dialog = AppDialogPresenter.instance(context)
        dialog.appendStringsCategory(title, results.map { result ->
            val lines = listOfNotNull(result.channel.name, result.info?.takeIf { it.isNotEmpty() }, result.channel.id)
            UiOptionItem.from(lines.joinToString("\n")) { onChannel(result.channel) }
        })
        dialog.showDialog(title)
    }

    private fun <T> load(context: Context, observable: Observable<T>, onResult: (T) -> Unit) {
        RxHelper.disposeActions(action)
        action = RxHelper.execute(observable, { onResult(it) }, { error ->
            Log.e(TAG, "Can't find the channel: %s", error)
            MessageHelpers.showLongMessage(context, R.string.stillwater_parent_failed)
        })
    }

    private fun contentService() = YouTubeServiceManager.instance().contentService
}
