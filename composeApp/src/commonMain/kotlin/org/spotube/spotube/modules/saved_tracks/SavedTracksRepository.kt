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

package org.spotube.spotube.modules.saved_tracks

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.json.Json
import org.spotube.spotube.core.db.Database
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.modules.plugin.PluginManager
import io.github.reactivecircus.cache4k.Cache
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import org.spotube.spotube.modules.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlin.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class SavedTracksRepository(
    val pluginManager: PluginManager,
    database: Database,
    private val settingsRepository: SettingsRepository,
) {
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    val plugin
        get() = pluginManager.selectedMetadataPlugin.value

    private val savedTracksCache =
        Cache.Builder<PaginationStrategy, PaginationResult<MetadataTrack>>().build()
    private val totalCountCache = Cache.Builder<String, Int>().build()
    private val providerFavoriteIds = MutableStateFlow<Set<String>>(emptySet())
    private val providerFavoriteDetails = MutableStateFlow<Map<String, MetadataTrack>>(emptyMap())
    private val preferences = database.settingsDataStore
    private val overrides = preferences.data
        .map { it.favoriteOverrides() }
        .stateIn(scope, SharingStarted.Eagerly, FavoriteOverrides())

    private val detailsKey = stringPreferencesKey("ryotunes_local_favorite_details")
    private val likedDownloads = Channel<MetadataTrack>(Channel.UNLIMITED)
    internal val requestedLikeDownloads = likedDownloads.receiveAsFlow()
    private val autoLikedKey = stringSetPreferencesKey("ryotunes_auto_liked_downloads_v1")
    internal val autoLikedDownloadIds = preferences.data.map { it[autoLikedKey].orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())
    private val datesKey = stringPreferencesKey("ryotunes_local_favorite_added_at_v1")

    private fun favoriteDates(stored: String?): Map<String, Long> =
        try { stored?.let { detailsJson.decodeFromString<Map<String, Long>>(it) }.orEmpty() }
        catch (_: kotlinx.serialization.SerializationException) { emptyMap() }

    internal val localFavoriteAddedAt = preferences.data
        .map { it[datesKey] }
        .distinctUntilChanged()
        .map(::favoriteDates)
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(60_000), emptyMap())
    private val detailsJson = Json { ignoreUnknownKeys = true }
    private fun favoriteDetails(stored: String?): List<MetadataTrack> {
        if (stored == null) return emptyList()
        return try { detailsJson.decodeFromString<List<MetadataTrack>>(stored) }
        catch (_: kotlinx.serialization.SerializationException) { emptyList() }
    }
    val localFavoriteDetails = preferences.data
        .map { store -> store[detailsKey] to store.favoriteOverrides() }
        .distinctUntilChanged()
        .map { (stored, local) -> favoriteDetails(stored).filter { local.isFavorite(it.id, emptySet()) } }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(60_000), emptyList())

    val savedTracksIdsFlow: StateFlow<Set<String>> = combine(providerFavoriteIds, overrides) { remote, local ->
        local.applyTo(remote)
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** The combined artist view reuses catalog pages already fetched by the library. */
    internal val knownFavoriteDetails = combine(localFavoriteDetails, providerFavoriteDetails, savedTracksIdsFlow) { local, remote, ids ->
        (local + remote.values).asSequence().filter { it.id in ids }.distinctBy { it.id }.toList()
    }

    /**
     * Bumped only when the library itself changes (save, remove, re-login). [savedTracksIdsFlow]
     * also grows while pages and saved-states are fetched, so reloading the list on it restarted
     * paging on every page (#3200).
     */
    private val _libraryChanges = MutableStateFlow(0)
    val libraryChanges: StateFlow<Int> = _libraryChanges.asStateFlow()

    private val authenticatedPlugin =
        MutableStateFlow<org.spotube.spotube.core.zipline.PluginService?>(null)
    private val authPlugin get() = authenticatedPlugin.value?.takeIf { it === plugin }

    init {
        scope.launch {
            pluginManager.selectedMetadataPlugin
                .flatMapLatest { service ->
                    providerFavoriteIds.value = emptySet()
                    providerFavoriteDetails.value = emptyMap()
                    service?.loggedInFlow?.map { signedIn -> service.takeIf { signedIn } }
                        ?: flowOf(null)
                }
                .collect { service ->
                    authenticatedPlugin.value = service
                    invalidateCaches()
                }
        }
    }

    fun invalidateCaches() {
        savedTracksCache.invalidateAll()
        totalCountCache.invalidateAll()
        providerFavoriteIds.value = emptySet()
        providerFavoriteDetails.value = emptyMap()
        _libraryChanges.update { it + 1 }
    }

    suspend fun getSavedTracks(paginationStrategy: PaginationStrategy? = null) =
        authPlugin?.let { plugin ->
            val strategy = paginationStrategy ?: PaginationStrategy.Offset(0, 50)
            val page = savedTracksCache.get(strategy) {
                val tracks = pluginManager.withScope {
                    plugin.use { metadataTrackAPI.savedTracks(paginationStrategy) }
                }
                if (plugin === authPlugin) {
                    providerFavoriteIds.update { it + tracks.items.map { item -> item.id } }
                    providerFavoriteDetails.update { it + tracks.items.associateBy { row -> row.id } }
                }
                tracks
            }
            page.copy(items = page.items.filterNot { it.id in overrides.value.hidden })
        }

    suspend fun getSavedTracksCount(): Int? = authPlugin?.let { plugin ->
        totalCountCache.get("count") {
            pluginManager.withScope {
                plugin.use {
                    val result = metadataTrackAPI.savedTracks(PaginationStrategy.Offset(0, 1))
                    result.totalCount
                }
            }
        }
    }

    // Hearts describe favorites on this device. Never send local paths or synthetic
    // Wave IDs to the provider, nor modify the user's service library implicitly.
    suspend fun saveTracks(ids: List<String>, track: MetadataTrack? = null) {
        val added = writeOverrides(ids, track, explicitLike = true) { local, id -> local.withFavorite(id, true) }
        requestDownloadForLike(track, added)
    }

    suspend fun removeSavedTracks(ids: List<String>) {
        writeOverrides(ids, explicitLike = true) { local, id -> local.withFavorite(id, false) }
    }

    suspend fun toggleSavedTrack(id: String, track: MetadataTrack? = null) {
        val added = writeOverrides(listOf(id), track, explicitLike = true) { local, key ->
            local.withFavorite(key, !local.isFavorite(key, providerFavoriteIds.value))
        }
        requestDownloadForLike(track, added)
    }

    private fun requestDownloadForLike(track: MetadataTrack?, added: Set<String>) {
        if (track != null && track.id in added && settingsRepository.userSettings.value.downloadOnLike) {
            likedDownloads.trySend(track)
        }
    }

    internal suspend fun saveDownloadedFavorites(
        addedAt: Map<String, Long>,
        track: MetadataTrack? = null,
    ) {
        if (addedAt.isEmpty() || !settingsRepository.userSettings.value.likeOnDownload) return
        writeOverrides(addedAt.keys.toList(), track, addedAt) { local, id ->
            local.withDownloadedFavorite(id)
        }
    }

    private suspend fun writeOverrides(
        ids: List<String>,
        track: MetadataTrack? = null,
        addedAt: Map<String, Long> = emptyMap(),
        explicitLike: Boolean = false,
        change: (FavoriteOverrides, String) -> FavoriteOverrides,
    ): Set<String> {
        var changed = false
        var added = emptySet<String>()

        preferences.edit { store ->
            val previous = store.favoriteOverrides()
            val next = ids.asSequence().filter(String::isNotBlank).fold(previous, change)
            added = next.liked - previous.liked
            val autoLiked = store[autoLikedKey].orEmpty()
            val nextAutoLiked = when {
                explicitLike -> autoLiked - ids.toSet()
                addedAt.isNotEmpty() -> autoLiked + added
                else -> autoLiked
            }
            if (autoLiked != nextAutoLiked) store[autoLikedKey] = nextAutoLiked
            if (previous != next) {
                changed = true
                store[likedIdsKey] = next.liked
                store[hiddenIdsKey] = next.hidden
                // Keep the addition time when a track is subsequently downloaded.
                val additions = next.liked - previous.liked
                val removals = previous.liked - next.liked
                if (additions.isNotEmpty() || removals.isNotEmpty()) {
                    val now = Clock.System.now().toEpochMilliseconds()
                    store[datesKey] = detailsJson.encodeToString(
                        (favoriteDates(store[datesKey]) - removals) + additions.associateWith { addedAt[it]?.takeIf { date -> date > 0L } ?: now })
                }
            }
            if (track != null) {
                val remembered = favoriteDetails(store[detailsKey]).filterNot { it.id == track.id }
                val next = if (store.favoriteOverrides().isFavorite(track.id, emptySet())) remembered + track else remembered
                val encoded = detailsJson.encodeToString(next)
                if (store[detailsKey] != encoded) {
                    store[detailsKey] = encoded
                    changed = true
                }
            }
        }
        if (changed) _libraryChanges.update { it + 1 }
        return added
    }

    suspend fun isSavedTracks(ids: List<String>): List<Boolean> {
        val local = overrides.value
        val remote = providerFavoriteIds.value
        val service = authPlugin
        val unknownIds = ids.distinct().filter {
            it.isNotBlank() && !it.startsWith(LOCAL_FAVORITE_PREFIX) && !it.startsWith("wave-") &&
                it !in local.liked && it !in local.hidden && it !in remote
        }
        if (service != null && unknownIds.isNotEmpty()) {
            try {
                val savedStates = pluginManager.withScope {
                    service.use { metadataTrackAPI.isSavedTracks(unknownIds) }
                }
                if (service === authPlugin) {
                    providerFavoriteIds.update { known ->
                        known + unknownIds.filterIndexed { index, _ -> savedStates.getOrNull(index) == true }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed catalogue favourite check cannot disable device-local favourites.
            }
        }
        val latestLocal = overrides.value
        val latestRemote = providerFavoriteIds.value
        return ids.map { latestLocal.isFavorite(it, latestRemote) }
    }
}

private val likedIdsKey = stringSetPreferencesKey("ryotunes_favorite_ids_v1")
private val hiddenIdsKey = stringSetPreferencesKey("ryotunes_hidden_provider_favorites_v1")

private fun Preferences.favoriteOverrides() =
    FavoriteOverrides(this[likedIdsKey].orEmpty(), this[hiddenIdsKey].orEmpty())
