package org.spotube.spotube.modules.search

import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.downloads.DownloadItem
import org.spotube.spotube.modules.library.downloadFileIdentity
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import org.spotube.spotube.modules.downloads.DownloadStatus
import org.spotube.spotube.modules.downloads.readableDownload
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaTrack

private val separators = Regex("[^\\p{L}\\p{N}]+")

private fun searchWords(value: String) =
    value.lowercase().replace('ё', 'е').split(separators).filter { it.isNotBlank() }

internal fun findOfflineTracks(query: String, library: List<LocalMediaTrack>, downloads: List<DownloadItem>): List<QueueEntry.LocalTrack> {
    val terms = searchWords(query)
    if (terms.isEmpty()) return emptyList()
    fun matches(title: String, artists: String, album: String?) =
        searchWords("$title $artists ${album.orEmpty()}").joinToString(" ").let { words -> terms.all { it in words } }
    val knownPaths = hashSetOf<String>()
    val rows = library.asSequence().filter { matches(it.name, it.artists.joinToString(" "), it.album) }
        .mapNotNull { track ->
            val location = (sequenceOf(track.path) + track.referencePaths.asSequence())
                .distinct().firstOrNull { readableDownload(it) == true } ?: return@mapNotNull null
            if (downloadFileIdentity(location) in knownPaths) return@mapNotNull null
            knownPaths += track.referencePaths.map(::downloadFileIdentity)
            QueueEntry.LocalTrack(track.name, track.artists.filter(::isUsableArtistCredit), track.durationMs, track.album, track.coverBytes, location)
        }
    val fresh = downloads.asSequence().filter { it.status == DownloadStatus.Completed &&
        !it.localPath.isNullOrBlank() && downloadFileIdentity(it.localPath) !in knownPaths && matches(it.title, it.artists, it.album) && readableDownload(it.localPath) == true }
        .map { QueueEntry.LocalTrack(it.title, listOf(it.artists).filter(::isUsableArtistCredit), it.durationMs, it.album, url = it.localPath.orEmpty()) }
    return (rows + fresh).distinctBy { downloadFileIdentity(it.url) }.take(60).toList()
}
