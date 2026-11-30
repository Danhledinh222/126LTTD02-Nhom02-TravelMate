package com.example.travelmate.ui.explore

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

class ExploreViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val scope: CatalogRepository.BrowseScope,
        val places: List<CatalogPlace> = emptyList(),
        val loading: Boolean = true,
        val error: Boolean = false
    )

    private val catalog = CatalogRepository.from(application)
    private val destinations get() = DestinationRepository.from(getApplication())
    private val _state = MutableLiveData<State>()
    val state: LiveData<State> = _state
    private var request: Job? = null
    var scrollY: Int = 0

    fun refresh(force: Boolean = false) {
        val scope = catalog.currentBrowseScope()
        if (!force && _state.value?.scope == scope) return
        request?.cancel()
        _state.value = State(scope)
        request = viewModelScope.launch {
            _state.value = try {
                State(scope, places = catalog.places(regionId = scope.regionId).items, loading = false)
            } catch (_: IOException) {
                State(scope, loading = false, error = true)
            }
        }
    }

    fun isSaved(place: CatalogPlace) = destinations.isFavorite(place.savedStateId)
    fun toggleSaved(place: CatalogPlace) = destinations.toggleFavorite(place.savedStateId)
}
