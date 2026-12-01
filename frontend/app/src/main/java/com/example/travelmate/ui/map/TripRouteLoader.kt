package com.example.travelmate.ui.map

import android.content.Context
import android.util.Log
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bound to the screen's original user scope. A late result cannot replace a newer day/trip. */
internal class TripRouteLoader(context: Context) {
    val trips = TripRepository.from(context)
    private val catalog = CatalogRepository.from(context)
    val destinations = DestinationRepository.from(context)
    val scopeKey get() = trips.storageScopeKey
    val isCurrent get() = trips.isScopeCurrent()
    private var generation = 0
    private var job: Job? = null

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }

    fun load(scope: CoroutineScope, trip: ManualTrip, visitedOnly: Boolean, day: Int, show: (TripMapData.Route) -> Unit) {
        cancel()
        val request = generation
        if (!isCurrent) return
        job = scope.launch {
            // Room reads (including legacy import) are not on the rendering thread. All metadata
            // lookups use this loader's captured repository, not a new account after an await.
            val local = mutableMapOf<String, TripMapData.Point?>()
            fun saved(id: String): TripMapData.Point? {
                if (!isCurrent) return null
                if (id !in local) local[id] = destinations.findLocalPlace(id)?.takeIf { it.id == id && it.hasExplicitCoordinates }?.let {
                    TripMapData.Point.from(it.latitude, it.longitude)
                }
                return local[id]
            }
            suspend fun read(fallback: TripMapData.Route, block: suspend () -> TripMapData.Route) = try {
                withContext(Dispatchers.IO) { block() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("TripRouteLoader", "Could not read route data", error)
                fallback.copy(stops = fallback.stops.map { it.copy(pendingCatalogId = null) }, readFailed = true)
            }
            val preview = read(TripMapData.Route(emptyList())) {
                val rows = TripMapData.stops(trips, trip, visitedOnly, day)
                TripMapData.preview(rows, catalog::cachedPlace, ::saved)
            }
            if (request != generation || !isCurrent) return@launch
            show(preview)
            if (preview.loading) {
                val completed = read(preview) { TripMapData.resolve(preview, catalog::place, ::saved) }
                if (request == generation && isCurrent) show(completed)
            }
        }
    }
}

internal const val ROUTE_LEGEND = "Đường nối các ghim theo thứ tự ngày, giờ lịch trình; không phải đường đã đi hay chỉ đường."

internal fun TripMapData.Route?.statusText(visitedOnly: Boolean): String? = when {
    this == null -> "Đang tải các điểm dừng…"
    readFailed && stops.isEmpty() -> "Không thể tải dữ liệu vị trí điểm dừng."
    stops.isEmpty() -> if (visitedOnly) "Chưa ghi nhận điểm dừng đã ghé trong lựa chọn này." else "Không có điểm dừng trong lựa chọn này."
    else -> listOfNotNull(
        if (readFailed) "Không thể tải đầy đủ vị trí điểm dừng." else null,
        if (loading) "Đang tra cứu vị trí từ danh mục…" else null,
        if (failed > 0) "Không tải được vị trí danh mục cho $failed điểm dừng." else null,
        stops.count { it.point == null && it.pendingCatalogId == null && !it.lookupFailed }.takeIf { it > 0 && !readFailed }?.let {
            "$it điểm dừng chưa có tọa độ."
        },
        if (cached > 0) "$cached ghim từ danh mục đã lưu đệm." else null
    ).joinToString(" ").ifBlank { null }
}
