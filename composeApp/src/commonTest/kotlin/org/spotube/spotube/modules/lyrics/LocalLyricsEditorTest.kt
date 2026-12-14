package org.spotube.spotube.modules.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalLyricsEditorTest {
    @Test
    fun changesOnlyTheSongOpenedForEditing() {
        val lyrics = mapOf("a" to "старый текст", "b" to "другая песня")
        assertEquals(mapOf("a" to "исправленная строка\nещё строка", "b" to "другая песня"),
            applyLocalLyricsEdit(lyrics, "a", " исправленная строка\r\nещё строка "))
        assertEquals("старый текст", lyrics["a"])
    }

    @Test
    fun cannotReplaceCatalogueLyricsOrEraseSavedLyricsWithAnEmptyDraft() {
        val lyrics = mapOf("user-song" to "личный текст")
        assertNull(applyLocalLyricsEdit(lyrics, "catalogue-song", "new"))
        assertNull(applyLocalLyricsEdit(lyrics, "user-song", "\n "))
        assertNull(applyLocalLyricsEdit(lyrics, "user-song", "x".repeat(MAX_IMPORTED_LYRICS_LENGTH + 1)))
    }
}
