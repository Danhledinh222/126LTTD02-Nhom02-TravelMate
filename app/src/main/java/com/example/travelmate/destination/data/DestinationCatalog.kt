package com.example.travelmate.destination.data

import com.example.travelmate.destination.model.DestinationSpec
import com.example.travelmate.R
import com.example.travelmate.map.data.CoordinateData

/** Danh mục các điểm đến phục vụ tra cứu trên trang chủ và các phân hệ. */
object DestinationCatalog {
    const val EXTRA_DESTINATION = "destination_id"
    const val ID_DA_NANG = "da_nang"
    const val ID_MY_KHE = "my_khe"
    const val ID_SON_TRA = "son_tra"
    const val ID_MI_QUANG = "mi_quang"
    const val ID_DA_LAT = "da_lat"
    const val ID_HOI_AN = "hoi_an"
    const val ID_A_O_SHOW = "a_o_show"
    const val ID_SUP_SUNRISE = "sup_sunrise"
    const val ID_NIGHT_MARKET_TOUR = "night_market_tour"
    const val ID_MIEN_TRUNG = "mien_trung"
    const val ID_SUP = "sup"

    val originalEntries: List<DestinationSpec> = listOf(
        DestinationSpec(
            id = ID_DA_NANG,
            name = "Đà Nẵng",
            regionBadge = "MIỀN TRUNG · VIỆT NAM",
            image = R.drawable.img_da_nang,
            highlights = "Biển Mỹ Khê · Sơn Trà · Ẩm thực",
            rating = "4.9",
            match = "92% hợp với bạn",
            description = "Thành phố biển trẻ trung, nơi bình minh trên Mỹ Khê gặp những cung đường xanh của bán đảo Sơn Trà.",
            time = "Tháng 3–8",
            duration = "3 ngày 2 đêm",
            budget = "Từ 250.000đ",
            locationArea = "Sơn Trà · Đà Nẵng",
            locationTitle = "Ven biển Đà Nẵng",
            locationSubtitle = CoordinateData.require(ID_DA_NANG).note,
            mapArea = "Sơn Trà",
            mapFeature = "BIỂN",
            latitude = CoordinateData.require(ID_DA_NANG).latitude,
            longitude = CoordinateData.require(ID_DA_NANG).longitude,
            reviewCount = 84,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = "Điểm đến",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_HOI_AN,
            name = "Hội An",
            regionBadge = "QUẢNG NAM · VIỆT NAM",
            image = R.drawable.img_hoi_an,
            highlights = "Phố cổ · Văn hóa · Ẩm thực",
            rating = "4.8",
            match = "90% hợp với bạn",
            description = "Phố cổ Hội An với đèn lồng rực rỡ và những góc phố rêu phong.",
            time = "Tháng 2–7",
            duration = "2 ngày 1 đêm",
            budget = "Từ 180.000đ",
            locationArea = "Hội An · Quảng Nam",
            locationTitle = "Phố cổ Hội An",
            locationSubtitle = CoordinateData.require(ID_HOI_AN).note,
            mapArea = "Phố cổ",
            mapFeature = "PHỐ CỔ",
            latitude = CoordinateData.require(ID_HOI_AN).latitude,
            longitude = CoordinateData.require(ID_HOI_AN).longitude,
            reviewCount = 65,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = "Văn hóa",
            areaId = "hoi_an"
        ),
        DestinationSpec(
            id = ID_DA_LAT,
            name = "Đà Lạt",
            regionBadge = "LÂM ĐỒNG · VIỆT NAM",
            image = R.drawable.img_da_lat,
            highlights = "Núi · Săn mây · Nghỉ dưỡng",
            rating = "4.8",
            match = "93% hợp với bạn",
            description = "Thành phố sương mù với rừng thông bạt ngàn và khí hậu se lạnh quanh năm.",
            time = "Quanh năm",
            duration = "3 ngày 2 đêm",
            budget = "Từ 220.000đ",
            locationArea = "Lâm Đồng",
            locationTitle = "Trung tâm Đà Lạt",
            locationSubtitle = CoordinateData.require(ID_DA_LAT).note,
            mapArea = "Đà Lạt",
            mapFeature = "NÚI",
            latitude = CoordinateData.require(ID_DA_LAT).latitude,
            longitude = CoordinateData.require(ID_DA_LAT).longitude,
            reviewCount = 112,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = "Thiên nhiên",
            areaId = "da_lat"
        )
    )

    val entries: List<DestinationSpec> get() = originalEntries

    fun find(id: String): DestinationSpec? = entries.firstOrNull { it.id == id }
}
