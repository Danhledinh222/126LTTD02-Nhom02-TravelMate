package com.example.travelmate.weather.util

import com.example.travelmate.weather.ui.*
import com.example.travelmate.weather.data.local.*
import com.example.travelmate.weather.data.remote.*
import com.example.travelmate.weather.repository.*
import com.example.travelmate.weather.model.*

/** Trạng thái có dữ liệu của đúng ngày trong phản hồi này, không dựa vào khoảng năm ngày tính theo đồng hồ thiết bị. */
internal enum class WeatherDateStatus {
    AVAILABLE, FORECAST_UNAVAILABLE, PAST, NO_REMAINING_TODAY, BEYOND_RANGE, NO_SLOTS
}

internal data class WeatherDateAvailability(
    val status: WeatherDateStatus,
    val daily: DailyWeather? = null,
    val firstDate: String? = null,
    val lastDate: String? = null
)

internal fun WeatherSnapshot.dateAvailability(selectedDate: String): WeatherDateAvailability {
    val dates = forecast.map { it.localDate() }.sorted()
    val first = dates.firstOrNull()
    val last = dates.lastOrNull()
    val daily = forDate(selectedDate)
    // Luôn ưu tiên các khung dự báo thực có; không thay dự báo ngày bị thiếu bằng thời tiết hiện tại.
    val status = when {
        daily != null -> WeatherDateStatus.AVAILABLE
        !validWeatherDate(selectedDate) -> WeatherDateStatus.NO_SLOTS
        forecastUnavailable || first == null -> WeatherDateStatus.FORECAST_UNAVAILABLE
        else -> {
            // Quan trắc hiện tại xác định ngày địa phương của phản hồi. fetchedAt/giờ thiết bị
            // không thể xác định ngày đó: phản hồi lưu trong cache có thể cũ hơn ngày người dùng đã chọn.
            val responseDate = current?.takeIf { it.observedAt > 0 }
                ?.let { weatherLocalDate(it.observedAt, it.timezoneOffset) }
            when {
                responseDate != null && selectedDate < responseDate -> WeatherDateStatus.PAST
                responseDate == selectedDate && first > selectedDate -> WeatherDateStatus.NO_REMAINING_TODAY
                last != null && selectedDate > last -> WeatherDateStatus.BEYOND_RANGE
                else -> WeatherDateStatus.NO_SLOTS
            }
        }
    }
    return WeatherDateAvailability(status, daily, first, last)
}

/** Ngày dễ đọc mà không cần phân tích theo múi giờ của thiết bị. */
internal fun weatherDisplayDate(isoDate: String): String = if (validWeatherDate(isoDate)) {
    "${isoDate.substring(8, 10)}/${isoDate.substring(5, 7)}/${isoDate.substring(0, 4)}"
} else isoDate
