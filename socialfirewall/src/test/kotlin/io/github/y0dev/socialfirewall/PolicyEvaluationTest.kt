package io.github.y0dev.socialfirewall

import io.github.y0dev.socialfirewall.filters.ContentFilter
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelContent
import io.github.y0dev.socialfirewall.model.ChannelIndex
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.HomeList
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.PolicyDecision.Verdict
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface
import io.github.y0dev.socialfirewall.policy.LocalSocialFirewall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyEvaluationTest {
    private val good = Channel(id('A'), "Good Channel")
    private val bad = Channel(id('B'), "Bad Channel")
    private val unlisted = id('C')
    private val policy = SocialFirewallPolicy(
        searchEnabled = true,
        approvedChannels = setOf(good),
        blockedChannels = setOf(bad)
    )

    @Test
    fun approvedChannelPlays() = check(policy, video(good.id), Surface.PLAYBACK, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)

    @Test
    fun blockedChannelIsRejectedOnEverySurface() {
        val open = policy.copy(
            recommendationsEnabled = true, autoplayEnabled = true, watchHistoryEnabled = true, unlistedChannelsAllowed = true
        )
        Surface.values().forEach { check(open, video(bad.id), it, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED) }
        assertTrue(firewall(open).evaluateChannel(bad.id).isBlocked)
    }

    @Test
    fun channelInBothListsIsBlocked() = check(
        policy.copy(approvedChannels = setOf(good, bad), unlistedChannelsAllowed = true),
        video(bad.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED
    )

    @Test
    fun unlistedChannelIsBlockedByDefault() {
        check(policy, video(unlisted), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        assertTrue(firewall(policy).evaluateChannel(unlisted).isBlocked)
    }

    @Test
    fun secondChannelOfAnArtistFollowsTheMainOne() {
        val song = video(unlisted)
        val other = id('D')

        check(policy, song.copy(artistChannelId = good.id), Surface.PLAYBACK, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
        check(policy, song.copy(artistChannelId = bad.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        // E.g. a guest video, or the page couldn't be loaded
        listOf(other, unlisted, null, "", "Good Channel").forEach {
            check(policy, song.copy(artistChannelId = it), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        }
        // A blocked second channel stays blocked, and nothing plays without an id
        check(policy, video(bad.id).copy(artistChannelId = good.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(policy, video(null).copy(artistChannelId = good.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_ID_MISSING)
        // The options of the approved channel apply too
        val strict = policy.copy(shortsEnabled = true, approvedChannels = setOf(good.copy(shortsBlocked = true, liveBlocked = true)))
        check(strict, song.copy(artistChannelId = good.id, isShorts = true), Surface.PLAYBACK, Verdict.BLOCKED, Reason.SHORTS_DISABLED)
        check(strict, song.copy(artistChannelId = good.id, isLive = true), Surface.PLAYBACK, Verdict.BLOCKED, Reason.LIVE_DISABLED)
    }

    @Test
    fun unlistedChannelPlaysIfTheParentAllowsIt() = check(
        policy.copy(unlistedChannelsAllowed = true),
        video(unlisted), Surface.PLAYBACK, Verdict.ALLOWED, Reason.UNLISTED_CHANNEL_ALLOWED
    )

    @Test
    fun newsStationOfAnotherCityPlaysWithoutApproval() {
        val station = Channel(unlisted, "Atlanta News")
        val news = policy.addNews(station, true).addCityNews(station, "Atlanta")

        // Only in one of the lists
        assertEquals(emptySet<Channel>(), news.localNews)
        assertEquals(mapOf("Boston" to setOf(station)), news.addCityNews(station, "Boston").cityNews)
        check(news, video(station.id), Surface.PLAYBACK, Verdict.ALLOWED, Reason.NEWS_STATION)
        check(news.copy(newsEnabled = false), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(news.block(station), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        assertEquals(emptyMap<String, Set<Channel>>(), news.removeNews(station).cityNews)
        check(news.removeNews(station), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
    }

    @Test
    fun newsStationPlaysWithoutApproval() {
        val station = Channel(unlisted, "Local 8 News")
        val news = policy.addNews(station, true)

        check(news, video(station.id), Surface.PLAYBACK, Verdict.ALLOWED, Reason.NEWS_STATION)
        check(news, video(null, station.name), Surface.HOME, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        // The exception is for the picked stations and not for everything that looks like news
        check(news, video(id('D'), station.name), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(news.copy(newsEnabled = false), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(news.block(station), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(news.copy(blockedChannels = setOf(station)), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(news.removeNews(station), video(station.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
    }

    @Test
    fun subscriptionsPlayOnlyIfTheParentAllowsThem() {
        val subscription = Channel(unlisted, "Subscribed Channel")
        val off = policy.copy(subscriptions = setOf(subscription, bad))
        val on = off.copy(subscriptionsEnabled = true)

        check(off, video(unlisted), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(off, video(null, subscription.name), Surface.LIBRARY, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(on, video(unlisted), Surface.PLAYBACK, Verdict.ALLOWED, Reason.SUBSCRIPTION)
        check(on, video(null, subscription.name), Surface.LIBRARY, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        check(on, video(null, subscription.name), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_ID_MISSING)
        check(on, video(bad.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        assertEquals(setOf(good, subscription), on.activeChannels)
    }

    @Test
    fun handleAfterTheNameIsIgnored() {
        check(policy, video(null, "Good Channel • @good"), Surface.HOME, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        check(policy, video(null, "Bad Channel • @bad"), Surface.HOME, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(policy, video(null, "Good Channel • Fans"), Surface.HOME, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        assertFalse(Channel.isSameName("@good", "@bad"))
    }

    @Test
    fun defaultPolicyPlaysNothing() {
        Surface.values().forEach {
            assertFalse(firewall(SocialFirewallPolicy()).evaluateContent(video(good.id), it).isAllowed)
        }
    }

    @Test
    fun nothingPlaysWithoutAChannelId() {
        listOf(policy, policy.copy(unlistedChannelsAllowed = true)).forEach {
            check(it, video(null, good.name), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_ID_MISSING)
        }
    }

    @Test
    fun nameNeverAllows() {
        val open = policy.copy(recommendationsEnabled = true, autoplayEnabled = true, watchHistoryEnabled = true)
        Surface.values().forEach { assertFalse(firewall(open).evaluateContent(video(null, good.name), it).isAllowed) }
    }

    @Test
    fun copiedNameIsRejectedOnceTheIdIsKnown() {
        check(policy, video(null, "  good\u00A0channel "), Surface.SEARCH, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        check(policy, video(unlisted, good.name), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
    }

    @Test
    fun searchHidesOtherNames() {
        check(policy, video(null, "Someone"), Surface.SEARCH, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(policy, video(null, null), Surface.SEARCH, Verdict.BLOCKED, Reason.CHANNEL_ID_MISSING)
        val open = policy.copy(unlistedChannelsAllowed = true)
        check(open, video(null, "Someone"), Surface.SEARCH, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        check(open, video(null, bad.name), Surface.SEARCH, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
    }

    @Test
    fun severalArtistsAreListedIfOneIsApproved() {
        listOf("Good Channel, Guest", "Good Channel and 2 more", "good channel & Guest", "Guest & Good Channel", "A, Good Channel and B").forEach { name ->
            assertTrue(name, !firewall(policy).evaluateContent(video(null, name), Surface.HOME).isBlocked)
            check(policy, video(null, name), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_ID_MISSING)
            check(policy, video(unlisted, name), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        }
        listOf("Guest, Other", "Good Channels, Guest", "Good Channel, Bad Channel", "Good Channel Fans", "Bad Channel, Good Channel").forEach { name ->
            assertTrue(name, firewall(policy).evaluateContent(video(null, name), Surface.HOME).isBlocked)
        }
    }

    @Test
    fun channelPageShowsItemsWithoutOwner() {
        check(policy, onPage(good.id), Surface.CHANNEL, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        check(policy, onPage(bad.id), Surface.CHANNEL, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(policy, onPage(unlisted), Surface.CHANNEL, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(policy, onPage(good.id).copy(channelName = "Guest"), Surface.CHANNEL, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(policy, onPage(good.id).copy(channelId = bad.id), Surface.CHANNEL, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
    }

    @Test
    fun disabledSurfacesBlockApprovedChannels() {
        val closed = policy.copy(searchEnabled = false)
        check(closed, video(good.id), Surface.SEARCH, Verdict.BLOCKED, Reason.SEARCH_DISABLED)
        check(closed, video(good.id), Surface.RECOMMENDATIONS, Verdict.BLOCKED, Reason.RECOMMENDATIONS_DISABLED)
        check(closed, video(good.id), Surface.AUTOPLAY, Verdict.BLOCKED, Reason.AUTOPLAY_DISABLED)
        check(closed, video(good.id), Surface.HISTORY, Verdict.BLOCKED, Reason.HISTORY_DISABLED)
        check(closed, video(good.id), Surface.HOME, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
    }

    @Test
    fun enabledRecommendationsStillRespectTheLists() {
        val open = policy.copy(recommendationsEnabled = true, autoplayEnabled = true)
        listOf(Surface.RECOMMENDATIONS, Surface.AUTOPLAY).forEach {
            check(open, video(good.id), it, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
            check(open, video(unlisted), it, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        }
    }

    @Test
    fun shorts() {
        val short = video(good.id).copy(isShorts = true)
        val enabled = policy.copy(shortsEnabled = true)
        check(policy, short, Surface.PLAYBACK, Verdict.BLOCKED, Reason.SHORTS_DISABLED)
        check(policy, video(null, good.name).copy(isShorts = true), Surface.SEARCH, Verdict.BLOCKED, Reason.SHORTS_DISABLED)
        check(enabled, short, Surface.PLAYBACK, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
        check(
            enabled.approve(Channel(good.id, good.name, shortsBlocked = true)),
            short, Surface.PLAYBACK, Verdict.BLOCKED, Reason.SHORTS_DISABLED
        )
    }

    @Test
    fun liveCanBeBlockedPerChannel() {
        val noLive = policy.approve(Channel(good.id, good.name, liveBlocked = true))
        check(noLive, video(good.id).copy(isLive = true), Surface.PLAYBACK, Verdict.BLOCKED, Reason.LIVE_DISABLED)
        check(noLive, video(good.id).copy(isLive = false), Surface.PLAYBACK, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
    }

    @Test
    fun deepLinks() {
        check(policy, video(null), Surface.DEEP_LINK, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        check(policy, video(bad.id), Surface.DEEP_LINK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(policy, video(unlisted), Surface.DEEP_LINK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED)
        check(policy, ContentMetadata(channelId = bad.id), Surface.DEEP_LINK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        check(policy, ContentMetadata(playlistId = "PL1"), Surface.DEEP_LINK, Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
    }

    @Test
    fun malformedContent() {
        check(policy, ContentMetadata(), Surface.HOME, Verdict.BLOCKED, Reason.MALFORMED_CONTENT)
        check(policy, ContentMetadata(videoId = " ", channelId = good.id), Surface.PLAYBACK, Verdict.BLOCKED, Reason.MALFORMED_CONTENT)
        listOf("", "@good", "UCshort", good.id + "x", good.id.lowercase()).forEach {
            check(policy, video(it), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_ID_MISSING)
            assertTrue(firewall(policy).evaluateChannel(it).isBlocked)
        }
    }

    @Test
    fun filterKeepsOrderAndDropsUnknownItems() {
        val filter = ContentFilter<String>(firewall(policy)) { if (it == "?") null else video(null, it) }
        val source = listOf("Good Channel", "Someone", "?", "Bad Channel", "good channel")
        assertEquals(listOf("Good Channel", "good channel"), filter.filter(source, Surface.SEARCH))
        assertEquals(5, source.size)
        assertEquals(emptyList<String>(), filter.filter(source, Surface.RECOMMENDATIONS))
    }

    @Test
    fun policyEditsKeepAChannelInOneList() {
        val blocked = policy.block(good)
        assertFalse(good in blocked.approvedChannels)
        assertTrue(good in blocked.blockedChannels)
        val renamed = blocked.approve(Channel(good.id, "New name"))
        assertEquals("New name", renamed.approvedChannels.single().name)
        assertFalse(good in renamed.blockedChannels)
        assertTrue(renamed.remove(good).approvedChannels.isEmpty())
    }

    @Test
    fun channelOfAHomeListIsApprovedUntilItIsBlocked() {
        val channel = Channel(unlisted, "Songs")
        val added = policy.addToHome(HomeList.MUSIC, channel, ChannelContent.POPULAR).addToHome(HomeList.FAMILY, channel, ChannelContent.LATEST)
        check(added, video(unlisted), Surface.PLAYBACK, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
        assertEquals(setOf(HomeList.FAMILY), added.removeFromHome(channel, HomeList.MUSIC).homeLists.keys)
        assertTrue(channel in added.removeFromHome(channel).approvedChannels)

        val blocked = added.block(channel)
        assertTrue(blocked.homeLists.isEmpty())
        check(blocked, video(unlisted), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_BLOCKED)
        assertTrue(added.remove(channel).homeLists.isEmpty())
        check(blocked.addToHome(HomeList.MUSIC, channel, ChannelContent.LATEST), video(unlisted), Surface.PLAYBACK, Verdict.ALLOWED, Reason.CHANNEL_APPROVED)
    }

    @Test
    fun homeListKeepsTheOptionsOfAnApprovedChannel() {
        val options = policy.approve(good.copy(shortsBlocked = true)).addToHome(HomeList.MUSIC, good, ChannelContent.LATEST)
        assertTrue(options.approvedChannels.single().shortsBlocked)
    }

    /** An import can contain anything */
    @Test
    fun homeListAloneDoesNotAllowAChannel() = check(
        policy.copy(homeLists = mapOf(HomeList.MUSIC to mapOf(Channel(unlisted) to ChannelContent.LATEST))),
        video(unlisted), Surface.PLAYBACK, Verdict.BLOCKED, Reason.CHANNEL_NOT_APPROVED
    )

    @Test
    fun indexFindsLikeTheComparison() {
        val twin = Channel(id('D'), "good  channel")
        val index = ChannelIndex(listOf(good, bad, twin, Channel(unlisted)))
        assertEquals(listOf(good), index.findAll(good.id, "Bad Channel"))
        assertEquals(listOf(good, twin), index.findAll(null, " GOOD\u00A0Channel • @good"))
        assertEquals(good, index.find("@good", "Good Channel"))
        assertTrue(index.findAll(null, null).isEmpty())
        assertTrue(index.findAll(null, " ").isEmpty())
        assertTrue(index.findAll(id('E'), "Good Channel").isEmpty())
    }

    private fun check(policy: SocialFirewallPolicy, content: ContentMetadata, surface: Surface, verdict: Verdict, reason: Reason) {
        val decision = firewall(policy).evaluateContent(content, surface)
        assertEquals("$surface", verdict, decision.verdict)
        assertEquals("$surface", reason, decision.reason)
    }

    private fun firewall(policy: SocialFirewallPolicy) = LocalSocialFirewall(MemoryStore(policy)) { throw it }

    private fun video(channelId: String?, name: String? = null) =
        ContentMetadata(videoId = "aqz-KE-bpKQ", channelId = channelId, channelName = name)

    private fun onPage(pageId: String) = video(null).copy(listedOnChannelId = pageId)
}
