package com.example.travelmate

import android.content.Context
import com.example.travelmate.data.repository.TripRepository
import org.junit.Assert.assertEquals

/** These names also exist in bundled data: verify what actually survived save, edit and reopen. */
internal fun assertReopenedCatalogTrip(context: Context, uniqueTripName: String) {
    val trip = TripRepository.from(context).allTrips().single { it.name == uniqueTripName }
    assertEquals("catalog:da_nang", trip.destinationId)
    assertEquals("Đà Nẵng", trip.destinationName)
    val stop = trip.stops.single()
    assertEquals("catalog:my_khe", stop.placeId)
    assertEquals("Biển Mỹ Khê", stop.title)
    // This is the verified catalog point, not the region center or emulator location.
    assertEquals(16.07035, requireNotNull(stop.latitude), 0.000001)
    assertEquals(108.24623, requireNotNull(stop.longitude), 0.000001)
}
