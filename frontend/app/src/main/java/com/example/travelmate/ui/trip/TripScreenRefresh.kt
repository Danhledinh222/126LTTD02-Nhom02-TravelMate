package com.example.travelmate.ui.trip

import android.content.Context
import android.widget.LinearLayout
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.profile.ProfileUi

/** Refreshes the Room mirror for secondary screens without doing networking in their render methods. */
internal class TripScreenRefresh {
    var isLoading = false
        private set
    var error: String? = null
        private set
    val isReady: Boolean get() = !isLoading && error == null
    private var generation = 0

    fun refresh(context: Context, tripId: String? = null, render: () -> Unit) {
        val request = ++generation
        val repository = TripRepository.from(context)
        isLoading = repository.isFirebaseSessionActive()
        error = null
        render()
        if (!isLoading) return
        fun complete(result: TripRepository.RemoteOpResult<*>) {
            if (generation != request || !repository.isScopeCurrent()) return
            isLoading = false
            error = (result as? TripRepository.RemoteOpResult.Error)?.message
            render()
        }
        if (tripId == null) repository.refreshTripsAsync(::complete)
        else repository.loadTripDetailAsync(tripId, ::complete)
    }

    fun invalidate() {
        generation++
    }

    fun showStatus(ui: ProfileUi, container: LinearLayout, retry: () -> Unit) {
        val message = error ?: if (isLoading) "Đang cập nhật chuyến đi…" else return
        container.addView(ui.text(message, 13f, color = ProfileUi.MUTED))
        if (error != null) container.addView(ui.action("Thử lại", retry))
        ui.addGap(container, 12)
    }
}
