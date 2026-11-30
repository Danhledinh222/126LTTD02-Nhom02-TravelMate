package com.example.travelmate.data.repository
import com.example.travelmate.domain.model.TripReview
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import android.content.Context
import java.util.Calendar
import java.util.UUID

object TripHistoryData {
    fun today(): String = TripDates.iso(Calendar.getInstance())

    /**
     * Liệt kê các chuyến đi đã qua được lưu thực tế trong phạm vi hiện tại.
     */
    fun list(context: Context, today: String = today()): List<ManualTrip> =
        TripData.past(context, today)

    fun find(context: Context, id: String): ManualTrip? =
        TripRepository.from(context).resolveTrip(id)?.takeIf { TripLifecycle.isPast(it, today()) }

    fun review(context: Context, trip: ManualTrip): TripReview =
        review(trip, TripRepository.from(context), JournalRepository.from(context))

    internal fun review(trip: ManualTrip, tripRepository: TripRepository, journals: JournalRepository): TripReview {
        val ids = tripRepository.visitedIds(trip.id)
        return TripReview(
            visitedStops = trip.stops.filter { it.id in ids }.distinctBy { it.id }
                .sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time }),
            actualEnd = trip.endedOn,
            expenses = tripRepository.expenses(trip.id),
            hasJournal = journals.hasEntries(trip.id)
        )
    }

    fun status(trip: ManualTrip): String = when {
        trip.endedOn != null && trip.endedOn < trip.endDate -> "Đã kết thúc sớm"
        trip.endedOn != null -> "Đã kết thúc"
        else -> "Đã kết thúc theo lịch"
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
