package com.example.travelmate.data.mapper

import com.example.travelmate.domain.model.StopCoordinates
import org.json.JSONObject

/** Shared by the editor draft and trip API. Missing fields in older payloads mean unlocated. */
internal fun JSONObject.readStopCoordinates(): StopCoordinates? = StopCoordinates.from(
    (opt("latitude") as? Number)?.toDouble(),
    (opt("longitude") as? Number)?.toDouble()
)

internal fun JSONObject.putStopCoordinates(coordinates: StopCoordinates?) {
    put("latitude", coordinates?.latitude ?: JSONObject.NULL)
    put("longitude", coordinates?.longitude ?: JSONObject.NULL)
}
