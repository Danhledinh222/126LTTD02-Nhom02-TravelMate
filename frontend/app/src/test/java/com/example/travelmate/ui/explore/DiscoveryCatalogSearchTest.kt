package com.example.travelmate.ui.explore

import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch.Criteria
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch.Status
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DiscoveryCatalogSearchTest {
    @Test fun legacyAndCatalogCategoriesHonorAllCategoriesOverride() {
        assertEquals(listOf("beach", "nature", "food", "culture"),
            (0..3).map { DiscoveryCategory.fromLaunch(false, null, it)?.code })
        assertEquals(DiscoveryCategory.BEACH, DiscoveryCategory.fromLaunch(false, null, -5))
        assertEquals(DiscoveryCategory.CULTURE, DiscoveryCategory.fromLaunch(false, null, 99))
        assertEquals(DiscoveryCategory.FOOD, DiscoveryCategory.fromLaunch(false, "food", 0))
        assertEquals(DiscoveryCategory.CULTURE, DiscoveryCategory.fromLaunch(false, "  CuLtUrE  ", 0))
        assertNull(DiscoveryCategory.fromLaunch(false, "unknown", 0))
        assertNull(DiscoveryCategory.fromLaunch(true, null, 2))
        assertNull(DiscoveryCategory.fromLaunch(true, "nature", 0))
    }

    @Test fun criteriaNormalizedTrimsAndCapsQueryLength() {
        val raw = "  " + "a".repeat(DiscoveryCatalogSearch.MAX_QUERY_LENGTH + 25) + "  "
        val normalized = Criteria(query = raw).normalized()
        assertEquals(DiscoveryCatalogSearch.MAX_QUERY_LENGTH, normalized.query.length)
        assertEquals("a".repeat(DiscoveryCatalogSearch.MAX_QUERY_LENGTH), normalized.query)
    }

    @Test fun debouncedSubmitCoalescesRapidQueriesAndImmediateSubmitOverridesDebounce() = runBlocking {
        val queries = mutableListOf<String>()
        val search = DiscoveryCatalogSearch(this) { criteria, page ->
            queries += criteria.query
            CatalogPage(listOf(place(criteria.query)), page, 20, false)
        }
        search.submit(Criteria(query = "n"), debounce = true)
        search.submit(Criteria(query = "nha"), debounce = true)
        search.submit(Criteria(query = "nha trang"), debounce = false)
        yield()
        assertEquals(listOf("nha trang"), queries)
        assertEquals("nha trang", search.state.value?.places?.single()?.id)
    }

    @Test fun sameCriteriaIgnoredWhenReadyAndRetriedWhenErrored() = runBlocking {
        var attempts = 0
        val search = DiscoveryCatalogSearch(this) { _, page ->
            if (++attempts == 1) throw IOException("offline")
            CatalogPage(listOf(place("ok")), page, 20, false)
        }
        val criteria = Criteria(query = "huế")
        search.submit(criteria)
        yield()
        assertEquals(Status.ERROR, search.state.value?.status)

        search.submit(criteria)
        yield()
        assertEquals(Status.READY, search.state.value?.status)
        assertEquals(2, attempts)

        search.submit(criteria)
        yield()
        assertEquals(2, attempts)
    }

    @Test fun nextPageRetryRetainsRowsAndFiltersAndStopsAfterLastPage() = runBlocking {
        val criteria = Criteria("hồ", DiscoveryCategory.NATURE, DiscoveryRegion("ha_noi", "Hà Nội"))
        val calls = mutableListOf<Pair<Criteria, Int>>()
        val search = DiscoveryCatalogSearch(this) { filters, page ->
            calls += filters to page
            when (calls.size) {
                1 -> CatalogPage(listOf(place("first")), page, 2, true)
                2 -> throw IOException("offline")
                else -> CatalogPage(listOf(place("first"), place("second")), page, 2, false)
            }
        }
        search.submit(criteria.copy(query = "  hồ  "))
        assertEquals(Status.LOADING, search.state.value?.status)
        yield()
        search.loadNext()
        search.loadNext() // Ignore double taps while the request is pending.
        yield()
        assertEquals(Status.ERROR, search.state.value?.status)
        assertEquals(listOf("first"), search.state.value?.places?.map { it.id })
        search.retry()
        yield()
        assertEquals(listOf("first", "second"), search.state.value?.places?.map { it.id })
        assertNull(search.state.value?.nextPage)
        search.loadNext()
        yield()
        assertEquals(listOf(criteria to 1, criteria to 2, criteria to 2), calls)
    }

    @Test fun supersededPageCannotAppendToNewNationwideSearch() = runBlocking {
        val pendingPage = CompletableDeferred<Unit>()
        var cancelled = false
        val search = DiscoveryCatalogSearch(this) { criteria, page ->
            if (page == 2) {
                try { pendingPage.await() } finally { cancelled = true }
            }
            CatalogPage(listOf(place(criteria.region?.id ?: "nationwide")), page, 1, true)
        }
        search.submit(Criteria(region = DiscoveryRegion("hn", "Hà Nội")))
        yield()
        search.loadNext()
        yield()
        search.submit(Criteria())
        assertTrue(search.state.value!!.places.isEmpty())
        pendingPage.complete(Unit)
        yield()
        assertTrue(cancelled)
        assertEquals(listOf("nationwide"), search.state.value?.places?.map { it.id })
        assertEquals(2, search.state.value?.nextPage)
    }

    @Test fun firstPageFailureAndSuccessfulEmptySearchAreDifferentStates() = runBlocking {
        var attempts = 0
        val search = DiscoveryCatalogSearch(this) { _, page ->
            assertEquals(1, page)
            if (++attempts == 1) throw IOException("offline")
            CatalogPage(emptyList(), page, 20, false)
        }
        search.submit(Criteria())
        yield()
        assertEquals(Status.ERROR, search.state.value?.status)
        search.retry()
        yield()
        assertEquals(Status.READY, search.state.value?.status)
        assertTrue(search.state.value!!.places.isEmpty())
        assertNull(search.state.value?.nextPage)
    }

    private fun place(id: String) = CatalogPlace(
        id, id, "", "nature", "hn", "Hà Nội", "VN", 21.0, 105.0, "", ""
    )
}
