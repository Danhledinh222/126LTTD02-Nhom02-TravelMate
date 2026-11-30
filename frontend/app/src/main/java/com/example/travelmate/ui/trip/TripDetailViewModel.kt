package com.example.travelmate.ui.trip

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip

/** ViewModel quản lý truy xuất và cập nhật chuyến đi cho TripDetailActivity qua TripRepository. */
class TripDetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TripRepository.from(application)

    val storageScopeKey: String? get() = repository.storageScopeKey
    val isScopeCurrent: Boolean get() = repository.isScopeCurrent()

    /** Trả về true nếu đang dùng phiên Firebase (cần các thao tác async). */
    val isFirebase: Boolean get() = repository.isFirebaseSessionActive()

    /** Đọc từ Room (không gọi mạng) – dùng cho cả Firebase và khách. */
    fun findTrip(tripId: String): ManualTrip? = repository.findTrip(tripId)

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

    // Keep the operation across rotation, but never deliver a result to another account or trip.
    internal data class Completion(val tripId: String, val scope: String?, val result: TripRepository.RemoteOpResult<ManualTrip>)
    private val _completion = MutableLiveData<Completion?>()
    internal val completion: LiveData<Completion?> get() = _completion
    internal var completing = false
        private set

    internal fun completeTrip(tripId: String) {
        if (completing || _completion.value != null) return
        val owner = repository
        if (!owner.isScopeCurrent()) return
        completing = true
        owner.endEarlyAsync(tripId) { result ->
            completing = false
            if (owner.isScopeCurrent()) _completion.value = Completion(tripId, owner.storageScopeKey, result)
        }
    }

    internal fun consumeCompletion(): Completion? = _completion.value?.also { _completion.value = null }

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
