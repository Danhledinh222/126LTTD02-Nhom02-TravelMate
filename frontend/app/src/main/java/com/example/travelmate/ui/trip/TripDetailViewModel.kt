package com.example.travelmate.ui.trip

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.data.local.seed.TripSamples
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip

/** ViewModel quản lý truy xuất và cập nhật chuyến đi cho TripDetailActivity qua TripRepository. */
class TripDetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: TripRepository get() = TripRepository.from(getApplication())

    val storageScopeKey: String? get() = repository.storageScopeKey
    val isScopeCurrent: Boolean get() = repository.isScopeCurrent()

    /** Trả về true nếu đang dùng phiên Firebase (cần các thao tác async). */
    val isFirebase: Boolean get() = repository.isFirebaseSessionActive()

    /** Đọc từ Room (không gọi mạng) – dùng cho cả Firebase và khách. */
    fun findTrip(tripId: String): ManualTrip? = repository.findTrip(tripId)

    /** Đọc có fallback TripSamples chỉ khi ở chế độ Khách / Demo. */
    fun resolveLocalTrip(tripId: String): ManualTrip? = repository.resolveTrip(tripId)

    fun requirePersonalTrip(tripId: String): Boolean {
        if (repository.isFirebaseSessionActive()) return repository.findTrip(tripId) != null
        if (repository.findTrip(tripId) != null) return true
        if (tripId in repository.deletedTripIds()) return false
        val sample = TripSamples.find(tripId) ?: return false
        return repository.saveTrip(sample)
    }

    fun expenses(tripId: String) = repository.expenses(tripId)

    fun visitedIds(tripId: String) = repository.visitedIds(tripId)

    // ─── Phiên Khách / Demo – ghi đồng bộ ─────────────────────────────────────

    fun saveTrip(trip: ManualTrip): Boolean = repository.saveTrip(trip)

    fun deleteTrip(tripId: String): Boolean = repository.deleteTrip(tripId)

    fun endEarly(tripId: String): Boolean = repository.endEarly(tripId)

    // ─── Mọi phiên – thao tác async ────────────────────────────────────────────

    fun loadTripDetailAsync(
        tripId: String,
        onResult: (TripRepository.RemoteOpResult<TripRepository.TripDetailSnapshot>) -> Unit
    ) = repository.loadTripDetailAsync(tripId, onResult)

    fun renameTripAsync(
        tripId: String,
        newName: String,
        onResult: (TripRepository.RemoteOpResult<ManualTrip>) -> Unit
    ) = repository.renameTripAsync(tripId, newName, onResult)

    fun updateBudgetAsync(
        tripId: String,
        newBudget: Long,
        onResult: (TripRepository.RemoteOpResult<ManualTrip>) -> Unit
    ) = repository.updateBudgetAsync(tripId, newBudget, onResult)

    fun deleteTripAsync(
        tripId: String,
        onResult: (TripRepository.RemoteOpResult<Unit>) -> Unit
    ) = repository.deleteTripAsync(tripId, onResult)

    fun endEarlyAsync(
        tripId: String,
        onResult: (TripRepository.RemoteOpResult<ManualTrip>) -> Unit
    ) = repository.endEarlyAsync(tripId, onResult)

    fun saveExpenseAsync(
        tripId: String,
        item: ExpenseItem,
        onResult: (TripRepository.RemoteOpResult<List<ExpenseItem>>) -> Unit
    ) = repository.saveExpenseAsync(tripId, item, onResult)

    fun removeExpenseAsync(
        tripId: String,
        expenseId: String,
        onResult: (TripRepository.RemoteOpResult<List<ExpenseItem>>) -> Unit
    ) = repository.removeExpenseAsync(tripId, expenseId, onResult)
}
