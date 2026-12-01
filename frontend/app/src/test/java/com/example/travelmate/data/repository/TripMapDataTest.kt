package com.example.travelmate.data.repository

import com.example.travelmate.data.repository.TripMapData.Point
import com.example.travelmate.data.repository.TripMapData.Source
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.map.statusText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class TripMapDataTest {
    private fun stop(id: String, place: String? = null, lat: Double? = null, lng: Double? = null) =
        TripStop(id, "Biển Mỹ Khê", "", 0, placeId = place, latitude = lat, longitude = lng)

    private fun row(stop: TripStop) = TripMapData.Stop(stop, 0, "2026-12-01", true)
    private fun trip(vararg stops: TripStop) = ManualTrip("trip", "Trip", "da_nang", "Đà Nẵng", "2026-12-01", "2026-12-04",
        0, 1, "", emptyList(), "", stops.toList())
    private fun place(id: String) = CatalogPlace(id, "Same", "", "", "r", "", "VN", 16.1, 108.2,
        "https://example.org/source", "2026-01-01")

    @Test fun noPinForOriginInvalidPairsOrUnknownBundledTitleEvenWithCityDestination() {
        listOf(null to 3.0, 2.0 to null, Double.NaN to 0.0, 0.0 to Double.POSITIVE_INFINITY,
            -90.001 to 180.0, 90.0 to -180.001, 0.0 to -0.0).forEach { (lat, lng) ->
            assertNull(Point.from(lat, lng))
            val stops = TripMapData.timeline(trip(stop("custom_a", lat = lat, lng = lng)), emptyMap(), false, -1, "2026-12-01")
            val preview = TripMapData.preview(stops, { error("No catalog reference") }, { id ->
                assertEquals("custom_a", id) // never 'my_khe' or 'da_nang'
                null
            })
            assertTrue(preview.points.isEmpty())
            assertEquals(1, preview.stops.size)
            assertFalse(preview.loading)
        }
        assertNotNull(Point.from(0.0, -180.0))
        assertNotNull(Point.from(-90.0, 0.0))
    }

    @Test fun snapshotWinsThenVerifiedCacheThenExplicitScopedLocalMetadataById() {
        val requestedCache = mutableListOf<String>()
        val requestedLocal = mutableListOf<String>()
        val preview = TripMapData.preview(listOf(
            row(stop("one", "catalog:x", 10.0, 11.0)), row(stop("two", "catalog:x", 99.0, 22.0)),
            row(stop("three", "my_khe")), row(stop("four", "user_saved"))
        ), { id -> requestedCache += id; place(id) }, { id ->
            requestedLocal += id
            if (id == "user_saved") Point(1.0, 2.0) else null
        })
        assertEquals(listOf("x"), requestedCache)
        assertEquals(listOf("my_khe", "user_saved"), requestedLocal)
        assertEquals(listOf(Source.SNAPSHOT, Source.CATALOG_CACHE, null, Source.SAVED_PLACE), preview.stops.map { it.source })
        assertEquals(listOf(Point(10.0, 11.0), Point(16.1, 108.2), Point(1.0, 2.0)), preview.points)
    }

    @Test fun legacyCatalogLookupDeduplicatesRequestsNotStopsAndNeverMergesCoordinates() = runBlocking {
        val preview = TripMapData.preview(listOf(row(stop("a", "catalog:x", 8.0, null)), row(stop("b", "catalog:x"))),
            { place("wrong-row") }, { error("Prefer verified catalog") })
        assertTrue(preview.loading)
        val calls = mutableListOf<String>()
        val result = TripMapData.resolve(preview, { id -> calls += id; place(id) }, { error("Not needed") })
        assertEquals(listOf("x"), calls)
        assertEquals(listOf("a", "b"), result.stops.map { it.stop.id })
        assertEquals(listOf(Point(16.1, 108.2), Point(16.1, 108.2)), result.points)
        assertEquals(0, result.failed)
        assertFalse(result.loading)
    }

    @Test fun failureKeepsSnapshotAndCacheAndOnlyAllowsAnExactNamespacedLocalFallback() = runBlocking {
        val ids = listOf("cached", "offline", "deleted", "wrong", "unverified", "invalid")
        val preview = TripMapData.preview(ids.map { row(stop(it, "catalog:$it")) } + row(stop("snapshot", lat = 2.0, lng = 3.0)),
            { if (it == "cached") place(it) else null }, { error("Wait for catalog") })
        val localRequests = mutableListOf<String>()
        val result = TripMapData.resolve(preview, { id -> when (id) {
            "offline" -> throw IOException()
            "deleted" -> throw FileNotFoundException()
            "wrong" -> place("cached")
            "unverified" -> place(id).copy(verifiedOn = "")
            "invalid" -> place(id).copy(latitude = 0.0, longitude = 0.0)
            else -> error("Unexpected fetch: $id")
        } }, { id -> localRequests += id; if (id == "catalog:offline") Point(4.0, 5.0) else null })
        assertFalse(result.loading)
        assertEquals(4, result.failed)
        assertEquals(1, result.cached)
        assertEquals(listOf(Point(16.1, 108.2), Point(4.0, 5.0), Point(2.0, 3.0)), result.points)
        assertEquals(ids.drop(1).map { "catalog:$it" }, localRequests)
        assertFalse(result.stops.first { it.stop.id == "deleted" }.lookupFailed)
    }

    @Test fun plannedAndConfirmedTimelinesOrderRepeatedOccurrencesWithoutInventingVisits() {
        val t = trip(stop("later", "catalog:x", 3.0, 4.0).copy(day = 1), stop("confirmed", "catalog:x", 1.0, 2.0),
            stop("unknown").copy(time = "05:00"), stop("planned", "catalog:x", 6.0, 7.0).copy(time = "06:00"))
        val visits = mapOf("confirmed" to "2026-12-03", "unknown" to null, "later" to "2026-12-02", "deleted" to null)
        fun timeline(trip: ManualTrip, visitedOnly: Boolean, day: Int = -1, today: String = "2026-12-01") =
            TripMapData.timeline(trip, visits, visitedOnly, day, today)
        val live = timeline(t, false)
        assertEquals(listOf("unknown", "planned", "confirmed", "later"), live.map { it.stop.id })
        assertFalse(live[1].visited)
        assertEquals(listOf("confirmed"), timeline(t, true, 2).map { it.stop.id })
        val confirmed = timeline(t.copy(endedOn = "2026-12-03"), false)
        assertEquals(listOf("unknown", "later", "confirmed"), confirmed.map { it.stop.id })
        assertEquals(confirmed, timeline(t, false, today = "2026-12-05"))
        assertEquals(listOf(Point(3.0, 4.0), Point(1.0, 2.0)), TripMapData.preview(confirmed, { null }, { null }).points)
        assertTrue(TripMapData.timeline(t.copy(endedOn = "2026-12-01"), emptyMap(), false, -1, "2026-12-01").isEmpty())
    }

    @Test(expected = CancellationException::class) fun cancellationIsNotShownAsAnOfflineOrEmptyRoute(): Unit = runBlocking {
        val preview = TripMapData.preview(listOf(row(stop("a", "catalog:x"))), { null }, { null })
        TripMapData.resolve(preview, { throw CancellationException("replaced") }, { null })
        Unit
    }

    @Test fun endedRouteNeverLooksUpUnconfirmedOrOffDayStopsEvenWhenTitlesMatch() = runBlocking {
        val t = trip(stop("visited", "catalog:shown"), stop("planned", "catalog:unvisited"),
            stop("other_day", "catalog:off_day")).copy(endedOn = "2026-12-02")
        val rows = TripMapData.timeline(t, mapOf("visited" to null, "other_day" to "2026-12-02"),
            visitedOnly = false, selectedDay = 0, today = "2026-12-02")
        val preview = TripMapData.preview(rows, { id -> assertEquals("shown", id); null }, { error("Not a local place") })
        val route = TripMapData.resolve(preview, { id -> assertEquals("shown", id); place(id) }, { error("Not needed") })
        assertEquals(listOf("visited"), route.stops.map { it.stop.id })
        assertEquals(listOf(Point(16.1, 108.2)), route.points)
    }

    @Test fun stableIdsHandleBlankNullAndMalformedCatalogReferencesWithoutDoublePrefixing() {
        val t = trip(
            stop("custom_already", place = "null"),
            stop("plain_id", place = "   "),
            stop("empty_catalog", place = "catalog:   "),
            stop("", place = null)
        )
        val rows = TripMapData.timeline(t, emptyMap(), false, -1, "2026-12-01")
        val requestedLocal = mutableListOf<String>()
        val preview = TripMapData.preview(rows, { error("No valid catalog id") }, { id ->
            requestedLocal += id
            null
        })
        assertEquals(listOf("custom_already", "custom_plain_id"), requestedLocal)
        assertFalse(preview.loading)
        assertTrue(preview.points.isEmpty())
        assertEquals(4, preview.stops.size)
    }

    @Test fun unverifiedCacheOrMissingSourceUrlFallsThroughToCatalogResolveAndBatchesOverFour() = runBlocking {
        val ids = listOf("p1", "p2", "p3", "p4", "p5", "p6")
        val stops = ids.map { row(stop("s_$it", "catalog:$it")) }
        val preview = TripMapData.preview(stops, { id ->
            when (id) {
                "p1" -> place(id).copy(verifiedOn = "invalid-date")
                "p2" -> place(id).copy(sourceUrl = "  ")
                "p3" -> place("other_id")
                else -> null
            }
        }, { error("Wait for resolve") })
        assertTrue(preview.loading)
        assertEquals(ids, preview.stops.mapNotNull { it.pendingCatalogId })

        val fetched = mutableListOf<String>()
        val resolved = TripMapData.resolve(preview, { id ->
            fetched += id
            place(id).copy(latitude = 10.0 + ids.indexOf(id), longitude = 105.0)
        }, { null })
        assertEquals(ids, fetched.sorted())
        assertFalse(resolved.loading)
        assertEquals(0, resolved.failed)
        assertEquals(ids.indices.map { Point(10.0 + it, 105.0) }, resolved.points)
        assertTrue(resolved.stops.all { it.source == Source.CATALOG })
    }

    @Test fun duplicateVisitsAndIdenticalCoordinatesStayDistinctInChronologicalOrder() {
        val t = trip(
            stop("visit_two", "catalog:x", 16.1, 108.2).copy(day = 0, time = "14:00"),
            stop("visit_one", "catalog:x", 16.1, 108.2).copy(day = 0, time = "08:00"),
            stop("visit_tie_first", "catalog:x", 16.1, 108.2).copy(day = 1, time = "09:00"),
            stop("visit_tie_second", "catalog:x", 16.1, 108.2).copy(day = 1, time = "09:00")
        )
        val visits = mapOf(
            "visit_one" to "2026-12-01",
            "visit_two" to "2026-12-01",
            "visit_tie_first" to "2026-12-02",
            "visit_tie_second" to "2026-12-02"
        )
        val confirmed = TripMapData.timeline(t, visits, visitedOnly = true, selectedDay = -1, today = "2026-12-02")
        val route = TripMapData.preview(confirmed, { null }, { null })
        assertEquals(listOf("visit_one", "visit_two", "visit_tie_first", "visit_tie_second"), route.stops.map { it.stop.id })
        assertEquals(4, route.points.size)
        assertEquals(listOf(0, 0, 1, 1), route.stops.map { it.day })
    }

    @Test fun outOfRangeOrInvalidVisitDatesFallBackToPlannedDayAndRespectSelectedDayFilter() {
        val t = trip(
            stop("moved", lat = 16.0, lng = 108.0).copy(day = 0, time = "08:00"),
            stop("before_start", lat = 16.1, lng = 108.1).copy(day = 1, time = "09:00"),
            stop("after_end", lat = 16.2, lng = 108.2).copy(day = 2, time = "10:00"),
            stop("bad_date", lat = 16.3, lng = 108.3).copy(day = 3, time = "11:00")
        )
        val visits = mapOf(
            "moved" to "2026-12-03",
            "before_start" to "2026-11-30",
            "after_end" to "2026-12-05",
            "bad_date" to "not-a-date"
        )
        val allConfirmed = TripMapData.timeline(t, visits, visitedOnly = true, selectedDay = -1, today = "2026-12-01")
        assertEquals(listOf("before_start", "moved", "after_end", "bad_date"), allConfirmed.map { it.stop.id })
        assertEquals(listOf(1, 2, 2, 3), allConfirmed.map { it.day })
        assertEquals(listOf("2026-12-02", "2026-12-03", "2026-12-03", "2026-12-04"), allConfirmed.map { it.date })
        assertTrue(TripMapData.timeline(t, visits, visitedOnly = true, selectedDay = 0, today = "2026-12-01").isEmpty())
        assertEquals(listOf("moved", "after_end"), TripMapData.timeline(t, visits, visitedOnly = true, selectedDay = 2, today = "2026-12-01").map { it.stop.id })
    }

    @Test fun routeStatusTextAndRetryFlagReportReadFailuresAndEmptyStatesDistinctly() {
        assertEquals("Đang tải các điểm dừng…", (null as TripMapData.Route?).statusText(visitedOnly = true))

        val emptyConfirmed = TripMapData.Route(emptyList())
        assertFalse(emptyConfirmed.canRetry)
        assertEquals("Chưa ghi nhận điểm dừng đã ghé trong lựa chọn này.", emptyConfirmed.statusText(visitedOnly = true))
        assertEquals("Không có điểm dừng trong lựa chọn này.", emptyConfirmed.statusText(visitedOnly = false))

        val failedReadEmpty = TripMapData.Route(emptyList(), readFailed = true)
        assertTrue(failedReadEmpty.canRetry)
        assertEquals("Không thể tải dữ liệu vị trí điểm dừng.", failedReadEmpty.statusText(visitedOnly = true))

        val partialReadError = TripMapData.Route(
            listOf(row(stop("ok", lat = 16.0, lng = 108.0)).copy(point = Point(16.0, 108.0), source = Source.SNAPSHOT)),
            readFailed = true
        )
        assertTrue(partialReadError.canRetry)
        assertEquals("Không thể tải đầy đủ vị trí điểm dừng.", partialReadError.statusText(visitedOnly = true))

        val mixed = TripMapData.Route(
            listOf(
                row(stop("cached", "catalog:c")).copy(point = Point(16.1, 108.2), source = Source.CATALOG_CACHE),
                row(stop("failed", "catalog:f")).copy(lookupFailed = true),
                row(stop("missing")),
                row(stop("pending", "catalog:p")).copy(pendingCatalogId = "p")
            )
        )
        assertTrue(mixed.canRetry)
        assertEquals(
            "Đang tra cứu vị trí từ danh mục… Không tải được vị trí danh mục cho 1 điểm dừng. 1 điểm dừng chưa có tọa độ. 1 ghim từ danh mục đã lưu đệm.",
            mixed.statusText(visitedOnly = true)
        )
    }
}
