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

package org.spotube.spotube.core.ui.component


import org.spotube.spotube.modules.home.catalogAddFill
import org.spotube.spotube.modules.home.catalogButtonForeground
import org.spotube.spotube.core.ui.theming.engine.AppComponents
import org.spotube.spotube.core.ui.theming.engine.AppState
import org.spotube.spotube.core.ui.theming.engine.ContentSlots
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import org.spotube.spotube.modules.shell.RoundPlaybackButton
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import org.spotube.spotube.resources.iconsax.IconsaxMusic
import org.spotube.spotube.resources.iconsax.IconsaxHeart
import org.spotube.spotube.resources.iconsax.IconsaxHeart2
import org.spotube.spotube.resources.iconsax.IconsaxPlay
import org.spotube.spotube.resources.iconsax.IconsaxPause
import org.spotube.spotube.resources.iconsax.IconsaxShuffle
import org.spotube.spotube.resources.iconsax.IconsaxAdd
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.Image
import coil3.compose.AsyncImage
import com.composeunstyled.Text
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.ui.misc.TextWithShimmer
import org.spotube.spotube.core.ui.misc.shimmerApply
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxPauseCircle
import org.spotube.spotube.resources.iconsax.IconsaxPlayCircle2
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.*

@Composable
fun CollectionView(
    title: String,
    description: String,
    imageURL: String,
    imageResource: DrawableResource? = null,
    ownerName: String,
    ownerImageURL: String?,
    onOwnerClick: () -> Unit,
    onPlay: () -> Unit,
    onShufflePlay: () -> Unit,
    onAddToQueue: () -> Unit,
    isPlaying: Boolean = false,
    isFollowing: Boolean = false,
    isFollowLoading: Boolean = false,
    isPlayLoading: Boolean = false,
    isShuffleLoading: Boolean = false,
    isAddToQueueLoading: Boolean = false,
    onFollowClick: () -> Unit = {},
    showFollowButton: Boolean = true,
    catalogAccent: Color? = null,
    onEdit: (() -> Unit)? = null,
    extraActions: (@Composable () -> Unit)? = null,
    sharedElementKey: String? = null,
    isLoading: Boolean = false,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    tracks: List<MetadataTrack> = emptyList(),
    hasMore: Boolean = false,
    isLoadingNextPage: Boolean = false,
    currentTrackId: String? = null,
    isCurrentTrackPlaying: Boolean = false,
    onTrackClick: (MetadataTrack) -> Unit = {},
    onLoadNextPage: () -> Unit = {},
    onTrackOptionsAction: (MetadataTrack, TrackOptionsAction) -> Unit = { _, _ -> },
    onArtistClick: (MetadataArtist.Basic) -> Unit = {},
    onAlbumClick: (MetadataAlbum.Detailed) -> Unit = {},
    onArtistsOverflowClick: (MetadataTrack) -> Unit = {},
    onBulkDownload: ((List<MetadataTrack>) -> Unit)? = {},
    onBulkAddToQueue: (List<MetadataTrack>) -> Unit = {},
    onBulkPlayNext: (List<MetadataTrack>) -> Unit = {},
    onBulkAddToPlaylist: (List<MetadataTrack>) -> Unit = {},
    onBulkAddToJam: (List<MetadataTrack>) -> Unit = {},
    isInJam: Boolean = false,
    isJamGuest: Boolean = false,
    onAddToJam: (List<MetadataTrack>) -> Unit = {},
    trackOptionsState: (MetadataTrack) -> TrackOptionsState = { TrackOptionsState() },
    footerContent: (@Composable () -> Unit)? = null,
    mobileAlbum: Boolean = false,
    showFavoriteIndicator: Boolean = false,
    trailingContent: @Composable () -> Unit = {}) {
    val listState = rememberLazyListState()
    val useAlbumLayout = mobileAlbum && getPlatform().type == PlatformType.Android
    val collapseAt = if (useAlbumLayout) with(LocalDensity.current) { 246.dp.roundToPx() } else 400
    val isCollapsed by remember(listState, collapseAt) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset >= collapseAt
        }
    }

    val albumBackground = if (useAlbumLayout) rememberCollectionArtworkBackground(imageURL) else null

    Column(modifier = Modifier.fillMaxSize().then(albumBackground?.first ?: Modifier)) {
        ApplicationMainBar(
            backButton = true,
            transparent = useAlbumLayout,
            title = if (isCollapsed && useAlbumLayout) {
                { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } else if (isCollapsed) {
                {
                    CollapsedCollectionTitle(
                        title = title,
                        imageURL = imageURL,
                        imageResource = imageResource)
                }
            } else if (useAlbumLayout) {
                { Text(stringResource(Res.string.ryo_album_page)) }
            } else {
                {}
            },
            actions = if (isCollapsed && !isJamGuest) {
                {
                    MillenniumIconButton(
                        onClick = onPlay,
                        loading = isPlayLoading,
                        style = MillenniumIconButtonStyle.Quiet) {
                        AppIcon(
                            imageVector = if (isPlaying) Iconsax.IconsaxPauseCircle else Iconsax.IconsaxPlayCircle2,
                            contentDescription = if (isPlaying) stringResource(Res.string.player_pause_content_description) else stringResource(Res.string.player_play_content_description))
                    }
                }
            } else {
                {}
            })

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
        if (error != null && tracks.isEmpty() && !isLoading) {
            ErrorDisplay(
                errorMessage = error,
                onRetry = onRetry ?: {},
                modifier = Modifier.fillMaxSize())
        } else {
            TrackList(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                headerContent = {
                    if (useAlbumLayout && !isLoading) {
                        RyotunesAlbumHeader(title, description, imageURL, ownerName, onOwnerClick,
                            onPlay, onShufflePlay, onAddToQueue, onFollowClick, isPlaying, isFollowing,
                            isPlayLoading, isShuffleLoading, isAddToQueueLoading, isFollowLoading, isJamGuest, showFollowButton,
                            catalogAccent = catalogAccent, onArtworkLoaded = checkNotNull(albumBackground).second)
                    } else if (isLoading && tracks.isEmpty()) {
                        org.spotube.spotube.core.ui.misc.SkeletonTree(true) {
                            CollectionDetails(
                                title = title.ifBlank { stringResource(Res.string.common_loading) },
                                description = description,
                                imageURL = imageURL,
                                imageResource = imageResource,
                                ownerName = ownerName.ifBlank { stringResource(Res.string.common_unknown) },
                                ownerImageURL = ownerImageURL,
                                onOwnerClick = onOwnerClick,
                                onPlay = onPlay,
                                onShufflePlay = onShufflePlay,
                                onAddToQueue = onAddToQueue,
                                isPlaying = isPlaying,
                                isFollowing = isFollowing,
                                isFollowLoading = isFollowLoading,
                                isPlayLoading = isPlayLoading,
                                isShuffleLoading = isShuffleLoading,
                                isAddToQueueLoading = isAddToQueueLoading,
                                onFollowClick = onFollowClick,
                                showFollowButton = showFollowButton,
                            catalogAccent = catalogAccent,
                                onEdit = onEdit,
                                sharedElementKey = sharedElementKey,
                                isJamGuest = isJamGuest,
                                onAddToJam = { onAddToJam(tracks) })
                        }
                    } else {
                        CollectionDetails(
                            title = title,
                            description = description,
                            imageURL = imageURL,
                            imageResource = imageResource,
                            ownerName = ownerName,
                            ownerImageURL = ownerImageURL,
                            onOwnerClick = onOwnerClick,
                            onPlay = onPlay,
                            onShufflePlay = onShufflePlay,
                            onAddToQueue = onAddToQueue,
                            isPlaying = isPlaying,
                            isFollowing = isFollowing,
                            isFollowLoading = isFollowLoading,
                            isPlayLoading = isPlayLoading,
                            isShuffleLoading = isShuffleLoading,
                            isAddToQueueLoading = isAddToQueueLoading,
                            onFollowClick = onFollowClick,
                            showFollowButton = showFollowButton,
                            catalogAccent = catalogAccent,
                            onEdit = onEdit,
                            extraActions = extraActions,
                            sharedElementKey = sharedElementKey,
                            isJamGuest = isJamGuest,
                            onAddToJam = { onAddToJam(tracks) })
                    }
                },
                footerContent = footerContent,
                tracks = tracks,
                numbered = useAlbumLayout,
                artworkVisible = !useAlbumLayout,
                simplified = useAlbumLayout,
                flatCollectionRows = useAlbumLayout,
                error = error,
                hasMore = hasMore,
                isLoading = isLoading,
                isLoadingNextPage = isLoadingNextPage,
                currentTrackId = currentTrackId,
                isCurrentTrackPlaying = isCurrentTrackPlaying,
                onTrackClick = onTrackClick,
                onLoadNextPage = onLoadNextPage,
                onTrackOptionsAction = onTrackOptionsAction,
                onArtistClick = onArtistClick,
                onAlbumClick = onAlbumClick,
                onArtistsOverflowClick = onArtistsOverflowClick,
                onBulkDownload = onBulkDownload,
                showFavoriteIndicator = showFavoriteIndicator,
                onBulkAddToQueue = onBulkAddToQueue,
                onBulkPlayNext = onBulkPlayNext,
                onBulkAddToPlaylist = onBulkAddToPlaylist,
                onBulkAddToJam = onBulkAddToJam,
                isInJam = isInJam,
                isJamGuest = isJamGuest,
                trackOptionsState = trackOptionsState)
        }

        trailingContent()
        }
    }
}

@Composable
private fun CollapsedCollectionTitle(
    title: String,
    imageURL: String,
    imageResource: DrawableResource? = null) {
    val look = AppComponents.slot(ContentSlots.CollectionHeader)[AppState.Default]
    Row(
        verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(look.collapsedArtworkSize)
                .clip(look.collapsedArtworkShape)
                .shimmerApply(),
            contentAlignment = Alignment.Center) {
            if (imageURL.isNotBlank()) {
                AsyncImage(
                    model = imageURL,
                    contentDescription = title,
                    modifier = Modifier.size(look.collapsedArtworkSize),
                    contentScale = ContentScale.Crop)
            } else if (imageResource != null) {
                androidx.compose.foundation.Image(
                    painter = painterResource(imageResource),
                    contentDescription = title,
                    modifier = Modifier.size(look.collapsedArtworkSize),
                    contentScale = ContentScale.Crop)
            } else {
                Text(
                    text = title.take(1).ifBlank { "?" }.uppercase(),
                    style = look.collapsedPlaceholderStyle)
            }
        }
        TextWithShimmer(
            text = title,
            style = look.collapsedTitleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = look.collapsedSpacing))
    }
}

@Composable
private fun RyotunesAlbumHeader(
    title: String, description: String, imageURL: String, ownerName: String, onOwnerClick: () -> Unit,
    onPlay: () -> Unit, onShuffle: () -> Unit, onQueue: () -> Unit, onFollow: () -> Unit,
    playing: Boolean, following: Boolean, playLoading: Boolean, shuffleLoading: Boolean,
    queueLoading: Boolean, followLoading: Boolean, guest: Boolean, showFollow: Boolean, catalogAccent: Color?, onArtworkLoaded: (Image) -> Unit,
) {
    val accent = AppTheme.colors.primary
    val playFill = lerp(accent, Color.White, .62f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
            org.spotube.spotube.core.ui.component.cards.MediaArtwork(
                imageURL.takeIf { it.isNotBlank() }, title,
                Modifier.size(218.dp), shape = RoundedCornerShape(7.dp), placeholderIcon = Iconsax.IconsaxMusic,
                artwork = if (imageURL.isBlank()) null else {
                    {
                        LargePaletteArtwork(imageURL, title, Modifier.fillMaxSize(), targetPx = 768,
                            onImage = onArtworkLoaded)
                    }
                }
            )
        }
        Text(title, style = AppTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(ownerName, Modifier.clickable(onClick = onOwnerClick),
            color = AppTheme.colors.onSurfaceVariant, style = AppTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (description.isNotBlank()) Text(description, color = AppTheme.colors.onSurfaceVariant,
            style = AppTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showFollow) MillenniumIconButton(onClick = onFollow, loading = followLoading, style = MillenniumIconButtonStyle.Quiet) {
                AppIcon(if (following) Iconsax.IconsaxHeart2 else Iconsax.IconsaxHeart,
                    stringResource(if (following) Res.string.collection_details_unfollow else Res.string.collection_details_follow),
                    tint = catalogAccent ?: if (following) accent else AppTheme.colors.onSurfaceVariant)
            }
            if (!guest) {
                MillenniumIconButton(onClick = onQueue, modifier = Modifier.catalogAddFill(catalogAccent),
                    loading = queueLoading, style = MillenniumIconButtonStyle.Quiet) {
                    AppIcon(Iconsax.IconsaxAdd, stringResource(Res.string.ryo_add_queue),
                        tint = catalogAccent?.catalogButtonForeground ?: AppTheme.colors.onSurface)
                }
                Spacer(Modifier.weight(1f))
                MillenniumIconButton(onClick = onShuffle, loading = shuffleLoading, style = MillenniumIconButtonStyle.Quiet) {
                    AppIcon(Iconsax.IconsaxShuffle, stringResource(Res.string.ryo_shuffle))
                }
                RoundPlaybackButton(playing, onPlay, diameter = 54.dp, fill = playFill, loading = playLoading)
            }
        }
    }
}
