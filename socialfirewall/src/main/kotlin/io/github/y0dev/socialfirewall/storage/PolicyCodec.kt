package io.github.y0dev.socialfirewall.storage

import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties

/**
 * Text form of the policy. Strict: a missing or odd value is an error and never falls back to a default.
 */
internal object PolicyCodec {
    private const val VERSION = "2"
    /** Without the "continue" flag and the news */
    private const val VERSION_1 = "1"
    private const val APPROVED = "approved"
    private const val BLOCKED = "blocked"
    private const val LOCAL_NEWS = "localNews"
    private const val NATIONAL_NEWS = "nationalNews"

    fun encode(policy: SocialFirewallPolicy): String {
        val data = Properties()
        data["version"] = VERSION
        data["recommendations"] = policy.recommendationsEnabled.toString()
        data["shorts"] = policy.shortsEnabled.toString()
        data["search"] = policy.searchEnabled.toString()
        data["autoplay"] = policy.autoplayEnabled.toString()
        data["history"] = policy.watchHistoryEnabled.toString()
        data["continue"] = policy.continueWatchingEnabled.toString()
        data["news"] = policy.newsEnabled.toString()
        data["unlisted"] = policy.unlistedChannelsAllowed.toString()
        encodeChannels(data, APPROVED, policy.approvedChannels)
        encodeChannels(data, BLOCKED, policy.blockedChannels)
        encodeChannels(data, LOCAL_NEWS, policy.localNews)
        encodeChannels(data, NATIONAL_NEWS, policy.nationalNews)
        return StringWriter().also { data.store(it, null) }.toString()
    }

    @Throws(PolicyStorageException::class)
    fun decode(text: String): SocialFirewallPolicy = try {
        val data = Properties().apply { load(StringReader(text)) }
        val version = data.getProperty("version")
        require(version == VERSION || version == VERSION_1) { "Unknown policy version" }

        SocialFirewallPolicy(
            recommendationsEnabled = data.flag("recommendations"),
            shortsEnabled = data.flag("shorts"),
            searchEnabled = data.flag("search"),
            autoplayEnabled = data.flag("autoplay"),
            watchHistoryEnabled = data.flag("history"),
            continueWatchingEnabled = version == VERSION_1 || data.flag("continue"),
            newsEnabled = version == VERSION_1 || data.flag("news"),
            unlistedChannelsAllowed = data.flag("unlisted"),
            approvedChannels = decodeChannels(data, APPROVED),
            blockedChannels = decodeChannels(data, BLOCKED),
            localNews = if (version == VERSION_1) emptySet() else decodeChannels(data, LOCAL_NEWS),
            nationalNews = if (version == VERSION_1) emptySet() else decodeChannels(data, NATIONAL_NEWS)
        )
    } catch (e: IllegalArgumentException) {
        throw PolicyStorageException("Malformed policy", e)
    }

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

    private fun Properties.flag(key: String): Boolean = required(key).toBooleanStrict()
}
