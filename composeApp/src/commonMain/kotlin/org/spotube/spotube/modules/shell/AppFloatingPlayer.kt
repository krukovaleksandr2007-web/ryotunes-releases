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


import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumProgress
import org.spotube.millennium.theme.millenniumSurface
import org.spotube.millennium.theme.MillenniumTheme
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import org.spotube.spotube.core.audioplayer.crossfade.NowPlayingDisplay
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.ui.component.trackArtworkUrl
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.getPlatform
import org.spotube.spotube.PlatformType
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.core.ui.component.rememberArtworkPalette
import org.spotube.spotube.core.ui.component.rememberPaletteArtworkRequest
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.resources.iconsax.IconsaxSoundTwotone
import spotube.composeapp.generated.resources.jam_screen_title

import org.spotube.spotube.core.ui.theming.engine.AppComponents
import org.spotube.spotube.core.ui.theming.engine.AppSlots
import org.spotube.spotube.core.ui.theming.engine.AppState
import com.composeunstyled.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.modules.saved_tracks.SavedTracksViewModel
import org.spotube.spotube.modules.saved_tracks.SAVED_TRACKS_COLLECTION_ID
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxPause
import org.spotube.spotube.resources.iconsax.IconsaxPlay
import org.spotube.spotube.resources.iconsax.IconsaxNext
import org.spotube.spotube.resources.iconsax.IconsaxMusic
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.player_play_content_description
import spotube.composeapp.generated.resources.player_pause_content_description
import spotube.composeapp.generated.resources.player_next_content_description
import spotube.composeapp.generated.resources.player_nothing_playing
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface

internal val FloatingPlayerContentHeight = 64.dp
internal val FloatingPlayerBottomBleed = 16.dp

// The floating player on small screens that appears above the floating AppBottombar
//
// on left the album art, song title, artists grouped together
// on right the playback controls
// top border is actually the progress bar
// users can skip to next or previous track by swiping left or right on the player
//
// the player can be expanded to the full screen by swiping up on the player, and can be collapsed
// back to the floating player by swiping down on the player
@Composable
fun AppFloatingPlayer(
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    audioPlayer: AudioPlayerInterface = koinInject(),
    audioPlayerQueue: AudioPlayerQueue = koinInject(),
    savedTracksViewModel: SavedTracksViewModel = koinViewModel<SavedTracksViewModel>(
        key = SAVED_TRACKS_COLLECTION_ID,
        parameters = { parametersOf() }
    )
) {
    val navigation = koinInject<NavigationCommands>()
    val mobile = getPlatform().type == PlatformType.Android
    val playerUiState = rememberPlayerUiState(audioPlayer, audioPlayerQueue, observePosition = !mobile)
    val scope = rememberCoroutineScope()
    val albumArtModifier =
        rememberSharedAlbumArtModifier(sharedTransitionScope, animatedVisibilityScope)

    fun onPlayPause() {
        scope.launch {
            if (playerUiState.isPlaying) {
                audioPlayer.pause()
            } else {
                audioPlayer.play()
            }
        }
    }

    val swipeMotion = if (mobile) rememberTrackSwipeMotion(playerUiState.currentQueueEntry, travelDp = 46) else null
    val trackSwipe = if (swipeMotion != null) {
        val jamRoomService = koinInject<JamRoomService>()
        val jamRole by jamRoomService.role.collectAsStateWithLifecycle()
        trackSwipeModifier(
            enabled = playerUiState.queue.isNotEmpty() && jamRole != JamRole.Guest,
            motion = swipeMotion,
            onNext = {
                if (jamRoomService.role.value != JamRole.Guest) {
                    swipeMotion.expect(TrackSwipeDirection.Next)
                    scope.launch { audioPlayer.skipToNext() }
                }
            },
            onPrevious = {
                if (jamRoomService.role.value != JamRole.Guest) {
                    swipeMotion.expect(TrackSwipeDirection.Previous)
                    scope.launch { audioPlayer.skipToPrevious() }
                }
            },
        )
    } else Modifier

    FloatingPlayerContent(
        playerUiState = playerUiState,
        modifier = modifier,
        onExpand = onExpand,
        trackSwipe = trackSwipe,
        swipeLayer = swipeMotion?.layer() ?: Modifier,
        albumArtModifier = albumArtModifier,
        onPlayPause = ::onPlayPause,
        onOpenRoom = if (mobile) ({ navigation.navigateTo(Routes.Jam); Unit }) else null,
        heartButton = {
            PlayerHeartButton(
                audioPlayerQueue = audioPlayerQueue,
                savedTracksViewModel = savedTracksViewModel,
                style = if (mobile) MillenniumIconButtonStyle.Quiet else MillenniumIconButtonStyle.Secondary,
                unlikedTint = if (mobile) Color.White else null,
                likedTint = if (mobile) AppTheme.colors.primary else null,
            )
        }
    )
}

@Composable
internal fun FloatingPlayerContent(
    playerUiState: PlayerUiState,
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
    albumArtModifier: Modifier = Modifier,
    onPlayPause: () -> Unit,
    onNext: (() -> Unit)? = null,
    progressContent: (@Composable () -> Unit)? = null,
    onOpenRoom: (() -> Unit)? = null,
    trackSwipe: Modifier = Modifier,
    swipeLayer: Modifier = Modifier,
    heartButton: @Composable () -> Unit
) {
    if (onOpenRoom != null) {
        AndroidFloatingPlayer(playerUiState, modifier, onExpand, albumArtModifier, onPlayPause, onOpenRoom, trackSwipe, swipeLayer, heartButton)
        return
    }
    val coverModel = playerUiState.coverModel
    val root = AppComponents.slot(AppSlots.FloatingPlayerRoot)[AppState.Default]
    val art = AppComponents.slot(AppSlots.FloatingPlayerArtwork)[AppState.Default]
    val info = AppComponents.slot(AppSlots.FloatingPlayerInfo)[AppState.Default]

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(FloatingPlayerContentHeight + FloatingPlayerBottomBleed)
            .padding(horizontal = root.horizontalMargin)
            .millenniumSurface(
                background = root.background,
                shape = root.shape,
                borderColor = root.borderColor,
                borderWidth = root.borderWidth,
                shadowElevation = root.shadowElevation,
            )
            .then(
                if (onExpand != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onExpand
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Only the surface extends beneath the navigation bar, not the controls.
                .padding(bottom = FloatingPlayerBottomBleed)
        ) {
            if (progressContent != null) progressContent() else MillenniumProgress(
                progress = playerUiState.progress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(root.progressHeight)
            )
            Spacer(modifier = Modifier.height(root.progressSpacing))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(root.contentPadding),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(art.size)
                            .then(albumArtModifier)
                            .clip(if (onNext != null) RoundedCornerShape(8.dp) else art.shape)
                            .background(art.background),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverModel != null) AsyncImage(
                            model = coverModel,
                            contentDescription = playerUiState.title,
                            modifier = Modifier
                                .fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        else AppIcon(
                            Iconsax.IconsaxMusic, contentDescription = null,
                            tint = art.placeholderTint, modifier = Modifier.size(art.placeholderSize)
                        )
                    }
                    Column(modifier = Modifier.padding(start = art.spacing)) {
                        Text(
                            text = if (playerUiState.queue.isEmpty()) stringResource(Res.string.player_nothing_playing) else playerUiState.title,
                            style = info.titleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (playerUiState.queue.isNotEmpty()) Text(
                            text = playerUiState.artists,
                            style = info.subtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onNext == null) heartButton()
                    Spacer(modifier = Modifier.size(root.controlsSpacing))
                    MillenniumIconButton(
                        onClick = onPlayPause,
                        enabled = playerUiState.queue.isNotEmpty(),
                        style = if (onNext != null) MillenniumIconButtonStyle.Quiet else MillenniumIconButtonStyle.Secondary
                    ) {
                        AppIcon(
                            if (playerUiState.isPlaying) Iconsax.IconsaxPause else Iconsax.IconsaxPlay,
                            contentDescription = stringResource(if (playerUiState.isPlaying) Res.string.player_pause_content_description else Res.string.player_play_content_description)
                        )
                    }
                    if (onNext != null) MillenniumIconButton(
                        onClick = onNext, enabled = playerUiState.queue.isNotEmpty(),
                        style = MillenniumIconButtonStyle.Quiet,
                    ) {
                        AppIcon(Iconsax.IconsaxNext, stringResource(Res.string.player_next_content_description))
                    }

                }
            }
        }
    }
}

@Composable
private fun AndroidFloatingPlayer(
    state: PlayerUiState,
    modifier: Modifier,
    onExpand: (() -> Unit)?,
    artModifier: Modifier,
    onPlayPause: () -> Unit,
    onOpenRoom: () -> Unit,
    trackSwipe: Modifier,
    swipeLayer: Modifier,
    heart: @Composable () -> Unit,
) {
    val cover = remember(state.currentQueueEntry) {
        (state.currentQueueEntry as? QueueEntry.StreamingTrack)?.track?.trackArtworkUrl(targetPx = 144)
            ?: state.coverModel
    }
    val hasTrack = state.queue.isNotEmpty()
    val request = rememberPaletteArtworkRequest(cover)
    val (palette, receive) = rememberArtworkPalette(cover, Color(0xFF28232D))
    val shape = RoundedCornerShape(11.dp)
    val playLabel = stringResource(if (state.isPlaying) Res.string.player_pause_content_description
        else Res.string.player_play_content_description)

    Column(modifier.fillMaxWidth().height(FloatingPlayerContentHeight + FloatingPlayerBottomBleed)
        .padding(start = 8.dp, end = 8.dp, bottom = FloatingPlayerBottomBleed + 2.dp)
        .clip(shape).background(Brush.horizontalGradient(listOf(palette.top, palette.middle)))
        .then(trackSwipe)
        .then(if (onExpand == null) Modifier else Modifier.clickable(onClick = onExpand))) {
        Row(Modifier.fillMaxWidth().weight(1f).padding(start = 8.dp, end = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clipToBounds().then(swipeLayer), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).then(artModifier).clip(RoundedCornerShape(5.dp))
                    .background(Color.White.copy(alpha = .09f)), contentAlignment = Alignment.Center) {
                    if (cover != null) AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                        onSuccess = { receive(it.result.image) })
                    else AppIcon(Iconsax.IconsaxMusic, null, tint = Color.White.copy(alpha = .7f), modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(if (hasTrack) state.title else stringResource(Res.string.player_nothing_playing),
                        style = AppTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (hasTrack) Text(state.artists, style = AppTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = .72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.size(42.dp).clickable(role = Role.Button, onClick = onOpenRoom), contentAlignment = Alignment.Center) {
                AppIcon(Iconsax.IconsaxSoundTwotone, stringResource(Res.string.jam_screen_title),
                    tint = Color.White, modifier = Modifier.size(22.dp))
            }
            if (hasTrack) heart()
            Box(Modifier.size(42.dp).clickable(enabled = hasTrack, role = Role.Button, onClick = onPlayPause)
                .semantics { contentDescription = playLabel }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(19.dp)) {
                    val ink = Color.White.copy(alpha = if (hasTrack) 1f else .45f)
                    val w = size.width
                    val h = size.height
                    if (state.isPlaying) {
                        drawRect(ink, Offset(w * .2f, h * .12f), Size(w * .21f, h * .76f))
                        drawRect(ink, Offset(w * .59f, h * .12f), Size(w * .21f, h * .76f))
                    } else drawPath(Path().apply {
                        moveTo(w * .2f, h * .06f); lineTo(w * .9f, h * .5f); lineTo(w * .2f, h * .94f); close()
                    }, ink)
                }
            }
        }
        FloatingPlaybackProgress(tint = Color.White.copy(alpha = .89f))
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun rememberSharedAlbumArtModifier(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?
): Modifier {
    if (sharedTransitionScope == null || animatedVisibilityScope == null) return Modifier

    with(sharedTransitionScope) {
        return Modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key = "player_album_art"),
            animatedVisibilityScope = animatedVisibilityScope
        )
    }
}

@Composable
private fun FloatingPlaybackProgress(now: NowPlayingDisplay = koinInject(), tint: Color = AppTheme.colors.primary) {
    val position = now.position.collectAsState()
    val duration = now.duration.collectAsState()
    Canvas(Modifier.fillMaxWidth().height(2.dp)) {
        val total = duration.value.inWholeMilliseconds
        val ratio = if (total > 0) (position.value.inWholeMilliseconds.toFloat() / total).coerceIn(0f, 1f) else 0f
        drawRect(Color.White.copy(alpha = .16f))
        if (ratio > 0f) drawRect(tint, size = androidx.compose.ui.geometry.Size(size.width * ratio, size.height))
    }
}
