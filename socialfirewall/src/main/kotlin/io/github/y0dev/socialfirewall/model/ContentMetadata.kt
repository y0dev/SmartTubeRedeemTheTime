package io.github.y0dev.socialfirewall.model

/**
 * What is known about a video, playlist or channel. Anything unknown is null.
 *
 * @param isShorts null if the source can't tell. Not every short video can be recognized.
 * @param listedOnChannelId the channel page that contains the item, if any
 * @param artistChannelId the channel that YouTube itself names as the owner on the page of the video. Differs from [channelId]
 * if the video is on a second channel of an artist, e.g. "ArtistVEVO" or "Artist - Topic". Never take it from a list or a name.
 */
data class ContentMetadata @JvmOverloads constructor(
    val videoId: String? = null,
    val playlistId: String? = null,
    val channelId: String? = null,
    val channelName: String? = null,
    val isShorts: Boolean? = null,
    val isLive: Boolean? = null,
    val listedOnChannelId: String? = null,
    val artistChannelId: String? = null
)
