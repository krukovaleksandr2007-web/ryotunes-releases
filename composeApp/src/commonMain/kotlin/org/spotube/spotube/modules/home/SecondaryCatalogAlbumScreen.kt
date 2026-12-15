package org.spotube.spotube.modules.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.audioplayer.withCleanArtistCredits
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.core.ui.component.CollectionView
import org.spotube.spotube.core.ui.component.MusicFailure
import org.spotube.spotube.core.ui.component.artworkUrl
import org.spotube.spotube.core.ui.component.musicFailure
import org.spotube.spotube.modules.library.playlist.playlistCatalog
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.search.TrackCatalog

@Composable
internal fun SecondaryCatalogAlbumScreen(pluginId: String, albumId: String, suppliedTitle: String) {
    val plugins = koinInject<PluginManager>()
    val queue = koinInject<AudioPlayerQueue>()
    val jam = koinInject<JamRoomService>()
    val guestFlow = remember(jam) { jam.role.map { it == JamRole.Guest } }
    val guest by guestFlow.collectAsStateWithLifecycle(false)
    val graph by plugins.state.collectAsStateWithLifecycle()
    val plugin = (graph as? PluginManagerStates.Data)?.plugins?.firstOrNull {
        it.id == pluginId && it.playlistCatalog() != null
    }
    val scope = rememberCoroutineScope()
    var album by remember(pluginId, albumId) { mutableStateOf<MetadataAlbum.Detailed?>(null) }
    var tracks by remember(pluginId, albumId) { mutableStateOf(emptyList<MetadataTrack>()) }
    var next by remember(pluginId, albumId) { mutableStateOf<PaginationStrategy?>(null) }
    var loading by remember(pluginId, albumId) { mutableStateOf(true) }
    var issue by remember(pluginId, albumId) { mutableStateOf<MusicFailure?>(null) }

    suspend fun load(reset: Boolean) {
        val provider = plugin ?: run {
            issue = MusicFailure.Unavailable
            loading = false
            return
        }
        val pageKey = if (reset) null else next ?: return
        if (!reset && loading) return
        loading = true
        issue = null
        try {
            val (header, page) = withTimeout(10_000) {
                plugins.withPluginService(provider) {
                    val details = if (reset) metadataAlbumAPI.getAlbum(albumId) else null
                    details to metadataAlbumAPI.getAlbumTracks(albumId, pageKey)
                }
            }
            if (header != null) album = header
            val playable = if (provider.playlistCatalog() == TrackCatalog.YouTubeMusic)
                page.items.map { it.withCleanArtistCredits() } else page.items
            tracks = (if (reset) playable else tracks + playable).distinctBy { it.id }
            next = page.nextPagination?.takeUnless { it == pageKey }
        } catch (_: TimeoutCancellationException) {
            issue = MusicFailure.Timeout
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            issue = musicFailure(failure)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(plugin, albumId) { load(reset = true) }
    val entries = remember(tracks) { tracks.map { QueueEntry.StreamingTrack(it, "") } }
    fun play(start: Int = 0, shuffle: Boolean = false) {
        if (guest || start !in entries.indices) return
        scope.launch { queue.load(if (shuffle) entries.shuffled() else entries, startPosition = start) }
    }

    CollectionView(
        catalogAccent = plugin?.playlistCatalog()?.catalogAccent,
        mobileAlbum = true,
        title = album?.title ?: suppliedTitle,
        description = listOfNotNull(plugin?.name, album?.releaseDate?.takeIf { it.isNotBlank() }).joinToString(" • "),
        imageURL = artworkUrl(album?.thumbnails.orEmpty()).orEmpty(),
        ownerName = album?.artists?.joinToString { it.name }.orEmpty(),
        ownerImageURL = null,
        onOwnerClick = {},
        onPlay = { play() },
        onShufflePlay = { play(shuffle = true) },
        onAddToQueue = { if (!guest && entries.isNotEmpty()) scope.launch { queue.addAllToQueue(entries) } },
        showFollowButton = false,
        onBulkDownload = null,
        tracks = tracks,
        onTrackClick = { selected -> play(tracks.indexOfFirst { it.id == selected.id }) },
        hasMore = next != null,
        onLoadNextPage = { scope.launch { load(reset = false) } },
        isLoading = loading && tracks.isEmpty(),
        isLoadingNextPage = loading && tracks.isNotEmpty(),
        error = issue?.let { stringResource(it.text) },
        onRetry = { scope.launch { load(reset = tracks.isEmpty()) } },
        isJamGuest = guest,
    )
}
