package org.spotube.spotube.modules.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalLyricsImportTest {
    @Test
    fun keepsLineBreaksAndNormalizesClipboardText() {
        assertEquals("строка 1\n\nстрока 2", normalizeImportedLyrics("  строка 1\r\n\r\nстрока 2 \n"))
    }

    @Test
    fun refusesBlankAndOversizeText() {
        assertNull(normalizeImportedLyrics(null))
        assertNull(normalizeImportedLyrics("\t \n"))
        assertNull(normalizeImportedLyrics("я".repeat(MAX_IMPORTED_LYRICS_LENGTH + 1)))
    }
}
