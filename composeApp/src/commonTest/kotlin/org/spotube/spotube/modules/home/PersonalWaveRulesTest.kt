package org.spotube.spotube.modules.home

import kotlin.random.Random
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PersonalWaveRulesTest {
    @Test fun exactRecordingBeatsAlternatesAndAvoidsCovers() {
        val artists = listOf("Дора")
        assertEquals(100, matchWaveRecording("Дорадура", artists, "дора — Дорадура (Премьера клипа)", "Дора")?.score)
        assertEquals("Концертная версия", matchWaveRecording("Дорадура", artists, "Дора — Дорадура (Live)", "Дора")?.version)
        assertEquals("Ремикс", matchWaveRecording("Дорадура", artists, "Дора — Дорадура (Remix)", "DJ Test")?.version)
        assertNull(matchWaveRecording("Дорадура", artists, "Дора — Дорадура (cover)", "Любитель"))
        assertNull(matchWaveRecording("Дорадура", artists, "Дорадура", "Другой артист"))
        assertNull(matchWaveRecording("Дорадура", artists, "Дора — Другой трек", "Дора"))
    }

    @Test fun artistWeightsAreBalancedAcrossProviders() {
        val weights = waveArtistAffinity(listOf("Ёлка"), List(100) { "Дора" })
        assertEquals(0.5, weights.getValue("елка"), 0.000001)
        assertEquals(0.5, weights.getValue("дора"), 0.000001)
    }

    @Test fun feedbackDoesNotSilenceOtherSongsUnlessArtistWasHidden() {
        val track = WavePreferences(hiddenSongs = setOf(songKey("Дорадура", listOf("Дора"))))
        assertTrue(track.blocks("дорадура", listOf("ДОРА")))
        assertFalse(track.blocks("Другой трек", listOf("Дора")))
        assertTrue(track.copy(hiddenArtists = setOf("дора")).blocks("Другой трек", listOf("дора")))
    }

    @Test fun resetClearsOnlyFiltersAndKeepsLikesAndStarterTastes() {
        val prefs = WavePreferences(mood = "грустное", genre = "Рок", activity = "Учёба", language = "Русский",
            familiar = 0, recentOnly = true, onboarded = true, starters = "Инди", hiddenArtists = setOf("artist"))
        val reset = prefs.resetFilters()
        assertTrue(reset.terms().isEmpty())
        assertFalse(reset.recentOnly)
        assertEquals(20, reset.familiar)
        assertTrue(reset.onboarded)
        assertEquals("Инди", reset.starters)
        assertEquals(setOf("artist"), reset.hiddenArtists)
    }

    @Test fun newReleasesRequireARealRecentReleaseDate() {
        val today = LocalDate.parse("2026-12-14")
        assertTrue(isRecentWaveRelease("2026-12-01", today))
        assertTrue(isRecentWaveRelease("2026-09-15", today))
        assertFalse(isRecentWaveRelease("2026-09-14", today))
        assertFalse(isRecentWaveRelease("2026-12-17", today))
        assertFalse(isRecentWaveRelease("2026", today))
        assertFalse(isRecentWaveRelease(null, today))
    }

    @Test fun defaultsToMostlyDiscoveryWithoutFillingWithFavorites() {
        assertEquals(20, WavePreferences().familiar)
        assertNull(nextWaveCandidate(listOf("liked"), { true }, 20, 0, 0, null, { it }))
        assertEquals("new", nextWaveCandidate(listOf("liked", "new"), { it == "liked" }, 20, 0, 0, null, { it }))
        assertEquals("liked", nextWaveCandidate(listOf("liked", "new"), { it == "liked" }, 20, 0, 4, null, { it }))
        assertNull(nextWaveCandidate(listOf("liked"), { true }, 20, 1, 5, null, { it }))
    }

    @Test fun artistPrefixAndTopicChannelDoNotHideAFormerFavorite() {
        assertEquals(songKey("Дорадура", listOf("Дора")), songKey("Дора — Дорадура", listOf("Дора - Topic")))
    }

    @Test fun balanceReachesHalfAndAvoidsConsecutiveArtistWhenPossible() {
        val picks = (1..16).map { i -> Triple(i, i % 2 == 0, "Исполнитель $i") }.toMutableList()
        var familiar = 0
        var prev: String? = null
        repeat(8) { total ->
            val t = nextWaveCandidate(picks, { it.second }, 50, familiar, total, prev, { it.third }, Random(total))!!
            if (t.second) familiar++
            prev = t.third
            picks.remove(t)
        }
        assertEquals(4, familiar)
        assertEquals(2, nextWaveCandidate(listOf(1, 2), { true }, 50, 0, 1, "1", Int::toString))
    }

    @Test fun neverQueuesTheSameArtistBackToBackEvenAcrossCatalogs() {
        val candidates = listOf("ДОРА - Topic", "дора VEVO")
        assertNull(nextWaveCandidate(candidates, { false }, 20, 0, 3, "Дора", { it }))
    }

    @Test fun searchesForAnAlternativeBeforeReturningToARecentlyQueuedFavorite() {
        val hot = listOf("Дора", "Дора - Topic")
        assertNull(nextWaveCandidate(hot, { false }, 20, 0, 3, "Монеточка", { it },
            recentArtists = listOf("Дора", "Монеточка"), allowDenseFallback = false))
        assertEquals("Гречка", nextWaveCandidate(hot + "Гречка", { false }, 20, 0, 3, "Монеточка", { it },
            recentArtists = listOf("Дора", "Монеточка"), allowDenseFallback = false))
    }

    @Test fun choosesAnUnheardArtistWhenTheFamiliarSlotWouldRepeat() {
        val tracks = listOf("Дора", "Монеточка")
        assertEquals("Монеточка", nextWaveCandidate(tracks, { it == "Дора" }, 50, 0, 3, "Дора", { it }))
    }

    @Test fun aLargeBatchFromOneArtistDoesNotHideOtherCandidates() {
        val tracks = (1..18).map { it to "Дора" } + listOf(19 to "Монеточка", 20 to "Гречка")
        val artists = (0..100).map { seed ->
            nextWaveCandidate(tracks, { false }, 0, 0, 0, null, { it.second }, Random(seed))!!.second
        }.toSet()
        assertEquals(setOf("Дора", "Монеточка", "Гречка"), artists)
    }
}
