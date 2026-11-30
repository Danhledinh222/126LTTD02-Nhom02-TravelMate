package com.example.travelmate.data.local.seed

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.model.WeatherLocation
import com.example.travelmate.domain.model.validWeatherCoordinates

/** Mốc thành phố gần đúng chỉ dùng cho thời tiết. Không ghi vào tọa độ điểm đến/bản đồ.
 * Không phụ thuộc việc khởi tạo danh mục; tuyến đường qua nhiều thành phố được chủ ý để không có mốc thành phố.
 */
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
        "mang_den" to WeatherLocation(14.5861, 108.2872, "Măng Đen", true),
        "ha_noi" to WeatherLocation(21.0285, 105.8542, "Hà Nội", true),
        "can_tho" to WeatherLocation(10.0452, 105.7469, "Cần Thơ", true)
    )

    fun forSpec(spec: DestinationSpec): WeatherLocation? = exact(spec) ?: area(spec.areaId)

    fun forCatalogPlace(place: CatalogPlace): WeatherLocation? {
        val hasCoords = validWeatherCoordinates(place.latitude, place.longitude)
        return if (place.id.isNotBlank()) {
            WeatherLocation(
                latitude = place.latitude.takeIf { hasCoords },
                longitude = place.longitude.takeIf { hasCoords },
                label = place.name,
                placeId = place.id
            )
        } else {
            area(place.regionId)
        }
    }

    /** day bắt đầu từ 0, tương ứng TripStop.day. Không lấy ngày/điểm dừng của ngày khác thay thế. */
    fun forTripDay(context: Context, trip: ManualTrip, day: Int): WeatherLocation? =
        resolveTripDay(trip, day) { stop ->
            DestinationRepository.from(context).findLocalPlace(stop.placeId?.takeIf { it.isNotBlank() } ?: stop.id)
        }

    /** Điểm tách cho bộ tra cứu thuần cũng hỗ trợ kiểm thử địa điểm tùy chỉnh đã lưu mà không cần Android. */
    internal fun resolveTripDay(trip: ManualTrip, day: Int, resolve: (TripStop) -> DestinationSpec?): WeatherLocation? {
        if (day < 0 || day >= TripDates.days(trip.startDate, trip.endDate)) return null
        for (stop in trip.stops.filter { it.day == day }.sortedBy { it.time }) {
            val id = stop.placeId.orEmpty()
            val location = if (id.startsWith(CatalogPlace.SAVED_STATE_PREFIX)) {
                // The backend resolves the exact place even when no catalog metadata is cached on the device.
                id.removePrefix(CatalogPlace.SAVED_STATE_PREFIX).trim().takeIf { it.isNotEmpty() }?.let {
                    WeatherLocation(null, null, stop.title, placeId = it)
                }
            } else {
                stop.snapshotCoordinates?.let { WeatherLocation(it.latitude, it.longitude, stop.title) }
                    ?: resolve(stop)?.let(::exact)
            }
            if (location != null) return location.copy(
                scopeNote = "Dự báo chỉ áp dụng tại điểm dừng ${location.label}, không đại diện cho cả hành trình."
            )
        }
        // Không dùng điểm dừng đầu tiên của ngày khác hoặc coi Huế–Đà Nẵng là một thành phố.
        val regionId = trip.destinationId.removePrefix(CatalogPlace.SAVED_STATE_PREFIX)
        return area(regionId)?.copy(
            scopeNote = "Chưa có tọa độ điểm dừng trong ngày; thời tiết đại diện khu vực ${areas[regionId]?.label}."
        )
    }

    private fun exact(spec: DestinationSpec): WeatherLocation? =
        if (validWeatherCoordinates(spec.latitude, spec.longitude)) {
            WeatherLocation(requireNotNull(spec.latitude), requireNotNull(spec.longitude), spec.name)
        } else null

    private fun area(id: String?): WeatherLocation? = areas[id]?.let {
        it.copy(scopeNote = "Thời tiết đại diện khu vực ${it.label}, không phải vị trí chính xác của địa điểm.")
    }
}
