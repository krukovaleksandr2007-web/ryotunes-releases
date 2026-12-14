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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.core.zipline.PluginService
import org.spotube.spotube.modules.plugin.PluginManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.CancellationException
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.common_unknown_error

sealed interface HomeScreenState {
    data object Loading : HomeScreenState

    sealed interface Data : HomeScreenState {
        val providerId: String?
        val featuredItems: List<MetadataBrowseItem>
        val genres: List<MetadataBrowseGenre>
        val selectedGenreId: String?
        val browseSections: Map<String, List<MetadataBrowseSection>?>
        val paginationStrategies: Map<String, PaginationStrategy?>

        data class Loaded(
            override val featuredItems: List<MetadataBrowseItem>,
            override val genres: List<MetadataBrowseGenre>,
            override val selectedGenreId: String?,
            override val browseSections: Map<String, List<MetadataBrowseSection>?>,
            override val paginationStrategies: Map<String, PaginationStrategy?>,
            override val providerId: String? = null,
        ) : Data {
            fun toLoadingMore(): LoadingMore = LoadingMore(
                featuredItems = featuredItems,
                genres = genres,
                selectedGenreId = selectedGenreId,
                browseSections = browseSections,
                paginationStrategies = paginationStrategies, providerId = providerId)
        }

        data class LoadingMore(
            override val featuredItems: List<MetadataBrowseItem>,
            override val genres: List<MetadataBrowseGenre>,
            override val selectedGenreId: String?,
            override val browseSections: Map<String, List<MetadataBrowseSection>?>,
            override val paginationStrategies: Map<String, PaginationStrategy?>,
            override val providerId: String? = null,
        ) : Data
    }

    data class Error(val message: String, val providerId: String? = null) : HomeScreenState
}

internal fun homeStateForCatalog(
    state: HomeScreenState, selectedProviderId: String?, matchesTab: Boolean,
): HomeScreenState {
    if (!matchesTab) return HomeScreenState.Loading
    if (selectedProviderId == null) return HomeScreenState.Data.Loaded(
        emptyList(), emptyList(), null, emptyMap(), emptyMap(),
    )
    val contentProvider = when (state) {
        is HomeScreenState.Data -> state.providerId
        is HomeScreenState.Error -> state.providerId
        HomeScreenState.Loading -> null
    }
    return if (contentProvider == selectedProviderId) state else HomeScreenState.Loading
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeScreenViewModel(
    private val repository: HomeScreenRepository, private val pluginManager: PluginManager,
) : ViewModel(), KoinComponent {
    private val logger by injectLogger<HomeScreenViewModel>()

    private val state = MutableStateFlow<HomeScreenState>(HomeScreenState.Loading)
    val uiState = state.asStateFlow()

    enum class WaveStatus { READY, SEARCHING, NO_SOURCE, EMPTY, FAILED }
    private val personalWave: PersonalWave by inject<PersonalWave>()
    val waveStatus = personalWave.status
    private var initialLoad: Job? = null
    private var genreLoad: Job? = null
    fun startWave() = personalWave.start()


    init {
        viewModelScope.launch {
            pluginManager.selectedMetadataPlugin.flatMapLatest { service ->
                if (service == null) flowOf<Pair<PluginService, Boolean>?>(null) else service.loggedInFlow.map { service to it }
            }.distinctUntilChanged().collect { selection ->
                if (selection == null) {
                    initialLoad?.cancel()
                    genreLoad?.cancel()
                    state.value = emptyHome()
                } else {
                    requestInitial(reset = true, clearCache = true, source = selection.first)
                }
            }
        }
    }

    private fun emptyHome(providerId: String? = null) =
        HomeScreenState.Data.Loaded(emptyList(), emptyList(), null, emptyMap(), emptyMap(), providerId)

    private fun HomeScreenState.asLoaded(providerId: String? = null) = when (this) {
        is HomeScreenState.Data.Loaded -> this
        is HomeScreenState.Data.LoadingMore -> HomeScreenState.Data.Loaded(
            featuredItems, genres, selectedGenreId, browseSections, paginationStrategies, this.providerId)
        else -> emptyHome(providerId)
    }

    private fun requestInitial(
        reset: Boolean, clearCache: Boolean = false,
        source: PluginService? = pluginManager.selectedMetadataPlugin.value,
    ) {
        initialLoad?.cancel()
        genreLoad?.cancel()
        initialLoad = viewModelScope.launch {
            if (clearCache) repository.invalidateCaches()
            if (reset || state.value !is HomeScreenState.Data) state.value = HomeScreenState.Loading
            if (source != null) loadInitialData(source) else state.value = emptyHome()
        }
    }

    private suspend fun loadInitialData(source: PluginService): Unit = coroutineScope {
        var featuredOk = false
        var genresOk = false
        var error: Exception? = null
        val featuredJob = launch {
            try {
                val featured = repository.featuredItems(source).orEmpty()
                featuredOk = true
                state.update { it.asLoaded(source.pluginId).copy(featuredItems = featured, providerId = source.pluginId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
                logger.w(e) { "Could not load featured items" }
            }
        }
        val genresJob = launch {
            val genres = try {
                repository.genres(source).orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
                logger.w(e) { "Could not load genres" }
                return@launch
            }
            genresOk = true
            val previous = state.value.asLoaded().selectedGenreId
            val selected = previous?.takeIf { id -> genres.any { it.id == id } } ?: genres.firstOrNull()?.id
            state.update { it.asLoaded(source.pluginId).copy(genres = genres, selectedGenreId = selected, providerId = source.pluginId) }
            if (selected != null) {
                try {
                    val result = repository.list(selected, source = source)
                    state.update { current ->
                        val loaded = current.asLoaded()
                        loaded.copy(
                            browseSections = loaded.browseSections + (selected to result?.items.orEmpty()),
                            paginationStrategies = loaded.paginationStrategies + (selected to result?.nextPagination))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.w(e) { "Could not load the first home section" }
                    state.update { current ->
                        val loaded = current.asLoaded()
                        if (selected in loaded.browseSections) loaded
                        else loaded.copy(browseSections = loaded.browseSections + (selected to emptyList()))
                    }
                }
            }
        }
        // Both children publish independently. Only show a whole-screen error if neither could load.
        joinAll(featuredJob, genresJob)
        if (!featuredOk && !genresOk && state.value !is HomeScreenState.Data) {
            state.value = HomeScreenState.Error(error?.message ?: getString(Res.string.common_unknown_error), source.pluginId)
        }
    }

    fun selectGenre(genreId: String) {
        val currentState = state.value
        val source = pluginManager.selectedMetadataPlugin.value ?: return
        if (currentState is HomeScreenState.Data && currentState.providerId == source.pluginId) {
            state.value = when (currentState) {
                is HomeScreenState.Data.Loaded -> currentState.copy(selectedGenreId = genreId)
                is HomeScreenState.Data.LoadingMore -> currentState.copy(selectedGenreId = genreId)
            }
            genreLoad?.cancel()
            if (currentState.browseSections[genreId] == null) {
                genreLoad = viewModelScope.launch {
                    try {
                        val result = repository.list(genreId, source = source)
                        state.update { before ->
                            if (before !is HomeScreenState.Data || before.providerId != source.pluginId) before else before.asLoaded().copy(
                                browseSections = before.browseSections + (genreId to result?.items.orEmpty()),
                                paginationStrategies = before.paginationStrategies + (genreId to result?.nextPagination))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.w(e) { "Could not load the selected home section" }
                        state.update { before ->
                            if (before !is HomeScreenState.Data || before.providerId != source.pluginId || genreId in before.browseSections) before
                            else before.asLoaded().copy(browseSections = before.browseSections + (genreId to emptyList()))
                        }
                    }
                }
            }
        }
    }

    suspend fun loadMoreData() {
        val currentState = state.value as? HomeScreenState.Data.Loaded ?: return
        val source = pluginManager.selectedMetadataPlugin.value ?: return
        if (currentState.providerId != source.pluginId) return
        try {
            val genreId = currentState.selectedGenreId ?: return
            val pagination = currentState.paginationStrategies[genreId] ?: return
            state.value = currentState.toLoadingMore()
            val result = repository.list(genreId, pagination, source)
            if (pluginManager.selectedMetadataPlugin.value !== source ||
                (state.value as? HomeScreenState.Data)?.providerId != source.pluginId) return
            val existingSections = currentState.browseSections[genreId] ?: emptyList()
            state.value = HomeScreenState.Data.Loaded(
                featuredItems = currentState.featuredItems,
                genres = currentState.genres,
                selectedGenreId = genreId,
                browseSections = currentState.browseSections + (genreId to (existingSections + (result?.items ?: emptyList()))),
                paginationStrategies = currentState.paginationStrategies +
                    (genreId to result?.nextPagination?.takeUnless { it == pagination }),
                providerId = source.pluginId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            logger.e(e) { "Failed to load more home screen data" }
            if (pluginManager.selectedMetadataPlugin.value === source) state.value = currentState
        }
    }

    private val _mixVersion = MutableStateFlow(0)
    internal val mixVersion = _mixVersion.asStateFlow()

    fun refresh() {
        _mixVersion.update { it + 1 }
        requestInitial(reset = false, clearCache = true)
    }
}
