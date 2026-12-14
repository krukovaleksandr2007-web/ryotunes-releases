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

package org.spotube.spotube.modules.shell

import com.composeunstyled.LocalTextStyle
import com.composeunstyled.Text
import org.spotube.millennium.composables.MillenniumBottomNavigationBar
import org.spotube.millennium.composables.MillenniumBottomNavigationItem
import org.spotube.spotube.core.ui.theming.AppIcon
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.NavigationItem
import org.jetbrains.compose.resources.stringResource
import org.spotube.spotube.bottombarTabs
import org.spotube.spotube.core.navigation.NavigationState
import org.spotube.spotube.core.navigation.Navigator
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.modules.downloads.DownloadBadgeIndicator

@Composable
fun AppBottombar(
    navigator: Navigator,
    navigationState: NavigationState,
    modifier: Modifier = Modifier,
    libraryBadge: @Composable () -> Unit = { DownloadBadgeIndicator() }
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    if (getPlatform().type == PlatformType.Android) {
        MobileTabBar(navigationState.topLevelRoute, modifier, libraryBadge) { route ->
            if (navigationState.topLevelRoute != route) {
                val leavingSearch = navigationState.topLevelRoute == Routes.Search
                navigator.navigate(route)
                if (leavingSearch) {
                    focus.clearFocus(force = true)
                    keyboard?.hide()
                }
            } else {
                navigator.navigate(route)
            }
        }
        return
    }
    val labelSize = remember { TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp) }
    MillenniumBottomNavigationBar(modifier = modifier) {
        bottombarTabs.filterIsInstance<NavigationItem.Tab<*>>()
            .forEach { tab ->
                val selected = navigationState.topLevelRoute == tab.route
                val title = stringResource(tab.title)
                MillenniumBottomNavigationItem(
                    selected = selected,
                    onClick = {
                        focus.clearFocus(force = true)
                        keyboard?.hide()
                        navigator.navigate(tab.route)
                    },
                    contentDescription = title,
                    icon = {
                        AppIcon(
                            imageVector = tab.icon,
                            contentDescription = null,
                            tint = LocalTextStyle.current.color
                        )
                    },
                    label = {
                        Text(
                            text = title,
                            fontFamily = AppTheme.typography.labelSmall.fontFamily,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = labelSize,
                        )
                    },
                    badge = if (tab.route == Routes.Library) {
                        libraryBadge
                    } else {
                        null
                    }
                )
            }
    }
}

@Composable
private fun MobileTabBar(
    active: androidx.navigation3.runtime.NavKey,
    modifier: Modifier,
    libraryBadge: @Composable () -> Unit,
    onSelect: (Routes) -> Unit,
) {
    val tabs = remember { bottombarTabs.filterIsInstance<NavigationItem.Tab<*>>() }
    Row(
        modifier.fillMaxWidth().background(AppTheme.colors.surface)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 4.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (tab in tabs) {
            val route = tab.route
            val selected = active == route
            val tint = if (selected) AppTheme.colors.primary else AppTheme.colors.onSurfaceVariant
            Column(
                Modifier.weight(1f).height(54.dp).selectable(
                    selected = selected, role = Role.Tab, onClick = { onSelect(route) }),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(46.dp, 25.dp).background(
                        if (selected) AppTheme.colors.primary.copy(alpha = 0.13f)
                        else androidx.compose.ui.graphics.Color.Transparent,
                        RoundedCornerShape(14.dp),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(tab.icon, null, modifier = Modifier.size(19.dp), tint = tint)
                    if (route == Routes.Library) Box(Modifier.align(Alignment.TopEnd)) { libraryBadge() }
                }
                Text(
                    stringResource(tab.title), color = tint,
                    fontFamily = AppTheme.typography.labelSmall.fontFamily,
                    fontSize = 9.sp, letterSpacing = 0.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
