package org.spotube.spotube.modules.library

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumListTile
import org.spotube.spotube.core.ui.component.AdaptiveDialogBottomSheet
import org.spotube.spotube.modules.downloads.DownloadManager
import org.spotube.spotube.modules.downloads.isMissingFile
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaLibraryCoordinator
import spotube.composeapp.generated.resources.*

/** Evidence only: files/favorites are never changed from this review. */
@Composable
internal fun LibraryReviewDialog(
    coordinator: LocalMediaLibraryCoordinator,
    downloads: DownloadManager,
    savedIds: Set<String>,
    close: () -> Unit,
) {
    val cached by coordinator.suspiciousPlaybackCacheTracks.collectAsStateWithLifecycle()
    val downloadItems by downloads.downloadsFlow.collectAsStateWithLifecycle()
    val missing = remember(downloadItems, savedIds) {
        downloadItems.filter { it.trackId in savedIds && it.isMissingFile() }.distinctBy { it.trackId }
    }
    val title = stringResource(Res.string.ryo_library_review_tracks)
    AdaptiveDialogBottomSheet(
        onDismiss = close,
        title = { Text(title) },
        dialogTitle = title,
        actions = { MillenniumButton(onClick = close) { Text(stringResource(Res.string.common_close_dialog)) } },
    ) {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            if (cached.isEmpty() && missing.isEmpty()) {
                item { Text(stringResource(Res.string.ryo_library_review_cache_empty)) }
            }
            if (cached.isNotEmpty()) item { Text(stringResource(Res.string.ryo_library_review_cache_info)) }
            items(cached, key = { "cache:${it.path}" }) { track ->
                MillenniumListTile(
                    title = { Text(track.name) },
                    subtitle = { Text(stringResource(Res.string.ryo_library_review_cache_track)) },
                )
            }
            if (missing.isNotEmpty()) item { Text(stringResource(Res.string.ryo_library_review_favorite_info)) }
            items(missing, key = { "favorite:${it.id}" }) { track ->
                MillenniumListTile(
                    title = { Text(track.title) },
                    subtitle = { Text(stringResource(Res.string.ryo_library_review_favorite_track)) },
                )
            }
        }
    }
}
