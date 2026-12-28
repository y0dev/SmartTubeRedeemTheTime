package io.github.y0dev.socialfirewall.model

/**
 * What is known about a video, playlist or channel. Anything unknown is null.
 *
 * @param isShorts null if the source can't tell. Not every short video can be recognized.
 * @param listedOnChannelId the channel page that contains the item, if any
 */
data class ContentMetadata @JvmOverloads constructor(
    val videoId: String? = null,
    val playlistId: String? = null,
    val channelId: String? = null,
    val channelName: String? = null,
    val isShorts: Boolean? = null,
    val isLive: Boolean? = null,
    val listedOnChannelId: String? = null
)
