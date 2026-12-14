package org.spotube.spotube.modules.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import org.spotube.spotube.core.ui.theming.AppTheme
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.ryo_lyrics_paste
import spotube.composeapp.generated.resources.ryo_lyrics_clipboard_empty
import spotube.composeapp.generated.resources.ryo_lyrics_local_save_failed

internal const val MAX_IMPORTED_LYRICS_LENGTH = 16_000

internal fun normalizeImportedLyrics(text: String?): String? =
    text?.replace("\r\n", "\n")?.replace('\r', '\n')?.trim()
        ?.takeIf { it.isNotBlank() && it.length <= MAX_IMPORTED_LYRICS_LENGTH }

@Composable
internal fun LocalLyricsImport(trackKey: String?, save: (String, String, (Boolean) -> Unit) -> Unit) {
    if (getPlatform().type != PlatformType.Android || trackKey == null) return
    val clipboard = LocalClipboardManager.current
    val state = remember(trackKey) { mutableStateOf(0) }
    var status by state
    MillenniumButton(enabled = status != 1, onClick = {
        val lyrics = normalizeImportedLyrics(clipboard.getText()?.text)
        if (lyrics == null) status = 2
        else {
            status = 1
            save(trackKey, lyrics) { saved -> state.value = if (saved) 0 else 3 }
        }
    }, style = MillenniumButtonStyle.Secondary) {
        Text(stringResource(Res.string.ryo_lyrics_paste))
    }
    if (status >= 2) Text(
        stringResource(if (status == 2) Res.string.ryo_lyrics_clipboard_empty else Res.string.ryo_lyrics_local_save_failed),
        color = AppTheme.colors.error,
    )
}
