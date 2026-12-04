package com.example.travelmate.ui.explore

import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

internal enum class DiscoveryCategory(val code: String) {
    BEACH("beach"), NATURE("nature"), FOOD("food"), CULTURE("culture");

    companion object {
        fun fromCode(code: String?): DiscoveryCategory? =
            entries.firstOrNull { it.code == code?.trim()?.lowercase(Locale.ROOT) }

        fun fromLaunch(allCategories: Boolean, catalogCode: String?, legacyIndex: Int): DiscoveryCategory? = when {
            allCategories -> null
            catalogCode != null -> fromCode(catalogCode)
            else -> entries[legacyIndex.coerceIn(entries.indices)]
        }
    }
}

internal data class DiscoveryRegion(val id: String, val name: String?)

internal enum class DiscoverySort(val code: String) {
    NAME("name"), RATING("rating");

    companion object {
        fun fromCode(code: String?) = entries.firstOrNull { it.code == code } ?: NAME
    }
}

/** All applied criteria identify one server-paged result set. */
internal class DiscoveryCatalogSearch(
    private val scope: CoroutineScope,
    private val fetch: suspend (Criteria, page: Int) -> CatalogPage
) {
    data class Criteria(
        val query: String = "",
        val category: DiscoveryCategory? = null,
        val region: DiscoveryRegion? = null,
        val minStars: Int? = null,
        val sort: DiscoverySort = DiscoverySort.NAME
    ) {
        val hasRatingCriteria: Boolean get() = minStars != null || sort != DiscoverySort.NAME

        fun normalized() = copy(query = query.trim().take(MAX_QUERY_LENGTH))
    }

    enum class Status { LOADING, READY, ERROR }

    data class State(
        val criteria: Criteria,
        val places: List<CatalogPlace> = emptyList(),
        val nextPage: Int? = 1,
        val status: Status = Status.LOADING
    )

    private val _state = MutableStateFlow<State?>(null)
    val state = _state.asStateFlow()
    private var request: Job? = null
    private var waitingForDebounce = false

    fun submit(criteria: Criteria, debounce: Boolean = false) {
        val normalized = criteria.normalized()
        val current = _state.value
        if (current != null && current.criteria == normalized) {
            if (debounce || (current.status != Status.ERROR && !waitingForDebounce)) return
            request?.cancel()
            load(if (current.status == Status.ERROR) current else State(normalized), debounce = false)
            return
        }
        request?.cancel()
        load(State(normalized), debounce)
    }

    /** Loads the next page, or retries the failed page without clearing already loaded places. */
    fun loadNext() {
        val current = _state.value ?: return
        if (current.status != Status.LOADING && current.nextPage != null) load(current)
    }

    /** Retries the current failed page without clearing already loaded places. */
    fun retry() {
        val current = _state.value ?: return
        if (current.status == Status.ERROR) load(current)
    }

    private fun load(current: State, debounce: Boolean = false) {
        val page = current.nextPage ?: return
        _state.value = current.copy(status = Status.LOADING)
        waitingForDebounce = debounce
        request = scope.launch {
            if (debounce) delay(SEARCH_DEBOUNCE_MS)
            waitingForDebounce = false
            try {
                val result = fetch(current.criteria, page)
                ensureActive()
                _state.value = current.copy(
                    places = (current.places + result.items).distinctBy(CatalogPlace::id),
                    nextPage = if (result.hasMore) result.page + 1 else null,
                    status = Status.READY
                )
            } catch (_: IOException) {
                ensureActive()
                _state.value = current.copy(status = Status.ERROR)
            }
        }
    }

    companion object {
        const val MAX_QUERY_LENGTH = 120
        private const val SEARCH_DEBOUNCE_MS = 300L
    }
}
