package com.example.travelmate.ui.trip

import com.example.travelmate.R
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.TripDestination
import java.io.Serializable

/** An incomplete AI request, not a generated itinerary. No synthetic destination or dates. */
internal data class PlannerManualHandoff(
    val regionId: String,
    val regionName: String,
    val start: String,
    val end: String,
    val people: Int,
    val budgetText: String,
    val travelType: String,
    val interests: List<String>,
    val pace: String,
    val regionQuery: String,
    val chooseDestination: Boolean
) : Serializable {
    fun destination(): TripDestination? = if (regionId.isNotBlank() && regionName.isNotBlank()) {
        TripDestination(CatalogPlace.SAVED_STATE_PREFIX + regionId, regionName, R.drawable.bg_place_placeholder, "")
    } else null
}
