package org.spotube.spotube.modules.home

import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult

internal sealed interface CatalogWarmResult {
    data object SignedOut : CatalogWarmResult
    data class Ready(
        val featured: List<MetadataBrowseItem>,
        val genres: List<MetadataBrowseGenre>,
        val genreId: String?,
        val page: PaginationResult<MetadataBrowseSection>?,
    ) : CatalogWarmResult
}

/** Don't discard pages a listener has already browsed, or undo a newer genre selection. */
internal fun mergeWarmCatalog(
    providerId: String,
    stored: HomeScreenState.Data.Loaded?,
    refreshed: CatalogWarmResult.Ready,
    paginatedGenres: Set<String>,
): HomeScreenState.Data.Loaded {
    val old = stored?.takeIf { it.providerId == providerId }
    val valid = refreshed.genres.mapTo(hashSetOf()) { it.id }
    val selected = old?.selectedGenreId?.takeIf { it in valid } ?: refreshed.genreId?.takeIf { it in valid }
    val sections = old?.browseSections.orEmpty().filterKeys { it in valid }
    val cursors = old?.paginationStrategies.orEmpty().filterKeys { it in valid }
    val genre = refreshed.genreId
    val page = refreshed.page
    val replace = genre != null && page != null && genre in valid && genre !in paginatedGenres
    return HomeScreenState.Data.Loaded(
        refreshed.featured,
        refreshed.genres,
        selected,
        if (replace) sections + (checkNotNull(genre) to checkNotNull(page).items) else sections,
        if (replace) cursors + (checkNotNull(genre) to checkNotNull(page).nextPagination) else cursors,
        providerId,
    )
}
