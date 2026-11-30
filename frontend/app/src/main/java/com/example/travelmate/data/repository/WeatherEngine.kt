package com.example.travelmate.data.repository

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.remote.weather.*

import com.example.travelmate.ui.weather.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.domain.logic.*

/** Điều phối không phụ thuộc Android để có thể kiểm thử đơn vị cache, thao tác hủy và các yêu cầu đồng thời. */
internal class WeatherEngine(
    private val store: WeatherStore,
    private val transport: WeatherTransport,
    private val execute: (() -> Unit) -> Unit,
    private val post: (() -> Unit) -> Unit,
    private val now: () -> Long = System::currentTimeMillis
) {
    private data class Listener(val location: WeatherLocation, val request: WeatherSubscription)
    private val lock = Any()
    private val flights = mutableMapOf<String, MutableList<Listener>>()
    private val memory = object : LinkedHashMap<String, RawWeather>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RawWeather>?): Boolean =
            size > WEATHER_CACHE_LIMIT
    }

    // Giữ tương thích với bên gọi dùng trailing lambda lẫn callback truyền theo vị trí.
    fun load(location: WeatherLocation, callback: (WeatherResult) -> Unit): WeatherRequest =
        load(location, callback, forceRefresh = false)

    fun load(location: WeatherLocation, callback: (WeatherResult) -> Unit,
             forceRefresh: Boolean = false): WeatherRequest {
        val subscription = WeatherSubscription(callback)
        if (location.placeId.isNullOrBlank() && !location.hasValidCoordinates()) {
            post { subscription.deliver(WeatherResult.Failure("Tọa độ thời tiết không hợp lệ.")) }
            return subscription
        }
        val key = coordinateKey(location)
        val start = synchronized(lock) {
            val listeners = flights[key]
            if (listeners != null) {
                listeners.add(Listener(location, subscription))
                false
            } else {
                flights[key] = mutableListOf(Listener(location, subscription))
                true
            }
        }
        if (start) execute {
            val result = try { resolve(key, location, forceRefresh) } catch (_: Exception) {
                WeatherResult.Failure("Không tải được thời tiết. Vui lòng thử lại sau.")
            }
            val listeners = synchronized(lock) { flights.remove(key).orEmpty().toList() }
            listeners.forEach { listener ->
                // Cùng tọa độ có thể có nhãn/phạm vi khác nhau; không để lộ nhãn của bên gọi đầu tiên.
                val labelled = when (result) {
                    is WeatherResult.Success -> result.copy(snapshot = result.snapshot.copy(location = listener.location))
                    is WeatherResult.Failure -> result.copy(cached = result.cached?.copy(location = listener.location))
                }
                post { listener.request.deliver(labelled) }
            }
        }
        return subscription
    }

    private fun resolve(key: String, location: WeatherLocation, forceRefresh: Boolean): WeatherResult {
        val raw = synchronized(lock) { memory[key] } ?: runCatching { store.read(key) }.getOrNull()
            ?.also { synchronized(lock) { memory[key] = it } }
        val cached = raw?.snapshot(location, now())
        if (!forceRefresh && cached != null && !cached.stale) {
            return WeatherResult.Success(cached)
        }
        var message = "Không tải được thời tiết. Kiểm tra kết nối và thử lại."
        fun fetch(endpoint: String): String? = try {
            transport.fetch(endpoint, location)
        } catch (e: WeatherFetchException) {
            message = e.message ?: message
            null
        } catch (_: Exception) {
            // Không đưa nội dung exception, URL yêu cầu, nội dung phản hồi hay khóa API vào lỗi/log.
            null
        }
        val currentRaw = fetch("weather")?.takeIf { WeatherParser.current(it) != null }
        val forecastRaw = fetch("forecast")?.takeIf { WeatherParser.forecast(it) != null }
        if (currentRaw == null && forecastRaw == null) {
            // Kiểm tra lại tuổi dữ liệu sau lỗi phản hồi chậm: không trả dữ liệu cache cũ hơn 6 giờ.
            return WeatherResult.Failure(message, raw?.snapshot(location, now())?.copy(stale = true))
        }
        val fresh = RawWeather(currentRaw, forecastRaw, now())
        synchronized(lock) { memory[key] = fresh }
        runCatching { store.write(key, fresh) } // Ổ đĩa đầy không được khiến dữ liệu vừa tải thành lỗi.
        return WeatherResult.Success(requireNotNull(fresh.snapshot(location, now())))
    }

    companion object {
        /** Giữ tọa độ chính xác, không làm tròn chữ số thập phân khiến các địa điểm khác nhau bị gộp. */
        internal fun coordinateKey(location: WeatherLocation): String {
            location.placeId?.trim()?.takeIf { it.isNotEmpty() }?.let { return "catalog:$it" }
            fun normalized(value: Double?) = if (value == 0.0) "0.0" else value.toString()
            return normalized(location.latitude) + "," + normalized(location.longitude)
        }
    }
}
