package org.spotube.spotube.modules.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.core.ui.theming.appBackground
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import spotube.composeapp.generated.resources.*

@Composable
internal fun RyotunesProfileScreen(journal: ListeningJournal = koinInject()) {
    val dashboard by journal.dashboard.collectAsStateWithLifecycle()
    val entries = dashboard.recent
    val top = dashboard.artists
    val inset = LocalAppShellBottomInset.current
    Column(Modifier.fillMaxSize().appBackground()) {
        ApplicationMainBar(backButton = false, title = { Text(stringResource(Res.string.ryo_profile)) })
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = inset + 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(Res.string.ryo_profile_name), style = AppTheme.typography.headlineSmall)
                Text(stringResource(Res.string.ryo_stats_local), color = AppTheme.colors.onSurfaceVariant)
            }
            item {
                Text(stringResource(Res.string.ryo_stats_week), style = AppTheme.typography.titleLarge)
                val peak = (dashboard.dailyMinutes.maxOrNull() ?: 0L).coerceAtLeast(1L)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)
                    .background(AppTheme.colors.surfaceContainerHighest, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                    dashboard.dailyMinutes.forEachIndexed { day, mins ->
                        val color = AppTheme.colors.primary.copy(alpha = if (day == 6) 1f else .62f)
                        Column(Modifier.weight(1f), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.fillMaxWidth(.65f).height((5 + (mins.toDouble() / peak * 62).toInt()).dp)
                                .background(color, RoundedCornerShape(5.dp)))
                            Text(if (day == 6) stringResource(Res.string.ryo_today_short) else "−${6 - day}",
                                style = AppTheme.typography.labelSmall)
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(dashboard.plays.toString() to Res.string.ryo_stat_plays,
                        dashboard.minutes.toString() to Res.string.ryo_stat_minutes).forEach { (value, label) ->
                        Column(Modifier.weight(1f)
                            .background(AppTheme.colors.primary.copy(alpha = .09f), RoundedCornerShape(12.dp))
                            .padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(value, style = AppTheme.typography.headlineSmall, color = AppTheme.colors.primary)
                            Text(stringResource(label), style = AppTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (top.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.ryo_stats_top), style = AppTheme.typography.titleLarge)
                    top.forEach { (artist, count) ->
                        Text(artist, style = AppTheme.typography.bodyMedium, maxLines = 1)
                        Box(Modifier.fillMaxWidth(count.toFloat() / top.first().second).height(4.dp)
                            .background(AppTheme.colors.primary, RoundedCornerShape(4.dp)))
                    }
                }
            }
            item { Text(stringResource(Res.string.ryo_stats_recent), style = AppTheme.typography.titleLarge) }
            if (entries.isEmpty()) item { Text(stringResource(Res.string.ryo_stats_empty)) }
            items(entries, key = { it.at }) { row ->
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(row.title, style = AppTheme.typography.titleSmall, maxLines = 1)
                    Text(row.artist, color = AppTheme.colors.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}
