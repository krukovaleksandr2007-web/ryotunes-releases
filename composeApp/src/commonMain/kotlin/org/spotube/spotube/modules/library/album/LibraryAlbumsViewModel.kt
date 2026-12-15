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

package org.spotube.spotube.modules.library.album

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.modules.library.LibraryRepository
import org.spotube.spotube.modules.library.LibraryState
import org.spotube.spotube.modules.library.LibraryTab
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

sealed interface LibraryAlbumsState {
    data object Loading : LibraryAlbumsState

    sealed interface Data : LibraryAlbumsState {
        val query: String
        val onlineItems: List<MetadataAlbum.Detailed>
        val nextPagination: PaginationStrategy?
        val onlineAvailable: Boolean
        val items: List<MetadataAlbum.Detailed>

        data class Loaded(
            override val query: String = "",
            override val onlineItems: List<MetadataAlbum.Detailed> = emptyList(),
            override val nextPagination: PaginationStrategy? = null,
            override val onlineAvailable: Boolean = false
        ) : Data {
            override val items: List<MetadataAlbum.Detailed> =
                filterSavedAlbums(onlineItems, query)

            fun toLoadingMore(): LoadingMore = LoadingMore(
                query = query,
                onlineItems = onlineItems,
                nextPagination = nextPagination,
                onlineAvailable = onlineAvailable
            )
        }

        data class LoadingMore(
            override val query: String = "",
            override val onlineItems: List<MetadataAlbum.Detailed> = emptyList(),
            override val nextPagination: PaginationStrategy? = null,
            override val onlineAvailable: Boolean = false
        ) : Data {
            override val items: List<MetadataAlbum.Detailed> =
                filterSavedAlbums(onlineItems, query)
        }
    }

    data class Error(val message: String) : LibraryAlbumsState
}

// A file's album tag describes the file; it does not save that album to the account.
internal fun filterSavedAlbums(
    saved: List<MetadataAlbum.Detailed>,
    query: String,
): List<MetadataAlbum.Detailed> = saved.distinctBy { it.id }.filter { album ->
    query.isBlank() || album.title.contains(query, ignoreCase = true) ||
        album.artists.any { it.name.contains(query, ignoreCase = true) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryAlbumsViewModel(
    private val repository: LibraryRepository,
    private val libraryState: LibraryState
) : ViewModel(), KoinComponent {
    private val logger by injectLogger<LibraryAlbumsViewModel>()

    private val _state = MutableStateFlow<LibraryAlbumsState>(LibraryAlbumsState.Loading)

    /** False while no metadata plugin is selected or the selected one is logged out. */
    private val onlineAvailable = MutableStateFlow(false)

    val uiState: StateFlow<LibraryAlbumsState> = combine(
        _state, libraryState.queryFlow(LibraryTab.Albums), onlineAvailable
    ) { state, query, onlineAvailable ->
        when (state) {
            is LibraryAlbumsState.Data.Loaded -> state.copy(
                query = query,
                onlineAvailable = onlineAvailable
            )

            is LibraryAlbumsState.Data.LoadingMore -> state.copy(
                query = query,
                onlineAvailable = onlineAvailable
            )

            else -> state
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryAlbumsState.Loading)

    init {
        viewModelScope.launch {
            combine(
                repository.pluginManager.selectedMetadataPlugin
                    .flatMapLatest { plugin ->
                        plugin?.loggedInFlow?.map { plugin to it } ?: flowOf(null to false)
                    }.distinctUntilChanged(),
                repository.savedAlbumChangesFlow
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
        _state.value = LibraryAlbumsState.Loading
        val result = repository.savedAlbums()
        _state.value = LibraryAlbumsState.Data.Loaded(
            onlineItems = result?.items ?: emptyList(),
            nextPagination = result?.nextPagination
        )
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.e(e) { "Failed to load albums" }
        _state.value = LibraryAlbumsState.Error(e.message ?: getString(Res.string.common_unknown_error))
    }

    suspend fun loadMoreData() = runCatching {
        val currentState = _state.value
        if (currentState is LibraryAlbumsState.Data.Loaded && currentState.nextPagination != null) {
            _state.value = currentState.toLoadingMore()
            val result = repository.savedAlbums(currentState.nextPagination)
            _state.value = LibraryAlbumsState.Data.Loaded(
                query = currentState.query,
                onlineItems = currentState.onlineItems + (result?.items ?: emptyList()),
                nextPagination = result?.nextPagination,
                onlineAvailable = currentState.onlineAvailable
            )
        }
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.e(e) { "Failed to load more albums" }
        _state.value = LibraryAlbumsState.Error(e.message ?: getString(Res.string.common_unknown_error))
    }

    fun onQueryChange(query: String) {
        libraryState.setQuery(LibraryTab.Albums, query)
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
