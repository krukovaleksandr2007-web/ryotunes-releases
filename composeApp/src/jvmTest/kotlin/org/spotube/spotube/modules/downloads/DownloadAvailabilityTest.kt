package org.spotube.spotube.modules.downloads

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadAvailabilityTest {
    @Test
    fun fileRemovedOutsideTheAppStopsCountingAsDownloaded() {
        val path = Files.createTempFile("download", ".mp3")
        try {
            val item = DownloadItem("one", "track", "artist", null, DownloadStatus.Completed,
                localPath = path.toString())
            assertFalse(savedDownloadFileExists(path.toString())) // Empty files cannot play.
            Files.write(path, byteArrayOf(1))
            assertTrue(savedDownloadFileExists(path.toString()))
            Files.delete(path)
            assertFalse(savedDownloadFileExists(path.toString()))
            val items = mapOf(item.id to item)
            assertEquals(emptyMap(), removeMissingCompletedEntries(items, listOf(item)))
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test
    fun concurrentRetryAndOtherDownloadsAreUntouched() {
        val old = DownloadItem("one", "track", "artist", null, DownloadStatus.Completed,
            localPath = "/music/track.mp3")
        val retried = old.copy(status = DownloadStatus.Queued, localPath = null)
        val other = old.copy(id = "two", title = "other", localPath = "/music/other.mp3")
        val items = mapOf(retried.id to retried, other.id to other)
        assertEquals(items, removeMissingCompletedEntries(items, listOf(old, retried)))
    }
    @Test
    fun completedRecordKeepsIdentityWithoutCatalogObject() {
        val original = DownloadItem("one", "track", "artist", "album", DownloadStatus.Completed,
            localPath = "/music/track.mp3", trackId = "provider-track", durationMs = 120_000L)
        val restored = SavedDownloadRecord.fromItem(original)?.toItem()
        assertEquals("provider-track", restored?.trackId)
        assertEquals(120_000L, restored?.durationMs)
        assertEquals(original.localPath, restored?.localPath)
        assertEquals(DownloadStatus.Completed, restored?.status)
        assertEquals(null, SavedDownloadRecord.fromItem(original.copy(status = DownloadStatus.Queued)))
    }
    @Test
    fun missingFileBecomesAFailedRowWithRetryNotADownloadedStatus() {
        val done = DownloadItem("one", "Song", "A, B", null, DownloadStatus.Completed,
            localPath = "/music/song.mp3", trackId = "t1", durationMs = 90_000L)
        val other = done.copy(id = "two", trackId = "t2", localPath = "/music/other.mp3")
        val marked = markMissingCompletedEntries(mapOf(done.id to done, other.id to other), listOf(done), "gone")
        val row = marked.getValue("one")
        assertEquals(DownloadStatus.Failed("gone"), row.status)
        assertTrue(row.isMissingFile())
        assertEquals("t1", row.track?.id)
        assertEquals(listOf("A", "B"), row.track?.artists?.map { it.name })
        assertEquals(other, marked["two"]) // other downloads are untouched
        assertEquals(DownloadRowAction.Retry, downloadsUiState(listOf(row)).items.single().action)
        assertTrue(downloadsUiState(listOf(row)).canClearCompleted)
    }

    @Test
    fun missingDownloadStaysRetryableAfterRestartAndRecoversIfFileReturns() {
        val record = SavedDownloadRecord("one", "t1", "Song", "A", null, 90_000L, "/music/song.mp3")
        val missing = record.toItem(false, "gone")
        assertTrue(missing.isMissingFile())
        val saved = requireNotNull(SavedDownloadRecord.fromItem(missing))
        assertTrue(saved.toItem(null, "gone").isMissingFile())
        assertEquals(DownloadStatus.Completed, saved.toItem(true, "gone").status)
    }

    @Test
    fun anEntryRetriedMeanwhileIsNotMarkedMissing() {
        val old = DownloadItem("one", "Song", "A", null, DownloadStatus.Completed, localPath = "/m/s.mp3", trackId = "t1")
        val retried = old.copy(status = DownloadStatus.Queued, localPath = null)
        val items = mapOf(retried.id to retried)
        assertEquals(items, markMissingCompletedEntries(items, listOf(old), "gone"))
    }
}
