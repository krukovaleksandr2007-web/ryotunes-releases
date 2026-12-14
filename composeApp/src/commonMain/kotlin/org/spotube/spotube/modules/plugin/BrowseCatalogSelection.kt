package org.spotube.spotube.modules.plugin

import org.spotube.spotube.modules.search.TrackCatalog

internal fun PluginEntry.isBrowseCatalog(catalog: TrackCatalog): Boolean =
    PluginAbility.METADATA in abilities &&
        name.equals(catalog.pluginName, ignoreCase = true) && author == catalog.author

internal fun browseCatalogSelection(
    selected: Map<PluginAbility, PluginEntry>,
    installed: List<PluginEntry>,
    catalog: TrackCatalog,
): Map<PluginAbility, PluginEntry>? {
    val target = installed.firstOrNull { it.isBrowseCatalog(catalog) } ?: return null
    return selected + (PluginAbility.METADATA to target)
}

internal fun catalogLoginRequired(selectedPluginId: String?, authPluginId: String?, loginRequired: Boolean): Boolean =
    selectedPluginId != null && selectedPluginId == authPluginId && loginRequired
