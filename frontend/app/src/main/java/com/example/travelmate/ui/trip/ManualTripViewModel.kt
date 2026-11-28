package com.example.travelmate.ui.trip

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip

/** ViewModel điều phối đọc, lưu và xóa lịch trình của ManualTripActivity qua TripRepository (Room). */
class ManualTripViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TripRepository.from(application)

    fun findTrip(id: String): ManualTrip? = repository.findTrip(id)

    fun saveTrip(trip: ManualTrip): Boolean = repository.saveTrip(trip)

    fun deleteTrip(id: String): Boolean = repository.deleteTrip(id)

    fun validationError(trip: ManualTrip): String? = TripStore.validationError(trip)
}
