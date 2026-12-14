package org.spotube.spotube.modules.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumDialog
import org.spotube.millennium.composables.MillenniumDialogBody
import org.spotube.millennium.composables.MillenniumDialogFooter
import org.spotube.millennium.composables.MillenniumDialogHeader
import org.spotube.millennium.composables.MillenniumDialogTitle
import org.spotube.spotube.core.ui.component.AdaptiveDialogBottomSheet
import org.spotube.spotube.core.ui.theming.AppTheme

private data class WaveMood(val label: String, val term: String, val icon: String, val color: Long)

private val moods = listOf(
    WaveMood("Любовь", "романтичное", "💗", 0xFFE8739C),
    WaveMood("Радостно", "весёлое", "☀️", 0xFFF2AB43),
    WaveMood("Грустно", "грустное", "🌙", 0xFF747BF5),
    WaveMood("Активно", "энергичное", "🔥", 0xFFE97453),
    WaveMood("Спокойно", "спокойное", "☁️", 0xFFB88DE7),
)
private val genres = listOf("Поп", "Хип-хоп", "Рок", "Инди", "Электроника", "R&B", "Джаз", "Классика")
private val activities = listOf("Тренировка", "В дороге", "Учёба", "Отдых", "Вечеринка", "Сон")
private val languages = listOf("Русский", "Иностранный", "Без слов")
private data class WaveMix(val label: String, val familiar: Int, val recent: Boolean = false)
private val mixes = listOf(
    WaveMix("Больше нового", 20), WaveMix("Баланс", 50), WaveMix("Знакомое", 80),
    WaveMix("Не слышал", 0), WaveMix("Новинки", 0, true),
)

@Composable
private fun WaveChip(text: String, chosen: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    val color = AppTheme.colors.primary
    Box(
        Modifier.heightIn(min = 45.dp).clip(shape)
            .background(if (chosen) color.copy(alpha = .21f) else AppTheme.colors.surfaceVariant)
            .border(1.dp, if (chosen) color else Color.Transparent, shape)
            .selectable(selected = chosen, role = role, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AppTheme.typography.bodyMedium, color = AppTheme.colors.onSurface)
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = AppTheme.typography.labelMedium, color = AppTheme.colors.onSurfaceVariant)
}

@Composable
private fun ChoiceRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun OptionSection(title: String, values: List<String>, current: String, select: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        ChoiceRow {
            WaveChip("Любой", current.isBlank()) { select("") }
            values.forEach { option ->
                val selected = option.equals(current, ignoreCase = true)
                WaveChip(option, selected) { select(if (selected) "" else option) }
            }
        }
    }
}

@Composable
internal fun WaveFiltersDialog(settings: WavePreferences, onApply: (WavePreferences) -> Unit, onClose: () -> Unit) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AdaptiveDialogBottomSheet(
        onDismiss = onClose,
        dialogTitle = "Настроить Мою волну",
        title = { Text("Настроить Мою волну", style = AppTheme.typography.headlineSmall, color = AppTheme.colors.onSurface) },
        actions = {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MillenniumButton(onClick = { draft = draft.resetFilters() }, modifier = Modifier.weight(1f),
                    style = MillenniumButtonStyle.Secondary) { Text("Сбросить") }
                MillenniumButton(onClick = { onApply(draft) }, modifier = Modifier.weight(1f),
                    style = MillenniumButtonStyle.Primary) { Text("Применить") }
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("Выбери то, что хочется послушать сейчас.", style = AppTheme.typography.bodyMedium,
                color = AppTheme.colors.onSurfaceVariant)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("НАСТРОЕНИЕ")
                ChoiceRow {
                    moods.forEach { mood ->
                        val chosen = draft.mood.equals(mood.term, ignoreCase = true)
                        val shape = RoundedCornerShape(17.dp)
                        Column(
                            modifier = Modifier.width(78.dp).clip(shape)
                                .selectable(selected = chosen, role = Role.RadioButton) {
                                    draft = draft.copy(mood = if (chosen) "" else mood.term)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(72.dp).clip(shape)
                                .background(Color(mood.color).copy(alpha = if (chosen) .31f else .14f))
                                .border(1.dp, if (chosen) AppTheme.colors.primary else Color.Transparent, shape),
                                contentAlignment = Alignment.Center) {
                                Text(mood.icon, fontSize = 34.sp)
                            }
                            Text(mood.label, modifier = Modifier.padding(vertical = 6.dp), textAlign = TextAlign.Center,
                                color = AppTheme.colors.onSurface, style = AppTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("УЗНАВАЕМОСТЬ")
                ChoiceRow {
                    mixes.forEach { mix ->
                        val chosen = mix.familiar == draft.familiar && mix.recent == draft.recentOnly
                        WaveChip(mix.label, chosen) { draft = draft.copy(familiar = mix.familiar, recentOnly = mix.recent) }
                    }
                }
            }
            OptionSection("ЯЗЫК", languages, draft.language) { draft = draft.copy(language = it) }
            OptionSection("ЖАНР", genres, draft.genre) { draft = draft.copy(genre = it) }
            OptionSection("ЗАНЯТИЕ", activities, draft.activity) { draft = draft.copy(activity = it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WaveOnboardingDialog(onChoose: (String) -> Unit, onClose: () -> Unit) {
    var choices by remember { mutableStateOf(emptyList<String>()) }
    AdaptiveDialogBottomSheet(
        onDismiss = onClose,
        dialogTitle = "Настрой свою волну",
        title = { Text("Настрой свою волну", style = AppTheme.typography.headlineSmall, color = AppTheme.colors.onSurface) },
        actions = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MillenniumButton(onClick = { onChoose("") }, modifier = Modifier.weight(1f),
                    style = MillenniumButtonStyle.Secondary) { Text("Пропустить") }
                MillenniumButton(onClick = { onChoose(choices.joinToString(", ")) }, modifier = Modifier.weight(1f),
                    enabled = choices.isNotEmpty(), style = MillenniumButtonStyle.Primary) { Text("Включить") }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Выбери любимые жанры. Можно отметить несколько или пропустить.", color = AppTheme.colors.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                genres.forEach { option ->
                    WaveChip(option, option in choices, role = Role.Checkbox) {
                        choices = if (option in choices) choices - option else choices + option
                    }
                }
            }
        }
    }
}

@Composable
internal fun WaveFeedbackDialog(artistAvailable: Boolean, onHide: (Boolean) -> Unit, onClose: () -> Unit) {
    MillenniumDialog(visible = true, onDismissRequest = onClose) {
        MillenniumDialogHeader { MillenniumDialogTitle("Не нравится") }
        MillenniumDialogBody {
            Text("Не показывать в Моей волне. Из медиатеки ничего не удалится.", color = AppTheme.colors.onSurface)
        }
        MillenniumDialogFooter {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MillenniumButton(onClick = { onHide(false) }, style = MillenniumButtonStyle.Secondary) { Text("Скрыть трек") }
                if (artistAvailable) MillenniumButton(onClick = { onHide(true) }, style = MillenniumButtonStyle.Secondary) {
                    Text("Скрыть исполнителя")
                }
                MillenniumButton(onClick = onClose, style = MillenniumButtonStyle.Secondary) { Text("Отмена") }
            }
        }
    }
}
