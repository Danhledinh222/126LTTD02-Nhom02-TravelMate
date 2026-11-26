package com.example.travelmate.ui.trip

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.data.local.seed.TripSamples
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip

/** ViewModel quản lý truy xuất và cập nhật chuyến đi cho TripDetailActivity qua TripRepository (Room). */
class TripDetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TripRepository.from(application)

    fun loadTrip(tripId: String): ManualTrip? {
        val stored = repository.findTrip(tripId)
        if (stored != null) return stored
        if (tripId !in repository.deletedTripIds()) {
            val sample = TripSamples.find(tripId)
            if (sample != null) {
                repository.saveTrip(sample)
                return sample
            }
        }
        return null
    }

    fun findTrip(tripId: String): ManualTrip? = repository.findTrip(tripId)

    fun saveTrip(trip: ManualTrip): Boolean = repository.saveTrip(trip)

    fun deleteTrip(tripId: String): Boolean = repository.deleteTrip(tripId)

    fun endEarly(tripId: String): Boolean = repository.endEarly(tripId)

    fun requirePersonalTrip(tripId: String): Boolean {
        if (repository.findTrip(tripId) != null) return true
        if (tripId in repository.deletedTripIds()) return false
        val sample = TripSamples.find(tripId) ?: return false
        return repository.saveTrip(sample)
    }
}
