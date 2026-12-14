package org.spotube.spotube.modules.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbumType
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.Thumbnail
import org.spotube.spotube.core.ui.component.artworkUrl
import org.spotube.spotube.core.ui.component.representativeArtworkColor
import org.spotube.spotube.core.ui.component.softArtworkTint
import org.spotube.spotube.modules.saved_tracks.FavoriteOverrides
import org.spotube.spotube.modules.search.TrackCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtworkAndDiscoveryTest {
    @Test fun coverSamplingAndContrast() {
        val red = 0xffc34345.toInt()
        val grey = 0xffa4a4a4.toInt()
        assertEquals(red, representativeArtworkColor(IntArray(100) { if (it < 26) red else grey }))
        assertEquals(grey, representativeArtworkColor(IntArray(128) { grey }))
        assertNull(representativeArtworkColor(IntArray(40)))
        val foreground = Color(0xFFD4D2D4)
        val brightArt = softArtworkTint(Color.White, Color(0xFF17171A), .29f)
        assertTrue((foreground.luminance() + .05f) / (brightArt.luminance() + .05f) > 4.5f)
        val tinted = softArtworkTint(Color(red), Color(0xFF17171A), .29f)
        assertTrue(tinted.red > tinted.blue)
    }

    @Test fun expandedCoverUsesActualSquareResolution() {
        val thumbs = listOf(Thumbnail("tiny", 45, 45), Thumbnail("wide", 1800, 130),
            Thumbnail("grid", 160, 160), Thumbnail("detail", 640, 640))
        assertEquals("detail", artworkUrl(thumbs))
        assertEquals("grid", artworkUrl(thumbs, 160))
        assertEquals("tiny", artworkUrl(thumbs.take(1), 160))
        assertNull(artworkUrl(listOf(Thumbnail("", 900, 900))))
    }

    @Test fun downloadsRespectManualUnlikes() {
        val initial = FavoriteOverrides()
        val downloaded = initial.withDownloadedFavorite("track")
        assertTrue(downloaded.isFavorite("track", emptySet()))
        assertEquals(downloaded, downloaded.withDownloadedFavorite("track"))
        val manuallyRemoved = downloaded.withFavorite("track", false)
        assertFalse(manuallyRemoved.withDownloadedFavorite("track").isFavorite("track", setOf("track")))
        assertEquals(initial, initial.withDownloadedFavorite(""))
    }

    @Test fun carouselCombinesSourcesWithoutIdCollisions() {
        fun album(plugin: String, catalog: TrackCatalog, id: String) = HomeCatalogAlbum(plugin, catalog,
            MetadataAlbum.Basic(id, id, null, emptyList(), MetadataAlbumType.Album, emptyList(), null))
        val s1 = album("s", TrackCatalog.Spotify, "same")
        val s2 = album("s", TrackCatalog.Spotify, "next")
        val y1 = album("y", TrackCatalog.YouTubeMusic, "same")
        assertEquals(listOf(s1, y1, s2), interleaveCatalogAlbums(listOf(listOf(s1, s2, s1), listOf(y1))))
        assertEquals(listOf(y1), interleaveCatalogAlbums(listOf(emptyList(), listOf(y1))))
    }
}
