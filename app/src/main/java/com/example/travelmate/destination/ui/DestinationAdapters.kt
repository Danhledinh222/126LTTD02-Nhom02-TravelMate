package com.example.travelmate.destination.ui

import com.example.travelmate.destination.model.DestinationSpec
import com.example.travelmate.destination.data.DestinationCatalog
import com.example.travelmate.explore.model.DiscoveryPlace
import com.example.travelmate.map.data.CoordinateData

/** Bộ chuyển đổi dữ liệu giữa Explore và Destination. */
object DestinationAdapters {

    fun fromDiscovery(place: DiscoveryPlace, categoryTitle: String): DestinationSpec {
        val duration = when {
            place.type.contains("90 phút") -> "90 phút"
            place.type.contains("2 ngày 1 đêm") -> "2 ngày 1 đêm"
            else -> "Chưa cập nhật"
        }
        val time = when {
            place.id == DestinationCatalog.ID_SUP -> "17:00"
            place.location.contains("17:00") -> "17:00"
            place.location.contains("19:30") -> "19:30"
            else -> "Chưa cập nhật"
        }
        val regionBadge = when {
            place.location.contains("Khánh Hòa") -> "KHÁNH HÒA · VIỆT NAM"
            place.location.contains("Kon Tum") -> "KON TUM · VIỆT NAM"
            place.id == "a_o_show" || place.location.contains("Quảng Nam") || place.location.contains("Hội An") -> "QUẢNG NAM · VIỆT NAM"
            place.location.contains("Lâm Đồng") || place.location.contains("Đà Lạt") -> "LÂM ĐỒNG · VIỆT NAM"
            else -> "ĐÀ NẴNG · VIỆT NAM"
        }
        val mapFeature = when {
            place.type.contains("Biển", true) || place.type.contains("Vịnh", true) -> "BIỂN"
            place.type.contains("Núi", true) -> "NÚI"
            place.type.contains("Rừng", true) || place.type.contains("Cắm trại", true) -> "RỪNG"
            place.type.contains("Chợ", true) -> "CHỢ"
            place.type.contains("Bảo tàng", true) -> "BẢO TÀNG"
            place.type.contains("Làng", true) -> "LÀNG NGHỀ"
            place.type.contains("Di sản", true) -> "PHỐ CỔ"
            place.type.contains("Món", true) || place.type.contains("Hải sản", true) || place.type.contains("Đặc sản", true) -> "ẨM THỰC"
            else -> "ĐIỂM ĐẾN"
        }
        val areaId = when {
            place.location.contains("Khánh Hòa") -> "nha_trang"
            place.location.contains("Kon Tum") -> "mang_den"
            place.id == "a_o_show" || place.location.contains("Quảng Nam") || place.location.contains("Hội An") -> "hoi_an"
            place.location.contains("Lâm Đồng") || place.location.contains("Đà Lạt") -> "da_lat"
            else -> "da_nang"
        }
        return DestinationSpec(
            id = place.id,
            name = place.name,
            regionBadge = regionBadge,
            image = place.image,
            highlights = place.type,
            rating = place.rating,
            match = place.match,
            description = place.description,
            time = time,
            duration = duration,
            budget = place.price,
            locationArea = place.location,
            locationTitle = place.name,
            locationSubtitle = CoordinateData.lookup(place.id)?.note ?: place.location,
            mapArea = place.location.split("·").first().trim(),
            mapFeature = mapFeature,
            latitude = place.latitude,
            longitude = place.longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = categoryTitle,
            areaId = areaId
        )
    }
}
