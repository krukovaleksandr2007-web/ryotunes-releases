package org.spotube.spotube.modules.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.*
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.asLocalArtistNames
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import org.spotube.spotube.core.zipline.host_apis.normalizeSpotifyArtistBiography
import org.spotube.spotube.modules.saved_tracks.FavoriteOverrides
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.lyrics.lyricsMetadata
import org.spotube.spotube.modules.lyrics.LyricsTiming

class LegacyDownloadAndArtistTest {
    @Test
    fun spotifyNullBiographyDoesNotAffectOtherFields() {
        val raw = """{"data":{"artistUnion":{"profile":{"name":"Artist","biography":{"text":null,"type":"BIOGRAPHY"}},"other":{"text":null}}}}"""
        val original = Json.parseToJsonElement(raw).jsonObject["data"]!!.jsonObject["artistUnion"]!!.jsonObject
        val parsed = Json.parseToJsonElement(normalizeSpotifyArtistBiography(raw)).jsonObject.getValue("data").jsonObject["artistUnion"]!!.jsonObject
        assertEquals("", parsed["profile"]!!.jsonObject["biography"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(original["other"], parsed["other"])
        assertEquals("Artist", parsed["profile"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val valid = raw.replace("\"text\":null", "\"text\":\"Original\"")
        assertEquals(valid, normalizeSpotifyArtistBiography(valid))
        val failed = """{"error":{"biography":{"text":null}}}"""
        assertEquals(failed, normalizeSpotifyArtistBiography(failed))
    }

    private fun track(credit: String, length: Long) = MetadataTrack(
        "track", "Forever Young", length,
        null, null, listOf(MetadataArtist.Basic("id", credit, emptyList(), null)),
        null, null, null, null, null, null,
    )

    @Test
    fun keepsRealNumericArtistsAndRejectsAmbiguousMatches() {
        assertTrue(isUsableArtistCredit("25/17"))
        assertTrue(isUsableArtistCredit("104"))
        assertFalse(isUsableArtistCredit("1:55"))
        assertFalse(isUsableArtistCredit("2:33"))
        val bad = track("2:33", 153_000)
        val spotify = track("FACE", 153_350)
        assertEquals(listOf("FACE"), bad.asLocalArtistNames(listOf(spotify)))
        assertEquals(emptyList<String>(), bad.asLocalArtistNames(listOf(spotify, track("another artist", 153_820))))
        assertEquals(emptyList<String>(), bad.asLocalArtistNames(listOf(track("other version", 180_000))))
    }

    @Test
    fun lyricsForSavedTrackKeepsPlaybackTimingWithoutLeakingLocation() {
        val path = "content://media/external/audio/media/42"
        val local = QueueEntry.LocalTrack("Forever Young", listOf("FACE", "2:33"), 153_000, "Album", url = path)
        val query = local.lyricsMetadata() ?: error("Expected a query")
        assertEquals("Forever Young", query.title)
        assertEquals(listOf("FACE"), query.artists.map { it.name })
        assertEquals(153_000L, query.durationMs)
        assertFalse(query.id.contains(path))
        assertEquals(null, query.externalUri)
        assertEquals(null, local.copy(artists = listOf("2:33")).lyricsMetadata())
        val timing = LyricsTiming(speedPercent = 110, offsetMs = 250)
        assertEquals(11_250L, timing.textPosition(10_000))
        assertEquals(10_000L, timing.audioPosition(11_250))
    }

    @Test
    fun oldDownloadUsesPhysicalIdentityAndRespectsManualUnlike() {
        val downloaded = "content://media/external/downloads/42"
        val player = "content://media/external/audio/media/42"
        val otherDisk = "content://media/1A2B-3C4D/audio/media/42"
        assertEquals(downloadFileIdentity(downloaded), downloadFileIdentity(player))
        assertNotEquals(downloadFileIdentity(downloaded), downloadFileIdentity(otherDisk))
        val own = listOf("/storage/emulated/0/Download/Spotube")
        assertTrue(isLegacyDownloadPath("/storage/emulated/0/Download/Spotube/song.mp3", own))
        assertFalse(isLegacyDownloadPath("/storage/emulated/0/Download/SpotubeBackup/song.mp3", own))
        assertFalse(isLegacyDownloadPath("/storage/emulated/0/Download/Spotube/../song.mp3", own))
        val id = "device-file:old-track"
        val liked = FavoriteOverrides().withDownloadedFavorite(id)
        assertTrue(liked.isFavorite(id, emptySet()))
        assertFalse(liked.withFavorite(id, false).withDownloadedFavorite(id).isFavorite(id, emptySet()))
    }
}
