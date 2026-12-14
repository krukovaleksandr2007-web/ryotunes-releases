package org.spotube.spotube.modules.library.playlist

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumListTile
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.audioplayer.withCleanArtistCredits
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.component.MusicFailure
import org.spotube.spotube.core.ui.component.musicFailure
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.spotube.modules.plugin.PluginEntry
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.search.TrackCatalog
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import spotube.composeapp.generated.resources.*

internal fun PluginEntry.playlistCatalog(): TrackCatalog? = TrackCatalog.entries.firstOrNull {
    it.pluginName.equals(name, ignoreCase = true) && it.author == author && PluginAbility.METADATA in abilities
}

internal fun PluginManagerStates.Data.otherPlaylistCatalog(): PluginEntry? {
    val primary = selectedPlugins[PluginAbility.METADATA] ?: return null
    val current = primary.playlistCatalog() ?: return null
    return plugins.firstOrNull { it.playlistCatalog()?.let { catalog -> catalog != current } == true }
}

internal data class CatalogPlaylistPage(
    val rows: List<MetadataPlaylist> = emptyList(),
    val next: PaginationStrategy? = null,
    val loading: Boolean = false,
    val issue: MusicFailure? = null,
)

internal suspend fun PluginManager.fetchCatalogPlaylists(
    plugin: PluginEntry, pagination: PaginationStrategy?,
): CatalogPlaylistPage = try {
    withTimeout(8_000) {
        withPluginService(plugin) {
            if (coreAPI.requiresAuthentication && !coreAPI.loggedInFlow.value) {
                CatalogPlaylistPage(issue = MusicFailure.SignIn)
            } else {
                val page = metadataPlaylistAPI.savedPlaylists(pagination)
                CatalogPlaylistPage(rows = page.items, next = page.nextPagination)
            }
        }
    }
} catch (_: TimeoutCancellationException) {
    CatalogPlaylistPage(issue = MusicFailure.Timeout)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    CatalogPlaylistPage(issue = musicFailure(failure))
}

internal suspend fun PluginManager.fetchCatalogPlaylistTracks(
    plugin: PluginEntry, playlistId: String, pagination: PaginationStrategy?,
) = withTimeout(10_000) {
    withPluginService(plugin) { metadataPlaylistAPI.getPlaylistTracks(playlistId, pagination) }
}

@Composable
internal fun CatalogPlaylistScreen(pluginId: String, playlistId: String, title: String) {
    val plugins = koinInject<PluginManager>()
    val audioQueue = koinInject<AudioPlayerQueue>()
    val jam = koinInject<JamRoomService>()
    val scope = rememberCoroutineScope()
    val pluginGraph by plugins.state.collectAsState()
    val entry = (pluginGraph as? PluginManagerStates.Data)?.plugins?.firstOrNull {
        it.id == pluginId && it.playlistCatalog() != null
    }
    var items by remember(pluginId, playlistId) { mutableStateOf(emptyList<MetadataTrack>()) }
    var next by remember(pluginId, playlistId) { mutableStateOf<PaginationStrategy?>(null) }
    var loading by remember(pluginId, playlistId) { mutableStateOf(true) }
    var issue by remember(pluginId, playlistId) { mutableStateOf<MusicFailure?>(null) }
    suspend fun load(reset: Boolean) {
        val provider = entry ?: return
        val pageKey = if (reset) null else next ?: return
        loading = true
        issue = null
        try {
            val page = plugins.fetchCatalogPlaylistTracks(provider, playlistId, pageKey)
            val playable = if (provider.playlistCatalog() == TrackCatalog.YouTubeMusic)
                page.items.map { it.withCleanArtistCredits() } else page.items
            items = if (reset) playable else items + playable
            next = page.nextPagination?.takeUnless { it == pageKey }
        } catch (_: TimeoutCancellationException) {
            issue = MusicFailure.Timeout
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            issue = musicFailure(failure)
        } finally { loading = false }
    }
    LaunchedEffect(entry) { if (entry != null) load(reset = true) else loading = false }
    fun play(index: Int) {
        if (jam.role.value == JamRole.Guest || items.isEmpty()) return
        val queue = items.map { QueueEntry.StreamingTrack(it, "") }
        scope.launch { audioQueue.load(queue, autoPlay = true, startPosition = index) }
    }
    Column(Modifier.fillMaxSize()) {
        ApplicationMainBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalAppShellBottomInset.current + 12.dp,
        )) {
            item {
                if (entry == null) Text(stringResource(Res.string.ryo_failure_catalog))
                else Text(entry.name, style = AppTheme.typography.labelLarge, color = AppTheme.colors.primary)
            }
            if (items.isNotEmpty()) item {
                MillenniumButton(onClick = { play(0) }) { Text(stringResource(Res.string.ryo_catalog_play_visible)) }
            }
            itemsIndexed(items, key = { index, track -> "${track.id}:$index" }) { index, track ->
                MillenniumListTile(
                    title = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    subtitle = { Text(track.artists.joinToString { it.name }.ifBlank {
                        stringResource(Res.string.media_unknown_artist)
                    }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { play(index) },
                )
            }
            item {
                when {
                    loading -> Text(stringResource(Res.string.search_loading_tracks))
                    issue != null -> Column {
                        Text(stringResource(requireNotNull(issue).text))
                        MillenniumButton(onClick = { scope.launch { load(reset = items.isEmpty()) } }) {
                            Text(stringResource(Res.string.ryo_failure_retry))
                        }
                    }
                    next != null -> MillenniumButton(onClick = { scope.launch { load(reset = false) } }) {
                        Text(stringResource(Res.string.ryo_library_load_more))
                    }
                    entry != null && items.isEmpty() -> Text(stringResource(Res.string.search_no_results))
                }
            }
        }
    }
}
