package com.liskovsoft.smartyoutubetv2.common.stillwater

import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MyChannelsTest {
    private fun channel(char: Char, name: String) = Channel("UC" + char.toString().repeat(22), name)

    private val zeal = channel('a', "Zeal")
    private val anchor = channel('b', "anchor")
    private val mercy = channel('c', "Mercy")
    private val policy = SocialFirewallPolicy(approvedChannels = setOf(zeal, anchor, mercy))
        .addToCategory(zeal, "Sermons").addToCategory(mercy, "Sermons")

    private fun names(filter: String?, policy: SocialFirewallPolicy = this.policy, vararg favorites: Channel) =
        MyChannels.select(policy, filter, favorites.mapTo(HashSet()) { it.id }).map { it.name }

    @Test
    fun favoritesAreFirst() {
        assertEquals(listOf("anchor", "Mercy", "Zeal"), names(null))
        assertEquals(listOf("Zeal", "anchor", "Mercy"), names(null, policy, zeal))
        assertEquals(listOf("Zeal", "Mercy"), names("Sermons", policy, zeal))
        assertEquals(listOf("Zeal"), names(MyChannels.STAR, policy, zeal))
        assertEquals(emptyList<String>(), names(MyChannels.STAR))
        assertEquals("a removed category shows everything", 3, names("Gone").size)
    }

    /** Neither a star nor a category allows a channel */
    @Test
    fun blockedChannelsAreNotListed() {
        val imported = policy.copy(blockedChannels = setOf(zeal)) // still in the category
        assertEquals(listOf("Mercy"), names("Sermons", imported))
        assertEquals(emptyList<String>(), names(MyChannels.STAR, imported, zeal))
        assertEquals(listOf("Mercy"), policy.block(zeal).categories.getValue("Sermons").map { it.name })
        assertEquals(emptySet<String>(), policy.remove(zeal).remove(mercy).categories.keys)
    }

    @Test
    fun categoryNamesFitOnAButton() {
        assertEquals("Church history", CategoryScreen.toName("  church   history "))
        listOf("", "  ", "!!", "a".repeat(25)).forEach { assertNull(it, CategoryScreen.toName(it)) }
    }
}
