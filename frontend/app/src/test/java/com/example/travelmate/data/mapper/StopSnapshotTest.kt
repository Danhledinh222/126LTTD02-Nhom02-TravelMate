package com.example.travelmate.data.mapper

import com.example.travelmate.data.local.preferences.DestinationLocalData
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.toTripStop
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StopSnapshotTest {
    private val stop = TripStop(id = "s1", title = "Biển Mỹ Khê", category = "Beach", image = 0)
    private val draft = ManualTrip(
        name = "Draft", destinationId = "da_nang", destinationName = "Đà Nẵng",
        startDate = "2026-12-01", endDate = "2026-12-02", budget = 500_000, people = 1,
        travelType = "Friends", interests = emptyList(), pace = "Slow", stops = listOf(stop)
    )

    @Test fun draftAndEditorStatePreserveOnlyCompleteValidPairs() {
        val valid = listOf(0.0 to -180.0, 90.0 to 0.0, -90.0 to 180.0)
        val invalid = listOf(null to null, 0.0 to -0.0, null to 108.0, 16.0 to null,
            Double.NaN to 1.0, 2.0 to Double.POSITIVE_INFINITY, 91.0 to 4.0, 4.0 to -181.0)
        for ((lat, lon) in valid + invalid) {
            val encoded = TripStore.encode(draft.copy(stops = listOf(stop.copy(latitude = lat, longitude = lon))))
            val expected = if ((lat to lon) in valid) lat to lon else null to null
            for (restored in listOf(TripStore.decode(encoded), TripStore.decodeEditorState(encoded))) {
                val result = requireNotNull(restored).stops.single()
                assertEquals(stop.id, result.id)
                assertEquals(expected, result.latitude to result.longitude)
            }
        }
    }

    @Test fun oldOrMalformedJsonDoesNotLoseTheStopOrGuessFromTitleOrSampleLookingId() {
        val json = JSONObject(TripStore.encode(draft))
        val row = json.getJSONArray("stops").getJSONObject(0)
        row.remove("latitude")
        row.remove("longitude")
        for ((lat, lon) in listOf(null to null, 16.0 to null, null to 108.0,
            0.0 to 0.0, "bad" to 108.0, true to false, 16.0 to 181.0)) {
            row.put("latitude", lat)
            row.put("longitude", lon)
            val restored = requireNotNull(TripStore.decodeLegacyTrip(json)).stops.single()
            assertEquals(stop, restored)
            val snapshot = restored.copy(placeId = "my_khe").toDestinationSpec("Đà Nẵng", "da_nang")
            assertNull(snapshot.latitude)
            assertNull(snapshot.longitude)
        }
    }

    @Test
    fun snapshotPreservesCatalogStopImageAndCoordinatesWithoutLookingUpBundledData() {
        val catalogStop = TripStop(
            id = "stop-1",
            title = "Điểm dừng đã lưu",
            category = "Biển",
            image = 0,
            day = 1,
            description = "Mô tả đã lưu",
            placeId = "catalog:my_khe",
            imageUrl = "https://example.org/my-khe.jpg",
            latitude = 16.06,
            longitude = 108.24
        )
        val snapshot = catalogStop.toDestinationSpec("Đà Nẵng", "catalog:da_nang")
        assertEquals("catalog:my_khe", snapshot.id)
        assertEquals("https://example.org/my-khe.jpg", snapshot.imageUrl)
        assertEquals(16.06, requireNotNull(snapshot.latitude), 0.0)
        assertEquals(108.24, requireNotNull(snapshot.longitude), 0.0)
        val roundTrip = snapshot.toTripStop()
        assertEquals(catalogStop.imageUrl, roundTrip.imageUrl)
        assertEquals(catalogStop.placeId, roundTrip.placeId)
    }

    @Test
    fun onlyExplicitCoordinatesAreSnapshottedIntoStops() {
        val unverified = DestinationSpec(
            id = "da_lat", name = "Đà Lạt", latitude = 11.94, longitude = 108.45, hasExplicitCoordinates = false
        )
        assertEquals(null to null, unverified.toTripStop().let { it.latitude to it.longitude })
        val storedJson = JSONObject().put("area", "Đà Nẵng").put("name", stop.title)
            .put("image", 0).put("category", "Custom").put("description", "My notes").put("budget", "0")
        for ((lat, lon) in listOf(0.0 to 108.75, -12.5 to 0.0, 0.0 to 0.0, 16.0 to null)) {
            val spec = requireNotNull(DestinationLocalData.decodeLegacy("my_khe",
                storedJson.put("latitude", lat).put("longitude", lon).toString()))
            val saved = spec.toTripStop()
            val expected = if (lon != null && (lat != 0.0 || lon != 0.0)) lat to lon else null to null
            assertEquals(expected, saved.latitude to saved.longitude)
            val reopened = saved.toDestinationSpec("Other area", "other").toTripStop()
            assertEquals(expected, reopened.latitude to reopened.longitude)
        }
    }

    @Test
    fun legacyLocalPlaceDecodeAndStopRoundTripPreserveOptionalImageUrl() {
        val base = JSONObject().put("area", "Khu vực riêng").put("areaId", "my_area")
            .put("name", "Điểm đã lưu").put("image", 0).put("category", "Biển")
            .put("description", "Ghi chú").put("budget", "50.000đ")
            .put("latitude", 16.06).put("longitude", 108.24)

        val withPhoto = requireNotNull(DestinationLocalData.decodeLegacy(
            "shared_id",
            JSONObject(base.toString()).put("imageUrl", "https://example.org/local.jpg").toString()
        ))
        assertEquals("https://example.org/local.jpg", withPhoto.imageUrl)
        assertEquals("https://example.org/local.jpg", withPhoto.toTripStop().imageUrl)
        assertEquals("my_area", withPhoto.areaId)

        for (absent in listOf(null, "", "   ", "null")) {
            val payload = JSONObject(base.toString()).apply { if (absent != null) put("imageUrl", absent) }
            val decoded = requireNotNull(DestinationLocalData.decodeLegacy("shared_id", payload.toString()))
            assertNull(decoded.imageUrl)
            assertNull(decoded.toTripStop().imageUrl)
        }

        val blankSpec = withPhoto.copy(imageUrl = "   ")
        assertNull(blankSpec.toTripStop().imageUrl)
    }

    @Test
    fun draftRoundTripPreservesAreaCoverAndDistinctPhotosForSamePlaceIdOccurrences() {
        val first = TripStop(
            id = "occ-1", title = "Lượt 1", category = "Biển", image = 0, day = 0, time = "08:30",
            placeId = "shared_place", imageUrl = "https://example.org/occ-1.jpg",
            latitude = 16.051, longitude = 108.221
        )
        val second = TripStop(
            id = "occ-2", title = "Lượt 2", category = "Biển", image = 0, day = 1, time = "16:00",
            placeId = "shared_place", imageUrl = "https://example.org/occ-2.jpg",
            latitude = 16.079, longitude = 108.249
        )
        val trip = draft.copy(
            destinationId = "saved_area",
            destinationName = "Khu vực đã lưu",
            coverImageUrl = "https://example.org/cover.jpg",
            stops = listOf(first, second)
        )
        val encoded = TripStore.encode(trip)
        for (restored in listOf(TripStore.decode(encoded), TripStore.decodeEditorState(encoded))) {
            val actual = requireNotNull(restored)
            assertEquals("saved_area", actual.destinationId)
            assertEquals("Khu vực đã lưu", actual.destinationName)
            assertEquals("https://example.org/cover.jpg", actual.coverImageUrl)
            assertEquals(listOf(first, second), actual.stops)
        }
    }
}
