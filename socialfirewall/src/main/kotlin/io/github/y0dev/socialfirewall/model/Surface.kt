package io.github.y0dev.socialfirewall.model

/**
 * Where the content is about to appear
 */
enum class Surface {
    HOME,
    RECOMMENDATIONS,
    SEARCH,
    CHANNEL,
    LIBRARY,
    HISTORY,

    /** A video chosen by the app, not by the viewer */
    AUTOPLAY,

    /** Opened from another app, a phone or a launcher */
    DEEP_LINK,

    /** The last check, right before the stream is opened. Needs the channel id from the player response. */
    PLAYBACK
}
