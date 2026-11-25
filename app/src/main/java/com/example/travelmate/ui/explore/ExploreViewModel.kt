package com.example.travelmate.ui.explore

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.travelmate.R
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.DiscoveryPlace

data class ExploreMood(val id: Int, val title: Int, val meta: Int, val icon: Int, val fill: String, val category: Int)
data class ExploreTrend(val place: String, val title: Int, val meta: Int, val image: Int, val saveId: Int)
data class ExploreEvent(val title: Int, val meta: Int, val price: Int, val day: Int, val month: Int, val image: Int, val category: Int, val place: String)

class ExploreViewModel(application: Application) : AndroidViewModel(application) {
    private val destinationRepository = DestinationRepository.from(application)

    val moods: List<ExploreMood> = listOf(
        ExploreMood(R.id.explore_mood_relax, R.string.explore_mood_relax, R.string.explore_mood_relax_meta, R.drawable.explore_ic_coffee, "#FFF0E5", 0),
        ExploreMood(R.id.explore_mood_friends, R.string.explore_mood_friends, R.string.explore_mood_friends_meta, R.drawable.explore_ic_users, "#E2F2DA", 0),
        ExploreMood(R.id.explore_mood_escape, R.string.explore_mood_escape, R.string.explore_mood_escape_meta, R.drawable.explore_ic_route, "#DFF3F0", 1),
        ExploreMood(R.id.explore_mood_food, R.string.explore_mood_food, R.string.explore_mood_food_meta, R.drawable.explore_ic_utensils, "#F3EAF9", 2)
    )

    val trends: List<ExploreTrend> = listOf(
        ExploreTrend("da_lat", R.string.explore_dalat, R.string.explore_dalat_meta, R.drawable.discovery_trend_dalat, R.id.explore_save_dalat),
        ExploreTrend("an_bang", R.string.explore_anbang, R.string.explore_anbang_meta, R.drawable.discovery_trend_anbang, R.id.explore_save_anbang)
    )

    val events: List<ExploreEvent> = listOf(
        ExploreEvent(R.string.explore_event_ao, R.string.explore_event_ao_meta, R.string.explore_event_ao_price, R.string.explore_day_28, R.string.explore_month_9, R.drawable.discovery_event_aoshow, 3, DestinationCatalog.ID_A_O_SHOW),
        ExploreEvent(R.string.explore_event_sup, R.string.explore_event_sup_meta, R.string.explore_event_sup_price, R.string.explore_day_29, R.string.explore_month_9, R.drawable.discovery_event_sup, 0, DestinationCatalog.ID_SUP_SUNRISE),
        ExploreEvent(R.string.explore_event_market, R.string.explore_event_market_meta, R.string.explore_event_market_price, R.string.explore_day_03, R.string.explore_month_10, R.drawable.discovery_event_nightmarket, 2, DestinationCatalog.ID_NIGHT_MARKET_TOUR)
    )

    val places: List<DiscoveryPlace> get() = destinationRepository.discoveryPlaces()

    private val _selectedMood = MutableLiveData(-1)
    val selectedMood: LiveData<Int> = _selectedMood

    private val _savedStates = MutableLiveData<Map<String, Boolean>>()
    val savedStates: LiveData<Map<String, Boolean>> = _savedStates

    private val _searchQuery = MutableLiveData("")
    val searchQuery: LiveData<String> = _searchQuery

    private var scrollY: Int = 0

    init {
        refreshSaves()
    }

    fun refreshSaves() {
        val map = mutableMapOf<String, Boolean>()
        trends.forEach { trend ->
            map[trend.place] = destinationRepository.isFavorite(trend.place)
        }
        _savedStates.value = map
    }

    fun isSaved(placeId: String): Boolean = destinationRepository.isFavorite(placeId)

    fun toggleSave(placeId: String): Boolean {
        val result = destinationRepository.toggleFavorite(placeId)
        refreshSaves()
        return result
    }

    fun setSelectedMood(index: Int) {
        _selectedMood.value = index
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setScrollY(y: Int) {
        scrollY = y
    }

    fun getScrollY(): Int = scrollY

    fun inferCategory(query: String): Int {
        val moodCategory = moods.getOrNull(_selectedMood.value ?: -1)?.category ?: 0
        return destinationRepository.categoryFor(query, moodCategory)
    }
}
