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

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.core.zipline.PluginService
import org.spotube.spotube.modules.plugin.PluginManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.spotube.spotube.modules.plugin.PluginEntry
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.plugin.isBrowseCatalog
import org.spotube.spotube.modules.search.TrackCatalog
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.minutes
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
    cached: HomeScreenState.Data.Loaded? = null,
): HomeScreenState {
    val fallback = cached?.takeIf { it.providerId == selectedProviderId } ?: HomeScreenState.Loading
    if (!matchesTab) return fallback
    if (selectedProviderId == null) return HomeScreenState.Data.Loaded(
        emptyList(), emptyList(), null, emptyMap(), emptyMap(),
    )
    val contentProvider = when (state) {
        is HomeScreenState.Data -> state.providerId
        is HomeScreenState.Error -> state.providerId
        HomeScreenState.Loading -> null
    }
    return if (contentProvider == selectedProviderId) state else fallback
}

internal val LocalHomeScreenViewModel = staticCompositionLocalOf<HomeScreenViewModel?> { null }

@OptIn(ExperimentalCoroutinesApi::class)
class HomeScreenViewModel(
    private val repository: HomeScreenRepository, private val pluginManager: PluginManager,
) : ViewModel(), KoinComponent {
    private val logger by injectLogger<HomeScreenViewModel>()

    private val state = MutableStateFlow<HomeScreenState>(HomeScreenState.Loading)
    val uiState = state.asStateFlow()
    private val lastScreens = MutableStateFlow<Map<String, HomeScreenState.Data.Loaded>>(emptyMap())
    internal val catalogScreens = lastScreens.asStateFlow()
    private var lastWarmEntries = emptyMap<String, PluginEntry>()
    private val warmUpdated = mutableMapOf<String, TimeMark>()
    private val warmRevision = MutableStateFlow(0)
    private val accountEpochs = mutableMapOf<String, Int>()
    private val lastAuth = mutableMapOf<String, Boolean>()
    private val paginated = mutableSetOf<Pair<String, String>>()

    private fun publish(screen: HomeScreenState) {
        if (screen is HomeScreenState.Data.Loaded) screen.providerId?.let { id ->
            storeScreen(id, screen)
        }
        state.value = screen
    }

    private fun storeScreen(id: String, screen: HomeScreenState.Data.Loaded) {
        lastScreens.update { (it - id + (id to screen)).entries.toList().takeLast(6).associate { it.toPair() } }
    }

    private fun invalidateCatalog(id: String) {
        accountEpochs[id] = (accountEpochs[id] ?: 0) + 1
        warmUpdated.remove(id)
        lastScreens.update { it - id }
        paginated.removeAll { it.first == id }
    }

    private fun changeScreen(transform: (HomeScreenState) -> HomeScreenState) =
        publish(transform(state.value))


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
                    val (source, authenticated) = selection
                    val previous = lastAuth.put(source.pluginId, authenticated)
                    if (previous != null && previous != authenticated) {
                        invalidateCatalog(source.pluginId)
                        warmRevision.update { it + 1 }
                        repository.resetBrowseSession()
                        if ((state.value as? HomeScreenState.Data)?.providerId == source.pluginId) {
                            state.value = HomeScreenState.Loading
                        }
                    }
                    val warmed = lastScreens.value[source.pluginId]
                    if (warmed != null && warmUpdated[source.pluginId]?.elapsedNow()?.let { it < 5.minutes } == true) {
                        initialLoad?.cancel()
                        genreLoad?.cancel()
                        state.value = warmed
                    } else {
                        requestInitial(reset = true, clearCache = true, source = source)
                    }
                }
            }
        }
    }

    /**
     * While the app is in use, each bundled catalog gets an independent, bounded refresh
     * loop. Switching tabs changes neither this subscription nor the in-flight requests.
     */
    internal suspend fun keepCatalogsFresh() {
        val installed = pluginManager.state.map { graph ->
            val data = graph as? PluginManagerStates.Data
            data?.generation to TrackCatalog.entries.mapNotNull { catalog ->
                data?.plugins?.firstOrNull { it.isBrowseCatalog(catalog) }
            }
        }.distinctUntilChanged()
        combine(installed, warmRevision) { plugins, _ -> plugins }.collectLatest { (generation, entries) ->
            val known = entries.associateBy { it.id }
            lastWarmEntries.forEach { (id, info) -> if (known[id] != info) invalidateCatalog(id) }
            lastWarmEntries = known
            coroutineScope {
                entries.forEach { entry ->
                    launch {
                        while (true) {
                            val last = warmUpdated[entry.id]
                            if (last == null || last.elapsedNow() >= 5.minutes) {
                                // Let the already-running foreground request finish rather than
                                // opening another service for the same catalog on startup.
                                if (pluginManager.selectedMetadataPlugin.value?.pluginId == entry.id) initialLoad?.join()
                                if (warmUpdated[entry.id]?.elapsedNow()?.let { it < 5.minutes } == true) {
                                    delay(60_000)
                                    continue
                                }
                                val epoch = accountEpochs[entry.id]
                                val previous = lastScreens.value[entry.id]
                                val authBefore = pluginManager.selectedMetadataPlugin.value
                                    ?.takeIf { it.pluginId == entry.id }?.loggedInFlow?.value
                                val result = try {
                                    repository.warmCatalog(entry, previous?.selectedGenreId)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    null // Network/service errors must not blank existing content.
                                }
                                val actual = pluginManager.state.value as? PluginManagerStates.Data
                                if (actual?.generation == generation && entry in actual?.plugins.orEmpty() &&
                                    accountEpochs[entry.id] == epoch) {
                                    val current = pluginManager.selectedMetadataPlugin.value?.takeIf { it.pluginId == entry.id }
                                    val active = current != null
                                    val authChanged = authBefore != null && current != null &&
                                        current.loggedInFlow.value != authBefore
                                    if (!authChanged) when (result) {
                                        is CatalogWarmResult.Ready -> {
                                            val screen = mergeWarmCatalog(entry.id, lastScreens.value[entry.id], result,
                                                paginated.filter { it.first == entry.id }.mapTo(hashSetOf()) { it.second })
                                            storeScreen(entry.id, screen)
                                            warmUpdated[entry.id] = TimeSource.Monotonic.markNow()
                                            // Don't interrupt pagination, an in-flight cold load or a genre click.
                                            if (active && state.value !is HomeScreenState.Data.LoadingMore &&
                                                initialLoad?.isActive != true && genreLoad?.isActive != true) state.value = screen
                                        }
                                        CatalogWarmResult.SignedOut -> {
                                            if (current?.loggedInFlow?.value != true) {
                                                invalidateCatalog(entry.id)
                                                warmUpdated[entry.id] = TimeSource.Monotonic.markNow()
                                                if (active) state.value = emptyHome(entry.id)
                                            }
                                        }
                                        null -> Unit
                                    }
                                }
                            }
                            delay(60_000)
                        }
                    }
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
        val cached = source?.let { lastScreens.value[it.pluginId] }
        if (reset || state.value !is HomeScreenState.Data.Loaded) {
            state.value = cached ?: HomeScreenState.Loading
        }
        initialLoad = viewModelScope.launch {
            if (source == null) {
                state.value = emptyHome()
            } else {
                val completed = withTimeoutOrNull(12_000) { loadInitialData(source, fresh = clearCache); true }
                if (completed == null && state.value == HomeScreenState.Loading &&
                    source === pluginManager.selectedMetadataPlugin.value) {
                    state.value = HomeScreenState.Error(getString(Res.string.common_unknown_error), source.pluginId)
                }
            }
        }
    }

    private suspend fun loadInitialData(source: PluginService, fresh: Boolean): Unit = coroutineScope {
        var featuredOk = false
        var genresOk = false
        var sectionOk = false
        var error: Exception? = null
        val featuredJob = launch {
            try {
                val featured = repository.featuredItems(source, fresh = fresh).orEmpty()
                featuredOk = true
                changeScreen { it.asLoaded(source.pluginId).copy(featuredItems = featured, providerId = source.pluginId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
                logger.w(e) { "Could not load featured items" }
            }
        }
        val genresJob = launch {
            val genres = try {
                repository.genres(source, fresh = fresh).orEmpty()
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
            changeScreen { it.asLoaded(source.pluginId).copy(genres = genres, selectedGenreId = selected, providerId = source.pluginId) }
            sectionOk = selected == null || (source.pluginId to selected) in paginated
            if (selected != null && !sectionOk) {
                try {
                    val result = repository.list(selected, source = source, fresh = fresh)
                    sectionOk = result != null
                    changeScreen { current ->
                        val loaded = current.asLoaded()
                        loaded.copy(
                            browseSections = loaded.browseSections + (selected to result?.items.orEmpty()),
                            paginationStrategies = loaded.paginationStrategies + (selected to result?.nextPagination))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.w(e) { "Could not load the first home section" }
                    changeScreen { current ->
                        val loaded = current.asLoaded()
                        if (selected in loaded.browseSections) loaded
                        else loaded.copy(browseSections = loaded.browseSections + (selected to emptyList()))
                    }
                }
            }
        }
        // Both children publish independently. Only show a whole-screen error if neither could load.
        joinAll(featuredJob, genresJob)
        if (featuredOk && genresOk && sectionOk && source.pluginId == pluginManager.selectedMetadataPlugin.value?.pluginId) {
            warmUpdated[source.pluginId] = TimeSource.Monotonic.markNow()
        }
        if (!featuredOk && !genresOk && state.value !is HomeScreenState.Data) {
            state.value = HomeScreenState.Error(error?.message ?: getString(Res.string.common_unknown_error), source.pluginId)
        }
    }

    fun selectGenre(genreId: String) {
        val currentState = state.value
        val source = pluginManager.selectedMetadataPlugin.value ?: return
        if (currentState is HomeScreenState.Data && currentState.providerId == source.pluginId) {
            if (currentState.selectedGenreId == genreId) return
            publish(currentState.asLoaded().copy(selectedGenreId = genreId))
            genreLoad?.cancel()
            if (currentState.browseSections[genreId] == null) {
                genreLoad = viewModelScope.launch {
                    try {
                        val result = repository.list(genreId, source = source)
                        changeScreen { before ->
                            if (before !is HomeScreenState.Data || before.providerId != source.pluginId) before else before.asLoaded().copy(
                                browseSections = before.browseSections + (genreId to result?.items.orEmpty()),
                                paginationStrategies = before.paginationStrategies + (genreId to result?.nextPagination))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.w(e) { "Could not load the selected home section" }
                        changeScreen { before ->
                            if (before !is HomeScreenState.Data || before.providerId != source.pluginId || genreId in before.browseSections) before
                            else before.asLoaded().copy(browseSections = before.browseSections + (genreId to emptyList()))
                        }
                    }
                }
            }
        }
    }

    suspend fun loadMoreData(providerId: String? = null) {
        initialLoad?.join()
        val current = state.value as? HomeScreenState.Data.Loaded ?: return
        val source = pluginManager.selectedMetadataPlugin.value ?: return
        if (current.providerId != source.pluginId || (providerId != null && providerId != source.pluginId)) return
        val genreId = current.selectedGenreId ?: return
        val cursor = current.paginationStrategies[genreId] ?: return
        val pending = current.toLoadingMore()
        state.value = pending
        try {
            val result = repository.list(genreId, cursor, source)
            if (pluginManager.selectedMetadataPlugin.value !== source || state.value !== pending) return
            val existing = current.browseSections[genreId].orEmpty()
            val more = result?.items.orEmpty()
            if (more.isNotEmpty()) paginated += source.pluginId to genreId
            publish(current.copy(
                browseSections = current.browseSections + (genreId to (existing + more)),
                paginationStrategies = current.paginationStrategies + (genreId to result?.nextPagination?.takeUnless { it == cursor }),
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            logger.e(e) { "Failed to load more home screen data" }
        } finally {
            if (state.value === pending) publish(current)
        }
    }

    private val _mixVersion = MutableStateFlow(0)
    internal val mixVersion = _mixVersion.asStateFlow()

    fun refresh() {
        warmUpdated.clear()
        _mixVersion.update { it + 1 }
        val source = pluginManager.selectedMetadataPlugin.value
        if (source != null) {
            paginated.removeAll { it.first == source.pluginId }
            requestInitial(reset = false, clearCache = true, source = source)
        }
        warmRevision.update { it + 1 }
    }
}
