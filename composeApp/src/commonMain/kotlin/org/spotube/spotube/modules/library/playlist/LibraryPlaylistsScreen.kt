/* Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.spotube.spotube.modules.library.playlist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.core.ui.component.MusicFailure
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.search.TrackCatalog
import org.spotube.spotube.modules.search.TrackSearchOrder
import org.spotube.spotube.modules.settings.SettingsRepository
import io.github.vinceglb.filekit.dialogs.FileKitMode
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberDirectoryPickerLauncher
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import org.spotube.spotube.core.ui.component.ErrorDisplay
import org.spotube.spotube.core.ui.component.LocalPlaylistCard
import org.spotube.spotube.core.ui.component.PlaylistCard
import org.spotube.spotube.core.ui.component.cards.PlayableCard
import org.spotube.spotube.modules.library.LibraryMediaCollection
import org.spotube.spotube.modules.library.LibraryOnlineHint
import org.spotube.spotube.modules.library.LibrarySourceFilter
import org.spotube.spotube.modules.library.LibraryState
import org.spotube.spotube.modules.library.LibraryViewMode
import org.spotube.spotube.modules.library.playlist.transfer.PlaylistBulkExportDialog
import org.spotube.spotube.modules.library.playlist.transfer.PlaylistBulkImportDialog
import org.spotube.spotube.modules.library.playlist.transfer.PlaylistImportDialog
import org.spotube.spotube.modules.shell.LocalAppSnackbarHostState
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import spotube.composeapp.generated.resources.*

private sealed interface PlaylistDisplayRow {
    val key: String
    data class Current(val item: LibraryPlaylistEntry) : PlaylistDisplayRow {
        override val key: String get() = "current:${item.id}"
    }
    data class Other(val playlist: MetadataPlaylist, val pluginId: String, val providerName: String) : PlaylistDisplayRow {
        override val key: String get() = "${pluginId}:${playlist.id}"
    }
}

@Composable
fun LibraryPlaylistsScreen(
    modifier: Modifier = Modifier,
    showCreatePlaylist: Boolean = false,
    viewMode: LibraryViewMode = LibraryViewMode.Grid,
    viewModel: LibraryPlaylistsViewModel = koinViewModel(),
    libraryState: LibraryState = koinInject()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playlistFormState by viewModel.playlistFormState.collectAsStateWithLifecycle()
    val importDialogState by viewModel.importDialogState.collectAsStateWithLifecycle()
    val bulkImportDialogState by viewModel.bulkImportDialogState.collectAsStateWithLifecycle()
    val bulkExportDialogState by viewModel.bulkExportDialogState.collectAsStateWithLifecycle()
    val snackbarHostState = LocalAppSnackbarHostState.current
    val importPicker = rememberFilePickerLauncher(
        type = FileKitType.File(extensions = listOf("m3u8", "m3u", "jspf", "json", "csv")),
        mode = FileKitMode.Multiple()
    ) { files ->
        files?.let(viewModel::onImportFilesPicked)
    }
    val exportDirectoryPicker = rememberDirectoryPickerLauncher { directory ->
        directory?.let(viewModel::exportSelectedPlaylistsToDirectory)
    }
    LaunchedEffect(libraryState) {
        libraryState.importPlaylistRequests.collect { importPicker.launch() }
    }
    LaunchedEffect(libraryState) {
        libraryState.bulkExportPlaylistRequests.collect { viewModel.openBulkExport() }
    }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.toastMessages.collect { message ->
            snackbarHostState?.showSnackbar(message)
        }
    }
    val manager = koinInject<PluginManager>()
    val navigation = koinInject<NavigationCommands>()
    val settings = koinInject<SettingsRepository>()
    val userSettings by settings.userSettings.collectAsStateWithLifecycle()
    val pluginState by manager.state.collectAsStateWithLifecycle()
    val active = pluginState as? PluginManagerStates.Data
    val currentProvider = active?.selectedPlugins?.get(PluginAbility.METADATA)
    val combined = userSettings.orderedTrackSearch == TrackSearchOrder.SpotifyAndYouTube.setting
    val other = if (combined) active?.otherPlaylistCatalog() else null
    val data = state as? LibraryPlaylistsState.Data
    val localOnly = data?.sourceFilter == LibrarySourceFilter.Local
    var additional by remember(other?.id) { mutableStateOf(CatalogPlaylistPage()) }
    var reload by remember { mutableIntStateOf(0) }
    var authInProgress by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(other?.id, active?.generation, localOnly, reload) {
        if (other != null && !localOnly) {
            additional = CatalogPlaylistPage(loading = true)
            additional = manager.fetchCatalogPlaylists(other, null)
        }
    }
    val extraRows = remember(other, additional.rows, data?.query, localOnly) {
        val query = data?.query.orEmpty()
        if (other == null || localOnly) emptyList() else additional.rows
            .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.description.orEmpty().contains(query, ignoreCase = true) }
            .map { PlaylistDisplayRow.Other(it, other.id, other.name) }
    }
    val shownItems = remember(data?.items, extraRows) {
        val entries = data?.items.orEmpty()
        entries.filterIsInstance<LibraryPlaylistEntry.Online>().map { PlaylistDisplayRow.Current(it) } +
            extraRows + entries.filterIsInstance<LibraryPlaylistEntry.Local>().map { PlaylistDisplayRow.Current(it) }
    }
    Column(modifier) {
        val current = state
        if (current is LibraryPlaylistsState.Error && other == null) {
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                ErrorDisplay(errorMessage = current.message, onRetry = viewModel::refresh)
            }
        } else {
                Column(Modifier.weight(1f)) {
                    // Local playlists still work without an account; only the online half needs it.
                    if (data?.onlineAvailable == false && extraRows.isEmpty()) {
                        LibraryOnlineHint(
                            stringResource(Res.string.library_online_hint_playlists),
                            Modifier.padding(bottom = 12.dp)
                        )
                    }
                    if (other != null && !localOnly) {
                        additional.issue?.let { problem ->
                            Text("${other.name}: ${stringResource(problem.text)}", modifier = Modifier.padding(vertical = 4.dp))
                            MillenniumButton(
                                enabled = !authInProgress,
                                onClick = {
                                    if (problem == MusicFailure.SignIn) {
                                        authInProgress = true
                                        manager.launchTask {
                                            try {
                                                manager.withPluginService(other) { coreAPI.login() }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                // A failed login leaves the provider-specific sign-in hint visible.
                                            } finally {
                                                authInProgress = false
                                                reload++
                                            }
                                        }
                                    } else reload++
                                },
                            ) {
                                Text(if (problem == MusicFailure.SignIn) stringResource(Res.string.ryo_catalog_login_provider, other.name)
                                    else stringResource(Res.string.ryo_failure_retry))
                            }
                        }
                    }
                    if (data != null && shownItems.isEmpty() && !additional.loading &&
                        current !is LibraryPlaylistsState.Data.LoadingMore
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                if (data.query.isNotBlank()) stringResource(
                                    Res.string.library_playlists_no_results,
                                    data.query
                                )
                                else stringResource(
                                    if (data.sourceFilter == LibrarySourceFilter.Local)
                                        Res.string.library_playlists_empty_local
                                    else Res.string.library_playlists_empty
                                )
                            )
                        }
                    } else {
                        LibraryMediaCollection<PlaylistDisplayRow>(
                            items = shownItems, itemKey = { it.key }, viewMode = viewMode,
                            loading = current is LibraryPlaylistsState.Loading && shownItems.isEmpty(),
                            loadingMore = current is LibraryPlaylistsState.Data.LoadingMore || additional.loading,
                            onViewportChanged = { last, total ->
                                viewModel.onItemsVisible(last, total)
                                val key = additional.next
                                if (other != null && !localOnly && key != null && !additional.loading &&
                                    additional.issue == null && last != null && last >= total - 4) {
                                    additional = additional.copy(loading = true)
                                    scope.launch {
                                        val result = manager.fetchCatalogPlaylists(other, key)
                                        additional = result.copy(
                                            rows = (additional.rows + result.rows).distinctBy { it.id },
                                            next = result.next?.takeUnless { it == key },
                                        )
                                    }
                                }
                            },
                            itemContent = { item, list ->
                                when (item) {
                                    is PlaylistDisplayRow.Current -> when (val playlist = item.item) {
                                        is LibraryPlaylistEntry.Online -> CatalogPlaylistBadge(
                                            currentProvider?.playlistCatalog()?.takeIf { combined },
                                        ) {
                                            PlaylistCard(playlist.playlist, Modifier.fillMaxWidth(), showQuickQueueAction = false,
                                                listMode = list, sourceLabel = currentProvider?.name?.takeIf { combined })
                                        }
                                        is LibraryPlaylistEntry.Local -> LocalPlaylistCard(
                                            playlist.playlist, Modifier.fillMaxWidth(), showQuickQueueAction = false, listMode = list,
                                        )
                                    }
                                    is PlaylistDisplayRow.Other -> CatalogPlaylistBadge(other?.playlistCatalog()) {
                                        PlayableCard(
                                            title = item.playlist.title,
                                            subtitle = item.providerName,
                                            imageURL = item.playlist.thumbnails.firstOrNull()?.url,
                                            onClick = { navigation.navigateTo(Routes.CatalogPlaylist(item.pluginId, item.playlist.id, item.playlist.title)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            listMode = list,
                                            showQuickQueueAction = false,
                                        )
                                    }
                                }
                            },
                            skeleton = { list ->
                                PlayableCard(
                                    stringResource(Res.string.media_preview_title),
                                    stringResource(Res.string.media_preview_subtitle),
                                    modifier = Modifier.fillMaxWidth(),
                                    listMode = list
                                )
                            }
                        )
                    }
                }
        }
        PlaylistFormSheet(
            visible = showCreatePlaylist,
            formState = playlistFormState,
            onDismiss = viewModel::dismissCreatePlaylist,
            onSubmit = viewModel::createPlaylist,
            onImagePicked = viewModel::onPlaylistFormImagePicked,
            showSourceChoice = true,
            defaultSource = if (data?.onlineAvailable == false) PlaylistFormSource.Local
            else PlaylistFormSource.Online
        )
        PlaylistImportDialog(
            state = importDialogState,
            onlineAvailable = data?.onlineAvailable == true,
            onNameChange = viewModel::updateImportName,
            onDestinationChange = viewModel::updateImportDestination,
            onDismiss = viewModel::dismissImport,
            onConfirm = viewModel::confirmImport
        )
        PlaylistBulkImportDialog(
            state = bulkImportDialogState,
            onlineAvailable = data?.onlineAvailable == true,
            onDestinationChange = viewModel::updateBulkImportDestination,
            onDismiss = viewModel::dismissBulkImport,
            onConfirm = viewModel::confirmBulkImport
        )
        PlaylistBulkExportDialog(
            state = bulkExportDialogState,
            onTogglePlaylist = viewModel::toggleBulkExportPlaylist,
            onToggleAll = viewModel::toggleBulkExportAll,
            onFormatChange = viewModel::updateBulkExportFormat,
            onDismiss = viewModel::dismissBulkExport,
            onConfirmChooseFolder = { exportDirectoryPicker.launch() }
        )
    }
}

@Composable
private fun CatalogPlaylistBadge(catalog: TrackCatalog?, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        content()
        if (catalog != null) Image(
            painterResource(catalog.icon), catalog.pluginName,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp),
        )
    }
}
