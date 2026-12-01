package com.example.travelmate.ui.map

import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CatalogMapDataTest {
    private fun samplePlace(
        id: String,
        name: String = "Place $id",
        category: String = "nature",
        regionName: String = "Hà Nội",
        latitude: Double = 21.0285,
        longitude: Double = 105.8542,
        distanceKm: Double? = null
    ) = CatalogPlace(
        id = id,
        name = name,
        description = "Mô tả $name",
        category = category,
        regionId = "ha_noi",
        regionName = regionName,
        countryCode = "VN",
        latitude = latitude,
        longitude = longitude,
        sourceUrl = "https://example.com/$id",
        verifiedOn = "2026-11-29",
        imageUrl = "https://example.com/$id.jpg",
        imageSourceUrl = null,
        imageCredit = null,
        imageLicense = null,
        distanceKm = distanceKm
    )

    @Test
    fun normalizeIds_trimsDropsBlanksAndPreservesOrder() {
        assertEquals(
            listOf("hoan_kiem", "ho_tay", "my_khe"),
            CatalogMapData.normalizeIds(listOf("  hoan_kiem ", "", "   ", "ho_tay", "hoan_kiem", "my_khe"))
        )
    }

    @Test
    fun hasValidCoordinates_rejectsNullNaNInfinityAndOutOfBounds() {
        assertTrue(CatalogMapData.hasValidCoordinates(21.0285, 105.8542))
        assertTrue(CatalogMapData.hasValidCoordinates(-90.0, 180.0))
        assertFalse(CatalogMapData.hasValidCoordinates(0.0, 0.0))
        assertTrue(CatalogMapData.hasValidCoordinates(0.0, 105.8542))
        assertFalse(CatalogMapData.hasValidCoordinates(null, 105.8542))
        assertFalse(CatalogMapData.hasValidCoordinates(21.0285, null))
        assertFalse(CatalogMapData.hasValidCoordinates(Double.NaN, 105.8542))
        assertFalse(CatalogMapData.hasValidCoordinates(21.0285, Double.POSITIVE_INFINITY))
        assertFalse(CatalogMapData.hasValidCoordinates(90.1, 105.8542))
        assertFalse(CatalogMapData.hasValidCoordinates(21.0285, -180.1))
    }

    @Test
    fun load_usesCacheFirstFetchesMissingAndPreservesCallerOrder() = runBlocking {
        val fetchedIds = mutableListOf<String>()
        val p1 = samplePlace("p1")
        val p2 = samplePlace("p2")
        val p3 = samplePlace("p3")

        val result = CatalogMapData.load(
            ids = listOf(" p2 ", "p1", "p3", "p1"),
            cachedPlace = { id -> if (id == "p1") p1 else null },
            fetchPlace = { id ->
                fetchedIds.add(id)
                when (id) {
                    "p2" -> p2
                    "p3" -> p3
                    else -> error("unexpected $id")
                }
            }
        )

        assertEquals(listOf("p2", "p1", "p3"), result.places.map { it.id })
        assertEquals(0, result.failedCount)
        assertEquals(listOf("p2", "p3"), fetchedIds)
    }

    @Test
    fun load_reportsPartialAndTotalFailuresCleanly() = runBlocking {
        val p1 = samplePlace("p1")

        val partial = CatalogMapData.load(
            ids = listOf("p1", "p2", "p3"),
            cachedPlace = { null },
            fetchPlace = { id ->
                if (id == "p1") p1 else throw IOException("network down")
            }
        )
        assertEquals(listOf("p1"), partial.places.map { it.id })
        assertEquals(2, partial.failedCount)

        val totalFailure = CatalogMapData.load(
            ids = listOf("p1", "p2"),
            cachedPlace = { null },
            fetchPlace = { throw IOException("timeout") }
        )
        assertTrue(totalFailure.places.isEmpty())
        assertEquals(2, totalFailure.failedCount)
    }

    @Test
    fun load_forceRefreshIgnoresCache() = runBlocking {
        val cached = samplePlace("p1", name = "Old")
        val fresh = samplePlace("p1", name = "Fresh")

        val result = CatalogMapData.load(
            ids = listOf("p1"),
            cachedPlace = { cached },
            fetchPlace = { fresh },
            forceRefresh = true
        )

        assertEquals(1, result.places.size)
        assertEquals("Fresh", result.places.first().name)
        assertEquals(0, result.failedCount)
    }

    @Test
    fun availableFiltersAndFilterPlaces_supportCatalogCategories() {
        val places = listOf(
            samplePlace("1", category = "culture"),
            samplePlace("2", category = "beach"),
            samplePlace("3", category = "food"),
            samplePlace("4", category = "museum")
        )

        val filters = CatalogMapData.availableFilters(places)
        assertEquals(
            listOf(
                "Tất cả" to "ALL",
                "Biển" to "beach",
                "Ẩm thực" to "food",
                "Văn hóa" to "culture",
                "Bảo tàng" to "museum"
            ),
            filters
        )

        assertEquals(4, CatalogMapData.filterPlaces(places, "ALL").size)
        assertEquals(listOf("2"), CatalogMapData.filterPlaces(places, "beach").map { it.id })
        assertEquals(listOf("1"), CatalogMapData.filterPlaces(places, "CULTURE").map { it.id })
    }

    @Test
    fun resultsSubtitle_countsOnlyFilteredStripEntriesAndTheirRegions() {
        val places = listOf(
            samplePlace("1", category = "food", regionName = "Cần Thơ"),
            samplePlace("2", category = "food", regionName = "Cần Thơ"),
            samplePlace("3", category = "culture", regionName = "Hà Nội")
        )
        fun subtitle(filter: String) = CatalogMapData.resultsSubtitle(
            CatalogMapData.filterPlaces(places, filter).map { it.regionName }
        )
        assertEquals("3 địa điểm", subtitle("ALL"))
        assertEquals("Cần Thơ · 2 địa điểm", subtitle("food"))
        assertEquals("0 địa điểm", subtitle("nature"))
        assertEquals("2 địa điểm", CatalogMapData.resultsSubtitle(listOf(null, null)))
    }

    @Test
    fun formattingHelpers_buildCleanMetaDistanceAndQuery() {
        val near = samplePlace("1", name = "Hồ Hoàn Kiếm", category = "nature", regionName = "Hà Nội", distanceKm = 0.42)
        val far = samplePlace("2", name = "Bãi biển Mỹ Khê", category = "beach", regionName = "Đà Nẵng", distanceKm = 3.75)

        assertEquals("Thiên nhiên · Hà Nội", CatalogMapData.placeMeta(near))
        assertEquals("Cách 420 m", CatalogMapData.formatDistance(near.distanceKm))
        assertEquals("Cách 3.8 km", CatalogMapData.formatDistance(far.distanceKm))
        assertNull(CatalogMapData.formatDistance(-1.0))
        assertEquals("Cách 420 m · Hà Nội", CatalogMapData.placeSubline(near))
        assertEquals("Hồ Hoàn Kiếm, Hà Nội", CatalogMapData.locationQuery(near))
    }
}
