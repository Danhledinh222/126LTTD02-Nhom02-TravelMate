package com.example.travelmate.weather.data.local

import com.example.travelmate.weather.data.remote.*
import com.example.travelmate.weather.repository.*
import com.example.travelmate.destination.model.DestinationSpec
import com.example.travelmate.destination.data.destinationSpec

import com.example.travelmate.weather.ui.*
import com.example.travelmate.weather.model.*
import com.example.travelmate.weather.util.*

import android.content.Context
import com.example.travelmate.destination.data.DestinationCatalog
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.data.local.TripCatalog
import com.example.travelmate.trip.model.TripStop
import com.example.travelmate.trip.util.TripDates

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
        "mang_den" to WeatherLocation(14.5861, 108.2872, "Măng Đen", true)
    )

    fun forSpec(spec: DestinationSpec): WeatherLocation? = exact(spec) ?: area(spec.areaId)

    /** day bắt đầu từ 0, tương ứng TripStop.day. Không lấy ngày/điểm dừng của ngày khác thay thế. */
    fun forTripDay(context: Context, trip: ManualTrip, day: Int): WeatherLocation? =
        resolveTripDay(trip, day) { stop ->
            val id = stop.placeId ?: TripCatalog.placeId(stop.title) ?: stop.id
            destinationSpec(context, id) ?: DestinationCatalog.resolveStop(trip, stop)
        }

    /** Điểm tách cho bộ tra cứu thuần cũng hỗ trợ kiểm thử địa điểm tùy chỉnh đã lưu mà không cần Android. */
    internal fun resolveTripDay(trip: ManualTrip, day: Int, resolve: (TripStop) -> DestinationSpec?): WeatherLocation? {
        if (day < 0 || day >= TripDates.days(trip.startDate, trip.endDate)) return null
        val specs = trip.stops.filter { it.day == day }.mapNotNull(resolve)
        val coordinates = specs.mapNotNull(::exact)
        val chosen = coordinates.firstOrNull()
        if (chosen != null) {
            val differentAreas = specs.mapNotNull { it.areaId }.distinct().size > 1
            // 50 km chỉ là cảnh báo phạm vi, không phải điểm đến mới hay khẳng định dự báo áp dụng cho cả ngày.
            val spread = coordinates.any {
                kotlin.math.abs(it.latitude - chosen.latitude) > .45 ||
                    kotlin.math.abs(it.longitude - chosen.longitude) > .45
            }
            return chosen.copy(scopeNote = if (differentAreas || spread) {
                "Ngày có nhiều khu vực; thời tiết chỉ tại điểm dừng có tọa độ đầu tiên: ${chosen.label}."
            } else "Thời tiết tại điểm dừng có tọa độ đầu tiên trong ngày: ${chosen.label}.")
        }
        // Không dùng điểm dừng đầu tiên của ngày khác hoặc coi Huế–Đà Nẵng là một thành phố.
        return area(trip.destinationId)?.copy(
            scopeNote = "Chưa có tọa độ điểm dừng trong ngày; thời tiết đại diện khu vực ${areas[trip.destinationId]?.label}."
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
