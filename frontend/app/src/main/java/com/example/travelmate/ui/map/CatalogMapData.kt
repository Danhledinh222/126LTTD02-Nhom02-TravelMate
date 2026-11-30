package com.example.travelmate.ui.map

import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.util.Locale

/**
 * Điều phối nạp và lọc tập địa điểm danh mục cho InteractiveMapActivity và InlineGoogleMapView.
 * Giữ đúng danh sách ID được truyền vào (không dùng GPS thiết bị) và hỗ trợ lọc/định dạng thuần Kotlin để kiểm thử đơn vị.
 */
internal object CatalogMapData {
    data class Result(val places: List<CatalogPlace>, val failedCount: Int)

    private val STANDARD_CATEGORIES = listOf("beach", "nature", "food", "culture")

    fun normalizeIds(ids: List<String>): List<String> =
        ids.map(String::trim).filter(String::isNotEmpty).distinct()

    fun hasValidCoordinates(latitude: Double?, longitude: Double?): Boolean =
        latitude != null &&
            longitude != null &&
            latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0

    suspend fun load(
        ids: List<String>,
        cachedPlace: (String) -> CatalogPlace?,
        fetchPlace: suspend (String) -> CatalogPlace,
        forceRefresh: Boolean = false
    ): Result = coroutineScope {
        val requested = normalizeIds(ids)
        val resolved = if (forceRefresh) {
            mutableMapOf()
        } else {
            requested.mapNotNull { id -> cachedPlace(id)?.takeIf { it.id == id } }
                .associateBy(CatalogPlace::id)
                .toMutableMap()
        }
        // Giới hạn số luồng tải đồng thời khi cache bộ nhớ trống (ví dụ sau khi khôi phục tiến trình).
        requested.filterNot(resolved::containsKey).chunked(4).forEach { batch ->
            batch.map { id ->
                async {
                    try {
                        fetchPlace(id).takeIf { it.id == id }
                    } catch (_: IOException) {
                        null
                    }
                }
            }.awaitAll().filterNotNull().forEach { resolved[it.id] = it }
        }
        val places = requested.mapNotNull(resolved::get)
        Result(places, requested.size - places.size)
    }

    fun categoryLabel(category: String): String = when (category.trim().lowercase(Locale.ROOT)) {
        "beach" -> "Biển"
        "nature" -> "Thiên nhiên"
        "food" -> "Ẩm thực"
        "culture" -> "Văn hóa"
        "landmark" -> "Danh thắng"
        "museum" -> "Bảo tàng"
        "park" -> "Công viên"
        else -> category.trim()
    }

    fun availableFilters(places: List<CatalogPlace>): List<Pair<String, String>> {
        val presentKeys = places.map { it.category.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
        val orderedKeys = if (presentKeys.isEmpty()) {
            STANDARD_CATEGORIES
        } else {
            val standard = STANDARD_CATEGORIES.filter { it in presentKeys }
            val extra = presentKeys.filterNot { it in STANDARD_CATEGORIES }
            standard + extra
        }
        return listOf("Tất cả" to "ALL") + orderedKeys.map { key -> categoryLabel(key) to key }
    }

    fun filterPlaces(places: List<CatalogPlace>, filterKey: String): List<CatalogPlace> {
        val normalized = filterKey.trim()
        if (normalized.isEmpty() || normalized.equals("ALL", ignoreCase = true)) {
            return places
        }
        return places.filter { it.category.trim().equals(normalized, ignoreCase = true) }
    }

    /** One entry per place in the filtered strip, even if a place has no region label or pin. */
    fun resultsSubtitle(stripRegions: List<String?>): String {
        val region = stripRegions.filterNotNull().distinct().singleOrNull()
        val count = "${stripRegions.size} địa điểm"
        return if (region != null) "$region · $count" else count
    }

    fun placeMeta(place: CatalogPlace): String = listOfNotNull(
        categoryLabel(place.category).takeIf { it.isNotEmpty() },
        place.regionName.trim().takeIf { it.isNotEmpty() }
    ).joinToString(" · ")

    fun placeSubline(place: CatalogPlace): String {
        val distance = formatDistance(place.distanceKm)
        val region = place.regionName.trim().takeIf { it.isNotEmpty() }
        val country = place.countryCode.trim().takeIf { it.isNotEmpty() }
        return listOfNotNull(distance, region ?: country).joinToString(" · ")
    }

    fun formatDistance(distanceKm: Double?): String? {
        if (distanceKm == null || !distanceKm.isFinite() || distanceKm < 0.0) return null
        return if (distanceKm < 1.0) {
            "Cách ${(distanceKm * 1000.0).toInt().coerceAtLeast(10)} m"
        } else {
            "Cách ${String.format(Locale.US, "%.1f", distanceKm)} km"
        }
    }

    fun locationQuery(place: CatalogPlace): String = listOf(place.name, place.regionName)
        .map(String::trim)
        .filter(String::isNotEmpty)
        .joinToString(", ")
}
