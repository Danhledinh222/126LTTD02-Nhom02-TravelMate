package com.example.travelmate.weather.data.local

import android.content.Context
import com.example.travelmate.destination.data.DestinationCatalog
import com.example.travelmate.destination.data.destinationSpec
import com.example.travelmate.destination.model.DestinationSpec
import com.example.travelmate.trip.data.local.TripCatalog
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.model.TripStop
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.weather.model.WeatherLocation
import com.example.travelmate.weather.model.validWeatherCoordinates

/** Mốc thành phố gần đúng chỉ dùng cho thời tiết. */
object WeatherLocations {
    private val areas = mapOf(
        "da_nang" to WeatherLocation(16.0544, 108.2022, "Đà Nẵng", true),
        "hoi_an" to WeatherLocation(15.8801, 108.3380, "Hội An", true),
        "da_lat" to WeatherLocation(11.9404, 108.4583, "Đà Lạt", true),
        "nha_trang" to WeatherLocation(12.2388, 109.1967, "Nha Trang", true),
        "phu_quoc" to WeatherLocation(10.2167, 103.9667, "Phú Quốc", true),
        "sapa" to WeatherLocation(22.3356, 103.8419, "Sa Pa", true),
        "quy_nhon" to WeatherLocation(13.7820, 109.2197, "Quy Nhơn", true),
        "hue" to WeatherLocation(16.4637, 107.5909, "Huế", true),
        "mang_den" to WeatherLocation(14.5861, 108.2872, "Măng Đen", true)
    )

    fun forSpec(spec: DestinationSpec): WeatherLocation? = exact(spec) ?: area(spec.areaId)

    fun area(areaId: String?): WeatherLocation? = areaId?.let { areas[it] }

    private fun exact(spec: DestinationSpec): WeatherLocation? =
        if (validWeatherCoordinates(spec.latitude, spec.longitude)) {
            WeatherLocation(requireNotNull(spec.latitude), requireNotNull(spec.longitude), spec.name)
        } else null
}
