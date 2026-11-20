package com.example.travelmate.weather.data.local

import com.example.travelmate.weather.data.remote.*
import com.example.travelmate.weather.repository.*

import com.example.travelmate.weather.ui.*
import com.example.travelmate.weather.model.*
import com.example.travelmate.weather.util.*

import android.content.Context

internal const val WEATHER_FRESH_MS = 45 * 60 * 1000L
internal const val WEATHER_STALE_MS = 6 * 60 * 60 * 1000L
internal const val WEATHER_CACHE_LIMIT = 32

internal data class RawWeather(val current: String?, val forecast: String?, val fetchedAt: Long) {
    fun snapshot(location: WeatherLocation, now: Long): WeatherSnapshot? {
        if (!usableWeatherAge(fetchedAt, now, WEATHER_STALE_MS)) return null
        val parsedCurrent = current?.let(WeatherParser::current)
        val parsedForecast = forecast?.let(WeatherParser::forecast)
        if (parsedCurrent == null && parsedForecast == null) return null
        return WeatherSnapshot(location, parsedCurrent, parsedForecast.orEmpty(), fetchedAt,
            stale = !usableWeatherAge(fetchedAt, now, WEATHER_FRESH_MS),
            forecastUnavailable = parsedForecast == null, currentUnavailable = parsedCurrent == null)
    }
}

internal fun usableWeatherAge(fetchedAt: Long, now: Long, maxAge: Long): Boolean =
    fetchedAt > 0 && fetchedAt <= now && now - fetchedAt <= maxAge

internal interface WeatherStore {
    fun read(key: String): RawWeather?
    fun write(key: String, raw: RawWeather)
}

/** Chỉ được truy cập từ các worker của engine. Bản ghi trên đĩa có một mốc thời gian: không trộn dữ liệu từ các endpoint có tuổi khác nhau. */
internal class PreferenceWeatherStore(context: Context) : WeatherStore {
    private val prefs by lazy { context.getSharedPreferences("open_weather_v1", Context.MODE_PRIVATE) }
    override fun read(key: String): RawWeather? = runCatching {
        val at = prefs.getLong("$key.at", 0L)
        if (at <= 0) null else RawWeather(prefs.getString("$key.current", null),
            prefs.getString("$key.forecast", null), at)
    }.getOrNull()

    override fun write(key: String, raw: RawWeather) {
        val editor = prefs.edit().putLong("$key.at", raw.fetchedAt)
        if (raw.current == null) editor.remove("$key.current") else editor.putString("$key.current", raw.current)
        if (raw.forecast == null) editor.remove("$key.forecast") else editor.putString("$key.forecast", raw.forecast)
        // Giới hạn số địa điểm được lưu và loại bỏ bản ghi hết hạn. Không bao giờ lưu thông tin xác thực.
        val others = prefs.all.entries.filter { it.key.endsWith(".at") && it.key != "$key.at" }
            .sortedByDescending { it.value as? Long ?: 0L }
        others.forEachIndexed { index, entry ->
            val at = entry.value as? Long ?: 0L
            if (index >= WEATHER_CACHE_LIMIT - 1 || !usableWeatherAge(at, raw.fetchedAt, WEATHER_STALE_MS)) {
                val prefix = entry.key.removeSuffix(".at")
                editor.remove("$prefix.at").remove("$prefix.current").remove("$prefix.forecast")
            }
        }
        editor.apply()
    }
}
