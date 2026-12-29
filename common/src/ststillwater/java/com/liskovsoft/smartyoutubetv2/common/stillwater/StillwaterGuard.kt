package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.app.Activity
import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData
import com.liskovsoft.smartyoutubetv2.common.app.models.guard.ContentGuard
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.PolicyDecision
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface
import io.reactivex.Observable
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Translates between the app and the Social Firewall. The rules are in the firewall only.<br/>
 * Created by [ContentGuard], see CONTENT_GUARD in build.gradle.
 */
class StillwaterGuard : ContentGuard() {
    /** Ids of the listed playlists. The ones made on this device have random ids. */
    private val playlistIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Video to the main channel of its artist. Only for the videos of the channels that aren't in any list. */
    private val artistIds: MutableMap<String, String> = ConcurrentHashMap()

    override fun isVisible(video: Video, group: VideoGroup): Boolean {
        if (video.isChapter) {
            return true // a part of the video that is already playing
        }

        if (video.searchQuery != null && !video.hasVideo() && !video.hasChannel() && !video.hasPlaylist()) {
            return isSearchEnabled
        }

        // The playlists of the account. The channel id is the one of the playlist, e.g. "VL...". Their content is filtered.
        if (group.type == MediaGroup.TYPE_USER_PLAYLISTS && !video.hasVideo() && Channel.normalizeId(video.channelId) == null) {
            video.channelId?.let(playlistIds::add)
            return true
        }

        return !evaluate(describe(video, group), surfaceOf(group)).isBlocked
    }

    /**
     * The songs of an artist may be on a second channel, e.g. "ArtistVEVO". YouTube lists them as the ones of the artist,
     * but the player only knows the second channel. The page of the video knows the artist.
     */
    override fun beforePlayback(formats: Observable<MediaItemFormatInfo>): Observable<MediaItemFormatInfo> = formats.flatMap { info ->
        val videoId = info.videoId

        if (info.isUnplayable || videoId == null || videoId in artistIds ||
                Stillwater.firewall?.evaluateChannel(info.channelId)?.reason != Reason.CHANNEL_NOT_APPROVED) {
            return@flatMap Observable.just(info)
        }

        YouTubeServiceManager.instance().mediaItemService.getMetadataObserve(videoId)
            .doOnNext { metadata -> Channel.normalizeId(metadata.channelId)?.let { artistIds[videoId] = it } }
            .map { info }
            .onErrorReturn {
                Log.e(TAG, "Can't load the artist, the video stays blocked: %s", it)
                info
            }
            .first(info)
            .toObservable()
    }

    override fun getPlaybackBlock(video: Video, formatInfo: MediaItemFormatInfo): String? {
        val metadata = ContentMetadata(
            videoId = formatInfo.videoId ?: video.videoId,
            channelId = formatInfo.channelId,
            channelName = formatInfo.author,
            isShorts = video.isShorts || isShorts(formatInfo),
            isLive = formatInfo.isLive,
            artistChannelId = formatInfo.videoId?.let(artistIds::get)
        )
        val decision = evaluate(metadata, Surface.PLAYBACK)

        return if (decision.isAllowed) null else GlobalPreferences.context()?.getString(messageOf(decision.reason)) ?: decision.reason.name
    }

    override fun canOpenChannel(context: Context?, channelId: String?): Boolean {
        // A playlist that looks like a channel. Its content is filtered.
        if (isPlaylist(channelId)) {
            return true
        }

        val decision = Stillwater.firewall?.evaluateChannel(channelId)

        if (decision?.isAllowed != true) {
            showMessage(context, decision?.reason ?: Reason.POLICY_UNAVAILABLE)
            return false
        }

        return true
    }

    override fun isSearchEnabled(): Boolean = isEnabled { it.searchEnabled }

    override fun canOpenSearch(context: Context?): Boolean {
        if (!isSearchEnabled) {
            showMessage(context, if (isPolicyAvailable()) Reason.SEARCH_DISABLED else Reason.POLICY_UNAVAILABLE)
        }

        return isSearchEnabled
    }

    override fun isAutoplayEnabled(): Boolean = isEnabled { it.autoplayEnabled }

    override fun isRecommendationsEnabled(): Boolean = isEnabled { it.recommendationsEnabled }

    override fun getHomeObserve(): Observable<List<MediaGroup>> = StillwaterHome.observe()

    override fun getExtraSections(context: Context): Map<BrowseSection, Observable<List<MediaGroup>>> = linkedMapOf(
        BrowseSection(SECTION_MY_CHANNELS, context.getString(R.string.stillwater_my_channels), BrowseSection.TYPE_GRID, R.drawable.icon_channels)
            to StillwaterHome.observeChannels(),
        BrowseSection(SECTION_NEWS, context.getString(R.string.stillwater_news), BrowseSection.TYPE_ROW, R.drawable.icon_news)
            to StillwaterNews.observe(),
        BrowseSection(SECTION_CONTINUE, context.getString(R.string.stillwater_row_continue), BrowseSection.TYPE_GRID, R.drawable.icon_history)
            to StillwaterHome.observeUnfinished()
    )

    /** The videos of an approved subscription don't mention the channel, and the page has a name but no id */
    override fun getPageChannelId(page: Video): String? = page.channelId
        ?: page.title.takeIf { page.hasReloadPageKey() && !page.hasPlaylist() }?.let { name ->
            Stillwater.firewall?.getCurrentPolicy()?.activeChannels?.firstOrNull { Channel.isSameName(it.name, name) }?.id
        }

    override fun getEmptySectionMessage(context: Context, sectionId: Int): ErrorFragmentData? = when {
        sectionId == MediaGroup.TYPE_HOME -> message(context, R.string.stillwater_home_no_videos) { ParentScreen.open(context) }
        sectionId == SECTION_MY_CHANNELS && MyChannels.selectedFilter == MyChannels.STAR ->
            message(context, R.string.stillwater_favorites_empty, R.string.stillwater_filter_show_all) {
                MyChannels.selectedFilter = null
                ParentScreen.changeListener?.run()
                ParentScreen.refresh(context)
            }
        sectionId == SECTION_NEWS -> message(context, R.string.stillwater_news_empty, R.string.stillwater_news_stations) { ParentScreen.openNews(context) }
        sectionId == SECTION_CONTINUE -> message(context, R.string.stillwater_continue_empty) { ParentScreen.open(context) }
        !YouTubeServiceManager.instance().signInService.isSigned -> null // the regular one offers to sign in
        sectionId == MediaGroup.TYPE_USER_PLAYLISTS -> message(context, R.string.stillwater_playlists_empty) { ParentScreen.open(context) }
        sectionId == MediaGroup.TYPE_SUBSCRIPTIONS || sectionId == MediaGroup.TYPE_CHANNEL_UPLOADS ->
            if (ParentScreen.areSubscriptionsHidden())
                message(context, R.string.stillwater_subscriptions_empty, R.string.stillwater_subscriptions_show) { ParentScreen.showSubscriptions(context) }
            else
                message(context, R.string.stillwater_page_empty, R.string.stillwater_subscriptions) { ParentScreen.openSubscriptions(context) }
        else -> message(context, R.string.stillwater_page_empty) { ParentScreen.open(context) }
    }

    override fun getSectionMessage(context: Context, sectionId: Int): ErrorFragmentData? {
        val policy = Stillwater.firewall?.getCurrentPolicy()

        val message = when {
            sectionId == MediaGroup.TYPE_SETTINGS -> return null
            policy == null || !isPolicyAvailable() -> R.string.stillwater_blocked_unavailable
            sectionId == MediaGroup.TYPE_HOME ->
                if (policy.activeChannels.isEmpty()) R.string.stillwater_home_empty else return null
            sectionId == SECTION_MY_CHANNELS ->
                if (policy.activeChannels.isEmpty()) R.string.stillwater_home_empty else return null
            sectionId == SECTION_NEWS -> when {
                !policy.newsEnabled -> R.string.stillwater_news_off
                policy.activeNews.isEmpty() ->
                    return message(context, R.string.stillwater_news_setup, R.string.stillwater_news_choose) { ParentScreen.openNews(context) }
                else -> return null
            }
            sectionId == SECTION_CONTINUE -> when {
                !policy.continueWatchingEnabled -> R.string.stillwater_continue_off
                // Otherwise, the other devices are asked first
                !YouTubeServiceManager.instance().signInService.isSigned && !StillwaterHome.hasUnfinished() -> R.string.stillwater_continue_empty
                else -> return null
            }
            sectionId == MediaGroup.TYPE_HISTORY && !policy.watchHistoryEnabled -> messageOf(Reason.HISTORY_DISABLED)
            isRecommendations(sectionId) && !policy.recommendationsEnabled -> messageOf(Reason.RECOMMENDATIONS_DISABLED)
            else -> return null
        }

        return message(context, message) { ParentScreen.open(context) }
    }

    private fun message(
        context: Context, messageResId: Int, actionResId: Int = R.string.stillwater_parent_settings, action: () -> Unit
    ) = object : ErrorFragmentData {
        override fun onAction() = action()

        override fun getMessage(): String = context.getString(messageResId)

        override fun getActionText(): String = context.getString(actionResId)
    }

    override fun onEmptyPage(context: Context): Boolean {
        MessageHelpers.showLongMessage(context, R.string.stillwater_page_empty)
        return true
    }

    override fun getMaxHiddenPages(): Int = MAX_HIDDEN_PAGES

    override fun runProtected(context: Context, action: Runnable) = PinDialog.ask(context) { action.run() }

    override fun onBackup(filesDir: File) = ParentBackup.addTo(filesDir)

    override fun appendMenuItems(context: Context, video: Video, dialog: AppDialogPresenter) = MyChannels.appendMenu(context, video, dialog)

    override fun onPlaybackFinished(activity: Activity, video: Video, player: PlaybackView): Boolean {
        if (isEnabled { it.endScreenEnabled }) {
            return FinishedScreen.show(activity, video, player)
        }

        // Otherwise, the last video of a list would stay on its last picture
        player.finishReally()
        return true
    }

    override fun canMarkAsWatched(video: Video): Boolean = FinishedVideos.canMark(video)

    override fun markAsWatched(video: Video): Boolean {
        FinishedVideos.mark(video)
        return true
    }

    private fun evaluate(metadata: ContentMetadata, surface: Surface): PolicyDecision =
        Stillwater.firewall?.evaluateContent(metadata, surface) ?: PolicyDecision.UNAVAILABLE

    private fun isPolicyAvailable(): Boolean = Stillwater.firewall?.isPolicyAvailable() == true

    private fun isEnabled(option: (SocialFirewallPolicy) -> Boolean): Boolean =
        isPolicyAvailable() && Stillwater.firewall?.getCurrentPolicy()?.let(option) == true

    private fun describe(video: Video, group: VideoGroup): ContentMetadata {
        val pageId = Channel.normalizeId(pageChannelId(group))
        // On the page of a channel the subtitle contains the views and the date instead of the name
        val name = when {
            // A subscribed channel, see Subscriptions
            group.type == MediaGroup.TYPE_CHANNEL_UPLOADS && !video.hasVideo() && !video.hasPlaylist() && pageId == null -> video.title
            pageId != null && video.author == null -> null
            else -> video.getAuthor()
        }

        return ContentMetadata(
            videoId = video.videoId,
            playlistId = video.playlistId ?: video.playlistParams ?: video.reloadPageKey ?: video.channelId?.takeIf(::isPlaylist),
            channelId = video.channelId,
            channelName = name,
            isShorts = if (video.isShorts || group.type == MediaGroup.TYPE_SHORTS) true else null,
            isLive = video.isLive,
            listedOnChannelId = pageId
        )
    }

    /** YouTube opens playlists the same way as channels, so their id may be in the same field */
    private fun isPlaylist(channelId: String?): Boolean =
        channelId != null && (channelId.startsWith("VL") || channelId in playlistIds)

    private fun pageChannelId(group: VideoGroup): String? =
        group.mediaGroup?.channelId ?: group.pageChannelId ?: pinnedItem(group)?.channelId

    private fun surfaceOf(group: VideoGroup): Surface = when {
        group.isPage || pinnedItem(group) != null -> Surface.CHANNEL
        else -> surfaceOf(group.type)
    }

    private fun surfaceOf(type: Int): Surface = when (type) {
        MediaGroup.TYPE_HOME -> Surface.HOME
        MediaGroup.TYPE_SEARCH -> Surface.SEARCH
        MediaGroup.TYPE_HISTORY -> Surface.HISTORY
        MediaGroup.TYPE_CHANNEL,
        MediaGroup.TYPE_CHANNEL_UPLOADS -> Surface.CHANNEL
        MediaGroup.TYPE_SUBSCRIPTIONS,
        MediaGroup.TYPE_USER_PLAYLISTS,
        MediaGroup.TYPE_NOTIFICATIONS,
        MediaGroup.TYPE_MY_VIDEOS,
        MediaGroup.TYPE_PLAYBACK_QUEUE,
        MediaGroup.TYPE_BLOCKED_CHANNELS -> Surface.LIBRARY
        else -> Surface.RECOMMENDATIONS // also anything unknown
    }

    private fun isRecommendations(sectionId: Int): Boolean =
        sectionId in 0..MediaGroup.TYPE_BLOCKED_CHANNELS && surfaceOf(sectionId) == Surface.RECOMMENDATIONS

    /** A channel or a playlist that the user has added to the library */
    private fun pinnedItem(group: VideoGroup): Video? = group.section?.data as? Video

    /**
     * YouTube doesn't tell whether a video is a Short, so this is the closest guess
     */
    private fun isShorts(formatInfo: MediaItemFormatInfo): Boolean {
        val format = formatInfo.adaptiveFormats?.firstOrNull { it != null && it.width > 0 && it.height > 0 } ?: return false
        val lengthSec = formatInfo.lengthSeconds?.toIntOrNull() ?: return false

        return format.width < format.height && lengthSec in 1..MAX_SHORTS_LENGTH_SEC
    }

    private fun showMessage(context: Context?, reason: Reason) {
        context?.let { MessageHelpers.showLongMessage(it, messageOf(reason)) }
    }

    private fun messageOf(reason: Reason): Int = when (reason) {
        Reason.CHANNEL_BLOCKED -> R.string.stillwater_blocked_channel
        Reason.SHORTS_DISABLED -> R.string.stillwater_blocked_shorts
        Reason.LIVE_DISABLED -> R.string.stillwater_blocked_live
        Reason.SEARCH_DISABLED -> R.string.stillwater_blocked_search
        Reason.RECOMMENDATIONS_DISABLED -> R.string.stillwater_blocked_recommendations
        Reason.HISTORY_DISABLED -> R.string.stillwater_blocked_history
        Reason.CHANNEL_ID_MISSING,
        Reason.MALFORMED_CONTENT -> R.string.stillwater_blocked_unknown
        Reason.POLICY_UNAVAILABLE,
        Reason.EVALUATION_FAILED -> R.string.stillwater_blocked_unavailable
        else -> R.string.stillwater_blocked_not_approved
    }

    companion object {
        private const val TAG = "StillwaterGuard"
        /** Not used by [MediaGroup], and below the ids of the pinned items */
        const val SECTION_NEWS = 27
        const val SECTION_MY_CHANNELS = 28
        const val SECTION_CONTINUE = 29
        private const val MAX_SHORTS_LENGTH_SEC = 180
        private const val MAX_HIDDEN_PAGES = 10
    }
}
