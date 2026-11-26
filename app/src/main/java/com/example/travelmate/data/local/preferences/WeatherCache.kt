package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.WeatherCacheEntity
import com.example.travelmate.data.remote.weather.WeatherParser
import com.example.travelmate.domain.model.WeatherLocation
import com.example.travelmate.domain.model.WeatherSnapshot

internal const val WEATHER_FRESH_MS = 45 * 60 * 1000L
internal const val WEATHER_STALE_MS = 6 * 60 * 60 * 1000L
internal const val WEATHER_CACHE_LIMIT = 32
internal const val PREFS_WEATHER_CACHE = "open_weather_v1"

internal data class RawWeather(val current: String?, val forecast: String?, val fetchedAt: Long) {
    fun snapshot(location: WeatherLocation, now: Long): WeatherSnapshot? {
        if (!usableWeatherAge(fetchedAt, now, WEATHER_STALE_MS)) return null
        val parsedCurrent = current?.let(WeatherParser::current)
        val parsedForecast = forecast?.let(WeatherParser::forecast)
        if (parsedCurrent == null && parsedForecast == null) return null
        return WeatherSnapshot(
            location,
            parsedCurrent,
            parsedForecast.orEmpty(),
            fetchedAt,
            stale = !usableWeatherAge(fetchedAt, now, WEATHER_FRESH_MS),
            forecastUnavailable = parsedForecast == null,
            currentUnavailable = parsedCurrent == null
        )
    }
}

internal fun usableWeatherAge(fetchedAt: Long, now: Long, maxAge: Long): Boolean =
    fetchedAt > 0 && fetchedAt <= now && now - fetchedAt <= maxAge

internal interface WeatherStore {
    fun read(key: String): RawWeather?
    fun write(key: String, raw: RawWeather)
}

/** Bộ điều phối thực thi thao tác Room ngoài luồng giao diện (ví dụ qua TripRepository.runOnIo). */
internal interface WeatherRoomRunner {
    fun <T> run(block: () -> T): T
}

/**
 * Kho cache thời tiết lưu trong Room; chỉ đọc/ghi qua `runIo` và không ghi song song sang SharedPreferences.
 */
internal class RoomWeatherStore(
    database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter? = null,
    private val runIo: WeatherRoomRunner = object : WeatherRoomRunner {
        override fun <T> run(block: () -> T): T = block()
    }
) : WeatherStore {
    private val weatherCacheDao = database.weatherCacheDao()

    override fun read(key: String): RawWeather? = runCatching {
        runIo.run {
            legacyImporter?.importIfNeeded(LegacyPreferencesImporter.Source.WEATHER_CACHE)
            weatherCacheDao.find(key)?.takeIf { it.fetchedAt > 0L }?.let { entry ->
                RawWeather(entry.currentJson, entry.forecastJson, entry.fetchedAt)
            }
        }
    }.getOrNull()

    override fun write(key: String, raw: RawWeather) {
        runIo.run {
            legacyImporter?.importIfNeeded(LegacyPreferencesImporter.Source.WEATHER_CACHE)
            weatherCacheDao.saveAndEvict(
                entry = WeatherCacheEntity(
                    coordinateKey = key,
                    currentJson = raw.current,
                    forecastJson = raw.forecast,
                    fetchedAt = raw.fetchedAt
                ),
                maxEntries = WEATHER_CACHE_LIMIT,
                maxAgeMs = WEATHER_STALE_MS
            )
        }
    }
}

/** Giải mã các bản ghi cache còn hạn từ SharedPreferences cũ để nhập một lần sang Room. */
internal fun decodeLegacyWeatherCache(
    entries: Map<String, *>,
    now: Long
): List<WeatherCacheEntity> {
    return entries.entries
        .mapNotNull { (key, value) ->
            if (!key.endsWith(".at")) return@mapNotNull null
            val coordinateKey = key.removeSuffix(".at")
            if (coordinateKey.isBlank()) return@mapNotNull null
            val fetchedAt = (value as? Number)?.toLong() ?: return@mapNotNull null
            if (!usableWeatherAge(fetchedAt, now, WEATHER_STALE_MS)) return@mapNotNull null
            val current = entries["$coordinateKey.current"] as? String
            val forecast = entries["$coordinateKey.forecast"] as? String
            if (current == null && forecast == null) return@mapNotNull null
            WeatherCacheEntity(
                coordinateKey = coordinateKey,
                currentJson = current,
                forecastJson = forecast,
                fetchedAt = fetchedAt
            )
        }
        .sortedByDescending { it.fetchedAt }
        .take(WEATHER_CACHE_LIMIT)
}

/** Chỉ dùng khi cần đọc/kiểm thử kho SharedPreferences cũ; luồng chính dùng RoomWeatherStore. */
internal class PreferenceWeatherStore(context: Context) : WeatherStore {
    private val prefs by lazy { context.getSharedPreferences(PREFS_WEATHER_CACHE, Context.MODE_PRIVATE) }
    override fun read(key: String): RawWeather? = runCatching {
        val at = prefs.getLong("$key.at", 0L)
        if (at <= 0) null else RawWeather(
            prefs.getString("$key.current", null),
            prefs.getString("$key.forecast", null),
            at
        )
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
