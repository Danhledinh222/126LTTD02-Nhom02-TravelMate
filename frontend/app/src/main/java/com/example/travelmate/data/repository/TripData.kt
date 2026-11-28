package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.ManualTrip

/**
 * Điểm truy cập duy nhất cho các tập hợp chuyến đi trong toàn ứng dụng.
 * Ủy quyền sang TripRepository (Room), giữ thứ tự do người dùng tạo (mới nhất trước),
 * rồi bổ sung các chuyến đi sắp tới, đang lên kế hoạch và đã qua mặc định
 * trừ khi ID của chúng đã bị một chuyến đi được lưu ghi đè hoặc đã xóa.
 */
object TripData {

    fun all(context: Context): List<ManualTrip> =
        TripRepository.from(context).allIncludingDefaults()

    fun upcoming(context: Context, today: String = TripHistoryData.today()): List<ManualTrip> =
        TripRepository.from(context).upcoming(today)

    fun past(context: Context, today: String = TripHistoryData.today()): List<ManualTrip> =
        TripRepository.from(context).past(today)

    fun inPlanning(context: Context, today: String = TripHistoryData.today()): List<ManualTrip> =
        TripRepository.from(context).inPlanning(today)

    fun isPlanning(trip: ManualTrip): Boolean {
        val days = TripDates.days(trip.startDate, trip.endDate)
        if (days <= 0) return true
        val plannedDays = trip.stops.map { it.day }.filter { it in 0 until days }.distinct().size
        return plannedDays < days || trip.stops.isEmpty()
    }
}
