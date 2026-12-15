package org.spotube.spotube.modules.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import okio.Path.Companion.toPath
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.downloads.DownloadManager
import org.spotube.spotube.modules.downloads.DownloadStatus
import org.spotube.spotube.modules.downloads.isMissingFile
import org.spotube.spotube.modules.downloads.restoredTrack
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.modules.downloads.downloadAddedAt
import org.spotube.spotube.modules.library.local.LocalMediaCollectionsRepository

internal data class OfflineLibraryRows(
    val entries: List<QueueEntry.LocalTrack> = emptyList(),
    val trackIds: Set<String> = emptySet(),
    val sourceIds: Map<String, String> = emptyMap(),
    val addedAtByPath: Map<String, Long> = emptyMap(),
    val downloadCatalogById: Map<String, MetadataTrack> = emptyMap(),
)

/** Hold on to the last result across tabs; never prepare the music list during first layout. */
internal class LibraryTracksIndex(
    index: LocalMediaCollectionsRepository, downloads: DownloadManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val downloadRecords = downloads.downloadsFlow.map { items ->
        items.filter { it.status == DownloadStatus.Completed || it.isMissingFile() }
    }.distinctUntilChanged()
    val offline = combine(index.tracks, downloadRecords) { local, records ->
        val complete = records.filter { it.status == DownloadStatus.Completed }
        val allPaths = local.flatMapTo(hashSetOf()) { file -> file.referencePaths.map(::downloadFileIdentity) }
        val idsByPath = complete.mapNotNull { item ->
            val path = item.localPath ?: return@mapNotNull null
            val id = item.trackId ?: return@mapNotNull null
            downloadFileIdentity(path) to id
        }.toMap()
        val sourceIds = buildMap {
            complete.forEach { item ->
                val path = item.localPath
                val id = item.trackId
                if (path != null && id != null) put(path, id)
            }
            local.forEach { file ->
                file.referencePaths.firstNotNullOfOrNull { idsByPath[downloadFileIdentity(it)] }?.let { id ->
                    file.referencePaths.forEach { put(it, id) }
                }
            }
        }
        val disk = local.map { QueueEntry.LocalTrack(it.name, it.artists.filter(::isUsableArtistCredit), it.durationMs, it.album, it.coverBytes, it.path) }
        val justDownloaded = complete.mapNotNull { item ->
            val path = item.localPath?.takeIf { it.isNotBlank() && downloadFileIdentity(it) !in allPaths } ?: return@mapNotNull null
            QueueEntry.LocalTrack(item.title, listOf(item.artists).filter(::isUsableArtistCredit), item.durationMs, item.album, url = path)
        }
        val downloadDates = complete.mapNotNull { item ->
            val path = item.localPath ?: return@mapNotNull null
            val epoch = downloadAddedAt(item.id) ?: return@mapNotNull null
            downloadFileIdentity(path) to epoch
        }.toMap()
        val addedAt = buildMap {
            putAll(downloadDates)
            for (file in local) {
                val download = file.referencePaths.firstNotNullOfOrNull { downloadDates[downloadFileIdentity(it)] }
                put(file.path, download ?: file.addedAtEpochMs)
            }
        }
        OfflineLibraryRows(
            (disk + justDownloaded).distinctBy { it.url }.sortedByDescending { addedAt[it.url] ?: 0L },
            complete.mapNotNull { it.trackId }.toSet(), sourceIds, addedAt,
            records.mapNotNull { it.track ?: it.restoredTrack() }.associateBy { it.id },
        )
    }.stateIn(scope, SharingStarted.Eagerly, OfflineLibraryRows())

}

private val mediaStoreDownloadUri = Regex("""^content://media/([^/]+)/(?:audio/media|downloads)/(\d+)$""")
internal fun downloadFileIdentity(path: String): String {
    val media = mediaStoreDownloadUri.matchEntire(path)
    if (media != null) return "mediastore:" + media.groupValues[1] + ":" + media.groupValues[2]
    if (path.startsWith("content:")) return path
    return path.toPath(normalize = true).toString()
}
