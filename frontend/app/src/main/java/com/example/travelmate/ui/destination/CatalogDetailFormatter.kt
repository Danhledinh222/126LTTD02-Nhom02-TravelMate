package com.example.travelmate.ui.destination

import com.example.travelmate.domain.model.CatalogPlace
import java.net.URLEncoder
import java.util.Locale

internal object CatalogDetailFormatter {
    fun hasValidCoordinates(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0

    fun formatCoordinates(latitude: Double, longitude: Double, decimals: Int = 4): String? {
        if (!hasValidCoordinates(latitude, longitude)) return null
        return String.format(Locale.US, "%.${decimals}f, %.${decimals}f", latitude, longitude)
    }

    fun buildGeoMapUri(place: CatalogPlace): String? =
        buildGeoMapUri(place.latitude, place.longitude, place.name)

    fun buildGeoMapUri(latitude: Double, longitude: Double, label: String): String? {
        if (!hasValidCoordinates(latitude, longitude)) return null
        val latStr = String.format(Locale.US, "%.6f", latitude)
        val lngStr = String.format(Locale.US, "%.6f", longitude)
        val trimmedLabel = label.trim()
        return if (trimmedLabel.isNotEmpty()) {
            val encodedLabel = URLEncoder.encode(trimmedLabel, "UTF-8").replace("+", "%20")
            "geo:$latStr,$lngStr?q=$latStr,$lngStr($encodedLabel)"
        } else {
            "geo:$latStr,$lngStr?q=$latStr,$lngStr"
        }
    }

    fun buildWebMapUri(latitude: Double, longitude: Double): String? {
        if (!hasValidCoordinates(latitude, longitude)) return null
        val latStr = String.format(Locale.US, "%.6f", latitude)
        val lngStr = String.format(Locale.US, "%.6f", longitude)
        return "https://www.google.com/maps/search/?api=1&query=$latStr,$lngStr"
    }

    fun formatRegionHeader(regionName: String, countryCode: String): String =
        listOfNotNull(
            regionName.trim().takeIf { it.isNotEmpty() },
            countryCode.trim().takeIf { it.isNotEmpty() }
        ).joinToString(" · ").uppercase(Locale.forLanguageTag("vi-VN"))
}
