package org.spotube.spotube.modules.artist

import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbumType
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.modules.library.local.buildLocalArtists
import org.spotube.spotube.modules.library.local.mergeArtistLibraryTracks
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ArtistLibraryIdentityTest {
    @Test
    fun compactsCapsWhitespaceAndTopicWithoutErasingMeaningfulPunctuation() {
        assertEquals(artistLibraryKey("  МЁД\u00a0  Музыка "), artistLibraryKey("мёд музыка — Topic"))
        assertNotEquals(artistLibraryKey("T.I."), artistLibraryKey("TI"))
        val copies = distinctCatalogArtists(listOf(person("first", "Artist"), person("second", "ARTIST - Topic")))
        assertEquals(listOf("first"), copies.map { it.id })
    }

    @Test
    fun localAndOnlineTracksShareOneArtistWithoutDuplicatePlaybackRows() {
        val local = buildLocalArtists(listOf(
            LocalMediaTrack("/first", "Первый", listOf("ARTIST - Topic", "Гость"), 180_000),
            LocalMediaTrack("/second", "Второй", listOf("Artist"), 205_000),
        ))
        val merged = mergeArtistLibraryTracks(local, listOf(
            song("duplicate", "Первый", "Artist", 181_000),
            song("online", "Третий", "Artist", 195_000),
            song("online-only", "Новинка", "Новый", 220_000),
        ))
        val group = merged.single { it.key == "artist" }
        assertEquals(2, group.tracks.size)
        assertEquals(listOf("online"), group.onlineTracks.map { it.id })
        assertEquals(3, group.trackCount)
        assertEquals(1, merged.single { it.key == "гость" }.tracks.size)
        assertEquals(1, merged.single { it.key == "новый" }.onlineTracks.size)
    }

    @Test
    fun knownReleaseDatesSortDescendingAndUnknownStayAtTheEnd() {
        val old = song("old", "Старый", "Artist", 155_000, "2022")
        val fresh = song("fresh", "Новый", "Artist", 155_000, "2025-03")
        val newer = song("newer", "Новый", "Artist", 155_000, "2025-04-04")
        val unknown = song("unknown", "Без даты", "Artist", 155_000)
        assertEquals(listOf(newer, fresh, old, unknown), newestArtistSongs(listOf(old, unknown, fresh, newer)))
        assertNull(artistReleaseEpochMillis("2024-13-01"))
    }

    private fun person(id: String, name: String) = MetadataArtist.Basic(id, name, emptyList(), null)

    private fun song(id: String, title: String, artist: String, length: Long, date: String? = null): MetadataTrack {
        val authors = listOf(person("a", artist))
        val album = date?.let { MetadataAlbum.Detailed(it, emptyList(), 1, "id", "Release", null,
            emptyList(), MetadataAlbumType.Album, authors, null) }
        return MetadataTrack(id, title, length, null, null, authors, album, null, null, null, null, null)
    }
}
