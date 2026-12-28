package com.liskovsoft.smartyoutubetv2.common.stillwater

import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import java.util.concurrent.TimeUnit

/**
 * Marks a video as finished without playing it: on this device, and in the YouTube history if signed in.
 *
 * NOTE: Most cards don't contain the length of the video, so it's requested if the video wasn't started on this device.
 */
internal object FinishedVideos {
    private const val TAG = "FinishedVideos"

    fun canMark(video: Video): Boolean = video.hasVideo() && !video.isLive && !video.isUpcoming

    fun mark(video: Video) {
        val item = video.copy() // the card may change before the length is known
        val durationMs = listOf(stateService()?.getByVideoId(item.videoId)?.durationMs, video.durationMs).firstOrNull { it != null && it > 0 }

        if (durationMs != null) {
            save(item, durationMs)
            return
        }

        RxHelper.execute(MediaServiceManager.getFormatInfoObserve(item.videoId), { info ->
            val lengthMs = TimeUnit.SECONDS.toMillis(info.lengthSeconds?.toLongOrNull() ?: 0)

            if (lengthMs > 0) {
                save(item, lengthMs)
            } else {
                Log.e(TAG, "The length of the video is unknown")
            }
        }, { error -> Log.e(TAG, "Can't get the length of the video: " + error.message) })
    }

    private fun save(video: Video, durationMs: Long) {
        val speed = stateService()?.getByVideoId(video.videoId)?.speed ?: 1.0f
        stateService()?.save(State(video.apply { markFullyViewed() }, durationMs, durationMs, speed))

        val service = YouTubeServiceManager.instance()

        if (service.signInService.isSigned) {
            RxHelper.execute(service.mediaItemService.updateHistoryPositionObserve(video.videoId, durationMs / 1_000f)) { error ->
                Log.e(TAG, "Can't update the YouTube history: " + error.message)
            }
        }
    }

    private fun stateService(): VideoStateService? = VideoStateService.instance(GlobalPreferences.context())
}
