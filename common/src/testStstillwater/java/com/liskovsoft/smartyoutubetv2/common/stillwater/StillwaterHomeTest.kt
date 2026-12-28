package com.liskovsoft.smartyoutubetv2.common.stillwater

import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import io.github.y0dev.socialfirewall.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StillwaterHomeTest {
    @Test
    fun viewsAreParsedInBothFormsOfYouTube() {
        mapOf(
            "1.2M views • 1 year ago" to 1_200_000L,
            "SciShow Kids \u00A0 907K \u00A0 1y ago" to 907_000L,
            "1,234 views • 2 days ago" to 1_234L,
            "34 views • Streamed 17 hours ago" to 34L,
            "1 view" to 1L,
            "17 hours ago" to null,
            "829 mil visualizaciones" to null,
            "" to null,
            null to null
        ).forEach { (text, views) -> assertEquals(text, views, StillwaterHome.parseViews(text)) }
    }

    @Test
    fun channelsTakeTurns() {
        assertEquals(listOf(1, 4, 6, 2, 5, 3), StillwaterHome.interleave(listOf(listOf(1, 2, 3), listOf(4, 5), emptyList(), listOf(6))))
        assertEquals(emptyList<Int>(), StillwaterHome.interleave(emptyList<List<Int>>()))
    }

    @Test
    fun changedSubscriptionsAreFound() {
        fun item(name: String, id: String? = null) = SimpleMediaItem.from(Video().apply { title = name; channelId = id })
        fun channel(char: Char, name: String) = Channel("UC" + char.toString().repeat(22), name)
        val kept = channel('a', "Kept")
        val byId = channel('b', "Renamed")
        val gone = channel('c', "Gone")

        val (old, new) = Subscriptions.compare(setOf(kept, byId, gone), listOf(item(" kept"), item("New name", byId.id), item("New")))
        assertEquals(listOf(gone), old)
        assertEquals(listOf("New"), new.map { it.title })
    }
}
