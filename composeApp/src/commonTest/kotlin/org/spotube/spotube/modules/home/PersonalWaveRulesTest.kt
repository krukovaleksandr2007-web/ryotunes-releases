package org.spotube.spotube.modules.home

import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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
    @Test fun liveRemixAndRemasterAreTheSameSongForDuplicates() {
        val base = waveDedupeKey("Знаешь ли ты", listOf("Мумий Тролль"))
        assertEquals(base, waveDedupeKey("Знаешь ли ты (Live)", listOf("Мумий Тролль")))
        assertEquals(base, waveDedupeKey("Знаешь ли ты - Remastered 2011", listOf("Мумий Тролль")))
        assertEquals(base, waveDedupeKey("Знаешь ли ты [Official Video]", listOf("Мумий Тролль")))
        assertEquals(base, waveDedupeKey("Знаешь ли ты (feat. Кто-то)", listOf("Мумий Тролль")))
        assertNotEquals(base, waveDedupeKey("Другая песня", listOf("Мумий Тролль")))
        // The artist before a dash is not a "version" tail.
        assertNotEquals(waveDedupeKey("Queen - Live and Let Die", listOf("Queen")), waveDedupeKey("Queen", listOf("Queen")))
    }

    @Test fun tributeAndCoverUploadsAreRejected() {
        assertTrue(isWaveCover("Song (Cover)"))
        assertTrue(isWaveCover("Song - Tribute to Someone"))
        assertFalse(isWaveCover("Song (Live)"))
    }

    @Test fun moreNewPutsUnknownArtistsFirstAndOtherMixesKeepFavouritesFirst() {
        val affinity = mapOf("fav" to 0.5, "new" to 0.0)
        assertEquals(listOf("new", "fav"), orderWaveCandidates(listOf("fav", "new"), 20) { affinity.getValue(it) })
        assertEquals(listOf("fav", "new"), orderWaveCandidates(listOf("new", "fav"), 50) { affinity.getValue(it) })
    }

    @Test fun recommendationMixAlternatesAndKeepsAProviderFallback() {
        assertEquals(listOf(WaveProvider.SPOTIFY, WaveProvider.YOUTUBE), waveProviderOrder(null))
        assertEquals(listOf(WaveProvider.YOUTUBE, WaveProvider.SPOTIFY), waveProviderOrder(WaveProvider.SPOTIFY))
        assertEquals(listOf(WaveProvider.SPOTIFY, WaveProvider.YOUTUBE), waveProviderOrder(WaveProvider.YOUTUBE))
        assertEquals(WaveProvider.SPOTIFY, waveProviderOrder(WaveProvider.SPOTIFY).first { it == WaveProvider.SPOTIFY })
    }

    @Test fun providerRadioNeverGetsAnIdFromTheOtherCatalog() {
        val spotify = "0123456789ABCDEFGHIJKL"
        val youtube = "aBcd_12-xYZ"
        assertEquals(spotify, waveProviderTrackId(WaveProvider.SPOTIFY, spotify))
        assertEquals(youtube, waveProviderTrackId(WaveProvider.YOUTUBE, youtube))
        assertNull(waveProviderTrackId(WaveProvider.SPOTIFY, youtube))
        assertNull(waveProviderTrackId(WaveProvider.YOUTUBE, spotify))
        assertNull(waveProviderTrackId(WaveProvider.YOUTUBE, "wave-synthetic-id"))
    }
    @Test fun hiddenSongRemainsHiddenAcrossLiveAndRemasteredVersions() {
        val original = WavePreferences(hiddenSongs = setOf(waveDedupeKey("Песня", listOf("Дора"))))
        assertTrue(original.blocks("Песня (Live)", listOf("Дора - Topic")))
        assertTrue(original.blocks("Дора — Песня - Remastered 2011", listOf("Дора VEVO")))
        assertFalse(original.blocks("Другая песня", listOf("Дора")))
        val hiddenFromAlternate = WavePreferences(hiddenSongs = setOf(waveDedupeKey("Песня (Live)", listOf("Дора"))))
        assertTrue(hiddenFromAlternate.blocks("Песня", listOf("Дора")))
    }

    @Test fun hiddenArtistMatchesLegacyChannelAliasesButNotBlankCredits() {
        val prefs = WavePreferences(hiddenArtists = setOf("дора topic", ""))
        assertTrue(prefs.blocks("Трек", listOf("Другой артист", "Дора Official")))
        assertFalse(prefs.blocks("Трек", listOf("Другой артист", "")))
    }

    @Test fun workingProviderWinsWithoutWaitingForOrCancellingSlowProvider() = runTest {
        val slow = CompletableDeferred<WaveRadioPage<String>>()
        val fast = CompletableDeferred(WaveRadioPage(listOf("track"), listOf("next-seed")))
        val result = awaitWaveProvider(mapOf(WaveProvider.SPOTIFY to slow, WaveProvider.YOUTUBE to fast))
        assertEquals(WaveProvider.YOUTUBE, result.first)
        assertEquals(listOf("track"), result.second.tracks)
        assertFalse(slow.isCompleted)
        slow.complete(WaveRadioPage(emptyList(), emptyList()))
        assertTrue(awaitWaveProvider(mapOf(WaveProvider.SPOTIFY to slow)).second.tracks.isEmpty())
    }
}
