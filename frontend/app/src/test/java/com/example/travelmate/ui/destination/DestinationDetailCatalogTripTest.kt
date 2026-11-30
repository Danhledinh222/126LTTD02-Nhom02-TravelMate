package com.example.travelmate.ui.destination

import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.ManualTrip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.FileNotFoundException

class DestinationDetailCatalogTripTest {
    private val place = CatalogPlace(
        id = "my_khe", name = "Bãi biển từ danh mục", description = "Mô tả đã xác minh",
        category = "beach", regionId = "da_nang", regionName = "Khu vực danh mục", countryCode = "VN",
        latitude = 16.08, longitude = 108.26, sourceUrl = "https://example.org/source",
        verifiedOn = "2026-11-29", imageUrl = "https://example.org/catalog.jpg"
    )

    @Test
    fun cacheMissFetchesExactCatalogIdAndPreservesItsMetadata() = runBlocking {
        val requests = mutableListOf<String>()
        val resolved = resolveCatalogDetail(place.id, false, { null }) { id -> requests.add(id); place }
        assertEquals(listOf("my_khe"), requests)
        assertEquals(place, resolved)
        assertEquals(place.savedStateId, resolved.toTripStop().placeId)
    }

    @Test
    fun detailDoesNotSubstituteWhenCatalogReturnsWrongIdOrNotFound() {
        assertThrows(IOException::class.java) {
            runBlocking { resolveCatalogDetail(place.id, false, { null }) { place.copy(id = "other") } }
        }
        assertThrows(FileNotFoundException::class.java) {
            runBlocking { resolveCatalogDetail(place.id, false, { null }) { throw FileNotFoundException(it) } }
        }
    }

    @Test
    fun editorSelectionDistinguishesSameRawIdAndSameTitleFromCatalogStop() {
        val catalogStop = place.toTripStop()
        val legacyStop = catalogStop.copy(placeId = place.id)
        val sameTitleWithoutId = legacyStop.copy(placeId = null)
        val differentCatalogStop = place.copy(id = "different").toTripStop()
        assertFalse(catalogStop.matchesStopSelection(legacyStop))
        assertFalse(legacyStop.matchesStopSelection(catalogStop))
        assertFalse(catalogStop.matchesStopSelection(sameTitleWithoutId))
        assertFalse(catalogStop.matchesStopSelection(differentCatalogStop))
        assertTrue(catalogStop.matchesStopSelection(catalogStop.copy(title = "Tên đã đổi")))
        assertNull(legacyStop.catalogPlaceId)
    }

    @Test
    fun catalogIntentSeedCannotCarryInvalidCoordinatesIntoAStop() {
        for ((lat, lon) in listOf(0.0 to 0.0, Double.NaN to 108.0, 16.0 to 181.0)) {
            val seed = place.copy(latitude = lat, longitude = lon).toTripSeed()
            assertNull(seed.latitude)
            assertNull(seed.longitude)
            val restored = seed.copy(latitude = 12.0, longitude = null).stop()
            assertNull(restored.latitude)
            assertNull(restored.longitude)
        }
    }

    @Test
    fun draftRoundTripKeepsStoredCatalogRegionAndStop() {
        val seed = place.toTripSeed()
        val region = seed.destination()
        val stop = seed.stop().copy(day = 1)
        assertEquals(place.latitude, requireNotNull(stop.latitude), 0.0)
        assertEquals(place.longitude, requireNotNull(stop.longitude), 0.0)
        val draft = ManualTrip(
            name = "Chuyến đi danh mục", destinationId = region.id, destinationName = region.name,
            startDate = "2026-12-01", endDate = "2026-12-02", budget = 3_000_000, people = 1,
            travelType = "Một mình", interests = emptyList(), pace = "Cân bằng", stops = listOf(stop)
        )
        val restored = requireNotNull(TripStore.decode(TripStore.encode(draft)))
        assertEquals("catalog:da_nang", restored.destinationId)
        assertEquals("Khu vực danh mục", restored.editorDestination().name)
        assertEquals(stop, restored.stops.single())
        assertEquals(place.id, restored.stops.single().catalogPlaceId)
    }

    @Test
    fun overlengthCatalogIdsAreRejectedRatherThanTruncated() {
        val prefixLength = CatalogPlace.SAVED_STATE_PREFIX.length
        val longestValidPlace = place.copy(id = "a".repeat(120 - prefixLength))
        assertNull(longestValidPlace.toTripStop().catalogTripIdError())
        val tooLong = longestValidPlace.copy(id = longestValidPlace.id + "b")
        val stop = tooLong.toTripStop()
        assertEquals(tooLong.savedStateId, stop.placeId)
        assertTrue(stop.catalogTripIdError()?.contains("Mã địa điểm") == true)
        val seed = place.copy(regionId = "r".repeat(100 - prefixLength + 1)).toTripSeed()
        val region = seed.destination()
        val trip = ManualTrip(
            name = place.name, destinationId = region.id, destinationName = region.name,
            startDate = "2026-12-01", endDate = "2026-12-02", budget = 3_000_000, people = 1,
            travelType = "Một mình", interests = emptyList(), pace = "Cân bằng", stops = listOf(seed.stop())
        )
        assertEquals(CatalogPlace.SAVED_STATE_PREFIX + seed.regionId, trip.destinationId)
        assertTrue(trip.catalogTripIdError()?.contains("Mã khu vực") == true)
    }

    @Test
    fun descriptionFitsTripLimitWithoutCuttingUnicodeOrChangingIdentity() {
        val longPlace = place.copy(description = "a".repeat(1999) + "🌴" + "b".repeat(2000))
        val stop = longPlace.toTripStop()
        assertEquals("a".repeat(1999), stop.description)
        assertEquals(longPlace.savedStateId, stop.placeId)
    }
}
