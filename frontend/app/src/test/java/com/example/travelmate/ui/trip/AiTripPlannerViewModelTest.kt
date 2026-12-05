package com.example.travelmate.ui.trip

import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.remote.PlannerDraft
import com.example.travelmate.data.remote.PlannerOrigin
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
            scopeKey = TEST_SCOPE,
            currentScope = { TEST_SCOPE },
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
                generate = { _, _, _, _, _, _ -> error("Generation must not be called while loading regions") }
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
    fun generateMapsRawRegionPaceInterestsAndPreservesGatewayDraftAndSelectsCover() = runBlocking {
        data class Request(
            val regionId: String,
            val days: Int,
            val people: Int,
            val budget: Long,
            val pace: String,
            val interests: List<String>
        )

        val requests = mutableListOf<Request>()
        val selectedCover = "https://images.example.org/cho_han.jpg"
        val returnedStops = listOf(
            place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 0, time = "09:00", imageUrl = "  "),
            place("cho_han", "Chợ Hàn", "food").toTripStop().copy(day = 2, time = "15:30", imageUrl = selectedCover),
            place("son_tra", "Sơn Trà", "nature").toTripStop().copy(
                day = 2, time = "17:00", imageUrl = "https://images.example.org/son_tra.jpg"
            )
        )
        val returnedDraft = PlannerDraft(PlannerOrigin.CATALOG, returnedStops, openDays = listOf(1))
        val vm = AiTripPlannerViewModel(
            scopeKey = TEST_SCOPE,
            currentScope = { TEST_SCOPE },
            source = Source(
                regions = { emptyList() },
                generate = { regionId, days, people, budget, pace, interests ->
                    requests += Request(regionId, days, people, budget, pace, interests)
                    returnedDraft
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
        assertEquals(PlannerOrigin.CATALOG, ready.origin)
        assertEquals(listOf(1), ready.openDays)
        val draft = ready.draft
        assertEquals(selectedCover, draft.coverImageUrl)
        assertEquals("catalog:da_nang", draft.destinationId)
        assertEquals("Đà Nẵng", draft.destinationName)
        assertEquals("Thong thả", draft.pace)
        assertEquals(listOf("Biển", "Ẩm thực"), draft.interests)
        assertEquals(returnedStops, draft.stops)
        assertEquals(listOf(0, 2, 2), draft.stops.map(TripStop::day))
        assertNull(TripStore.validationError(draft))

        val decoded = requireNotNull(TripStore.decode(TripStore.encode(draft)))
        assertEquals("catalog:da_nang", decoded.destinationId)
        assertEquals(listOf("catalog:my_khe", "catalog:cho_han", "catalog:son_tra"), decoded.stops.map(TripStop::placeId))
        assertEquals(listOf(0, 2, 2), decoded.stops.map(TripStop::day))
        assertEquals(selectedCover, decoded.coverImageUrl)
    }

    @Test
    fun generatePreservesBothOriginsAndExactOpenDaysIncludingEmptyMetadata() = runBlocking {
        for (origin in listOf(PlannerOrigin.GEMINI, PlannerOrigin.CATALOG)) {
            val sparse = sampleDraft(origin)
            val complete = sparse.copy(
                stops = sparse.stops + place("cho_han", "Chợ Hàn", "food").toTripStop().copy(day = 1, time = "14:30"),
                openDays = emptyList()
            )
            for (returned in listOf(sparse, complete)) {
                var calls = 0
                val vm = AiTripPlannerViewModel(
                    scopeKey = TEST_SCOPE,
                    currentScope = { TEST_SCOPE },
                    source = Source(
                        regions = { emptyList() },
                        generate = { _, _, _, _, _, _ ->
                            calls++
                            returned
                        }
                    ),
                    testScope = this
                )

                vm.generate(samplePrefs())
                yield()
                val ready = vm.generation.value as Generation.Ready
                assertEquals(origin, ready.origin)
                assertEquals(returned.openDays, ready.openDays)
                assertEquals(returned.stops, ready.draft.stops)
                assertNull(ready.draft.coverImageUrl)
                assertNull(TripStore.validationError(ready.draft))

                // A retained ready result must not regenerate on another call after recreation.
                vm.generate(samplePrefs())
                yield()
                assertEquals(1, calls)
                assertEquals(ready, vm.generation.value)
            }
        }
    }

    @Test
    fun generateRejectsInvalidStopsSurfacesGatewayErrorsAndIgnoresDuplicateWhileRunning() = runBlocking {
        val gate = CompletableDeferred<PlannerDraft>()
        var attempt = 0
        val vm = AiTripPlannerViewModel(
            scopeKey = TEST_SCOPE,
            currentScope = { TEST_SCOPE },
            source = Source(
                regions = { emptyList() },
                generate = { _, _, _, _, _, _ ->
                    attempt++
                    when (attempt) {
                        1 -> PlannerDraft(PlannerOrigin.GEMINI, emptyList(), openDays = listOf(0, 1))
                        2 -> PlannerDraft(
                            PlannerOrigin.GEMINI,
                            listOf(TripStop(title = "Unverified", category = "Biển", image = 0, placeId = "legacy_id")),
                            openDays = listOf(1)
                        )
                        3 -> PlannerDraft(
                            PlannerOrigin.GEMINI,
                            listOf(place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 5, time = "09:00")),
                            openDays = listOf(0, 1)
                        )
                        4 -> throw IOException("Dịch vụ lập lịch trình AI hiện chưa sẵn sàng.")
                        else -> gate.await()
                    }
                }
            ),
            testScope = this
        )
        val prefs = samplePrefs()
        val invalidStops = Generation.Failed("Không nhận được lịch trình hợp lệ từ máy chủ. Vui lòng thử lại hoặc tự lên lịch trình.")

        // 1. Empty stop list rejected
        vm.generate(prefs)
        yield()
        assertEquals(invalidStops, vm.generation.value)
        vm.clearGeneration()

        // 2. Unverified stop without catalog: namespace rejected
        vm.generate(prefs)
        yield()
        assertEquals(invalidStops, vm.generation.value)
        vm.clearGeneration()

        // 3. Out-of-range stop day rejected by draft validation
        vm.generate(prefs)
        yield()
        assertEquals(invalidStops, vm.generation.value)
        vm.clearGeneration()

        // 4. Localized IOException message surfaced directly
        vm.generate(prefs)
        yield()
        assertEquals(Generation.Failed("Dịch vụ lập lịch trình AI hiện chưa sẵn sàng."), vm.generation.value)
        vm.clearGeneration()

        // 5. Duplicate generate call while already Running is ignored
        vm.generate(prefs)
        yield()
        vm.generate(prefs)
        assertEquals(Generation.Running, vm.generation.value)
        assertEquals(5, attempt)
        val returned = sampleDraft()
        gate.complete(returned)
        yield()
        assertEquals(5, attempt)
        val ready = vm.generation.value as Generation.Ready
        assertEquals(returned.stops, ready.draft.stops)
        assertEquals(returned.origin, ready.origin)
        assertEquals(returned.openDays, ready.openDays)
    }

    @Test
    fun cancelDropsInFlightResultWithoutEmittingReady() = runBlocking {
        val gate = CompletableDeferred<PlannerDraft>()
        val vm = AiTripPlannerViewModel(
            scopeKey = TEST_SCOPE,
            currentScope = { TEST_SCOPE },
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

        gate.complete(sampleDraft())
        yield()
        assertEquals(Generation.Idle, vm.generation.value)
    }

    @Test
    fun scopeChangeCancelsInFlightRequestAndBlocksFurtherCalls() = runBlocking {
        var activeScope = TEST_SCOPE
        val gate = CompletableDeferred<PlannerDraft>()
        var generateCalls = 0
        var regionCalls = 0
        val vm = AiTripPlannerViewModel(
            scopeKey = TEST_SCOPE,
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
        gate.complete(sampleDraft())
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

    private fun sampleDraft(origin: PlannerOrigin = PlannerOrigin.GEMINI) = PlannerDraft(
        origin = origin,
        stops = listOf(place("my_khe", "Biển Mỹ Khê", "beach").toTripStop().copy(day = 0, time = "09:00")),
        openDays = listOf(1)
    )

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

    private companion object {
        // Synthetic account scope only; these tests never authenticate or initialize Firebase.
        const val TEST_SCOPE = "uid_test_planner_account"
    }
}
