package com.example.travelmate.ui.explore

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.travelmate.data.remote.ExploreEditorialFeed
import com.example.travelmate.data.remote.ExploreEditorialRemoteGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

class ExploreViewModel(application: Application) : AndroidViewModel(application) {
    internal data class State(
        val scope: CatalogRepository.BrowseScope,
        val places: List<CatalogPlace> = emptyList(),
        val loading: Boolean = true,
        val error: Boolean = false
    )

    private val catalog = CatalogRepository.from(application)
    private val editorialGateway = ExploreEditorialRemoteGateway(TravelMateApiClient.from(application))
    private val destinations get() = DestinationRepository.from(getApplication())
    private val _state = MutableLiveData<State>()
    internal val state: LiveData<State> = _state
    internal data class EditorialState(
        val feed: ExploreEditorialFeed = ExploreEditorialFeed(),
        val loading: Boolean = false,
        val error: Boolean = false
    )

    private val _editorial = MutableLiveData<EditorialState>()
    internal val editorial: LiveData<EditorialState> = _editorial
    private var mapRequest: Job? = null
    private var editorialRequest: Job? = null
    var scrollY: Int = 0
    var selectedMood: Int = -1

    fun refresh() {
        val scope = catalog.currentBrowseScope()
        if (_state.value?.scope == scope) return
        refreshMap(scope)
        refreshEditorial(scope)
    }

    fun retryMap() = refreshMap(catalog.currentBrowseScope())

    private fun refreshMap(scope: CatalogRepository.BrowseScope) {
        mapRequest?.cancel()
        _state.value = State(scope)
        mapRequest = viewModelScope.launch {
            _state.value = try {
                State(scope, places = catalog.places(regionId = scope.regionId).items, loading = false)
            } catch (_: IOException) {
                State(scope, loading = false, error = true)
            }
        }
    }

    fun retryEditorial() = refreshEditorial(catalog.currentBrowseScope())

    private fun refreshEditorial(scope: CatalogRepository.BrowseScope) {
        editorialRequest?.cancel()
        _editorial.value = EditorialState(loading = true)
        editorialRequest = viewModelScope.launch {
            _editorial.value = try {
                EditorialState(feed = editorialGateway.fetch(regionId = scope.regionId))
            } catch (_: IOException) {
                EditorialState(error = true)
            }
        }
    }

    fun isSaved(place: CatalogPlace) = destinations.isFavorite(place.savedStateId)
    fun toggleSaved(place: CatalogPlace) = destinations.toggleFavorite(place.savedStateId)
}
