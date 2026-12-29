package io.github.y0dev.socialfirewall

import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.ChannelContent
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.HomeList
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface
import io.github.y0dev.socialfirewall.policy.LocalSocialFirewall
import io.github.y0dev.socialfirewall.storage.FilePolicyStore
import io.github.y0dev.socialfirewall.storage.PolicyBackup
import io.github.y0dev.socialfirewall.storage.PolicyCodec
import io.github.y0dev.socialfirewall.storage.PolicyStorageException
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
    fun continueWatchingIsSaved() {
        firewall().updatePolicy(policy.copy(continueWatchingEnabled = false))
        assertFalse(firewall().getCurrentPolicy().continueWatchingEnabled)
    }

    @Test
    fun endScreenIsSaved() {
        assertTrue(firewall().getCurrentPolicy().endScreenEnabled)
        firewall().updatePolicy(policy.copy(endScreenEnabled = false))
        assertFalse(firewall().getCurrentPolicy().endScreenEnabled)
    }

    @Test
    fun newsStationsAreSaved() {
        val local = Channel("UC" + "l".repeat(22), "Local 8")
        val national = Channel("UC" + "n".repeat(22), "National")
        firewall().updatePolicy(policy.addNews(local, true).addNews(national, false).copy(newsEnabled = false))

        val saved = firewall().getCurrentPolicy()
        assertEquals(setOf(local), saved.localNews)
        assertEquals(setOf(national), saved.nationalNews)
        assertFalse(saved.newsEnabled)
    }

    @Test
    fun newsOfOtherCitiesAreSaved() {
        val first = Channel("UC" + "a".repeat(22), "Atlanta 1")
        val second = Channel("UC" + "b".repeat(22), "Atlanta 2")
        val other = Channel("UC" + "c".repeat(22), "São Paulo 1")
        firewall().updatePolicy(policy.addCityNews(first, "Atlanta").addCityNews(second, "atlanta ").addCityNews(other, "São Paulo"))

        val saved = firewall().getCurrentPolicy()
        assertEquals(mapOf("Atlanta" to setOf(first, second), "São Paulo" to setOf(other)), saved.cityNews)
        assertEquals("Atlanta 2", saved.cityNews.getValue("Atlanta").last().name)
    }

    @Test
    fun homeListsAreSaved() {
        val music = Channel("UC" + "m".repeat(22), "Songs")
        val saved = policy.addToHome(HomeList.MUSIC, music, ChannelContent.PLAYLISTS)
            .addToHome(HomeList.MUSIC, channel, ChannelContent.POPULAR)
            .addToHome(HomeList.FAMILY, music, ChannelContent.LATEST)
        firewall().updatePolicy(saved)

        val lists = firewall().getCurrentPolicy().homeLists
        assertEquals(mapOf(music to ChannelContent.PLAYLISTS, channel to ChannelContent.POPULAR), lists[HomeList.MUSIC])
        assertEquals(mapOf(music to ChannelContent.LATEST), lists[HomeList.FAMILY])

        val text = PolicyCodec.encode(saved)
        assertRejected("unknown content") { PolicyCodec.decode(text.replace("music.0.content=playlists", "music.0.content=all")) }
        assertRejected("missing content") { PolicyCodec.decode(text.replace("music.0.content=playlists", "")) }
    }

    @Test
    fun categoriesAreSaved() {
        val music = Channel("UC" + "m".repeat(22), "Songs")
        val saved = policy.addToCategory(channel, "Sermons").addToCategory(music, "sermons ").addToCategory(music, "Música")
        firewall().updatePolicy(saved)

        val categories = firewall().getCurrentPolicy().categories
        assertEquals(mapOf("Sermons" to setOf(channel, music), "Música" to setOf(music)), categories)
        assertEquals("Songs", categories.getValue("Música").single().name)
        assertRejected("missing name") { PolicyCodec.decode(PolicyCodec.encode(saved).replace("categories.0.name=Sermons", "")) }
    }

    @Test
    fun policiesOfThePreviousVersionsAreRead() {
        val new7 = listOf("endScreen=")
        val new6 = new7 + "categories.count="
        val new5 = new6 + listOf("music.count=", "family.count=")
        val new4 = new5 + "cities.count="
        val new3 = listOf("subscribed=", "subscriptions.count=")
        val new2 = listOf("continue=", "news=", "localNews.count=", "nationalNews.count=")

        mapOf("version=6" to new7, "version=5" to new6, "version=4" to new5, "version=3" to new4, "version=2" to new4 + new3, "version=1" to new4 + new3 + new2).forEach { (version, missing) ->
            val old = PolicyCodec.encode(policy).lines()
                .filterNot { line -> missing.any { line.startsWith(it) } }
                .joinToString("\n") { if (it == "version=7") version else it }

            assertEquals(policy, PolicyCodec.decode(old))
        }
    }

    @Test
    fun backupIsTheSameOnAnotherDevice() {
        val station = Channel("UC" + "z".repeat(22), "São Paulo 1")
        val full = policy.copy(subscriptionsEnabled = true, subscriptions = setOf(channel)).addCityNews(station, "São Paulo")
        val restored = PolicyBackup.import(PolicyBackup.export(full))

        assertEquals(full, restored)
        assertEquals("São Paulo 1", restored.cityNews.getValue("São Paulo").single().name)
        listOf("", "hello", PolicyBackup.export(full).take(200)).forEach { text ->
            assertRejected(text) { PolicyBackup.import(text) }
        }
    }

    @Test
    fun subscriptionsAreSaved() {
        val subscription = Channel("UC" + "s".repeat(22), "Subscription")
        firewall().updatePolicy(policy.copy(subscriptionsEnabled = true, subscriptions = setOf(subscription)))

        val saved = firewall().getCurrentPolicy()
        assertTrue(saved.subscriptionsEnabled)
        assertEquals(setOf(subscription), saved.subscriptions)
    }

    @Test(expected = PolicyStorageException::class)
    fun missingFlagOfTheCurrentVersionIsAnError() {
        PolicyCodec.decode(PolicyCodec.encode(policy).lines().filterNot { it.startsWith("continue=") }.joinToString("\n"))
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
            "version=7" to "version=8",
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
