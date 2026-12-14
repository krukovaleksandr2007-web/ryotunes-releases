package org.spotube.spotube.core.zipline.plugin_apis.lrclib

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LyricsLookupTest {
    @Test
    fun videoTitleProvidesArtistWhenCreditContainsDuration() {
        assertEquals(
            listOf(LyricsQuery("Песня", "Артист")),
            lyricsQueries("Артист — Песня (Official Music Video)", listOf("3:42")),
        )
        assertEquals(emptyList<LyricsQuery>(), lyricsQueries("Песня", listOf("3:42")))
    }

    @Test
    fun topicsAndVideoLabelsAreCleanedButRemixStays() {
        assertEquals(
            LyricsQuery("Песня (Remix)", "Артист"),
            lyricsQueries("Песня (Remix) [Official Audio]", listOf("Артист - Topic")).single(),
        )
    }

    @Test
    fun searchMatchesSameRecordingAndRefusesAmbiguousResults() {
        val query = LyricsQuery("Песня", "Артист")
        val track = LRCLibResponse("Песня", "Артист", "Альбом", 210.0, plainLyrics = "synthetic text")
        assertEquals(track, matchLyrics(listOf(
            track.copy(artistName = "Другой"),
            track.copy(duration = 214.0),
            track,
        ), query, 210_500, null))
        val alternate = track.copy(albumName = "Другой релиз", plainLyrics = "different synthetic text")
        assertNull(matchLyrics(listOf(track, alternate), query, 210_500, null))
        assertEquals(track, matchLyrics(listOf(track, alternate), query, 210_500, "Альбом"))
    }

    @Test
    fun timestampsSupportDifferentPressingsAndKeepBracketedWords() {
        val lines = parseLyricsTimestamps("[ar:Artist]\n[0:09.2][00:13.025]one [02:11.00]\n[00:02.03]two\n[00:15]")
        assertEquals(listOf(2030L, 9200L, 13025L, 15000L), lines.map { it.time })
        assertEquals("one [02:11.00]", lines[1].text)
        assertEquals("", lines.last().text)
    }
}
