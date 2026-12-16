package org.spotube.spotube.modules.plugin.components

import androidx.compose.runtime.Composable
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.modules.plugin.PluginSourceStatus
import spotube.composeapp.generated.resources.*

@Composable
internal fun PluginSourceStatusLabel(status: PluginSourceStatus) {
    val label = when (status) {
        PluginSourceStatus.NotInstalled -> Res.string.ryo_source_not_installed
        PluginSourceStatus.NotSelected -> Res.string.ryo_source_not_selected
        PluginSourceStatus.Checking -> Res.string.ryo_source_checking
        PluginSourceStatus.Ready -> Res.string.ryo_source_ready
        PluginSourceStatus.SignInRequired -> Res.string.ryo_source_sign_in_required
        PluginSourceStatus.SignedIn -> Res.string.ryo_source_signed_in
        PluginSourceStatus.Unavailable -> Res.string.ryo_source_unavailable
    }
    val color = when (status) {
        PluginSourceStatus.Ready, PluginSourceStatus.SignedIn -> AppTheme.colors.primary
        PluginSourceStatus.Unavailable -> AppTheme.colors.error
        else -> AppTheme.colors.onSurfaceVariant
    }
    Text(stringResource(label), style = AppTheme.typography.labelSmall, color = color)
}
