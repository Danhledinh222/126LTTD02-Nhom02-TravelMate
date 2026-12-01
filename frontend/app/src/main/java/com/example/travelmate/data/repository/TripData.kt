package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.ManualTrip

/**
 * Điểm truy cập duy nhất cho các tập hợp chuyến đi trong toàn ứng dụng.
 * Ủy quyền sang TripRepository (Room), chỉ trả về các chuyến đi đã được lưu hoặc đồng bộ thực tế
 * theo đúng phạm vi phiên hiện tại (giữ thứ tự mới nhất trước).
 */
object TripData {

    fun all(context: Context): List<ManualTrip> =
        TripRepository.from(context).allTrips()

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
