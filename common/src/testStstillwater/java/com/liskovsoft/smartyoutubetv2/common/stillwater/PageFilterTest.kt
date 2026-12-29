package com.liskovsoft.smartyoutubetv2.common.stillwater

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaGroup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Nothing is approved here, so no list may contain a video, however it's added */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PageFilterTest {
    private fun video(id: String) = Video().apply { videoId = id; channelId = "UC" + "x".repeat(22) }

    private fun page(vararg ids: String) = YouTubeMediaGroup(MediaGroup.TYPE_SUBSCRIPTIONS).apply {
        mediaItems = ids.map { SimpleMediaItem.from(video(it)) }
    }

    @Test
    fun everyPathIsFiltered() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
        val playing = Video().apply { videoId = "chapter"; isChapter = true }
        val group = VideoGroup.from(page("a", "b"))
        assertEquals(0, group.videos.orEmpty().size)

        group.add(playing) // always visible
        group.add(video("c"))
        group.add(0, video("d"))
        VideoGroup.from(group, page("e", "f"))
        assertEquals(listOf("chapter"), group.videos.map { it.videoId })
    }
}
