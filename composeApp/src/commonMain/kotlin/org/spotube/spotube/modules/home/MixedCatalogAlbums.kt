package org.spotube.spotube.modules.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import spotube.composeapp.generated.resources.ryo_catalog_album_source_empty
import spotube.composeapp.generated.resources.search_loading_albums
import org.spotube.spotube.core.ui.coverflow.Coverflow
import org.spotube.spotube.core.ui.coverflow.CoverflowParams
import org.spotube.spotube.core.ui.coverflow.rememberCoverflowState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.composeunstyled.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.core.ui.component.artworkUrl
import org.spotube.spotube.core.ui.component.cards.MediaArtwork
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.modules.library.playlist.playlistCatalog
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.spotube.modules.plugin.PluginEntry
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.search.TrackCatalog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.ryo_catalog_album_mix

internal data class HomeCatalogAlbum(val pluginId: String, val catalog: TrackCatalog, val album: MetadataAlbum)

internal fun interleaveCatalogAlbums(bySource: List<List<HomeCatalogAlbum>>): List<HomeCatalogAlbum> = buildList {
    val seen = hashSetOf<Pair<String, String>>()
    for (i in 0 until (bySource.maxOfOrNull { it.size } ?: 0)) {
        for (albums in bySource) {
            val row = albums.getOrNull(i) ?: continue
            if (seen.add(row.pluginId to row.album.id)) add(row)
        }
    }
}

internal data class HomeAlbumFeeds(
    val rows: Map<TrackCatalog, List<HomeCatalogAlbum>>,
    val pending: Set<TrackCatalog>,
)

private fun albumCoverRequest(context: PlatformContext, row: HomeCatalogAlbum): ImageRequest? {
    val url = artworkUrl(row.album.thumbnails, targetPx = 480) ?: return null
    return ImageRequest.Builder(context).data(url).size(480).crossfade(false).build()
}

@Composable
internal fun rememberHomeAlbumFeeds(version: Int, enabled: Boolean): HomeAlbumFeeds? {
    if (!enabled) return null
    val plugins = koinInject<PluginManager>()
    val repo = koinInject<HomeScreenRepository>()
    val sourcesFlow = remember(plugins) {
        plugins.state.map { graph ->
            val installed = (graph as? PluginManagerStates.Data)?.plugins.orEmpty()
            TrackCatalog.entries.mapNotNull { catalog -> installed.firstOrNull { it.playlistCatalog() == catalog } }
        }.distinctUntilChanged()
    }
    val sources by sourcesFlow.collectAsStateWithLifecycle(emptyList())
    val activeSlot by plugins.selectedMetadataPlugin.collectAsStateWithLifecycle()
    val authFlow = remember(activeSlot) { activeSlot?.loggedInFlow }
    val activeAuthenticated = if (authFlow != null) {
        val auth by authFlow.collectAsStateWithLifecycle()
        auth
    } else false
    var batches by remember(sources) { mutableStateOf<Map<TrackCatalog, List<HomeCatalogAlbum>>>(emptyMap()) }
    var finished by remember(sources) { mutableStateOf<Set<TrackCatalog>>(emptySet()) }
    val observedAuth = remember(sources) { mutableMapOf<String, Boolean>() }
    val imageContext = LocalPlatformContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(sources, version, imageContext, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            coroutineScope {
                sources.forEach { entry ->
                    val catalog = entry.playlistCatalog() ?: return@forEach
                    launch {
                        var force = version != 0
                        while (true) {
                            val rows = repo.catalogAlbums(entry, force)
                            if (rows != null && (rows.isNotEmpty() || catalog !in batches)) {
                                batches = batches + (catalog to rows)
                            }
                            finished = finished + catalog
                            // Warm only the first few visible covers, not the entire carousel.
                            val loader = SingletonImageLoader.get(imageContext)
                            rows.orEmpty().take(3).forEach { row ->
                                albumCoverRequest(imageContext, row)?.let { loader.execute(it) }
                            }
                            force = true
                            delay(if (rows.isNullOrEmpty()) 60_000 else 10 * 60_000L)
                        }
                    }
                }
            }
        }
    }
    // Finishing sign-in should renew only that provider, not the other tab's warm data.
    LaunchedEffect(sources, activeSlot?.pluginId, activeAuthenticated, finished) {
        val source = sources.firstOrNull { it.id == activeSlot?.pluginId } ?: return@LaunchedEffect
        val catalog = source.playlistCatalog() ?: return@LaunchedEffect
        val previous = observedAuth.put(source.id, activeAuthenticated)
        if (!activeAuthenticated) {
            if (previous == true) batches = batches - catalog
            return@LaunchedEffect
        }
        if (catalog in finished && batches[catalog].isNullOrEmpty()) {
            repo.catalogAlbums(source, force = true)?.takeIf { it.isNotEmpty() }?.let {
                batches = batches + (catalog to it)
            }
        }
    }
    val present = sources.mapNotNull { it.playlistCatalog() }.toSet()
    return HomeAlbumFeeds(batches, present - finished)
}

private val catalogueNewReleaseTerms = listOf("new release", "новые релиз", "новинк", "new album")

internal suspend fun PluginManager.requestHomeCatalogAlbums(entry: PluginEntry): List<HomeCatalogAlbum>? {
    val catalog = entry.playlistCatalog() ?: return null
    return try {
        withTimeoutOrNull(10_000) {
            withPluginService(entry) {
                val needsLogin = coreAPI.requiresAuthentication
                if (needsLogin && !coreAPI.loggedInFlow.first()) return@withPluginService emptyList()
                val genres = withTimeoutOrNull(2_000) {
                    try { metadataBrowseAPI.genres() } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) { emptyList() }
                }.orEmpty()
                fun releaseLabel(title: String) = catalogueNewReleaseTerms.any { title.contains(it, ignoreCase = true) }
                val genre = genres.firstOrNull { releaseLabel(it.name) } ?: genres.firstOrNull()
                val sections = genre?.let {
                    withTimeoutOrNull(2_750) {
                        try { metadataBrowseAPI.list(it.id).items } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) { emptyList() }
                    }
                }.orEmpty()
                fun albums(items: List<MetadataBrowseItem>): List<MetadataAlbum> = items.mapNotNull {
                    when (it) {
                        is MetadataBrowseItem.Album -> it.data
                        is MetadataBrowseItem.Track -> it.data.album
                        else -> null
                    }
                }
                val browseAlbums = albums(sections.sortedByDescending { releaseLabel(it.title) }.flatMap { it.items })
                val featured = if (browseAlbums.distinctBy { it.id }.size < 10) withTimeoutOrNull(2_500) {
                    try { albums(metadataBrowseAPI.featured()) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { emptyList() }
                }.orEmpty() else emptyList()
                val alternate = if ((browseAlbums + featured).distinctBy { it.id }.size < 4) {
                    genres.firstOrNull { it.id != genre?.id }?.let { backup ->
                        withTimeoutOrNull(1_750) {
                            try { albums(metadataBrowseAPI.list(backup.id).items.flatMap { it.items }) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { emptyList() }
                        }
                    }.orEmpty()
                } else emptyList()
                if (needsLogin && !coreAPI.loggedInFlow.first()) return@withPluginService emptyList()
                (browseAlbums + featured + alternate).filter { it.id.isNotBlank() }
                    .distinctBy { it.id }.take(18).map { HomeCatalogAlbum(entry.id, catalog, it) }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun HomeCatalogAlbums(
    feeds: HomeAlbumFeeds,
    selected: TrackCatalog,
    onSelect: (TrackCatalog) -> Unit,
) {
    var spotifyPosition by rememberSaveable { mutableIntStateOf(0) }
    var youtubePosition by rememberSaveable { mutableIntStateOf(0) }
    val rows = feeds.rows[selected].orEmpty()
    val isSpotify = selected == TrackCatalog.Spotify
    val navigation = koinInject<NavigationCommands>()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.ryo_catalog_album_mix), style = AppTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrackCatalog.entries.forEach { catalog ->
                val current = catalog == selected
                val fill = if (current) catalog.catalogAccent else AppTheme.colors.surfaceVariant
                Row(
                    Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(percent = 50))
                        .background(fill)
                        .clickable(role = Role.Tab) { onSelect(catalog) }
                        .semantics { this.selected = current }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Image(painterResource(catalog.icon), null, Modifier.size(15.dp))
                    Text(catalog.pluginName,
                        color = if (current) catalog.catalogAccent.catalogButtonForeground else AppTheme.colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (rows.isEmpty()) {
            val loading = selected in feeds.pending
            Box(Modifier.fillMaxWidth().height(226.dp).padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center) {
                if (loading) Text(stringResource(Res.string.search_loading_albums),
                    style = AppTheme.typography.bodyMedium, color = AppTheme.colors.onSurfaceVariant)
                else MillenniumButton(onClick = { navigation.navigateTo(Routes.Plugins) }, style = MillenniumButtonStyle.Quiet) {
                    Text(stringResource(Res.string.ryo_catalog_album_source_empty), color = AppTheme.colors.onSurfaceVariant)
                }
            }
        } else key(selected) {
            CatalogAlbumCoverflow(rows, if (isSpotify) spotifyPosition else youtubePosition) { position ->
                if (position >= 0) {
                    if (isSpotify) spotifyPosition = position else youtubePosition = position
                }
            }
        }
    }
}

@Composable
private fun CatalogAlbumCoverflow(rows: List<HomeCatalogAlbum>, savedIndex: Int, saveIndex: (Int) -> Unit) {
    val navigation = koinInject<NavigationCommands>()
    val plugins = koinInject<PluginManager>()
    val context = LocalPlatformContext.current
    val initial = remember { savedIndex.coerceIn(0, rows.lastIndex) }
    val state = rememberCoverflowState(initial, saveIndex)
    Coverflow(
        modifier = Modifier.fillMaxWidth().height(226.dp),
        state = state,
        params = CoverflowParams(size = 1f, offset = .68f, angle = 44f, shift = .25f, zoom = .79f),
    ) {
        items(count = rows.size, key = { index -> rows[index].let { it.pluginId + "|" + it.album.id } }) { index ->
            val entry = rows[index]
            val album = entry.album
            val cover = remember(context, entry) { albumCoverRequest(context, entry) }
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button) {
                if (index != state.selectedIndex && rows.size > 1) {
                    state.scrollToItem(index)
                } else {
                    val active = (plugins.state.value as? PluginManagerStates.Data)
                        ?.selectedPlugins?.get(PluginAbility.METADATA)
                    navigation.navigateTo(if (active?.id == entry.pluginId) Routes.Album(album.id)
                        else Routes.CatalogAlbum(entry.pluginId, album.id, album.title))
                }
            }) {
                MediaArtwork(cover, album.title, Modifier.fillMaxSize(), shape = RoundedCornerShape(15.dp))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                    Color.Transparent, Color.Transparent, Color.Black.copy(alpha = .87f)))))
                Column(Modifier.align(Alignment.BottomStart).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = AppTheme.typography.titleMedium, color = Color.White)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Image(painterResource(entry.catalog.icon), entry.catalog.pluginName, Modifier.size(16.dp))
                        Text(album.artists.joinToString { it.name }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = AppTheme.typography.bodySmall, color = Color.White.copy(alpha = .84f))
                    }
                }
            }
        }
    }
}
