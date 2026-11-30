package com.example.travelmate.core.location

import android.content.Context
import android.location.LocationManager
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Foreground one-shot device location reader backed by AndroidX/platform [LocationManager].
 * Supports fine and coarse permissions, bounded timeouts, and coroutine cancellation.
 * Does not request background location, perform geocoding, or persist coordinates.
 */
internal class ForegroundLocation internal constructor(
    private val backend: LocationBackend,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val maxLastKnownAgeMs: Long = DEFAULT_MAX_LAST_KNOWN_AGE_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val supportsFusedProvider: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    private val supportsCoarseGpsFallback: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
) {
    constructor(context: Context) : this(
        backend = AndroidLocationBackend(context)
    )

    fun hasPermission(): Boolean =
        backend.hasFinePermission() || backend.hasCoarsePermission()

    suspend fun current(): GeoPoint? =
        (resolve() as? LocationResolution.Available)?.point

    internal suspend fun resolve(): LocationResolution {
        currentCoroutineContext().ensureActive()

        val hasFine = backend.hasFinePermission()
        val hasCoarse = backend.hasCoarsePermission()
        if (!hasFine && !hasCoarse) {
            return LocationResolution.PermissionDenied
        }

        if (!backend.isLocationEnabled()) {
            return LocationResolution.ProviderDisabled
        }

        val candidates = candidateProviders(hasFine = hasFine)
        val availableProviders = candidates.filter { backend.hasProvider(it) }
        if (availableProviders.isEmpty()) {
            return LocationResolution.Unavailable
        }

        val enabledProviders = availableProviders.filter { backend.isProviderEnabled(it) }
        if (enabledProviders.isEmpty()) {
            return LocationResolution.ProviderDisabled
        }

        val cached = findFreshLastKnown(enabledProviders)
        if (cached != null) {
            return LocationResolution.Available(cached)
        }

        if (timeoutMs <= 0L) {
            return LocationResolution.TimedOut
        }

        var completedWithoutFix = false
        val fix = withTimeoutOrNull(timeoutMs) {
            val point = awaitFirstValidLocation(enabledProviders)
            if (point == null) {
                completedWithoutFix = true
            }
            point
        }

        currentCoroutineContext().ensureActive()

        return when {
            fix != null -> LocationResolution.Available(fix)
            completedWithoutFix -> LocationResolution.Unavailable
            else -> LocationResolution.TimedOut
        }
    }

    private fun candidateProviders(hasFine: Boolean): List<String> = buildList {
        if (supportsFusedProvider) {
            add(PROVIDER_FUSED)
        }
        if (hasFine) {
            add(PROVIDER_GPS)
            add(PROVIDER_NETWORK)
        } else {
            add(PROVIDER_NETWORK)
            if (supportsCoarseGpsFallback) {
                add(PROVIDER_GPS)
            }
        }
    }

    private fun findFreshLastKnown(enabledProviders: List<String>): GeoPoint? {
        if (maxLastKnownAgeMs <= 0L) return null
        val now = nowMs()
        for (provider in enabledProviders) {
            val sample = backend.lastKnownLocation(provider) ?: continue
            if (!sample.point.isValid() || sample.timestampMs <= 0L) continue
            val ageMs = now - sample.timestampMs
            if (ageMs in -MAX_CLOCK_SKEW_MS..maxLastKnownAgeMs) {
                return sample.point
            }
        }
        return null
    }

    private suspend fun awaitFirstValidLocation(providers: List<String>): GeoPoint? =
        suspendCancellableCoroutine { continuation ->
            val remaining = AtomicInteger(providers.size)
            val completed = AtomicBoolean(false)
            val cancelled = AtomicBoolean(false)
            val handles = CopyOnWriteArrayList<LocationCancelHandle>()

            fun cancelAllHandles() {
                for (handle in handles) {
                    runCatching { handle.cancel() }
                }
            }

            continuation.invokeOnCancellation {
                cancelled.set(true)
                cancelAllHandles()
            }

            for (provider in providers) {
                if (cancelled.get() || completed.get()) break
                val handle = backend.requestCurrentLocation(provider) { point ->
                    if (cancelled.get()) return@requestCurrentLocation
                    if (point != null && point.isValid()) {
                        if (completed.compareAndSet(false, true)) {
                            cancelAllHandles()
                            if (continuation.isActive) {
                                continuation.resume(point)
                            }
                        }
                    } else if (remaining.decrementAndGet() == 0) {
                        if (completed.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                }
                handles.add(handle)
                if (cancelled.get() || completed.get()) {
                    runCatching { handle.cancel() }
                }
            }
        }

    internal companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 10_000L
        const val DEFAULT_MAX_LAST_KNOWN_AGE_MS: Long = 30_000L
        private const val MAX_CLOCK_SKEW_MS: Long = 5_000L

        const val PROVIDER_FUSED: String = LocationManager.FUSED_PROVIDER
        const val PROVIDER_GPS: String = LocationManager.GPS_PROVIDER
        const val PROVIDER_NETWORK: String = LocationManager.NETWORK_PROVIDER
    }
}
