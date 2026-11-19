package com.example.travelmate.trip.repository
import com.example.travelmate.trip.data.local.TripSamples
import com.example.travelmate.trip.data.store.TripExpenses
import com.example.travelmate.trip.data.store.TripJournals
import com.example.travelmate.trip.data.store.TripStore
import com.example.travelmate.trip.data.store.TripVisited
import com.example.travelmate.trip.model.ExpenseItem
import com.example.travelmate.trip.model.TripReview
import com.example.travelmate.trip.validation.TripLifecycle
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.trip.model.TripStop
import android.content.Context
import java.util.Calendar
import java.util.UUID

object TripHistoryData {
    fun today(): String = TripDates.iso(Calendar.getInstance())

    /**
     * Liệt kê mọi chuyến đi đã qua, ưu tiên chuyến do người dùng tạo để các chuyến mới thêm
     * có thể tương tác ngay, đồng thời vẫn giữ các chuyến đi ban đầu.
     */
    fun list(context: Context, today: String = today()): List<ManualTrip> =
        TripData.past(context, today)

    fun find(context: Context, id: String): ManualTrip? =
        (TripStore(context).find(id) ?: TripSamples.find(id))?.takeIf { TripLifecycle.isPast(it, today()) }

    fun review(context: Context, trip: ManualTrip): TripReview {
        val hasDefaultFacts = TripSamples.find(trip.id) != null && TripStore(context).find(trip.id) == null
        val ids = if (hasDefaultFacts) sampleVisitedIds(trip.id) else TripVisited.visitedIds(context, trip.id)
        return TripReview(
            visitedStops = trip.stops.filter { it.id in ids }.distinctBy { it.id }
                .sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time }),
            actualEnd = if (hasDefaultFacts) sampleActualEnd(trip.id) else trip.endedOn,
            expenses = if (hasDefaultFacts) sampleExpenses(trip.id) else TripExpenses.load(context, trip.id),
            hasJournal = TripJournals.hasJournal(context, trip.id)
        )
    }

    fun status(trip: ManualTrip): String = when {
        trip.endedOn != null && trip.endedOn < trip.endDate -> "Đã kết thúc sớm"
        trip.endedOn != null -> "Đã kết thúc"
        else -> "Đã kết thúc theo lịch"
    }

    /** Chỉ dùng cho bản xem trước chuyến đi mô phỏng; điểm dừng dự kiến KHÔNG chứng minh đã ghé thăm. */
    private fun sampleVisitedIds(id: String): Set<String> = when (id) {
        "sample_hue_da_nang" -> setOf("sample_hdn_1", "sample_hdn_2", "sample_hdn_3", "sample_hdn_4", "sample_hdn_5")
        "sample_quy_nhon" -> setOf("sample_qn_1", "sample_qn_3")
        else -> emptySet()
    }

    private fun sampleActualEnd(id: String): String? = when (id) {
        "sample_hue_da_nang" -> "2026-08-17"
        "sample_quy_nhon" -> "2026-07-05"
        else -> null
    }

    private fun sampleExpenses(id: String): List<ExpenseItem> = when (id) {
        "sample_hue_da_nang" -> listOf(
            ExpenseItem("Lưu trú · 2 đêm", 1_400_000, "17/08/2026"),
            ExpenseItem("Di chuyển", 1_200_000, "17/08/2026"),
            ExpenseItem("Ăn uống & vé tham quan", 1_250_000, "17/08/2026")
        )
        else -> emptyList()
    }

    /** Kế hoạch mới chưa lưu. Lượt ghé thăm, nhật ký và chi phí đã ghi nhận vẫn gắn với ID gốc. */
    fun similarDraft(trip: ManualTrip, startDate: String = TripDates.plus(today(), 7)): ManualTrip = trip.copy(
        id = UUID.randomUUID().toString(),
        name = "${trip.name.replace(Regex("""(?:\s*\(mới\))+$"""), "")} (mới)",
        startDate = startDate,
        endDate = TripDates.plus(startDate, (TripDates.days(trip.startDate, trip.endDate) - 1).coerceAtLeast(0)),
        endedOn = null
    )
}
