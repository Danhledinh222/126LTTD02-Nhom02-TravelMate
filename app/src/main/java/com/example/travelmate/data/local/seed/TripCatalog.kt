package com.example.travelmate.data.local.seed
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.R
import java.text.Normalizer
import java.util.Locale

object TripCatalog {

    val destinations: List<TripDestination> = listOf(
        TripDestination("da_nang",  "Đà Nẵng",   R.drawable.img_da_nang,  "Biển,Thiên nhiên,Ẩm thực,Văn hóa,Giải trí"),
        TripDestination("hoi_an",   "Hội An",    R.drawable.img_hoi_an,   "Văn hóa,Ẩm thực,Biển,Giải trí,Mua sắm"),
        TripDestination("da_lat",   "Đà Lạt",    R.drawable.img_da_lat,   "Thiên nhiên,Ẩm thực,Giải trí,Văn hóa"),
        TripDestination("nha_trang","Nha Trang",  R.drawable.discovery_beach_nha_trang,  "Biển,Giải trí,Ẩm thực,Thiên nhiên"),
        TripDestination("phu_quoc", "Phú Quốc",  R.drawable.manual_island_coast,  "Biển,Thiên nhiên,Giải trí,Ẩm thực"),
        TripDestination("sapa",     "Sapa",       R.drawable.discovery_nature_mang_den,  "Thiên nhiên,Văn hóa,Ẩm thực,Giải trí")
    )

    /** Không gán lại nhãn cho điểm đến chỉ có trong lịch sử thành một trong sáu lựa chọn của trình lập kế hoạch. */
    val sampleDestinations: List<TripDestination> = listOf(
        TripDestination("hue_da_nang", "Huế – Đà Nẵng", R.drawable.detail_mien_trung_hero, "Văn hóa,Biển,Ẩm thực"),
        TripDestination("quy_nhon", "Quy Nhơn", R.drawable.manual_island_coast, "Biển,Ẩm thực,Thiên nhiên")
    )

    fun destination(id: String): TripDestination? = (destinations + sampleDestinations).firstOrNull { it.id == id }

    val interests: List<String> = listOf("Biển", "Thiên nhiên", "Ẩm thực", "Văn hóa", "Giải trí", "Mua sắm")

    /** Bản ghi danh mục có ID tái tạo được; bản sao lịch trình có thể dùng ID điểm dừng riêng. */
    fun stops(destinationId: String): List<TripStop> = seedStops(destinationId).mapIndexed { index, stop ->
        stop.copy(
            id = "catalog_${destinationId}_$index",
            placeId = placeId(stop.title) ?: "trip_${destinationId}_$index"
        )
    }

    /** Tìm tên cũ theo khớp chính xác, không phân biệt dấu và chữ hoa/thường. Không khớp gần đúng với điểm dừng tổng hợp. */
    fun placeId(title: String): String? = placeIdsByTitle[normalize(title)]

    // Ánh xạ này được tách khỏi DestinationCatalog để tránh vòng lặp khởi tạo.
    private val placeIdsByTitle: Map<String, String> by lazy {
        buildMap {
            fun aliases(id: String, vararg titles: String) {
                titles.forEach { put(normalize(it), id) }
            }
            aliases("da_nang", "Đà Nẵng")
            aliases("my_khe", "Biển Mỹ Khê", "Bãi biển Mỹ Khê", "Mỹ Khê")
            aliases("son_tra", "Bán đảo Sơn Trà", "Sơn Trà")
            aliases("mi_quang", "Mì Quảng Bà Mua", "Mì Quảng")
            aliases("da_lat", "Đà Lạt")
            aliases("an_bang", "Biển An Bàng", "Bãi biển An Bàng")
            aliases("a_o_show", "À Ố Show", "À Ố Show Hội An")
            aliases("sup_sunrise", "SUP đón bình minh", "SUP sáng")
            aliases("sup", "SUP lúc hoàng hôn", "SUP hoàng hôn Mỹ Khê", "SUP chiều")
            aliases("night_market_tour", "Tour chợ đêm bản địa")
            aliases("cho_dem", "Chợ đêm Sơn Trà", "Chợ đêm")
            aliases("nha_trang", "Vịnh Nha Trang", "Nha Trang", "Vịnh Nha Trang – lặn ngắm san hô")
            aliases("ba_na", "Bà Nà Hills", "Bà Nà")
            aliases("mang_den", "Cắm trại Măng Đen")
            aliases("nam_danh", "Hải sản Năm Đảnh", "Hải sản")
            aliases("banh_xeo", "Bánh xèo Bà Dưỡng", "Bánh xèo")
            aliases("hoi_an", "Hội An", "Phố cổ Hội An", "Phố cổ")
            aliases("cham", "Bảo tàng Điêu khắc Chăm")
            aliases("thanh_ha", "Làng gốm Thanh Hà", "Làng gốm")
            aliases("ngu_hanh_son", "Ngũ Hành Sơn")
            aliases("cho_han", "Chợ Hàn")
            aliases("cau_rong", "Cầu Rồng")
            aliases("mien_trung", "Miền Trung vào mùa dịu dàng")
            aliases("phu_quoc", "Phú Quốc")
            aliases("sapa", "Sapa", "Sa Pa")
            aliases("quy_nhon", "Quy Nhơn")
            aliases("hue_da_nang", "Huế – Đà Nẵng")
            // Các trải nghiệm mẫu tổng hợp giữ nguyên nội dung và định danh riêng.
            aliases("trip_hue_da_nang_0", "Đại Nội Huế & Cố đô")
            aliases("trip_hue_da_nang_1", "Bún bò Huế Mụ Rơi")
            aliases("trip_hue_da_nang_2", "Đèo Hải Vân & Lăng Cô")
            aliases("trip_hue_da_nang_4", "Bán đảo Sơn Trà & Chùa Linh Ứng")
            aliases("trip_hue_da_nang_5", "Chợ đêm Sơn Trà & Cầu Rồng")
            aliases("trip_quy_nhon_0", "Eo Gió – Kỳ Co")
            aliases("trip_quy_nhon_1", "Tháp Bánh Ít")
            aliases("trip_quy_nhon_2", "Bánh xèo tôm nhảy Gia Vỹ")
            aliases("trip_quy_nhon_3", "Ghềnh Ráng Tiên Sa")
            destinations.forEach { destination ->
                seedStops(destination.id).forEachIndexed { index, stop ->
                    val title = normalize(stop.title)
                    if (!containsKey(title)) put(title, "trip_${destination.id}_$index")
                }
            }
        }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
        .replace(Regex("[–—-]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun seedStops(destinationId: String): List<TripStop> = when (destinationId) {
        "da_nang" -> listOf(
            TripStop(title = "Biển Mỹ Khê", category = "Biển",
                image = R.drawable.discovery_beach_my_khe,
                cost = 0, day = 0, time = "06:30",
                description = "Bãi biển cát mịn dài 900 m, lý tưởng cho bình minh và thể thao nước."),
            TripStop(title = "Bán đảo Sơn Trà", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_son_tra,
                cost = 0, day = 0, time = "09:00",
                description = "Rừng nguyên sinh sát biển, nhiều điểm ngắm toàn cảnh thành phố và vịnh."),
            TripStop(title = "Mì Quảng Bà Mua", category = "Ẩm thực",
                image = R.drawable.discovery_food_mi_quang,
                cost = 55_000, day = 0, time = "11:30",
                description = "Quán mì Quảng lâu năm ở Hải Châu – đậm vị miền Trung với rau sống và bánh tráng."),
            TripStop(title = "Bảo tàng Điêu khắc Chăm", category = "Văn hóa",
                image = R.drawable.discovery_culture_cham,
                cost = 60_000, day = 1, time = "08:30",
                description = "Bảo tàng lưu giữ di sản điêu khắc Chăm-pa độc đáo giữa lòng thành phố."),
            TripStop(title = "Bánh Xèo Bà Dưỡng", category = "Ẩm thực",
                image = R.drawable.discovery_food_banh_xeo,
                cost = 80_000, day = 1, time = "12:00",
                description = "Bánh xèo giòn cuốn rau sống và nước chấm đậu phộng – đặc sản bình dân nức tiếng."),
            TripStop(title = "Chợ đêm Sơn Trà", category = "Giải trí",
                image = R.drawable.discovery_food_cho_dem,
                cost = 120_000, day = 1, time = "18:30",
                description = "Khu chợ đêm sôi động với đồ ăn vặt, đặc sản và không khí về đêm náo nhiệt."),
            TripStop(title = "Hải sản Năm Đảnh", category = "Ẩm thực",
                image = R.drawable.discovery_food_nam_danh,
                cost = 250_000, day = 2, time = "12:00",
                description = "Nhà hàng hải sản tươi địa phương nổi tiếng ở quận Sơn Trà – gọi nhiều món chia sẻ."),
            TripStop(title = "SUP hoàng hôn Mỹ Khê", category = "Giải trí",
                image = R.drawable.discovery_beach_sup,
                cost = 280_000, day = 2, time = "16:30",
                description = "Chèo SUP đón hoàng hôn trên mặt nước, kèm áo phao và người hướng dẫn.")
        )

        "hoi_an" -> listOf(
            TripStop(title = "Phố cổ Hội An", category = "Văn hóa",
                image = R.drawable.discovery_culture_hoi_an,
                cost = 80_000, day = 0, time = "08:00",
                description = "Di sản UNESCO với kiến trúc hàng trăm năm, đèn lồng và sông Hoài thơ mộng."),
            TripStop(title = "Làng gốm Thanh Hà", category = "Văn hóa",
                image = R.drawable.discovery_culture_thanh_ha,
                cost = 100_000, day = 0, time = "10:30",
                description = "Làng nghề gốm truyền thống – tận mắt xem và thử tay làm gốm cùng nghệ nhân."),
            TripStop(title = "Biển An Bàng", category = "Biển",
                image = R.drawable.discovery_beach_an_bang,
                cost = 120_000, day = 0, time = "14:00",
                description = "Bãi biển thoáng vắng cách phố cổ 5 km, lý tưởng cho buổi chiều thư giãn."),
            TripStop(title = "Chợ Hội An – đặc sản quà", category = "Mua sắm",
                image = R.drawable.img_hoi_an,
                cost = 200_000, day = 1, time = "09:00",
                description = "Khu chợ có đặc sản làm quà: bánh đậu xanh, cao lầu khô, lồng đèn thủ công."),
            TripStop(title = "Cao Lầu Phố Hội", category = "Ẩm thực",
                image = R.drawable.discovery_food_mi_quang,
                cost = 60_000, day = 1, time = "11:30",
                description = "Cao lầu chỉ ngon ở Hội An – sợi dày, thịt heo xíu, rau thơm và bánh đa giòn."),
            TripStop(title = "À Ố Show Hội An", category = "Giải trí",
                image = R.drawable.discovery_culture_a_o_show,
                cost = 700_000, day = 1, time = "19:30",
                description = "Biểu diễn nghệ thuật tre và âm nhạc dân gian trong nhà hát hiện đại."),
            TripStop(title = "Mì Quảng Phố Cổ", category = "Ẩm thực",
                image = R.drawable.discovery_food_mi_quang,
                cost = 55_000, day = 2, time = "08:00",
                description = "Bát mì Quảng bình dân buổi sáng cạnh sông Hoài – khởi đầu nhẹ nhàng cho ngày cuối."),
            TripStop(title = "Cầu Chùa Nhật Bản", category = "Văn hóa",
                image = R.drawable.discovery_culture_hoi_an,
                cost = 0, day = 2, time = "09:30",
                description = "Biểu tượng của Hội An – cây cầu gỗ 400 tuổi nối hai phường phố cổ.")
        )

        "da_lat" -> listOf(
            TripStop(title = "Hồ Xuân Hương sáng sớm", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_da_lat,
                cost = 0, day = 0, time = "06:00",
                description = "Đi bộ vòng quanh hồ Xuân Hương đón sương sớm – trải nghiệm yên bình ở trung tâm Đà Lạt."),
            TripStop(title = "Vườn hoa thành phố", category = "Thiên nhiên",
                image = R.drawable.manual_flower_garden,
                cost = 30_000, day = 0, time = "08:30",
                description = "Vườn hoa đủ loại quanh năm nổi tiếng Đà Lạt – chụp ảnh và thư giãn trong không gian xanh."),
            TripStop(title = "Chợ Đà Lạt – bánh mì xíu mại", category = "Ẩm thực",
                image = R.drawable.manual_breakfast,
                cost = 40_000, day = 0, time = "10:30",
                description = "Bánh mì xíu mại Đà Lạt – đặc sản sáng bình dân ăn kèm nước tương cà chua."),
            TripStop(title = "Rừng thông Tuyền Lâm", category = "Thiên nhiên",
                image = R.drawable.manual_pine_forest,
                cost = 50_000, day = 1, time = "08:00",
                description = "Cung đường đạp xe hoặc đi bộ giữa rừng thông mát rượi bên hồ Tuyền Lâm."),
            TripStop(title = "Làng Cù Lần – trải nghiệm bản địa", category = "Văn hóa",
                image = R.drawable.discovery_nature_mang_den,
                cost = 150_000, day = 1, time = "11:00",
                description = "Làng văn hóa dân tộc K'Ho giữa thiên nhiên – ẩm thực bản địa và không gian nguyên sơ."),
            TripStop(title = "Quán cà phê trên đồi", category = "Giải trí",
                image = R.drawable.manual_hill_cafe,
                cost = 80_000, day = 1, time = "15:00",
                description = "Tìm một quán cà phê view đồi – nhâm nhi cà phê chồn, ngắm thành phố sương mờ."),
            TripStop(title = "Chợ đêm Đà Lạt", category = "Ẩm thực",
                image = R.drawable.discovery_food_cho_dem,
                cost = 100_000, day = 1, time = "18:30",
                description = "Chợ đêm sầm uất giữa phố – ngô nướng, bánh tráng nướng, sữa đậu nành nóng."),
            TripStop(title = "Bình minh đỉnh Lang Biang", category = "Thiên nhiên",
                image = R.drawable.manual_mountain_dawn,
                cost = 40_000, day = 2, time = "05:00",
                description = "Leo đỉnh Lang Biang đón bình minh – toàn cảnh núi đồi Đà Lạt trải dài.")
        )

        "nha_trang" -> listOf(
            TripStop(title = "Vịnh Nha Trang – lặn ngắm san hô", category = "Biển",
                image = R.drawable.discovery_beach_nha_trang,
                cost = 350_000, day = 0, time = "08:00",
                description = "Tour lặn biển ngắm san hô và cá nhiệt đới trong vịnh biển đẹp bậc nhất miền Trung."),
            TripStop(title = "Tháp Bà Ponagar", category = "Văn hóa",
                image = R.drawable.discovery_culture_cham,
                cost = 22_000, day = 0, time = "14:00",
                description = "Cụm tháp Chăm-pa nghìn năm tuổi – di tích lịch sử và văn hóa quan trọng của Nha Trang."),
            TripStop(title = "Chợ Đầm – ẩm thực địa phương", category = "Ẩm thực",
                image = R.drawable.discovery_food_cho_dem,
                cost = 80_000, day = 0, time = "17:00",
                description = "Chợ trung tâm với bún sứa, nem nướng và các đặc sản Nha Trang khó kiếm nơi khác."),
            TripStop(title = "Bãi Dài – bình minh cát trắng", category = "Biển",
                image = R.drawable.discovery_beach_my_khe,
                cost = 0, day = 1, time = "05:30",
                description = "Bãi cát trắng phẳng lì dài 18 km – đón bình minh và tản bộ trong không khí biển buổi sáng."),
            TripStop(title = "Vinpearl Land giải trí", category = "Giải trí",
                image = R.drawable.discovery_beach_nha_trang,
                cost = 900_000, day = 1, time = "09:00",
                description = "Công viên giải trí, công viên nước và thủy cung trên đảo Hòn Tre – vui cho cả gia đình."),
            TripStop(title = "Bún sứa Nha Trang", category = "Ẩm thực",
                image = R.drawable.discovery_food_nam_danh,
                cost = 50_000, day = 2, time = "08:00",
                description = "Bún sứa biển – đặc sản sáng độc đáo của Nha Trang, vị ngọt thanh khó quên."),
            TripStop(title = "Hòn Mun – snorkeling", category = "Thiên nhiên",
                image = R.drawable.discovery_beach_nha_trang,
                cost = 200_000, day = 2, time = "09:30",
                description = "Khu bảo tồn biển Hòn Mun – điểm snorkeling ngắm san hô đẹp nhất vịnh Nha Trang.")
        )

        "phu_quoc" -> listOf(
            TripStop(title = "Bãi Sao – cát trắng mịn", category = "Biển",
                image = R.drawable.discovery_beach_my_khe,
                cost = 0, day = 0, time = "07:00",
                description = "Bãi biển đẹp nhất Phú Quốc với cát trắng mịn như bột và nước biển xanh ngọc."),
            TripStop(title = "Làng chài Hàm Ninh – hải sản", category = "Ẩm thực",
                image = R.drawable.discovery_food_nam_danh,
                cost = 200_000, day = 0, time = "11:00",
                description = "Làng chài nổi tiếng với ghẹ hấp, nhum biển và các loại hải sản tươi bến thuyền."),
            TripStop(title = "Vườn Quốc gia Phú Quốc", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_son_tra,
                cost = 30_000, day = 0, time = "14:00",
                description = "Rừng nguyên sinh nhiều tầng tán – trekking nhẹ, ngắm thực vật và chim nhiệt đới."),
            TripStop(title = "Chợ đêm Dinh Cậu", category = "Giải trí",
                image = R.drawable.discovery_food_cho_dem,
                cost = 150_000, day = 0, time = "18:00",
                description = "Chợ đêm nổi tiếng nhất Phú Quốc – hải sản nướng, đặc sản địa phương và không khí đảo."),
            TripStop(title = "Dinh Cậu – hoàng hôn", category = "Văn hóa",
                image = R.drawable.discovery_culture_hoi_an,
                cost = 0, day = 1, time = "17:00",
                description = "Ngôi đền trên mũi đá ngắm hoàng hôn đẹp nhất Phú Quốc – đến trước 17:30 để chọn chỗ."),
            TripStop(title = "Câu cá và lặn ngắm san hô", category = "Giải trí",
                image = R.drawable.discovery_beach_nha_trang,
                cost = 450_000, day = 1, time = "08:00",
                description = "Tour cano ghé 3 đảo: câu cá, snorkeling và ngắm san hô – trọn ngày trên biển."),
            TripStop(title = "Nước mắm Phú Quốc – thăm nhà thùng", category = "Văn hóa",
                image = R.drawable.img_da_nang,
                cost = 0, day = 2, time = "09:00",
                description = "Thăm nhà thùng nước mắm truyền thống và mua đặc sản về làm quà cho người thân.")
        )

        "sapa" -> listOf(
            TripStop(title = "Ruộng bậc thang Mường Hoa", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_mang_den,
                cost = 0, day = 0, time = "07:00",
                description = "Thung lũng ruộng bậc thang trải dài hàng km – đẹp nhất vào mùa lúa chín tháng 9-10."),
            TripStop(title = "Bản Cát Cát – người H'Mông", category = "Văn hóa",
                image = R.drawable.discovery_culture_thanh_ha,
                cost = 70_000, day = 0, time = "09:30",
                description = "Bản làng H'Mông với nghề thêu thổ cẩm, nhà trình tường và thác nước trong rừng."),
            TripStop(title = "Phố đêm Sapa – thổ cẩm và ẩm thực", category = "Ẩm thực",
                image = R.drawable.discovery_food_cho_dem,
                cost = 100_000, day = 0, time = "18:00",
                description = "Phố chợ đêm Sapa với thịt lợn cắp nách nướng, phở bắp bò và các đặc sản vùng cao."),
            TripStop(title = "Leo Fansipan – cáp treo", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_ba_na,
                cost = 800_000, day = 1, time = "07:30",
                description = "Cáp treo lên nóc nhà Đông Dương 3.143 m – ngắm mây và khí hậu đỉnh núi ấn tượng."),
            TripStop(title = "Bản Lao Chải – Tả Van", category = "Văn hóa",
                image = R.drawable.discovery_nature_mang_den,
                cost = 50_000, day = 1, time = "13:00",
                description = "Trekking qua hai bản người Dao và Kinh giữa ruộng bậc thang và sông Mường Hoa."),
            TripStop(title = "Thác Bạc – thiên nhiên hùng vĩ", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_son_tra,
                cost = 20_000, day = 2, time = "08:00",
                description = "Thác nước đổ từ độ cao 200 m ở đèo Ô Quy Hồ – điểm dừng chân không thể bỏ qua."),
            TripStop(title = "Đèo Ô Quy Hồ – săn mây", category = "Thiên nhiên",
                image = R.drawable.discovery_nature_da_lat,
                cost = 0, day = 2, time = "10:00",
                description = "Đèo dài nhất Tây Bắc với biển mây sáng sớm – điểm săn mây lý tưởng trên 2.000 m.")
        )

        else -> emptyList()
    }
}
