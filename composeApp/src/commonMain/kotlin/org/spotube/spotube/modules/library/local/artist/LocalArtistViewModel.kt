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

package org.spotube.spotube.modules.library.local.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.ui.component.trackArtworkUrl
import org.spotube.spotube.modules.artist.artistReleaseEpochMillis
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.library.local.LocalMediaArtist
import org.spotube.spotube.modules.library.local.LocalCollectionTrack
import org.spotube.spotube.modules.library.local.LocalMediaCollectionsRepository
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaTrack

data class LocalArtistTrackUi(
    override val path: String,
    override val title: String,
    override val subtitle: String?,
    override val durationLabel: String?,
    override val artwork: ByteArray?,
    override val onlineArtwork: String? = null,
    val entry: QueueEntry,
    val sortDate: Long,
) : LocalCollectionTrack {
    override val offlineAvailable: Boolean get() = entry is QueueEntry.LocalTrack
}

sealed interface LocalArtistUiState {
    data object Loading : LocalArtistUiState
    data object NotFound : LocalArtistUiState
    data class Loaded(
        val artist: LocalMediaArtist,
        val tracks: List<LocalArtistTrackUi>,
        /** Always false: a synthetic artist is not a queue collection, so nothing can mark it playing. */
        val isPlaying: Boolean = false
    ) : LocalArtistUiState
}

/**
 * The detail screen of one synthetic local artist. Unlike an album there is no
 * [org.spotube.spotube.core.audioplayer.QueueCollectionEntry] for an artist, so playback loads
 * the tracks without a collection context and the screen never reports itself as playing.
 */
class LocalArtistViewModel(
    private val artistName: String,
    private val collectionsRepository: LocalMediaCollectionsRepository,
    private val audioPlayerQueue: AudioPlayerQueue
) : ViewModel(), KoinComponent {
    private val jamRoomService: JamRoomService by inject()
    val state: StateFlow<LocalArtistUiState> = combine(
        collectionsRepository.artistFlow(artistName), collectionsRepository.artistFavoriteDates,
    ) { artist, dates ->
        if (artist == null) LocalArtistUiState.NotFound
        else LocalArtistUiState.Loaded(
            artist = artist,
            tracks = (artist.tracks.map { it.toTrackUi() } +
                artist.onlineTracks.map { it.toTrackUi(dates[it.id]) })
                .sortedByDescending { it.sortDate },
        )
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), LocalArtistUiState.Loading,
    )

    fun play() = playTracks(currentTracks(), 0)

    fun playFromTrack(path: String) {
        val tracks = currentTracks()
        val index = tracks.indexOfFirst { it.path == path }
        if (index >= 0) playTracks(tracks, index)
    }

    fun shufflePlay() = playTracks(currentTracks().shuffled(), 0)

    fun addToQueue() {
        val entries = currentTracks().map { it.entry }
        if (entries.isEmpty() || jamRoomService.role.value == JamRole.Guest) return
        viewModelScope.launch { audioPlayerQueue.addAllToQueue(entries) }
    }

    private fun currentTracks(): List<LocalArtistTrackUi> =
        (state.value as? LocalArtistUiState.Loaded)?.tracks.orEmpty()

    private fun playTracks(tracks: List<LocalArtistTrackUi>, startPosition: Int) {
        if (tracks.isEmpty() || jamRoomService.role.value == JamRole.Guest) return
        viewModelScope.launch {
            audioPlayerQueue.load(
                entries = tracks.map { it.entry },
                autoPlay = true,
                startPosition = startPosition,
                collectionEntry = null,
            )
        }
    }
}

private fun LocalMediaTrack.toTrackUi() = LocalArtistTrackUi(
    path = path,
    title = name,
    subtitle = listOfNotNull(
        artists.joinToString(", ").takeIf { it.isNotBlank() },
        album?.takeIf { it.isNotBlank() }
    ).joinToString(" • ").takeIf { it.isNotBlank() },
    durationLabel = durationMs.toDurationLabel(),
    artwork = coverBytes?.takeIf { it.isNotEmpty() },
    entry = toQueueEntry(),
    sortDate = addedAtEpochMs,
)

private fun MetadataTrack.toTrackUi(added: Long?) = LocalArtistTrackUi(
    path = "online:" + id,
    title = title,
    subtitle = artists.joinToString(", ") { it.name }.takeIf { it.isNotBlank() },
    durationLabel = durationMs.toDurationLabel(),
    artwork = null,
    onlineArtwork = trackArtworkUrl(targetPx = 144),
    entry = QueueEntry.StreamingTrack(this, ""),
    sortDate = artistReleaseEpochMillis(album?.releaseDate) ?: added ?: 0L,
)

private fun Long.toDurationLabel(): String? {
    val seconds = this / 1000
    if (seconds <= 0) return null
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun LocalMediaTrack.toQueueEntry() = QueueEntry.LocalTrack(
    name = name,
    artists = artists,
    duration = durationMs,
    album = album,
    coverBytes = coverBytes,
    url = path
)
