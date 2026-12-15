package org.spotube.spotube.modules.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.spotube.modules.plugin.PluginEntry
import org.spotube.spotube.modules.plugin.browseCatalogSelection
import org.spotube.spotube.modules.plugin.catalogLoginRequired
import org.spotube.spotube.modules.search.TrackCatalog

class HomeCatalogSwitchTest {
    private val spotify = plugin("Spotify", "Sonic Liberation", PluginAbility.METADATA)
    private val youtube = plugin("YouTube Music", "Piper Plumber", PluginAbility.METADATA)
    private val audio = plugin("Audio", "Built-in", PluginAbility.AUDIO)
    private val lyrics = plugin("Lyrics", "Built-in", PluginAbility.LYRICS)

    @Test
    fun switchesMetadataWithoutChangingOtherSources() {
        val installed = listOf(spotify, youtube, audio, lyrics)
        val old = mapOf(PluginAbility.METADATA to spotify, PluginAbility.AUDIO to audio, PluginAbility.LYRICS to lyrics)
        val switched = browseCatalogSelection(old, installed, TrackCatalog.YouTubeMusic)
        assertEquals(old + (PluginAbility.METADATA to youtube), switched)
        assertEquals(old, browseCatalogSelection(requireNotNull(switched), installed, TrackCatalog.Spotify))
        assertNull(browseCatalogSelection(old, listOf(spotify, audio), TrackCatalog.YouTubeMusic))
    }

    @Test
    fun unrelatedAuthenticationNeverPromptsOnYouTube() {
        assertFalse(catalogLoginRequired(youtube.id, spotify.id, true))
        assertFalse(catalogLoginRequired(youtube.id, youtube.id, false))
        assertTrue(catalogLoginRequired(youtube.id, youtube.id, true))
    }

    @Test
    fun spotifyContentAndErrorAreNotShownInsideYouTube() {
        val old = HomeScreenState.Error("Spotify login", spotify.id)
        assertEquals(HomeScreenState.Loading, homeStateForCatalog(old, spotify.id, false))
        assertEquals(HomeScreenState.Loading, homeStateForCatalog(old, youtube.id, true))
        val ready = HomeScreenState.Data.Loaded(emptyList(), emptyList(), null, emptyMap(), emptyMap(), youtube.id)
        assertEquals(ready, homeStateForCatalog(ready, youtube.id, true))
    }

    @Test
    fun previouslyOpenedCatalogIsVisibleWhileItsPluginStarts() {
        val youtubeScreen = HomeScreenState.Data.Loaded(emptyList(), emptyList(), "new-releases", emptyMap(), emptyMap(), youtube.id)
        val spotifyScreen = youtubeScreen.copy(providerId = spotify.id, selectedGenreId = "featured")
        assertEquals(youtubeScreen, homeStateForCatalog(spotifyScreen, youtube.id, false, youtubeScreen))
        assertEquals(youtubeScreen, homeStateForCatalog(HomeScreenState.Loading, youtube.id, true, youtubeScreen))
        assertEquals(HomeScreenState.Loading, homeStateForCatalog(HomeScreenState.Loading, youtube.id, false, spotifyScreen))
        val fresh = youtubeScreen.copy(selectedGenreId = "recommendations")
        assertEquals(fresh, homeStateForCatalog(fresh, youtube.id, true, youtubeScreen))
    }

    private fun plugin(name: String, author: String, ability: PluginAbility) =
        PluginEntry(name, "1", "1", "", author, emptyList(), listOf(ability),
            contact = "", repository = "", bugs = "", license = "")
}
