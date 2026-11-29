package com.example.travelmate.ui.trip

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.TripRepository
import java.util.Calendar

/** Trạng thái bảng tổng quan trong phạm vi Fragment; đồng bộ với máy chủ cho phiên Firebase và giữ bản đệm Room. */
class TripsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: TripRepository get() = TripRepository.from(getApplication())
    private var lastScopeKey: String? = repository.storageScopeKey

    var dashboard = repository.dashboard(TripDates.iso(Calendar.getInstance()))
        private set
    var isLoading: Boolean = false
        private set
    var errorMessage: String? = null
        private set
    var scrollY: Int = 0
        private set
    private var displayedTripIds: Set<String>? = null
    private var refreshToken: Int = 0

    val isFirebaseSession: Boolean
        get() = repository.isFirebaseSessionActive()

    fun refreshFromCache(): Boolean {
        val repo = repository
        if (repo.storageScopeKey != lastScopeKey) {
            lastScopeKey = repo.storageScopeKey
            displayedTripIds = null
            errorMessage = null
            scrollY = 0
        }
        val currentIds = repo.storedTripIds()
        val hasNewTrip = displayedTripIds?.let { previous -> currentIds.any { it !in previous } } ?: false
        displayedTripIds = currentIds
        dashboard = repo.dashboard(TripDates.iso(Calendar.getInstance()))
        if (hasNewTrip) scrollY = 0
        return hasNewTrip
    }

    fun refreshAsync(onUpdated: (resetScroll: Boolean) -> Unit) {
        val repo = repository
        val scopeAtStart = repo.storageScopeKey
        val token = ++refreshToken
        isLoading = true
        errorMessage = null
        repo.refreshTripsAsync { result ->
            if (token != refreshToken || repository.storageScopeKey != scopeAtStart) return@refreshTripsAsync
            isLoading = false
            when (result) {
                is TripRepository.RemoteOpResult.Success -> {
                    errorMessage = null
                    val reset = refreshFromCache()
                    onUpdated(reset)
                }
                is TripRepository.RemoteOpResult.Error -> {
                    errorMessage = result.message
                    dashboard = repository.dashboard(TripDates.iso(Calendar.getInstance()))
                    onUpdated(false)
                }
            }
        }
    }

    fun setScrollY(y: Int) {
        scrollY = y
    }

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
