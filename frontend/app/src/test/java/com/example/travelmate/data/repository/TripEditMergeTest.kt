package com.example.travelmate.data.repository

import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEditMergeTest {
    private fun stop(
        id: String,
        title: String,
        day: Int = 0,
        cost: Long = 100_000L,
        imageUrl: String? = null
    ) = TripStop(
        id = id,
        title = title,
        category = "Tham quan",
        image = 0,
        cost = cost,
        day = day,
        time = "09:00",
        imageUrl = imageUrl
    )

    private fun trip(
        id: String = "trip-1",
        name: String = "Chuyến đi gốc",
        budget: Long = 5_000_000L,
        coverImageUrl: String? = null,
        stops: List<TripStop>
    ) = ManualTrip(
        id = id,
        name = name,
        destinationId = "da_nang",
        destinationName = "Đà Nẵng",
        startDate = "2026-12-01",
        endDate = "2026-12-03",
        budget = budget,
        people = 2,
        travelType = "Cặp đôi",
        interests = listOf("Biển"),
        pace = "Cân bằng",
        stops = stops,
        coverImageUrl = coverImageUrl
    )

    @Test
    fun mergePreservesConcurrentServerUpdatesAndAppliesOnlyEditorChanges() {
        val base = trip(
            name = "Đà Nẵng",
            budget = 4_000_000L,
            stops = listOf(stop("s1", "Biển Mỹ Khê"), stop("s2", "Bà Nà Hills"))
        )
        // Server concurrently updated budget and appended stop s3
        val latest = trip(
            name = "Đà Nẵng",
            budget = 6_500_000L,
            coverImageUrl = "https://cdn.example.com/server-cover.jpg",
            stops = listOf(stop("s1", "Biển Mỹ Khê"), stop("s2", "Bà Nà Hills"), stop("s3", "Cầu Rồng"))
        )
        // Editor renamed trip, removed s2, updated s1 imageUrl, and added s4
        val draft = trip(
            name = "Đà Nẵng cuối tuần",
            budget = 4_000_000L,
            stops = listOf(
                stop("s1", "Biển Mỹ Khê", imageUrl = "https://cdn.example.com/s1.jpg"),
                stop("s4", "Chùa Linh Ứng")
            )
        )

        val merged = TripEditMerge.apply(base, draft, latest)
        assertNotNull(merged)
        merged!!

        assertEquals("Đà Nẵng cuối tuần", merged.name)
        assertEquals(6_500_000L, merged.budget)
        assertEquals("https://cdn.example.com/server-cover.jpg", merged.coverImageUrl)
        assertEquals(listOf("s1", "s3", "s4"), merged.stops.map { it.id })
        assertEquals("https://cdn.example.com/s1.jpg", merged.stops.first { it.id == "s1" }.imageUrl)
    }

    @Test
    fun coordinatesMergeAsOnePairAndStayWithTheirPlace() {
        val original = stop("s1", "Stop").copy(placeId = "catalog:one", latitude = 10.0, longitude = 20.0)
        val server = original.copy(latitude = 12.0, longitude = 21.0)
        fun merge(edited: TripStop) = requireNotNull(TripEditMerge.apply(
            trip(stops = listOf(original)), trip(stops = listOf(edited)), trip(stops = listOf(server))
        )).stops.single()
        val unrelated = merge(original.copy(time = "12:30"))
        assertEquals(12.0 to 21.0, unrelated.latitude to unrelated.longitude)
        val edited = merge(original.copy(placeId = "custom_1", longitude = 19.0))
        assertEquals("custom_1", edited.placeId)
        assertEquals(10.0 to 19.0, edited.latitude to edited.longitude)
        val invalid = merge(original.copy(longitude = null))
        assertEquals(null to null, invalid.latitude to invalid.longitude)
    }

    @Test
    fun unrelatedEditPreservesAreaCoverAndDistinctPhotosForSharedPlaceIdOccurrences() {
        val first = stop("occ-1", "Điểm lượt 1", day = 0, imageUrl = "https://cdn.example.com/occ-1.jpg")
            .copy(placeId = "shared_place", latitude = 16.051, longitude = 108.221)
        val second = stop("occ-2", "Điểm lượt 2", day = 1, imageUrl = "https://cdn.example.com/occ-2.jpg")
            .copy(placeId = "shared_place", latitude = 16.079, longitude = 108.249)
        val base = trip(
            name = "Chuyến đi gốc",
            stops = listOf(first, second)
        ).copy(
            destinationId = "saved_area",
            destinationName = "Khu vực đã lưu",
            coverImageUrl = "https://cdn.example.com/cover.jpg"
        )
        val draft = base.copy(name = "Chuyến đi đã đổi tên", budget = 7_000_000L)

        val merged = requireNotNull(TripEditMerge.apply(base, draft, base))
        assertEquals("Chuyến đi đã đổi tên", merged.name)
        assertEquals(7_000_000L, merged.budget)
        assertEquals("saved_area", merged.destinationId)
        assertEquals("Khu vực đã lưu", merged.destinationName)
        assertEquals("https://cdn.example.com/cover.jpg", merged.coverImageUrl)
        assertEquals(listOf(first, second), merged.stops)
    }

    @Test
    fun mergeReturnsNullWhenEditedStopWasDeletedOnServer() {
        val base = trip(stops = listOf(stop("s1", "Biển Mỹ Khê"), stop("s2", "Bà Nà Hills")))
        val latest = trip(stops = listOf(stop("s1", "Biển Mỹ Khê")))
        val draft = trip(stops = listOf(stop("s1", "Biển Mỹ Khê"), stop("s2", "Bà Nà Hills VIP")))

        assertNull(TripEditMerge.apply(base, draft, latest))
    }

    @Test
    fun preserveExpensesUnlinksDeletedStopsAndKeepsSurvivingStopLinks() {
        val stops = listOf(stop("s1", "A"), stop("s3", "C"))
        val expenses = listOf(
            ExpenseItem("Vé A", 50_000L, "2026-12-01", id = "e1", stopId = "s1"),
            ExpenseItem("Vé B đã xóa", 75_000L, "2026-12-01", id = "e2", stopId = "s2"),
            ExpenseItem("Chi tiêu chung", 200_000L, "2026-12-01", id = "e3", stopId = null)
        )

        val result = TripEditMerge.preserveExpenses(expenses, stops)
        assertEquals("s1", result[0].stopId)
        assertNull(result[1].stopId)
        assertNull(result[2].stopId)
    }

    @Test
    fun tripScopeIsolatesFirebaseUidsFromEachOtherAndFromNonFirebaseScopes() {
        val uid1 = FirebaseSession.Identity.Online("firebase-uid-1", "a@example.com", "A")
        val uid2 = FirebaseSession.Identity.Online("firebase-uid-2", "b@example.com", "B")
        val key1 = TripScope.key(uid1)
        val key2 = TripScope.key(uid2)

        assertTrue(key1.startsWith("uid_"))
        assertTrue(key2.startsWith("uid_"))
        assertNotEquals(key1, key2)
        assertFalse(key1.contains(uid1.uid))
        assertEquals(key1, TripScope.key(uid1.copy(email = "renamed@example.com", name = "Renamed")))

        assertTrue(TripScope.matches(key1, uid1))
        assertTrue(TripScope.matches(key2, uid2))
        assertFalse(TripScope.matches(key2, uid1))
        assertFalse(TripScope.matches(key1, uid2))
        assertFalse(TripScope.matches("signed_out", uid1))
        assertFalse(TripScope.matches("demo", uid1))
        assertFalse(TripScope.matches(null, uid1))
    }

    @Test
    fun signedOutScopeNeverMatchesPersistedTripsIncludingNullScope() {
        val signedOut = FirebaseSession.Identity.SignedOut
        val onlineKey = TripScope.key(FirebaseSession.Identity.Online("firebase-uid-1", "a@example.com", "A"))

        assertEquals("signed_out", TripScope.key(signedOut))
        for (scope in listOf(null, "", "signed_out", "demo", onlineKey)) {
            assertFalse("Signed-out identity must not read scope $scope", TripScope.matches(scope, signedOut))
        }
    }

    @Test
    fun debugDemoScopeMatchesOnlyDemoAndLegacyNullScope() {
        val demo = FirebaseSession.Identity.Demo("Minh")
        val onlineKey = TripScope.key(FirebaseSession.Identity.Online("firebase-uid-1", "a@example.com", "A"))

        assertEquals("demo", TripScope.key(demo))
        assertTrue(TripScope.matches("demo", demo))
        assertTrue(TripScope.matches(null, demo))
        assertFalse(TripScope.matches("signed_out", demo))
        assertFalse(TripScope.matches(onlineKey, demo))
    }
}
