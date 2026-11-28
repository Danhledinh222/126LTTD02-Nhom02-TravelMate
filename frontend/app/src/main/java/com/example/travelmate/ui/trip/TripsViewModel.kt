package com.example.travelmate.ui.trip

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.core.util.TripDates
import java.util.Calendar

/** Trạng thái bảng tổng quan trong phạm vi Fragment; tải lại dữ liệu trên thiết bị khi quay về từ màn hình chỉnh sửa/chi tiết. */
class TripsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TripRepository.from(application)
    var dashboard = repository.dashboard(TripDates.iso(Calendar.getInstance()))
        private set
    var scrollY: Int = 0
        private set
    private var displayedTripIds: Set<String>? = null

    fun refresh(): Boolean {
        val currentIds = repository.storedTripIds()
        val hasNewTrip = displayedTripIds?.let { previous -> currentIds.any { it !in previous } } ?: false
        displayedTripIds = currentIds
        dashboard = repository.dashboard(TripDates.iso(Calendar.getInstance()))
        if (hasNewTrip) scrollY = 0
        return hasNewTrip
    }

    fun setScrollY(y: Int) { scrollY = y }

    fun restore(state: Bundle?) {
        if (state == null) return
        scrollY = state.getInt(STATE_SCROLL, scrollY)
        displayedTripIds = state.getStringArrayList(STATE_TRIP_IDS)?.toSet() ?: displayedTripIds
    }

    fun save(state: Bundle) {
        state.putInt(STATE_SCROLL, scrollY)
        displayedTripIds?.let { state.putStringArrayList(STATE_TRIP_IDS, ArrayList(it)) }
    }

    private companion object {
        const val STATE_SCROLL = "trips_scroll"
        const val STATE_TRIP_IDS = "trips_ids"
    }
}
