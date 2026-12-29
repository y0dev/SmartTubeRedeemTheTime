package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy

/**
 * Lets the parent sort the channels into categories. They are the filters of the page with all channels, see [MyChannels].
 */
internal class CategoryScreen(
    private val context: Context,
    private val policy: () -> SocialFirewallPolicy,
    /** Saves the policy, returns false if it failed */
    private val change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean
) {
    fun show() {
        val dialog = AppDialogPresenter.instance(context)
        val categories = policy().categories.toSortedMap(String.CASE_INSENSITIVE_ORDER)

        categories.forEach { (name, channels) ->
            dialog.appendSingleButton(UiOptionItem.from("$name (${channels.size})") { showCategory(name) })
        }
        SUGGESTED.map { context.getString(it) }.filter { it !in categories }.forEach { name ->
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.stillwater_categories_add_name, name)) { showChannels(name) })
        }
        button(dialog, R.string.stillwater_categories_add) { askName { showChannels(it) } }

        dialog.showDialog(context.getString(R.string.stillwater_categories))
    }

    private fun showCategory(name: String) {
        val dialog = AppDialogPresenter.instance(context)
        button(dialog, R.string.stillwater_subscriptions_choose) { showChannels(name) }
        button(dialog, R.string.stillwater_categories_remove) {
            if (change { it.removeCategory(name) }) {
                MessageHelpers.showMessage(context, context.getString(R.string.stillwater_channel_removed, name))
                dialog.goBack()
            }
        }
        dialog.showDialog(name)
    }

    private fun showChannels(name: String) {
        val channels = policy().activeChannels.sortedBy { it.name?.lowercase() ?: it.id }

        if (channels.isEmpty()) {
            MessageHelpers.showMessage(context, R.string.stillwater_parent_none)
            return
        }

        val dialog = AppDialogPresenter.instance(context)
        val selected = policy().categories[name].orEmpty()
        dialog.appendCheckedCategory(name, channels.map { channel -> option(channel.name ?: channel.id, channel, name, channel in selected) })
        dialog.showDialog(name)
    }

    /** All categories of one channel */
    fun showChannel(channel: Channel) {
        val dialog = AppDialogPresenter.instance(context)
        val categories = policy().categories
        val names = (categories.keys + SUGGESTED.map { context.getString(it) }).distinctBy { it.lowercase() }.sortedWith(String.CASE_INSENSITIVE_ORDER)

        button(dialog, R.string.stillwater_categories_add) {
            askName { name ->
                if (change { it.addToCategory(channel, name) }) {
                    MessageHelpers.showMessage(context, context.getString(R.string.stillwater_categories_added, name))
                }
            }
        }
        dialog.appendCheckedCategory(context.getString(R.string.stillwater_categories), names.map { name ->
            option(name, channel, name, channel in categories[name].orEmpty())
        })
        dialog.showDialog(channel.name ?: channel.id) { ParentScreen.refresh(context) }
    }

    private fun option(title: String, channel: Channel, category: String, isSelected: Boolean) = UiOptionItem.from(title, { option ->
        change { if (option.isSelected) it.addToCategory(channel, category) else it.removeFromCategory(channel, category) }
    }, isSelected)

    private fun askName(onName: (String) -> Unit) = SimpleEditDialog.show(
        PinDialog.topContext(context), context.getString(R.string.stillwater_categories_add), context.getString(R.string.stillwater_categories_hint), null
    ) { text ->
        val name = toName(text)

        if (name == null) {
            MessageHelpers.showLongMessage(context, R.string.stillwater_categories_hint)
        } else {
            onName(policy().categories.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name)
        }

        name != null
    }

    private fun button(dialog: AppDialogPresenter, titleResId: Int, onClick: () -> Unit) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(titleResId)) { onClick() })
    }

    companion object {
        private const val MAX_LENGTH = 24
        private val SUGGESTED = listOf(
            R.string.stillwater_category_sermons, R.string.stillwater_category_music, R.string.stillwater_category_kids,
            R.string.stillwater_category_learning, R.string.stillwater_category_news
        )

        /** The keyboard of a TV starts with small letters. Returns null if the name doesn't fit on a button. */
        internal fun toName(text: String): String? = text.trim().replace(Regex("\\s+"), " ")
            .takeIf { name -> name.length <= MAX_LENGTH && name.any { it.isLetterOrDigit() } }
            ?.replaceFirstChar { it.uppercase() }
    }
}
