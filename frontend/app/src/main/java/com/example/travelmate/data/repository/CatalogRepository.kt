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

    private fun activeBrowseOwner() = AuthRepository.from(appContext).activeStorageScopeKey()

    private fun scoped(key: String, owner: String) = "$key:$owner"

    fun currentBrowseScope(): BrowseScope = currentBrowseScope(activeBrowseOwner())

    internal fun currentBrowseScope(owner: String): BrowseScope = homeBrowseScope(
        fallback = nonDeviceBrowseScope(owner),
        nearbySelected = prefs.getBoolean(scoped(KEY_NEARBY_SELECTED, owner), false),
        consent = homeLocationConsent(owner)
    )

    internal fun nonDeviceBrowseScope(owner: String): BrowseScope {
        // Keep a legacy manual region as a default until the account chooses a region of its own.
        // A legacy DEVICE_LOCATION or old handled flag is never evidence of affirmative consent.
        val hasAccountScope = prefs.contains(scoped(KEY_MODE, owner))
        fun read(key: String) = prefs.getString(if (hasAccountScope) scoped(key, owner) else key, null)
        val mode = read(KEY_MODE)
        val regionId = read(KEY_REGION_ID)?.takeIf { it.isNotBlank() }
        val regionName = read(KEY_REGION_NAME)?.takeIf { it.isNotBlank() }
        return if (mode == LocationPreferenceMode.MANUAL_REGION.name && regionId != null) {
            BrowseScope(LocationPreferenceMode.MANUAL_REGION, regionId, regionName)
        } else {
            BrowseScope(LocationPreferenceMode.NATIONWIDE)
        }
    }

    private fun homeLocationConsent(owner: String): HomeLocationConsent? {
        val saved = prefs.getString(scoped(KEY_HOME_LOCATION_CONSENT, owner), null)
        return HomeLocationConsent.entries.firstOrNull { it.name == saved }
    }

    internal fun shouldOfferHomeLocationConsent(owner: String): Boolean = homeLocationConsent(owner) == null

    internal fun isHomeLocationConsentPending(owner: String) = homeLocationConsent(owner) == HomeLocationConsent.OFFERED

    internal fun markHomeLocationConsentOffered(owner: String) {
        prefs.edit()
            .putString(scoped(KEY_HOME_LOCATION_CONSENT, owner), HomeLocationConsent.OFFERED.name)
            .remove(scoped(KEY_NEARBY_SELECTED, owner))
            .apply()
    }

    internal fun recordHomeLocationConsent(owner: String, accepted: Boolean) {
        val consent = if (accepted) HomeLocationConsent.REQUESTED else HomeLocationConsent.DECLINED
        prefs.edit()
            .putString(scoped(KEY_HOME_LOCATION_CONSENT, owner), consent.name)
            .apply { if (!accepted) remove(scoped(KEY_NEARBY_SELECTED, owner)) }
            .apply()
    }

    internal fun hasHomeLocationConsent(owner: String): Boolean = when (homeLocationConsent(owner)) {
        HomeLocationConsent.REQUESTED, HomeLocationConsent.ACCEPTED -> true
        else -> false
    }

    fun wasNearbyPermissionDenied(): Boolean = prefs.getBoolean(KEY_NEARBY_PERMISSION_DENIED, false)

    fun recordNearbyPermissionResult(granted: Boolean) {
        prefs.edit().putBoolean(KEY_NEARBY_PERMISSION_DENIED, !granted).apply()
    }

    fun setUseDeviceLocation() = setUseDeviceLocation(activeBrowseOwner())

    internal fun setUseDeviceLocation(owner: String) {
        if (hasHomeLocationConsent(owner)) {
            prefs.edit()
                .putString(scoped(KEY_HOME_LOCATION_CONSENT, owner), HomeLocationConsent.ACCEPTED.name)
                .putBoolean(scoped(KEY_NEARBY_SELECTED, owner), true)
                .apply()
        }
    }

    internal fun stopUsingDeviceLocation(owner: String) {
        prefs.edit().remove(scoped(KEY_NEARBY_SELECTED, owner)).apply()
    }

    // A manual choice overrides any pending prompt/result, including one in another Home instance.
    // If this account hasn't seen consent yet, selecting a region is not itself an answer.
    private fun editManualScope(owner: String) = prefs.edit().apply {
        remove(scoped(KEY_NEARBY_SELECTED, owner))
        when (homeLocationConsent(owner)) {
            HomeLocationConsent.OFFERED, HomeLocationConsent.REQUESTED ->
                putString(scoped(KEY_HOME_LOCATION_CONSENT, owner), HomeLocationConsent.DECLINED.name)
            else -> Unit
        }
    }

    fun setManualRegion(regionId: String, regionName: String) = setManualRegion(activeBrowseOwner(), regionId, regionName)

    internal fun setManualRegion(owner: String, regionId: String, regionName: String) {
        editManualScope(owner)
            .putString(scoped(KEY_MODE, owner), LocationPreferenceMode.MANUAL_REGION.name)
            .putString(scoped(KEY_REGION_ID, owner), regionId.trim())
            .putString(scoped(KEY_REGION_NAME, owner), regionName.trim())
            .apply()
    }

    fun setNationwide() = setNationwide(activeBrowseOwner())

    internal fun setNationwide(owner: String) {
        editManualScope(owner)
            .putString(scoped(KEY_MODE, owner), LocationPreferenceMode.NATIONWIDE.name)
            .remove(scoped(KEY_REGION_ID, owner))
            .remove(scoped(KEY_REGION_NAME, owner))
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
        private const val KEY_HOME_LOCATION_CONSENT = "home_approximate_location_consent_v1"
        private const val KEY_NEARBY_SELECTED = "home_nearby_selected"
        private const val KEY_NEARBY_PERMISSION_DENIED = "nearby_permission_denied"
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
