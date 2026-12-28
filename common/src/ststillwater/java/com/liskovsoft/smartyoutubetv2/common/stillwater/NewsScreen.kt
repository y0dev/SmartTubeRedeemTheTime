package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy

/**
 * Lets the parent pick the news stations. They are an exception to the list of approved channels.
 */
internal class NewsScreen(
    private val context: Context,
    private val policy: () -> SocialFirewallPolicy,
    /** Saves the policy, returns false if it failed */
    private val change: ((SocialFirewallPolicy) -> SocialFirewallPolicy) -> Boolean
) {
    fun show(onFinish: () -> Unit) {
        val dialog = AppDialogPresenter.instance(context)

        button(dialog, R.string.stillwater_news_add_local) {
            AddChannel.searchNews(context, R.string.stillwater_news_add_local, R.string.stillwater_news_add_local_hint) { showResults(it, true) }
        }
        button(dialog, R.string.stillwater_news_local) {
            val stations = policy().localNews.sortedBy { it.name }
            if (stations.isEmpty()) {
                MessageHelpers.showMessage(context, R.string.stillwater_news_none)
            } else {
                showStations(R.string.stillwater_news_local, stations.map { AddChannel.Result(it, null) }, true)
            }
        }
        button(dialog, R.string.stillwater_news_add_city) {
            AddChannel.searchCity(context) { city, results -> showCity(existingCity(city), results) }
        }
        button(dialog, R.string.stillwater_news_cities) { showCities() }
        button(dialog, R.string.stillwater_news_national) {
            val stations = (policy().nationalNews + StillwaterNews.NATIONAL).sortedBy { it.name?.lowercase() }
            showStations(R.string.stillwater_news_national, stations.map { AddChannel.Result(it, null) }, false)
        }
        button(dialog, R.string.stillwater_news_add_national) {
            AddChannel.searchNews(context, R.string.stillwater_news_add_national, R.string.stillwater_news_add_national_hint) { showResults(it, false) }
        }

        dialog.showDialog(context.getString(R.string.stillwater_news_stations), onFinish)
    }

    private fun showCities() {
        val cities = policy().cityNews.toSortedMap(String.CASE_INSENSITIVE_ORDER)

        if (cities.isEmpty()) {
            MessageHelpers.showMessage(context, R.string.stillwater_news_cities_none)
            return
        }

        val dialog = AppDialogPresenter.instance(context)
        cities.forEach { (city, stations) ->
            val count = context.resources.getQuantityString(R.plurals.stillwater_policy_news, stations.size, stations.size)
            dialog.appendSingleButton(UiOptionItem.from("$city: $count") {
                showCity(city, policy().cityNews[city].orEmpty().ifEmpty { stations }.sortedBy { it.name }.map { AddChannel.Result(it, null) })
            })
        }
        dialog.showDialog(context.getString(R.string.stillwater_news_cities))
    }

    /** Keeps the spelling that is already used */
    private fun existingCity(city: String): String = policy().cityNews.keys.firstOrNull { it.equals(city, ignoreCase = true) } ?: city

    private fun showCity(city: String, stations: List<AddChannel.Result>) =
        showStations(context.getString(R.string.stillwater_news_city, city), stations, policy().cityNews[city].orEmpty()) { it, station -> it.addCityNews(station, city) }

    private fun showResults(results: List<AddChannel.Result>, isLocal: Boolean) =
        showStations(if (isLocal) R.string.stillwater_news_add_local else R.string.stillwater_news_add_national, results, isLocal)

    private fun showStations(titleResId: Int, stations: List<AddChannel.Result>, isLocal: Boolean) {
        val current = policy()
        showStations(context.getString(titleResId), stations, if (isLocal) current.localNews else current.nationalNews) { it, station -> it.addNews(station, isLocal) }
    }

    private fun showStations(
        title: String, stations: List<AddChannel.Result>, selected: Set<Channel>, add: (SocialFirewallPolicy, Channel) -> SocialFirewallPolicy
    ) {
        val dialog = AppDialogPresenter.instance(context)

        dialog.appendCheckedCategory(title, stations.map { station ->
            UiOptionItem.from(station.channel.name ?: station.channel.id, station.info, { option ->
                change { if (option.isSelected) add(it, station.channel) else it.removeNews(station.channel) }
            }, station.channel in selected)
        })
        dialog.showDialog(title)
    }

    private fun button(dialog: AppDialogPresenter, titleResId: Int, onClick: () -> Unit) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(titleResId)) { onClick() })
    }
}
