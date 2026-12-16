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

package org.spotube.spotube.modules.home

import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginEntry
import org.spotube.spotube.core.zipline.PluginService
import kotlin.time.Duration.Companion.minutes
import io.github.reactivecircus.cache4k.Cache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class HomeScreenRepository(
    private val pluginManager: PluginManager
) {
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    val plugin
        get() = pluginManager.selectedMetadataPlugin.value

    private val featuredItemCache = Cache.Builder<String, List<MetadataBrowseItem>>().maximumCacheSize(8).build()
    private val genresCache = Cache.Builder<String, List<MetadataBrowseGenre>>().maximumCacheSize(8).build()
    private val browseItemCache =
        Cache.Builder<Triple<String, String, PaginationStrategy>, PaginationResult<MetadataBrowseSection>>()
            .maximumCacheSize(48).build()
    private val sublistItemCache =
        Cache.Builder<Triple<String, String, PaginationStrategy>, PaginationResult<MetadataBrowseItem>>()
            .maximumCacheSize(48).build()

    private val mixedAlbumCache = Cache.Builder<String, List<HomeCatalogAlbum>>()
        .expireAfterWrite(10.minutes).build()

    internal suspend fun catalogAlbums(entry: PluginEntry, force: Boolean): List<HomeCatalogAlbum>? {
        if (!force) mixedAlbumCache.get(entry.id)?.let { return it }
        return pluginManager.requestHomeCatalogAlbums(entry)?.also {
            if (it.isNotEmpty()) mixedAlbumCache.put(entry.id, it)
        }
    }

    /**
     * Fetch only the first screen of each installed catalog. A temporary service is only
     * needed for a catalog that's not selected; it is released after this request.
     * This intentionally doesn't flush or depend on the foreground pagination caches.
     */
    internal suspend fun warmCatalog(entry: PluginEntry, preferredGenreId: String?): CatalogWarmResult? =
        withTimeoutOrNull(12_000) {
            pluginManager.withScope {
                pluginManager.withPluginService(entry) {
                    if (coreAPI.requiresAuthentication && !coreAPI.loggedInFlow.first()) {
                        return@withPluginService CatalogWarmResult.SignedOut
                    }
                    val catalog = coroutineScope {
                        val featured = async { metadataBrowseAPI.featured() }
                        val genres = metadataBrowseAPI.genres()
                        val genre = preferredGenreId?.takeIf { id -> genres.any { it.id == id } } ?: genres.firstOrNull()?.id
                        val page = genre?.let { metadataBrowseAPI.list(it) }
                        CatalogWarmResult.Ready(featured.await(), genres, genre, page)
                    }
                    if (coreAPI.requiresAuthentication && !coreAPI.loggedInFlow.first()) CatalogWarmResult.SignedOut
                    else catalog
                }
            }
        }

    internal fun resetBrowseSession() {
        featuredItemCache.invalidateAll()
        genresCache.invalidateAll()
        browseItemCache.invalidateAll()
        sublistItemCache.invalidateAll()
        mixedAlbumCache.invalidateAll()
    }

    suspend fun featuredItems(source: PluginService? = plugin, fresh: Boolean = false) = source?.let { plugin ->
        if (fresh) featuredItemCache.invalidate(plugin.pluginId)
        featuredItemCache.get(plugin.pluginId) {
            pluginManager.withScope {
                plugin.use {
                    metadataBrowseAPI.featured()
                }
            }
        }
    }

    suspend fun genres(source: PluginService? = plugin, fresh: Boolean = false) = source?.let { plugin ->
        if (fresh) genresCache.invalidate(plugin.pluginId)
        genresCache.get(plugin.pluginId) {
            pluginManager.withScope {
                plugin.use {
                    metadataBrowseAPI.genres()
                }
            }
        }
    }

    suspend fun list(genreId: String, paginationStrategy: PaginationStrategy? = null,
                     source: PluginService? = plugin, fresh: Boolean = false) =
        source?.let { plugin ->
            val key = Triple(plugin.pluginId, genreId, paginationStrategy ?: PaginationStrategy.Offset(0, 20))
            if (fresh) browseItemCache.invalidate(key)
            browseItemCache.get(key) {
                pluginManager.withScope {
                    plugin.use {
                        metadataBrowseAPI.list(genreId, paginationStrategy)
                    }
                }
            }
        }

    suspend fun sublist(
        genreId: String,
        parentId: String,
        paginationStrategy: PaginationStrategy? = null
    ) = plugin?.let { plugin ->
        sublistItemCache.get(
            Triple(plugin.pluginId, "$genreId/$parentId", paginationStrategy ?: PaginationStrategy.Offset(0, 20))
        ) {
            pluginManager.withScope {
                plugin.use {
                    metadataBrowseAPI.sublist(genreId, parentId, paginationStrategy)
                }
            }
        }
    }
}