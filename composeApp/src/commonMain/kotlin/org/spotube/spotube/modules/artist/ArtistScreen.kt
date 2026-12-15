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


import org.spotube.spotube.core.ui.theming.appBackground
import org.spotube.spotube.core.ui.misc.itemsWithUniqueKeys
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumCard
import org.spotube.millennium.composables.MillenniumTooltip
import org.spotube.millennium.theme.MillenniumTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.composeunstyled.currentWindowWidthBreakpoint
import org.spotube.millennium.adaptive.WindowBreakpoints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape

import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import com.composeunstyled.Text
import com.composeunstyled.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import org.spotube.spotube.modules.search.TrackPlaybackBadge
import org.spotube.spotube.resources.iconsax.ArrowLeft3
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.PlayerState
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.koin.compose.koinInject
import org.spotube.spotube.core.ui.component.AlbumCard
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.component.ArtistCard
import org.spotube.spotube.core.ui.component.artworkUrl
import org.spotube.spotube.core.ui.component.rememberArtworkPalette
import org.spotube.spotube.core.ui.component.LargePaletteArtwork
import coil3.Image
import org.spotube.spotube.core.ui.component.PlaylistCard
import org.spotube.spotube.core.ui.component.TrackList
import org.spotube.spotube.core.ui.component.cards.PlayableCard
import org.spotube.spotube.core.ui.component.dragScrollable
import org.spotube.spotube.core.ui.misc.SkeletonTree
import org.spotube.spotube.modules.library.playlist.AddToPlaylistPicker
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxAddSquare
import org.spotube.spotube.resources.iconsax.IconsaxPlay
import org.spotube.spotube.resources.iconsax.IconsaxUserRemove
import org.spotube.spotube.resources.iconsax.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.*

@Composable
fun ArtistScreen(
    viewModel: ArtistViewModel,
    audioPlayerQueue: AudioPlayerQueue,
    audioPlayer: AudioPlayerInterface,
    navigationCommands: NavigationCommands
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playbackUiState by viewModel.playbackUiState.collectAsStateWithLifecycle()
    val jamRoomService: JamRoomService = koinInject()
    val jamActive by jamRoomService.role.map { it != null }
        .collectAsStateWithLifecycle(initialValue = false)
    val isJamGuest by jamRoomService.role.map { it == JamRole.Guest }
        .collectAsStateWithLifecycle(initialValue = false)
    val currentQueueEntry by audioPlayerQueue.currentQueueEntryFlow.collectAsStateWithLifecycle()
    val playerState by audioPlayer.playerStateFlow.collectAsStateWithLifecycle()
    val savedArtistIds by viewModel.savedArtistIds.collectAsStateWithLifecycle()
    val blacklistedArtistIds by viewModel.blacklistedArtistIds.collectAsStateWithLifecycle()
    val currentUserId by viewModel.currentUserId.collectAsStateWithLifecycle()
    val trackOptionsContext by viewModel.trackOptionsContext.collectAsStateWithLifecycle()
    val showAddToPlaylistPicker by viewModel.showAddToPlaylistPicker.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val android = getPlatform().type == PlatformType.Android
    val thumbnails = (state as? ArtistScreenState.Loaded)?.artist?.thumbnails.orEmpty()
    val portrait = remember(thumbnails) { artworkUrl(thumbnails, targetPx = 768) }
    val profilePalette = if (android) rememberArtworkPalette(portrait, AppTheme.colors.primary) else null
    val offline by viewModel.offlineTracks.collectAsStateWithLifecycle()
    val localTracks by produceState<ArtistLocalTracks?>(null, offline, android) {
        if (android) value = withContext(Dispatchers.Default) { ArtistLocalTracks(offline) }
    }
    val trackBadge: (@Composable (MetadataTrack) -> Unit)? = if (android) { track ->
        val onDevice = remember(track, offline.trackIds, localTracks) {
            track.id in offline.trackIds || localTracks?.match(track) != null
        }
        if (onDevice) TrackPlaybackBadge(offline = true, audioPluginId = null)
    } else null
    var showSongs by rememberSaveable { mutableStateOf(false) }
    val overview = state as? ArtistScreenState.Loaded
    val libraryArtistFlow = remember(overview?.artist?.name, android) {
        overview?.artist?.name?.takeIf { android }?.let(viewModel::libraryArtist) ?: flowOf(null)
    }
    val libraryArtist by libraryArtistFlow.collectAsStateWithLifecycle(null)
    if (android && showSongs && overview != null) {
        LaunchedEffect(overview.artist.id) { viewModel.openSongs() }
        NavigationBackHandler(
            state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
            isBackEnabled = true,
            onBackCompleted = { showSongs = false },
        )
        val songs by viewModel.songs.collectAsStateWithLifecycle()
        Column(Modifier.fillMaxSize().appBackground()) {
            ApplicationMainBar(
                backButton = false,
                transparent = true,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MillenniumIconButton(onClick = { showSongs = false }, style = MillenniumIconButtonStyle.Quiet) {
                            AppIcon(Iconsax.ArrowLeft3, stringResource(Res.string.common_back))
                        }
                        Column {
                            Text(stringResource(Res.string.ryo_artist_all_tracks), style = AppTheme.typography.titleLarge)
                            Text(overview.artist.name, style = AppTheme.typography.bodySmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
            )
            TrackList(
                tracks = songs.tracks,
                hasMore = songs.hasMore && !songs.failed,
                onLoadNextPage = viewModel::loadMoreSongs,
                isLoading = songs.loading && songs.tracks.isEmpty(),
                isLoadingNextPage = songs.loading && songs.tracks.isNotEmpty(),
                showEmptyMessage = !songs.hasMore,
                error = if (songs.failed) stringResource(Res.string.ryo_failure_catalog) else null,
                currentTrackId = (currentQueueEntry as? QueueEntry.StreamingTrack)?.track?.id,
                isCurrentTrackPlaying = playerState == PlayerState.PLAYING,
                onTrackClick = viewModel::playSong,
                onTrackOptionsAction = viewModel::handleTrackOptionsAction,
                trackOptionsState = trackOptionsContext::stateFor,
                onArtistClick = { navigationCommands.navigateTo(Routes.Artist(it.id)) },
                onAlbumClick = { navigationCommands.navigateTo(Routes.Album(it.id)) },
                numbered = true,
                simplified = true,
                showFavoriteIndicator = true,
                sourceBadge = trackBadge,
                flatCollectionRows = true,
                isInJam = jamActive,
                isJamGuest = isJamGuest,
                footerContent = {
                    if (songs.hasMore && !songs.loading) {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            MillenniumButton(onClick = viewModel::loadMoreSongs) {
                                Text(stringResource(if (songs.failed) Res.string.common_retry else Res.string.ryo_library_load_more))
                            }
                        }
                    }
                },
            )
            AddToPlaylistPicker(visible = showAddToPlaylistPicker, currentUserId = currentUserId,
                onDismiss = viewModel::dismissAddToPlaylistPicker, onPlaylistSelected = viewModel::addTracksToPlaylist)
        }
        return
    }


    Column(
        modifier = Modifier
            .fillMaxSize()
            .appBackground()
    ) {
        ApplicationMainBar(backButton = android, transparent = android, title = { Text(stringResource(Res.string.ryo_artist_page)) })
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (val currentState = state) {
                is ArtistScreenState.Loading -> {
                    ArtistLoadingContent()
                }

                is ArtistScreenState.Error -> {
                    ArtistErrorContent(
                        message = currentState.message,
                        onRetry = { viewModel.refresh() }
                    )
                }

                is ArtistScreenState.Loaded -> {
                    val bottomInset = org.spotube.spotube.modules.shell.LocalAppShellBottomInset.current
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize(),
                        contentPadding = PaddingValues(bottom = bottomInset + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        item {
                            ArtistHeaderCard(
                                artist = currentState.artist,
                                portrait = portrait,
                                portraitTint = profilePalette?.first?.top ?: AppTheme.colors.background,
                                onArtwork = profilePalette?.second ?: {},
                                isSaved = savedArtistIds.contains(currentState.artist.id),
                                isSaving = currentState.isSaving,
                                onFollowClick = viewModel::toggleSavedArtist,
                                isBlacklisted = currentState.artist.id in blacklistedArtistIds,
                                onBlacklistClick = { viewModel.toggleArtistBlacklist(currentState.artist) })
                        }

                        item {
                            TopTracksHeader(
                                onPlay = viewModel::playTopTracks,
                                onAddToQueue = viewModel::addTopTracksToQueue,
                                isPlayLoading = playbackUiState.isPlayLoading,
                                isAddToQueueLoading = playbackUiState.isAddToQueueLoading
                            )
                        }

                        item {
                            TrackList(
                                tracks = currentState.topTracks,
                                error = null,
                                hasMore = false,
                                isLoading = false,
                                isLoadingNextPage = false,
                                currentTrackId = (currentQueueEntry as? QueueEntry.StreamingTrack)?.track?.id,
                                isCurrentTrackPlaying = playerState == PlayerState.PLAYING,
                                onTrackClick = viewModel::playTopTracksFromTrack,
                                onTrackOptionsAction = viewModel::handleTrackOptionsAction,
                                trackOptionsState = trackOptionsContext::stateFor,
                                onArtistClick = { trackArtist ->
                                    navigationCommands.navigateTo(
                                        Routes.Artist(
                                            trackArtist.id
                                        )
                                    )
                                },
                                onAlbumClick = { album ->
                                    navigationCommands.navigateTo(
                                        Routes.Album(
                                            album.id
                                        )
                                    )
                                },
                                onLoadNextPage = {},
                                simplified = true,
                                scrollable = false,
                                numbered = android,
                                showFavoriteIndicator = android,
                                sourceBadge = trackBadge,
                                onBulkDownload = viewModel::downloadTracks,
                                onBulkAddToQueue = viewModel::addTracksToQueue,
                                onBulkPlayNext = viewModel::playTracksNext,
                                onBulkAddToPlaylist = viewModel::showAddToPlaylistPicker,
                                onBulkAddToJam = viewModel::addTracksToJam,
                                isInJam = jamActive,
                                isJamGuest = isJamGuest
                            )
                        }

                        if (currentState.albums.isNotEmpty() || currentState.albumsNextPagination != null) {
                            item {
                                AlbumsSection(
                                    albums = currentState.albums,
                                    onAlbumClick = { album ->
                                        navigationCommands.navigateTo(
                                            Routes.Album(
                                                album.id
                                            )
                                        )
                                    },
                                    onLoadMore = { viewModel.loadMoreAlbums() })
                            }
                        }

                        if (android) {
                            item(key = "all-artist-tracks") {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MillenniumButton(onClick = { showSongs = true }, style = MillenniumButtonStyle.Secondary) {
                                        Text(stringResource(Res.string.ryo_artist_all_tracks))
                                    }
                                    libraryArtist?.let { saved ->
                                        MillenniumButton(onClick = { navigationCommands.navigateTo(Routes.LocalArtist(saved.key)) },
                                            style = MillenniumButtonStyle.Secondary) {
                                            Text(stringResource(Res.string.ryo_artist_in_library))
                                        }
                                    }
                                }
                            }
                        }

                        if (currentState.relatedArtists.isNotEmpty() || currentState.relatedArtistsNextPagination != null) {
                            item {
                                RelatedArtistsSection(
                                    artists = currentState.relatedArtists,
                                    onArtistClick = { artist ->
                                        navigationCommands.navigateTo(
                                            Routes.Artist(
                                                artist.id
                                            )
                                        )
                                    },
                                    onLoadMore = { viewModel.loadMoreRelatedArtists() })
                            }
                        }

                        if (currentState.featuredPlaylists.isNotEmpty() || currentState.featuredPlaylistsNextPagination != null) {
                            item {
                                FeaturedPlaylistsSection(
                                    playlists = currentState.featuredPlaylists,
                                    onPlaylistClick = { playlist ->
                                        navigationCommands.navigateTo(
                                            Routes.Playlist(
                                                playlist.id
                                            )
                                        )
                                    },
                                    onLoadMore = { viewModel.loadMoreFeaturedPlaylists() })
                            }
                        }
                    }
                }
            }
        }

        AddToPlaylistPicker(
            visible = showAddToPlaylistPicker,
            currentUserId = currentUserId,
            onDismiss = viewModel::dismissAddToPlaylistPicker,
            onPlaylistSelected = viewModel::addTracksToPlaylist
        )
    }
}

@Composable
private fun ArtistLoadingContent() {
    Box(
        modifier = Modifier
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        SkeletonTree(true) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(200.dp)
                            .clip(CircleShape)
                            .background(AppTheme.colors.surfaceContainerHighest)
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        )
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp)
                    ) {
                        items(4) {
                            PlayableCard(
                                title = "Item Title",
                                subtitle = "Subtitle",
                                imageURL = "https://placehold.co/600x400"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistErrorContent(
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = message,
                color = AppTheme.colors.error,
                style = AppTheme.typography.bodyLarge
            )
            MillenniumButton(onClick = onRetry) {
                Text(stringResource(Res.string.common_retry))
            }
        }
    }
}

@Composable
private fun ArtistHeaderCard(
    artist: MetadataArtist.Detailed,
    portrait: String?,
    portraitTint: Color,
    onArtwork: (Image) -> Unit,
    isSaved: Boolean,
    isSaving: Boolean,
    onFollowClick: () -> Unit,
    isBlacklisted: Boolean,
    onBlacklistClick: () -> Unit
) {
    if (getPlatform().type == PlatformType.Android) {
        Column(Modifier.fillMaxWidth()) {
            val surface = AppTheme.colors.background
            val heroColor = if (portrait != null) portraitTint else surface
            Box(Modifier.fillMaxWidth().height(222.dp).background(heroColor)) {
                if (portrait != null) {
                    LargePaletteArtwork(portrait, null, Modifier.fillMaxSize(), targetPx = 1024,
                        onImage = onArtwork)
                    Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            .32f to Color.Transparent,
                            .72f to heroColor.copy(alpha = .70f),
                            1f to heroColor,
                        )))
                }
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(artist.name, style = AppTheme.typography.headlineLarge,
                        color = if (portrait != null) Color.White else AppTheme.colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    artist.followersCount?.takeIf { it > 0 }?.let { count ->
                        Text(formatFollowers(count), style = AppTheme.typography.bodySmall,
                            color = if (portrait != null) Color.White.copy(alpha = .86f) else AppTheme.colors.onSurfaceVariant)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(heroColor, surface)))
                .padding(start = 16.dp, end = 16.dp, top = 7.dp, bottom = 22.dp)) {
                ArtistHeaderActions(isSaved, isSaving, onFollowClick, isBlacklisted, onBlacklistClick)
            }
        }
        return
    }
    Box(modifier = Modifier.fillMaxWidth()) {
        val isCompact = currentWindowWidthBreakpoint() isBelow WindowBreakpoints.Medium

        MillenniumCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (isCompact) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ArtistAvatar(
                        artist = artist,
                        size = 180.dp
                    )

                    ArtistMeta(
                        artist = artist,
                        isCompact = true
                    )

                    ArtistHeaderActions(
                        isSaved = isSaved,
                        isSaving = isSaving,
                        onFollowClick = onFollowClick,
                        isBlacklisted = isBlacklisted,
                        onBlacklistClick = onBlacklistClick
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    ArtistAvatar(
                        artist = artist,
                        size = 220.dp
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ArtistMeta(
                            artist = artist,
                            isCompact = false
                        )

                        ArtistHeaderActions(
                            isSaved = isSaved,
                            isSaving = isSaving,
                            onFollowClick = onFollowClick,
                            isBlacklisted = isBlacklisted,
                            onBlacklistClick = onBlacklistClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistAvatar(
    artist: MetadataArtist.Detailed,
    size: androidx.compose.ui.unit.Dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(AppTheme.colors.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        val imageUrl = artist.thumbnails.firstOrNull()?.url.orEmpty()
        if (imageUrl.isNotBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = artist.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            AppIcon(
                imageVector = Iconsax.User,
                contentDescription = artist.name,
                tint = AppTheme.colors.onSurfaceVariant,
                modifier = Modifier.size(size * 0.4f)
            )
        }
    }
}

@Composable
private fun ArtistMeta(
    artist: MetadataArtist.Detailed,
    isCompact: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isCompact) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = artist.name,
            style = if (isCompact) AppTheme.typography.headlineSmall else AppTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = if (isCompact) TextAlign.Center else TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        val followers = artist.followersCount?.takeIf { it > 0 }
        if (followers != null || artist.genres.isNotEmpty()) {
            val meta = listOfNotNull(
                followers?.let { formatFollowers(it) },
                artist.genres.takeIf { it.isNotEmpty() }?.joinToString(", "),
            )
            Text(
                text = meta.joinToString(" • "),
                style = AppTheme.typography.bodyMedium,
                color = AppTheme.colors.onSurfaceVariant,
                textAlign = if (isCompact) TextAlign.Center else TextAlign.Start,
            )
        }

        artist.biography?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = AppTheme.typography.bodyMedium,
                color = AppTheme.colors.onSurfaceVariant,
                maxLines = if (isCompact) 4 else 6,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isCompact) TextAlign.Center else TextAlign.Start
            )
        }
    }
}

@Composable
private fun ArtistHeaderActions(
    isSaved: Boolean,
    isSaving: Boolean,
    onFollowClick: () -> Unit,
    isBlacklisted: Boolean,
    onBlacklistClick: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSaved) {
            MillenniumButton(
                onClick = onFollowClick,
                loading = isSaving,
                style = MillenniumButtonStyle.Secondary
            ) {
                Text(
                    stringResource(Res.string.artist_following),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            MillenniumButton(onClick = onFollowClick, loading = isSaving) {
                Text(stringResource(Res.string.collection_details_follow), modifier = Modifier.width(65.dp), textAlign = TextAlign.Center)
            }
        }

        MillenniumTooltip(
            text = if (isBlacklisted) stringResource(Res.string.blacklist_remove) else stringResource(Res.string.blacklist_add)
        ) {
            if (isBlacklisted) {
                MillenniumIconButton(
                    onClick = onBlacklistClick,
                    style = MillenniumIconButtonStyle.Secondary
                ) {
                    AppIcon(
                        imageVector = Iconsax.IconsaxUserRemove,
                        contentDescription = stringResource(Res.string.blacklist_remove),
                        tint = AppTheme.colors.error
                    )
                }
            } else {
                MillenniumIconButton(
                    onClick = onBlacklistClick,
                    style = MillenniumIconButtonStyle.Secondary
                ) {
                    AppIcon(
                        imageVector = Iconsax.IconsaxUserRemove,
                        contentDescription = stringResource(Res.string.blacklist_add)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopTracksHeader(
    onPlay: () -> Unit,
    onAddToQueue: () -> Unit,
    isPlayLoading: Boolean = false,
    isAddToQueueLoading: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(Res.string.artist_top_tracks),
            style = AppTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MillenniumIconButton(
                onClick = onPlay,
                loading = isPlayLoading,
                style = MillenniumIconButtonStyle.Primary
            ) {
                AppIcon(
                    imageVector = Iconsax.IconsaxPlay,
                    contentDescription = stringResource(Res.string.artist_play_top_tracks),
                    tint = LocalTextStyle.current.color
                )
            }
            MillenniumIconButton(
                onClick = onAddToQueue,
                loading = isAddToQueueLoading,
                style = MillenniumIconButtonStyle.Secondary
            ) {
                AppIcon(
                    imageVector = Iconsax.IconsaxAddSquare,
                    contentDescription = stringResource(Res.string.artist_add_top_tracks_to_queue)
                )
            }
        }
    }
}

@Composable
private fun AlbumsSection(
    albums: List<MetadataAlbum.Detailed>,
    onAlbumClick: (MetadataAlbum.Detailed) -> Unit,
    onLoadMore: () -> Unit
) {
    val rowState = rememberLazyListState()

    LaunchedEffect(rowState) {
        snapshotFlow { rowState.layoutInfo }
            .map { layoutInfo ->
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
                val totalItems = layoutInfo.totalItemsCount
                Pair(lastVisibleIndex, totalItems)
            }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, totalItems) ->
                if (lastVisibleIndex != null && totalItems > 0 && lastVisibleIndex >= totalItems - 2) {
                    onLoadMore()
                }
            }
    }

    SectionHeader(title = stringResource(Res.string.library_tab_albums))
    Spacer(modifier = Modifier.size(8.dp))
    LazyRow(
        state = rowState,
        modifier = Modifier.dragScrollable(rowState),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        itemsWithUniqueKeys(albums, id = { it.id }) { album ->
            AlbumCard(album = album)
        }
    }
}

@Composable
private fun RelatedArtistsSection(
    artists: List<MetadataArtist.Basic>,
    onArtistClick: (MetadataArtist.Basic) -> Unit,
    onLoadMore: () -> Unit
) {
    val rowState = rememberLazyListState()

    LaunchedEffect(rowState) {
        snapshotFlow { rowState.layoutInfo }
            .map { layoutInfo ->
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
                val totalItems = layoutInfo.totalItemsCount
                Pair(lastVisibleIndex, totalItems)
            }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, totalItems) ->
                if (lastVisibleIndex != null && totalItems > 0 && lastVisibleIndex >= totalItems - 2) {
                    onLoadMore()
                }
            }
    }

    SectionHeader(title = stringResource(Res.string.artist_related_artists))
    Spacer(modifier = Modifier.size(8.dp))
    LazyRow(
        state = rowState,
        modifier = Modifier.dragScrollable(rowState),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        itemsWithUniqueKeys(artists, id = { it.id }) { artist ->
            ArtistCard(artist = artist)
        }
    }
}

@Composable
private fun FeaturedPlaylistsSection(
    playlists: List<MetadataPlaylist>,
    onPlaylistClick: (MetadataPlaylist) -> Unit,
    onLoadMore: () -> Unit
) {
    val rowState = rememberLazyListState()

    LaunchedEffect(rowState) {
        snapshotFlow { rowState.layoutInfo }
            .map { layoutInfo ->
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
                val totalItems = layoutInfo.totalItemsCount
                Pair(lastVisibleIndex, totalItems)
            }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, totalItems) ->
                if (lastVisibleIndex != null && totalItems > 0 && lastVisibleIndex >= totalItems - 2) {
                    onLoadMore()
                }
            }
    }

    SectionHeader(title = stringResource(Res.string.artist_featured_playlists))
    Spacer(modifier = Modifier.size(8.dp))
    LazyRow(
        state = rowState,
        modifier = Modifier.dragScrollable(rowState),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        itemsWithUniqueKeys(playlists, id = { it.id }) { playlist ->
            PlaylistCard(playlist = playlist)
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = AppTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun formatFollowers(count: Int?): String {
    if (count == null) return stringResource(Res.string.artist_followers_unavailable)
    return when {
        count >= 1_000_000_000 -> stringResource(Res.string.artist_followers_billions, formatAbbreviatedCount(count, 1_000_000_000))
        count >= 1_000_000 -> stringResource(Res.string.artist_followers_millions, formatAbbreviatedCount(count, 1_000_000))
        count >= 1_000 -> stringResource(Res.string.artist_followers_thousands, formatAbbreviatedCount(count, 1_000))
        else -> pluralStringResource(Res.plurals.artist_followers_count, count, count)
    }
}

private fun formatAbbreviatedCount(count: Int, divisor: Int): String {
    val scaled = count / divisor.toDouble()
    val rounded = (scaled * 10).roundToInt() / 10.0
    return if (rounded % 1.0 == 0.0) {
        rounded.toInt().toString()
    } else {
        rounded.toString()
    }
}
