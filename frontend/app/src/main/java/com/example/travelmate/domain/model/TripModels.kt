package com.example.travelmate.domain.model
import java.util.UUID

data class TripStop(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val category: String,
    val image: Int,
    val cost: Long = 0,
    val day: Int = 0,
    val time: String = "09:00",
    val description: String = "",
    val placeId: String? = null,
    val imageName: String? = null,
    val imageUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
) {
    // Older custom stops were saved under custom_<occurrence id>, never under a title-derived place ID.
    internal val stablePlaceId: String?
        get() = placeId?.takeIf { it.isNotBlank() && it != "null" }
            ?: id.takeIf { it.isNotBlank() }?.let { if (it.startsWith("custom_")) it else "custom_$it" }

    internal val snapshotCoordinates: StopCoordinates?
        get() = StopCoordinates.from(latitude, longitude)
}

/** A stop snapshot is one pair: never infer the missing half or clamp an invalid value. */
internal data class StopCoordinates(val latitude: Double, val longitude: Double) {
    companion object {
        fun from(latitude: Double?, longitude: Double?): StopCoordinates? {
            if (latitude == null || longitude == null || !latitude.isFinite() || !longitude.isFinite()) return null
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            // The trip API reserves the origin for unknown locations, not either entire axis.
            if (latitude == 0.0 && longitude == 0.0) return null
            return StopCoordinates(latitude, longitude)
        }
    }
}

data class ManualTrip(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val destinationId: String,
    val destinationName: String,
    val startDate: String,
    val endDate: String,
    val budget: Long,
    val people: Int,
    val travelType: String,
    val interests: List<String>,
    val pace: String,
    val stops: List<TripStop> = emptyList(),
    val endedOn: String? = null,
    val coverImageUrl: String? = null
)

data class TripDestination(val id: String, val name: String, val image: Int, val tags: String)

data class ExpenseItem(
    val title: String,
    val amount: Long,
    val date: String,
    val id: String = UUID.randomUUID().toString(),
    val stopId: String? = null,
    val note: String = ""
)

/** Dữ liệu thực tế đã ghi nhận chỉ để đọc, tách biệt với lịch trình dự kiến trong ManualTrip. */
data class TripReview(
    val visitedStops: List<TripStop>,
    val actualEnd: String?,
    val expenses: List<ExpenseItem>,
    val hasJournal: Boolean
) {
    val actualTotal: Long? get() = expenses.takeIf { it.isNotEmpty() }?.sumOf { it.amount }
}
