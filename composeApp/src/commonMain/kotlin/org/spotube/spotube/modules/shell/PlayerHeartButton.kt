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

package org.spotube.spotube.modules.shell


import org.koin.compose.koinInject
import org.spotube.spotube.core.audioplayer.crossfade.NowPlayingDisplay
import org.spotube.spotube.core.ui.component.FavoriteHeartIcon
import org.spotube.spotube.core.ui.component.FavoriteHeartAnchor
import org.spotube.spotube.core.ui.component.LocalFavoriteHeartMotion
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.spotube.spotube.modules.library.LibraryTracksIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.saved_tracks.SavedTracksViewModel
import org.spotube.spotube.modules.saved_tracks.favoriteKey
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.player_like_content_description
import spotube.composeapp.generated.resources.player_unlike_content_description

@Composable
fun PlayerHeartButton(
    audioPlayerQueue: AudioPlayerQueue,
    savedTracksViewModel: SavedTracksViewModel,
    nowPlaying: NowPlayingDisplay = koinInject(),
    style: MillenniumIconButtonStyle = MillenniumIconButtonStyle.Secondary,
) {
    // The track the player shows, which a crossfade's first half keeps on the outgoing one.
    val currentQueueEntry by nowPlaying.entry.collectAsStateWithLifecycle()
    val tracksIndex = koinInject<LibraryTracksIndex>()
    val localPath = (currentQueueEntry as? QueueEntry.LocalTrack)?.url
    val downloadTrackId = if (localPath != null) {
        val lookup = remember(tracksIndex, localPath) {
            tracksIndex.offline.map { it.sourceIds[localPath] }.distinctUntilChanged()
        }
        val id by lookup.collectAsStateWithLifecycle(tracksIndex.offline.value.sourceIds[localPath])
        id
    } else null
    val currentTrackId = downloadTrackId ?: currentQueueEntry?.favoriteKey()
    val savedTrackIds by savedTracksViewModel.savedTrackIdsFlow.collectAsStateWithLifecycle()
    val pendingSavedTrackIds by savedTracksViewModel.pendingSavedTrackIds.collectAsStateWithLifecycle()

    LaunchedEffect(currentTrackId) {
        currentTrackId?.let { savedTracksViewModel.isSavedTracks(listOf(it)) }
    }
    val isLiked = currentTrackId != null && currentTrackId in savedTrackIds

    val anchor = remember(currentTrackId) { FavoriteHeartAnchor() }
    val motion = LocalFavoriteHeartMotion.current
    val pending = currentTrackId != null && currentTrackId in pendingSavedTrackIds
    MillenniumIconButton(
        onClick = {
            currentTrackId?.takeUnless { it in savedTracksViewModel.pendingSavedTrackIds.value }?.let { id ->
                val likedBeforeTap = id in savedTracksViewModel.savedTrackIdsFlow.value
                motion?.play(anchor, adding = !likedBeforeTap)
                savedTracksViewModel.toggleSavedTrack(id, (currentQueueEntry as? QueueEntry.StreamingTrack)?.track)
            }
        },
        enabled = currentTrackId != null,
        loading = pending,
        style = style) {
        FavoriteHeartIcon(
            liked = isLiked,
            anchor = anchor,
            contentDescription = stringResource(if (isLiked) Res.string.player_unlike_content_description else Res.string.player_like_content_description))
    }
}
