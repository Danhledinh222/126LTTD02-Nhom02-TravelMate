package com.example.travelmate.ui.trip

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.travelmate.BuildConfig
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.PlannerGateway
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.TripScope
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.data.remote.PlannerDraft
import com.example.travelmate.data.remote.PlannerOrigin
import com.example.travelmate.ui.destination.catalogPlaceId
import com.example.travelmate.ui.destination.catalogTripIdError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** Holds the one in-flight request (and its result) across Activity recreation, never across process death. */
internal class AiTripPlannerViewModel(
    val scopeKey: String,
    private val currentScope: () -> String,
    private val source: Source,
    private val testScope: CoroutineScope? = null
) : ViewModel() {
    private val scope: CoroutineScope get() = testScope ?: viewModelScope
    data class Preferences(
        val region: CatalogRegion,
        val start: String,
        val end: String,
        val people: Int,
        val budget: Long,
        val travelType: String,
        val pace: Pace,
        val interests: List<Interest>
    ) {
        val days: Int get() = TripDates.days(start, end)
    }

    enum class Pace(val code: String, val label: String) {
        RELAXED("relaxed", "Thong thả"), BALANCED("balanced", "Cân bằng"), ACTIVE("active", "Năng động")
    }

    enum class Interest(val code: String, val label: String) {
        FOOD("food", "Ẩm thực"), NATURE("nature", "Thiên nhiên"), BEACH("beach", "Biển"), CULTURE("culture", "Văn hóa")
    }

    class Source(
        val regions: suspend (forceRefresh: Boolean) -> List<CatalogRegion>,
        val generate: suspend (
            regionId: String, days: Int, people: Int, budget: Long, pace: String, interests: List<String>
        ) -> PlannerDraft
    )

    sealed interface Regions {
        object Idle : Regions
        object Loading : Regions
        object Failed : Regions
        data class Ready(val items: List<CatalogRegion>) : Regions
    }

    sealed interface Generation {
        object Idle : Generation
        object Running : Generation
        object ScopeChanged : Generation
        data class Failed(val message: String) : Generation
        data class Ready(val draft: ManualTrip, val origin: PlannerOrigin, val openDays: List<Int>) : Generation
    }

    private val _regions = MutableStateFlow<Regions>(Regions.Idle)
    val regions = _regions.asStateFlow()
    private val _generation = MutableStateFlow<Generation>(Generation.Idle)
    val generation = _generation.asStateFlow()
    private var regionsJob: Job? = null
    private var generationJob: Job? = null
    private var invalidated = false

    fun checkScope(): Boolean {
        if (invalidated) return false
        if (scopeKey == currentScope()) return true
        invalidated = true
        regionsJob?.cancel()
        generationJob?.cancel()
        _regions.value = Regions.Idle
        _generation.value = Generation.ScopeChanged
        return false
    }

    fun region(id: String): CatalogRegion? = (regions.value as? Regions.Ready)?.items?.firstOrNull { it.id == id }

    fun loadRegions(forceRefresh: Boolean = false) {
        if (!checkScope() || _regions.value == Regions.Loading || (!forceRefresh && _regions.value != Regions.Idle)) return
        _regions.value = Regions.Loading
        regionsJob = scope.launch {
            val result = try {
                Regions.Ready(source.regions(forceRefresh).distinctBy(CatalogRegion::id))
            } catch (_: IOException) {
                Regions.Failed
            }
            ensureActive()
            if (checkScope()) _regions.value = result
        }
    }

    fun generate(preferences: Preferences) {
        if (!checkScope() || _generation.value != Generation.Idle) return
        _generation.value = Generation.Running
        generationJob = scope.launch {
            val result = try {
                val result = source.generate(
                    preferences.region.id, preferences.days, preferences.people, preferences.budget,
                    preferences.pace.code, preferences.interests.map(Interest::code)
                )
                val stops = result.stops
                val draft = ManualTrip(
                    name = "Khám phá ${preferences.region.name}",
                    destinationId = preferences.region.toManualDestination().id,
                    destinationName = preferences.region.name,
                    startDate = preferences.start,
                    endDate = preferences.end,
                    budget = preferences.budget,
                    people = preferences.people,
                    travelType = preferences.travelType,
                    interests = preferences.interests.map(Interest::label),
                    pace = preferences.pace.label,
                    stops = stops.toList(),
                    coverImageUrl = stops.firstNotNullOfOrNull { it.imageUrl?.takeIf(String::isNotBlank) }
                )
                if (draft.stops.any { it.catalogPlaceId == null || it.title.isBlank() } ||
                    draft.catalogTripIdError() != null || TripStore.validationError(draft) != null
                ) {
                    Generation.Failed("Không nhận được lịch trình hợp lệ từ máy chủ. Vui lòng thử lại hoặc tự lên lịch trình.")
                } else {
                    Generation.Ready(draft, result.origin, result.openDays)
                }
            } catch (error: IOException) {
                // The gateway provides localized messages and never passes through the provider response body.
                Generation.Failed(error.message ?: "Không thể tạo lịch trình AI lúc này. Vui lòng thử lại.")
            }
            ensureActive()
            if (checkScope()) _generation.value = result
        }
    }

    fun clearGeneration() {
        generationJob?.cancel()
        generationJob = null
        if (checkScope()) _generation.value = Generation.Idle
    }

    companion object {
        @VisibleForTesting
        internal var debugSource: Source? = null

        fun create(context: Context, scopeKey: String): AiTripPlannerViewModel {
            val app = context.applicationContext
            val session = FirebaseSession.from(app)
            val source = (if (BuildConfig.DEBUG) debugSource else null) ?: Source(
                regions = CatalogRepository.from(app)::regions,
                generate = PlannerGateway.from(app)::generate
            )
            return AiTripPlannerViewModel(scopeKey, { TripScope.key(session.activeIdentity()) }, source)
        }
    }
}
