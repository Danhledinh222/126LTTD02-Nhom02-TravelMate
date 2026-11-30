package com.example.travelmate.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.util.Consumer

internal data class LocationSample(
    val point: GeoPoint,
    val timestampMs: Long
)

internal fun interface LocationCancelHandle {
    fun cancel()
}

internal interface LocationBackend {
    fun hasFinePermission(): Boolean
    fun hasCoarsePermission(): Boolean
    fun isLocationEnabled(): Boolean
    fun hasProvider(provider: String): Boolean
    fun isProviderEnabled(provider: String): Boolean
    fun lastKnownLocation(provider: String): LocationSample?
    fun requestCurrentLocation(
        provider: String,
        onResult: (GeoPoint?) -> Unit
    ): LocationCancelHandle
}

internal class AndroidLocationBackend(context: Context) : LocationBackend {
    private val appContext: Context = context.applicationContext ?: context
    private val locationManager: LocationManager? =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    override fun hasFinePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    override fun hasCoarsePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    override fun isLocationEnabled(): Boolean =
        locationManager?.let { lm ->
            runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(false)
        } ?: false

    override fun hasProvider(provider: String): Boolean =
        locationManager?.let { lm ->
            runCatching { LocationManagerCompat.hasProvider(lm, provider) }.getOrDefault(false)
        } ?: false

    override fun isProviderEnabled(provider: String): Boolean =
        locationManager?.let { lm ->
            runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        } ?: false

    @SuppressLint("MissingPermission")
    override fun lastKnownLocation(provider: String): LocationSample? {
        val lm = locationManager ?: return null
        if (!hasFinePermission() && !hasCoarsePermission()) return null
        val location = try {
            lm.getLastKnownLocation(provider)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        val point = location.toValidGeoPointOrNull() ?: return null
        return LocationSample(point = point, timestampMs = location.time)
    }

    @SuppressLint("MissingPermission")
    override fun requestCurrentLocation(
        provider: String,
        onResult: (GeoPoint?) -> Unit
    ): LocationCancelHandle {
        val lm = locationManager
        if (lm == null || (!hasFinePermission() && !hasCoarsePermission())) {
            onResult(null)
            return NoOpCancelHandle
        }
        val signal = CancellationSignal()
        val executor = ContextCompat.getMainExecutor(appContext)
        return try {
            LocationManagerCompat.getCurrentLocation(
                lm,
                provider,
                signal,
                executor,
                Consumer<Location?> { location ->
                    onResult(location?.toValidGeoPointOrNull())
                }
            )
            LocationCancelHandle { signal.cancel() }
        } catch (_: SecurityException) {
            onResult(null)
            NoOpCancelHandle
        } catch (_: IllegalArgumentException) {
            onResult(null)
            NoOpCancelHandle
        } catch (_: Exception) {
            onResult(null)
            NoOpCancelHandle
        }
    }

    private fun Location.toValidGeoPointOrNull(): GeoPoint? {
        val point = GeoPoint(latitude = latitude, longitude = longitude)
        return point.takeIf { it.isValid() }
    }

    private object NoOpCancelHandle : LocationCancelHandle {
        override fun cancel() = Unit
    }
}
