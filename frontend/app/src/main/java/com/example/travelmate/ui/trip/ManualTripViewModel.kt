package com.example.travelmate.ui.trip

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.data.repository.TripRepository.RemoteOpResult
import com.example.travelmate.domain.model.ManualTrip

/** ViewModel điều phối đọc, tải ảnh, lưu và xóa lịch trình của ManualTripActivity qua TripRepository. */
class ManualTripViewModel(application: Application) : AndroidViewModel(application) {
    // Pin writes and their callbacks to the editor's original storage scope.
    private val repository: TripRepository = TripRepository.from(application)
    private val catalogRepository by lazy { CatalogRepository.from(application) }
    internal val catalog by lazy {
        ManualTripCatalog(viewModelScope, { forceRefresh -> catalogRepository.regions(forceRefresh) }) { criteria, page ->
            catalogRepository.places(
                regionId = criteria.region?.id,
                query = criteria.query.takeIf { it.isNotEmpty() },
                category = criteria.category?.code,
                page = page
            )
        }
    }

    val scopeKey: String? get() = repository.storageScopeKey
    val isScopeCurrent: Boolean get() = repository.isScopeCurrent()
    val isFirebase: Boolean get() = repository.isFirebaseSessionActive()

    var isBusy = false
        private set
    val result = MutableLiveData<Outcome?>(null)

    sealed interface Outcome {
        data class Loaded(val trip: ManualTrip) : Outcome
        data class Saved(val trip: ManualTrip) : Outcome
        data class Image(val stopId: String?, val url: String) : Outcome
        data class Failed(val message: String, val isNotFound: Boolean = false) : Outcome
        object Deleted : Outcome
    }

    fun findTrip(id: String): ManualTrip? = repository.findTrip(id)

    fun resolveTrip(id: String): ManualTrip? = repository.resolveTrip(id)

    fun validationError(trip: ManualTrip): String? = TripStore.validationError(trip)

    fun clearOutcome() {
        result.value = null
    }

    fun load(id: String) = runOperation {
        repository.loadTripDetailAsync(id) { complete(it) { detail -> Outcome.Loaded(detail.trip) } }
    }

    fun save(trip: ManualTrip, isNew: Boolean, base: ManualTrip?) = runOperation {
        repository.saveTripAsync(trip, isNew, base) { complete(it, Outcome::Saved) }
    }

    fun delete(id: String) = runOperation {
        repository.deleteTripAsync(id) { complete(it) { Outcome.Deleted } }
    }

    fun upload(stopId: String?, uri: Uri) = runOperation {
        repository.uploadImageAsync(if (stopId == null) "trips" else "stops", uri) {
            complete(it) { url -> Outcome.Image(stopId, url) }
        }
    }

    private fun runOperation(block: () -> Unit) {
        if (isBusy || !isScopeCurrent) return
        isBusy = true
        block()
    }

    private fun <T> complete(response: RemoteOpResult<T>, success: (T) -> Outcome) {
        isBusy = false
        result.value = when (response) {
            is RemoteOpResult.Success -> success(response.data)
            is RemoteOpResult.Error -> Outcome.Failed(response.message, response.isNotFound)
        }
    }
}
