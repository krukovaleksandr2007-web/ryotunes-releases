package org.spotube.spotube.modules.search

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumListTile
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSearchResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSupportedSearchType
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.core.audioplayer.confirmYoutubeArtistCredits
import org.spotube.spotube.core.audioplayer.needsArtistConfirmation
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.spotube.core.ui.component.AdaptiveDropdownBottomSheet
import org.spotube.spotube.core.ui.component.AdaptiveMenuItem
import org.spotube.spotube.core.ui.component.FavoriteHeartIcon
import org.spotube.spotube.core.ui.component.favoriteTrackMenuItem
import org.spotube.spotube.core.ui.component.MusicFailure
import org.spotube.spotube.core.ui.component.musicFailure
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.modules.downloads.DownloadStatus
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.Iconsax3DotsMore
import org.spotube.spotube.resources.iconsax.IconsaxCheckCircle
import org.spotube.spotube.resources.iconsax.IconsaxDirectboxReceive
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import spotube.composeapp.generated.resources.*

internal enum class TrackCatalog(val pluginName: String, val author: String, val icon: DrawableResource) {
    Spotify("Spotify", "Sonic Liberation", Res.drawable.ryo_spotify_badge),
    YouTubeMusic("YouTube Music", "Piper Plumber", Res.drawable.ryo_youtube_badge),
}

internal enum class TrackSearchOrder(
    val setting: String, val label: StringResource, val catalogs: List<TrackCatalog>,
) {
    Selected("selected", Res.string.ryo_catalog_default, emptyList()),
    SpotifyAndYouTube("spotify-and-youtube", Res.string.ryo_catalog_parallel_spotify_first, listOf(TrackCatalog.Spotify, TrackCatalog.YouTubeMusic)),
    SpotifyFirst("spotify-first", Res.string.ryo_catalog_spotify_first, listOf(TrackCatalog.Spotify, TrackCatalog.YouTubeMusic)),
    YouTubeFirst("youtube-first", Res.string.ryo_catalog_youtube_first, listOf(TrackCatalog.YouTubeMusic, TrackCatalog.Spotify));

    companion object {
        fun fromSetting(setting: String) = entries.firstOrNull { it.setting == setting } ?: Selected
    }
}

internal data class OrderedSearchOutcome(val catalog: TrackCatalog?, val tracks: List<MetadataTrack>, val anyAvailable: Boolean)

internal suspend fun searchInOrder(
    order: List<TrackCatalog>, search: suspend (TrackCatalog) -> List<MetadataTrack>?,
): OrderedSearchOutcome {
    var anyAvailable = false
    for (catalog in order) {
        val tracks = search(catalog) ?: continue
        anyAvailable = true
        if (tracks.isNotEmpty()) return OrderedSearchOutcome(catalog, tracks, true)
    }
    return OrderedSearchOutcome(null, emptyList(), anyAvailable)
}

internal data class CatalogTrack(
    val catalog: TrackCatalog,
    val track: MetadataTrack,
    val matches: Map<TrackCatalog, Set<String>> = emptyMap(),
) {
    val recordingIds: List<String> get() = (listOf(track.id) + matches.values.flatten()).filter(String::isNotBlank).distinct()
    val catalogs: Set<TrackCatalog> get() = setOf(catalog) + matches.keys
}
internal data class ParallelSearchOutcome(val rows: List<CatalogTrack>, val anyAvailable: Boolean)

internal suspend fun PluginManager.confirmYoutubeSearchBatch(
    query: String, tracks: List<MetadataTrack>,
): List<MetadataTrack> {
    if (tracks.none { it.needsArtistConfirmation() }) return tracks
    // One bounded catalog lookup per query, not one network request per result.
    val credits = withTimeoutOrNull(1_800) { searchOneCatalog(TrackCatalog.Spotify, query) }.orEmpty()
    return withContext(Dispatchers.Default) { tracks.map { confirmYoutubeArtistCredits(it, credits) } }
}

private fun MetadataTrack.searchRecordingKey() =
    SearchRecordingKey(title, artists.map { it.name }, durationMs, explicit, isrcCode)

/** Search independently, merge in priority order, never let response speed determine priority. */
internal suspend fun searchBothCatalogs(
    order: List<TrackCatalog>,
    search: suspend (TrackCatalog) -> List<MetadataTrack>?,
): ParallelSearchOutcome = coroutineScope {
    val batches = order.map { catalog -> async { catalog to search(catalog) } }.awaitAll()
    withContext(Dispatchers.Default) {
        data class Candidate(var row: CatalogTrack, val keys: MutableList<SearchRecordingKey>)
        val rows = mutableListOf<Candidate>()
        val spotify = batches.firstOrNull { it.first == TrackCatalog.Spotify }?.second.orEmpty()
        for ((catalog, tracks) in batches) {
            for (rawTrack in tracks.orEmpty()) {
                // Inferred display credits are not proof for deduplication.
                if (rawTrack.id.isNotBlank() && rows.any { candidate ->
                        (candidate.row.catalog == catalog && candidate.row.track.id == rawTrack.id) ||
                            rawTrack.id in candidate.row.matches[catalog].orEmpty()
                    }) continue
                val recording = rawTrack.searchRecordingKey()
                // Length tolerances aren't transitive. Only attach an alternate when it
                // matches every recording on a single row, not just one prior alias.
                val match = rawTrack.id.takeIf(String::isNotBlank)?.let { rows.filter { candidate ->
                    candidate.row.catalog != catalog &&
                        candidate.keys.all { sameRecordingInSearch(it, recording) }
                }.singleOrNull() }
                if (match != null) {
                    val matches = match.row.matches
                    match.row = match.row.copy(matches = matches + (catalog to (matches[catalog].orEmpty() + rawTrack.id)))
                    match.keys += recording
                } else {
                    val display = if (catalog == TrackCatalog.YouTubeMusic) {
                        confirmYoutubeArtistCredits(rawTrack, spotify)
                    } else rawTrack
                    rows += Candidate(CatalogTrack(catalog, display), mutableListOf(recording))
                }
            }
        }
        ParallelSearchOutcome(rows.map { it.row }, batches.any { it.second != null })
    }
}

internal suspend fun PluginManager.searchOneCatalog(
    catalog: TrackCatalog, query: String, onFailure: (MusicFailure) -> Unit = {},
): List<MetadataTrack>? {
    val installed = (state.value as? PluginManagerStates.Data)?.plugins.orEmpty()
    val entry = installed.firstOrNull {
        it.name.equals(catalog.pluginName, ignoreCase = true) && it.author == catalog.author &&
            PluginAbility.METADATA in it.abilities
    } ?: run { onFailure(MusicFailure.Unavailable); return null }
    return try {
        withTimeoutOrNull(5_000) {
            withPluginService(entry) {
                val supports = metadataSearchAPI.supportedSearchTypes
                when {
                    MetadataSupportedSearchType.TRACK in supports -> metadataSearchAPI.searchTracks(query).items.map { it.data }
                    MetadataSupportedSearchType.ALL in supports -> metadataSearchAPI.search(query)
                        .filterIsInstance<MetadataSearchResult.Track>().map { it.data }
                    else -> emptyList()
                }.distinctBy { it.id }.take(30)
            }
        }.also { if (it == null) onFailure(MusicFailure.Timeout) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        onFailure(musicFailure(failure)); null
    }
}

@Composable
internal fun TrackCatalogOrderPicker(selected: TrackSearchOrder, onSelect: (TrackSearchOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        MillenniumButton(onClick = { open = !open }, style = MillenniumButtonStyle.Quiet) {
            Text(stringResource(Res.string.ryo_catalog_order, stringResource(selected.label)))
        }
        if (open) {
            TrackSearchOrder.entries.forEach { option ->
                MillenniumListTile(
                    selected = option == selected,
                    title = { Text(stringResource(option.label)) },
                    onClick = { open = false; onSelect(option) })
            }
        }
    }
}

@Composable
internal fun OrderedTrackResults(
    query: String,
    order: TrackSearchOrder,
    onPlay: (CatalogTrack) -> Unit,
    savedTrackIds: Set<String>,
    downloadStatus: (String) -> DownloadStatus?,
    onFavorite: (MetadataTrack) -> Unit,
    onDownload: (MetadataTrack) -> Unit,
    modifier: Modifier = Modifier,

) {
    val manager = koinInject<PluginManager>()
    val navigation = koinInject<NavigationCommands>()
    var retry by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<MusicFailure?>(null) }
    val plugins by manager.state.collectAsStateWithLifecycle()
    val pluginGeneration = (plugins as? PluginManagerStates.Data)?.generation
    val normalized = query.trim()
    val result by produceState<Pair<String, ParallelSearchOutcome>?>(null, normalized, order, pluginGeneration, manager, retry) {
        value = null
        failure = null
        if (normalized.isEmpty() || pluginGeneration == null) return@produceState
        delay(300)
        val issues = mutableMapOf<TrackCatalog, MusicFailure>()
        suspend fun lookup(catalog: TrackCatalog) =
            manager.searchOneCatalog(catalog, normalized) { issues[catalog] = it }
        val found = if (order == TrackSearchOrder.SpotifyAndYouTube) {
            searchBothCatalogs(order.catalogs, ::lookup)
        } else {
            val single = searchInOrder(order.catalogs, ::lookup)
            val rows = single.catalog?.let { catalog ->
                val tracks = if (catalog == TrackCatalog.YouTubeMusic)
                    manager.confirmYoutubeSearchBatch(normalized, single.tracks) else single.tracks
                tracks.map { CatalogTrack(catalog, it) }
            }.orEmpty()
            ParallelSearchOutcome(rows, single.anyAvailable)
        }
        failure = order.catalogs.firstNotNullOfOrNull(issues::get)
        value = normalized to found
    }
    val current = result?.takeIf { it.first == normalized }?.second
    val inset = LocalAppShellBottomInset.current
    if (normalized.isBlank() || current == null || current.rows.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            val problem = failure.takeIf { current != null && !current.anyAvailable }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(when {
                        normalized.isBlank() -> Res.string.search_start_typing_tracks
                        current == null -> Res.string.search_loading_tracks
                        problem != null -> problem.text
                        !current.anyAvailable -> Res.string.ryo_catalog_unavailable
                        else -> Res.string.search_no_results
                    }),
                    modifier = Modifier.padding(16.dp),
                    color = AppTheme.colors.onSurfaceVariant)
                if (problem != null) {
                    MillenniumButton(onClick = { if (problem == MusicFailure.SignIn) navigation.navigateTo(Routes.Plugins) else retry++ }) {
                        Text(stringResource(if (problem == MusicFailure.SignIn) Res.string.ryo_failure_login_action else Res.string.ryo_failure_retry))
                    }
                }
            }
        }
    } else {
        LazyColumn(modifier, contentPadding = PaddingValues(bottom = inset + 12.dp)) {
            items(current.rows, key = { "${it.catalog.name}:${it.track.id}" }) { row ->
                val (catalog, track) = row
                MillenniumListTile(
                    title = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    subtitle = { Text(track.artists.joinToString { it.name }.ifBlank { stringResource(Res.string.media_unknown_artist) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val liked = track.id in savedTrackIds
                            val status = downloadStatus(track.id)
                            val alreadyDownloaded = row.recordingIds.any { downloadStatus(it) == DownloadStatus.Completed }
                            val downloading = status == DownloadStatus.Queued || status == DownloadStatus.Downloading
                            if (alreadyDownloaded) TrackPlaybackBadge(true, null)
                            row.catalogs.forEach { foundIn -> TrackPlaybackBadge(false, null, foundIn) }
                            if (liked) {
                                FavoriteHeartIcon(
                                    liked = true,
                                    contentDescription = stringResource(Res.string.track_options_remove_from_favorites),
                                    modifier = Modifier.size(17.dp))
                            }
                            AdaptiveDropdownBottomSheet(
                                items = listOf(
                                    favoriteTrackMenuItem(
                                        identity = "${catalog.name}:${track.id}",
                                        liked = liked,
                                        label = stringResource(if (liked) Res.string.track_options_remove_from_favorites else Res.string.track_options_save_as_favorite),
                                        onClick = { onFavorite(track) }),
                                    AdaptiveMenuItem(
                                        icon = if (alreadyDownloaded) Iconsax.IconsaxCheckCircle else Iconsax.IconsaxDirectboxReceive,
                                        label = stringResource(when {
                                            alreadyDownloaded -> Res.string.player_download_status_downloaded
                                            downloading -> Res.string.player_download_in_progress
                                            else -> Res.string.track_options_download
                                        }),
                                        enabled = !alreadyDownloaded && !downloading,
                                        onClick = { onDownload(track) }),
                                ),
                                trigger = { show ->
                                    MillenniumIconButton(onClick = show, style = MillenniumIconButtonStyle.Quiet) {
                                        AppIcon(Iconsax.Iconsax3DotsMore, contentDescription = stringResource(Res.string.track_options_title))
                                    }
                                })
                        }
                    },
                    onClick = { onPlay(row) })
            }
        }
    }
}


@Composable
internal fun TrackPlaybackBadge(
    offline: Boolean,
    audioPluginId: String?,
    catalog: TrackCatalog? = null,
) {
    when {
        offline -> AppIcon(Iconsax.IconsaxCheckCircle, stringResource(Res.string.ryo_offline_badge),
            modifier = Modifier.size(18.dp), tint = AppTheme.colors.primary)
        audioPluginId == org.spotube.spotube.modules.plugin.NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id ->
            Image(painterResource(TrackCatalog.YouTubeMusic.icon),
                contentDescription = stringResource(Res.string.ryo_source_plays_youtube), modifier = Modifier.size(18.dp))
        catalog != null -> Image(painterResource(catalog.icon),
            contentDescription = stringResource(Res.string.ryo_source_found_in, catalog.pluginName), modifier = Modifier.size(18.dp))
    }
}
