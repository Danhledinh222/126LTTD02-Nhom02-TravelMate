package com.example.travelmate.data.mapper

import com.example.travelmate.data.local.preferences.DestinationLocalData
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.toTripStop
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun oldOrMalformedJsonDoesNotLoseTheStopOrGuessFromTitleOrRegion() {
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
            assertNull(DestinationCatalog.fromStop(restored, "Đà Nẵng", "da_nang").latitude)
        }
    }

    @Test fun onlyExplicitCustomCoordinatesAreSnapshottedFromLegacyDetails() {
        val region = DestinationCatalog.get(DestinationCatalog.ID_DA_LAT)
        assertTrue(region.latitude != null && region.longitude != null) // display reference only
        assertEquals(null to null, region.toTripStop().let { it.latitude to it.longitude })
        val storedJson = JSONObject().put("area", "Đà Nẵng").put("name", stop.title)
            .put("image", 0).put("category", "Custom").put("description", "My notes").put("budget", "0")
        for ((lat, lon) in listOf(0.0 to 108.75, -12.5 to 0.0, 0.0 to 0.0, 16.0 to null)) {
            val spec = requireNotNull(DestinationLocalData.decodeLegacy("custom_1",
                storedJson.put("latitude", lat).put("longitude", lon).toString()))
            val saved = spec.toTripStop()
            val expected = if (lon != null && (lat != 0.0 || lon != 0.0)) lat to lon else null to null
            assertEquals(expected, saved.latitude to saved.longitude)
            val reopened = DestinationCatalog.fromStop(saved, "Other area", "other").toTripStop()
            assertEquals(expected, reopened.latitude to reopened.longitude)
        }
    }
}
