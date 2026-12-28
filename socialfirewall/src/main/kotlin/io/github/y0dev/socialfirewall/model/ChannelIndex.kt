package io.github.y0dev.socialfirewall.model

/**
 * Finds channels without comparing with all of them. The names are prepared once, because that's the slow part.
 */
class ChannelIndex(channels: Collection<Channel>) {
    private val byId = channels.associateBy { it.id }
    private val byName = channels.groupBy { Channel.normalizeName(it.name) }

    /** By the id. By the name only if there is no valid id. */
    fun findAll(id: String?, name: String?): List<Channel> {
        val validId = Channel.normalizeId(id)

        return if (validId != null) listOfNotNull(byId[validId]) else Channel.normalizeName(name)?.let { byName[it] }.orEmpty()
    }

    fun find(id: String?, name: String?): Channel? = findAll(id, name).firstOrNull()
}
