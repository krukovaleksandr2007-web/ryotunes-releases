package org.spotube.spotube.modules.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import compose.icons.FeatherIcons
import compose.icons.feathericons.Check
import compose.icons.feathericons.Clock
import compose.icons.feathericons.Download
import compose.icons.feathericons.Edit2
import compose.icons.feathericons.MinusCircle
import compose.icons.feathericons.RotateCcw
import compose.icons.feathericons.Trash2
import compose.icons.feathericons.X
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.spotube.spotube.core.ui.component.AdaptiveDialogBottomSheet
import org.spotube.spotube.core.ui.component.AdaptiveDropdownBottomSheet
import org.spotube.spotube.core.ui.component.AdaptiveMenuItem
import org.spotube.spotube.modules.downloads.DownloadStatus
import org.spotube.spotube.modules.downloads.DownloadsViewModel
import org.spotube.spotube.modules.settings.SettingsRepository
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.search.TrackPlaybackBadge
import org.spotube.spotube.resources.iconsax.Iconsax3DotsMore
import org.spotube.spotube.resources.iconsax.IconsaxDragHandle
import org.spotube.spotube.resources.iconsax.IconsaxNext
import org.spotube.spotube.resources.iconsax.IconsaxPlay
import org.spotube.spotube.resources.iconsax.IconsaxShuffle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import com.composeunstyled.currentWindowWidthBreakpoint
import org.spotube.millennium.adaptive.WindowBreakpoints
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.composeunstyled.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumCheckbox
import org.spotube.millennium.composables.MillenniumListTile
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxCheckCircle
import org.spotube.spotube.resources.iconsax.IconsaxMusic
import org.spotube.spotube.core.ui.component.favoriteTrackMenuItem
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.modules.downloads.readableDownload
import org.spotube.spotube.modules.downloads.DownloadManager
import org.spotube.spotube.modules.library.local.LocalMediaCollectionsRepository
import org.spotube.spotube.modules.library.local_tracks.media.MusicWriteDecision
import org.spotube.spotube.modules.library.local_tracks.media.deleteIndexedTrackFile
import org.spotube.spotube.modules.library.local_tracks.media.rememberMusicWriteLauncher
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaLibraryCoordinator
import org.spotube.spotube.modules.library.local_tracks.media.rememberLocalMediaPermissionState
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import org.spotube.spotube.modules.saved_tracks.favoriteKey
import org.spotube.spotube.modules.saved_tracks.SavedTracksScreenState
import org.spotube.spotube.modules.saved_tracks.SavedTracksViewModel
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.spotube.spotube.core.navigation.NavigationCommands
import spotube.composeapp.generated.resources.*

private fun QueueEntry.libraryKey(offline: OfflineLibraryRows): String = when (this) {
    is QueueEntry.LocalTrack -> offline.sourceIds[url]?.let { "online:$it" } ?: "local:$url"
    is QueueEntry.StreamingTrack -> "online:${track.id}"
}

@Composable
internal fun LibraryAllTracksScreen(libraryState: LibraryState) {
    val useSharedTrackMenu = !(currentWindowWidthBreakpoint() isAtLeast WindowBreakpoints.Medium)
    val tracksIndex = koinInject<LibraryTracksIndex>()
    val offline by tracksIndex.offline.collectAsStateWithLifecycle()
    val saved = koinViewModel<SavedTracksViewModel>()
    val downloads = koinViewModel<DownloadsViewModel>()
    val statusesFlow = remember(downloads) {
        downloads.downloads.map { items ->
            items.filter { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }
                .mapNotNull { it.trackId }.toSet()
        }.distinctUntilChanged()
    }
    val downloadState = statusesFlow.collectAsStateWithLifecycle(emptySet())
    val favorites = koinInject<SavedTracksRepository>()
    val favoriteDetails by favorites.localFavoriteDetails.collectAsStateWithLifecycle(emptyList())
    val favoriteIds by favorites.savedTracksIdsFlow.collectAsStateWithLifecycle()
    val favoriteDates by favorites.localFavoriteAddedAt.collectAsStateWithLifecycle(emptyMap())
    val coordinator = koinInject<LocalMediaLibraryCoordinator>()
    val settings = koinInject<SettingsRepository>()
    val prefs by settings.userSettings.collectAsStateWithLifecycle()
    val plugins = koinInject<PluginManager>()
    val audioSourceFlow = remember(plugins) {
        plugins.state.map { (it as? PluginManagerStates.Data)?.selectedPlugins?.get(PluginAbility.AUDIO)?.id }.distinctUntilChanged()
    }
    val audioPluginId by audioSourceFlow.collectAsStateWithLifecycle(null)

    val queue = koinInject<AudioPlayerQueue>()
    val jam = koinInject<JamRoomService>()
    val scope = rememberCoroutineScope()
    val navigation = koinInject<NavigationCommands>()
    var missingFile by remember { mutableStateOf<QueueEntry.LocalTrack?>(null) }
    val permission = rememberLocalMediaPermissionState()
    LaunchedEffect(permission.isGranted, coordinator) {
        coordinator.onAllTracksPermission(permission.isGranted)
    }

    val state by saved.uiState.collectAsStateWithLifecycle()
    val remote = state as? SavedTracksScreenState.Data
    val queryFlow = remember(libraryState) { libraryState.queryFlow(LibraryTab.Tracks) }
    val query by queryFlow.collectAsStateWithLifecycle("")
    val remoteTracks = remote?.tracks.orEmpty()
    val prepared by produceState<Pair<String, LibraryRecordingRows>?>(
        null, offline, remoteTracks, favoriteDetails, favoriteIds, favoriteDates, query,
    ) {
        value = query to withContext(Dispatchers.Default) {
            // Older downloads may have a real like but no stored catalog card. Keep their online
            // representation after file deletion using identity from the explicit download record.
            val fallback = offline.downloadCatalogById.values.filter { it.id in favoriteIds }
            projectLibraryTracks(offline, favoriteDetails, remoteTracks + fallback, query, favoriteDates)
        }
    }
    val projection = prepared?.takeIf { it.first == query }?.second
    val byKey = remember(projection, offline) {
        projection?.entries.orEmpty().associateBy { it.libraryKey(offline) }
    }
    val sourceFlow = remember(libraryState) { libraryState.sourceFilterFlow(LibraryTab.Tracks) }
    val sourceFilter by sourceFlow.collectAsStateWithLifecycle(LibrarySourceFilter.All)
    val offlineOnly = sourceFilter == LibrarySourceFilter.Local
    var editing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var draftOrder by remember { mutableStateOf(emptyList<String>()) }
    var draftHidden by remember { mutableStateOf(emptySet<String>()) }
    val order = if (editing) draftOrder else prefs.libraryTracksOrder
    val hidden = if (editing) draftHidden else prefs.libraryTracksHidden
    val backgroundRows by produceState<Triple<List<QueueEntry>, List<QueueEntry.LocalTrack>, List<QueueEntry.StreamingTrack>>?>(null, byKey, order, hidden, editing) {
        if (!editing) {
            value = withContext(Dispatchers.Default) {
                val rows = orderLibraryRows(byKey, order, hidden)
                Triple(rows, rows.filterIsInstance<QueueEntry.LocalTrack>(), rows.filterIsInstance<QueueEntry.StreamingTrack>())
            }
        }
    }
    // A drag needs immediate visual order changes; normal filtering/sorting stays off main.
    val editRows = remember(editing, byKey, order, hidden) {
        if (editing) orderLibraryRows(byKey, order, hidden) else emptyList()
    }
    val immediateLocal = if (query.isBlank() && order.isEmpty() && hidden.isEmpty()) offline.entries else emptyList()
    val allEntries = if (editing) editRows else backgroundRows?.first ?: immediateLocal
    val localEntries = backgroundRows?.second ?: immediateLocal
    val entries = if (editing) editRows else when (sourceFilter) {
        LibrarySourceFilter.All -> allEntries
        LibrarySourceFilter.Online -> backgroundRows?.third.orEmpty()
        LibrarySourceFilter.Local -> localEntries
    }
    val imageContext = LocalPlatformContext.current
    val coverSizePx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val firstCovers = remember(localEntries) { localEntries.take(6) }
    LaunchedEffect(imageContext, coverSizePx, firstCovers) {
        val loader = SingletonImageLoader.get(imageContext)
        firstCovers.forEach { local ->
            local.libraryCoverRequest(imageContext, coverSizePx)?.let { loader.execute(it) }
        }
    }
    val onlineRows = remember(allEntries) { allEntries.filterIsInstance<QueueEntry.StreamingTrack>() }
    val canDownloadAny by remember(onlineRows, downloadState) {
        derivedStateOf { onlineRows.any { it.track.id !in downloadState.value } }
    }
    // Editing always works on the unfiltered order, never on a partial search result.
    val canEdit = query.isBlank() && entries.isNotEmpty() && !saving
    val startEditing: () -> Unit = {
        if (canEdit) {
            saveFailed = false
            draftOrder = allEntries.map { it.libraryKey(offline) }
            draftHidden = prefs.libraryTracksHidden
            editing = true
        }
    }
    val saveEditing: () -> Unit = {
        if (!saving) {
            saving = true
            saveFailed = false
            val newOrder = draftOrder
            val newHidden = draftHidden
            scope.launch {
                try {
                    settings.editSettings { it.copy(libraryTracksOrder = newOrder, libraryTracksHidden = newHidden) }
                    editing = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    saveFailed = true
                } finally { saving = false }
            }
        }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
        isBackEnabled = editing,
        onBackCompleted = { if (!saving) { editing = false; saveFailed = false } },
    )
    val listState = rememberLazyListState()
    val dragState = rememberReorderableLazyListState(listState) { from, to ->
        if (editing && !saving && query.isBlank()) {
            val fromKey = from.key as? String
            val toKey = to.key as? String
            val ids = allEntries.map { it.libraryKey(offline) }.toMutableList()
            val old = ids.indexOf(fromKey)
            val new = ids.indexOf(toKey)
            if (old >= 0 && new >= 0 && old != new) {
                ids.add(new, ids.removeAt(old))
                draftOrder = ids
            }
        }
    }
    val play: (List<QueueEntry>, Int) -> Unit = { playlist, index ->
        scope.launch {
            if (jam.role.value == JamRole.Guest || playlist.isEmpty()) return@launch
            val row = playlist[index]
            if (row is QueueEntry.LocalTrack && withContext(Dispatchers.IO) { readableDownload(row.url) == false }) {
                missingFile = row
                coordinator.scheduleRefresh("missing_file_on_play")
                return@launch
            }
            missingFile = null
            queue.load(playlist, autoPlay = true, startPosition = index)
        }
    }

    var menuTrack by remember { mutableStateOf<QueueEntry?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val nextMenuLabel = stringResource(Res.string.queue_play_next)
    val playMenuLabel = stringResource(Res.string.queue_play_now)
    val downloadMenuLabel = stringResource(Res.string.plugin_action_download)
    val optionsLabel = stringResource(Res.string.ryo_tracks_options)
    val deleteFileLabel = stringResource(Res.string.ryo_tracks_delete_file)
    val mediaIndex = koinInject<LocalMediaCollectionsRepository>()
    val downloadManager = koinInject<DownloadManager>()
    var pendingDeletion by remember { mutableStateOf<QueueEntry.LocalTrack?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deletionMessage by remember { mutableStateOf<StringResource?>(null) }
    var permissionReply by remember { mutableStateOf<CompletableDeferred<MusicWriteDecision>?>(null) }
    val requestMusicWrite = rememberMusicWriteLauncher { permissionReply?.complete(it) }

    var reviewOpen by remember { mutableStateOf(false) }

    fun deleteTrackFile(target: QueueEntry.LocalTrack, dontAskAgain: Boolean = false) {
        if (deleting) return
        deleting = true
        deletionMessage = null
        scope.launch {
            var denied = false
            try {
                withContext(Dispatchers.IO) {
                    // Resolve aliases by file identity, never title/artist, and delete exactly the selected path.
                    val aliases = mediaIndex.tracks.value.firstOrNull { target.url in it.referencePaths }
                        ?.referencePaths.orEmpty() + target.url
                    val keys = aliases.mapTo(hashSetOf(), ::downloadFileIdentity)
                    val related = downloadManager.downloadsFlow.value.filter { item ->
                        item.status == DownloadStatus.Completed && item.localPath?.let(::downloadFileIdentity) in keys
                    }
                    deleteIndexedTrackFile(target.url) { request ->
                        withContext(Dispatchers.Main.immediate) {
                            val reply = CompletableDeferred<MusicWriteDecision>()
                            permissionReply = reply
                            try {
                                requestMusicWrite(request)
                                reply.await().also { denied = !it.granted }
                            } finally {
                                permissionReply = null
                            }
                        }
                    }
                    related.forEach { downloadManager.verifyCompletedDownload(it.id) }
                }
                coordinator.scheduleRefresh("track_file_deleted")
                if (missingFile?.url == target.url) missingFile = null
                deletionMessage = Res.string.ryo_tracks_file_deleted
                if (dontAskAgain) {
                    try {
                        settings.editSettings { it.copy(confirmTrackFileDeletion = false) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Deletion succeeded regardless of whether the preference could be saved.
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                deletionMessage = if (denied) Res.string.ryo_tracks_delete_cancelled
                    else Res.string.ryo_tracks_delete_failed
            } finally {
                deleting = false
                pendingDeletion = null
            }
        }
    }

    pendingDeletion?.let { target ->
        var dontAskAgain by remember(target.url) { mutableStateOf(false) }
        AdaptiveDialogBottomSheet(
            onDismiss = { if (!deleting) pendingDeletion = null },
            title = { Text(deleteFileLabel) },
            dialogTitle = deleteFileLabel,
            actions = {
                MillenniumButton(onClick = { pendingDeletion = null }, enabled = !deleting) {
                    Text(stringResource(Res.string.common_cancel))
                }
                MillenniumButton(enabled = !deleting, onClick = { deleteTrackFile(target, dontAskAgain) }) {
                    Text(deleteFileLabel)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.ryo_tracks_delete_file_confirm, target.name))
                MillenniumCheckbox(
                    checked = dontAskAgain,
                    onCheckedChange = { dontAskAgain = it },
                    label = stringResource(Res.string.ryo_delete_dont_ask_again),
                    enabled = !deleting,
                )
            }
        }
    }
    if (reviewOpen) LibraryReviewDialog(coordinator, downloadManager, favoriteIds) { reviewOpen = false }

    val saveFavoriteLabel = stringResource(Res.string.track_options_save_as_favorite)
    val removeFavoriteLabel = stringResource(Res.string.track_options_remove_from_favorites)
    @Composable
    fun trackMenuItems(row: QueueEntry, activeDownload: Boolean): List<AdaptiveMenuItem> = buildList {
        val online = (row as? QueueEntry.StreamingTrack)?.track
        add(AdaptiveMenuItem(Iconsax.IconsaxPlay, playMenuLabel, {
            val key = row.libraryKey(offline)
            val index = entries.indexOfFirst { it.libraryKey(offline) == key }
            if (index >= 0) play(entries, index)
        }))
        add(AdaptiveMenuItem(Iconsax.IconsaxNext, nextMenuLabel, {
            scope.launch { if (jam.role.value != JamRole.Guest) queue.addAllAfterCurrent(listOf(row)) }
        }))
        val catalog = projection?.catalogTracksByRow?.get(row.libraryLinkKey()).orEmpty()
        val knownId = (row as? QueueEntry.LocalTrack)?.let { offline.sourceIds[it.url] }
        val representative = online ?: catalog.firstOrNull { it.id == knownId }
            ?: knownId?.let { offline.downloadCatalogById[it] } ?: catalog.firstOrNull()
        val favoriteKey = representative?.id ?: knownId ?: row.favoriteKey()
        if (favoriteKey != null) {
            val linkedIds = (catalog.map { it.id } + listOfNotNull(row.favoriteKey(), knownId, favoriteKey)).distinct()
            val activeIds = linkedIds.filter { it in favoriteIds }
            add(favoriteTrackMenuItem(
                identity = favoriteKey,
                liked = activeIds.isNotEmpty(),
                label = if (activeIds.isEmpty()) saveFavoriteLabel else removeFavoriteLabel,
                onClick = {
                    scope.launch {
                        if (activeIds.isEmpty()) favorites.saveTracks(listOf(favoriteKey), representative)
                        else favorites.removeSavedTracks(activeIds)
                    }
                },
            ))
        }
        if (row is QueueEntry.LocalTrack) {
            add(AdaptiveMenuItem(FeatherIcons.Trash2, deleteFileLabel, {
                if (!deleting) {
                    if (prefs.confirmTrackFileDeletion) pendingDeletion = row
                    else deleteTrackFile(row)
                }
            }, enabled = !deleting))
        }
        if (online != null && !activeDownload) {
            add(AdaptiveMenuItem(FeatherIcons.Download, downloadMenuLabel, { downloads.downloadTrack(online) }))
        }
    }

    val inset = LocalAppShellBottomInset.current
    Column(Modifier.fillMaxSize()) {
        // Compact screens have no anchor: one sheet serves the whole list, not one per row.
        val selected = menuTrack
        if (useSharedTrackMenu && selected != null) {
            val trackId = (selected as? QueueEntry.StreamingTrack)?.track?.id
            val isActive by remember(trackId, downloadState) {
                derivedStateOf { trackId != null && trackId in downloadState.value }
            }
            AdaptiveDropdownBottomSheet(
                expanded = menuOpen,
                onExpandedChange = { menuOpen = it },
                items = trackMenuItems(selected, isActive),
                trigger = {},
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (editing) LibraryTrackButton(FeatherIcons.X, stringResource(Res.string.common_cancel), enabled = !saving) { editing = false; saveFailed = false }
            val label = when {
                editing -> stringResource(Res.string.ryo_tracks_edit)
                offlineOnly -> stringResource(Res.string.ryo_tracks_downloaded, entries.size)
                sourceFilter == LibrarySourceFilter.Online -> stringResource(Res.string.library_filter_source_online)
                else -> stringResource(Res.string.ryo_tracks_all, entries.size)
            }
            Text(label, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                style = AppTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (editing) {
                LibraryTrackButton(FeatherIcons.Check, stringResource(Res.string.ryo_tracks_done),
                    tint = AppTheme.colors.primary, enabled = !saving, onClick = saveEditing)
            } else {
                LibraryTrackButton(FeatherIcons.Edit2, stringResource(Res.string.ryo_tracks_edit), enabled = canEdit, onClick = startEditing)
                AdaptiveDropdownBottomSheet(items = buildList {
                    add(AdaptiveMenuItem(FeatherIcons.Download, stringResource(Res.string.ryo_tracks_download_all),
                        {
                            scope.launch {
                                val active = downloadState.value
                                val batch = withContext(Dispatchers.Default) {
                                    onlineRows.asSequence().map { it.track }.filterNot { it.id in active }.toList()
                                }
                                downloads.downloadTracks(batch)
                            }
                        }, enabled = canDownloadAny && query.isBlank()))
                    add(AdaptiveMenuItem(FeatherIcons.Edit2, stringResource(Res.string.ryo_tracks_edit), startEditing, enabled = canEdit))
                    add(AdaptiveMenuItem(FeatherIcons.Clock, stringResource(Res.string.ryo_library_review_tracks), { reviewOpen = true }))
                    if (prefs.libraryTracksHidden.isNotEmpty()) add(AdaptiveMenuItem(
                        FeatherIcons.RotateCcw, stringResource(Res.string.ryo_tracks_restore), {
                            scope.launch {
                                try {
                                    settings.editSettings { it.copy(libraryTracksHidden = emptySet()) }
                                    saveFailed = false
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    saveFailed = true
                                }
                            }
                        }))
                }, trigger = { open ->
                    LibraryTrackButton(Iconsax.Iconsax3DotsMore, stringResource(Res.string.ryo_tracks_options), onClick = open)
                })
            }
        }

        deletionMessage?.let { message ->
            MillenniumListTile(
                title = { Text(stringResource(message),
                    color = if (message == Res.string.ryo_tracks_delete_failed) AppTheme.colors.error else AppTheme.colors.onSurface) },
                trailing = {
                    LibraryTrackButton(FeatherIcons.X, stringResource(Res.string.common_close_dialog)) { deletionMessage = null }
                },
                onClick = { deletionMessage = null },
            )
        }
        if (saveFailed) Text(stringResource(Res.string.ryo_tracks_save_error),
            modifier = Modifier.padding(vertical = 6.dp), color = AppTheme.colors.error)
        LazyColumn(Modifier.fillMaxSize(), state = listState,
            flingBehavior = rememberLibraryFlingBehavior(),
            contentPadding = PaddingValues(bottom = inset + 12.dp)) {
            if (!permission.isGranted && !editing) item(key = "permission") {
                MillenniumButton(onClick = permission.requestPermission) { Text(stringResource(Res.string.library_local_grant_access)) }
            }
            val missing = missingFile
            if (missing != null && !editing) item(key = "missing-file") {
                MillenniumListTile(
                    title = { Text(stringResource(Res.string.ryo_failure_file_missing)) },
                    trailing = { MillenniumButton(onClick = {
                        missingFile = null
                        navigation.openTrackSearch(listOf(missing.name, missing.artists.filter(::isUsableArtistCredit)
                            .joinToString(" ")).filter(String::isNotBlank).joinToString(" "))
                    }) { Text(stringResource(Res.string.ryo_failure_search_online)) } },
                    onClick = { missingFile = null },
                )
            }
            if (entries.isNotEmpty() && !editing) item(key = "shuffle") {
                MillenniumListTile(
                    leading = { AppIcon(Iconsax.IconsaxShuffle, null, modifier = Modifier.size(20.dp), tint = AppTheme.colors.primary) },
                    title = { Text(stringResource(Res.string.ryo_shuffle), color = AppTheme.colors.primary) },
                    onClick = { play(entries.shuffled(), 0) }
                )
            }
            if (backgroundRows != null && prepared?.first == query && entries.isEmpty() && (remote?.nextPagination == null || offlineOnly)) item(key = "empty") {
                Text(stringResource(if (query.isBlank()) Res.string.ryo_library_tracks_empty else Res.string.search_no_results))
            }

            itemsIndexed(entries, key = { _, row -> row.libraryKey(offline) }, contentType = { _, row -> row is QueueEntry.LocalTrack }) { position, row ->
                val key = row.libraryKey(offline)
                val streaming = row as? QueueEntry.StreamingTrack
                val local = row as? QueueEntry.LocalTrack
                val title = local?.name ?: streaming?.track?.title.orEmpty()
                val artists = remember(row) {
                    (local?.artists ?: streaming?.track?.artists?.map { it.name }.orEmpty())
                        .filter(::isUsableArtistCredit).joinToString()
                }
                val trackId = streaming?.track?.id
                val activeDownload by remember(trackId, downloadState) {
                    derivedStateOf { trackId != null && trackId in downloadState.value }
                }
                val durationLabel = remember(row) {
                    val duration = (local?.duration ?: streaming?.track?.durationMs ?: 0L) / 1000L
                    if (duration > 0) "${duration / 60}:${(duration % 60).toString().padStart(2, '0')}" else null
                }
                val tile: @Composable (Modifier) -> Unit = { dragHandle ->
                    MillenniumListTile(
                        leading = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (editing) LibraryTrackButton(FeatherIcons.MinusCircle,
                                    stringResource(Res.string.ryo_tracks_hide),
                                    tint = AppTheme.colors.error, enabled = !saving) { draftHidden = draftHidden + key }
                                LibraryTrackArtwork(local, coverSizePx)
                            }
                        },
                        title = { Text(title, style = AppTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        subtitle = {
                            Column {
                                Text(artists.ifBlank { stringResource(Res.string.media_unknown_artist) },
                                    style = AppTheme.typography.bodySmall, color = AppTheme.colors.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (durationLabel != null) Text(durationLabel,
                                    style = AppTheme.typography.bodySmall, color = AppTheme.colors.onSurfaceVariant)
                            }
                        },
                        trailing = {
                            if (editing) {
                                Box(Modifier.size(44.dp).then(dragHandle), contentAlignment = Alignment.Center) {
                                    AppIcon(Iconsax.IconsaxDragHandle, stringResource(Res.string.queue_reorder_content_description),
                                        modifier = Modifier.size(21.dp), tint = AppTheme.colors.onSurfaceVariant)
                                }
                            } else Row(verticalAlignment = Alignment.CenterVertically) {
                                if (streaming != null) TrackPlaybackBadge(offline = false, audioPluginId = audioPluginId)
                                when {
                                    local != null -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        TrackPlaybackBadge(offline = true, audioPluginId = null)
                                    }
                                    activeDownload -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        AppIcon(FeatherIcons.Clock, stringResource(Res.string.downloads_status_queued),
                                            modifier = Modifier.size(20.dp), tint = AppTheme.colors.primary)
                                    }
                                    streaming != null -> LibraryTrackButton(FeatherIcons.Download,
                                        stringResource(Res.string.plugin_action_download)) { downloads.downloadTrack(streaming.track) }
                                }
                                if (useSharedTrackMenu) {
                                    LibraryTrackButton(Iconsax.Iconsax3DotsMore, optionsLabel) {
                                        menuTrack = row
                                        menuOpen = true
                                    }
                                } else {
                                    AdaptiveDropdownBottomSheet(items = trackMenuItems(row, activeDownload), trigger = { open ->
                                        LibraryTrackButton(Iconsax.Iconsax3DotsMore, optionsLabel, onClick = open)
                                    })
                                }
                            }
                        },
                        onClick = { if (!editing) play(entries, position) }
                    )
                }
                if (editing) {
                    ReorderableItem(dragState, key = key, enabled = !saving && query.isBlank()) { _ -> tile(if (query.isBlank() && !saving) Modifier.draggableHandle() else Modifier) }
                } else tile(Modifier)
            }
            if (!editing && !offlineOnly && remote is SavedTracksScreenState.Data.Loaded && remote.nextPagination != null) item(key = "more") {
                if (query.isBlank() || entries.isNotEmpty()) {
                    LaunchedEffect(remote.nextPagination) { saved.loadNextTracksPage() }
                } else {
                    MillenniumButton(onClick = saved::loadNextTracksPage) { Text(stringResource(Res.string.ryo_library_load_more)) }
                }
            }
        }
    }
}

@Composable
private fun LibraryTrackButton(
    icon: ImageVector, label: String,
    tint: Color = AppTheme.colors.onSurfaceVariant, enabled: Boolean = true, onClick: () -> Unit,
) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        AppIcon(icon, label, modifier = Modifier.size(21.dp), tint = if (enabled) tint else tint.copy(alpha = .35f))
    }
}

/** No URL models: scrolling the library can never start an artwork download. */
private fun QueueEntry.LocalTrack.libraryCoverRequest(context: PlatformContext, sizePx: Int): ImageRequest? {
    val bytes = coverBytes?.takeIf { it.isNotEmpty() } ?: return null
    return ImageRequest.Builder(context).data(bytes).size(sizePx.coerceAtLeast(1))
        .memoryCacheKey("ryo-library-cover:$url:${bytes.size}:${bytes.hashCode()}:$sizePx")
        .networkCachePolicy(CachePolicy.DISABLED).crossfade(false).build()
}

@Composable
private fun LibraryTrackArtwork(track: QueueEntry.LocalTrack?, sizePx: Int) {
    val context = LocalPlatformContext.current
    val request = remember(context, track?.url, track?.coverBytes, sizePx) {
        track?.libraryCoverRequest(context, sizePx)
    }
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF353537)),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(Iconsax.IconsaxMusic, null, modifier = Modifier.size(19.dp), tint = Color(0xFFB4B4B8))
        if (request != null) AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

internal fun orderLibraryRows(
    byKey: Map<String, QueueEntry>, order: List<String>, hidden: Set<String>,
): List<QueueEntry> {
    val pinned = order.toHashSet()
    return buildList(byKey.size) {
        byKey.forEach { (key, entry) -> if (key !in pinned && key !in hidden) add(entry) }
        order.forEach { key -> if (key !in hidden) byKey[key]?.let(::add) }
    }
}
