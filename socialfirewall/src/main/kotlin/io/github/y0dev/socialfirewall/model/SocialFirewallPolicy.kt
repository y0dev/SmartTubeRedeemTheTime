package io.github.y0dev.socialfirewall.model

/**
 * What the parent has set up. The defaults block everything until a channel is approved.
 *
 * A channel that is both blocked and in another list is blocked.
 *
 * @param continueWatchingEnabled whether unfinished videos are listed. Only a list on this device, so it's on by default.
 * @param newsEnabled whether the news stations can be watched. They are an exception: they don't have to be approved.
 * @param unlistedChannelsAllowed whether channels that are in neither list can be watched
 */
data class SocialFirewallPolicy @JvmOverloads constructor(
    val recommendationsEnabled: Boolean = false,
    val shortsEnabled: Boolean = false,
    val searchEnabled: Boolean = false,
    val autoplayEnabled: Boolean = false,
    val watchHistoryEnabled: Boolean = false,
    val continueWatchingEnabled: Boolean = true,
    val newsEnabled: Boolean = true,
    val unlistedChannelsAllowed: Boolean = false,
    val approvedChannels: Set<Channel> = emptySet(),
    val blockedChannels: Set<Channel> = emptySet(),
    val localNews: Set<Channel> = emptySet(),
    val nationalNews: Set<Channel> = emptySet()
) {
    /** The stations that can be watched right now */
    val activeNews: Set<Channel> get() = if (newsEnabled) localNews + nationalNews - blockedChannels else emptySet()

    fun approve(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel + channel,
        blockedChannels = blockedChannels - channel
    )

    fun block(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel,
        blockedChannels = blockedChannels - channel + channel,
        localNews = localNews - channel,
        nationalNews = nationalNews - channel
    )

    fun remove(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel,
        blockedChannels = blockedChannels - channel
    )

    /** A station is either local or national */
    fun addNews(channel: Channel, isLocal: Boolean): SocialFirewallPolicy = removeNews(channel).let {
        it.copy(
            blockedChannels = blockedChannels - channel,
            localNews = if (isLocal) it.localNews + channel else it.localNews,
            nationalNews = if (isLocal) it.nationalNews else it.nationalNews + channel
        )
    }

    fun removeNews(channel: Channel): SocialFirewallPolicy = copy(localNews = localNews - channel, nationalNews = nationalNews - channel)
}
