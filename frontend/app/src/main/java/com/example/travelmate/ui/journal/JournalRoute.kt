package com.example.travelmate.ui.journal

import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.domain.model.JournalEntry

/** The stop list is also available when Google Maps is unavailable. Memories never establish a visit. */
internal data class JournalRoute(val visits: List<TripMapData.Stop>, val memories: List<JournalEntry>) {
    fun forStop(stopId: String): List<JournalEntry> =
        if (visits.any { it.stop.id == stopId }) memories.filter { it.stopId == stopId } else emptyList()

    companion object {
        fun from(tripId: String, stops: List<TripMapData.Stop>, entries: List<JournalEntry>) = JournalRoute(
            visits = stops.filter { it.visited && it.stop.id.isNotBlank() }.distinctBy { it.stop.id },
            memories = entries.filter { it.tripId == tripId && !it.isDraft }.distinctBy { it.id }
        )
    }
}
