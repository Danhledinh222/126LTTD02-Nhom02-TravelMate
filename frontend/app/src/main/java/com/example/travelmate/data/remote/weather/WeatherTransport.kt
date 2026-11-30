package com.example.travelmate.data.remote.weather

import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.domain.model.WeatherLocation
import com.example.travelmate.domain.model.validWeatherCoordinates
import org.json.JSONObject
import java.io.IOException

internal interface WeatherTransport {
    fun fetch(endpoint: String, location: WeatherLocation): String
}

internal class BackendWeatherTransport(
    private val apiClient: TravelMateApiClient
) : WeatherTransport {
    override fun fetch(endpoint: String, location: WeatherLocation): String {
        val path = when (endpoint) {
            "weather" -> PATH_WEATHER_CURRENT
            "forecast" -> PATH_WEATHER_FORECAST
            else -> throw IllegalArgumentException("Endpoint thời tiết không hợp lệ.")
        }

        val trimmedPlaceId = location.placeId?.trim()?.takeIf { it.isNotEmpty() }
        val payload = JSONObject().apply {
            if (trimmedPlaceId != null) {
                put("placeId", trimmedPlaceId)
            } else {
                val lat = location.latitude
                val lon = location.longitude
                if (!validWeatherCoordinates(lat, lon)) {
                    throw WeatherFetchException("Tọa độ hoặc địa điểm thời tiết không hợp lệ.")
                }
                put("latitude", lat)
                put("longitude", lon)
            }
        }

        val response = try {
            apiClient.request(
                method = "POST",
                path = path,
                idToken = "",
                body = payload,
                maxResponseChars = MAX_WEATHER_RESPONSE_CHARS
            )
        } catch (_: TravelMateApiClient.ResponseTooLargeException) {
            throw WeatherFetchException("Phản hồi thời tiết không hợp lệ.")
        } catch (_: IOException) {
            throw WeatherFetchException("Không thể kết nối máy chủ TravelMate. Kiểm tra mạng và thử lại.")
        } catch (_: IllegalStateException) {
            throw WeatherFetchException("Chưa cấu hình địa chỉ máy chủ TravelMate.")
        } catch (_: Exception) {
            throw WeatherFetchException("Không tải được thời tiết. Vui lòng thử lại sau.")
        }

        if (response.statusCode !in 200..299) {
            throw WeatherFetchException(
                when (response.statusCode) {
                    400 -> "Tọa độ hoặc địa điểm thời tiết không hợp lệ."
                    404 -> "Không tìm thấy địa điểm để tải thời tiết."
                    429, 503 -> "Dịch vụ thời tiết tạm thời chưa sẵn sàng. Vui lòng thử lại sau."
                    504 -> "Máy chủ thời tiết phản hồi quá chậm. Vui lòng thử lại sau."
                    else -> "Không tải được thời tiết (HTTP ${response.statusCode})."
                }
            )
        }

        return response.body
    }

    companion object {
        const val PATH_WEATHER_CURRENT = "/api/weather/current"
        const val PATH_WEATHER_FORECAST = "/api/weather/forecast"
        const val MAX_WEATHER_RESPONSE_CHARS = 1_000_000
    }
}

/** Không truyền tiếp nội dung exception hay URL thô ra ngoài lớp mạng. */
internal class WeatherFetchException(message: String) : Exception(message)
