package com.example.travelmate.trip.repository
import com.example.travelmate.trip.data.local.TripSamples
import com.example.travelmate.trip.data.store.TripStore
import com.example.travelmate.trip.validation.TripLifecycle
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.util.TripDates
import android.content.Context

/**
 * Điểm truy cập duy nhất cho các tập hợp chuyến đi trong toàn ứng dụng.
 * Giữ thứ tự do người dùng tạo trong TripStore (mới nhất trước),
 * rồi bổ sung các chuyến đi sắp tới, đang lên kế hoạch và đã qua mặc định
 * trừ khi ID của chúng đã bị một chuyến đi được lưu ghi đè.
 */
object TripData {

    fun all(context: Context): List<ManualTrip> {
        val store = TripStore(context)
        val saved = store.all()
        val savedIds = saved.map { it.id }.toSet()
        val deletedIds = store.deletedIds()
        val defaults = listOf(TripSamples.planningTrip) + TripSamples.pastSamples
        val unoverriddenDefaults = defaults.filter { it.id !in savedIds && it.id !in deletedIds }
        return saved + unoverriddenDefaults
    }

    fun upcoming(context: Context, today: String = TripHistoryData.today()): List<ManualTrip> {
        return all(context).filterNot { TripLifecycle.isPast(it, today) }
    }

    fun past(context: Context, today: String = TripHistoryData.today()): List<ManualTrip> {
        return all(context).filter { TripLifecycle.isPast(it, today) }
    }

    fun inPlanning(context: Context, today: String = TripHistoryData.today()): List<ManualTrip> {
        return upcoming(context, today).filter { isPlanning(it) }
    }

    fun isPlanning(trip: ManualTrip): Boolean {
        val days = TripDates.days(trip.startDate, trip.endDate)
        if (days <= 0) return true
        val plannedDays = trip.stops.map { it.day }.filter { it in 0 until days }.distinct().size
        return plannedDays < days || trip.stops.isEmpty()
    }
}
