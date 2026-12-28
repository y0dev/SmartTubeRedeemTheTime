package com.liskovsoft.smartyoutubetv2.common.stillwater

import com.liskovsoft.sharedutils.helpers.Helpers
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State
import com.liskovsoft.smartyoutubetv2.common.stillwater.WatchSync.Local
import io.github.y0dev.socialfirewall.SocialFirewall
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelIndex
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.policy.LocalSocialFirewall
import io.github.y0dev.socialfirewall.storage.PolicyStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WatchSyncTest {
    private val hour = 3_600_000L

    @Test
    fun startedOnAnotherDevice() {
        assertEquals(true, WatchSync.isNewer(40, null, null))
        assertEquals(false, WatchSync.isNewer(100, null, null)) // nothing to continue
    }

    @Test
    fun watchedFurtherOnAnotherDevice() {
        assertEquals(true, WatchSync.isNewer(60, Local(40, null), 40))
        assertEquals(true, WatchSync.isNewer(60, Local(40, hour), 40))
        assertEquals(true, WatchSync.isNewer(20, Local(40, hour), 40)) // rewound
        assertEquals(true, WatchSync.isNewer(100, Local(40, null), 40)) // finished
        assertEquals(true, WatchSync.isNewer(60, Local(40, null), null)) // the first sync
        assertEquals(true, WatchSync.isNewer(100, Local(40, hour), null)) // finished there, started here after the last sync
    }

    @Test
    fun positionOfThisDeviceIsKept() {
        assertEquals(false, WatchSync.isNewer(40, Local(60, hour), 40)) // e.g. was offline
        assertEquals(false, WatchSync.isNewer(40, Local(60, null), 40)) // same, after a restart
        assertEquals(false, WatchSync.isNewer(40, Local(60, 5_000), 20)) // still being sent
        assertEquals(false, WatchSync.isNewer(40, Local(60, hour), null)) // watched here before the first sync
        assertEquals(false, WatchSync.isNewer(41, Local(40, null), 10)) // rounding
        assertEquals(false, WatchSync.isNewer(100, Local(96, null), 40)) // both finished
    }

    @Test
    fun missingPositionsAreSentOnce() {
        fun needs(local: Local, remote: Int?, synced: Int? = null, isPending: Boolean = false) = WatchSync.needsSending(local, remote, synced, isPending)

        assertEquals(true, needs(Local(40, null), null))
        assertEquals(true, needs(Local(60, hour), 40)) // was offline
        assertEquals(true, needs(Local(60, hour), null, 40))
        assertEquals(false, needs(Local(40, null), 41))
        assertEquals(false, needs(Local(40, null), null, 40)) // the user has removed it from the history
        assertEquals(false, needs(Local(40, 5_000), null)) // still being sent by the player
        assertEquals(false, needs(Local(1, null), null))
        assertEquals(false, needs(Local(100, null), null)) // old finished videos
    }

    @Test
    fun finishedVideoIsSentUntilItArrives() {
        assertEquals(true, WatchSync.needsSending(Local(100, 5_000), 40, 40, true))
        assertEquals(true, WatchSync.needsSending(Local(100, null), null, null, true))
        assertEquals(true, WatchSync.needsSending(Local(100, null), 40, 40, false))
        assertEquals(false, WatchSync.needsSending(Local(100, null), 100, null, true))
    }

    @Test
    fun orderIsKeptAfterSending() {
        fun select(items: String, missing: String) =
            WatchSync.selectForSending(items.map { it to Local(if (it.isUpperCase()) 100 else 40, null) }) { it.first in missing }.map { it.first }.joinToString("")

        assertEquals("cba", select("abcd", "c")) // the newest is sent last
        assertEquals("a", select("abcd", "a"))
        assertEquals("", select("abcd", ""))
        assertEquals("ca", select("aBcd", "c")) // finished ones aren't sent again
        assertEquals("Ba", select("aBcd", "B"))
        assertEquals("", select("abcdefghijklmnopqrstuvw", "w"))
    }

    @Test
    fun onlyTheLastPositionOfAVideoIsKept() {
        fun state(id: String, label: String?, positionMs: Long) =
            State(Video().apply { videoId = id; channelId = id('a'); badge = label }, positionMs, 100)
        val states = Helpers.createSafeLRUList<State>(10)
        listOf(state("a", "5:00", 10), state("b", "5:00", 20), state("a", "4 min left", 30)).forEach { states.add(it) }

        assertEquals(3, states.size)
        WatchSync.dropOutdated(states)
        assertEquals(listOf("b" to 20L, "a" to 30L), states.map { it.video.videoId to it.positionMs })
    }

    @Test
    fun orderOfTheAccountIsUsed() {
        fun sort(items: String, history: String, later: String = "") =
            WatchSync.sort(items.map { it.toString() }, history.map { it.toString() }, { it }) { it in later }.joinToString("")

        assertEquals("cab", sort("abc", "cab"))
        assertEquals("cabx", sort("abxc", "cab")) // x isn't in the history
        assertEquals("xcab", sort("xabc", "cab"))
        assertEquals("bca", sort("abc", "cab", "b"))
        assertEquals("abc", sort("abc", ""))
    }

    @Test
    fun onlyListedChannelsAreAdded() {
        val good = Channel(id('a'), "Good and Kind")
        val bad = Channel(id('b'), "Bad")
        val policy = SocialFirewallPolicy(approvedChannels = setOf(good), blockedChannels = setOf(bad))
        val firewall: SocialFirewall = LocalSocialFirewall(object : PolicyStore {
            override fun load() = policy
            override fun save(policy: SocialFirewallPolicy) = Unit
        }) { throw it }
        fun find(channelId: String?, author: String?) = WatchSync.findChannelId(Video().apply {
            videoId = "abcdefghijk"
            this.channelId = channelId
            this.author = author
        }, firewall, ChannelIndex(policy.activeChannels))

        assertEquals(good.id, find(good.id, null))
        assertEquals(good.id, find(null, "Good and Kind"))
        assertEquals(good.id, find(null, "Good and Kind, Guest"))
        assertEquals(good.id, find(id('v'), "Good and Kind")) // the second channel of an artist
        assertEquals(null, find(bad.id, "Good and Kind"))
        assertEquals(null, find(null, "Bad"))
        assertEquals(null, find(id('c'), "Other"))
        assertEquals(null, find(null, null))
    }

    private fun id(char: Char) = "UC" + char.toString().repeat(22)
}
