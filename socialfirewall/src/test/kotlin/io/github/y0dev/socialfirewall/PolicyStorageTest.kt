package io.github.y0dev.socialfirewall

import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface
import io.github.y0dev.socialfirewall.policy.LocalSocialFirewall
import io.github.y0dev.socialfirewall.storage.FilePolicyStore
import io.github.y0dev.socialfirewall.storage.PolicyCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PolicyStorageTest {
    @get:Rule
    val folder = TemporaryFolder()
    private lateinit var file: File
    private val errors = mutableListOf<Exception>()
    private val channel = Channel(id('A'), "Näme = 日本 # \\ : \n two", shortsBlocked = true, imageUrl = "https://example.com/a=b")
    private val policy = SocialFirewallPolicy(
        searchEnabled = true,
        watchHistoryEnabled = true,
        approvedChannels = setOf(channel),
        blockedChannels = setOf(Channel(id('B'), liveBlocked = true))
    )

    @Before
    fun setUp() {
        file = File(folder.root, "policy")
    }

    @Test
    fun firstStartUsesTheDefaultPolicy() {
        val firewall = firewall()
        assertTrue(firewall.isPolicyAvailable())
        assertEquals(SocialFirewallPolicy(), firewall.getCurrentPolicy())
        assertEquals(Reason.CHANNEL_NOT_APPROVED, play(firewall))
    }

    @Test
    fun policySurvivesARestart() {
        firewall().updatePolicy(SocialFirewallPolicy())
        firewall().updatePolicy(policy)

        val restarted = firewall()
        assertEquals(policy, restarted.getCurrentPolicy())
        val restored = restarted.getCurrentPolicy().approvedChannels.single()
        assertEquals(channel.name, restored.name)
        assertEquals(channel.imageUrl, restored.imageUrl)
        assertTrue(restored.shortsBlocked)
        assertFalse(restored.liveBlocked)
        assertTrue(restarted.getCurrentPolicy().blockedChannels.single().liveBlocked)
        assertEquals(Reason.CHANNEL_APPROVED, play(restarted))
        assertEquals(listOf("policy"), folder.root.list()!!.toList())
    }

    @Test
    fun editedFileBlocksEverything() {
        firewall().updatePolicy(policy)
        val text = file.readText()
        assertTrue(text.contains("unlisted=false"))
        file.writeText(text.replace("unlisted=false", "unlisted=true"))
        assertLocked()
    }

    @Test
    fun damagedFilesBlockEverything() {
        listOf("", "\n", "garbage", "00\nversion=1").forEach {
            file.writeText(it)
            assertLocked()
        }
    }

    @Test
    fun fileFromAnotherDeviceBlocksEverything() {
        FilePolicyStore(file, key(2)).save(policy)
        assertLocked()
    }

    @Test
    fun savingANewPolicyUnlocks() {
        file.writeText("garbage")
        val firewall = firewall()
        firewall.updatePolicy(policy)
        assertTrue(firewall.isPolicyAvailable())
        assertEquals(Reason.CHANNEL_APPROVED, play(firewall))
    }

    @Test
    fun failedSaveKeepsThePreviousPolicy() {
        val store = MemoryStore(policy)
        val firewall = LocalSocialFirewall(store) { errors.add(it) }
        store.isBroken = true
        assertRejected("save") {
            firewall.updatePolicy(policy.copy(unlistedChannelsAllowed = true))
        }
        assertEquals(policy, firewall.getCurrentPolicy())
    }

    @Test
    fun codecIsStrict() {
        val text = PolicyCodec.encode(policy)
        assertEquals(policy, PolicyCodec.decode(text))
        listOf(
            "version=1" to "version=2",
            "shorts=false" to "shorts=yes",
            "shorts=false" to "",
            "approved.count=1" to "approved.count=2",
            "approved.count=1" to "approved.count=x",
            "approved.0.id=UC" to "approved.0.id=@"
        ).forEach { (old, new) ->
            assertTrue(old, text.contains(old))
            assertRejected("$old -> $new") { PolicyCodec.decode(text.replace(old, new)) }
        }
        assertRejected("bad escape") { PolicyCodec.decode("\\uZZZZ") }
    }

    private fun assertLocked() {
        errors.clear()
        val firewall = firewall()
        assertFalse(firewall.isPolicyAvailable())
        assertEquals(1, errors.size)
        assertEquals(Reason.POLICY_UNAVAILABLE, play(firewall))
        assertEquals(Reason.POLICY_UNAVAILABLE, firewall.evaluateChannel(channel.id).reason)
    }

    private fun play(firewall: SocialFirewall) =
        firewall.evaluateContent(ContentMetadata(videoId = "aqz-KE-bpKQ", channelId = channel.id), Surface.PLAYBACK).reason

    private fun firewall() = LocalSocialFirewall(FilePolicyStore(file, key(1))) { errors.add(it) }
}
