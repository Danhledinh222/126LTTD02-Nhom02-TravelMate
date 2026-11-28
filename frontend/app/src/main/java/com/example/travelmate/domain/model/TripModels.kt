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
    val imageUrl: String? = null
)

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
