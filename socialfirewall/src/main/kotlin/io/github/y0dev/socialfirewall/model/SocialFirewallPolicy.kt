package io.github.y0dev.socialfirewall.model

/**
 * What the parent has set up. The defaults block everything until a channel is approved.
 *
 * A channel that is in both lists is blocked.
 *
 * @param unlistedChannelsAllowed whether channels that are in neither list can be watched
 */
data class SocialFirewallPolicy @JvmOverloads constructor(
    val recommendationsEnabled: Boolean = false,
    val shortsEnabled: Boolean = false,
    val searchEnabled: Boolean = false,
    val autoplayEnabled: Boolean = false,
    val watchHistoryEnabled: Boolean = false,
    val unlistedChannelsAllowed: Boolean = false,
    val approvedChannels: Set<Channel> = emptySet(),
    val blockedChannels: Set<Channel> = emptySet()
) {
    fun approve(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel + channel,
        blockedChannels = blockedChannels - channel
    )

    fun block(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel,
        blockedChannels = blockedChannels - channel + channel
    )

    fun remove(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel,
        blockedChannels = blockedChannels - channel
    )
}
