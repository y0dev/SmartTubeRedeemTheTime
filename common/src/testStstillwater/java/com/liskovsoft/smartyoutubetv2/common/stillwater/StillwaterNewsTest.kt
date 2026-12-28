package com.liskovsoft.smartyoutubetv2.common.stillwater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StillwaterNewsTest {
    @Test
    fun ageIsParsedInBothFormsOfYouTube() {
        mapOf(
            "ABC News \u00A0 475K \u00A0 3h ago" to 180,
            "2.8K views • 56 minutes ago" to 56,
            "1 hour ago" to 60,
            "12m ago" to 12,
            "380K views • 2 days ago" to 2 * 24 * 60,
            "Streamed 1d\u00A0ago" to 24 * 60,
            "30 seconds ago" to 0
        ).forEach { (text, age) -> assertEquals(text, age, StillwaterNews.parseAgeMin(text)) }
    }

    @Test
    fun cityNameIsCleanedUp() {
        mapOf("atlanta" to "Atlanta", " new  york news " to "New York", "St. Louis" to "St. Louis", "newsham" to "Newsham")
            .forEach { (text, city) -> assertEquals(city, AddChannel.toCityName(text)) }
        listOf("", "  ", "123", "https://youtu.be/abc", "@wsb").forEach { assertNull(it, AddChannel.toCityName(it)) }
    }

    @Test
    fun olderOrUnknownAgesAreNotNews() {
        listOf("2mo ago", "3 months ago", "2w ago", "1 year ago", "414 watching", "vor 3 Stunden", "", null).forEach {
            assertNull(it, StillwaterNews.parseAgeMin(it))
        }
    }
}
