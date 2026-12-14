package org.spotube.spotube.modules.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import com.composeunstyled.Text
import org.spotube.millennium.composables.MillenniumButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.millennium.composables.MillenniumDialog
import org.spotube.millennium.composables.MillenniumDialogBody
import org.spotube.millennium.composables.MillenniumDialogClose
import org.spotube.millennium.composables.MillenniumDialogFooter
import org.spotube.millennium.composables.MillenniumDialogHeader
import org.spotube.millennium.composables.MillenniumDialogTitle
import org.spotube.millennium.composables.MillenniumTextField
import org.spotube.spotube.modules.settings.sections.JamNameSettingCard
import org.spotube.spotube.modules.settings.sections.SettingsItemIcon
import org.spotube.spotube.modules.settings.sections.settingsSectionCard
import org.spotube.spotube.modules.settings.sections.settingsSectionHeader
import org.spotube.spotube.resources.iconsax.CustomServer
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxInformation
import org.spotube.spotube.modules.settings.components.SettingCardItem
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.common_save
import spotube.composeapp.generated.resources.settings_jam_server_default
import spotube.composeapp.generated.resources.settings_jam_server_insert
import spotube.composeapp.generated.resources.settings_jam_server_saved
import spotube.composeapp.generated.resources.jam_error_connection_failed
import spotube.composeapp.generated.resources.settings_jam_section_connection
import spotube.composeapp.generated.resources.settings_jam_section_diagnostics
import spotube.composeapp.generated.resources.settings_jam_section_you
import spotube.composeapp.generated.resources.settings_jam_server_diagnostics_subtitle
import spotube.composeapp.generated.resources.settings_jam_server_note
import spotube.composeapp.generated.resources.settings_jam_server_test
import spotube.composeapp.generated.resources.settings_jam_server_test_fail
import spotube.composeapp.generated.resources.settings_jam_server_testing
import spotube.composeapp.generated.resources.settings_jam_server_title
import spotube.composeapp.generated.resources.settings_jam_server_url
import spotube.composeapp.generated.resources.settings_jam_server_url_invalid
import spotube.composeapp.generated.resources.settings_section_jam

@Composable
fun JamSettingsScreen(
    viewModel: JamSettingsViewModel = koinViewModel()) {
    Column(modifier = Modifier.fillMaxSize()) {
        ApplicationMainBar(
            title = { Text(stringResource(Res.string.settings_section_jam)) })
        JamSettingsContent(
            viewModel = viewModel,
            modifier = Modifier.weight(1f))
    }
}

/**
 * The Group Jam settings UI without its own app bar, so it can be embedded
 * as a tab in the large-screen settings layout as well as hosted by [JamSettingsScreen].
 */
@Composable
internal fun JamSettingsContent(
    viewModel: JamSettingsViewModel = koinViewModel(),
    modifier: Modifier = Modifier) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val shellBottomInset = LocalAppShellBottomInset.current
    val contentPadding = remember(shellBottomInset) {
        PaddingValues(top = 16.dp, bottom = 16.dp + shellBottomInset)
    }

    Box(
        modifier = modifier
            .fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 1280.dp)
                .align(Alignment.TopCenter),
            contentPadding = contentPadding) {
            settingsSectionHeader(Res.string.settings_jam_section_you)
            settingsSectionCard(
                items = listOf(
                    {
                        JamNameSettingCard(
                            customName = uiState.settings.jamParticipantName,
                            defaultName = uiState.defaultName,
                            onNameSaved = viewModel::setParticipantName)
                    }))
            settingsSectionHeader(Res.string.settings_jam_section_connection)
            settingsSectionCard(
                items = listOf(
                    {
                        JamServerUrlSetting(uiState.settings, viewModel::setServerUrl)
                    }))
            settingsSectionHeader(Res.string.settings_jam_section_diagnostics)
            settingsSectionCard(
                items = listOf(
                    {
                        val resultMessage = uiState.testResult?.fold(
                            onSuccess = { it },
                            onFailure = {
                                stringResource(
                                    Res.string.settings_jam_server_test_fail,
                                    it.message ?: stringResource(Res.string.jam_error_connection_failed))
                            })

                        SettingCardItem(
                            enabled = !uiState.isTesting,
                            title = stringResource(Res.string.settings_jam_server_test),
                            subtitle = when {
                                uiState.isTesting -> stringResource(Res.string.settings_jam_server_testing)
                                resultMessage != null -> resultMessage
                                else -> stringResource(Res.string.settings_jam_server_diagnostics_subtitle)
                            },
                            icon = {
                                SettingsItemIcon(
                                    Iconsax.IconsaxInformation,
                                    stringResource(Res.string.settings_jam_server_test))
                            },
                            trailingContent = {
                                MillenniumButton(
                                    onClick = viewModel::testConnection,
                                    loading = uiState.isTesting) {
                                    Text(stringResource(Res.string.settings_jam_server_test))
                                }
                            },
                            onClick = viewModel::testConnection)
                    }))
            item {
                Text(
                    text = stringResource(Res.string.settings_jam_server_note),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }
    }
}


@Composable
private fun JamServerUrlSetting(settings: UserSettings, onSave: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val title = stringResource(Res.string.settings_jam_server_url)
    SettingCardItem(
        title = title,
        subtitle = settings.jamServerUrl,
        icon = { SettingsItemIcon(Iconsax.CustomServer, title) },
        onClick = { editing = true })
    if (!editing) return

    val draft = rememberTextFieldState(settings.jamServerUrl)
    val address = draft.text.toString().trim()
    val isValid = isJamServerUrl(address)
    MillenniumDialog(visible = true, onDismissRequest = { editing = false }) {
        MillenniumDialogHeader {
            MillenniumDialogTitle(title)
            MillenniumDialogClose()
        }
        MillenniumDialogBody {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MillenniumTextField(
                    state = draft,
                    label = title,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = DEFAULT_JAM_SERVER_URL,
                    error = if (isValid || address.isBlank()) null
                    else stringResource(Res.string.settings_jam_server_url_invalid))
                Text(stringResource(Res.string.settings_jam_server_default))
                Text(DEFAULT_JAM_SERVER_URL)
                MillenniumButton(onClick = { draft.setTextAndPlaceCursorAtEnd(DEFAULT_JAM_SERVER_URL) }) {
                    Text(stringResource(Res.string.settings_jam_server_insert))
                }
                if (settings.savedJamServerUrls.isNotEmpty()) {
                    Text(stringResource(Res.string.settings_jam_server_saved))
                    settings.savedJamServerUrls.forEach { saved ->
                        MillenniumButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { draft.setTextAndPlaceCursorAtEnd(saved) }) {
                            Text(saved)
                        }
                    }
                }
            }
        }
        MillenniumDialogFooter {
            MillenniumButton(enabled = isValid, onClick = {
                onSave(address)
                editing = false
            }) {
                Text(stringResource(Res.string.common_save))
            }
        }
    }
}
