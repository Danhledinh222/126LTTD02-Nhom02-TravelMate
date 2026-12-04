package com.example.travelmate.ui.trip

import com.example.travelmate.ui.journal.*
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.*

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.ui.common.AppChoiceSheet
import com.example.travelmate.R
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop

/** Điều hướng dùng chung từ điểm dừng tới nhật ký. Việc xem/chọn không ghi nhật ký hoặc lượt ghé thăm. */
object StopJournalActions {
    /** Chỉ khớp định danh chính xác: điểm dừng trùng tên hoặc nhật ký cũ chỉ gắn với ngày không được coi là khớp. */
    fun entries(context: Context, trip: ManualTrip, stop: TripStop): List<JournalEntry> =
        JournalRepository.from(context).forTrip(trip.id).filter { it.tripId == trip.id && it.stopId == stop.id }

    /** Ưu tiên ngày ghé thăm đã ghi nhận nằm trong khoảng chuyến đi; nếu không có, gợi ý ngày dự kiến của điểm dừng này. */
    fun date(context: Context, trip: ManualTrip, stop: TripStop): String = date(TripRepository.from(context), trip, stop)

    internal fun date(trips: TripRepository, trip: ManualTrip, stop: TripStop): String {
        val actualEnd = trip.endedOn ?: trip.endDate
        val actualDate = trips.visitedDate(trip.id, stop.id)
        return actualDate?.takeIf { it >= trip.startDate && it <= actualEnd }
            ?: TripDates.plus(trip.startDate, stop.day).coerceIn(trip.startDate, actualEnd)
    }

    /** Chỉ là ngữ cảnh riêng ở cấp ngày; bên gọi không được hiển thị chúng như đã liên kết với điểm dừng. */
    fun unlinkedEntriesForDay(context: Context, trip: ManualTrip, experienceDate: String): List<JournalEntry> =
        JournalRepository.from(context).forTrip(trip.id).filter {
            it.tripId == trip.id && it.stopId == null && it.experienceDate == experienceDate
        }

    fun open(context: AppCompatActivity, trip: ManualTrip, stop: TripStop) {
        val linked = entries(context, trip, stop)
        when (linked.size) {
            0 -> context.startActivity(JournalEditActivity.intent(
                context, trip.id,
                initialDate = date(context, trip, stop),
                initialTitle = stop.title,
                stopId = stop.id
            ))
            1 -> openEntry(context, trip.id, linked.single())
            else -> AppChoiceSheet.show(
                activity = context,
                title = "Nhật ký tại điểm dừng",
                subtitle = stop.title,
                items = linked.map { entry ->
                    AppChoiceSheet.Choice(
                        title = JournalUi.entryTitle(entry),
                        subtitle = JournalUi.entryDate(entry),
                        icon = R.drawable.ic_journal_pencil,
                        badge = if (entry.isDraft) "Bản nháp · Tiếp tục viết" else "Đã viết · Đọc nhật ký",
                        onClick = { openEntry(context, trip.id, entry) }
                    )
                }
            )
        }
    }

    private fun openEntry(context: AppCompatActivity, tripId: String, entry: JournalEntry) {
        context.startActivity(if (entry.isDraft) JournalEditActivity.intent(context, tripId, entry.id)
            else TripJournalActivity.intent(context, tripId, entry.id))
    }
}
