package com.example.travelmate.data.remote.weather

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.repository.*

import com.example.travelmate.domain.model.WeatherLocation
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal interface WeatherTransport {
    fun fetch(endpoint: String, location: WeatherLocation): String
}

internal class OpenWeatherTransport(private val apiKey: () -> String) : WeatherTransport {
    override fun fetch(endpoint: String, location: WeatherLocation): String {
        val key = apiKey().trim()
        if (key.isEmpty()) throw WeatherFetchException("Chưa cấu hình khóa OpenWeather.")
        require(endpoint == "weather" || endpoint == "forecast")
        val address = "https://api.openweathermap.org/data/2.5/$endpoint" +
            "?lat=${location.latitude}&lon=${location.longitude}&units=metric&lang=vi&appid=" +
            URLEncoder.encode(key, "UTF-8")
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            if (code !in 200..299) throw WeatherFetchException(when (code) {
                401, 403 -> "Khóa OpenWeather không hợp lệ hoặc chưa kích hoạt."
                429 -> "OpenWeather đang giới hạn số lượt yêu cầu. Vui lòng thử lại sau."
                else -> "Không tải được thời tiết (HTTP $code)."
            })
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val text = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    text.append(buffer, 0, count)
                    if (text.length > 1_000_000) throw WeatherFetchException("Phản hồi thời tiết không hợp lệ.")
                }
                text.toString()
            }
        } finally {
            connection.disconnect()
        }
    }
}

/** Không truyền tiếp nội dung exception/URL: thông báo của HttpURLConnection có thể chứa khóa API. */
internal class WeatherFetchException(message: String) : Exception(message)
