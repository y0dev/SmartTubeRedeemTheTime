package io.github.y0dev.socialfirewall.evaluator

import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.PolicyDecision
import io.github.y0dev.socialfirewall.model.PolicyDecision.Companion.allowed
import io.github.y0dev.socialfirewall.model.PolicyDecision.Companion.blocked
import io.github.y0dev.socialfirewall.model.PolicyDecision.Companion.unverified
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface

/**
 * The rules, in order of precedence. The first one that applies decides:
 *
 * 1. the surface is turned off
 * 2. the content can't be identified at all
 * 3. it's a Short and those are turned off
 * 4. the channel is blocked
 * 5. the channel is approved (unless it's live and live is turned off for the channel)
 * 6. the channel is a subscription of the account and those are allowed
 * 7. the channel is a news station
 * 8. the channel is in no list, but it's a second channel of an artist: the rules apply to the main channel of the artist
 * 9. the channel is in no list
 *
 * Without a channel id nothing is ever allowed. See [evaluateWithoutId].
 */
internal class PolicyEvaluator(private val policy: SocialFirewallPolicy) {
    private val approved = policy.approvedChannels.associateBy { it.id }
    private val blocked = policy.blockedChannels.associateBy { it.id }
    private val active = policy.activeChannels.mapTo(HashSet()) { it.id }
    private val news = policy.activeNews.mapTo(HashSet()) { it.id }
    private val approvedNames = (policy.approvedChannels + policy.activeChannels + policy.activeNews).mapNotNullTo(HashSet()) { Channel.normalizeName(it.name) }
    private val blockedNames = policy.blockedChannels.mapNotNullTo(HashSet()) { Channel.normalizeName(it.name) }

    fun evaluate(content: ContentMetadata, surface: Surface): PolicyDecision {
        surfaceBlock(surface)?.let { return blocked(it) }

        val channelId = Channel.normalizeId(content.channelId)

        if (content.videoId.isNullOrBlank() && (surface == Surface.PLAYBACK || content.playlistId.isNullOrBlank() && channelId == null)) {
            return blocked(Reason.MALFORMED_CONTENT)
        }

        if (content.isShorts == true && !policy.shortsEnabled) {
            return blocked(Reason.SHORTS_DISABLED)
        }

        if (channelId == null) {
            return evaluateWithoutId(content, surface)
        }

        val decision = evaluateChannel(channelId)
        val artistId = Channel.normalizeId(content.artistChannelId)

        if (decision.reason == Reason.CHANNEL_NOT_APPROVED && artistId != null && artistId != channelId) {
            return evaluate(content.copy(channelId = artistId, artistChannelId = null), surface)
        }

        val channel = approved[channelId]

        return when {
            decision.isBlocked || channel == null -> decision
            channel.shortsBlocked && content.isShorts == true -> blocked(Reason.SHORTS_DISABLED)
            channel.liveBlocked && content.isLive == true -> blocked(Reason.LIVE_DISABLED)
            else -> decision
        }
    }

    fun evaluateChannel(channelId: String?): PolicyDecision {
        val id = Channel.normalizeId(channelId) ?: return blocked(Reason.CHANNEL_ID_MISSING)

        return when {
            id in blocked -> blocked(Reason.CHANNEL_BLOCKED)
            id in approved -> allowed(Reason.CHANNEL_APPROVED)
            id in active -> allowed(Reason.SUBSCRIPTION)
            id in news -> allowed(Reason.NEWS_STATION)
            policy.unlistedChannelsAllowed -> allowed(Reason.UNLISTED_CHANNEL_ALLOWED)
            else -> blocked(Reason.CHANNEL_NOT_APPROVED)
        }
    }

    /**
     * YouTube leaves the channel id out of most lists. The name (or the page) can only rule an item out,
     * or keep it as unverified. A copied name gets no further than the list.
     */
    private fun evaluateWithoutId(content: ContentMetadata, surface: Surface): PolicyDecision {
        if (surface == Surface.PLAYBACK) {
            return blocked(Reason.CHANNEL_ID_MISSING)
        }

        val name = Channel.normalizeName(content.channelName)

        if (name != null && name in blockedNames && name !in approvedNames) {
            return blocked(Reason.CHANNEL_BLOCKED)
        }

        // Only the video id is known, so there is nothing to judge before the player response
        if (surface == Surface.DEEP_LINK || policy.unlistedChannelsAllowed) {
            return unverified()
        }

        if (name != null) {
            return if (name in approvedNames || isOneOfSeveral(name, approvedNames) && !isOneOfSeveral(name, blockedNames)) unverified() else blocked(Reason.CHANNEL_NOT_APPROVED)
        }

        val pageId = Channel.normalizeId(content.listedOnChannelId) ?: return blocked(Reason.CHANNEL_ID_MISSING)
        val page = evaluateChannel(pageId)

        return if (page.isAllowed) unverified() else page
    }

    /**
     * E.g. "Owner and 2 more" or "Guest & Owner". The owner can be any of them. A name may contain the separators too.
     */
    private fun isOneOfSeveral(name: String, names: Set<String>): Boolean {
        val separators = SEPARATOR.findAll(name).take(MAX_ARTISTS).toList()
        val starts = listOf(0) + separators.map { it.range.last + 1 }
        val ends = separators.map { it.range.first } + name.length

        return starts.any { start -> ends.any { end -> start < end && name.substring(start, end) in names } }
    }

    private fun surfaceBlock(surface: Surface): Reason? = when (surface) {
        Surface.RECOMMENDATIONS -> Reason.RECOMMENDATIONS_DISABLED.takeUnless { policy.recommendationsEnabled }
        Surface.SEARCH -> Reason.SEARCH_DISABLED.takeUnless { policy.searchEnabled }
        Surface.AUTOPLAY -> Reason.AUTOPLAY_DISABLED.takeUnless { policy.autoplayEnabled }
        Surface.HISTORY -> Reason.HISTORY_DISABLED.takeUnless { policy.watchHistoryEnabled }
        Surface.HOME, Surface.CHANNEL, Surface.LIBRARY, Surface.DEEP_LINK, Surface.PLAYBACK -> null
    }

    private companion object {
        const val MAX_ARTISTS = 20
        val SEPARATOR = Regex(", | and | & ")
    }
}
