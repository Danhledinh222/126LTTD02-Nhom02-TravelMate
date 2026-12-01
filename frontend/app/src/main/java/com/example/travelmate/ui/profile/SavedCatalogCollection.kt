package com.example.travelmate.ui.profile

import com.example.travelmate.domain.model.CatalogPlace
import java.io.FileNotFoundException
import java.io.IOException

/** One read-only snapshot of the current scope's catalog favorites. Never remove an ID on a failed lookup. */
internal data class SavedCatalogCollection(
    val ids: List<String> = emptyList(),
    private val byId: Map<String, CatalogPlace> = emptyMap(),
    val offline: Boolean = false,
    val missing: Int = 0,
    val failed: Int = 0
) {
    fun place(id: String): CatalogPlace? = byId[id]
    val places: List<CatalogPlace> get() = ids.mapNotNull(byId::get)
    val unresolved: Int get() = ids.size - byId.size - missing - failed
    val isLoading: Boolean get() = unresolved > 0 && !offline
    val canRetry: Boolean get() = (offline && unresolved > 0) || missing + failed > 0

    /** Retry the displayed IDs, retaining resolved rows even if the catalog cache changes. */
    fun retry(cached: (String) -> CatalogPlace?, offline: Boolean): SavedCatalogCollection =
        if (offline) copy(offline = true) // No new lookup: retain known missing/failed results.
        else start(ids, { id -> byId[id] ?: cached(id) }, offline = false)

    suspend fun resolve(fetch: suspend (String) -> CatalogPlace, isOffline: () -> Boolean): SavedCatalogCollection {
        if (!isLoading) return this
        val found = byId.toMutableMap()
        var notFound = 0
        var errors = 0
        var disconnected = false
        for (id in ids) {
            if (id in found) continue
            if (isOffline()) {
                disconnected = true
                break
            }
            try {
                val place = fetch(id)
                if (place.id == id) found[id] = place else errors++
            } catch (_: FileNotFoundException) {
                notFound++
            } catch (_: IOException) {
                if (isOffline()) {
                    disconnected = true
                    break
                }
                errors++
            }
        }
        return copy(byId = found, offline = disconnected, missing = notFound, failed = errors)
    }

    companion object {
        fun start(ids: List<String>, cached: (String) -> CatalogPlace?, offline: Boolean): SavedCatalogCollection {
            val requested = ids.distinct()
            val found = requested.mapNotNull { id -> cached(id)?.takeIf { it.id == id } }.associateBy { it.id }
            return SavedCatalogCollection(requested, found, offline)
        }
    }
}
