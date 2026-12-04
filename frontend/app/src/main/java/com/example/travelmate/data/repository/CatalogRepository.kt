package com.example.travelmate.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.remote.CatalogRemoteGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.remote.TripRemoteGateway.RemoteResult
import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Kho dữ liệu danh mục địa điểm thật từ TravelMate API (/api/places).
 * Không lưu tọa độ GPS xuống bộ nhớ máy; chỉ lưu tùy chọn khu vực thủ công hoặc chế độ vị trí.
 */
class CatalogRepository internal constructor(
    context: Context,
    private val gateway: CatalogRemoteGateway,
    private val networkExecutor: ExecutorService = fallbackExecutor
) {
    constructor(context: Context, apiClient: TravelMateApiClient) : this(
        context = context.applicationContext,
        gateway = CatalogRemoteGateway(apiClient)
    )

    private val appContext = context.applicationContext
    private class Cache {
        val placeCache = ConcurrentHashMap<String, CatalogPlace>()
        @Volatile var cachedRegions: List<CatalogRegion>? = null
    }

    @Volatile
    private var cache = Cache()

    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_CATALOG, Context.MODE_PRIVATE)
    }

    enum class LocationPreferenceMode {
        NATIONWIDE,
        DEVICE_LOCATION,
        MANUAL_REGION
    }

    data class BrowseScope(
        val mode: LocationPreferenceMode,
        val regionId: String? = null,
        val regionName: String? = null
    )

    fun currentBrowseScope(): BrowseScope {
        val rawMode = prefs.getString(KEY_MODE, null)
        val mode = when (rawMode) {
            LocationPreferenceMode.DEVICE_LOCATION.name -> LocationPreferenceMode.DEVICE_LOCATION
            LocationPreferenceMode.MANUAL_REGION.name -> LocationPreferenceMode.MANUAL_REGION
            else -> LocationPreferenceMode.NATIONWIDE
        }
        val regionId = prefs.getString(KEY_REGION_ID, null)?.takeIf { it.isNotBlank() }
        val regionName = prefs.getString(KEY_REGION_NAME, null)?.takeIf { it.isNotBlank() }
        return if (mode == LocationPreferenceMode.MANUAL_REGION && regionId != null) {
            BrowseScope(LocationPreferenceMode.MANUAL_REGION, regionId, regionName)
        } else if (mode == LocationPreferenceMode.DEVICE_LOCATION) {
            BrowseScope(LocationPreferenceMode.DEVICE_LOCATION)
        } else {
            BrowseScope(LocationPreferenceMode.NATIONWIDE)
        }
    }

    fun setUseDeviceLocation() {
        prefs.edit()
            .putString(KEY_MODE, LocationPreferenceMode.DEVICE_LOCATION.name)
            .remove(KEY_REGION_ID)
            .remove(KEY_REGION_NAME)
            .apply()
    }

    fun setManualRegion(regionId: String, regionName: String) {
        prefs.edit()
            .putString(KEY_MODE, LocationPreferenceMode.MANUAL_REGION.name)
            .putString(KEY_REGION_ID, regionId.trim())
            .putString(KEY_REGION_NAME, regionName.trim())
            .apply()
    }

    fun setNationwide() {
        prefs.edit()
            .putString(KEY_MODE, LocationPreferenceMode.NATIONWIDE.name)
            .remove(KEY_REGION_ID)
            .remove(KEY_REGION_NAME)
            .apply()
    }

    fun cachedPlace(id: String): CatalogPlace? = cache.placeCache[id.trim()]

    /** Đổi cả hai cache cùng lúc; yêu cầu đang chạy không thể ghi đè dữ liệu mới. */
    fun invalidateCache() {
        cache = Cache()
    }

    suspend fun regions(forceRefresh: Boolean = false): List<CatalogRegion> {
        val snapshot = cache
        if (!forceRefresh) {
            snapshot.cachedRegions?.let { return it }
        }
        val list = executeAsync { gateway.fetchRegions() }
        snapshot.cachedRegions = list
        return list
    }

    suspend fun places(
        regionId: String? = null,
        query: String? = null,
        category: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
        minStars: Int? = null,
        sort: String? = null,
        homeFeaturedOnly: Boolean = false
    ): CatalogPage {
        val snapshot = cache
        val result = executeAsync {
            gateway.fetchPlaces(
                homeFeaturedOnly = homeFeaturedOnly,
                minStars = minStars,
                sort = sort,
                regionId = regionId,
                query = query,
                category = category,
                page = page,
                pageSize = pageSize
            )
        }
        result.items.forEach { snapshot.placeCache[it.id] = it }
        return result
    }

    suspend fun nearby(
        latitude: Double,
        longitude: Double,
        radiusKm: Double? = null,
        category: String? = null,
        page: Int = 1,
        pageSize: Int = 20
    ): CatalogPage {
        val snapshot = cache
        val result = executeAsync {
            gateway.fetchNearby(
                latitude = latitude,
                longitude = longitude,
                radiusKm = radiusKm,
                category = category,
                page = page,
                pageSize = pageSize
            )
        }
        // Cache public place details for the map, not this user's query-specific distance.
        result.items.forEach { snapshot.placeCache[it.id] = it.copy(distanceKm = null) }
        return result
    }

    suspend fun related(id: String): List<CatalogPlace> = executeAsync { gateway.fetchRelated(id) }.items

    suspend fun place(id: String): CatalogPlace {
        val snapshot = cache
        val result = try {
            executeAsync { gateway.fetchPlace(id) }
        } catch (missing: FileNotFoundException) {
            // A confirmed public 404 must evict a previously cached place, unlike an offline failure.
            snapshot.placeCache.remove(id.trim())
            throw missing
        }
        snapshot.placeCache[result.id] = result
        return result
    }

    private suspend fun <T> executeAsync(call: () -> RemoteResult<T>): T =
        suspendCancellableCoroutine { continuation ->
            val future = networkExecutor.submit {
                if (continuation.isCancelled) return@submit
                val outcome = runCatching { call() }
                if (!continuation.isActive) return@submit
                outcome.fold(
                    onSuccess = { remote ->
                        when (remote) {
                            is RemoteResult.Success -> continuation.resume(remote.value)
                            is RemoteResult.Error -> continuation.resumeWithException(
                                if (remote.isNotFound) FileNotFoundException(remote.message)
                                else IOException(remote.message)
                            )
                        }
                    },
                    onFailure = { throwable ->
                        continuation.resumeWithException(
                            throwable as? IOException ?: IOException(throwable.message ?: "Lỗi kết nối máy chủ.")
                        )
                    }
                )
            }
            continuation.invokeOnCancellation { future.cancel(true) }
        }

    companion object {
        private const val PREFS_CATALOG = "travelmate_catalog_browse"
        private const val KEY_MODE = "location_mode"
        private const val KEY_REGION_ID = "region_id"
        private const val KEY_REGION_NAME = "region_name"

        private val fallbackExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "travelmate-catalog-net").apply { isDaemon = true }
        }

        @Volatile
        private var fallbackInstance: CatalogRepository? = null

        fun from(context: Context): CatalogRepository {
            val app = context.applicationContext as? TravelMateApplication
            if (app != null) return app.container.catalogRepository
            return fallbackInstance ?: synchronized(this) {
                fallbackInstance ?: CatalogRepository(
                    context.applicationContext,
                    TravelMateApiClient.from(context.applicationContext)
                ).also { fallbackInstance = it }
            }
        }
    }
}
