/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.core.remote.CollectionPlaybackUiState
import org.spotube.spotube.core.remote.RemoteCollectionType
import org.spotube.spotube.core.remote.RemotePlaybackController
import org.spotube.spotube.core.share.ShareService
import org.spotube.spotube.core.ui.component.TrackOptionsAction
import org.spotube.spotube.core.ui.component.TrackOptionsContext
import org.spotube.spotube.modules.blacklist.BlacklistRepository
import org.spotube.spotube.modules.downloads.DownloadManager
import org.spotube.spotube.modules.library.LibraryRepository
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.modules.library.LibraryTracksIndex
import org.spotube.spotube.modules.library.local.LocalMediaCollectionsRepository
import org.koin.core.component.inject
import org.koin.core.component.KoinComponent
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.*

sealed interface ArtistScreenState {
    data object Loading : ArtistScreenState

    data class Loaded(
        val artist: MetadataArtist.Detailed,
        val isArtistSaved: Boolean,
        val topTracks: List<MetadataTrack>,
        val albums: List<MetadataAlbum.Detailed>,
        val albumsNextPagination: PaginationStrategy?,
        val relatedArtists: List<MetadataArtist.Basic>,
        val relatedArtistsNextPagination: PaginationStrategy?,
        val featuredPlaylists: List<MetadataPlaylist>,
        val featuredPlaylistsNextPagination: PaginationStrategy?,
        val isSaving: Boolean = false) : ArtistScreenState

    data class Error(val message: String) : ArtistScreenState
}

internal data class ArtistSongsState(
    val tracks: List<MetadataTrack> = emptyList(),
    val loading: Boolean = false,
    val hasMore: Boolean = true,
    val failed: Boolean = false,
)

private val artistTrackSeparators = Regex("""[^\p{L}\p{N}]+""")
private fun artistTrackIdentity(s: String) =
    artistTrackSeparators.replace(s.lowercase().replace('ё', 'е'), " ").trim()

/** Only equal title/artist and duration can mark a different catalog's track as local. */
internal class ArtistLocalTracks(
    rows: org.spotube.spotube.modules.library.OfflineLibraryRows,
) {
    private val bySource = rows.entries.mapNotNull { local ->
        rows.sourceIds[local.url]?.let { it to local }
    }.toMap()
    private val byTitle = rows.entries.groupBy { artistTrackIdentity(it.name) }

    fun match(track: MetadataTrack): QueueEntry.LocalTrack? {
        bySource[track.id]?.let { return it }
        if (track.durationMs <= 0) return null
        val title = artistTrackIdentity(track.title).takeIf { it.isNotBlank() } ?: return null
        val artists = track.artists.map { artistTrackIdentity(it.name) }.filter { it.isNotBlank() }.toSet()
        if (artists.isEmpty()) return null
        return byTitle[title].orEmpty().filter { local ->
            local.duration > 0 && kotlin.math.abs(local.duration - track.durationMs) <= 2_000 &&
                local.artists.any { artistTrackIdentity(it) in artists }
        }.singleOrNull()
    }
}

internal fun belongsToArtist(track: MetadataTrack, artist: MetadataArtist.Detailed): Boolean =
    track.artists.any { credit ->
        (credit.id.isNotBlank() && credit.id == artist.id) ||
            artistLibraryKey(credit.name).let { it.isNotBlank() && it == artistLibraryKey(artist.name) }
    } || (track.artists.isEmpty() && track.album?.artists?.any { it.id == artist.id } == true)

@OptIn(ExperimentalStdlibApi::class)
class ArtistViewModel(
    private val artistId: String,
    private val repository: ArtistRepository,
    private val libraryRepository: LibraryRepository,
    private val savedTracksRepository: SavedTracksRepository,
    private val audioPlayerQueue: AudioPlayerQueue,
    private val blacklistRepository: BlacklistRepository,
    private val shareService: ShareService,
    private val downloadManager: DownloadManager,
    private val remotePlaybackController: RemotePlaybackController) : ViewModel(), KoinComponent {
    private val logger by injectLogger<ArtistViewModel>()

    private val _state = MutableStateFlow<ArtistScreenState>(ArtistScreenState.Loading)
    val state: StateFlow<ArtistScreenState> = _state.asStateFlow()

    private val tracksIndex: LibraryTracksIndex by inject()
    private val artistLibrary: LocalMediaCollectionsRepository by inject()
    internal fun libraryArtist(name: String) = artistLibrary.artistFlow(name)
    private val jamRoomService: JamRoomService by inject()
    internal val offlineTracks get() = tracksIndex.offline

    private val _songs = MutableStateFlow(ArtistSongsState())
    internal val songs = _songs.asStateFlow()
    private var songsJob: Job? = null
    private var albumsSeeded = false
    private val pendingAlbums = ArrayDeque<MetadataAlbum.Detailed>()
    private val seenAlbums = mutableSetOf<String>()
    private var albumPages: PaginationStrategy? = null
    private var trackPages: PaginationStrategy? = null
    private val seenAlbumPages = mutableSetOf<PaginationStrategy>()
    private val seenTrackPages = mutableSetOf<PaginationStrategy>()

    internal fun openSongs() {
        val overview = _state.value as? ArtistScreenState.Loaded ?: return
        if (!albumsSeeded) {
            albumsSeeded = true
            enqueueAlbums(overview.albums)
            albumPages = overview.albumsNextPagination
            _songs.value = ArtistSongsState(
                tracks = newestArtistSongs(overview.topTracks.distinctBy { it.id }),
                hasMore = pendingAlbums.isNotEmpty() || albumPages != null,
            )
            loadMoreSongs()
        }
    }

    private fun enqueueAlbums(albums: List<MetadataAlbum.Detailed>) {
        albums.sortedByDescending { artistReleaseEpochMillis(it.releaseDate) ?: Long.MIN_VALUE }
            .filter { it.id.isNotBlank() && seenAlbums.add(it.id) }.forEach(pendingAlbums::addLast)
    }

    internal fun loadMoreSongs() {
        val overview = _state.value as? ArtistScreenState.Loaded ?: return
        if (!albumsSeeded || songsJob?.isActive == true || !_songs.value.hasMore) return
        _songs.update { it.copy(loading = true, failed = false) }
        songsJob = viewModelScope.launch {
            val existingIds = _songs.value.tracks.mapTo(hashSetOf()) { it.id }
            val undatedIds = _songs.value.tracks.filter { artistReleaseEpochMillis(it.album?.releaseDate) == null }
                .mapTo(hashSetOf()) { it.id }
            val added = mutableListOf<MetadataTrack>()
            try {
                // A tap fetches only a bounded batch; never crawl an entire artist catalogue
                // while opening the artist's main page.
                repeat(4) {
                    val album = pendingAlbums.firstOrNull()
                    if (album == null) {
                        val page = albumPages ?: return@repeat
                        val result = checkNotNull(repository.albums(artistId, page))
                        seenAlbumPages += page
                        enqueueAlbums(result.items)
                        albumPages = result.nextPagination?.takeUnless { it in seenAlbumPages }
                    } else {
                        val page = trackPages
                        val result = checkNotNull(repository.albumTracks(album.id, page))
                        for (raw in result.items) {
                            val track = if (artistReleaseEpochMillis(raw.album?.releaseDate) == null)
                                raw.copy(album = album) else raw
                            if (track.id.isBlank() || !belongsToArtist(track, overview.artist)) continue
                            val dated = artistReleaseEpochMillis(track.album?.releaseDate) != null
                            if (existingIds.add(track.id)) {
                                added += track
                                if (!dated) undatedIds += track.id
                            } else if (dated && undatedIds.remove(track.id)) {
                                // A top track can arrive without a date; the release can supply it later.
                                added += track
                            }
                        }
                        if (page != null) seenTrackPages += page
                        trackPages = result.nextPagination?.takeUnless { it in seenTrackPages }
                        if (trackPages == null) {
                            pendingAlbums.removeFirst()
                            seenTrackPages.clear()
                        }
                    }
                }
                finishSongsBatch(added, failed = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                finishSongsBatch(added, failed = true)
            }
            if (added.isNotEmpty()) viewModelScope.launch {
                added.map { it.id }.chunked(50).forEach { savedTracksRepository.isSavedTracks(it) }
            }
        }
    }

    private suspend fun finishSongsBatch(added: List<MetadataTrack>, failed: Boolean) {
        val current = _songs.value.tracks
        val sorted = if (added.isEmpty()) current else withContext(Dispatchers.Default) {
            val merged = (current + added).groupBy { it.id }.values.map { versions ->
                versions.firstOrNull { artistReleaseEpochMillis(it.album?.releaseDate) != null } ?: versions.first()
            }
            newestArtistSongs(merged)
        }
        _songs.update {
            it.copy(tracks = sorted, loading = false, failed = failed,
                hasMore = pendingAlbums.isNotEmpty() || albumPages != null)
        }
    }

    internal fun playSong(track: MetadataTrack) {
        viewModelScope.launch {
            if (jamRoomService.role.value == JamRole.Guest || isTrackBlacklisted(track)) return@launch
            val rows = _songs.value.tracks.filterNot(::isTrackBlacklisted)
            val index = rows.indexOfFirst { it.id == track.id }
            if (index >= 0) {
                val offline = offlineTracks.value
                val entries = withContext(Dispatchers.Default) {
                    val local = ArtistLocalTracks(offline)
                    rows.map { local.match(it) ?: QueueEntry.StreamingTrack(it, "") }
                }
                audioPlayerQueue.load(entries, autoPlay = true, startPosition = index)
            }
        }
    }

    /** Loading flags for the top-tracks play / add-to-queue buttons. */
    val playbackUiState: StateFlow<CollectionPlaybackUiState> = remotePlaybackController
        .collectionPlaybackUiState(RemoteCollectionType.ArtistTopTracks, artistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CollectionPlaybackUiState())

    val savedArtistIds
        get() = libraryRepository.savedArtistIdsFlow

    val savedTrackIds
        get() = savedTracksRepository.savedTracksIdsFlow

    private val _currentUserId = MutableStateFlow<String?>(null)
    val currentUserId: StateFlow<String?> = _currentUserId.asStateFlow()

    private val _blacklistedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val blacklistedTrackIds: StateFlow<Set<String>> = _blacklistedTrackIds.asStateFlow()

    private val _blacklistedArtistIds = MutableStateFlow<Set<String>>(emptySet())
    val blacklistedArtistIds: StateFlow<Set<String>> = _blacklistedArtistIds.asStateFlow()

    private val _tracksToAddToPlaylist = MutableStateFlow<List<MetadataTrack>>(emptyList())
    private val _showAddToPlaylistPicker = MutableStateFlow(false)
    val showAddToPlaylistPicker: StateFlow<Boolean> = _showAddToPlaylistPicker.asStateFlow()

    val trackOptionsContext: StateFlow<TrackOptionsContext> = combine(
        audioPlayerQueue.queueFlow,
        audioPlayerQueue.currentQueueEntryFlow,
        savedTracksRepository.savedTracksIdsFlow,
        _blacklistedTrackIds,
        _blacklistedArtistIds) { queue, currentEntry, savedIds, blacklistedTracks, blacklistedArtists ->
        TrackOptionsContext(
            currentTrackId = (currentEntry as? QueueEntry.StreamingTrack)?.track?.id,
            queueTrackIds = queue.mapNotNull { entry ->
                (entry as? QueueEntry.StreamingTrack)?.track?.id
            }.toSet(),
            savedTrackIds = savedIds,
            blacklistedTrackIds = blacklistedTracks,
            blacklistedArtistIds = blacklistedArtists)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TrackOptionsContext())

    init {
        viewModelScope.launch {
            libraryRepository.savedArtistIdsFlow.collect {
                val currentState = _state.value
                if (currentState is ArtistScreenState.Loaded) {
                    _state.value = currentState.copy(isArtistSaved = it.contains(artistId))
                }
            }
        }
        blacklistRepository.blacklistedTracks
            .onEach { tracks -> _blacklistedTrackIds.value = tracks.map { it.id }.toSet() }
            .launchIn(viewModelScope)
        blacklistRepository.blacklistedArtists
            .onEach { artists -> _blacklistedArtistIds.value = artists.map { it.id }.toSet() }
            .launchIn(viewModelScope)
        loadCurrentUser()
        loadOverview()
    }

    private fun loadCurrentUser() {
        viewModelScope.launch {
            runCatching {
                _currentUserId.value = libraryRepository.currentUser()?.id
            }.onFailure { e ->
                logger.e(e) { "Failed to load current user" }
            }
        }
    }

    fun refresh() {
        songsJob?.cancel()
        albumsSeeded = false
        pendingAlbums.clear()
        seenAlbums.clear()
        seenTrackPages.clear()
        seenAlbumPages.clear()
        albumPages = null
        trackPages = null
        _songs.value = ArtistSongsState()
        repository.invalidateCaches()
        loadOverview()
    }

    fun toggleSavedArtist() {
        if ((_state.value as? ArtistScreenState.Loaded)?.isSaving == true) return
        setSaving(true)
        viewModelScope.launch {
            runCatching {
                val isLiked = libraryRepository.isSavedArtists(listOf(artistId)).firstOrNull() ?: false
                if (isLiked) {
                    libraryRepository.removeSavedArtists(listOf(artistId))
                } else {
                    libraryRepository.saveArtists(listOf(artistId))
                }
            }.onFailure { e ->
                logger.e(e) { "Failed to toggle saved artist" }
            }
            setSaving(false)
        }
    }

    private fun setSaving(isSaving: Boolean) {
        _state.update { state ->
            if (state is ArtistScreenState.Loaded) state.copy(isSaving = isSaving) else state
        }
    }

    fun isArtistBlacklisted(artistId: String): Boolean {
        return _blacklistedArtistIds.value.contains(artistId)
    }

    fun toggleArtistBlacklist(artist: MetadataArtist) {
        viewModelScope.launch {
            blacklistRepository.toggleArtist(artist)
        }
    }

    fun isTrackBlacklisted(track: MetadataTrack): Boolean {
        val trackIds = _blacklistedTrackIds.value
        val artistIds = _blacklistedArtistIds.value
        return track.id in trackIds || track.artists.any { it.id in artistIds }
    }

    fun toggleTrackBlacklist(track: MetadataTrack) {
        viewModelScope.launch {
            blacklistRepository.toggleTrack(track)
        }
    }

    fun loadMoreAlbums() {
        val currentState = _state.value
        if (currentState !is ArtistScreenState.Loaded) return
        val pagination = currentState.albumsNextPagination ?: return

        viewModelScope.launch {
            runCatching {
                repository.albums(artistId, pagination)
            }.onSuccess { result ->
                if (result != null) {
                    _state.value = currentState.copy(
                        albums = currentState.albums + result.items,
                        albumsNextPagination = result.nextPagination)
                }
            }.onFailure { e ->
                logger.e(e) { "Failed to load more albums" }
            }
        }
    }

    fun loadMoreRelatedArtists() {
        val currentState = _state.value
        if (currentState !is ArtistScreenState.Loaded) return
        val pagination = currentState.relatedArtistsNextPagination ?: return

        viewModelScope.launch {
            runCatching {
                repository.relatedArtists(artistId, pagination)
            }.onSuccess { result ->
                if (result != null) {
                    _state.value = currentState.copy(
                        relatedArtists = currentState.relatedArtists + result.items,
                        relatedArtistsNextPagination = result.nextPagination)
                }
            }.onFailure { e ->
                logger.e(e) { "Failed to load more related artists" }
            }
        }
    }

    fun loadMoreFeaturedPlaylists() {
        val currentState = _state.value
        if (currentState !is ArtistScreenState.Loaded) return
        val pagination = currentState.featuredPlaylistsNextPagination ?: return

        viewModelScope.launch {
            runCatching {
                repository.featuredPlaylists(artistId, pagination)
            }.onSuccess { result ->
                if (result != null) {
                    _state.value = currentState.copy(
                        featuredPlaylists = currentState.featuredPlaylists + result.items,
                        featuredPlaylistsNextPagination = result.nextPagination)
                }
            }.onFailure { e ->
                logger.e(e) { "Failed to load more featured playlists" }
            }
        }
    }

    fun addTopTracksToQueue() {
        val artistName = (_state.value as? ArtistScreenState.Loaded)?.artist?.name ?: "Artist"
        remotePlaybackController.requestCollectionAddToQueue(
            RemoteCollectionType.ArtistTopTracks,
            artistId,
            artistName)
    }

    fun playTopTracks() {
        val artistName = (_state.value as? ArtistScreenState.Loaded)?.artist?.name ?: "Artist"
        remotePlaybackController.requestCollectionPlay(
            RemoteCollectionType.ArtistTopTracks,
            artistId,
            artistName)
    }

    fun playTopTracksFromTrack(track: MetadataTrack) {
        val artistName = (_state.value as? ArtistScreenState.Loaded)?.artist?.name ?: "Artist"
        remotePlaybackController.requestCollectionPlay(
            type = RemoteCollectionType.ArtistTopTracks,
            id = artistId,
            title = artistName,
            startTrack = track)
    }
    fun addTracksToJam(tracks: List<MetadataTrack>) {
        remotePlaybackController.addTracksToJam(tracks)
    }

    fun addTracksToQueue(tracks: List<MetadataTrack>) {
        val artistName = (_state.value as? ArtistScreenState.Loaded)?.artist?.name ?: "Artist"
        remotePlaybackController.requestTracksAddToQueue(tracks, artistName)
    }

    fun playTracksNext(tracks: List<MetadataTrack>) {
        val artistName = (_state.value as? ArtistScreenState.Loaded)?.artist?.name ?: "Artist"
        remotePlaybackController.requestTracksPlayNext(tracks, artistName)
    }

    fun handleTrackOptionsAction(track: MetadataTrack, action: TrackOptionsAction) {
        viewModelScope.launch {
            when (action) {
                is TrackOptionsAction.StartRadio -> {}
                is TrackOptionsAction.PlayNext -> {
                    val queue = audioPlayerQueue.getQueue()
                    val existing = queue.find { entry ->
                        (entry as? QueueEntry.StreamingTrack)?.track?.matchesTrack(track) == true
                    }
                    if (existing != null) {
                        // Already in the local queue: move it to the next position
                        audioPlayerQueue.removeFromQueue(existing)
                        audioPlayerQueue.addAllAfterCurrent(listOf(QueueEntry.StreamingTrack(track = track, url = "")))
                    } else {
                        remotePlaybackController.requestTrackPlayNext(track)
                    }
                }
                is TrackOptionsAction.AddToQueue -> {
                    remotePlaybackController.requestTrackAddToQueue(track)
                }

                is TrackOptionsAction.AddToJam -> {
                    remotePlaybackController.addTrackToJam(track)
                }
                is TrackOptionsAction.RemoveFromQueue -> {
                    val queue = audioPlayerQueue.getQueue()
                    queue.find { entry ->
                        (entry as? QueueEntry.StreamingTrack)?.track?.matchesTrack(track) == true
                    }?.let { audioPlayerQueue.removeFromQueue(it) }
                }
                is TrackOptionsAction.ToggleFavorite -> {
                    val savedIds = savedTrackIds.value
                    if (savedIds.contains(track.id)) {
                        savedTracksRepository.removeSavedTracks(listOf(track.id))
                    } else {
                        savedTracksRepository.saveTracks(listOf(track.id), track)
                    }
                }
                is TrackOptionsAction.Download -> downloadManager.enqueue(track)
                is TrackOptionsAction.ToggleBlacklist -> toggleTrackBlacklist(track)
                is TrackOptionsAction.Share -> {
                    val uri = track.externalUri?.takeIf { it.isNotBlank() }
                    if (uri != null) {
                        shareService.share(uri, track.title)
                    }
                }
                is TrackOptionsAction.AddToPlaylist -> {
                    _tracksToAddToPlaylist.value = listOf(track)
                    _showAddToPlaylistPicker.value = true
                }
            }
        }
    }

    fun addTracksToPlaylist(playlistId: String) {
        viewModelScope.launch {
            runCatching {
                libraryRepository.addTracksToPlaylist(
                    playlistId,
                    _tracksToAddToPlaylist.value.map { it.id })
            }.onFailure { e ->
                logger.e(e) { "Failed to add tracks to playlist" }
            }.onSuccess {
                _showAddToPlaylistPicker.value = false
            }
        }
    }

    fun showAddToPlaylistPicker(tracks: List<MetadataTrack>) {
        _tracksToAddToPlaylist.value = tracks
        _showAddToPlaylistPicker.value = true
    }

    fun dismissAddToPlaylistPicker() {
        _showAddToPlaylistPicker.value = false
    }

    fun downloadTracks(tracks: List<MetadataTrack>) {
        tracks.forEach { track -> downloadManager.enqueue(track) }
    }

    private fun loadOverview() {
        _state.value = ArtistScreenState.Loading
        viewModelScope.launch {
            runCatching {
                repository.artistOverview(artistId)
            }.onSuccess { overview ->
                if (overview != null) {
                    _state.value = ArtistScreenState.Loaded(
                        artist = overview.artist,
                        isArtistSaved = libraryRepository.savedArtistIdsFlow.value.contains(artistId),
                        topTracks = overview.top10Tracks,
                        albums = overview.albums.items,
                        albumsNextPagination = overview.albums.nextPagination,
                        relatedArtists = overview.relatedArtists.items,
                        relatedArtistsNextPagination = overview.relatedArtists.nextPagination,
                        featuredPlaylists = overview.featuredPlaylists.items,
                        featuredPlaylistsNextPagination = overview.featuredPlaylists.nextPagination)
                    try {
                        savedTracksRepository.isSavedTracks(overview.top10Tracks.map { it.id })
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // This optional check must not stop the artist screen from loading.
                    }
                } else {
                    _state.value = ArtistScreenState.Error(getString(Res.string.artist_error_load_failed))
                }
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                logger.w { "Failed to load artist overview: " + e::class.simpleName }
                _state.value = ArtistScreenState.Error(getString(Res.string.artist_error_load_failed))
            }
        }
    }

    private suspend fun resolveTopTrackEntries(): List<QueueEntry> {
        val currentState = _state.value
        if (currentState !is ArtistScreenState.Loaded) return emptyList()
        
        val blacklistedTracks = blacklistRepository.getTracksSnapshot()
        val blacklistedArtists = blacklistRepository.getArtistsSnapshot()
        val blacklistedTrackIds = blacklistedTracks.map { it.id }.toSet()
        val blacklistedArtistIds = blacklistedArtists.map { it.id }.toSet()
        
        return currentState.topTracks
            .filter { track ->
                track.id !in blacklistedTrackIds && 
                track.artists.none { it.id in blacklistedArtistIds }
            }
            .map { track ->
                QueueEntry.StreamingTrack(track = track, url = "")
            }
    }

    private fun MetadataTrack.matchesTrack(other: MetadataTrack): Boolean {
        if (id.isNotBlank() && other.id.isNotBlank()) {
            return id == other.id
        }
        return title == other.title &&
                durationMs == other.durationMs &&
                album?.id == other.album?.id &&
                artists.map { it.id.ifBlank { it.name } } == other.artists.map { it.id.ifBlank { it.name } }
    }
}
