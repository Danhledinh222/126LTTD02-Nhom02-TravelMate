package com.example.travelmate.weather.model

import com.example.travelmate.weather.ui.*
import com.example.travelmate.weather.data.local.*
import com.example.travelmate.weather.data.remote.*
import com.example.travelmate.weather.repository.*
import com.example.travelmate.weather.util.*

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class WeatherLocation(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val isArea: Boolean = false,
    val scopeNote: String = ""
) {
    fun hasValidCoordinates(): Boolean = validWeatherCoordinates(latitude, longitude)
}

data class CurrentWeather(
    val temp: Double?,
    val feelsLike: Double?,
    val humidity: Int?,
    val windKmh: Double?,
    val conditionId: Int?,
    val description: String,
    val icon: String,
    val observedAt: Long,
    val timezoneOffset: Int
)

data class ForecastSlot(
    val epochSeconds: Long,
    val temp: Double?,
    /** Xác suất trong khoảng [0, 1], không phải phần trăm. Không phải số đo thời tiết hiện tại. */
    val pop: Double?,
    val windKmh: Double?,
    val conditionId: Int?,
    val description: String,
    val icon: String,
    val timezoneOffset: Int
) {
    fun localDate(): String = weatherLocalDate(epochSeconds, timezoneOffset)
}

/** Min/max là giá trị nhỏ/lớn nhất của nhiệt độ dự báo theo từng 3 giờ được trả về, KHÔNG phải cực trị quan trắc trong ngày.
 * Ngày đầu/cuối có dữ liệu có thể có ít hơn tám khung dự báo.
 */
data class DailyWeather(
    val date: String,
    val min: Double?,
    val max: Double?,
    /** Phần trăm trong khoảng [0, 100]; null nếu không khung nào cung cấp xác suất mưa. */
    val maxRainProbability: Double?,
    val slots: List<ForecastSlot>
)

data class WeatherSnapshot(
    val location: WeatherLocation,
    val current: CurrentWeather?,
    val forecast: List<ForecastSlot>,
    /** Mốc thời gian đồng hồ tính bằng mili giây khi endpoint cũ nhất trong dữ liệu được tải. */
    val fetchedAt: Long,
    val stale: Boolean = false,
    /** Endpoint dự báo bị lỗi, sai định dạng hoặc thiếu, khác với ngày nằm ngoài phạm vi dự báo. */
    val forecastUnavailable: Boolean = false,
    val currentUnavailable: Boolean = current == null
) {
    fun forDate(isoDate: String): DailyWeather? {
        if (!validWeatherDate(isoDate)) return null
        val slots = forecast.filter { it.localDate() == isoDate }.sortedBy { it.epochSeconds }
        if (slots.isEmpty()) return null // Không lấy dữ liệu từ ngày khác hoặc thời tiết hiện tại thay thế.
        val temperatures = slots.mapNotNull { it.temp?.takeIf(Double::isFinite) }
        val probabilities = slots.mapNotNull { it.pop?.takeIf { p -> p.isFinite() && p in 0.0..1.0 } }
        return DailyWeather(isoDate, temperatures.minOrNull(), temperatures.maxOrNull(),
            probabilities.maxOrNull()?.times(100.0), slots)
    }
}

sealed class WeatherResult {
    data class Success(val snapshot: WeatherSnapshot) : WeatherResult()
    data class Failure(val message: String, val cached: WeatherSnapshot? = null) : WeatherResult()
}

internal fun validWeatherCoordinates(latitude: Double?, longitude: Double?): Boolean =
    latitude != null && longitude != null && latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

internal fun weatherLocalDate(epochSeconds: Long, offsetSeconds: Int): String =
    dateFormat().format(Date((epochSeconds + offsetSeconds) * 1000L))

private fun dateFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("UTC")
    isLenient = false
}

internal fun validWeatherDate(value: String): Boolean {
    if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(value)) return false
    val position = ParsePosition(0)
    return dateFormat().parse(value, position) != null && position.index == value.length
}
