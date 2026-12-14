/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.settings


import com.composeunstyled.currentWindowWidthBreakpoint
import org.spotube.millennium.adaptive.WindowBreakpoints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import org.spotube.spotube.modules.settings.sections.settingsSectionHeader
import org.spotube.spotube.modules.settings.sections.settingsSectionCard
import org.spotube.spotube.modules.settings.components.SwitchSettingCard
import org.spotube.spotube.modules.settings.components.SettingCardItem
import org.spotube.spotube.core.ui.theming.AppIcon
import compose.icons.FeatherIcons
import compose.icons.feathericons.ChevronRight
import org.jetbrains.compose.resources.StringResource
import org.spotube.spotube.modules.settings.sections.SettingsItemIcon
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxMusicLibrary
import spotube.composeapp.generated.resources.ryo_display
import spotube.composeapp.generated.resources.ryo_library_view_title
import spotube.composeapp.generated.resources.ryo_library_view_subtitle
import com.composeunstyled.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import org.spotube.spotube.core.discovery.rememberLocalNetworkPermissionRequester
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import spotube.composeapp.generated.resources.*
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * On large screens settings is presented as a modal overlay so it does not sit next to
 * the main navigation sidebar. On smaller screens it stays a full-screen destination.
 */
@Composable
fun SettingsScreen(settingsViewModel: SettingsViewModel) {
    val navigatorCommands: NavigationCommands = koinInject()

    Box(modifier = Modifier.fillMaxSize()) {
        if (currentWindowWidthBreakpoint() isAtLeast WindowBreakpoints.Expanded) {
            SettingsDialog(
                settingsViewModel = settingsViewModel,
                onDismiss = { navigatorCommands.pop(Routes.Settings) })
        } else {
            CompactSettingsScreen()
        }
    }
}

internal data class SettingsGroup(val title: StringResource, val tabs: List<SettingsTab>)

internal fun settingsGroups(desktop: Boolean) = listOf(
    SettingsGroup(Res.string.ryo_settings_group_app, buildList {
        add(SettingsTab.Appearance)
        add(SettingsTab.Display)
        add(SettingsTab.LanguageRegion)
        if (desktop) add(SettingsTab.Desktop)
    }),
    SettingsGroup(Res.string.ryo_settings_group_music, listOf(
        SettingsTab.Playback, SettingsTab.Search, SettingsTab.Downloads, SettingsTab.Plugins, SettingsTab.Blacklist)),
    SettingsGroup(Res.string.ryo_settings_group_connection, listOf(SettingsTab.GroupJam)),
    SettingsGroup(Res.string.ryo_settings_group_system, listOf(SettingsTab.Caching, SettingsTab.About)),
)

private fun SettingsTab.compactRoute(): Routes = when (this) {
    SettingsTab.Plugins -> Routes.Plugins
    SettingsTab.Blacklist -> Routes.Blacklist
    SettingsTab.GroupJam -> Routes.JamSettings
    else -> Routes.SettingsCategory(name)
}

@Composable
private fun CompactSettingsScreen() {
    val navigator = koinInject<NavigationCommands>()
    val desktop = remember {
        getPlatform().type in setOf(PlatformType.Windows, PlatformType.Linux, PlatformType.MacOS)
    }
    val groups = remember(desktop) { settingsGroups(desktop) }
    val shellBottomInset = LocalAppShellBottomInset.current
    Column(modifier = Modifier.fillMaxSize()) {
        ApplicationMainBar(
            title = { Text(stringResource(Res.string.settings_screen_title)) },
            backButton = false)
        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 680.dp).align(Alignment.TopCenter),
                contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + shellBottomInset)) {
                groups.forEach { group ->
                    settingsSectionHeader(group.title)
                    settingsSectionCard(items = group.tabs.map { tab ->
                        {
                            val label = stringResource(tab.titleRes)
                            SettingCardItem(
                                title = label,
                                subtitle = when (tab) {
                                    SettingsTab.Appearance -> stringResource(Res.string.ryo_pref_appearance)
                                    SettingsTab.Display -> stringResource(Res.string.ryo_library_view_title)
                                    SettingsTab.Search -> stringResource(Res.string.ryo_pref_search)
                                    SettingsTab.Plugins -> stringResource(Res.string.ryo_pref_sources)
                                    SettingsTab.GroupJam -> stringResource(Res.string.ryo_pref_rooms)
                                    else -> null
                                },
                                icon = { SettingsItemIcon(tab.icon, label) },
                                trailingContent = {
                                    AppIcon(imageVector = FeatherIcons.ChevronRight, contentDescription = null)
                                },
                                onClick = { navigator.navigateTo(tab.compactRoute()) })
                        }
                    })
                }
            }
        }
    }
}

@Composable
internal fun SettingsCategoryScreen(category: String, settingsViewModel: SettingsViewModel) {
    val tab = SettingsTab.entries.firstOrNull { it.name == category } ?: return
    val navigator = koinInject<NavigationCommands>()
    val settings by settingsViewModel.settingsState.collectAsStateWithLifecycle()
    val shellBottomInset = LocalAppShellBottomInset.current
    val requestNetwork = rememberLocalNetworkPermissionRequester()
    Column(modifier = Modifier.fillMaxSize()) {
        ApplicationMainBar(title = { Text(stringResource(tab.titleRes)) })
        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            SettingsTabContent(
                tab = tab,
                settings = settings,
                settingsViewModel = settingsViewModel,
                navigatorCommands = navigator,
                requestLocalNetworkPermission = requestNetwork,
                contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + shellBottomInset))
        }
    }
}

internal fun LazyListScope.libraryDisplaySection(settings: UserSettings, viewModel: SettingsViewModel) {
    settingsSectionCard(items = listOf {
        SwitchSettingCard(
            title = stringResource(Res.string.ryo_library_view_title),
            subtitle = stringResource(Res.string.ryo_library_view_subtitle),
            icon = { SettingsItemIcon(Iconsax.IconsaxMusicLibrary, stringResource(Res.string.ryo_library_view_title)) },
            checked = settings.libraryGridLayout ?: false,
            onCheckedChange = { grid -> viewModel.updateSettings { copy(libraryGridLayout = grid) } },
        )
    })
}
