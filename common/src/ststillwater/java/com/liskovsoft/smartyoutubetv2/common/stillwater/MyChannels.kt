package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy

/**
 * The page with all channels: favorites with a star, and the filters above the page.
 *
 * The favorites only change the order, so anyone can pick them and they aren't a part of the policy. The categories
 * belong to the parent, see [CategoryScreen]. Neither of them decides what can be watched.
 */
object MyChannels {
    const val STAR = "\u2605"
    private const val PREFS = "stillwater_channels"
    private const val FAVORITES = "favorites"

    /** @param key null: all channels, [STAR]: the favorites, otherwise the name of a category */
    class Filter(@JvmField val key: String?, @JvmField val title: String)

    /** Starts with all channels again after a restart */
    @JvmStatic
    var selectedFilter: String? = null

    @JvmStatic
    fun getFilters(context: Context): List<Filter> {
        val names = Stillwater.firewall?.getCurrentPolicy()?.categories.orEmpty().keys.sortedWith(String.CASE_INSENSITIVE_ORDER)
        val filters = listOf(
            Filter(null, context.getString(R.string.stillwater_filter_all)),
            Filter(STAR, STAR + " " + context.getString(R.string.stillwater_filter_favorites))
        ) + names.map { Filter(it, it) }

        // The category could be removed by the parent
        if (filters.none { it.key == selectedFilter }) {
            selectedFilter = null
        }

        return filters
    }

    internal fun load(policy: SocialFirewallPolicy): List<Channel> = select(policy, selectedFilter, favorites())

    /** By name, the favorites are first. Only contains the channels that can be watched. */
    internal fun select(policy: SocialFirewallPolicy, filter: String?, favorites: Set<String>): List<Channel> {
        val active = policy.activeChannels
        val category = policy.categories[filter]

        return active
            .filter { channel ->
                when {
                    filter == null || filter != STAR && category == null -> true
                    category != null -> channel in category
                    else -> channel.id in favorites
                }
            }
            .sortedWith(compareBy<Channel> { it.id !in favorites }.thenBy { it.name?.trim()?.lowercase() ?: it.id })
    }

    internal fun favorites(): Set<String> = prefs()?.getStringSet(FAVORITES, null).orEmpty()

    private fun setFavorite(id: String, isFavorite: Boolean) {
        // NOTE: The returned set shouldn't be changed
        prefs()?.edit()?.putStringSet(FAVORITES, if (isFavorite) favorites() + id else favorites() - id)?.apply()
    }

    private fun prefs() = GlobalPreferences.context()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** For the menu of a channel (hold OK) */
    internal fun appendMenu(context: Context, video: Video, dialog: AppDialogPresenter) {
        val id = Channel.normalizeId(video.channelId) ?: return
        val channel = Stillwater.firewall?.getCurrentPolicy()?.activeChannels?.firstOrNull { it.id == id } ?: return

        if (video.hasVideo()) {
            return
        }

        val isFavorite = id in favorites()
        dialog.appendSingleButton(UiOptionItem.from(context.getString(if (isFavorite) R.string.stillwater_favorite_remove else R.string.stillwater_favorite_add)) {
            setFavorite(id, !isFavorite)
            MessageHelpers.showMessage(context, context.getString(
                if (isFavorite) R.string.stillwater_favorite_removed else R.string.stillwater_favorite_added, channel.name ?: id))
            dialog.closeDialog()
            ParentScreen.refresh(context)
        })
        dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.stillwater_categories_choose)) {
            ParentScreen.openCategories(context, channel)
        })
    }
}
