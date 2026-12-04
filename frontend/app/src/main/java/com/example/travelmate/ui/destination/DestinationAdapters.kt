package com.example.travelmate.ui.destination
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec

import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.model.StopCoordinates
import java.util.Locale

/** Chuyển điểm đến hoặc hoạt động trong danh mục thành một điểm dừng cụ thể của lịch trình. */
fun DestinationSpec.toTripStop(): TripStop {
    val point = if (hasExplicitCoordinates) StopCoordinates.from(latitude, longitude) else null
    val parsedCost = parseBudget(budget)
    val cat = category.ifBlank {
        highlights.split("·").firstOrNull()?.trim().orEmpty().ifBlank { "Khám phá" }
    }
    return TripStop(
        title = name,
        category = cat,
        image = image,
        cost = parsedCost,
        day = 0,
        time = if (TripDates.validTime(time)) time else "09:00",
        description = description,
        placeId = id,
        imageUrl = imageUrl?.trim()?.takeIf { it.isNotEmpty() },
        latitude = point?.latitude,
        longitude = point?.longitude
    )
}

private const val MAX_TRIP_STOP_DESCRIPTION_LENGTH = 2000
private const val MAX_TRIP_STOP_PLACE_ID_LENGTH = 120
private const val MAX_TRIP_DESTINATION_ID_LENGTH = 100

internal fun TripStop.catalogTripIdError(): String? =
    if (catalogPlaceId != null && placeId.orEmpty().length > MAX_TRIP_STOP_PLACE_ID_LENGTH) {
        "Mã địa điểm trong danh mục quá dài để lưu vào chuyến đi."
    } else null

internal fun ManualTrip.catalogTripIdError(): String? =
    if (destinationId.startsWith(CatalogPlace.SAVED_STATE_PREFIX) && destinationId.length > MAX_TRIP_DESTINATION_ID_LENGTH) {
        "Mã khu vực trong danh mục quá dài để lưu chuyến đi."
    } else stops.firstNotNullOfOrNull { it.catalogTripIdError() }

internal data class CatalogTripSeed(
    val placeId: String,
    val name: String,
    val category: String,
    val description: String,
    val imageUrl: String?,
    val regionId: String,
    val regionName: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val categoryName: String? = null
) : java.io.Serializable {
    fun destination() = TripDestination(
        CatalogPlace.SAVED_STATE_PREFIX + regionId.ifBlank { placeId },
        regionName.ifBlank { name }, R.drawable.bg_place_placeholder, ""
    )

    fun stop(): TripStop {
        val point = StopCoordinates.from(latitude, longitude)
        return TripStop(
            title = name, category = categoryName ?: catalogCategoryLabel(category), image = R.drawable.bg_place_placeholder,
            description = description.take(MAX_TRIP_STOP_DESCRIPTION_LENGTH).dropLastWhile { it.isHighSurrogate() },
            placeId = CatalogPlace.SAVED_STATE_PREFIX + placeId, imageUrl = imageUrl,
            latitude = point?.latitude, longitude = point?.longitude
        )
    }
}

internal fun CatalogPlace.toTripSeed(): CatalogTripSeed {
    val point = StopCoordinates.from(latitude, longitude)
    return CatalogTripSeed(id, name, category, description, imageUrl, regionId, regionName, point?.latitude, point?.longitude, categoryName)
}

fun CatalogPlace.toTripStop(): TripStop = toTripSeed().stop()

internal fun ManualTrip.editorDestination(): TripDestination =
    TripDestination(destinationId, destinationName, R.drawable.bg_place_placeholder, "")

/** Only a namespaced stop may be reopened through the catalog API. */
internal val TripStop.catalogPlaceId: String?
    get() = placeId?.takeIf { it.startsWith(CatalogPlace.SAVED_STATE_PREFIX) }
        ?.removePrefix(CatalogPlace.SAVED_STATE_PREFIX)?.takeIf { it.isNotBlank() }

internal fun TripStop.matchesStopSelection(other: TripStop): Boolean =
    if (catalogPlaceId != null || other.catalogPlaceId != null) {
        placeId == other.placeId
    } else {
        (placeId != null && placeId == other.placeId) || title.equals(other.title, ignoreCase = true)
    }

fun catalogCategoryLabel(category: String): String = when (category.trim().lowercase(Locale.ROOT)) {
    "beach" -> "Biển"
    "nature" -> "Thiên nhiên"
    "food" -> "Ẩm thực"
    "culture" -> "Văn hóa"
    else -> category.trim().ifBlank { "Khám phá" }
}

/** Đọc số tiền VND từ chuỗi ngân sách trong danh mục, không tự tạo ra số tiền. */
fun parseBudget(budget: String): Long {
    if (budget.isBlank() ||
        budget.contains("Chưa cập nhật", ignoreCase = true) ||
        budget.contains("Theo lịch trình", ignoreCase = true) ||
        budget.contains("Tùy trải nghiệm", ignoreCase = true)
    ) return 0L
    if (budget.contains("Miễn phí", ignoreCase = true)) return 0L

    val kMatch = Regex("(\\d+)\\s*k", RegexOption.IGNORE_CASE).find(budget)
    if (kMatch != null) {
        return (kMatch.groupValues[1].toLongOrNull() ?: 0L) * 1_000L
    }
    val dotMatch = Regex("(\\d[\\d.]*\\d|\\d+)\\s*(?:đ|VND|đồng)?", RegexOption.IGNORE_CASE).find(budget)
    if (dotMatch != null) {
        val digitsOnly = dotMatch.groupValues[1].replace(".", "")
        return digitsOnly.toLongOrNull() ?: 0L
    }
    return 0L
}
