package org.spotube.spotube.modules.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject
import org.spotube.spotube.modules.plugin.PluginAbility
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.library.playlist.playlistCatalog
import org.spotube.spotube.modules.search.TrackCatalog

internal val TrackCatalog.catalogAccent: Color
    get() = when (this) {
        TrackCatalog.Spotify -> Color(0xFF1DB954)
        TrackCatalog.YouTubeMusic -> Color(0xFFE1293F)
    }

@Composable
internal fun rememberActiveCatalogAccent(): Color? {
    val plugins = koinInject<PluginManager>()
    val flow = remember(plugins) {
        plugins.state.map { state ->
            (state as? PluginManagerStates.Data)?.selectedPlugins?.get(PluginAbility.METADATA)
                ?.playlistCatalog()?.catalogAccent
        }.distinctUntilChanged()
    }
    val accent by flow.collectAsStateWithLifecycle(initialValue = null)
    return accent
}
