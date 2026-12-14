package org.spotube.spotube.modules.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumDialog
import org.spotube.millennium.composables.MillenniumDialogBody
import org.spotube.millennium.composables.MillenniumDialogFooter
import org.spotube.millennium.composables.MillenniumDialogHeader
import org.spotube.millennium.composables.MillenniumDialogTitle
import org.spotube.spotube.PlatformType
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.getPlatform
import spotube.composeapp.generated.resources.*

internal fun applyLocalLyricsEdit(saved: Map<String, String>, key: String, draft: String): Map<String, String>? {
    if (key !in saved) return null
    val text = normalizeImportedLyrics(draft) ?: return null
    return saved + (key to text)
}

private data class LocalLyricsDraft(val key: String, val title: String, val original: String)

@Composable
internal fun LocalLyricsEditor(
    state: LyricsUiState,
    onSave: (String, String, (Boolean) -> Unit) -> Unit,
) {
    if (getPlatform().type != PlatformType.Android) return
    var editing by remember { mutableStateOf<LocalLyricsDraft?>(null) }
    val key = state.trackKey
    val imported = state.importedLyrics
    if (key != null && imported != null) {
        MillenniumButton(
            onClick = { editing = LocalLyricsDraft(key, state.trackTitle, imported) },
            style = MillenniumButtonStyle.Secondary,
        ) { Text(stringResource(Res.string.ryo_lyrics_edit_local)) }
    }
    editing?.let { song ->
        androidx.compose.runtime.key(song.key) {
            var draft by remember { mutableStateOf(song.original) }
            var saving by remember { mutableStateOf(false) }
            var failed by remember { mutableStateOf(false) }
            val label = stringResource(Res.string.ryo_lyrics_edit_local)
            val normalized = remember(draft) { normalizeImportedLyrics(draft) }
            val onDismiss: () -> Unit = { if (!saving) editing = null }
            val shape = RoundedCornerShape(10.dp)
            MillenniumDialog(
                visible = true,
                onDismissRequest = onDismiss,
                modifier = Modifier.safeDrawingPadding().imePadding(),
            ) {
                MillenniumDialogHeader { MillenniumDialogTitle(label) }
                MillenniumDialogBody {
                    if (song.title.isNotBlank()) Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = AppTheme.typography.bodyMedium, color = AppTheme.colors.onSurfaceVariant)
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it; failed = false },
                        modifier = Modifier.fillMaxWidth().background(AppTheme.colors.surfaceVariant, shape)
                            .border(1.dp, AppTheme.colors.outline, shape).padding(12.dp)
                            .semantics { contentDescription = label },
                        enabled = !saving,
                        textStyle = AppTheme.typography.bodyMedium.copy(color = AppTheme.colors.onSurface),
                        cursorBrush = SolidColor(AppTheme.colors.primary),
                        minLines = 4,
                        maxLines = 8,
                    )
                    if (draft.length > MAX_IMPORTED_LYRICS_LENGTH) Text(
                        stringResource(Res.string.ryo_lyrics_edit_too_long, MAX_IMPORTED_LYRICS_LENGTH),
                        color = AppTheme.colors.error,
                    )
                    if (failed) Text(stringResource(Res.string.ryo_lyrics_local_save_failed), color = AppTheme.colors.error)
                }
                MillenniumDialogFooter {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MillenniumButton(
                            onClick = {
                                val updated = normalized ?: return@MillenniumButton
                                saving = true
                                failed = false
                                onSave(song.key, updated) { saved ->
                                    saving = false
                                    if (saved) editing = null else failed = true
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !saving && normalized != null && normalized != song.original,
                        ) { Text(stringResource(Res.string.common_save)) }
                        MillenniumButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !saving,
                            style = MillenniumButtonStyle.Quiet,
                        ) { Text(stringResource(Res.string.common_cancel)) }
                    }
                }
            }
        }
    }
}
