package com.example.travelmate.ui.trip

import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.catalogPlaceId
import com.example.travelmate.ui.destination.editorDestination
import com.example.travelmate.ui.destination.toTripStop
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch.Criteria
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch.Status
import com.example.travelmate.ui.explore.DiscoveryCategory
import com.example.travelmate.ui.explore.DiscoveryRegion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ManualTripCatalogTest {
    @Test
    fun regionsLoadErrorRetryEmptyAndSearchMatch() = runBlocking {
        var calls = 0
        val catalog = ManualTripCatalog(
            scope = this,
            fetchRegions = { forceRefresh ->
                calls++
                when (calls) {
                    1 -> throw IOException("offline")
                    2 -> listOf(
                        CatalogRegion("da_nang", "Đà Nẵng", "VN"),
                        CatalogRegion("da_nang", "Đà Nẵng trùng", "VN"),
                        CatalogRegion("ha_noi", "Hà Nội", "VN")
                    )
                    else -> {
                        assertTrue(forceRefresh)
                        emptyList()
                    }
                }
            },
            fetchPlaces = { _, page -> CatalogPage(emptyList(), page, 20, false) }
        )

        assertEquals(ManualTripCatalog.RegionsState.Idle, catalog.regions.value)
        catalog.loadRegions()
        yield()
        assertEquals(ManualTripCatalog.RegionsState.Error, catalog.regions.value)

        // Recreation without forceRefresh must not auto-retry a failed region load.
        catalog.loadRegions()
        yield()
        assertEquals(1, calls)
        assertEquals(ManualTripCatalog.RegionsState.Error, catalog.regions.value)

        catalog.loadRegions(forceRefresh = true)
        yield()
        val ready = catalog.regions.value as ManualTripCatalog.RegionsState.Ready
        assertEquals(listOf("da_nang", "ha_noi"), ready.regions.map(CatalogRegion::id))
        assertEquals(listOf("da_nang"), ready.regions.matchingManualRegions("da nang").map(CatalogRegion::id))
        assertEquals(listOf("ha_noi"), ready.regions.matchingManualRegions("hanoi").map(CatalogRegion::id))
        assertTrue(ready.regions.matchingManualRegions("phu quoc").isEmpty())

        // Ready state is retained across non-forced loadRegions calls, and forceRefresh can yield empty.
        catalog.loadRegions()
        yield()
        assertEquals(2, calls)
        catalog.loadRegions(forceRefresh = true)
        yield()
        assertEquals(ManualTripCatalog.RegionsState.Ready(emptyList()), catalog.regions.value)
    }

    @Test
    fun stopsPaginateDeduplicateAndRetryWithoutLosingExistingRows() = runBlocking {
        val requests = mutableListOf<Pair<Criteria, Int>>()
        val catalog = ManualTripCatalog(
            scope = this,
            fetchRegions = { emptyList() },
            fetchPlaces = { criteria, page ->
                requests += criteria to page
                when (requests.size) {
                    1 -> CatalogPage(listOf(place("my_khe", "Biển Mỹ Khê")), page, 1, true)
                    2 -> throw IOException("timeout")
                    3 -> CatalogPage(
                        listOf(
                            place("my_khe", "Biển Mỹ Khê"),
                            place("son_tra", "Bán đảo Sơn Trà")
                        ),
                        page,
                        1,
                        false
                    )
                    else -> CatalogPage(emptyList(), page, 20, false)
                }
            }
        )

        val dest = CatalogRegion("da_nang", "Đà Nẵng", "VN").toManualDestination()
        catalog.browseStops(dest, "  biển  ", DiscoveryCategory.BEACH)
        assertEquals(Status.LOADING, catalog.places.value?.status)
        yield()
        assertEquals(Status.READY, catalog.places.value?.status)
        assertEquals(listOf("my_khe"), catalog.places.value?.places?.map(CatalogPlace::id))
        assertEquals(2, catalog.places.value?.nextPage)

        catalog.loadMoreStops()
        yield()
        assertEquals(Status.ERROR, catalog.places.value?.status)
        assertEquals(listOf("my_khe"), catalog.places.value?.places?.map(CatalogPlace::id))

        catalog.retryStops()
        yield()
        assertEquals(Status.READY, catalog.places.value?.status)
        assertEquals(listOf("my_khe", "son_tra"), catalog.places.value?.places?.map(CatalogPlace::id))
        assertNull(catalog.places.value?.nextPage)

        // Empty result for a different category succeeds distinctly from error.
        catalog.browseStops(dest, "", DiscoveryCategory.FOOD)
        yield()
        assertEquals(Status.READY, catalog.places.value?.status)
        assertTrue(catalog.places.value!!.places.isEmpty())
    }

    @Test
    fun browseStopsPreservesStateAcrossRecreationAndSwitchesOnCriteriaChange() = runBlocking {
        val deferred = CompletableDeferred<CatalogPage>()
        var calls = 0
        val catalog = ManualTripCatalog(
            scope = this,
            fetchRegions = { emptyList() },
            fetchPlaces = { criteria, page ->
                calls++
                if (calls == 1) deferred.await()
                else CatalogPage(listOf(place(criteria.region?.id ?: "nationwide", "Kết quả")), page, 20, false)
            }
        )

        val daNang = CatalogRegion("da_nang", "Đà Nẵng", "VN").toManualDestination()
        val hoiAn = CatalogRegion("hoi_an", "Hội An", "VN").toManualDestination()
        val legacyDaNang = TripDestination("da_nang", "Đà Nẵng", 0, "")

        // Legacy destination must browse nationwide rather than inferring a catalog region.
        assertNull(legacyDaNang.explicitCatalogRegionId())
        assertEquals(Criteria(query = "biển", category = DiscoveryCategory.BEACH, region = null),
            stopCriteria(legacyDaNang, " biển ", DiscoveryCategory.BEACH))
        assertEquals(Criteria(query = "", category = null, region = DiscoveryRegion("da_nang", "Đà Nẵng")),
            stopCriteria(daNang, "", null))

        // Recreation while in flight or errored must not restart/retry automatically.
        catalog.browseStops(daNang, "", null)
        catalog.browseStops(daNang, "", null)
        assertEquals(Status.LOADING, catalog.places.value?.status)
        deferred.complete(CatalogPage(listOf(place("my_khe", "Biển Mỹ Khê")), 1, 20, false))
        yield()
        assertEquals(1, calls)

        // Changing criteria triggers a fresh search.
        catalog.browseStops(hoiAn, "", null)
        yield()
        assertEquals(2, calls)
        assertEquals(listOf("hoi_an"), catalog.places.value?.places?.map(CatalogPlace::id))
    }

    @Test
    fun sameTitleIdsAreIsolatedAndCustomIdentitySurvivesDraftRoundTrip() {
        val catalogPlace = place("my_khe", "Biển Mỹ Khê")
        val catalogStop = catalogPlace.toTripStop()
        val otherCatalogStop = catalogPlace.copy(id = "my_khe_north").toTripStop()
        val legacyStop = catalogStop.copy(placeId = "my_khe")
        val customStop = TripStop(title = "Biển Mỹ Khê", category = "Biển", image = 0, cost = 0L)
            .withLocalPlaceIdentity()

        assertTrue(customStop.placeId!!.startsWith("custom_"))
        assertSame(catalogStop, listOf(legacyStop, customStop, otherCatalogStop, catalogStop).selectedCatalogStop(catalogPlace))
        assertNull(listOf(legacyStop, customStop, otherCatalogStop).selectedCatalogStop(catalogPlace))

        val trip = ManualTrip(
            name = "Chuyến đi thử nghiệm",
            destinationId = "",
            destinationName = "",
            startDate = "2026-12-01",
            endDate = "2026-12-03",
            budget = 3_000_000L,
            people = 2,
            travelType = "Bạn bè",
            interests = emptyList(),
            pace = "Cân bằng",
            stops = listOf(customStop, catalogStop)
        )
        val encoded = TripStore.encode(trip)
        assertNull(TripStore.decode(encoded))
        val restored = requireNotNull(TripStore.decodeEditorState(encoded))
        assertEquals("", restored.destinationId)
        assertEquals(customStop.placeId, restored.stops[0].placeId)
        assertNull(restored.stops[0].catalogPlaceId)
        assertEquals("catalog:my_khe", restored.stops[1].placeId)
        assertEquals("my_khe", restored.stops[1].catalogPlaceId)
    }

    @Test
    fun editorRestoresTheSavedAreaRatherThanLookingUpALegacyId() {
        val trip = ManualTrip(name = "My trip", destinationId = "da_nang", destinationName = "My saved area",
            startDate = "2026-12-01", endDate = "2026-12-02", budget = 100L, people = 1,
            travelType = "", interests = emptyList(), pace = "", stops = listOf(TripStop(title = "My stop", category = "", image = 0)))
        val restored = requireNotNull(TripStore.decode(TripStore.encode(trip)))
        val area = restored.editorDestination()
        assertEquals(trip.destinationId, area.id)
        assertEquals(trip.destinationName, area.name)
        assertTrue(area.image == 0 || area.image == com.example.travelmate.R.drawable.bg_place_placeholder)
        assertNull(area.explicitCatalogRegionId())
        assertEquals(trip.stops, restored.stops)
    }

    @Test
    fun scheduleNewStopsOnlyTouchesNewlySelectedSuggestions() {
        val existing = TripStop(id = "s1", title = "Cũ", category = "Biển", image = 0, day = 2, time = "19:45")
        val custom = TripStop(id = "s2", title = "Tùy chỉnh", category = "Khác", image = 0, day = 1, time = "07:15")
            .withLocalPlaceIdentity()
        val added1 = place("p1", "Mới 1").toTripStop().copy(id = "s3")
        val added2 = place("p2", "Mới 2").toTripStop().copy(id = "s4")

        val scheduled = listOf(existing, custom, added1, added2).scheduleNewStops(setOf("s3", "s4"), days = 3)
        assertEquals(2 to "19:45", scheduled[0].day to scheduled[0].time)
        assertEquals(1 to "07:15", scheduled[1].day to scheduled[1].time)
        assertEquals(0 to "08:30", scheduled[2].day to scheduled[2].time)
        assertEquals(1 to "08:30", scheduled[3].day to scheduled[3].time)
    }

    @Test
    fun unknownCatalogCostIsNotFreeWhileZeroCostLegacyOrCustomRemainsFree() {
        val catalogZero = place("my_khe", "Biển Mỹ Khê").toTripStop()
        val legacyZero = TripStop(title = "Biển Mỹ Khê", category = "Biển", image = 0, cost = 0L, placeId = "my_khe")
        val customZero = TripStop(title = "Tự do", category = "Khác", image = 0, cost = 0L).withLocalPlaceIdentity()
        val customPaid = TripStop(title = "Ăn tối", category = "Ẩm thực", image = 0, cost = 150_000L).withLocalPlaceIdentity()

        assertTrue(catalogZero.hasUnknownCatalogCost)
        assertEquals(UNKNOWN_PLANNED_COST, catalogZero.plannedCostLabel())
        assertFalse(legacyZero.hasUnknownCatalogCost)
        assertEquals("Miễn phí", legacyZero.plannedCostLabel())
        assertFalse(customZero.hasUnknownCatalogCost)
        assertEquals("Miễn phí", customZero.plannedCostLabel())
        assertFalse(customPaid.hasUnknownCatalogCost)
        assertTrue(customPaid.plannedCostLabel().contains("150"))

        assertNull(listOf(catalogZero, customPaid).plannedCostTotal())
        assertEquals(150_000L, listOf(legacyZero, customZero, customPaid).plannedCostTotal())
        assertEquals(0L, listOf(legacyZero, customZero).plannedCostTotal())
    }

    private fun place(id: String, name: String) = CatalogPlace(
        id = id,
        name = name,
        description = "Mô tả",
        category = "beach",
        regionId = "da_nang",
        regionName = "Đà Nẵng",
        countryCode = "VN",
        latitude = 16.05,
        longitude = 108.24,
        sourceUrl = "https://example.org",
        verifiedOn = "2026-11-29"
    )
}
