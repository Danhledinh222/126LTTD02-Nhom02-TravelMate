package com.example.travelmate.ui.destination

import com.example.travelmate.domain.model.CatalogPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogDetailFormatterTest {
    @Test
    fun hasValidCoordinates_rejectsNonFiniteAndOutOfBounds() {
        assertTrue(CatalogDetailFormatter.hasValidCoordinates(21.028889, 105.8525))
        assertTrue(CatalogDetailFormatter.hasValidCoordinates(-90.0, 180.0))
        assertFalse(CatalogDetailFormatter.hasValidCoordinates(Double.NaN, 105.85))
        assertFalse(CatalogDetailFormatter.hasValidCoordinates(21.0, Double.POSITIVE_INFINITY))
        assertFalse(CatalogDetailFormatter.hasValidCoordinates(90.0001, 105.85))
        assertFalse(CatalogDetailFormatter.hasValidCoordinates(21.0, -180.0001))
    }

    @Test
    fun buildGeoMapUri_formatsCoordinatesAndEncodesLabel() {
        val place = CatalogPlace(
            id = "hoan_kiem",
            name = "Hồ Hoàn Kiếm",
            description = "Hồ nước ngọt tại trung tâm Hà Nội",
            category = "nature",
            regionId = "ha_noi",
            regionName = "Hà Nội",
            countryCode = "VN",
            latitude = 21.028889,
            longitude = 105.8525,
            sourceUrl = "https://en.wikipedia.org/wiki/Hoan_Kiem_Lake",
            verifiedOn = "2026-11-29"
        )

        val uri = CatalogDetailFormatter.buildGeoMapUri(place)
        assertEquals(
            "geo:21.028889,105.852500?q=21.028889,105.852500(H%E1%BB%93%20Ho%C3%A0n%20Ki%E1%BA%BFm)",
            uri
        )
    }

    @Test
    fun buildGeoMapUri_omitsLabelWhenBlankAndRejectsInvalidCoords() {
        assertEquals(
            "geo:16.054400,108.202200?q=16.054400,108.202200",
            CatalogDetailFormatter.buildGeoMapUri(16.0544, 108.2022, "   ")
        )
        assertNull(CatalogDetailFormatter.buildGeoMapUri(Double.NaN, 108.2022, "Đà Nẵng"))
        assertNull(CatalogDetailFormatter.buildWebMapUri(95.0, 108.2022))
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=16.054400,108.202200",
            CatalogDetailFormatter.buildWebMapUri(16.0544, 108.2022)
        )
    }

    @Test
    fun formatCoordinatesAndRegionHeader_handlesMissingValuesCleanly() {
        assertEquals("21.0289, 105.8525", CatalogDetailFormatter.formatCoordinates(21.02888889, 105.8525))
        assertNull(CatalogDetailFormatter.formatCoordinates(Double.NaN, 105.8525))
        assertEquals("HÀ NỘI · VN", CatalogDetailFormatter.formatRegionHeader(" Hà Nội ", "vn"))
        assertEquals("VN", CatalogDetailFormatter.formatRegionHeader(" ", "vn"))
        assertEquals("", CatalogDetailFormatter.formatRegionHeader("", ""))
    }
}
