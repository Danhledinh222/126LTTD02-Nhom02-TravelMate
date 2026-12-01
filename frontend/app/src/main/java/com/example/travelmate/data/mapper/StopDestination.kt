package com.example.travelmate.data.mapper

import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.TripStop
import java.util.Locale

/** A saved stop is its own source. Its title, area and ID are never lookup keys for sample metadata. */
internal fun TripStop.toDestinationSpec(area: String, areaId: String?): DestinationSpec {
    val point = snapshotCoordinates
    return DestinationSpec(
        id = stablePlaceId.orEmpty(), name = title, regionBadge = area, image = image,
        highlights = category, description = description, time = time,
        budget = if (cost > 0) String.format(Locale.US, "%,d", cost).replace(',', '.') + "đ" else "",
        locationArea = area, locationTitle = title, locationSubtitle = area,
        mapArea = area, mapFeature = category, category = category, areaId = areaId?.ifBlank { null },
        imageUrl = imageUrl?.trim()?.takeIf { it.isNotEmpty() },
        latitude = point?.latitude, longitude = point?.longitude, hasExplicitCoordinates = point != null
    )
}
