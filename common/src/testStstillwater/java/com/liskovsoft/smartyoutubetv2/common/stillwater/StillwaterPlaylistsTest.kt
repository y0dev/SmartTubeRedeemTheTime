package com.liskovsoft.smartyoutubetv2.common.stillwater

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** There is no policy in the test, so everything else is blocked */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StillwaterPlaylistsTest {
    private val guard = StillwaterGuard()

    private fun isVisible(sectionId: Int, setup: Video.() -> Unit): Boolean {
        val section = BrowseSection(sectionId, "Section", BrowseSection.TYPE_GRID, 0)
        return guard.isVisible(Video().apply { title = "Title" }.apply(setup), VideoGroup.from(section))
    }

    @Test
    fun playlistsOfTheAccountAreListed() {
        assertEquals(true, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { channelId = "VLPL1234567890" })
        assertEquals(true, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { channelId = "VLWL" })
        assertEquals(true, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { playlistId = "PL1234567890" })
    }

    @Test
    fun onlyListedPlaylistsOfTheDeviceCanBeOpened() {
        assertEquals(false, guard.canOpenChannel(null, "a1b2c3d4e5f6"))
        assertEquals(true, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { channelId = "a1b2c3d4e5f6" })
        assertEquals(true, guard.canOpenChannel(null, "a1b2c3d4e5f6"))
        assertEquals(false, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { channelId = "UC" + "a".repeat(22) })
        assertEquals(false, guard.canOpenChannel(null, "UC" + "a".repeat(22)))
    }

    @Test
    fun nothingElseGetsThroughThePlaylists() {
        assertEquals(false, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { channelId = "UC" + "a".repeat(22) })
        assertEquals(false, isVisible(MediaGroup.TYPE_USER_PLAYLISTS) { videoId = "abcdefghijk"; channelId = "VLPL1234567890" })
        assertEquals(false, isVisible(MediaGroup.TYPE_SEARCH) { channelId = "VLPL1234567890" })
    }
}
