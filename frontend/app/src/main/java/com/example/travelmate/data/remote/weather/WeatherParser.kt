package com.example.travelmate.data.remote.weather

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.repository.*

import com.example.travelmate.ui.weather.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.domain.logic.*

import org.json.JSONObject

/** Mọi đơn vị đều theo hệ mét: độ Celsius, km/h; mọi mốc thời gian từ API tính bằng giây epoch. */
object WeatherParser {
    fun current(raw: String): CurrentWeather? = runCatching {
        val root = JSONObject(raw)
        if (!root.successCode()) return null
        val epoch = root.number("dt")?.toLong()?.takeIf { it in 1..MAX_EPOCH } ?: return null
        val zone = root.zone("timezone") ?: return null
        val main = root.optJSONObject("main")
        val weather = root.optJSONArray("weather")?.optJSONObject(0)
        CurrentWeather(
            temp = main?.number("temp"), feelsLike = main?.number("feels_like"),
            humidity = main?.number("humidity")?.takeIf { it in 0.0..100.0 }?.toInt(),
            windKmh = root.optJSONObject("wind")?.wind(),
            conditionId = weather?.conditionId(), description = weather.text("description"),
            icon = weather.text("icon"), observedAt = epoch, timezoneOffset = zone
        )
    }.getOrNull()

    /** Cố ý bỏ qua dt_txt: đây là giờ UTC, không phải ngày địa phương của thành phố. */
    fun forecast(raw: String): List<ForecastSlot>? = runCatching {
        val root = JSONObject(raw)
        if (!root.successCode()) return null
        val zone = root.optJSONObject("city")?.zone("timezone") ?: return null
        val list = root.optJSONArray("list") ?: return null
        val slots = (0 until list.length()).mapNotNull { index ->
            val item = list.optJSONObject(index) ?: return@mapNotNull null
            val epoch = item.number("dt")?.toLong()?.takeIf { it in 1..MAX_EPOCH }
                ?: return@mapNotNull null
            val weather = item.optJSONArray("weather")?.optJSONObject(0)
            ForecastSlot(epoch, item.optJSONObject("main")?.number("temp"),
                item.number("pop")?.takeIf { it in 0.0..1.0 }, item.optJSONObject("wind")?.wind(),
                weather?.conditionId(), weather.text("description"), weather.text("icon"), zone)
        }.distinctBy { it.epochSeconds }.sortedBy { it.epochSeconds }
        // Phản hồi trống hoặc hoàn toàn sai định dạng được coi là không có dữ liệu, không phải "no rain" hay một khoảng hợp lệ.
        slots.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private const val MAX_EPOCH = 253402214400L // phép tính có giới hạn / lịch được hỗ trợ
    private fun JSONObject.number(key: String): Double? {
        // Chỉ chấp nhận số JSON: null, khóa bị thiếu và chuỗi trông giống số không được coi là 0.
        val value = opt(key) as? Number ?: return null
        return value.toDouble().takeIf { it.isFinite() }
    }
    private fun JSONObject.zone(key: String): Int? = number(key)
        ?.takeIf { it in -64800.0..64800.0 && it % 1.0 == 0.0 }?.toInt()
    private fun JSONObject.successCode(): Boolean = !has("cod") || opt("cod").toString() == "200"
    private fun JSONObject.conditionId(): Int? = number("id")?.takeIf { it in 1.0..999.0 }?.toInt()
    private fun JSONObject.wind(): Double? = number("speed")?.takeIf { it >= 0.0 }
        ?.times(3.6)?.takeIf { it.isFinite() }
    private fun JSONObject?.text(key: String): String = (this?.opt(key) as? String)?.trim().orEmpty()
}
