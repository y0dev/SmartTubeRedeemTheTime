package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.reactivex.Observable
import io.reactivex.disposables.Disposable
import java.util.Collections

/**
 * Lets the parent approve the channels that the account is subscribed to.
 *
 * NOTE: The list of YouTube contains the names and the pages but no channel ids. So the id is taken from a video
 * of the page, right before the approval.
 */
internal object Subscriptions {
    private const val TAG = "Subscriptions"
    private const val MAX_REQUESTS = 4
    private const val SAVE_COUNT = 8
    /** The first video may belong to another channel, e.g. a shared one */
    private const val MAX_VIDEOS = 3

    private var loadAction: Disposable? = null
    private var approveAllAction: Disposable? = null

    /**
     * @param change saves the policy, returns false if it failed
     */
    fun show(context: Context, policy: () -> SocialFirewallPolicy, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean) {
        if (!YouTubeServiceManager.instance().signInService.isSigned) {
            MessageHelpers.showLongMessage(context, R.string.stillwater_subscriptions_sign_in)
            return
        }

        MessageHelpers.showMessage(context, R.string.stillwater_subscriptions_loading)
        RxHelper.disposeActions(loadAction)
        loadAction = RxHelper.execute(contentService().subscribedChannelsByNameObserve, { group ->
            val items = group.mediaItems.orEmpty().filter { it != null && !it.title.isNullOrBlank() }

            if (items.isEmpty()) {
                MessageHelpers.showLongMessage(context, R.string.stillwater_parent_none)
            } else {
                showList(context, items, policy, change)
            }
        }, { error ->
            Log.e(TAG, "Can't load the subscriptions: %s", error)
            MessageHelpers.showLongMessage(context, R.string.stillwater_parent_failed)
        })
    }

    private fun showList(
        context: Context, items: List<MediaItem>, policy: () -> SocialFirewallPolicy,
        change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean
    ) {
        val dialog = AppDialogPresenter.instance(context)
        val current = policy()
        val others = items.filter { find(current.approvedChannels, it) == null && find(current.blockedChannels, it) == null }

        if (others.isNotEmpty()) {
            val text = context.resources.getQuantityString(R.plurals.stillwater_subscriptions_all, others.size, others.size)
            dialog.appendSingleButton(UiOptionItem.from(text) {
                AppDialogUtil.showConfirmationDialog(context, text) {
                    dialog.closeDialog()
                    approveAll(context, others, change)
                }
            })
        }

        dialog.appendCheckedCategory(context.getString(R.string.stillwater_subscriptions_choose), items.map { item ->
            UiOptionItem.from(item.title, { option ->
                if (option.isSelected) {
                    approve(context, item, change)
                } else {
                    find(policy().approvedChannels, item)?.let { channel -> change { it.remove(channel) } }
                }
            }, find(current.approvedChannels, item) != null)
        })

        dialog.showDialog(context.getString(R.string.stillwater_subscriptions))
    }

    private fun approve(context: Context, item: MediaItem, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean) {
        // Not disposed by the next one: the parent can check several channels in a row
        RxHelper.execute(findChannel(item), { channel ->
            if (change { it.approve(channel) }) {
                MessageHelpers.showMessage(context, context.getString(R.string.stillwater_channel_approved, item.title))
            }
        }, { error ->
            Log.e(TAG, "Can't identify the channel: %s", error)
            MessageHelpers.showLongMessage(context, context.getString(R.string.stillwater_subscriptions_unknown, item.title))
        })
    }

    private fun approveAll(context: Context, items: List<MediaItem>, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean) {
        val approved = Collections.synchronizedSet(HashSet<String>())

        MessageHelpers.showLongMessage(context, R.string.stillwater_subscriptions_working)
        RxHelper.disposeActions(approveAllAction)
        approveAllAction = RxHelper.execute(
            Observable.fromIterable(items)
                .flatMap({ item ->
                    findChannel(item).map { listOf(it) }.onErrorReturn {
                        Log.e(TAG, "Can't identify the channel: %s", it)
                        emptyList()
                    }
                }, MAX_REQUESTS)
                .flatMapIterable { it }
                // Saved in parts, so that not everything is lost when the app is closed
                .buffer(SAVE_COUNT),
            { channels ->
                // A channel that was blocked in the meantime stays blocked
                if (change { policy -> (channels - policy.blockedChannels).fold(policy) { result, channel -> result.approve(channel) } }) {
                    channels.mapTo(approved) { it.id }
                }
            },
            { error ->
                Log.e(TAG, "Can't approve the subscriptions: %s", error)
                MessageHelpers.showLongMessage(context, R.string.stillwater_parent_failed)
            },
            {
                MessageHelpers.showLongMessage(context, context.getString(R.string.stillwater_subscriptions_done, approved.size, items.size))
                ParentScreen.refresh(context)
            }
        )
    }

    /** Fails if none of the latest videos belongs to a channel with this name */
    private fun findChannel(item: MediaItem): Observable<Channel> {
        Channel.normalizeId(item.channelId)?.let { return Observable.just(toChannel(it, item)) }

        return contentService().getGroupObserve(item)
            .flatMapIterable { group -> group.mediaItems.orEmpty().mapNotNull { it?.videoId }.take(MAX_VIDEOS) }
            .concatMap({ YouTubeServiceManager.instance().mediaItemService.getMetadataObserve(it) }, 1)
            .filter { Channel.isSameName(it.author, item.title) && Channel.normalizeId(it.channelId) != null }
            .firstOrError()
            .map { toChannel(it.channelId, item) }
            .toObservable()
    }

    private fun toChannel(id: String, item: MediaItem) = Channel(id, item.title, imageUrl = item.cardImageUrl)

    private fun find(channels: Set<Channel>, item: MediaItem): Channel? {
        val id = Channel.normalizeId(item.channelId)
        return channels.firstOrNull { if (id != null) it.id == id else Channel.isSameName(it.name, item.title) }
    }

    private fun contentService() = YouTubeServiceManager.instance().contentService
}
