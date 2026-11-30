package com.example.travelmate.data.repository

import com.example.travelmate.data.local.preferences.RawWeather
import com.example.travelmate.data.local.preferences.WEATHER_STALE_MS
import com.example.travelmate.data.local.preferences.WeatherStore
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.local.seed.WeatherLocations
import com.example.travelmate.data.remote.weather.WeatherFetchException
import com.example.travelmate.data.remote.weather.WeatherTransport
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.model.WeatherLocation
import com.example.travelmate.domain.model.WeatherResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherEngineTest {
    private class MemoryWeatherStore(initial: Map<String, RawWeather> = emptyMap()) : WeatherStore {
        private val map = initial.toMutableMap()
        override fun read(key: String): RawWeather? = map[key]
        override fun write(key: String, raw: RawWeather) {
            map[key] = raw
        }
    }

    private val sampleCurrentJson =
        """{"cod":200,"dt":1764410400,"timezone":25200,"main":{"temp":26.5,"feels_like":28.0,"humidity":70},"wind":{"speed":2.0},"weather":[{"id":801,"description":"ít mây","icon":"02d"}]}"""

    @Test
    fun loadFailureWithoutCache_returnsFailureWithNullCachedAndNeverMockData() {
        val store = MemoryWeatherStore()
        val transport = object : WeatherTransport {
            override fun fetch(endpoint: String, location: WeatherLocation): String {
                throw WeatherFetchException("Không thể kết nối máy chủ TravelMate.")
            }
        }
        val engine = WeatherEngine(
            store = store,
            transport = transport,
            execute = { it() },
            post = { it() },
            now = { 1_000_000L }
        )

        var delivered: WeatherResult? = null
        engine.load(WeatherLocation(16.0544, 108.2022, "Đà Nẵng")) { delivered = it }

        assertTrue(delivered is WeatherResult.Failure)
        val failure = delivered as WeatherResult.Failure
        assertNull(failure.cached)
        assertEquals("Không thể kết nối máy chủ TravelMate.", failure.message)
    }

    @Test
    fun loadFailureWithStaleCacheWithinSixHours_returnsStaleCachedSnapshot() {
        val nowMs = 10_000_000L
        val fetchedAt = nowMs - (60 * 60 * 1000L) // 1h old (> 45m fresh, <= 6h stale)
        val location = WeatherLocation(16.0544, 108.2022, "Đà Nẵng")
        val key = WeatherEngine.coordinateKey(location)
        val store = MemoryWeatherStore(mapOf(key to RawWeather(sampleCurrentJson, null, fetchedAt)))
        val transport = object : WeatherTransport {
            override fun fetch(endpoint: String, location: WeatherLocation): String {
                throw WeatherFetchException("Máy chủ thời tiết tạm thời chưa sẵn sàng.")
            }
        }
        val engine = WeatherEngine(
            store = store,
            transport = transport,
            execute = { it() },
            post = { it() },
            now = { nowMs }
        )

        var delivered: WeatherResult? = null
        engine.load(location) { delivered = it }

        assertTrue(delivered is WeatherResult.Failure)
        val failure = delivered as WeatherResult.Failure
        assertNotNull(failure.cached)
        assertTrue(failure.cached!!.stale)
        assertEquals(26.5, failure.cached!!.current!!.temp!!, 0.01)
    }

    @Test
    fun loadFailureWithExpiredCacheBeyondSixHours_returnsNullCached() {
        val nowMs = 100_000_000L
        val expiredAt = nowMs - WEATHER_STALE_MS - 1_000L
        val location = WeatherLocation(16.0544, 108.2022, "Đà Nẵng")
        val key = WeatherEngine.coordinateKey(location)
        val store = MemoryWeatherStore(mapOf(key to RawWeather(sampleCurrentJson, null, expiredAt)))
        val transport = object : WeatherTransport {
            override fun fetch(endpoint: String, location: WeatherLocation): String {
                throw WeatherFetchException("Lỗi mạng.")
            }
        }
        val engine = WeatherEngine(
            store = store,
            transport = transport,
            execute = { it() },
            post = { it() },
            now = { nowMs }
        )

        var delivered: WeatherResult? = null
        engine.load(location) { delivered = it }

        assertTrue(delivered is WeatherResult.Failure)
        assertNull((delivered as WeatherResult.Failure).cached)
    }

    @Test
    fun invalidCoordinates_failWithoutCallingTransport_andTripManualLocationsUseCoordinates() {
        var called = false
        val engine = WeatherEngine(
            store = MemoryWeatherStore(),
            transport = object : WeatherTransport {
                override fun fetch(endpoint: String, location: WeatherLocation): String {
                    called = true
                    return sampleCurrentJson
                }
            },
            execute = { it() },
            post = { it() },
            now = { 1_000_000L }
        )

        var delivered: WeatherResult? = null
        engine.load(WeatherLocation(95.0, 108.0, "Invalid")) { delivered = it }

        assertFalse(called)
        assertTrue(delivered is WeatherResult.Failure)

        val trip = ManualTrip(
            id = "t-1",
            name = "Đà Lạt",
            destinationId = "da_lat",
            destinationName = "Đà Lạt",
            startDate = "2026-12-01",
            endDate = "2026-12-02",
            budget = 1_000_000L,
            people = 2,
            travelType = "Cặp đôi",
            interests = listOf("Thiên nhiên"),
            pace = "Thư giãn",
            stops = listOf(
                TripStop(id = "s-1", title = "Hồ Xuân Hương", category = "nature", image = 0, day = 0, time = "09:00")
            )
        )
        val resolved = WeatherLocations.resolveTripDay(trip, 0) {
            DestinationCatalog.originalEntries.first().copy(
                id = "custom_1",
                name = "Hồ Xuân Hương",
                areaId = "da_lat",
                latitude = 11.9416,
                longitude = 108.4421
            )
        }
        assertNotNull(resolved)
        assertNull(resolved!!.placeId)
        assertEquals(11.9416, resolved.latitude!!, 0.0001)
        assertEquals(108.4421, resolved.longitude!!, 0.0001)

        val snapshot = trip.copy(stops = listOf(trip.stops.single().copy(latitude = 11.945, longitude = 108.445)))
        val exact = WeatherLocations.resolveTripDay(snapshot, 0) { error("No lookup needed for a stop snapshot") }
        assertEquals(11.945, requireNotNull(exact?.latitude), 0.00001)
        assertEquals(108.445, requireNotNull(exact?.longitude), 0.00001)
        assertFalse(requireNotNull(exact).isArea)
    }

    @Test
    fun catalogStopsWithoutCachedCoordinates_usePlaceIdAndCatalogCacheKey() {
        val catalogTrip = ManualTrip(
            id = "t-cat",
            name = "Cần Thơ",
            destinationId = "catalog:can_tho",
            destinationName = "Cần Thơ",
            startDate = "2026-12-01",
            endDate = "2026-12-02",
            budget = 1_000_000L,
            people = 2,
            travelType = "Bạn bè",
            interests = listOf("Ẩm thực"),
            pace = "Cân bằng",
            stops = listOf(
                TripStop(
                    id = "s-cat",
                    title = "Bến Ninh Kiều",
                    category = "culture",
                    image = 0,
                    day = 0,
                    time = "09:00",
                    placeId = "catalog:ben_ninh_kieu"
                )
            )
        )
        val day0 = WeatherLocations.resolveTripDay(catalogTrip, 0) { null }
        assertNotNull(day0)
        assertEquals("ben_ninh_kieu", day0!!.placeId)
        assertNull(day0.latitude)
        assertNull(day0.longitude)
        assertEquals("catalog:ben_ninh_kieu", WeatherEngine.coordinateKey(day0))

        var requestedLocation: WeatherLocation? = null
        val engine = WeatherEngine(
            store = MemoryWeatherStore(),
            transport = object : WeatherTransport {
                override fun fetch(endpoint: String, location: WeatherLocation): String {
                    requestedLocation = location
                    return sampleCurrentJson
                }
            },
            execute = { it() },
            post = { it() },
            now = { 2_000_000L }
        )
        var delivered: WeatherResult? = null
        engine.load(day0) { delivered = it }
        assertTrue(delivered is WeatherResult.Success)
        assertEquals("ben_ninh_kieu", requestedLocation?.placeId)

        val day1Empty = WeatherLocations.resolveTripDay(catalogTrip, 1) { null }
        assertNotNull(day1Empty)
        assertTrue(day1Empty!!.isArea)
        assertEquals("Cần Thơ", day1Empty.label)
    }
}
