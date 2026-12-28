package io.github.y0dev.socialfirewall.model

import java.util.Locale

/**
 * A channel in the approved or blocked list. The id is the identity, so two entries with the same id are equal.
 *
 * @param name shown to the parent. Never enough to approve anything, because names can be copied.
 */
class Channel @JvmOverloads constructor(
    id: String,
    val name: String? = null,
    val shortsBlocked: Boolean = false,
    val liveBlocked: Boolean = false,
    val imageUrl: String? = null
) {
    val id: String = requireNotNull(normalizeId(id)) { "Not a channel id: $id" }

    fun copy(shortsBlocked: Boolean = this.shortsBlocked, liveBlocked: Boolean = this.liveBlocked): Channel =
        Channel(id, name, shortsBlocked, liveBlocked, imageUrl)

    override fun equals(other: Any?): Boolean = other is Channel && other.id == id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = "Channel($id, $name)"

    companion object {
        private val ID_PATTERN = Regex("UC[A-Za-z0-9_-]{22}")
        private val SPACES = Regex("[\\s\\u00A0]+")
        /** Some lists of YouTube have "Name • @handle" */
        private val HANDLE = Regex(" • @\\S+$")

        /**
         * @return null if this isn't a channel id (e.g. a handle or a custom url)
         */
        @JvmStatic
        fun normalizeId(id: String?): String? = id?.trim()?.takeIf { ID_PATTERN.matches(it) }

        /** Not a proof that it's the same channel, see [Channel.name] */
        fun isSameName(first: String?, second: String?): Boolean =
            normalizeName(first).let { it != null && it == normalizeName(second) }

        internal fun normalizeName(name: String?): String? =
            name?.replace(SPACES, " ")?.trim()?.replace(HANDLE, "")?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    }
}
