package org.spotube.spotube.modules.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import org.spotube.spotube.core.paths.Paths
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import org.spotube.spotube.modules.saved_tracks.favoriteKey
import org.spotube.spotube.modules.downloads.readableDownload
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import okio.Path.Companion.toPath
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.downloads.DownloadManager
import org.spotube.spotube.modules.downloads.DownloadStatus
import org.spotube.spotube.modules.downloads.downloadAddedAt
import org.spotube.spotube.modules.library.local.LocalMediaCollectionsRepository

internal data class OfflineLibraryRows(
    val entries: List<QueueEntry.LocalTrack> = emptyList(),
    val trackIds: Set<String> = emptySet(),
    val sourceIds: Map<String, String> = emptyMap(),
    val addedAtByPath: Map<String, Long> = emptyMap(),
)

/** Hold on to the last result across tabs; never prepare the music list during first layout. */
internal class LibraryTracksIndex(
    index: LocalMediaCollectionsRepository, downloads: DownloadManager,
    favorites: SavedTracksRepository, paths: Paths,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val completed = downloads.downloadsFlow.map { items ->
        items.filter { it.status == DownloadStatus.Completed }
    }.distinctUntilChanged()
    private val ownFolders = listOf(paths.getUserDownloadsDirPath(),
        paths.getApplicationDataDirPath() + "/downloads", paths.getApplicationCacheDirPath() + "/downloads")
    val offline = combine(index.tracks, completed) { local, complete ->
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
        )
    }.stateIn(scope, SharingStarted.Eagerly, OfflineLibraryRows())

    init {
        if (getPlatform().type == PlatformType.Android) scope.launch {
            combine(index.tracks, offline) { local, rows ->
                local.mapNotNull { track ->
                    val id = rows.sourceIds[track.path]
                    if (id == null && track.referencePaths.none { isLegacyDownloadPath(it, ownFolders) }) null
                    else Triple(track.path, id, track.addedAtEpochMs)
                }
            }.distinctUntilChanged().collect { candidates ->
                val recovered = withContext(Dispatchers.IO) {
                    candidates.mapNotNull { (path, id, date) ->
                        if (readableDownload(path) != true) return@mapNotNull null
                        val key = id ?: QueueEntry.LocalTrack("", emptyList(), 0L, null, url = path).favoriteKey()
                        key?.let { it to date }
                    }.toMap()
                }
                favorites.saveDownloadedFavorites(recovered)
            }
        }
    }

}

private val mediaStoreDownloadUri = Regex("""^content://media/([^/]+)/(?:audio/media|downloads)/(\d+)$""")
internal fun downloadFileIdentity(path: String): String {
    val media = mediaStoreDownloadUri.matchEntire(path)
    if (media != null) return "mediastore:" + media.groupValues[1] + ":" + media.groupValues[2]
    if (path.startsWith("content:")) return path
    return path.toPath(normalize = true).toString()
}

internal fun isLegacyDownloadPath(path: String, ownedFolders: List<String>): Boolean {
    if (!path.startsWith("/")) return false
    val normalized = downloadFileIdentity(path)
    return ownedFolders.any { root ->
        root.startsWith("/") && normalized.startsWith(downloadFileIdentity(root).trimEnd('/') + "/")
    }
}

private val trackFilterWords = Regex("\\s+")

internal fun filterLibraryTracks(
    offline: OfflineLibraryRows, favorites: List<MetadataTrack>, provider: List<MetadataTrack>, query: String,
    favoriteAddedAt: Map<String, Long> = emptyMap(),
): List<QueueEntry> {
    val terms = query.trim().split(trackFilterWords).filter(String::isNotEmpty)
    fun matches(text: String) = terms.all { text.contains(it, ignoreCase = true) }
    val locals = if (terms.isEmpty()) offline.entries else offline.entries.filter {
        matches("${it.name} ${it.artists.joinToString()} ${it.album.orEmpty()}")
    }
    val online = (favorites.asReversed().asSequence() + provider.asSequence()).distinctBy { it.id }.filter {
        it.id !in offline.trackIds && (terms.isEmpty() ||
            matches("${it.title} ${it.artists.joinToString { artist -> artist.name }} ${it.album?.title.orEmpty()}"))
    }.map { QueueEntry.StreamingTrack(it, "") }.toList()
    val favoriteIds = favorites.mapTo(hashSetOf()) { it.id }
    val logicalRows = online + locals
    return logicalRows.sortedWith(compareByDescending<QueueEntry> { row ->
        when (row) {
            is QueueEntry.StreamingTrack -> favoriteAddedAt[row.track.id] ?: 0L
            is QueueEntry.LocalTrack -> offline.sourceIds[row.url]?.let { favoriteAddedAt[it] }
                ?: offline.addedAtByPath[row.url] ?: 0L
        }
    }.thenByDescending { row ->
        when (row) {
            is QueueEntry.StreamingTrack -> row.track.id in favoriteIds
            is QueueEntry.LocalTrack -> offline.sourceIds[row.url] in favoriteIds
        }
    })
}
