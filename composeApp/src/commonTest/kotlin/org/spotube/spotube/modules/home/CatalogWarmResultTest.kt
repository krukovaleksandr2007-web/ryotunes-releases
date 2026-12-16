package org.spotube.spotube.modules.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy

class CatalogWarmResultTest {
    private val first = MetadataBrowseGenre("first", "First")
    private val other = MetadataBrowseGenre("other", "Other")
    private val old = MetadataBrowseSection("Old", items = emptyList())
    private val new = MetadataBrowseSection("New", items = emptyList())
    private val oldCursor = PaginationStrategy.Offset(40, 20)
    private val newCursor = PaginationStrategy.Offset(20, 20)
    private val stored = HomeScreenState.Data.Loaded(emptyList(), listOf(first, other), other.id,
        mapOf(first.id to listOf(old), other.id to listOf(old)), mapOf(first.id to oldCursor), "spotify")
    private val response = CatalogWarmResult.Ready(emptyList(), listOf(first, other), first.id,
        PaginationResult(listOf(new), 40, newCursor))

    @Test fun inactiveCatalogGetsAnIndependentFirstScreen() {
        val result = mergeWarmCatalog("youtube", stored, response, emptySet())
        assertEquals("youtube", result.providerId)
        assertEquals(first.id, result.selectedGenreId)
        assertEquals(listOf(new), result.browseSections[first.id])
        assertNull(result.browseSections[other.id])
    }

    @Test fun refreshPreservesCurrentGenreAndPreviouslyLoadedPages() {
        val result = mergeWarmCatalog("spotify", stored, response, setOf(first.id))
        assertEquals(other.id, result.selectedGenreId)
        assertEquals(listOf(old), result.browseSections[first.id])
        assertEquals(oldCursor, result.paginationStrategies[first.id])
    }

    @Test fun refreshReplacesOnlyTheFirstPageAndItsCursor() {
        val result = mergeWarmCatalog("spotify", stored, response, emptySet())
        assertEquals(other.id, result.selectedGenreId)
        assertEquals(listOf(old), result.browseSections[other.id])
        assertEquals(listOf(new), result.browseSections[first.id])
        assertEquals(newCursor, result.paginationStrategies[first.id])
    }

    @Test fun missingResponsePageDoesNotEraseTheCachedPage() {
        val result = mergeWarmCatalog("spotify", stored, response.copy(page = null), emptySet())
        assertEquals(stored.browseSections, result.browseSections)
        assertEquals(stored.paginationStrategies, result.paginationStrategies)
    }

    @Test fun removedGenreNoLongerAppearsInTheCache() {
        val result = mergeWarmCatalog("spotify", stored, response.copy(genres = listOf(first)), emptySet())
        assertEquals(first.id, result.selectedGenreId)
        assertNull(result.browseSections[other.id])
    }
}
