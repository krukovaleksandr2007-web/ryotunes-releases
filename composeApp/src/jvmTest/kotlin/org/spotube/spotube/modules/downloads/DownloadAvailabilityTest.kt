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
}
