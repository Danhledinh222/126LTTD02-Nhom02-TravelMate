package com.example.travelmate.data.local.seed
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.R
import java.util.Calendar

/** Chỉ dùng lịch trình để xem trước; không bao giờ đưa chúng vào TripStore.all(). */
object TripSamples {
    // Cố định ngày tương đối trong suốt tiến trình để bản xem trước danh sách và chi tiết thống nhất khi qua nửa đêm.
    private val anchor = Calendar.getInstance()

    val planningTrip: ManualTrip by lazy {
        val start = (anchor.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 21) }
        val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 3) }
        ManualTrip(
            id = "initial_planning_da_lat",
            name = "Đà Lạt trong sương",
            destinationId = "da_lat",
            destinationName = "Đà Lạt",
            startDate = TripDates.iso(start),
            endDate = TripDates.iso(end),
            budget = 4_500_000L,
            people = 2,
            travelType = "Bạn bè",
            interests = listOf("Thiên nhiên", "Ẩm thực"),
            pace = "Thong thả",
            stops = TripCatalog.stops("da_lat").take(2).mapIndexed { index, stop ->
                stop.copy(id = "initial_planning_da_lat_$index", day = 0)
            }
        )
    }

    val upcomingSamples: List<ManualTrip> by lazy {
        listOf(
            sample("da_nang", "Đà Nẵng biển xanh", 14, 5_000_000,
                listOf("Biển", "Ẩm thực", "Văn hóa")),
            sample("da_lat", "Đà Lạt trong sương", 28, 4_500_000,
                listOf("Thiên nhiên", "Ẩm thực"))
        )
    }

    val pastSamples: List<ManualTrip> by lazy {
        listOf(
            ManualTrip(
                id = "sample_hue_da_nang",
                name = "Huế – Đà Nẵng",
                destinationId = "da_nang",
                destinationName = "Huế – Đà Nẵng",
                startDate = "2026-08-15",
                endDate = "2026-08-17",
                budget = 5_000_000L,
                people = 2,
                travelType = "Cặp đôi",
                interests = listOf("Văn hóa", "Biển", "Ẩm thực"),
                pace = "Cân bằng",
                stops = listOf(
                    TripStop(id = "sample_hdn_1", title = "Đại Nội Huế & Cố đô", category = "Văn hóa",
                        image = R.drawable.detail_mien_trung_hero, cost = 200_000, day = 0, time = "08:30",
                        description = "Tham quan quần thể di tích Cố đô Huế, Hoàng thành và Ngọ Môn.",
                        placeId = "trip_hue_da_nang_0"),
                    TripStop(id = "sample_hdn_2", title = "Bún bò Huế Mụ Rơi", category = "Ẩm thực",
                        image = R.drawable.discovery_food_mi_quang, cost = 65_000, day = 0, time = "12:30",
                        description = "Thưởng thức bún bò chuẩn vị Huế đậm đà thơm ngát sả ruốc.",
                        placeId = "trip_hue_da_nang_1"),
                    TripStop(id = "sample_hdn_3", title = "Đèo Hải Vân & Lăng Cô", category = "Thiên nhiên",
                        image = R.drawable.detail_mien_trung_card_1, cost = 0, day = 1, time = "09:00",
                        description = "Cung đường ven biển đệ nhất hùng quan nối liền Huế và Đà Nẵng.",
                        placeId = "trip_hue_da_nang_2"),
                    TripStop(id = "sample_hdn_4", title = "Bãi biển Mỹ Khê", category = "Biển",
                        image = R.drawable.discovery_beach_my_khe, cost = 0, day = 1, time = "15:00",
                        description = "Tắm biển và dạo bộ trên bãi cát trắng mịn nổi tiếng Đà Nẵng.",
                        placeId = "my_khe"),
                    TripStop(id = "sample_hdn_5", title = "Bán đảo Sơn Trà & Chùa Linh Ứng", category = "Thiên nhiên",
                        image = R.drawable.discovery_nature_son_tra, cost = 0, day = 2, time = "09:00",
                        description = "Ngắm toàn cảnh vịnh biển Đà Nẵng từ tượng Phật Bà thanh tịnh.",
                        placeId = "trip_hue_da_nang_4"),
                    TripStop(id = "sample_hdn_6", title = "Chợ đêm Sơn Trà & Cầu Rồng", category = "Giải trí",
                        image = R.drawable.discovery_food_cho_dem, cost = 150_000, day = 2, time = "18:30",
                        description = "Ăn vặt đặc sản miền Trung và chiêm ngưỡng Cầu Rồng phun lửa.",
                        placeId = "trip_hue_da_nang_5")
                )
            ),
            ManualTrip(
                id = "sample_quy_nhon",
                name = "Quy Nhơn",
                destinationId = "nha_trang",
                destinationName = "Quy Nhơn",
                startDate = "2026-07-02",
                endDate = "2026-07-05",
                budget = 4_200_000L,
                people = 2,
                travelType = "Bạn bè",
                interests = listOf("Biển", "Ẩm thực", "Thiên nhiên"),
                pace = "Thong thả",
                stops = listOf(
                    TripStop(id = "sample_qn_1", title = "Eo Gió – Kỳ Co", category = "Biển",
                        image = R.drawable.manual_island_coast, cost = 120_000, day = 0, time = "09:00",
                        description = "Chiêm ngưỡng eo biển lộng gió đẹp ngoạn mục của Quy Nhơn.",
                        placeId = "trip_quy_nhon_0"),
                    TripStop(id = "sample_qn_2", title = "Tháp Bánh Ít", category = "Văn hóa",
                        image = R.drawable.discovery_culture_cham, cost = 40_000, day = 1, time = "08:30",
                        description = "Quần thể tháp Chăm cổ kính tọa lạc trên đồi cao.",
                        placeId = "trip_quy_nhon_1"),
                    TripStop(id = "sample_qn_3", title = "Bánh xèo tôm nhảy Gia Vỹ", category = "Ẩm thực",
                        image = R.drawable.discovery_food_banh_xeo, cost = 80_000, day = 2, time = "12:00",
                        description = "Đặc sản bánh xèo tôm tươi giòn rụm cuốn bánh tráng rau rừng.",
                        placeId = "trip_quy_nhon_2"),
                    TripStop(id = "sample_qn_4", title = "Ghềnh Ráng Tiên Sa", category = "Thiên nhiên",
                        image = R.drawable.discovery_beach_an_bang, cost = 30_000, day = 3, time = "15:30",
                        description = "Nơi thi sĩ Hàn Mặc Tử an nghỉ bên bãi đá trứng tuyệt đẹp.",
                        placeId = "trip_quy_nhon_3")
                )
            ),
            ManualTrip(
                id = "sample_hoi_an",
                name = "Hội An – Phố cổ",
                destinationId = "hoi_an",
                destinationName = "Hội An",
                startDate = "2026-06-10",
                endDate = "2026-06-12",
                budget = 3_500_000L,
                people = 2,
                travelType = "Một mình",
                interests = listOf("Văn hóa", "Ẩm thực", "Biển"),
                pace = "Cân bằng",
                stops = TripCatalog.stops("hoi_an").take(5).mapIndexed { index, stop ->
                    stop.copy(id = "sample_ha_$index")
                }
            )
        )
    }

    val all: List<ManualTrip> by lazy {
        listOf(planningTrip) + upcomingSamples + pastSamples
    }

    fun find(id: String): ManualTrip? = all.firstOrNull { it.id == id }

    fun cover(trip: ManualTrip): Int = when (trip.id) {
        "sample_hue_da_nang" -> R.drawable.detail_mien_trung_hero
        "sample_quy_nhon" -> R.drawable.manual_island_coast
        "sample_hoi_an" -> R.drawable.discovery_culture_hoi_an
        else -> TripCatalog.destination(trip.destinationId)?.image
            ?: trip.stops.firstOrNull { it.image != 0 }?.image
            ?: R.drawable.img_da_nang
    }

    private fun sample(
        destinationId: String,
        name: String,
        startOffset: Int,
        budget: Long,
        interests: List<String>
    ): ManualTrip {
        val destination = requireNotNull(TripCatalog.destination(destinationId))
        val start = (anchor.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, startOffset) }
        val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 2) }
        // Dùng lại mô tả, giá tham khảo và hình ảnh trong danh mục; giữ ID điểm dừng ổn định.
        val stops = TripCatalog.stops(destinationId).mapIndexed { index, stop ->
            stop.copy(id = "sample_${destinationId}_stop_$index")
        }.let { catalogStops ->
            if (destinationId == "da_lat") {
                catalogStops.map { stop ->
                    if (stop.title.startsWith("Làng Cù Lần")) stop.copy(day = 2, time = "11:00") else stop
                }
            } else catalogStops
        }
        return ManualTrip(
            id = "sample_$destinationId",
            name = name,
            destinationId = destinationId,
            destinationName = destination.name,
            startDate = TripDates.iso(start),
            endDate = TripDates.iso(end),
            budget = budget,
            people = 2,
            travelType = "Cặp đôi",
            interests = interests,
            pace = "Cân bằng",
            stops = stops.sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time })
        )
    }
}
