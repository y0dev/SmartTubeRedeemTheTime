package io.github.y0dev.socialfirewall.model

/**
 * What the parent has set up. The defaults block everything until a channel is approved.
 *
 * A channel that is both blocked and in another list is blocked.
 *
 * @param endScreenEnabled whether the app asks what to do after the last video instead of closing the player. Never decides what can be watched.
 * @param continueWatchingEnabled whether unfinished videos are listed. Only a list on this device, so it's on by default.
 * @param newsEnabled whether the news stations can be watched. They are an exception: they don't have to be approved.
 * @param subscriptionsEnabled whether the channels that the account is subscribed to can be watched without being approved one by one
 * @param unlistedChannelsAllowed whether channels that are in neither list can be watched
 */
data class SocialFirewallPolicy @JvmOverloads constructor(
    val recommendationsEnabled: Boolean = false,
    val shortsEnabled: Boolean = false,
    val searchEnabled: Boolean = false,
    val autoplayEnabled: Boolean = false,
    val endScreenEnabled: Boolean = true,
    val watchHistoryEnabled: Boolean = false,
    val continueWatchingEnabled: Boolean = true,
    val newsEnabled: Boolean = true,
    val subscriptionsEnabled: Boolean = false,
    val unlistedChannelsAllowed: Boolean = false,
    val approvedChannels: Set<Channel> = emptySet(),
    val blockedChannels: Set<Channel> = emptySet(),
    val localNews: Set<Channel> = emptySet(),
    val nationalNews: Set<Channel> = emptySet(),
    /** A copy of the account's list, see [subscriptionsEnabled] */
    val subscriptions: Set<Channel> = emptySet(),
    /** The stations of other cities by the name of the city. A city without stations isn't kept. */
    val cityNews: Map<String, Set<Channel>> = emptyMap(),
    /** Only decides what is shown. Whether a channel can be watched depends on the other lists. An empty list isn't kept. */
    val homeLists: Map<HomeList, Map<Channel, ChannelContent>> = emptyMap(),
    /** Groups on the page with all channels, by their name. Never decide what can be watched. An empty one isn't kept. */
    val categories: Map<String, Set<Channel>> = emptyMap()
) {
    /** The approved channels and the subscriptions, if they are allowed */
    val activeChannels: Set<Channel> get() = approvedChannels + (if (subscriptionsEnabled) subscriptions else emptySet()) - blockedChannels

    /** All the stations that the parent has picked */
    val newsStations: Set<Channel> get() = localNews + cityNews.values.flatten() + nationalNews

    /** The stations that can be watched right now */
    val activeNews: Set<Channel> get() = if (newsEnabled) newsStations - blockedChannels else emptySet()

    fun approve(channel: Channel): SocialFirewallPolicy = copy(
        approvedChannels = approvedChannels - channel + channel,
        blockedChannels = blockedChannels - channel
    )

    fun block(channel: Channel): SocialFirewallPolicy = removeNews(channel).removeFromHome(channel).removeFromCategory(channel).copy(
        approvedChannels = approvedChannels - channel,
        blockedChannels = blockedChannels - channel + channel
    )

    fun remove(channel: Channel): SocialFirewallPolicy = removeFromHome(channel).removeFromCategory(channel).copy(
        approvedChannels = approvedChannels - channel,
        blockedChannels = blockedChannels - channel
    )

    /** Also approves the channel. A channel can be in both lists. */
    fun addToHome(list: HomeList, channel: Channel, content: ChannelContent): SocialFirewallPolicy {
        // The saved entry contains the options of the channel
        val approved = if (channel in approvedChannels && channel !in blockedChannels) this else approve(channel)
        return approved.copy(homeLists = homeLists + (list to homeLists[list].orEmpty() + (channel to content)))
    }

    fun removeFromHome(channel: Channel, list: HomeList? = null): SocialFirewallPolicy = copy(
        homeLists = homeLists.mapValues { if (list == null || list == it.key) it.value - channel else it.value }.filterValues { it.isNotEmpty() }
    )

    /** A station is either local, national or of another city */
    fun addNews(channel: Channel, isLocal: Boolean): SocialFirewallPolicy = removeNews(channel).let {
        it.copy(
            blockedChannels = blockedChannels - channel,
            localNews = if (isLocal) it.localNews + channel else it.localNews,
            nationalNews = if (isLocal) it.nationalNews else it.nationalNews + channel
        )
    }

    /** @param city the case doesn't matter if the city exists */
    fun addCityNews(channel: Channel, city: String): SocialFirewallPolicy {
        val key = cityNews.keyOf(city)

        return removeNews(channel).let {
            it.copy(blockedChannels = blockedChannels - channel, cityNews = it.cityNews + (key to it.cityNews[key].orEmpty() + channel))
        }
    }

    fun removeNews(channel: Channel): SocialFirewallPolicy = copy(
        localNews = localNews - channel,
        nationalNews = nationalNews - channel,
        cityNews = cityNews.mapValues { it.value - channel }.filterValues { it.isNotEmpty() }
    )

    /**
     * Doesn't approve the channel. A channel can be in several categories.
     *
     * @param category the case doesn't matter if the category exists
     */
    fun addToCategory(channel: Channel, category: String): SocialFirewallPolicy {
        val key = categories.keyOf(category)
        return copy(categories = categories + (key to categories[key].orEmpty() + channel))
    }

    /** @param category null for all of them */
    fun removeFromCategory(channel: Channel, category: String? = null): SocialFirewallPolicy = copy(
        categories = categories.mapValues { if (category == null || category == it.key) it.value - channel else it.value }.filterValues { it.isNotEmpty() }
    )

    /** The channels stay approved */
    fun removeCategory(category: String): SocialFirewallPolicy = copy(categories = categories - category)

    private fun Map<String, *>.keyOf(name: String): String {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "The name is empty" }
        return keys.firstOrNull { it.equals(trimmed, ignoreCase = true) } ?: trimmed
    }
}
