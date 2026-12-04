package com.example.travelmate.ui.destination

import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.PlaceReferenceBudget
import java.net.URLEncoder
import java.text.NumberFormat
import java.util.Locale

internal object CatalogDetailFormatter {
    private val vietnamese = Locale.forLanguageTag("vi-VN")

    /** Unabbreviated whole VND. Keep a zero lower bound rather than calling a visit free. */
    fun budgetRange(budget: PlaceReferenceBudget): String {
        val money = NumberFormat.getIntegerInstance(vietnamese)
        val min = money.format(budget.minVndPerPerson)
        return if (budget.minVndPerPerson == budget.maxVndPerPerson) min else "$min – ${money.format(budget.maxVndPerPerson)}"
    }

    fun hasValidCoordinates(latitude: Double, longitude: Double): Boolean =
        com.example.travelmate.domain.model.StopCoordinates.from(latitude, longitude) != null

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
