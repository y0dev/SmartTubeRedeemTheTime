package com.liskovsoft.smartyoutubetv2.common.stillwater

import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData
import io.github.y0dev.socialfirewall.model.Channel
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ApprovedCountTest {
    private val context = RuntimeEnvironment.getApplication()
    private val approved = Channel("UC" + "a".repeat(22), "Approved")
    private val first = Channel("UC" + "b".repeat(22), "First subscription")
    private val second = Channel("UC" + "c".repeat(22), "Second subscription")
    private val policy = SocialFirewallPolicy(
        subscriptionsEnabled = true, approvedChannels = setOf(approved), subscriptions = setOf(first, second)
    )

    private fun count(policy: SocialFirewallPolicy) = ParentScreen.countApproved(context, policy)

    @Test
    fun blockedChannelsAreNotCounted() {
        assertEquals(3, count(policy))
        assertEquals(2, count(policy.block(first)))
        assertEquals(1, count(policy.block(first).block(approved)))

        val hidden = BlockedChannelData.instance(context)
        hidden.addChannel(second.id, second.name)
        assertEquals(2, count(policy))
        assertEquals(2, count(policy.block(second))) // not subtracted twice
        hidden.removeChannel(second.id, second.name)
        assertEquals(3, count(policy))
    }
}
