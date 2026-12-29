package io.github.y0dev.socialfirewall.storage

import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelContent
import io.github.y0dev.socialfirewall.model.HomeList
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties

/**
 * Text form of the policy. Strict: a missing or odd value is an error and never falls back to a default.
 */
internal object PolicyCodec {
    /** 1: without the "continue" flag and the news, 2: without the subscriptions, 3: without the news of other cities, 4: without the lists of the home page, 5: without the categories, 6: without the end screen */
    private const val VERSION = 7
    private const val APPROVED = "approved"
    private const val BLOCKED = "blocked"
    private const val LOCAL_NEWS = "localNews"
    private const val NATIONAL_NEWS = "nationalNews"
    private const val SUBSCRIPTIONS = "subscriptions"
    private const val CITIES = "cities"
    private const val CATEGORIES = "categories"
    private val HOME_LISTS = mapOf(HomeList.MUSIC to "music", HomeList.FAMILY to "family")

    fun encode(policy: SocialFirewallPolicy): String {
        val data = Properties()
        data["version"] = VERSION.toString()
        data["recommendations"] = policy.recommendationsEnabled.toString()
        data["shorts"] = policy.shortsEnabled.toString()
        data["search"] = policy.searchEnabled.toString()
        data["autoplay"] = policy.autoplayEnabled.toString()
        data["endScreen"] = policy.endScreenEnabled.toString()
        data["history"] = policy.watchHistoryEnabled.toString()
        data["continue"] = policy.continueWatchingEnabled.toString()
        data["news"] = policy.newsEnabled.toString()
        data["subscribed"] = policy.subscriptionsEnabled.toString()
        data["unlisted"] = policy.unlistedChannelsAllowed.toString()
        encodeChannels(data, APPROVED, policy.approvedChannels)
        encodeChannels(data, BLOCKED, policy.blockedChannels)
        encodeChannels(data, LOCAL_NEWS, policy.localNews)
        encodeChannels(data, NATIONAL_NEWS, policy.nationalNews)
        encodeChannels(data, SUBSCRIPTIONS, policy.subscriptions)
        encodeGroups(data, CITIES, policy.cityNews)
        encodeGroups(data, CATEGORIES, policy.categories)
        HOME_LISTS.forEach { (list, key) ->
            val channels = policy.homeLists[list].orEmpty()
            encodeChannels(data, key, channels.keys)
            channels.values.forEachIndexed { index, content -> data["$key.$index.content"] = content.name.lowercase() }
        }
        return StringWriter().also { data.store(it, null) }.toString()
    }

    @Throws(PolicyStorageException::class)
    fun decode(text: String): SocialFirewallPolicy = try {
        val data = Properties().apply { load(StringReader(text)) }
        val version = data.required("version").toInt()
        require(version in 1..VERSION) { "Unknown policy version" }

        SocialFirewallPolicy(
            recommendationsEnabled = data.flag("recommendations"),
            shortsEnabled = data.flag("shorts"),
            searchEnabled = data.flag("search"),
            autoplayEnabled = data.flag("autoplay"),
            endScreenEnabled = version < 7 || data.flag("endScreen"),
            watchHistoryEnabled = data.flag("history"),
            continueWatchingEnabled = version < 2 || data.flag("continue"),
            newsEnabled = version < 2 || data.flag("news"),
            subscriptionsEnabled = version >= 3 && data.flag("subscribed"),
            unlistedChannelsAllowed = data.flag("unlisted"),
            approvedChannels = decodeChannels(data, APPROVED),
            blockedChannels = decodeChannels(data, BLOCKED),
            localNews = if (version < 2) emptySet() else decodeChannels(data, LOCAL_NEWS),
            nationalNews = if (version < 2) emptySet() else decodeChannels(data, NATIONAL_NEWS),
            subscriptions = if (version < 3) emptySet() else decodeChannels(data, SUBSCRIPTIONS),
            cityNews = if (version < 4) emptyMap() else decodeGroups(data, CITIES),
            homeLists = if (version < 5) emptyMap() else decodeHomeLists(data),
            categories = if (version < 6) emptyMap() else decodeGroups(data, CATEGORIES)
        )
    } catch (e: IllegalArgumentException) {
        throw PolicyStorageException("Malformed policy", e)
    }

    private fun encodeGroups(data: Properties, key: String, groups: Map<String, Set<Channel>>) {
        data["$key.count"] = groups.size.toString()
        groups.entries.forEachIndexed { index, (name, channels) ->
            data["$key.$index.name"] = name
            encodeChannels(data, "$key.$index", channels)
        }
    }

    private fun decodeGroups(data: Properties, key: String): Map<String, Set<Channel>> =
        (0 until data.required("$key.count").toInt()).associate { index ->
            data.required("$key.$index.name") to decodeChannels(data, "$key.$index")
        }

    private fun decodeHomeLists(data: Properties): Map<HomeList, Map<Channel, ChannelContent>> = HOME_LISTS.mapValues { (_, key) ->
        decodeChannels(data, key).withIndex().associate { (index, channel) -> channel to data.content("$key.$index.content") }
    }.filterValues { it.isNotEmpty() }

    private fun encodeChannels(data: Properties, list: String, channels: Set<Channel>) {
        data["$list.count"] = channels.size.toString()
        channels.forEachIndexed { index, channel ->
            data["$list.$index.id"] = channel.id
            channel.name?.let { data["$list.$index.name"] = it }
            channel.imageUrl?.let { data["$list.$index.image"] = it }
            data["$list.$index.shortsBlocked"] = channel.shortsBlocked.toString()
            data["$list.$index.liveBlocked"] = channel.liveBlocked.toString()
        }
    }

    private fun decodeChannels(data: Properties, list: String): Set<Channel> =
        (0 until data.required("$list.count").toInt()).mapTo(LinkedHashSet()) { index ->
            Channel(
                data.required("$list.$index.id"),
                data.getProperty("$list.$index.name"),
                data.flag("$list.$index.shortsBlocked"),
                data.flag("$list.$index.liveBlocked"),
                data.getProperty("$list.$index.image")
            )
        }

    private fun Properties.required(key: String): String = requireNotNull(getProperty(key)) { "Missing $key" }

    private fun Properties.content(key: String): ChannelContent = required(key).let { value ->
        requireNotNull(ChannelContent.values().firstOrNull { it.name.lowercase() == value }) { "Unknown $key" }
    }

    private fun Properties.flag(key: String): Boolean = required(key).toBooleanStrict()
}
