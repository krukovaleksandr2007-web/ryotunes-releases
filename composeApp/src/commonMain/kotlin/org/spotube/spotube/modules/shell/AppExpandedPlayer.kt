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


import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import org.spotube.spotube.core.share.ShareService
import org.spotube.spotube.core.ui.component.expandedArtworkModel
import org.spotube.spotube.core.ui.component.rememberArtworkPalette
import org.spotube.spotube.core.ui.component.LargePaletteArtwork
import org.spotube.spotube.resources.iconsax.IconsaxShare
import spotube.composeapp.generated.resources.track_options_share
import spotube.composeapp.generated.resources.ryo_lyrics_preview
import spotube.composeapp.generated.resources.lyrics_no_synced
import spotube.composeapp.generated.resources.common_loading
import spotube.composeapp.generated.resources.lyrics_no_plain
import spotube.composeapp.generated.resources.media_artist
import spotube.composeapp.generated.resources.media_unknown_artist
import spotube.composeapp.generated.resources.ryo_show_lyrics
import org.spotube.spotube.core.ui.theming.AppIcon
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll

import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.millennium.composables.MillenniumSnackbarHost
import org.spotube.millennium.composables.MillenniumSnackbarHostState
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumModalBottomSheet
import org.spotube.millennium.composables.MillenniumSlider
import com.composeunstyled.SheetDetent
import com.composeunstyled.rememberModalBottomSheetState

import com.composeunstyled.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import com.composeunstyled.AnchorAlignment
import com.composeunstyled.AnchorSide
import org.spotube.spotube.modules.shell.output.AudioOutputButton
import org.spotube.spotube.core.audioplayer.LoopState
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.modules.downloads.DownloadProgressIcon
import org.spotube.spotube.modules.downloads.DownloadStatus
import org.spotube.spotube.modules.downloads.DownloadsViewModel
import org.spotube.spotube.modules.downloads.findTrackDownload
import org.spotube.spotube.modules.lyrics.LocalLyricsImport
import org.spotube.spotube.modules.lyrics.LocalLyricsEditor
import spotube.composeapp.generated.resources.ryo_lyrics_show_all_inline
import spotube.composeapp.generated.resources.ryo_lyrics_collapse_inline
import org.spotube.spotube.modules.lyrics.LyricsViewModel
import org.spotube.spotube.modules.saved_tracks.SAVED_TRACKS_COLLECTION_ID
import org.spotube.spotube.modules.saved_tracks.SavedTracksViewModel
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.Iconsax3DotsMore
import org.spotube.spotube.resources.iconsax.IconsaxArrowDown4
import org.spotube.spotube.resources.iconsax.IconsaxCd
import org.spotube.spotube.resources.iconsax.IconsaxCheckCircle
import org.spotube.spotube.resources.iconsax.IconsaxCloseSquare
import org.spotube.spotube.resources.iconsax.IconsaxDirectboxReceive
import org.spotube.spotube.resources.iconsax.IconsaxMusicFilter
import org.spotube.spotube.resources.iconsax.IconsaxNext
import org.spotube.spotube.resources.iconsax.IconsaxPrevious
import org.spotube.spotube.resources.iconsax.IconsaxRefreshRight
import org.spotube.spotube.resources.iconsax.IconsaxRepeatMusic
import org.spotube.spotube.resources.iconsax.IconsaxRepeateMusic
import org.spotube.spotube.resources.iconsax.IconsaxRepeateOne
import org.spotube.spotube.resources.iconsax.IconsaxShuffle
import org.spotube.spotube.resources.iconsax.InconsaxClock
import org.spotube.spotube.resources.iconsax.IconsaxVerticalSetting
import org.spotube.spotube.resources.iconsax.SwapHorizontal2
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Duration.Companion.milliseconds
import org.spotube.spotube.core.i18n.getString
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.downloads_status_cancelled
import spotube.composeapp.generated.resources.downloads_status_downloading
import spotube.composeapp.generated.resources.downloads_status_failed
import spotube.composeapp.generated.resources.downloads_status_failed_error
import spotube.composeapp.generated.resources.downloads_status_queued
import spotube.composeapp.generated.resources.player_alternative_source
import spotube.composeapp.generated.resources.player_collapse_content_description
import spotube.composeapp.generated.resources.player_disable_shuffle_content_description
import spotube.composeapp.generated.resources.player_download
import spotube.composeapp.generated.resources.player_download_already_downloaded
import spotube.composeapp.generated.resources.player_download_completed
import spotube.composeapp.generated.resources.player_download_in_progress
import spotube.composeapp.generated.resources.player_download_retrying
import spotube.composeapp.generated.resources.player_download_started
import spotube.composeapp.generated.resources.player_download_status_downloaded
import spotube.composeapp.generated.resources.player_download_status_downloading
import spotube.composeapp.generated.resources.player_enable_shuffle_content_description
import spotube.composeapp.generated.resources.player_go_to_album
import spotube.composeapp.generated.resources.player_loop_mode_all
import spotube.composeapp.generated.resources.player_loop_mode_none
import spotube.composeapp.generated.resources.player_loop_mode_one
import spotube.composeapp.generated.resources.player_next_content_description
import spotube.composeapp.generated.resources.player_now_playing
import spotube.composeapp.generated.resources.player_options_content_description
import spotube.composeapp.generated.resources.player_pause_content_description
import spotube.composeapp.generated.resources.player_play_content_description
import spotube.composeapp.generated.resources.player_previous_content_description
import spotube.composeapp.generated.resources.player_seek_label
import spotube.composeapp.generated.resources.player_sleep_timer
import spotube.composeapp.generated.resources.player_equalizer
import spotube.composeapp.generated.resources.player_track_details
import spotube.composeapp.generated.resources.queue_title

// The expanded player on small screens
// on the top left it has a angle/chevron down that can be used to collapse the player back to the
// floating player
// on the top right it has a three dots for options
// The top bar can be used to swipe down and close the player back to the floating player. It should
// follow the user's finger while swiping down and should have a nice animation when collapsing back
// to the floating player
// On the middle the album art stays rounded, centered and takes up most of the space
// Below the album art, on the left the song title and artists are shown and on the right the like
// button is shown
// below that we have the playback controls and the progress bar, which should be similar to the
// large player but with a different layout to fit the smaller screen
// And at the very end we will have the volume slider
@Composable
fun AppExpandedPlayer(
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onCollapse: () -> Unit = {},
    onQueue: () -> Unit = {},
    onAlternativeSource: () -> Unit = {},
    onExpandLyrics: () -> Unit = {},
    onDownloadTrack: () -> Unit = {},
    onGoToAlbum: () -> Unit = {},
    onSleepTimer: () -> Unit = {},
    audioPlayer: AudioPlayerInterface = koinInject(),
    audioPlayerQueue: AudioPlayerQueue = koinInject(),
    playerOptionsViewModel: PlayerOptionsViewModel = koinViewModel(),
    savedTracksViewModel: SavedTracksViewModel = koinViewModel<SavedTracksViewModel>(
        key = SAVED_TRACKS_COLLECTION_ID,
        parameters = { parametersOf() }
    )
) {
    val playerUiState = rememberPlayerUiState(audioPlayer, audioPlayerQueue)
    val jamRoomService: JamRoomService = koinInject()
    val isJamGuest by jamRoomService.role
        .map { it == JamRole.Guest }
        .collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    val downloadsViewModel: DownloadsViewModel = koinViewModel()
    val navigationCommands: NavigationCommands = koinInject()
    // What the player shows: during a crossfade's first half, still the outgoing track.
    val currentEntry = playerUiState.currentQueueEntry
    val currentWaveLabel = remember(currentEntry) { org.spotube.spotube.modules.home.waveLabel(currentEntry) }
    var waveFeedback by remember(currentEntry) { mutableStateOf(false) }
    if (waveFeedback && currentEntry is QueueEntry.StreamingTrack && currentWaveLabel != null) {
        val wave = koinInject<org.spotube.spotube.modules.home.PersonalWave>()
        org.spotube.spotube.modules.home.WaveFeedbackDialog(currentEntry.track.artists.any { it.name.isNotBlank() }, onHide = {
            waveFeedback = false
            wave.hide(currentEntry, it)
        }, onClose = { waveFeedback = false })
    }
    val playerOptionsUiState by playerOptionsViewModel.uiState.collectAsStateWithLifecycle()
    val currentTrack = remember(currentEntry) {
        (currentEntry as? QueueEntry.StreamingTrack)?.track
    }
    val downloads by downloadsViewModel.downloads.collectAsStateWithLifecycle()
    val currentDownload = remember(currentTrack, downloads) {
        currentTrack?.let { t -> findTrackDownload(downloads, t.id) }
    }
    val snackbarHostState = remember { MillenniumSnackbarHostState() }
    var previousDownloadStatus by remember(currentTrack?.id) {
        mutableStateOf(currentDownload?.status)
    }
    val albumArtModifier =
        rememberSharedAlbumArtModifier(sharedTransitionScope, animatedVisibilityScope)
    val coverModel = expandedArtworkModel((currentEntry as? QueueEntry.LocalTrack)?.url, playerUiState.coverModel)
    val (palette, receiveArtwork) = rememberArtworkPalette(coverModel, AppTheme.colors.primary)
    val shareService: ShareService = koinInject()
    val softWhite = Color(0xFFF4F3F4)
    val dimWhite = Color(0xFFD4D2D4)
    val softAccent = lerp(AppTheme.colors.primary, Color.White, .35f)
    val backdrop = Brush.verticalGradient(
        0f to palette.top, .57f to palette.middle, 1f to Color(0xFF0D0D10)
    )
    var isSeeking by remember { mutableStateOf(false) }
    var seekProgress by remember { mutableFloatStateOf(playerUiState.progress) }
    val moreOptionsSheetState = rememberModalBottomSheetState(
        initialDetent = SheetDetent.Hidden,
        detents = listOf(SheetDetent.Hidden, SheetDetent.FullyExpanded)
    )
    var moreOptionsWasExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(playerOptionsUiState.isMoreOptionsSheetOpen) {
        moreOptionsSheetState.targetDetent =
            if (playerOptionsUiState.isMoreOptionsSheetOpen) SheetDetent.FullyExpanded else SheetDetent.Hidden
    }
    LaunchedEffect(playerOptionsUiState.isMoreOptionsSheetOpen, currentDownload?.id) {
        if (playerOptionsUiState.isMoreOptionsSheetOpen && currentDownload?.status == DownloadStatus.Completed) {
            downloadsViewModel.verifyCompletedDownload(currentDownload.id)
        }
    }
    LaunchedEffect(moreOptionsSheetState.currentDetent) {
        if (moreOptionsSheetState.currentDetent != SheetDetent.Hidden) {
            moreOptionsWasExpanded = true
        } else if (moreOptionsWasExpanded) {
            moreOptionsWasExpanded = false
            if (playerOptionsUiState.isMoreOptionsSheetOpen) {
                playerOptionsViewModel.dismissMoreOptionsSheet()
            }
        }
    }

    PlayerOptionDialogs(viewModel = playerOptionsViewModel)

    LaunchedEffect(playerUiState.progress, isSeeking) {
        if (!isSeeking) {
            seekProgress = playerUiState.progress
        }
    }

    fun onPlayPause() {
        scope.launch {
            if (playerUiState.isPlaying) {
                audioPlayer.pause()
            } else {
                audioPlayer.play()
            }
        }
    }

    val swipeMotion = rememberTrackSwipeMotion(currentEntry, travelDp = 92)

    fun onSkipPrevious() {
        if (isJamGuest) return
        if (getPlatform().type == PlatformType.Android) swipeMotion.expect(TrackSwipeDirection.Previous)
        scope.launch { audioPlayer.skipToPrevious() }
    }

    fun onSkipNext() {
        if (isJamGuest) return
        if (getPlatform().type == PlatformType.Android) swipeMotion.expect(TrackSwipeDirection.Next)
        scope.launch { audioPlayer.skipToNext() }
    }

    // Keep the seek bar, lyrics and scroll container out of the track gesture.
    val trackSwipe = trackSwipeModifier(
        enabled = getPlatform().type == PlatformType.Android &&
            playerUiState.queue.isNotEmpty() && !isJamGuest,
        motion = swipeMotion,
        onNext = ::onSkipNext,
        onPrevious = ::onSkipPrevious,
    )

    fun onShuffleToggle() {
        if (isJamGuest) return
        scope.launch { audioPlayer.shuffle(!playerUiState.isShuffling) }
    }

    fun onLoopToggle() {
        if (isJamGuest) return
        scope.launch { audioPlayer.loop(playerUiState.loopState.next()) }
    }

    fun onSeekFinished() {
        val durationMillis = playerUiState.seekDuration.inWholeMilliseconds
        if (durationMillis <= 0L) return
        scope.launch {
            audioPlayer.seekTo(
                (durationMillis * seekProgress.coerceIn(
                    0f,
                    1f
                )).toLong().milliseconds
            )
        }
    }

    LaunchedEffect(moreOptionsSheetState.bottomSheetState.currentDetent) {
        if (moreOptionsSheetState.bottomSheetState.currentDetent == SheetDetent.Hidden) {
            playerOptionsViewModel.dismissMoreOptionsSheet()
        }
    }

    LaunchedEffect(playerOptionsUiState.isMoreOptionsSheetOpen) {
        if (playerOptionsUiState.isMoreOptionsSheetOpen) {
            moreOptionsSheetState.animateTo(SheetDetent.FullyExpanded)
        }
    }

    LaunchedEffect(currentTrack?.id, currentDownload?.status) {
        val status = currentDownload?.status
        if (status == previousDownloadStatus) return@LaunchedEffect
        previousDownloadStatus = status
        if (status == null) return@LaunchedEffect
        when (status) {
            DownloadStatus.Completed -> snackbarHostState.showSnackbar(
                getString(Res.string.player_download_completed, currentTrack?.title.orEmpty())
            )
            is DownloadStatus.Failed -> snackbarHostState.showSnackbar(
                getString(Res.string.downloads_status_failed_error, currentDownload.errorMessage ?: status.error)
            )
            else -> Unit
        }
    }

    Box(modifier = modifier.fillMaxSize().background(backdrop)) {
        MillenniumModalBottomSheet(
            state = moreOptionsSheetState,
            modifier = Modifier.statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
            contentSpacing = 4.dp
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().navigationBarsPadding()
            ) {
                    if (currentEntry is QueueEntry.StreamingTrack && currentWaveLabel != null && !isJamGuest) {
                        item(key = "wave-feedback") {
                            PlayerOptionLine("Не нравится", onClick = {
                                playerOptionsViewModel.dismissMoreOptionsSheet()
                                waveFeedback = true
                            }) { WaveDislikeIcon() }
                        }
                    }
                    item {
                        OptionTile(
                            icon = Iconsax.SwapHorizontal2,
                            label = stringResource(Res.string.player_alternative_source),
                            onClick = {
                                playerOptionsViewModel.dismissMoreOptionsSheet()
                                onAlternativeSource()
                            })
                    }
                    item {
                        val download = currentDownload
                        val status = download?.status
                        val statusLabel = when (status) {
                            is DownloadStatus.Completed -> stringResource(Res.string.player_download_status_downloaded)
                            is DownloadStatus.Failed -> if (download.errorMessage != null) {
                                stringResource(Res.string.downloads_status_failed_error, download.errorMessage)
                            } else stringResource(Res.string.downloads_status_failed)
                            is DownloadStatus.Cancelled -> stringResource(Res.string.downloads_status_cancelled)
                            is DownloadStatus.Queued -> stringResource(Res.string.downloads_status_queued)
                            is DownloadStatus.Downloading -> stringResource(
                                Res.string.downloads_status_downloading,
                                (download.progress.coerceIn(0f, 1f) * 100).toInt()
                            )
                            null -> stringResource(Res.string.player_download)
                        }
                        DownloadOptionTile(
                            track = currentTrack,
                            status = status,
                            statusLabel = statusLabel,
                            onClick = {
                                when (status) {
                                    DownloadStatus.Completed -> scope.launch {
                                        if (downloadsViewModel.verifyCompletedDownload(download.id)) {
                                            snackbarHostState.showSnackbar(getString(Res.string.player_download_already_downloaded))
                                        } else if (currentTrack != null) {
                                            downloadsViewModel.downloadTrack(currentTrack)
                                            snackbarHostState.showSnackbar(getString(Res.string.player_download_started, currentTrack.title))
                                        }
                                    }

                                    is DownloadStatus.Failed, DownloadStatus.Cancelled -> {
                                        downloadsViewModel.retry(download.id)
                                        scope.launch {
                                            snackbarHostState.showSnackbar(getString(Res.string.player_download_retrying))
                                        }
                                    }

                                    is DownloadStatus.Downloading, DownloadStatus.Queued -> scope.launch {
                                        snackbarHostState.showSnackbar(getString(Res.string.player_download_in_progress))
                                    }

                                    null -> {
                                        val track = currentTrack
                                        if (track != null) {
                                            downloadsViewModel.downloadTrack(track)
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    message = getString(Res.string.player_download_started, track.title)
                                                )
                                            }
                                        }
                                    }
                                }
                                onDownloadTrack()
                            }
                        )
                    }
                    item {
                        OptionTile(
                            icon = Iconsax.InconsaxClock,
                            label = stringResource(Res.string.player_sleep_timer),
                            onClick = {
                                playerOptionsViewModel.dismissMoreOptionsSheet()
                                playerOptionsViewModel.showSleepTimerDialog()
                                onSleepTimer()
                            })
                    }
                    item {
                        OptionTile(
                            icon = Iconsax.IconsaxVerticalSetting,
                            label = stringResource(Res.string.player_equalizer),
                            onClick = {
                                playerOptionsViewModel.dismissMoreOptionsSheet()
                                playerOptionsViewModel.showEqualizer()
                            })
                    }
                    item {
                        OptionTile(
                            icon = Iconsax.IconsaxCd,
                            label = stringResource(Res.string.player_go_to_album),
                            onClick = {
                                playerOptionsViewModel.dismissMoreOptionsSheet()
                                val albumId = currentTrack?.album?.id
                                if (albumId != null) {
                                    navigationCommands.navigateTo(Routes.Album(albumId))
                                    onCollapse()
                                }
                                onGoToAlbum()
                            })
                    }

                }
            }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MillenniumIconButton(onClick = onCollapse, style = MillenniumIconButtonStyle.Quiet) {
                    AppIcon(Iconsax.IconsaxArrowDown4,
                        stringResource(Res.string.player_collapse_content_description), tint = softWhite)
                }
                Text(
                    text = stringResource(Res.string.player_now_playing),
                    style = AppTheme.typography.titleSmall,
                    color = softWhite,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
                MillenniumIconButton(onClick = playerOptionsViewModel::showMoreOptionsSheet,
                    style = MillenniumIconButtonStyle.Quiet) {
                    AppIcon(Iconsax.Iconsax3DotsMore,
                        stringResource(Res.string.player_options_content_description), tint = softWhite)
                }
            }

            Spacer(Modifier.height(15.dp))
            Box(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().aspectRatio(1f)
                    .then(albumArtModifier).clip(RoundedCornerShape(7.dp)).background(palette.middle)
                    .then(trackSwipe),
                contentAlignment = Alignment.Center
            ) {
                AppIcon(Iconsax.IconsaxCd, null, tint = dimWhite, size = 56.dp)
                if (coverModel != null) {
                    LargePaletteArtwork(
                        model = coverModel,
                        description = playerUiState.title,
                        modifier = Modifier.fillMaxSize().then(swipeMotion.layer()),
                        targetPx = 1024,
                        onImage = receiveArtwork,
                    )
                }
            }

            Column(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
                Spacer(Modifier.height(26.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).then(trackSwipe).clipToBounds().then(swipeMotion.layer()).padding(end = 8.dp)) {
                        Text(
                            text = playerUiState.title,
                            style = AppTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = softWhite,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        PlayerArtistsText(
                            artists = playerUiState.artistList,
                            onArtistClick = { artistId ->
                                navigationCommands.navigateTo(Routes.Artist(artistId))
                                onCollapse()
                            },
                            style = AppTheme.typography.bodyMedium,
                            color = dimWhite,
                            textAlign = TextAlign.Start
                        )
                    }
                    PlayerHeartButton(audioPlayerQueue, savedTracksViewModel,
                        style = MillenniumIconButtonStyle.Quiet, unlikedTint = softWhite, likedTint = softAccent)
                }
                currentWaveLabel?.version?.let { version ->
                    Text("YouTube · $version", color = dimWhite, style = AppTheme.typography.labelSmall)
                }

                Spacer(Modifier.height(8.dp))
                MillenniumSlider(
                    value = seekProgress,
                    onValueChange = { seekProgress = it; isSeeking = true },
                    onValueChangeFinished = { isSeeking = false; onSeekFinished() },
                    enabled = playerUiState.seekDuration.inWholeMilliseconds > 0L,
                    label = stringResource(Res.string.player_seek_label),
                    trackBackground = SolidColor(softWhite.copy(alpha = .30f)),
                    activeTrackBackground = SolidColor(softWhite),
                    thumbBackground = SolidColor(softWhite),
                    trackShape = CircleShape,
                    thumbShape = CircleShape,
                    trackHeight = 3.dp,
                    thumbSize = 9.dp,
                    activeThumbSize = 12.dp,
                    touchTargetHeight = 44.dp,
                    trackBorderWidth = 0.dp,
                    thumbBorderWidth = 0.dp,
                    thumbElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatPlayerTime(playerUiState.position),
                        style = AppTheme.typography.labelSmall, color = dimWhite)
                    Text(formatPlayerTime(playerUiState.displayDuration),
                        style = AppTheme.typography.labelSmall, color = dimWhite)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MillenniumIconButton(onClick = ::onShuffleToggle, enabled = !isJamGuest,
                        style = MillenniumIconButtonStyle.Quiet) {
                        AppIcon(Iconsax.IconsaxShuffle,
                            stringResource(if (playerUiState.isShuffling) Res.string.player_disable_shuffle_content_description else Res.string.player_enable_shuffle_content_description),
                            tint = if (playerUiState.isShuffling) softAccent else dimWhite)
                    }
                    MillenniumIconButton(onClick = ::onSkipPrevious, enabled = !isJamGuest,
                        style = MillenniumIconButtonStyle.Quiet) {
                        AppIcon(Iconsax.IconsaxPrevious, stringResource(Res.string.player_previous_content_description),
                            tint = softWhite, size = 29.dp)
                    }
                    RoundPlaybackButton(playerUiState.isPlaying, ::onPlayPause)
                    MillenniumIconButton(onClick = ::onSkipNext, enabled = !isJamGuest,
                        style = MillenniumIconButtonStyle.Quiet) {
                        AppIcon(Iconsax.IconsaxNext, stringResource(Res.string.player_next_content_description),
                            tint = softWhite, size = 29.dp)
                    }
                    MillenniumIconButton(onClick = ::onLoopToggle, enabled = !isJamGuest,
                        style = MillenniumIconButtonStyle.Quiet) {
                        AppIcon(
                            imageVector = when (playerUiState.loopState) {
                                LoopState.NONE -> Iconsax.IconsaxRepeateMusic
                                LoopState.ONE -> Iconsax.IconsaxRepeateOne
                                LoopState.ALL -> Iconsax.IconsaxRepeatMusic
                            },
                            contentDescription = stringResource(when (playerUiState.loopState) {
                                LoopState.NONE -> Res.string.player_loop_mode_none
                                LoopState.ONE -> Res.string.player_loop_mode_one
                                LoopState.ALL -> Res.string.player_loop_mode_all
                            }),
                            tint = if (playerUiState.loopState == LoopState.NONE) dimWhite else softAccent
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AudioOutputButton(side = AnchorSide.Bottom, alignment = AnchorAlignment.End)
                    Spacer(Modifier.weight(1f))
                    val shareUri = currentTrack?.externalUri?.takeIf { it.isNotBlank() }
                    if (shareUri != null) {
                        MillenniumIconButton(onClick = { shareService.share(shareUri, currentTrack.title) },
                            style = MillenniumIconButtonStyle.Quiet) {
                            AppIcon(Iconsax.IconsaxShare, stringResource(Res.string.track_options_share), tint = softWhite)
                        }
                    }
                    MillenniumIconButton(onClick = onQueue, style = MillenniumIconButtonStyle.Quiet) {
                        AppIcon(Iconsax.IconsaxMusicFilter, stringResource(Res.string.queue_title), tint = softWhite)
                    }
                }

                if (currentEntry != null) LyricsPreviewCard(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    background = palette.lyrics,
                    onExpand = onExpandLyrics
                )
                if (currentEntry != null) {
                    val localTrack = currentEntry as? QueueEntry.LocalTrack
                    Column(Modifier.fillMaxWidth().padding(top = 18.dp)
                        .clip(RoundedCornerShape(14.dp)).background(palette.middle).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(stringResource(Res.string.player_track_details), style = AppTheme.typography.titleSmall, color = dimWhite)
                        Text(playerUiState.title, style = AppTheme.typography.titleMedium, color = softWhite,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(Res.string.media_artist), style = AppTheme.typography.labelSmall, color = dimWhite)
                        if (playerUiState.artistList.isEmpty()) {
                            Text(stringResource(Res.string.media_unknown_artist), style = AppTheme.typography.bodyMedium, color = softWhite)
                        } else PlayerArtistsText(
                            artists = playerUiState.artistList,
                            onArtistClick = { artistId ->
                                navigationCommands.navigateTo(Routes.Artist(artistId)); onCollapse()
                            },
                            style = AppTheme.typography.bodyMedium, color = softWhite)
                        (currentTrack?.album?.title ?: localTrack?.album)?.takeIf(String::isNotBlank)?.let {
                            Text(it + "  •  " + formatPlayerTime(playerUiState.displayDuration),
                                style = AppTheme.typography.bodySmall, color = dimWhite,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        MillenniumSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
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
internal fun RoundPlaybackButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    diameter: androidx.compose.ui.unit.Dp = 64.dp,
    fill: Color = Color(0xFFF4F3F4),
    loading: Boolean = false,
) {
    val label = stringResource(if (isPlaying) Res.string.player_pause_content_description
        else Res.string.player_play_content_description)
    val ink = Color(0xFF19191D)
    Box(
        Modifier.size(diameter).clip(CircleShape).background(fill)
            .clickable(enabled = !loading, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(24.dp)) {
            val w = size.width
            val h = size.height
            if (loading) {
                for (i in 1..3) drawCircle(ink, w * .07f, Offset(w * i / 4f, h * .5f))
            } else if (isPlaying) {
                drawRect(ink, Offset(w * .20f, h * .10f), Size(w * .22f, h * .80f))
                drawRect(ink, Offset(w * .58f, h * .10f), Size(w * .22f, h * .80f))
            } else {
                drawPath(Path().apply {
                    moveTo(w * .25f, h * .08f)
                    lineTo(w * .92f, h * .50f)
                    lineTo(w * .25f, h * .92f)
                    close()
                }, ink)
            }
        }
    }
}

@Composable
private fun LyricsPreviewCard(
    modifier: Modifier = Modifier,
    background: Color,
    onExpand: () -> Unit,
    viewModel: LyricsViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var expandPlain by remember(uiState.trackKey) { mutableStateOf(false) }
    val synced = uiState.syncedLyrics.orEmpty()
    val nonBlank = remember(synced) { synced.indices.filter { synced[it].text.isNotBlank() } }
    val lines = remember(synced, nonBlank, uiState.plainLyrics, uiState.currentIndex) {
        if (nonBlank.isNotEmpty()) {
            val anchor = nonBlank.indexOfLast { it <= uiState.currentIndex }.coerceAtLeast(0)
            val start = (anchor - 1).coerceIn(0, (nonBlank.size - 4).coerceAtLeast(0))
            nonBlank.drop(start).take(4).map { synced[it].text to (it == uiState.currentIndex) }
        } else {
            uiState.plainLyrics.orEmpty().lineSequence().filter { it.isNotBlank() }
                .take(4).map { it to false }.toList()
        }
    }
    Column(
        modifier.clip(RoundedCornerShape(17.dp)).background(background).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(Res.string.ryo_lyrics_preview), style = AppTheme.typography.titleSmall,
            color = Color(0xFFF4F3F4))
        LocalLyricsEditor(uiState, viewModel::editPlainLyrics)
        if (lines.isEmpty()) {
            val message = if (uiState.isLoading) stringResource(Res.string.common_loading)
                else uiState.error ?: stringResource(Res.string.lyrics_no_plain)
            Text(message, style = AppTheme.typography.bodySmall, color = Color(0xFFCCCACD))
            if (!uiState.isLoading) LocalLyricsImport(uiState.trackKey, viewModel::importPlainLyrics)
            return@Column
        }
        if (nonBlank.isEmpty()) Text(stringResource(Res.string.lyrics_no_synced),
            style = AppTheme.typography.bodySmall, color = Color(0xFFCCCACD))
        if (nonBlank.isEmpty() && expandPlain) {
            Text(uiState.plainLyrics.orEmpty(), style = AppTheme.typography.bodyLarge, color = Color(0xFFF8F7F9))
        } else lines.forEach { (text, active) ->
            Text(text, color = if (active) Color(0xFFF8F7F9) else Color(0xFFCCCACD),
                style = AppTheme.typography.titleMedium.copy(
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (active) 22.sp else 18.sp,
                    lineHeight = if (active) 26.sp else 22.sp
                ), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.height(44.dp).clip(CircleShape).background(Color(0xFFF4F3F4))
                .clickable(role = Role.Button) {
                    if (nonBlank.isEmpty()) expandPlain = !expandPlain else onExpand()
                }.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            val label = when {
                nonBlank.isNotEmpty() -> Res.string.ryo_show_lyrics
                expandPlain -> Res.string.ryo_lyrics_collapse_inline
                else -> Res.string.ryo_lyrics_show_all_inline
            }
            Text(stringResource(label), style = AppTheme.typography.labelLarge,
                color = Color(0xFF19191D))
        }
    }
}

@Composable
private fun OptionTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    PlayerOptionLine(label, onClick) {
        AppIcon(icon, null, tint = AppTheme.colors.onSurfaceVariant, size = 22.dp)
    }
}

@Composable
private fun PlayerOptionLine(
    label: String,
    onClick: () -> Unit,
    error: Boolean = false,
    icon: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Text(label, style = AppTheme.typography.bodyMedium,
            color = if (error) AppTheme.colors.error else AppTheme.colors.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DownloadOptionTile(
    track: MetadataTrack?,
    status: DownloadStatus?,
    statusLabel: String,
    onClick: () -> Unit
) {
    val icon = when (status) {
        DownloadStatus.Completed -> Iconsax.IconsaxCheckCircle
        is DownloadStatus.Failed -> Iconsax.IconsaxCloseSquare
        DownloadStatus.Cancelled -> Iconsax.IconsaxRefreshRight
        DownloadStatus.Queued -> Iconsax.InconsaxClock
        DownloadStatus.Downloading, null -> Iconsax.IconsaxDirectboxReceive
    }
    val tint = when (status) {
        DownloadStatus.Completed -> AppTheme.colors.primary
        is DownloadStatus.Failed -> AppTheme.colors.error
        else -> AppTheme.colors.onSurfaceVariant
    }
    PlayerOptionLine(statusLabel, onClick, error = status is DownloadStatus.Failed) {
        if (status is DownloadStatus.Downloading) {
            DownloadProgressIcon(track = track, icon = icon, contentDescription = statusLabel,
                modifier = Modifier.size(22.dp), size = 22.dp, tint = tint,
                progressTint = AppTheme.colors.primary)
        } else {
            AppIcon(icon, null, tint = tint, size = 22.dp)
        }
    }
}

@Composable
private fun WaveDislikeIcon() {
    val tint = AppTheme.colors.onSurfaceVariant
    Canvas(Modifier.size(22.dp)) {
        fun x(value: Float) = size.width * value / 24f
        fun y(value: Float) = size.height * value / 24f
        val heart = Path().apply {
            moveTo(x(3.2f), y(8.7f))
            cubicTo(x(2.4f), y(12f), x(6.2f), y(15.8f), x(12f), y(21f))
            lineTo(x(14.5f), y(18.7f))
            moveTo(x(7.7f), y(4.5f))
            cubicTo(x(9.4f), y(4.5f), x(10.9f), y(5.4f), x(12f), y(6.7f))
            cubicTo(x(18.5f), y(-.1f), x(25f), y(9f), x(17.6f), y(15.6f))
        }
        val stroke = 1.7.dp.toPx()
        val cap = androidx.compose.ui.graphics.StrokeCap.Round
        drawPath(heart, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = cap))
        drawLine(tint, Offset(x(3f), y(3f)), Offset(x(21f), y(21f)), stroke, cap)
    }
}
