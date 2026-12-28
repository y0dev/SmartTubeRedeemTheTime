package io.github.y0dev.socialfirewall.filters

import io.github.y0dev.socialfirewall.SocialFirewall
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.Surface

/**
 * Filters lists of any item type. The source list isn't changed.
 */
class ContentFilter<T>(private val firewall: SocialFirewall, private val adapter: Adapter<T>) {
    fun interface Adapter<T> {
        /** @return null if the item can't be described. It will be removed. */
        fun toMetadata(item: T): ContentMetadata?
    }

    /**
     * Keeps the allowed and the unverified items. The unverified ones still have to pass [Surface.PLAYBACK].
     */
    fun filter(items: List<T>, surface: Surface): List<T> = items.filter { isVisible(it, surface) }

    fun isVisible(item: T, surface: Surface): Boolean {
        val metadata = adapter.toMetadata(item) ?: return false
        return !firewall.evaluateContent(metadata, surface).isBlocked
    }
}
