package com.example.travelmate.destination.data

import com.example.travelmate.destination.model.DestinationSpec

/** Danh mục các điểm đến phục vụ tra cứu trên trang chủ và các phân hệ. */
object DestinationCatalog {
    const val ID_DA_NANG = "da_nang"
    const val ID_HOI_AN = "hoi_an"
    const val ID_DA_LAT = "da_lat"

    fun find(id: String): DestinationSpec? {
        return when (id) {
            ID_DA_NANG -> DestinationSpec(id = ID_DA_NANG, name = "Đà Nẵng")
            ID_HOI_AN -> DestinationSpec(id = ID_HOI_AN, name = "Hội An")
            ID_DA_LAT -> DestinationSpec(id = ID_DA_LAT, name = "Đà Lạt")
            else -> null
        }
    }
}
