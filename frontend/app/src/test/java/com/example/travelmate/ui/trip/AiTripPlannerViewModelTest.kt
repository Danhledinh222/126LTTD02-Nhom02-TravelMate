package com.example.travelmate.ui.trip

import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.toTripStop
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Generation
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Interest
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Pace
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Preferences
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Regions
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Source
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AiTripPlannerViewModelTest {

    @Test
    fun regionsLoadDeduplicateErrorAndExplicitRetry() = runBlocking {
        var calls = 0
        val vm = AiTripPlannerViewModel(
            scopeKey = "guest",
            currentScope = { "guest" },
            source = Source(
                regions = { forceRefresh ->
                    calls++
                    when (calls) {
                        1 -> throw IOException("offline")
                        else -> {
                            assertTrue(forceRefresh)
                            listOf(
                                CatalogRegion("da_nang", "Đà Nẵng", "VN"),
                                CatalogRegion("da_nang", "Đà Nẵng trùng", "VN"),
                                CatalogRegion("hue", "Huế", "VN")
                            )
                        }
                    }
                },
                generate = { _, _, _, _, _, _ -> emptyList() }
            ),
            testScope = this
        )

        assertEquals(Regions.Idle, vm.regions.value)
        vm.loadRegions()
        yield()
        assertEquals(Regions.Failed, vm.regions.value)

        // Non-forced load after failure must not auto-retry on recreation.
        vm.loadRegions()
        yield()
        assertEquals(1, calls)
        assertEquals(Regions.Failed, vm.regions.value)

        vm.loadRegions(forceRefresh = true)
        yield()
        val ready = vm.regions.value as Regions.Ready
        assertEquals(listOf("da_nang", "hue"), ready.items.map(CatalogRegion::id))
        assertEquals("Đà Nẵng", vm.region("da_nang")?.name)
        assertNull(vm.region("missing"))

        // Ready state is retained without refetching unless explicitly forced.
        vm.loadRegions()
        yield()
        assertEquals(2, calls)
    }

    @Test
    fun generateMapsRawRegionPaceInterestsAndPreservesGatewayStops() = runBlocking {
        data class Request(
            val regionId: String,
            val days: Int,
            val people: Int,
            val budget: Long,
            val pace: String,
            val interests: List<String>
        )

        val requests = mutableListOf<Request>()
        val returnedStops = listOf(
            place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 0, time = "09:00"),
            place("cho_han", "Chợ Hàn", "food").toTripStop().copy(day = 2, time = "15:30")
        )
        val vm = AiTripPlannerViewModel(
            scopeKey = "guest",
            currentScope = { "guest" },
            source = Source(
                regions = { emptyList() },
                generate = { regionId, days, people, budget, pace, interests ->
                    requests += Request(regionId, days, people, budget, pace, interests)
                    returnedStops
                }
            ),
            testScope = this
        )

        val prefs = Preferences(
            region = CatalogRegion("da_nang", "Đà Nẵng", "VN"),
            start = "2026-12-10",
            end = "2026-12-12",
            people = 2,
            budget = 4_500_000L,
            travelType = "Cặp đôi",
            pace = Pace.RELAXED,
            interests = listOf(Interest.BEACH, Interest.FOOD)
        )

        vm.generate(prefs)
        yield()

        assertEquals(
            listOf(Request("da_nang", 3, 2, 4_500_000L, "relaxed", listOf("beach", "food"))),
            requests
        )
        val ready = vm.generation.value as Generation.Ready
        val draft = ready.draft
        assertEquals("catalog:da_nang", draft.destinationId)
        assertEquals("Đà Nẵng", draft.destinationName)
        assertEquals("Thong thả", draft.pace)
        assertEquals(listOf("Biển", "Ẩm thực"), draft.interests)
        assertEquals(returnedStops, draft.stops)
        assertEquals(listOf(0, 2), draft.stops.map(TripStop::day))
        assertNull(TripStore.validationError(draft))

        val decoded = requireNotNull(TripStore.decode(TripStore.encode(draft)))
        assertEquals("catalog:da_nang", decoded.destinationId)
        assertEquals(listOf("catalog:my_khe", "catalog:cho_han"), decoded.stops.map(TripStop::placeId))
        assertEquals(listOf(0, 2), decoded.stops.map(TripStop::day))
    }

    @Test
    fun generateRejectsInvalidStopsSurfacesGatewayErrorsAndIgnoresDuplicateWhileRunning() = runBlocking {
        val gate = CompletableDeferred<List<TripStop>>()
        var attempt = 0
        val vm = AiTripPlannerViewModel(
            scopeKey = "guest",
            currentScope = { "guest" },
            source = Source(
                regions = { emptyList() },
                generate = { _, _, _, _, _, _ ->
                    attempt++
                    when (attempt) {
                        1 -> emptyList()
                        2 -> listOf(TripStop(title = "Unverified", category = "Biển", image = 0, placeId = "legacy_id"))
                        3 -> listOf(place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 5, time = "09:00"))
                        4 -> throw IOException("Dịch vụ lập lịch trình AI hiện chưa sẵn sàng.")
                        else -> gate.await()
                    }
                }
            ),
            testScope = this
        )
        val prefs = samplePrefs()

        // 1. Empty stop list rejected
        vm.generate(prefs)
        yield()
        assertTrue(vm.generation.value is Generation.Failed)
        vm.clearGeneration()

        // 2. Unverified stop without catalog: namespace rejected
        vm.generate(prefs)
        yield()
        assertTrue(vm.generation.value is Generation.Failed)
        vm.clearGeneration()

        // 3. Out-of-range stop day rejected by draft validation
        vm.generate(prefs)
        yield()
        assertTrue(vm.generation.value is Generation.Failed)
        vm.clearGeneration()

        // 4. Localized IOException message surfaced directly
        vm.generate(prefs)
        yield()
        assertEquals(Generation.Failed("Dịch vụ lập lịch trình AI hiện chưa sẵn sàng."), vm.generation.value)
        vm.clearGeneration()

        // 5. Duplicate generate call while already Running is ignored
        vm.generate(prefs)
        vm.generate(prefs)
        assertEquals(Generation.Running, vm.generation.value)
        gate.complete(listOf(place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 0, time = "09:00")))
        yield()
        assertEquals(5, attempt)
        assertTrue(vm.generation.value is Generation.Ready)
    }

    @Test
    fun cancelDropsInFlightResultWithoutEmittingReady() = runBlocking {
        val gate = CompletableDeferred<List<TripStop>>()
        val vm = AiTripPlannerViewModel(
            scopeKey = "guest",
            currentScope = { "guest" },
            source = Source(
                regions = { emptyList() },
                generate = { _, _, _, _, _, _ -> gate.await() }
            ),
            testScope = this
        )

        vm.generate(samplePrefs())
        yield()
        assertEquals(Generation.Running, vm.generation.value)

        vm.clearGeneration()
        assertEquals(Generation.Idle, vm.generation.value)

        gate.complete(listOf(place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 0, time = "09:00")))
        yield()
        assertEquals(Generation.Idle, vm.generation.value)
    }

    @Test
    fun scopeChangeCancelsInFlightRequestAndBlocksFurtherCalls() = runBlocking {
        var activeScope = "guest"
        val gate = CompletableDeferred<List<TripStop>>()
        var generateCalls = 0
        var regionCalls = 0
        val vm = AiTripPlannerViewModel(
            scopeKey = "guest",
            currentScope = { activeScope },
            source = Source(
                regions = {
                    regionCalls++
                    listOf(CatalogRegion("da_nang", "Đà Nẵng", "VN"))
                },
                generate = { _, _, _, _, _, _ ->
                    generateCalls++
                    gate.await()
                }
            ),
            testScope = this
        )

        vm.generate(samplePrefs())
        yield()
        assertEquals(Generation.Running, vm.generation.value)

        activeScope = "uid_other_account"
        gate.complete(listOf(place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 0, time = "09:00")))
        yield()

        assertEquals(Generation.ScopeChanged, vm.generation.value)
        assertFalse(vm.checkScope())

        vm.clearGeneration()
        assertEquals(Generation.ScopeChanged, vm.generation.value)

        vm.generate(samplePrefs())
        vm.loadRegions(forceRefresh = true)
        yield()
        assertEquals(1, generateCalls)
        assertEquals(0, regionCalls)
    }

    private fun samplePrefs() = Preferences(
        region = CatalogRegion("da_nang", "Đà Nẵng", "VN"),
        start = "2026-12-10",
        end = "2026-12-11",
        people = 2,
        budget = 3_000_000L,
        travelType = "Cặp đôi",
        pace = Pace.BALANCED,
        interests = listOf(Interest.BEACH)
    )

    private fun place(id: String, name: String, category: String) = CatalogPlace(
        id = id,
        name = name,
        description = "Mô tả",
        category = category,
        regionId = "da_nang",
        regionName = "Đà Nẵng",
        countryCode = "VN",
        latitude = 16.05,
        longitude = 108.24,
        sourceUrl = "https://example.org",
        verifiedOn = "2026-11-29"
    )
}
