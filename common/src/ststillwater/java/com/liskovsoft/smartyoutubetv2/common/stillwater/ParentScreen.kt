package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.BackupSettingsPresenter
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.HomeList
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.storage.PolicyStorageException

/**
 * Changes the policy. Everything except [describePolicy] is behind the PIN.
 */
object ParentScreen {
    private const val TAG = "ParentScreen"

    /** Called after every change of the policy or the filter. The main screen is visible behind the settings. */
    @JvmStatic
    var changeListener: Runnable? = null

    private class Feature(
        val titleResId: Int,
        val hintResId: Int?,
        val isEnabled: (SocialFirewallPolicy) -> Boolean,
        val update: (SocialFirewallPolicy, Boolean) -> SocialFirewallPolicy
    )

    private val features = listOf(
        Feature(R.string.stillwater_option_search, null, { it.searchEnabled }, { p, on -> p.copy(searchEnabled = on) }),
        Feature(R.string.stillwater_option_recommendations, null, { it.recommendationsEnabled }, { p, on -> p.copy(recommendationsEnabled = on) }),
        Feature(R.string.stillwater_option_shorts, R.string.stillwater_option_shorts_hint, { it.shortsEnabled }, { p, on -> p.copy(shortsEnabled = on) }),
        Feature(R.string.stillwater_option_autoplay, R.string.stillwater_option_autoplay_hint, { it.autoplayEnabled }, { p, on -> p.copy(autoplayEnabled = on) }),
        Feature(R.string.stillwater_option_end_screen, R.string.stillwater_option_end_screen_hint, { it.endScreenEnabled }, { p, on -> p.copy(endScreenEnabled = on) }),
        Feature(R.string.stillwater_option_history, null, { it.watchHistoryEnabled }, { p, on -> p.copy(watchHistoryEnabled = on) }),
        Feature(R.string.stillwater_row_continue, R.string.stillwater_option_continue_hint, { it.continueWatchingEnabled }, { p, on -> p.copy(continueWatchingEnabled = on) }),
        Feature(R.string.stillwater_news, R.string.stillwater_option_news_hint, { it.newsEnabled }, { p, on -> p.copy(newsEnabled = on) }),
        Feature(R.string.stillwater_option_unlisted, R.string.stillwater_option_unlisted_hint, { it.unlistedChannelsAllowed }, { p, on -> p.copy(unlistedChannelsAllowed = on) })
    )

    @JvmStatic
    fun open(context: Context) = PinDialog.ask(context) { show(context) }

    @JvmStatic
    fun openSubscriptions(context: Context) = PinDialog.ask(context) { Subscriptions.show(context, ::policy) { change(context, it) } }

    /** Allows all channels that the account is subscribed to */
    @JvmStatic
    fun showSubscriptions(context: Context) = PinDialog.ask(context) { Subscriptions.enable(context) { change(context, it) } }

    @JvmStatic
    fun areSubscriptionsHidden(): Boolean =
        Stillwater.firewall?.isPolicyAvailable() == true && !policy().subscriptionsEnabled && Subscriptions.isSigned()

    /** Follows the changes of the account. Does nothing if the parent didn't allow the subscriptions. */
    @JvmStatic
    fun syncSubscriptions(context: Context) {
        if (Stillwater.firewall?.isPolicyAvailable() == true && policy().subscriptionsEnabled) {
            Subscriptions.sync(context) { change(context, it) }
        }
    }

    @JvmStatic
    fun openNews(context: Context) = PinDialog.ask(context) { NewsScreen(context, ::policy) { change(context, it) }.show { refresh(context) } }

    /** The categories of a single channel */
    internal fun openCategories(context: Context, channel: Channel) =
        PinDialog.ask(context) { CategoryScreen(context, ::policy) { change(context, it) }.showChannel(channel) }

    /** Tells that the search is off and lets the parent turn it on. */
    @JvmStatic
    fun openSearchSwitch(context: Context) {
        val dialog = AppDialogPresenter.instance(context)
        button(context, dialog, R.string.stillwater_search_turn_on) {
            PinDialog.ask(context) {
                if (change(context) { it.copy(searchEnabled = true) }) {
                    dialog.closeDialog()
                    SearchPresenter.instance(context).startSearch(null)
                }
            }
        }
        dialog.enableExpandable(false) // otherwise the only button is clicked right away
        dialog.showDialog(context.getString(R.string.stillwater_blocked_search))
    }

    @JvmStatic
    fun isNewsEnabled(): Boolean = policy().newsEnabled

    @JvmStatic
    fun isContinueWatchingEnabled(): Boolean = policy().continueWatchingEnabled

    /** Apply the new policy to the current page */
    internal fun refresh(context: Context) = BrowsePresenter.instance(context).refresh(false)

    /** For the top bar, e.g. "Policy active · 3 approved channels" */
    @JvmStatic
    fun getStatus(context: Context): String {
        val firewall = Stillwater.firewall

        if (firewall?.isPolicyAvailable() != true) {
            return context.getString(R.string.stillwater_policy_unavailable)
        }

        val count = countApproved(context, firewall.getCurrentPolicy())
        return context.getString(R.string.stillwater_policy_active) + " · " +
            context.resources.getQuantityString(R.plurals.stillwater_policy_approved, count, count)
    }

    /** The active policy, line by line. Doesn't contain the names of the channels. */
    @JvmStatic
    fun describePolicy(context: Context): List<String> {
        val firewall = Stillwater.firewall

        if (firewall?.isPolicyAvailable() != true) {
            return listOf(context.getString(R.string.stillwater_policy_unavailable))
        }

        val policy = firewall.getCurrentPolicy()
        return describe(context, policy, countApproved(context, policy))
    }

    /** Without the channels that are hidden with "Block the channel" in the menu of a video. That list isn't a part of the policy. */
    internal fun countApproved(context: Context, policy: SocialFirewallPolicy): Int {
        val hidden = BlockedChannelData.instance(context)
        return policy.activeChannels.count { !hidden.containsChannel(it.id, it.name) }
    }

    private fun describe(context: Context, policy: SocialFirewallPolicy, approved: Int = policy.activeChannels.size): List<String> {
        val blocked = policy.blockedChannels.size
        val news = policy.newsStations.size

        return listOf(
            context.resources.getQuantityString(R.plurals.stillwater_policy_approved, approved, approved),
            context.resources.getQuantityString(R.plurals.stillwater_policy_blocked, blocked, blocked),
            context.resources.getQuantityString(R.plurals.stillwater_policy_news, news, news)
        ) + (listOf(R.string.stillwater_subscriptions_all to policy.subscriptionsEnabled) + features.map { it.titleResId to it.isEnabled(policy) }).map { (titleResId, isOn) ->
            context.getString(if (isOn) R.string.stillwater_policy_on else R.string.stillwater_policy_off, context.getString(titleResId))
        }
    }

    /** Call it when the app appears. Shows the parent settings of a restored backup, once. */
    @JvmStatic
    fun offerRestored(context: Context) {
        if (ParentBackup.isNew(context)) {
            showRestored(context)
        }
    }

    private fun showRestored(context: Context) {
        val restored = try {
            ParentBackup.load(context)
        } catch (e: PolicyStorageException) {
            Log.e(TAG, "Can't read the restored parent settings: " + e.message)
            ParentBackup.clear(context)
            MessageHelpers.showLongMessage(context, R.string.stillwater_backup_damaged)
            return
        }

        ParentBackup.markSeen(context)

        val dialog = AppDialogPresenter.instance(context)
        button(context, dialog, R.string.stillwater_backup_use) {
            PinDialog.ask(context) {
                if (change(context) { restored }) {
                    ParentBackup.clear(context)
                    dialog.closeDialog()
                    MessageHelpers.showLongMessage(context, R.string.stillwater_backup_done)
                    refresh(context)
                }
            }
        }
        dialog.appendLongTextCategory(
            context.getString(R.string.stillwater_backup_content),
            UiOptionItem.from((describe(context, restored) + "" + context.getString(R.string.stillwater_backup_hint)).joinToString("\n"))
        )
        button(context, dialog, R.string.stillwater_backup_later) { dialog.closeDialog() }
        dialog.showDialog(context.getString(R.string.stillwater_backup_title))
    }

    private fun show(context: Context) {
        val dialog = AppDialogPresenter.instance(context)
        val policy = policy()

        if (ParentBackup.exists(context)) {
            button(context, dialog, R.string.stillwater_backup_title) { showRestored(context) }
        }
        button(context, dialog, R.string.stillwater_parent_add) { AddChannel.start(context) { showChannel(context, it) } }
        button(context, dialog, R.string.stillwater_subscriptions) { Subscriptions.show(context, ::policy) { change(context, it) } }
        button(context, dialog, R.string.stillwater_news_stations) { NewsScreen(context, ::policy) { change(context, it) }.show {} }
        button(context, dialog, R.string.stillwater_music) { HomeListScreen(context, HomeList.MUSIC, ::policy) { change(context, it) }.show() }
        button(context, dialog, R.string.stillwater_family) { HomeListScreen(context, HomeList.FAMILY, ::policy) { change(context, it) }.show() }
        button(context, dialog, R.string.stillwater_categories) { CategoryScreen(context, ::policy) { change(context, it) }.show() }
        button(context, dialog, R.string.stillwater_parent_approved) { showChannels(context, R.string.stillwater_parent_approved) { it.approvedChannels } }
        button(context, dialog, R.string.stillwater_parent_blocked) { showChannels(context, R.string.stillwater_parent_blocked) { it.blockedChannels } }

        dialog.appendCheckedCategory(context.getString(R.string.stillwater_parent_features), features.map { feature ->
            UiOptionItem.from(
                context.getString(feature.titleResId),
                feature.hintResId?.let { context.getString(it) },
                { option -> change(context) { feature.update(it, option.isSelected) } },
                feature.isEnabled(policy)
            )
        })

        button(context, dialog, R.string.stillwater_parent_change_pin) { PinDialog.create(context) {} }
        button(context, dialog, R.string.app_backup_restore) { BackupSettingsPresenter.instance(context).show() }

        dialog.showDialog(context.getString(R.string.stillwater_parent_settings)) { refresh(context) }
    }

    private fun showChannels(context: Context, titleResId: Int, select: (SocialFirewallPolicy) -> Set<Channel>) {
        val dialog = AppDialogPresenter.instance(context)
        val channels = select(policy()).sortedBy { it.name?.lowercase() ?: it.id }
        val title = context.getString(titleResId)

        if (channels.isEmpty()) {
            MessageHelpers.showMessage(context, R.string.stillwater_parent_none)
            return
        }

        dialog.appendStringsCategory(title, channels.map { channel ->
            UiOptionItem.from(nameOf(channel)) { showChannel(context, channel) }
        })
        dialog.showDialog(title)
    }

    private fun showChannel(context: Context, channel: Channel) {
        val dialog = AppDialogPresenter.instance(context)
        val policy = policy()
        val isBlocked = channel in policy.blockedChannels
        // The saved entry contains the options of the channel
        val approved = if (isBlocked) null else policy.approvedChannels.firstOrNull { it == channel }

        fun action(titleResId: Int, doneResId: Int, update: (SocialFirewallPolicy) -> SocialFirewallPolicy) =
            button(context, dialog, titleResId) {
                if (change(context, update)) {
                    MessageHelpers.showMessage(context, context.getString(doneResId, nameOf(channel)))
                    dialog.goBack()
                }
            }

        fun option(titleResId: Int, isChecked: Boolean, update: Channel.(Boolean) -> Channel) =
            dialog.appendSingleSwitch(UiOptionItem.from(context.getString(titleResId), { option ->
                change(context) { current ->
                    // Never approves the channel on its own
                    current.approvedChannels.firstOrNull { it == channel }?.let { current.approve(it.update(option.isSelected)) } ?: current
                }
            }, isChecked))

        if (approved == null) {
            action(R.string.stillwater_channel_approve, R.string.stillwater_channel_approved) { it.approve(channel) }
        }

        if (!isBlocked) {
            action(R.string.stillwater_channel_block, R.string.stillwater_channel_blocked) { it.block(channel) }
        }

        if (approved != null || isBlocked) {
            action(R.string.stillwater_channel_remove, R.string.stillwater_channel_removed) { it.remove(channel) }
        }

        if (approved != null) {
            option(R.string.stillwater_channel_shorts, !approved.shortsBlocked) { copy(shortsBlocked = !it) }
            option(R.string.stillwater_channel_live, !approved.liveBlocked) { copy(liveBlocked = !it) }
        }

        dialog.showDialog(nameOf(channel))
    }

    private fun policy(): SocialFirewallPolicy = Stillwater.firewall?.getCurrentPolicy() ?: SocialFirewallPolicy()

    private fun change(context: Context, update: (SocialFirewallPolicy) -> SocialFirewallPolicy): Boolean {
        try {
            val firewall = Stillwater.firewall ?: throw PolicyStorageException("No firewall")
            firewall.updatePolicy(update(firewall.getCurrentPolicy()))
            changeListener?.run()
            return true
        } catch (e: PolicyStorageException) {
            Log.e(TAG, "Can't save the policy: %s", e)
            MessageHelpers.showLongMessage(context, R.string.stillwater_parent_not_saved)
            return false
        }
    }

    private fun nameOf(channel: Channel): String = channel.name ?: channel.id

    private fun button(context: Context, dialog: AppDialogPresenter, titleResId: Int, onClick: () -> Unit) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(titleResId)) { onClick() })
    }
}
