package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelContent
import io.github.y0dev.socialfirewall.model.HomeList
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy

/**
 * Lets the parent pick the channels of a row on the home page, and what is shown of each one.
 */
internal class HomeListScreen(
    private val context: Context,
    private val list: HomeList,
    private val policy: () -> SocialFirewallPolicy,
    /** Saves the policy, returns false if it failed */
    private val change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean
) {
    private val title = context.getString(if (list == HomeList.MUSIC) R.string.stillwater_music else R.string.stillwater_family)

    fun show() {
        val dialog = AppDialogPresenter.instance(context)

        button(dialog, R.string.stillwater_list_channels) { showChannels() }
        if (list == HomeList.FAMILY) {
            button(dialog, R.string.stillwater_list_suggested) { choose(R.string.stillwater_list_suggested, FAMILY) }
        }
        button(dialog, R.string.stillwater_list_choose) {
            choose(R.string.stillwater_list_choose, policy().activeChannels.sortedBy { it.name?.lowercase() ?: it.id })
        }
        button(dialog, R.string.stillwater_parent_add) {
            AddChannel.start(context) { channel ->
                if (add(channel)) {
                    showChannel(channel)
                }
            }
        }

        dialog.showDialog(title)
    }

    private fun channels(): Map<Channel, ChannelContent> = policy().homeLists[list].orEmpty()

    private fun showChannels() {
        val channels = channels()

        if (channels.isEmpty()) {
            MessageHelpers.showMessage(context, R.string.stillwater_parent_none)
            return
        }

        val dialog = AppDialogPresenter.instance(context)
        channels.entries.sortedBy { nameOf(it.key).lowercase() }.forEach { (channel, content) ->
            dialog.appendSingleButton(UiOptionItem.from(nameOf(channel) + ": " + context.getString(textOf(content))) { showChannel(channel) })
        }
        dialog.enableExpandable(false) // otherwise a single button is clicked right away
        dialog.showDialog(title)
    }

    private fun showChannel(channel: Channel) {
        val dialog = AppDialogPresenter.instance(context)
        val current = channels()[channel]

        dialog.appendRadioCategory(context.getString(R.string.stillwater_list_content), ChannelContent.values().map { content ->
            UiOptionItem.from(context.getString(textOf(content)), { change { it.addToHome(list, channel, content) } }, content == current)
        })
        dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.stillwater_list_remove)) {
            if (change { it.removeFromHome(channel, list) }) {
                MessageHelpers.showMessage(context, context.getString(R.string.stillwater_channel_removed, nameOf(channel)))
                dialog.goBack()
            }
        })
        dialog.showDialog(nameOf(channel))
    }

    private fun choose(titleResId: Int, channels: List<Channel>) {
        if (channels.isEmpty()) {
            MessageHelpers.showMessage(context, R.string.stillwater_parent_none)
            return
        }

        val dialog = AppDialogPresenter.instance(context)
        val selected = channels()

        dialog.appendCheckedCategory(context.getString(titleResId), channels.map { channel ->
            UiOptionItem.from(nameOf(channel), { option ->
                if (option.isSelected) add(channel) else change { it.removeFromHome(channel, list) }
            }, channel in selected)
        })
        dialog.showDialog(context.getString(titleResId))
    }

    /** Keeps the content if the channel is already there */
    private fun add(channel: Channel): Boolean {
        val isAdded = change { it.addToHome(list, channel, it.homeLists[list]?.get(channel) ?: if (list == HomeList.MUSIC) ChannelContent.POPULAR else ChannelContent.LATEST) }
        if (isAdded) {
            MessageHelpers.showMessage(context, context.getString(R.string.stillwater_list_added, nameOf(channel)))
        }
        return isAdded
    }

    private fun textOf(content: ChannelContent): Int = when (content) {
        ChannelContent.LATEST -> R.string.stillwater_content_latest
        ChannelContent.POPULAR -> R.string.stillwater_content_popular
        ChannelContent.PLAYLISTS -> R.string.stillwater_content_playlists
    }

    private fun nameOf(channel: Channel): String = channel.name ?: channel.id

    private fun button(dialog: AppDialogPresenter, titleResId: Int, onClick: () -> Unit) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(titleResId)) { onClick() })
    }

    private companion object {
        /** Offered to the parent. None of them is on until the parent picks it. */
        val FAMILY = listOf(
            Channel("UCONtPx56PSebXJOxbFv-2jQ", "Crash Course Kids"),
            Channel("UCDqgSnRMGVx3dP4sn3ATZMA", "Daniel Tiger's Neighbourhood"),
            Channel("UCtmFp04dn440gFbhCxYtJlQ", "Good News Guys"),
            Channel("UCQr37RLNViAkEwli9WiaUug", "Mister Rogers' Neighborhood"),
            Channel("UCXVCgDuD_QCkI7gTKU7-tpg", "Nat Geo Kids"),
            Channel("UCrNnk0wFBnCS1awGjq_ijGQ", "PBS KIDS"),
            Channel("UCEbM1vIWVubIANRR54YuS0g", "Saddleback Kids"),
            Channel("UCRFIPG2u1DxKLNuE3y2SjHA", "SciShow Kids"),
            Channel("UCmkgg5el8Fg3IX_baZyfSaQ", "Superbook"),
            Channel("UChddokv0fxIN3BS-KZpxFfA", "VeggieTales Official")
        )
    }
}
