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

package org.spotube.spotube.modules.library.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.modules.library.LibraryRepository
import org.spotube.spotube.modules.library.LibraryState
import org.spotube.spotube.modules.library.LibraryTab
import org.spotube.spotube.modules.artist.artistLibraryKey
import org.spotube.spotube.modules.artist.distinctCatalogArtists
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.common_unknown_error

sealed interface LibraryArtistsState {
    data object Loading : LibraryArtistsState

    sealed interface Data : LibraryArtistsState {
        val query: String
        val onlineItems: List<MetadataArtist.Basic>
        val nextPagination: PaginationStrategy?
        val onlineAvailable: Boolean
        val items: List<MetadataArtist.Basic>

        data class Loaded(
            override val query: String = "",
            override val onlineItems: List<MetadataArtist.Basic> = emptyList(),
            override val nextPagination: PaginationStrategy? = null,
            override val onlineAvailable: Boolean = false
        ) : Data {
            override val items: List<MetadataArtist.Basic> =
                filterSavedArtists(onlineItems, query)

            fun toLoadingMore(): LoadingMore = LoadingMore(
                query = query,
                onlineItems = onlineItems,
                nextPagination = nextPagination,
                onlineAvailable = onlineAvailable
            )
        }

        data class LoadingMore(
            override val query: String = "",
            override val onlineItems: List<MetadataArtist.Basic> = emptyList(),
            override val nextPagination: PaginationStrategy? = null,
            override val onlineAvailable: Boolean = false
        ) : Data {
            override val items: List<MetadataArtist.Basic> =
                filterSavedArtists(onlineItems, query)
        }
    }

    data class Error(val message: String) : LibraryArtistsState
}

// A track listing an artist does not mean the user has followed that artist.
internal fun filterSavedArtists(saved: List<MetadataArtist.Basic>, query: String): List<MetadataArtist.Basic> {
    val search = artistLibraryKey(query)
    return distinctCatalogArtists(saved).filter { artistLibraryKey(it.name).contains(search) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryArtistsViewModel(
    private val repository: LibraryRepository,
    private val libraryState: LibraryState
) : ViewModel(), KoinComponent {
    private val logger by injectLogger<LibraryArtistsViewModel>()

    private val _state = MutableStateFlow<LibraryArtistsState>(LibraryArtistsState.Loading)

    /** False while no metadata plugin is selected or the selected one is logged out. */
    private val onlineAvailable = MutableStateFlow(false)

    val uiState: StateFlow<LibraryArtistsState> = combine(
        _state, libraryState.queryFlow(LibraryTab.Artists), onlineAvailable
    ) { state, query, onlineAvailable ->
        when (state) {
            is LibraryArtistsState.Data.Loaded -> state.copy(
                query = query,
                onlineAvailable = onlineAvailable
            )

            is LibraryArtistsState.Data.LoadingMore -> state.copy(
                query = query,
                onlineAvailable = onlineAvailable
            )

            else -> state
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryArtistsState.Loading)

    init {
        viewModelScope.launch {
            combine(
                repository.pluginManager.selectedMetadataPlugin
                    .flatMapLatest { plugin ->
                        plugin?.loggedInFlow?.map { plugin to it } ?: flowOf(null to false)
                    }
                    .distinctUntilChanged(),
                repository.savedArtistChangesFlow
            ) { (_, loggedIn), _ -> loggedIn }.collectLatest { loggedIn ->
                // The plugin flow also emits `false` while logged out or with no plugin selected,
                // so the online list loads (as empty) even without an account; the screen shows the
                // sign-in hint in that case.
                onlineAvailable.value = loggedIn
                loadInitialData()
            }
        }
    }

    private suspend fun loadInitialData() = runCatching {
        _state.value = LibraryArtistsState.Loading
        val result = repository.savedArtists()
        _state.value = LibraryArtistsState.Data.Loaded(
            onlineItems = result?.items?.map {
                MetadataArtist.Basic(
                    id = it.id,
                    name = it.name,
                    thumbnails = it.thumbnails,
                    externalUri = it.externalUri
                )
            } ?: emptyList(),
            nextPagination = result?.nextPagination
        )
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.e(e) { "Failed to load artists" }
        _state.value = LibraryArtistsState.Error(e.message ?: getString(Res.string.common_unknown_error))
    }

    suspend fun loadMoreData() = runCatching {
        val currentState = _state.value
        if (currentState is LibraryArtistsState.Data.Loaded && currentState.nextPagination != null) {
            _state.value = currentState.toLoadingMore()
            val result = repository.savedArtists(currentState.nextPagination)
            val newItems = result?.items?.map {
                MetadataArtist.Basic(
                    id = it.id,
                    name = it.name,
                    thumbnails = it.thumbnails,
                    externalUri = it.externalUri
                )
            } ?: emptyList()
            _state.value = LibraryArtistsState.Data.Loaded(
                query = currentState.query,
                onlineItems = currentState.onlineItems + newItems,
                nextPagination = result?.nextPagination?.takeUnless { it == currentState.nextPagination },
                onlineAvailable = currentState.onlineAvailable
            )
        }
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.e(e) { "Failed to load more artists" }
        _state.value = LibraryArtistsState.Error(e.message ?: getString(Res.string.common_unknown_error))
    }

    fun onQueryChange(query: String) {
        libraryState.setQuery(LibraryTab.Artists, query)
    }

    fun onItemsVisible(lastVisibleIndex: Int?, totalItems: Int) {
        if (lastVisibleIndex != null && totalItems > 0 && lastVisibleIndex >= totalItems - 4) {
            viewModelScope.launch { loadMoreData() }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            repository.invalidateCaches()
            loadInitialData()
        }
    }
}
