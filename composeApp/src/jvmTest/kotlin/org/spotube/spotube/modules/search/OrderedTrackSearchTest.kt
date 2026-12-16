package org.spotube.spotube.modules.search

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack

class OrderedTrackSearchTest {
    private val track = MetadataTrack(
        id = "test", title = "Song", durationMs = 120_000L, trackNumber = null,
        discNumber = null, artists = emptyList(), album = null, thumbnails = null,
        explicit = null, popularity = null, isrcCode = null, externalUri = null)
    private val order = TrackSearchOrder.SpotifyFirst.catalogs

    @Test
    fun firstSuccessfulCatalogStopsTheSearch() = runBlocking {
        val calls = mutableListOf<TrackCatalog>()
        val result = searchInOrder(order) { calls.add(it); listOf(track) }
        assertEquals(listOf(TrackCatalog.Spotify), calls)
        assertEquals(TrackCatalog.Spotify, result.catalog)
    }

    @Test
    fun unavailableOrEmptyPrimaryUsesTheBackup() = runBlocking {
        for (primary in listOf(null, emptyList<MetadataTrack>())) {
            val result = searchInOrder(order) {
                if (it == TrackCatalog.Spotify) primary else listOf(track)
            }
            assertEquals(TrackCatalog.YouTubeMusic, result.catalog)
            assertEquals(listOf(track), result.tracks)
        }
    }

    @Test
    fun emptySearchIsNotAnOutage() = runBlocking {
        assertTrue(searchInOrder(order) { emptyList() }.anyAvailable)
        assertFalse(searchInOrder(order) { null }.anyAvailable)
    }

    @Test
    fun bothCatalogsStartAndSpotifyWinsOverEarlierYoutubeResponse() = runBlocking {
        val youtubeStarted = CompletableDeferred<Unit>()
        val spotifyTrack = track.copy(id = "spotify", isrcCode = "USABC2400001")
        val duplicate = track.copy(id = "youtube-duplicate", isrcCode = "USABC2400001")
        val unique = track.copy(id = "youtube-unique", isrcCode = "USABC2400002")
        val both = withTimeout(1_000) { searchBothCatalogs(TrackSearchOrder.SpotifyAndYouTube.catalogs) {
            when (it) {
                TrackCatalog.Spotify -> { youtubeStarted.await(); listOf(spotifyTrack) }
                TrackCatalog.YouTubeMusic -> { youtubeStarted.complete(Unit); listOf(duplicate, unique) }
            }
        } }
        assertEquals(listOf(spotifyTrack.id, unique.id), both.rows.map { it.track.id })
        assertEquals(listOf(TrackCatalog.Spotify, TrackCatalog.YouTubeMusic), both.rows.map { it.catalog })
        assertEquals(setOf(TrackCatalog.Spotify, TrackCatalog.YouTubeMusic), both.rows.first().catalogs)
        assertEquals(listOf(spotifyTrack.id, duplicate.id), both.rows.first().recordingIds)
        assertEquals(listOf(unique.id), both.rows.last().recordingIds)
        assertTrue(both.anyAvailable)
    }

    @Test
    fun failedSpotifyKeepsYoutubeResults() = runBlocking {
        val result = searchBothCatalogs(TrackSearchOrder.SpotifyAndYouTube.catalogs) {
            if (it == TrackCatalog.Spotify) null else listOf(track)
        }
        assertEquals(listOf(CatalogTrack(TrackCatalog.YouTubeMusic, track)), result.rows)
    }
}
