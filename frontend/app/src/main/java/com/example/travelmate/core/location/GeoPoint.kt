package com.example.travelmate.core.location

/** Foreground-only geographic coordinate pair; not persisted by core/location. */
internal data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

internal fun GeoPoint.isValid(): Boolean =
    latitude.isFinite() &&
        longitude.isFinite() &&
        latitude in -90.0..90.0 &&
        longitude in -180.0..180.0
