package org.spotube.spotube.modules.search

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchRecordingKeyTest {
    private fun key(title: String = "Небо", artists: List<String> = listOf("Алёна", "МС"),
        duration: Long = 180_000L, explicit: Boolean? = null, isrc: String? = null) =
        SearchRecordingKey(title, artists, duration, explicit, isrc)

    @Test
    fun fullArtistSetAndDurationMustAgree() {
        assertTrue(sameRecordingInSearch(key(), key("  НЕБО ", listOf("мс", "Алена – Topic"), 181_500L)))
        assertFalse(sameRecordingInSearch(key(), key(artists = listOf("Алёна", "Другой"))))
        assertFalse(sameRecordingInSearch(key(), key(artists = listOf("Алёна"))))
        assertFalse(sameRecordingInSearch(key(), key(duration = 181_501L)))
        assertFalse(sameRecordingInSearch(key(duration = 0L), key()))
    }

    @Test
    fun codesNormalizeButCodesThatConflictStaySeparate() {
        assertTrue(sameRecordingInSearch(key(isrc = "us-abc-24-12345"),
            key(title = "Name in another language", isrc = "USABC2412345", duration = 0)))
        assertFalse(sameRecordingInSearch(key(isrc = "USABC2412345"), key(isrc = "USABC2412346")))
        assertFalse(sameRecordingInSearch(key(isrc = "unknown"), key("Другое", isrc = "unknown")))
    }

    @Test
    fun liveRemixesAndCleanVersionsAreNotHiddenByCommonCode() {
        val code = "USABC2412345"
        assertFalse(sameRecordingInSearch(key(isrc = code), key("Небо (Live)", isrc = code)))
        assertFalse(sameRecordingInSearch(key("Небо - Remix A", isrc = code), key("Небо - Remix B", isrc = code)))
        assertFalse(sameRecordingInSearch(key(explicit = true, isrc = code), key(explicit = false, isrc = code)))
        assertFalse(sameRecordingInSearch(key(isrc = code), key(isrc = code, duration = 188_000)))
        assertFalse(sameRecordingInSearch(key(), key("Небо (акустика)")))
    }

    @Test
    fun malformedCreditsCannotProveEquality() {
        assertFalse(sameRecordingInSearch(key(artists = listOf("2:58")), key(artists = listOf("2:58"))))
        assertFalse(sameRecordingInSearch(key(artists = listOf("3 минуты")), key(artists = listOf("3 минуты"))))
        assertFalse(sameRecordingInSearch(key(artists = listOf("МС", "2:58")), key(artists = listOf("МС"))))
        assertFalse(sameRecordingInSearch(key(artists = emptyList()), key(artists = emptyList())))
        assertFalse(sameRecordingInSearch(key(title = "..."), key(title = "...")))
    }
}
