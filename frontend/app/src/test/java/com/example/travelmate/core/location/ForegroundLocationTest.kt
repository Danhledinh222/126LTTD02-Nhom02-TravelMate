package com.example.travelmate.core.location

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ForegroundLocationTest {

    private class FakeBackend : LocationBackend {
        var finePermission: Boolean = true
        var coarsePermission: Boolean = true
        var locationEnabled: Boolean = true
        val existingProviders = mutableSetOf<String>()
        val enabledProviders = mutableSetOf<String>()
        val lastKnownByProvider = mutableMapOf<String, LocationSample?>()

        val requestedProviders = CopyOnWriteArrayList<String>()
        val cancelledProviders = CopyOnWriteArrayList<String>()
        val cancelCount = AtomicInteger(0)

        var requestHandler: (provider: String, onResult: (GeoPoint?) -> Unit) -> Unit = { _, _ -> }

        override fun hasFinePermission(): Boolean = finePermission
        override fun hasCoarsePermission(): Boolean = coarsePermission
        override fun isLocationEnabled(): Boolean = locationEnabled
        override fun hasProvider(provider: String): Boolean = provider in existingProviders
        override fun isProviderEnabled(provider: String): Boolean =
            provider in existingProviders && provider in enabledProviders

        override fun lastKnownLocation(provider: String): LocationSample? {
            requestedProviders.add("lastKnown:$provider")
            return lastKnownByProvider[provider]
        }

        override fun requestCurrentLocation(
            provider: String,
            onResult: (GeoPoint?) -> Unit
        ): LocationCancelHandle {
            requestedProviders.add(provider)
            requestHandler(provider, onResult)
            return object : LocationCancelHandle {
                private var cancelled = false
                override fun cancel() {
                    if (!cancelled) {
                        cancelled = true
                        cancelCount.incrementAndGet()
                        cancelledProviders.add(provider)
                    }
                }
            }
        }
    }

    @Test
    fun hasPermission_supportsFineOrCoarse() {
        val backend = FakeBackend()
        val location = ForegroundLocation(backend = backend)

        backend.finePermission = false
        backend.coarsePermission = false
        assertFalse(location.hasPermission())

        backend.coarsePermission = true
        assertTrue(location.hasPermission())

        backend.coarsePermission = false
        backend.finePermission = true
        assertTrue(location.hasPermission())

        backend.coarsePermission = true
        assertTrue(location.hasPermission())
    }

    @Test
    fun resolve_returnsPermissionDeniedAndNullWhenNoPermission() = runBlocking {
        val backend = FakeBackend().apply {
            finePermission = false
            coarsePermission = false
        }
        val location = ForegroundLocation(backend = backend)

        assertEquals(LocationResolution.PermissionDenied, location.resolve())
        assertNull(location.current())
        assertTrue(backend.requestedProviders.isEmpty())
    }

    @Test
    fun resolve_returnsProviderDisabledWhenSystemLocationIsOff() = runBlocking {
        val backend = FakeBackend().apply {
            locationEnabled = false
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
        }
        val location = ForegroundLocation(backend = backend)

        assertEquals(LocationResolution.ProviderDisabled, location.resolve())
        assertNull(location.current())
        assertTrue(backend.requestedProviders.isEmpty())
    }

    @Test
    fun resolve_returnsProviderDisabledWhenProvidersExistButDisabled() = runBlocking {
        val backend = FakeBackend().apply {
            locationEnabled = true
            existingProviders.addAll(listOf("gps", "network"))
            // enabledProviders intentionally empty
        }
        val location = ForegroundLocation(
            backend = backend,
            supportsFusedProvider = false,
            supportsCoarseGpsFallback = false
        )

        assertEquals(LocationResolution.ProviderDisabled, location.resolve())
        assertNull(location.current())
    }

    @Test
    fun resolve_returnsUnavailableWhenNoCandidateProviderExists() = runBlocking {
        val backend = FakeBackend().apply {
            locationEnabled = true
            // existingProviders intentionally empty
        }
        val location = ForegroundLocation(
            backend = backend,
            supportsFusedProvider = false,
            supportsCoarseGpsFallback = false
        )

        assertEquals(LocationResolution.Unavailable, location.resolve())
        assertNull(location.current())
    }

    @Test
    fun coarseOnlyPreApi31_usesNetworkAndDoesNotTouchGps() = runBlocking {
        val backend = FakeBackend().apply {
            finePermission = false
            coarsePermission = true
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            lastKnownByProvider["gps"] = LocationSample(GeoPoint(10.0, 106.0), timestampMs = 95_000L)
            requestHandler = { provider, onResult ->
                if (provider == "network") {
                    onResult(GeoPoint(16.0544, 108.2022))
                }
            }
        }
        val location = ForegroundLocation(
            backend = backend,
            nowMs = { 100_000L },
            supportsFusedProvider = false,
            supportsCoarseGpsFallback = false
        )

        val result = location.current()
        assertEquals(GeoPoint(16.0544, 108.2022), result)
        assertFalse(backend.requestedProviders.contains("gps"))
        assertFalse(backend.requestedProviders.contains("lastKnown:gps"))
        assertTrue(backend.requestedProviders.contains("network"))
    }

    @Test
    fun coarseOnlyPreApi31_returnsUnavailableWhenOnlyGpsExists() = runBlocking {
        val backend = FakeBackend().apply {
            finePermission = false
            coarsePermission = true
            existingProviders.add("gps")
            enabledProviders.add("gps")
        }
        val location = ForegroundLocation(
            backend = backend,
            supportsFusedProvider = false,
            supportsCoarseGpsFallback = false
        )

        assertEquals(LocationResolution.Unavailable, location.resolve())
        assertNull(location.current())
    }

    @Test
    fun freshLastKnownLocation_isReturnedInPriorityOrderWithoutActiveRequest() = runBlocking {
        val backend = FakeBackend().apply {
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            lastKnownByProvider["gps"] = LocationSample(GeoPoint(16.0471, 108.2068), timestampMs = 85_000L)
            lastKnownByProvider["network"] = LocationSample(GeoPoint(16.0000, 108.0000), timestampMs = 99_000L)
        }
        val location = ForegroundLocation(
            backend = backend,
            nowMs = { 100_000L },
            maxLastKnownAgeMs = 30_000L,
            supportsFusedProvider = false
        )

        val point = location.current()
        assertEquals(GeoPoint(16.0471, 108.2068), point)
        assertFalse(backend.requestedProviders.contains("gps"))
        assertFalse(backend.requestedProviders.contains("network"))
    }

    @Test
    fun staleOrInvalidLastKnown_fallsBackToActiveOneShotFix() = runBlocking {
        val backend = FakeBackend().apply {
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            lastKnownByProvider["gps"] = LocationSample(GeoPoint(10.0, 106.0), timestampMs = 50_000L) // stale (50s old)
            lastKnownByProvider["network"] = LocationSample(GeoPoint(Double.NaN, 108.0), timestampMs = 99_000L) // invalid
            requestHandler = { provider, onResult ->
                if (provider == "network") {
                    onResult(GeoPoint(21.0285, 105.8542))
                }
            }
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 500L,
            nowMs = { 100_000L },
            maxLastKnownAgeMs = 30_000L,
            supportsFusedProvider = false
        )

        val point = location.current()
        assertEquals(GeoPoint(21.0285, 105.8542), point)
        assertTrue(backend.requestedProviders.contains("gps"))
        assertTrue(backend.requestedProviders.contains("network"))
        assertTrue(backend.cancelCount.get() >= 1)
    }

    @Test
    fun activeRace_firstValidFixWinsAndCancelsRemainingProviders() = runBlocking {
        val backend = FakeBackend().apply {
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            requestHandler = { provider, onResult ->
                if (provider == "network") {
                    onResult(GeoPoint(11.9404, 108.4583))
                }
                // gps remains pending
            }
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 1_000L,
            supportsFusedProvider = false
        )

        val point = location.current()
        assertEquals(GeoPoint(11.9404, 108.4583), point)
        assertTrue(backend.cancelledProviders.contains("gps"))
    }

    @Test
    fun activeRace_nullFromOneProviderDoesNotAbortOtherProvider() = runBlocking {
        val callbacks = mutableMapOf<String, (GeoPoint?) -> Unit>()
        val backend = FakeBackend().apply {
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            requestHandler = { provider, onResult ->
                if (provider == "gps") {
                    onResult(null)
                } else {
                    callbacks[provider] = onResult
                }
            }
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 1_000L,
            supportsFusedProvider = false
        )

        val deferred = async { location.current() }
        // Let gps finish with null and network register
        delay(20L)
        val networkCallback = callbacks["network"]
        assertNotNull(networkCallback)
        networkCallback!!.invoke(GeoPoint(15.8801, 108.3380))

        assertEquals(GeoPoint(15.8801, 108.3380), deferred.await())
    }

    @Test
    fun activeRace_allProvidersReturnNull_returnsUnavailable() = runBlocking {
        val backend = FakeBackend().apply {
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            requestHandler = { _, onResult -> onResult(null) }
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 1_000L,
            supportsFusedProvider = false
        )

        assertEquals(LocationResolution.Unavailable, location.resolve())
        assertNull(location.current())
    }

    @Test
    fun boundedTimeout_returnsNullTimedOutAndCancelsActiveHandles() = runBlocking {
        val backend = FakeBackend().apply {
            existingProviders.addAll(listOf("gps", "network"))
            enabledProviders.addAll(listOf("gps", "network"))
            // never invoke onResult
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 60L,
            supportsFusedProvider = false
        )

        val resolution = location.resolve()
        assertEquals(LocationResolution.TimedOut, resolution)
        assertNull(location.current())
        assertTrue(backend.cancelledProviders.contains("gps"))
        assertTrue(backend.cancelledProviders.contains("network"))
    }

    @Test
    fun externalCancellation_propagatesCancellationExceptionAndCancelsHandles() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val backend = FakeBackend().apply {
            existingProviders.add("gps")
            enabledProviders.add("gps")
            requestHandler = { _, _ ->
                started.complete(Unit)
            }
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 5_000L,
            supportsFusedProvider = false
        )

        val job = async { location.current() }
        started.await()
        job.cancel()

        var caughtCancellation: CancellationException? = null
        try {
            job.await()
        } catch (e: CancellationException) {
            caughtCancellation = e
        }
        assertNotNull(caughtCancellation)
        assertTrue(backend.cancelledProviders.contains("gps"))
    }

    @Test
    fun alreadyCancelledCoroutine_propagatesCancellationExceptionImmediately() = runBlocking {
        val backend = FakeBackend().apply {
            finePermission = false
            coarsePermission = false
        }
        val location = ForegroundLocation(backend = backend)
        val job = async {
            kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.cancel()
            location.current()
        }

        var caughtCancellation: CancellationException? = null
        try {
            job.await()
        } catch (e: CancellationException) {
            caughtCancellation = e
        }
        assertNotNull(caughtCancellation)
    }

    @Test
    fun coarseOnlyApi31Plus_usesFusedAndFallsBackToGpsWhenFusedUnavailable() = runBlocking {
        val backend = FakeBackend().apply {
            finePermission = false
            coarsePermission = true
            existingProviders.addAll(listOf("gps"))
            enabledProviders.addAll(listOf("gps"))
            requestHandler = { provider, onResult ->
                if (provider == "gps") {
                    onResult(GeoPoint(10.7769, 106.7009))
                }
            }
        }
        val location = ForegroundLocation(
            backend = backend,
            timeoutMs = 500L,
            supportsFusedProvider = true,
            supportsCoarseGpsFallback = true
        )

        assertEquals(GeoPoint(10.7769, 106.7009), location.current())
        assertTrue(backend.requestedProviders.contains("gps"))
    }

    @Test
    fun geoPoint_isValid_checksFiniteAndCoordinateBounds() {
        assertTrue(GeoPoint(0.0, 0.0).isValid())
        assertTrue(GeoPoint(-90.0, 180.0).isValid())
        assertTrue(GeoPoint(90.0, -180.0).isValid())

        assertFalse(GeoPoint(Double.NaN, 10.0).isValid())
        assertFalse(GeoPoint(10.0, Double.POSITIVE_INFINITY).isValid())
        assertFalse(GeoPoint(90.0001, 0.0).isValid())
        assertFalse(GeoPoint(-90.0001, 0.0).isValid())
        assertFalse(GeoPoint(0.0, 180.0001).isValid())
        assertFalse(GeoPoint(0.0, -180.0001).isValid())
    }
}
