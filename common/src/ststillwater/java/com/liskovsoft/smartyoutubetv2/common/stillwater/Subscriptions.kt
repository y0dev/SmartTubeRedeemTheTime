package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import android.os.SystemClock
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelIndex
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import java.util.concurrent.TimeUnit

/**
 * The channels that the account is subscribed to. The parent can allow all of them, or approve single ones.
 *
 * NOTE: The list of YouTube contains the names and the pages but no channel ids. So the id is taken from a video
 * of the page, once for every channel.
 */
internal object Subscriptions {
    private const val TAG = "Subscriptions"
    private const val MAX_REQUESTS = 4
    private const val SAVE_COUNT = 8
    private val SYNC_TIME_MS = TimeUnit.HOURS.toMillis(1)
    /** The first video may belong to another channel, e.g. a shared one */
    private const val MAX_VIDEOS = 3

    private val metadataLock = Any()
    private var loadAction: Disposable? = null
    private var syncAction: Disposable? = null
    private var syncTimeMs = 0L
    /** E.g. channels without videos. Not asked again until the restart. */
    private val unknownNames = HashSet<String>()

    fun isSigned(): Boolean = YouTubeServiceManager.instance().signInService.isSigned

    /**
     * @param change saves the policy, returns false if it failed
     */
    fun show(context: Context, policy: () -> SocialFirewallPolicy, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean) {
        if (!isSigned()) {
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
            Log.e(TAG, "Can't load the subscriptions: $error")
            MessageHelpers.showLongMessage(context, R.string.stillwater_parent_failed)
        })
    }

    private fun showList(
        context: Context, items: List<MediaItem>, policy: () -> SocialFirewallPolicy,
        change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean
    ) {
        val dialog = AppDialogPresenter.instance(context)
        val current = policy()
        val active = ChannelIndex(current.activeChannels)

        dialog.appendSingleSwitch(UiOptionItem.from(
            context.getString(R.string.stillwater_subscriptions_all),
            context.getString(R.string.stillwater_subscriptions_all_hint),
            { option ->
                if (option.isSelected) {
                    enable(context, change)
                } else {
                    RxHelper.disposeActions(syncAction)
                    change { it.copy(subscriptionsEnabled = false) }
                }
            },
            current.subscriptionsEnabled
        ))

        dialog.appendCheckedCategory(context.getString(R.string.stillwater_subscriptions_choose), items.map { item ->
            UiOptionItem.from(item.title, { option ->
                if (option.isSelected) {
                    approve(context, item, change)
                } else {
                    ChannelIndex(policy().activeChannels).find(item.channelId, item.title)?.let { channel ->
                        // Otherwise it would come back with the other subscriptions
                        change { if (it.subscriptionsEnabled) it.block(channel) else it.remove(channel) }
                    }
                }
            }, active.find(item.channelId, item.title) != null)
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
            Log.e(TAG, "Can't identify the channel: $error")
            MessageHelpers.showLongMessage(context, context.getString(R.string.stillwater_subscriptions_unknown, item.title))
        })
    }

    /** Call it after the PIN */
    fun enable(context: Context, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean) {
        if (!isSigned()) {
            MessageHelpers.showLongMessage(context, R.string.stillwater_subscriptions_sign_in)
            return
        }

        if (change { it.copy(subscriptionsEnabled = true) }) {
            MessageHelpers.showLongMessage(context, R.string.stillwater_subscriptions_working)
            unknownNames.clear()
            startSync(context, change, true)
        }
    }

    /** Adds the new subscriptions and removes the old ones. Cheap if there are no changes. */
    fun sync(context: Context, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean) {
        val isRunning = syncAction?.isDisposed == false

        if (!isRunning && isSigned() && (syncTimeMs == 0L || SystemClock.elapsedRealtime() - syncTimeMs > SYNC_TIME_MS)) {
            startSync(context.applicationContext, change, false)
        }
    }

    /** @param isVisible whether the user waits for the result */
    private fun startSync(context: Context, change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean, isVisible: Boolean) {
        var total = 0
        var isFirst = true

        syncTimeMs = SystemClock.elapsedRealtime()
        RxHelper.disposeActions(syncAction)
        syncAction = RxHelper.execute(
            contentService().subscribedChannelsByNameObserve
                .observeOn(Schedulers.io())
                .map { group -> group.mediaItems.orEmpty().filter { it != null && !it.title.isNullOrBlank() } }
                .flatMap { items ->
                    val known = Stillwater.firewall?.getCurrentPolicy()?.subscriptions.orEmpty()
                    val (old, unlisted) = compare(known, items)
                    val new = synchronized(unknownNames) { unlisted.filter { it.title !in unknownNames } }
                    total = items.size
                    Log.d(TAG, "Subscriptions: ${items.size}, new: ${new.size}, removed: ${old.size}")

                    // An empty list is more likely a failure
                    val removal = if (items.isEmpty() || old.isEmpty()) Observable.empty() else Observable.just(Changes(old = old))
                    removal.concatWith(identify(new).buffer(SAVE_COUNT).map { Changes(new = it) })
                }
                .observeOn(AndroidSchedulers.mainThread()),
            { changes ->
                change { it.copy(subscriptions = it.subscriptions - changes.old.toSet() + changes.new) }

                if (isVisible && isFirst) {
                    isFirst = false
                    ParentScreen.refresh(context)
                }
            },
            { error ->
                Log.e(TAG, "Can't load the subscriptions: $error")
                syncTimeMs = 0
                if (isVisible) {
                    MessageHelpers.showLongMessage(context, R.string.stillwater_parent_failed)
                }
            },
            {
                val count = Stillwater.firewall?.getCurrentPolicy()?.subscriptions?.size ?: 0
                Log.d(TAG, "Subscriptions that can be watched: $count of $total")
                if (isVisible) {
                    MessageHelpers.showLongMessage(context, context.getString(R.string.stillwater_subscriptions_done, count, total))
                    ParentScreen.refresh(context)
                }
            }
        )
    }

    private class Changes(val new: List<Channel> = emptyList(), val old: List<Channel> = emptyList())

    private fun identify(items: List<MediaItem>): Observable<Channel> = Observable.fromIterable(items)
        .flatMap({ item ->
            findChannel(item).map { listOf(it) }.onErrorReturn {
                Log.e(TAG, "Can't identify a channel: $it")
                // Other errors are temporary
                if (it is NoSuchElementException) {
                    synchronized(unknownNames) { unknownNames.add(item.title) }
                }
                emptyList()
            }
        }, MAX_REQUESTS)
        .flatMapIterable { it }

    /** Fails if none of the latest videos belongs to a channel with this name */
    private fun findChannel(item: MediaItem): Observable<Channel> {
        Channel.normalizeId(item.channelId)?.let { return Observable.just(toChannel(it, item)) }

        return contentService().getGroupObserve(item)
            .flatMapIterable { group -> group.mediaItems.orEmpty().mapNotNull { it?.videoId }.take(MAX_VIDEOS) }
            .concatMap({ loadMetadata(it) }, 1)
            .filter { Channel.isSameName(it.author, item.title) && Channel.normalizeId(it.channelId) != null }
            .firstOrError()
            .map { toChannel(it.channelId, item) }
            .toObservable()
    }

    /**
     * One at a time. Every request also updates the list of the subscriptions in MediaServiceCore, and that list
     * isn't thread safe: parallel requests break it, and then all the next ones fail until the restart.
     */
    private fun loadMetadata(videoId: String): Observable<MediaItemMetadata> = RxHelper.fromCallable {
        synchronized(metadataLock) { YouTubeServiceManager.instance().mediaItemService.getMetadata(videoId) }
    }

    private fun toChannel(id: String, item: MediaItem) = Channel(id, item.title, imageUrl = item.cardImageUrl)

    /**
     * Hundreds of channels on both sides, on every start of the app. So never compare each one with all the others.
     *
     * @return the channels without an item, and the items without a channel
     */
    internal fun compare(channels: Set<Channel>, items: List<MediaItem>): Pair<List<Channel>, List<MediaItem>> {
        val index = ChannelIndex(channels)
        val found = HashSet<Channel>()
        val new = items.filter { item -> index.findAll(item.channelId, item.title).also { found.addAll(it) }.isEmpty() }
        return channels.filterNot { it in found } to new
    }

    private fun contentService() = YouTubeServiceManager.instance().contentService
}
