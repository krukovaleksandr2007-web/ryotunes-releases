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

package org.spotube.spotube.modules.downloads

import org.spotube.spotube.core.network.HttpClientFactory
import org.spotube.spotube.core.db.Database
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import co.touchlab.kermit.Logger
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.spotube.core.paths.Paths
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaLibraryCoordinator
import org.spotube.spotube.modules.library.local_tracks.media.LocalTrackTags
import org.spotube.spotube.modules.library.local_tracks.media.saveDownloadedTrackTags
import io.github.vinceglb.filekit.PlatformFile
import org.spotube.spotube.core.server.StreamInfo
import org.spotube.spotube.core.server.StreamRequest
import org.spotube.spotube.core.server.StreamingUrlRepository
import org.spotube.spotube.core.server.urlSummary
import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import org.spotube.spotube.modules.settings.SettingsRepository
import org.spotube.spotube.modules.settings.DownloadFolderLocation
import org.spotube.spotube.modules.settings.downloadFolderPath
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.headers
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import org.spotube.spotube.core.ui.component.MusicFailure
import org.spotube.spotube.core.ui.component.musicFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.readByteArray
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import org.spotube.spotube.core.ui.component.trackArtworkUrl
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.*

data class DownloadItem(
    val id: String,
    val title: String,
    val artists: String,
    val album: String?,
    val status: DownloadStatus = DownloadStatus.Queued,
    val progress: Float = 0f,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val errorMessage: String? = null,
    val track: MetadataTrack? = null,
    val localPath: String? = null,
    val trackId: String? = track?.id,
    val durationMs: Long = track?.durationMs ?: 0L)

sealed interface DownloadStatus {
    data object Queued : DownloadStatus
    data object Downloading : DownloadStatus
    data object Completed : DownloadStatus
    data class Failed(val error: String) : DownloadStatus
    data object Cancelled : DownloadStatus
}

internal fun DownloadStatus.sortOrder(): Int = when (this) {
    DownloadStatus.Downloading -> 0
    DownloadStatus.Queued -> 1
    is DownloadStatus.Failed -> 2
    DownloadStatus.Cancelled -> 3
    DownloadStatus.Completed -> 4
}

internal val DownloadItemComparator: Comparator<DownloadItem> =
    compareBy<DownloadItem>(
        { it.status.sortOrder() },
        { it.title.lowercase() },
        { it.artists.lowercase() },
        { it.id }
    )

class DownloadManager(
    private val settingsRepository: SettingsRepository,
    private val paths: Paths,
    private val streamingUrlRepository: StreamingUrlRepository,
    private val httpClientFactory: HttpClientFactory,
    private val localMediaLibraryCoordinator: LocalMediaLibraryCoordinator,
    private val database: Database,
    private val favorites: SavedTracksRepository,
) {
    companion object {
        const val MAX_CONCURRENT_DOWNLOADS = 4
        private const val SEGMENT_COUNT = 4
        private const val AVAILABILITY_CHECK_MS = 15_000L
        private val SAVED_DOWNLOADS_KEY = stringPreferencesKey("ryotunes_saved_downloads_v1")
        private const val MAX_PERSISTED_DOWNLOADS = 500
        private const val CHUNK_SIZE = 64 * 1024
    }

    @OptIn(ExperimentalAtomicApi::class)
    private val enqueueSequence = AtomicLong(0L)

    private val logger = Logger.withTag("DownloadManager")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fileSystem = FileSystem.SYSTEM
    private val queueMutex = Mutex()

    private val httpClient = httpClientFactory.create {
        install(HttpTimeout) {
            requestTimeoutMillis = 300_000
            connectTimeoutMillis = 30_000
        }
        expectSuccess = false
    }

    private val downloadsMap = MutableStateFlow<Map<String, DownloadItem>>(emptyMap())

    val downloadsFlow: StateFlow<List<DownloadItem>> = downloadsMap
        .map { map -> map.values.toList() }
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Where downloads are saved right now, including private app storage when selected. */
    val downloadFolder: StateFlow<String> = settingsRepository.userSettings
        .map { it.downloadFolderPath(paths) }
        .stateIn(scope, SharingStarted.Eagerly, paths.getUserDownloadsDirPath())

    private val activeJobs = mutableMapOf<String, Job>()

    init {
        scope.launch(Dispatchers.IO) {
            val stored = try {
                val raw = database.localMediaDataStore.data.first()[SAVED_DOWNLOADS_KEY]
                raw?.let { Json.decodeFromString<List<SavedDownloadRecord>>(it) }.orEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            val restored = stored.map { it to readableDownload(it.localPath) }
            val missingMessage = getString(Res.string.downloads_error_file_missing)
            downloadsMap.update { current ->
                restored.map { (record, exists) -> record.toItem(exists, missingMessage) }
                    .associateBy { it.id } + current
            }
            val confirmed = restored.mapNotNull { (record, exists) ->
                if (exists == true) record.trackId to (downloadAddedAt(record.id) ?: 0L) else null
            }.toMap()
            addDownloadFavorites(confirmed)
            downloadsMap.map { map ->
                map.values.asSequence().mapNotNull { SavedDownloadRecord.fromItem(it) }
                    .toList().takeLast(MAX_PERSISTED_DOWNLOADS)
            }.distinctUntilChanged().collect { records ->
                try {
                    database.localMediaDataStore.edit { prefs ->
                        prefs[SAVED_DOWNLOADS_KEY] = Json.encodeToString(records)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    logger.w(failure) { "Could not persist completed download records" }
                }
            }
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    fun enqueue(track: MetadataTrack) {
        val existing = findTrackDownload(downloadsMap.value.values, track.id)
        if (existing?.status == DownloadStatus.Completed) {
            scope.launch {
                if (!verifyCompletedDownload(existing.id)) enqueueNew(track)
            }
        } else {
            enqueueNew(track)
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private fun enqueueNew(track: MetadataTrack) {
        val timestamp = Clock.System.now().toEpochMilliseconds()
        val seq = enqueueSequence.addAndFetch(1L)
        val id = "${track.id}_${timestamp}_$seq"
        val artistNames = track.artists.joinToString(", ") { it.name }

        val item = DownloadItem(
            id = id,
            title = track.title,
            artists = artistNames,
            album = track.album?.title,
            track = track)

        val before = downloadsMap.getAndUpdate { map ->
            if (findTrackDownload(map.values, track.id)?.status in reservedDownloadStates) map
            // A new attempt replaces the "file not found" row of the same track instead of doubling it.
            else map.filterValues { !(it.trackId == track.id && it.isMissingFile()) } + (id to item)
        }
        if (findTrackDownload(before.values, track.id)?.status in reservedDownloadStates) return
        val settings = settingsRepository.userSettings.value
        logger.i {
            "[Download $id] enqueued '${track.title}' by $artistNames (track=${track.id}) " +
                "downloadPrefs=${settings.downloadMusicFormat.codec}/${settings.downloadMusicFormat.container} " +
                "${settings.downloadMusicQuality} streamingPrefs=${settings.streamingMusicFormat.codec}/" +
                "${settings.streamingMusicFormat.container} ${settings.streamingMusicQuality} folder=${downloadFolder.value}"
        }
        scope.launch { processQueue() }
    }

    fun cancel(id: String) {
        scope.launch {
            val job = queueMutex.withLock { activeJobs[id] }
            job?.cancel()
            job?.join()
            downloadsMap.update { map ->
                map[id]?.let { item ->
                    map + (id to item.copy(status = DownloadStatus.Cancelled))
                } ?: map
            }
            cleanupTempFiles(id)
            processQueue()
        }
    }

    fun retry(id: String) {
        val item = downloadsMap.value[id] ?: return
        if (item.status !is DownloadStatus.Failed && item.status != DownloadStatus.Cancelled) return

        downloadsMap.update { map ->
            map + (id to item.copy(
                status = DownloadStatus.Queued,
                progress = 0f,
                downloadedBytes = 0L,
                errorMessage = null))
        }
        scope.launch { processQueue() }
    }

    fun remove(id: String) {
        cancel(id)
        downloadsMap.update { it - id }
    }

    fun clearCompleted() {
        downloadsMap.update { map ->
            map.filter { it.value.status != DownloadStatus.Completed && !it.value.isMissingFile() }
        }
    }

    /** Checks only completed downloads while the app UI is in the foreground. */
    suspend fun watchSavedFiles() {
        downloadsMap
            .map { items -> items.values.any { it.status == DownloadStatus.Completed } }
            .distinctUntilChanged()
            .collectLatest { anyCompleted ->
                if (!anyCompleted) return@collectLatest
                while (true) {
                    removeMissingDownloads(downloadsMap.value.values)
                    delay(AVAILABILITY_CHECK_MS)
                }
            }
    }

    /** Re-check before telling the user a file is already downloaded. */
    suspend fun verifyCompletedDownload(id: String): Boolean {
        val item = downloadsMap.value[id] ?: return false
        if (item.status != DownloadStatus.Completed) return false
        removeMissingDownloads(listOf(item))
        return downloadsMap.value[id]?.status == DownloadStatus.Completed
    }

    /**
     * A readable local file for a completed download of [trackId], or null. Used before streaming, so a
     * downloaded track plays without network from any list or queue. The file check runs on the IO
     * dispatcher, only for tracks that have a completed download; a file that is gone is marked as
     * missing right here and the caller falls back to streaming.
     */
    suspend fun readableLocalFile(trackId: String): String? {
        val item = downloadsMap.value.values.firstOrNull {
            it.trackId == trackId && it.status == DownloadStatus.Completed
        } ?: return null
        val path = item.localPath?.takeIf { it.isNotBlank() } ?: return null
        return when (withContext(Dispatchers.IO) { readableDownload(path) }) {
            true -> path
            false -> { markMissingDownloads(listOf(item)); null }
            null -> null // unknown (provider unavailable) is not proof of deletion
        }
    }

    private suspend fun removeMissingDownloads(snapshot: Collection<DownloadItem>) {
        val missing = withContext(Dispatchers.IO) {
            snapshot.filter { item ->
                item.status == DownloadStatus.Completed &&
                    (item.localPath.isNullOrBlank() || readableDownload(item.localPath) == false)
            }
        }
        markMissingDownloads(missing)
    }

    private suspend fun markMissingDownloads(missing: Collection<DownloadItem>) {
        if (missing.isEmpty()) return
        // Keep the retry row without altering likes or the library record.
        val message = getString(Res.string.downloads_error_file_missing)
        val before = downloadsMap.getAndUpdate { markMissingCompletedEntries(it, missing, message) }
        if (missing.any { before[it.id] == it }) {
            localMediaLibraryCoordinator.scheduleRefresh(reason = "filesystem_change")
        }
    }

    private suspend fun processQueue() {
        queueMutex.withLock {
            while (true) {
                val activeCount = activeJobs.values.count { it.isActive }
                if (activeCount >= MAX_CONCURRENT_DOWNLOADS) break

                val nextItem =
                    downloadsMap.value.values.firstOrNull { it.status == DownloadStatus.Queued && it.id !in activeJobs }
                        ?: break

                val id = nextItem.id
                downloadsMap.update { map ->
                    map + (id to nextItem.copy(status = DownloadStatus.Downloading))
                }

                val job = scope.launch { executeDownload(nextItem) }
                activeJobs[id] = job
            }
        }
    }

    private suspend fun executeDownload(item: DownloadItem) {
        try {
            val track = item.track ?: run {
                logger.e { "Download item has no track metadata" }
                val noMetadataMessage = getString(Res.string.downloads_error_no_metadata)
                downloadsMap.update { map ->
                    map[item.id]?.let {
                        map + (item.id to it.copy(
                            status = DownloadStatus.Failed(noMetadataMessage),
                            errorMessage = noMetadataMessage))
                    } ?: map
                }
                return
            }

            logger.i { "[Download ${item.id}] resolving stream for '${track.title}'" }
            val settings = settingsRepository.userSettings.value
            val request = StreamRequest(
                format = settings.downloadMusicFormat,
                quality = settings.downloadMusicQuality,
                // Avoid saving an HLS or DASH manifest in place of sound.
                progressiveOnly = true,
            )
            var info = streamingUrlRepository.resolveStreamInfo(track, request = request)
                ?: throw DownloadException(getString(Res.string.downloads_error_stream_unresolved))
            logResolvedStream(item, info)

            val targetFolder = settings.downloadFolderPath(paths)
            val tempDir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "spotube_downloads".toPath()
            fileSystem.createDirectories(tempDir)
            var stagedPath = tempDir / "${item.id}_staged.${fileExtension(info)}".toPath()
            try {
                fetchAudioFile(info.url, stagedPath, item, tempDir, allowRanges = true)
            } catch (failure: DownloadException) {
                if (!shouldRefreshDownloadUrl(failure.httpStatus)) throw failure
                // The same authorized stream can get a fresh, short-lived URL.
                // Retry at most once, without ranges; no retry loop against a denial.
                val fresh = streamingUrlRepository.resolveStreamInfo(track, forceRefresh = true, request = request)
                    ?: throw failure
                if (fresh.url == info.url) throw failure
                cleanupTempFiles(item.id)
                resetProgress(item.id)
                info = fresh
                stagedPath = tempDir / "${item.id}_staged.${fileExtension(info)}".toPath()
                fetchAudioFile(info.url, stagedPath, item, tempDir, allowRanges = false)
            }
            val extension = fileExtension(info)
            val filename = buildFilename(item, info)
            val writtenBytes = fileSystem.metadataOrNull(stagedPath)?.size ?: 0L
            if (writtenBytes <= 0L) throw DownloadException(getString(Res.string.downloads_error_range_ignored))

            // Write native metadata & cover art onto the local staged file BEFORE copying to the
            // destination so SAF content:// folders on Android also receive embedded tags (#3238, #3243).
            applyMetadata(item, stagedPath.name, tempDir)

            val savedLocation = saveDownloadFile(
                sourceFile = stagedPath,
                targetFolder = targetFolder,
                filename = filename,
                mimeType = mimeTypeForExtension(extension)
            )
            // If native tagging fell back to a sidecar on a regular filesystem destination, move it too.
            val stagedSidecar = tempDir / ".${stagedPath.name}.spotube-tags.json".toPath()
            if (fileSystem.exists(stagedSidecar)) {
                if (!targetFolder.startsWith("content:")) {
                    runCatching {
                        val targetDir = targetFolder.toPath()
                        fileSystem.copy(stagedSidecar, targetDir / ".$filename.spotube-tags.json".toPath())
                    }
                }
                runCatching { fileSystem.delete(stagedSidecar) }
            }
            runCatching { fileSystem.delete(stagedPath) }

            // Publish public/custom downloads to Android's media library. App-private downloads
            // are indexed by Spotube's own local media scanner and should stay out of public media.
            val appPrivateDownload = settings.overloadedDownloadFolder.isNullOrBlank() &&
                (settings.downloadFolderLocation == DownloadFolderLocation.APP_DATA ||
                    settings.downloadFolderLocation == DownloadFolderLocation.APP_CACHE)
            if (appPrivateDownload || savedLocation.startsWith("content:")) {
                localMediaLibraryCoordinator.scheduleRefresh(reason = "download_completed")
            } else {
                addToMediaLibrary(savedLocation)
            }
            logger.i { "[Download ${item.id}] completed '${item.title}' -> $savedLocation" }

            withContext(NonCancellable) {
                downloadsMap.update { map ->
                    map[item.id]?.let {
                        map + (item.id to it.copy(status = DownloadStatus.Completed, progress = 1f, localPath = savedLocation))
                    } ?: map
                }
                item.trackId?.let { id ->
                    addDownloadFavorites(mapOf(id to (downloadAddedAt(item.id) ?: 0L)), item.track)
                }
            }
        } catch (e: CancellationException) {
            logger.i { "[Download ${item.id}] cancelled" }
            downloadsMap.update { map ->
                map[item.id]?.let {
                    map + (item.id to it.copy(status = DownloadStatus.Cancelled))
                } ?: map
            }
            throw e
        } catch (e: Exception) {
            logger.e { "[Download ${item.id}] failed: ${e::class.simpleName}; HTTP ${(e as? DownloadException)?.httpStatus ?: "-"}" }
            val failureMessage = (e as? DownloadException)?.message ?: getString(
                musicFailure(e, MusicFailure.Playback).let { cause ->
                    if (cause == MusicFailure.Playback) Res.string.ryo_download_failed_safe else cause.text
                },
            )
            downloadsMap.update { map ->
                map[item.id]?.let {
                    map + (item.id to it.copy(
                        status = DownloadStatus.Failed(failureMessage),
                        errorMessage = failureMessage))
                } ?: map
            }
        } finally {
            withContext(NonCancellable) {
                cleanupTempFiles(item.id)
                queueMutex.withLock { activeJobs.remove(item.id) }
                processQueue()
            }
        }
    }

    private suspend fun addDownloadFavorites(
        addedAt: Map<String, Long>,
        track: MetadataTrack? = null,
    ) {
        try {
            favorites.saveDownloadedFavorites(addedAt, track)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            logger.w { "Could not mark verified downloads as favorites; will retry on next launch" }
        }
    }

    private fun resetProgress(id: String) {
        downloadsMap.update { map ->
            val item = map[id] ?: return@update map
            map + (id to item.copy(progress = 0f, downloadedBytes = 0L, totalBytes = 0L))
        }
    }

    private suspend fun fetchAudioFile(
        url: String, output: Path, item: DownloadItem, tempDir: Path, allowRanges: Boolean,
    ) {
        val (size, ranges) = if (allowRanges) probeUrl(item.id, url) else 0L to false
        if (size >= SEGMENT_COUNT && ranges) {
            try {
                executeMultiSegmentDownload(url, output, item, tempDir, size)
                if (fileSystem.metadataOrNull(output)?.size != size) {
                    throw DownloadException(getString(Res.string.downloads_error_range_ignored), rangeRejected = true)
                }
                return
            } catch (failure: DownloadException) {
                if (!failure.rangeRejected && !shouldUseSingleDownload(failure.httpStatus)) throw failure
                logger.i { "[Download ${item.id}] ranged transfer rejected; using a single connection" }
                cleanupTempFiles(item.id)
                resetProgress(item.id)
            }
        }
        executeSingleConnectionDownload(url, output, item)
    }

    private suspend fun executeMultiSegmentDownload(
        url: String,
        outputPath: Path,
        item: DownloadItem,
        tempDir: Path,
        totalSize: Long) {
        val segmentSize = totalSize / SEGMENT_COUNT
        val segments = (0 until SEGMENT_COUNT).map { i ->
            val start = i * segmentSize
            val end = if (i == SEGMENT_COUNT - 1) totalSize - 1 else (i + 1) * segmentSize - 1
            Segment(index = i, start = start, end = end)
        }

        val segmentFiles = segments.map { segment ->
            tempDir / "${item.id}_seg${segment.index}.tmp"
        }

        coroutineScope {
            segments.mapIndexed { index, segment ->
                async {
                    downloadSegment(url, item, segment, segmentFiles[index], totalSize)
                }
            }.awaitAll()
        }

        fileSystem.sink(outputPath).buffer().use { sink ->
            for (segmentFile in segmentFiles) {
                fileSystem.source(segmentFile).buffer().use { source ->
                    sink.writeAll(source)
                }
            }
        }

        segmentFiles.forEach { fileSystem.delete(it) }
    }

    private suspend fun downloadSegment(
        url: String,
        item: DownloadItem,
        segment: Segment,
        outputPath: Path,
        totalSize: Long) {
        httpClient.prepareGet(url) {
            headers {
                append(HttpHeaders.Range, "bytes=${segment.start}-${segment.end}")
            }
        }.execute { response ->
            logger.d {
                "[Download ${item.id}] segment ${segment.index} bytes=${segment.start}-${segment.end} -> " +
                    "HTTP ${response.status.value} type=${response.headers[HttpHeaders.ContentType]} " +
                    "range=${response.headers[HttpHeaders.ContentRange]}"
            }
            // expectSuccess = false, so without these checks an error page, or the whole file once per
            // segment (a 200 to a range request), would be written into the "audio" file.
            if (!response.status.isSuccess()) {
                logger.w { "[Download ${item.id}] segment ${segment.index} got HTTP ${response.status}; failing download" }
                throw DownloadException(getString(Res.string.downloads_error_http, response.status.value), response.status.value)
            }
            if (response.status != HttpStatusCode.PartialContent) {
                logger.w { "[Download ${item.id}] segment ${segment.index} got ${response.status} instead of 206; range ignored" }
                throw DownloadException(getString(Res.string.downloads_error_range_ignored), rangeRejected = true)
            }
            rejectVideo(item.id, response.headers[HttpHeaders.ContentType])
            val range = response.headers[HttpHeaders.ContentRange]
            if (!validDownloadRange(range, segment.start, segment.end, totalSize)) {
                throw DownloadException(getString(Res.string.downloads_error_range_ignored), rangeRejected = true)
            }
            streamChannelToFile(response.bodyAsChannel(), outputPath, item.id, totalSize)
            if (fileSystem.metadataOrNull(outputPath)?.size != segment.end - segment.start + 1) {
                throw DownloadException(getString(Res.string.downloads_error_range_ignored), rangeRejected = true)
            }
        }
    }

    private suspend fun executeSingleConnectionDownload(
        url: String,
        outputPath: Path,
        item: DownloadItem) {
        httpClient.prepareGet(url).execute { response ->
            val totalSize = response.contentLength() ?: 0L
            logger.i {
                "[Download ${item.id}] GET -> HTTP ${response.status.value} " +
                    "type=${response.headers[HttpHeaders.ContentType]} length=$totalSize"
            }
            if (!response.status.isSuccess()) {
                logger.w { "[Download ${item.id}] GET got HTTP ${response.status}; failing download" }
                throw DownloadException(getString(Res.string.downloads_error_http, response.status.value), response.status.value)
            }
            rejectVideo(item.id, response.headers[HttpHeaders.ContentType])
            if (response.status == HttpStatusCode.PartialContent &&
                (totalSize <= 0L || !validDownloadRange(response.headers[HttpHeaders.ContentRange], 0L, totalSize - 1L, totalSize))) {
                throw DownloadException(getString(Res.string.downloads_error_range_ignored))
            }
            streamChannelToFile(response.bodyAsChannel(), outputPath, item.id, totalSize)
            val received = fileSystem.metadataOrNull(outputPath)?.size ?: 0L
            if (received <= 0L || totalSize > 0L && received != totalSize) {
                throw DownloadException(getString(Res.string.downloads_error_range_ignored))
            }
        }
    }

    private suspend fun streamChannelToFile(
        channel: io.ktor.utils.io.ByteReadChannel,
        outputPath: Path,
        itemId: String,
        totalSize: Long
    ) {
        val buffer = ByteArray(CHUNK_SIZE)
        fileSystem.sink(outputPath).buffer().use { sink ->
            while (true) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                sink.write(buffer, 0, read)
                updateProgress(itemId, read.toLong(), totalSize)
            }
        }
    }

    private fun updateProgress(id: String, bytesJustRead: Long, totalSize: Long) {
        downloadsMap.update { map ->
            map[id]?.let { current ->
                val newDownloaded = current.downloadedBytes + bytesJustRead
                val progress = if (totalSize > 0) {
                    (newDownloaded.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f)
                } else 0f
                map + (id to current.copy(
                    progress = progress,
                    downloadedBytes = newDownloaded,
                    totalBytes = totalSize))
            } ?: map
        }
    }

    private suspend fun probeUrl(id: String, url: String): Pair<Long, Boolean> {
        return try {
            val response = httpClient.head(url)
            if (!response.status.isSuccess()) return 0L to false
            val contentLength = response.contentLength() ?: 0L
            val acceptRanges = response.headers[HttpHeaders.AcceptRanges]
            val supportsRanges = acceptRanges?.equals("bytes", ignoreCase = true) == true
            val contentType = response.headers[HttpHeaders.ContentType]
            logger.i {
                "[Download $id] HEAD -> HTTP ${response.status.value} type=$contentType " +
                    "length=$contentLength acceptRanges=$acceptRanges"
            }
            Pair(contentLength, supportsRanges)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logger.w { "[Download $id] HEAD request failed, falling back to single connection" }
            Pair(0L, false)
        }
    }

    /**
     * Some sources only offer muxed video (e.g. NewPipe falls back to video streams when a video
     * has no audio-only ones). Saving that as a "song" is worse than failing with a clear reason.
     */
    private suspend fun rejectVideo(id: String, contentType: String?) {
        if (contentType?.startsWith("text/", ignoreCase = true) == true ||
            contentType?.startsWith("application/json", ignoreCase = true) == true ||
            contentType?.contains("mpegurl", ignoreCase = true) == true) {
            throw DownloadException(getString(Res.string.downloads_error_stream_unresolved))
        }
        if (contentType?.startsWith("video/", ignoreCase = true) == true) {
            logger.w { "[Download $id] server says this is VIDEO ($contentType), not audio; failing download" }
            throw DownloadException(getString(Res.string.downloads_error_video_only))
        }
    }

    private fun logResolvedStream(item: DownloadItem, info: StreamInfo) {
        val settings = settingsRepository.userSettings.value
        val wanted = settings.downloadMusicFormat
        logger.i {
            "[Download ${item.id}] resolved stream codec=${info.codec} container=${info.container} " +
                "protocol=${info.protocol} ${urlSummary(info.url)}"
        }
        if (info.protocol != StreamProtocol.PROGRESSIVE) {
            logger.w {
                "[Download ${item.id}] stream is a ${info.protocol} MANIFEST; a plain GET saves the manifest, not audio"
            }
        }
        if (!info.codec.equals(wanted.codec, ignoreCase = true) || !info.container.equals(wanted.container, ignoreCase = true)) {
            logger.w {
                "[Download ${item.id}] FORMAT FALLBACK: download setting is ${wanted.codec}/${wanted.container} " +
                    "${settings.downloadMusicQuality}, but the closest downloadable stream offered is ${info.codec}/${info.container}"
            }
        }
    }

    private suspend fun applyMetadata(item: DownloadItem, filename: String, downloadDir: Path) {
        val filePath = downloadDir / filename.toPath()
        if (!fileSystem.exists(filePath)) {
            logger.w { "[Download ${item.id}] skipping metadata: $filePath does not exist" }
            return
        }
        logger.d { "[Download ${item.id}] writing metadata to $filePath" }

        val track = item.track ?: return

        val coverBytes = try {
            val coverUrl = track.trackArtworkUrl()
            if (coverUrl != null) {
                httpClient.prepareGet(coverUrl).execute { response ->
                    if (!response.status.isSuccess()) return@execute null
                    val maxCoverBytes = 8L * 1024 * 1024
                    val packet = response.bodyAsChannel().readRemaining(maxCoverBytes + 1)
                    try {
                        packet.readByteArray().takeIf { it.size <= maxCoverBytes }
                    } finally {
                        packet.close()
                    }
                }
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to download cover art for ${item.title}" }
            null
        }

        val releaseYear = track.album?.releaseDate?.let { raw ->
            Regex("""\b(\d{4})\b""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        try {
            saveDownloadedTrackTags(PlatformFile(downloadDir.toString()), PlatformFile(filePath.toString()),
                LocalTrackTags(item.title, track.artists.joinToString("; ") { it.name },
                    item.album.orEmpty(), track.durationMs, track.trackNumber, track.discNumber, coverBytes, releaseYear))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "[Download ${item.id}] failed to write audio metadata for ${item.title}" }
        }
    }

    private fun cleanupTempFiles(id: String) {
        try {
            val tempDir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "spotube_downloads".toPath()
            if (fileSystem.exists(tempDir)) {
                fileSystem.list(tempDir).forEach { file ->
                    if (file.name.startsWith(id)) {
                        fileSystem.delete(file)
                    }
                }
            }
        } catch (e: Exception) {
            logger.w(e) { "Failed to cleanup temp files for $id" }
        }
    }

    private fun buildFilename(downloadItem: DownloadItem, streamInfo: StreamInfo): String {
        val safeTitle = downloadItem.title.sanitizeFilename()
        val safeArtist = downloadItem.artists.sanitizeFilename()
        val extension = fileExtension(streamInfo)
        return "$safeArtist - $safeTitle.$extension"
    }

    /** AAC in an MP4 container is audio-only, so give it the audio extension players expect. */
    private fun fileExtension(info: StreamInfo): String =
        if (info.codec.equals("aac", ignoreCase = true) && info.container.equals("mp4", ignoreCase = true)) "m4a"
        else info.container

    private fun mimeTypeForExtension(extension: String): String = when (extension.lowercase()) {
        "m4a", "mp4" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "webm" -> "audio/webm"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "aac" -> "audio/aac"
        else -> "audio/*"
    }

    private fun String.sanitizeFilename(): String {
        return this.replace(Regex("[^a-zA-Z0-9.\\-_' ]"), "_").take(200)
    }

    private data class Segment(val index: Int, val start: Long, val end: Long)
}

/** A download failure whose [message] is already localized and safe to show the user. */
private class DownloadException(
    message: String, val httpStatus: Int? = null, val rangeRejected: Boolean = false,
) : Exception(message)

internal fun shouldUseSingleDownload(status: Int?): Boolean = status in setOf(400, 403, 416)
internal fun shouldRefreshDownloadUrl(status: Int?): Boolean = status in setOf(401, 403, 410)

private val contentRangePattern = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

internal fun validDownloadRange(value: String?, start: Long, end: Long, total: Long): Boolean {
    val range = value?.trim()?.let(contentRangePattern::matchEntire) ?: return false
    return range.groupValues[1].toLongOrNull() == start &&
        range.groupValues[2].toLongOrNull() == end && range.groupValues[3].toLongOrNull() == total
}


private val reservedDownloadStates = setOf(
    DownloadStatus.Completed, DownloadStatus.Downloading, DownloadStatus.Queued)

internal fun findTrackDownload(downloads: Collection<DownloadItem>, trackId: String): DownloadItem? {
    var completed: DownloadItem? = null
    var active: DownloadItem? = null
    var last: DownloadItem? = null
    downloads.forEach { item ->
        if (item.trackId == trackId) {
            last = item
            when (item.status) {
                DownloadStatus.Completed -> completed = item
                DownloadStatus.Downloading, DownloadStatus.Queued -> active = item
                else -> Unit
            }
        }
    }
    return completed ?: active ?: last
}

/** Unknown (e.g. unavailable provider) is not proof of deletion. */
internal fun readableDownload(location: String): Boolean? = try {
    savedDownloadFileExists(location)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal fun downloadAddedAt(id: String): Long? =
    id.substringBeforeLast('_').substringAfterLast('_').toLongOrNull()

/** Persist the identity and location only, without artwork or catalog responses. */
@Serializable
internal data class SavedDownloadRecord(
    val id: String,
    val trackId: String,
    val title: String,
    val artists: String,
    val album: String?,
    val durationMs: Long,
    val localPath: String,
    val missing: Boolean = false,
) {
    fun toItem(exists: Boolean? = null, message: String = ""): DownloadItem {
        val item = DownloadItem(
            id = id, title = title, artists = artists, album = album,
            status = DownloadStatus.Completed, progress = 1f, localPath = localPath,
            trackId = trackId, durationMs = durationMs,
        )
        return if (exists == false || exists == null && missing) item.asMissingFile(message) else item
    }

    companion object {
        fun fromItem(item: DownloadItem): SavedDownloadRecord? {
            if (item.status != DownloadStatus.Completed && !item.isMissingFile()) return null
            val trackId = item.trackId?.takeIf { it.isNotBlank() } ?: return null
            val path = item.localPath?.takeIf { it.isNotBlank() } ?: return null
            return SavedDownloadRecord(
                item.id, trackId, item.title, item.artists, item.album, item.durationMs, path, item.isMissingFile(),
            )
        }
    }
}

/** A completed download whose file disappeared; shown as a failed row with Retry, never as "downloaded". */
internal fun DownloadItem.isMissingFile(): Boolean = status is DownloadStatus.Failed && !localPath.isNullOrBlank()

/** Restored records keep no catalogue object; rebuild just enough of it so "Retry" can download again. */
private fun DownloadItem.restoredTrack(): MetadataTrack? {
    val id = trackId?.takeIf { it.isNotBlank() } ?: return null
    return MetadataTrack(
        id = id, title = title, durationMs = durationMs, trackNumber = null, discNumber = null,
        artists = artists.split(", ").filter { it.isNotBlank() }.map {
            MetadataArtist.Basic(id = "", name = it, thumbnails = emptyList(), externalUri = null)
        },
        album = null, thumbnails = null, explicit = null, popularity = null, isrcCode = null, externalUri = null,
    )
}

/**
 * Completed entries whose file is gone become failed rows ([isMissingFile]) instead of vanishing or staying
 * "downloaded". Same guard as [removeMissingCompletedEntries]: an entry retried or replaced meanwhile is kept.
 */
internal fun markMissingCompletedEntries(
    current: Map<String, DownloadItem>,
    missing: Collection<DownloadItem>,
    message: String,
): Map<String, DownloadItem> = current + missing.asSequence()
    .filter { it.status == DownloadStatus.Completed && current[it.id] == it }
    .associate { it.id to it.asMissingFile(message) }

private fun DownloadItem.asMissingFile(message: String): DownloadItem = copy(
    status = DownloadStatus.Failed(message), errorMessage = message, progress = 0f, downloadedBytes = 0L,
    track = track ?: restoredTrack(),
)

/** Don't change an entry that was retried or replaced while its old file was checked. */
internal fun removeMissingCompletedEntries(
    current: Map<String, DownloadItem>,
    missing: Collection<DownloadItem>,
): Map<String, DownloadItem> = current - missing.asSequence()
    .filter { it.status == DownloadStatus.Completed && current[it.id] == it }
    .map { it.id }.toList().toSet()
