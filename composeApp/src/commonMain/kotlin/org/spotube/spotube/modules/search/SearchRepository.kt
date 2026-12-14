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

package org.spotube.spotube.modules.search

import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSearchResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSupportedSearchType
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.plugin_interfaces.plugin_apis.metadata.user.MetadataUser
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import io.github.reactivecircus.cache4k.Cache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.search_error_no_metadata_plugin

class SearchRepository(
    private val pluginManager: PluginManager
) {
    private fun isYoutubeCatalog(id: String): Boolean =
        (pluginManager.state.value as? PluginManagerStates.Data)?.plugins.orEmpty().any {
            it.id == id && it.name == TrackCatalog.YouTubeMusic.pluginName && it.author == TrackCatalog.YouTubeMusic.author
        }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val supportedTypesCache = Cache.Builder<Unit, List<MetadataSupportedSearchType>>().build()
    private val allSearchCache = Cache.Builder<String, List<MetadataSearchResult>>().build()
    private val trackSearchCache = Cache.Builder<Pair<String, PaginationStrategy?>, PaginationResult<MetadataSearchResult.Track>>().build()
    private val albumSearchCache = Cache.Builder<Pair<String, PaginationStrategy?>, PaginationResult<MetadataSearchResult.Album>>().build()
    private val artistFallbackQueries = Cache.Builder<String, Boolean>().maximumCacheSize(96).build()
    private val artistSearchCache = Cache.Builder<Pair<String, PaginationStrategy?>, PaginationResult<MetadataSearchResult.Artist>>().build()
    private val playlistSearchCache = Cache.Builder<Pair<String, PaginationStrategy?>, PaginationResult<MetadataSearchResult.Playlist>>().build()
    private val userSearchCache = Cache.Builder<Pair<String, PaginationStrategy?>, PaginationResult<MetadataSearchResult.User>>().build()

    internal val catalogChanges = pluginManager.selectedMetadataPlugin
        .map { service -> invalidateCaches(); service }

    init {
        scope.launch {
            pluginManager.selectedMetadataPlugin
                .collect { invalidateCaches() }
        }
    }

    fun invalidateCaches() {
        supportedTypesCache.invalidateAll()
        allSearchCache.invalidateAll()
        trackSearchCache.invalidateAll()
        albumSearchCache.invalidateAll()
        artistFallbackQueries.invalidateAll()
        artistSearchCache.invalidateAll()
        playlistSearchCache.invalidateAll()
        userSearchCache.invalidateAll()
    }

    suspend fun loadSupportedSearchTypes(): List<MetadataSupportedSearchType> {
        return supportedTypesCache.get(Unit) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            pluginManager.withScope {
                plugin.use { metadataSearchAPI.supportedSearchTypes }
            }
        }
    }

    suspend fun searchAll(query: String): List<MetadataSearchResult> {
        return allSearchCache.get(query) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            val results = pluginManager.withScope { plugin.use { metadataSearchAPI.search(query) } }
            if (!isYoutubeCatalog(plugin.pluginId)) results else {
                val tracks = results.filterIsInstance<MetadataSearchResult.Track>().map { it.data }
                val fixed = pluginManager.confirmYoutubeSearchBatch(query, tracks).iterator()
                results.map { if (it is MetadataSearchResult.Track) it.copy(data = fixed.next()) else it }
            }
        }
    }

    suspend fun searchTracks(
        query: String,
        pagination: PaginationStrategy? = null
    ): PaginationResult<MetadataSearchResult.Track> {
        val key = query to pagination
        return trackSearchCache.get(key) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            val results = pluginManager.withScope { plugin.use { metadataSearchAPI.searchTracks(query, pagination) } }
            if (!isYoutubeCatalog(plugin.pluginId)) results else {
                val fixed = pluginManager.confirmYoutubeSearchBatch(query, results.items.map { it.data }).iterator()
                results.copy(items = results.items.map { it.copy(data = fixed.next()) })
            }
        }
    }

    suspend fun searchAlbums(
        query: String,
        pagination: PaginationStrategy? = null
    ): PaginationResult<MetadataSearchResult.Album> {
        val key = query to pagination
        return albumSearchCache.get(key) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            pluginManager.withScope {
                plugin.use { metadataSearchAPI.searchAlbums(query, pagination) }
            }
        }
    }

    suspend fun searchArtists(
        query: String,
        pagination: PaginationStrategy? = null
    ): PaginationResult<MetadataSearchResult.Artist> {
        val key = query to pagination
        return artistSearchCache.get(key) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            pluginManager.withScope {
                plugin.use {
                    val types = metadataSearchAPI.supportedSearchTypes
                    if (MetadataSupportedSearchType.ARTIST !in types && MetadataSupportedSearchType.ALL in types) {
                        val original = metadataSearchAPI.search(query).filterIsInstance<MetadataSearchResult.Artist>()
                        val latin = artistLatinQuery(query)
                        val results = if (original.isEmpty() && latin != null && pagination == null)
                            metadataSearchAPI.search(latin).filterIsInstance<MetadataSearchResult.Artist>() else original
                        PaginationResult(items = results, totalCount = results.size, nextPagination = null)
                    } else {
                        val latin = artistLatinQuery(query)
                        if (pagination != null && artistFallbackQueries.get(key.first) == true && latin != null) {
                            metadataSearchAPI.searchArtists(latin, pagination)
                        } else {
                            val original = metadataSearchAPI.searchArtists(query, pagination)
                            if (pagination == null && original.items.isEmpty() && latin != null) {
                                artistFallbackQueries.put(query, true)
                                metadataSearchAPI.searchArtists(latin)
                            } else {
                                if (pagination == null) artistFallbackQueries.invalidate(query)
                                original
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun searchPlaylists(
        query: String,
        pagination: PaginationStrategy? = null
    ): PaginationResult<MetadataSearchResult.Playlist> {
        val key = query to pagination
        return playlistSearchCache.get(key) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            pluginManager.withScope {
                plugin.use { metadataSearchAPI.searchPlaylists(query, pagination) }
            }
        }
    }

    suspend fun searchUsers(
        query: String,
        pagination: PaginationStrategy? = null
    ): PaginationResult<MetadataSearchResult.User> {
        val key = query to pagination
        return userSearchCache.get(key) {
            val plugin = pluginManager.selectedMetadataPlugin.value
                ?: throw IllegalStateException(getString(Res.string.search_error_no_metadata_plugin))
            pluginManager.withScope {
                plugin.use { metadataSearchAPI.searchUsers(query, pagination) }
            }
        }
    }
}
