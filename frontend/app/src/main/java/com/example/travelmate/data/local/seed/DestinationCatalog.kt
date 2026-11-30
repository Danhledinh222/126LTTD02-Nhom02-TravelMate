package com.example.travelmate.data.local.seed
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.DestinationSuggestion

import com.example.travelmate.R
import com.example.travelmate.ui.destination.DestinationAdapters
import com.example.travelmate.data.local.seed.CoordinateData
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import java.util.Locale

object DestinationCatalog {
    const val EXTRA_DESTINATION = "destination_id"
    const val ID_DA_NANG = "da_nang"
    const val ID_MY_KHE = "my_khe"
    const val ID_SON_TRA = "son_tra"
    const val ID_MI_QUANG = "mi_quang"
    const val ID_DA_LAT = "da_lat"
    const val ID_DA_LAT_TOWN = "da_lat_town"
    const val ID_DA_LAT_COFFEE = "da_lat_coffee"
    const val ID_XUAN_HUONG = "xuan_huong"
    const val ID_AN_BANG = "an_bang"
    const val ID_A_O_SHOW = "a_o_show"
    const val ID_SUP_SUNRISE = "sup_sunrise"
    const val ID_NIGHT_MARKET_TOUR = "night_market_tour"
    const val ID_MIEN_TRUNG = "mien_trung"
    const val ID_SUP = "sup"
    const val ID_CHO_DEM = "cho_dem"
    const val ID_BA_NA = "ba_na"
    const val ID_NHA_TRANG = "nha_trang"
    const val ID_MANG_DEN = "mang_den"
    const val ID_NAM_DANH = "nam_danh"
    const val ID_BANH_XEO = "banh_xeo"
    const val ID_HOI_AN = "hoi_an"
    const val ID_CHAM = "cham"
    const val ID_THANH_HA = "thanh_ha"
    const val ID_NGU_HANH_SON = "ngu_hanh_son"
    const val ID_CHO_HAN = "cho_han"
    const val ID_CAU_RONG = "cau_rong"
    const val ID_PHU_QUOC = "phu_quoc"
    const val ID_SAPA = "sapa"

    val originalEntries: List<DestinationSpec> = listOf(
        DestinationSpec(
            id = ID_DA_NANG,
            name = "Đà Nẵng",
            regionBadge = "MIỀN TRUNG · VIỆT NAM",
            image = R.drawable.img_detail_da_nang,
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
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Biển và thành phố đều rất đẹp. Đi dạo buổi sáng và ngắm cầu lên đèn là hai trải nghiệm mình thích nhất.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Đà Nẵng khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026"),
                DestinationReview("Nguyễn Bảo Ngọc", "BN", 5, "Biển Mỹ Khê đẹp vào sáng sớm, đồ ăn hợp khẩu vị. Đà Nẵng là điểm đến mình muốn quay lại.", "09/10/2026"),
                DestinationReview("Phạm Gia Bảo", "GB", 3, "Cảnh biển rất đẹp nhưng một số nơi khá đông vào cuối tuần. Nên sắp xếp thời gian tham quan sớm hơn.", "08/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Mỹ Khê", "Khám phá thêm", R.drawable.img_my_khe, ID_MY_KHE, "Bãi biển cát mịn, ngắm bình minh và trải nghiệm thể thao nước."),
                DestinationSuggestion("Sơn Trà", "Khám phá thêm", R.drawable.img_son_tra, ID_SON_TRA, "Cung đường ven biển ngắm toàn cảnh thành phố và rừng nguyên sinh."),
                DestinationSuggestion("Mì Quảng", "Khám phá thêm", R.drawable.img_mi_quang, ID_MI_QUANG, "Thưởng thức mì Quảng đậm đà và khám phá ẩm thực bản địa.")
            ),
            category = "Điểm đến",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_MY_KHE,
            name = "Biển Mỹ Khê",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.discovery_beach_my_khe,
            highlights = "Bãi biển · Hoàng hôn · Thư giãn",
            rating = "4.9",
            match = "96% hợp với bạn",
            description = "Bãi cát dài dành cho một buổi dạo nhẹ, ngắm biển và tận hưởng khoảng nghỉ trong hành trình Đà Nẵng.",
            time = "Sáng – chiều",
            duration = "1–2 giờ",
            budget = "Miễn phí",
            locationArea = "Mỹ Khê · Đà Nẵng",
            locationTitle = "Bãi biển Mỹ Khê",
            locationSubtitle = "Cách vị trí của bạn 2,4 km",
            mapArea = "Mỹ Khê",
            mapFeature = "BIỂN",
            latitude = CoordinateData.require(ID_MY_KHE).latitude,
            longitude = CoordinateData.require(ID_MY_KHE).longitude,
            reviewCount = 175,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Bãi biển rộng và sạch. Mình thích đi dạo lúc sáng sớm khi nắng dịu và chưa đông người.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Biển Mỹ Khê khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026"),
                DestinationReview("Nguyễn Bảo Ngọc", "BN", 5, "Nước biển trong xanh, bờ cát thoai thoải an toàn cho trẻ em vui chơi tắm biển.", "09/10/2026"),
                DestinationReview("Phạm Gia Bảo", "GB", 4, "Hoàng hôn buông xuống trên bãi biển rất lãng mạn, nhiều góc chụp ảnh đẹp.", "08/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("SUP sáng", "Năng động trên biển", R.drawable.discovery_beach_sup, ID_SUP_SUNRISE, "Đón bình minh rực rỡ và tận hưởng cảm giác thư thái khi chèo SUP sáng."),
                DestinationSuggestion("Sơn Trà", "Khám phá thêm", R.drawable.discovery_nature_son_tra, ID_SON_TRA, "Cung đường xanh uốn lượn sát bờ biển nhìn xuống bãi cát Mỹ Khê."),
                DestinationSuggestion("SUP chiều", "Sắc chiều trên biển", R.drawable.discovery_beach_sup, ID_SUP, "Thả mình trên ván chèo ngắm hoàng hôn nhuộm vàng mặt nước.")
            ),
            category = "Biển",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_SON_TRA,
            name = "Bán đảo Sơn Trà",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.discovery_nature_son_tra,
            highlights = "Rừng xanh · Biển · Ngắm cảnh",
            rating = "4.8",
            match = "94% hợp với bạn",
            description = "Theo những cung đường xanh của bán đảo, dừng ngắm biển và tận hưởng không gian thiên nhiên sát thành phố.",
            time = "Buổi sáng",
            duration = "Nửa ngày",
            budget = "Miễn phí",
            locationArea = "Sơn Trà · Đà Nẵng",
            locationTitle = "Bán đảo Sơn Trà",
            locationSubtitle = "Cách vị trí của bạn 9 km",
            mapArea = "Sơn Trà",
            mapFeature = "BIỂN",
            latitude = CoordinateData.require(ID_SON_TRA).latitude,
            longitude = CoordinateData.require(ID_SON_TRA).longitude,
            reviewCount = 214,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Cung đường xanh và nhiều điểm nhìn ra biển rất đẹp. Nên đi ban ngày và chạy xe cẩn thận.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Bán đảo Sơn Trà khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026"),
                DestinationReview("Nguyễn Bảo Ngọc", "BN", 5, "Không khí trong lành, cây xanh rợp bóng mát. Điểm dừng chân lý tưởng để ngắm toàn cảnh vịnh.", "09/10/2026"),
                DestinationReview("Phạm Gia Bảo", "GB", 4, "Đường đèo có nhiều khúc cua đẹp, view nhìn biển bao la rất hùng vĩ.", "08/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Mỹ Khê", "Khám phá thêm", R.drawable.discovery_beach_my_khe, ID_MY_KHE, "Trở lại bãi biển Mỹ Khê để tắm biển và thư giãn sau chuyến đi bán đảo."),
                DestinationSuggestion("Ngũ Hành Sơn", "Thiên nhiên · Văn hóa", R.drawable.detail_ngu_hanh_son, ID_NGU_HANH_SON, "Quần thể 5 ngọn núi đá vôi với chùa cổ và hang động kỳ vĩ."),
                DestinationSuggestion("Bà Nà", "Khám phá thiên nhiên", R.drawable.discovery_nature_ba_na, ID_BA_NA, "Tận hưởng không khí se lạnh và ngắm cảnh rừng núi nguyên sinh từ cáp treo.")
            ),
            category = "Thiên nhiên",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_MI_QUANG,
            name = "Mì Quảng Bà Mua",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.discovery_food_mi_quang,
            highlights = "Món địa phương · Quán lâu năm",
            rating = "4.8",
            match = "97% hợp khẩu vị",
            description = "Thêm một điểm dừng đậm vị miền Trung vào lịch trình, thưởng thức mì Quảng và khám phá món ngon quanh thành phố.",
            time = "Giờ dùng bữa",
            duration = "45–60 phút",
            budget = "Từ 45.000đ",
            locationArea = "Hải Châu · Đà Nẵng",
            locationTitle = "Mì Quảng Bà Mua",
            locationSubtitle = "Cách vị trí của bạn 1,2 km",
            mapArea = "Hải Châu",
            mapFeature = "SÔNG",
            latitude = CoordinateData.require(ID_MI_QUANG).latitude,
            longitude = CoordinateData.require(ID_MI_QUANG).longitude,
            reviewCount = 253,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Mì Quảng đậm vị, rau ăn kèm tươi và phần ăn khá vừa. Nhân viên phục vụ nhanh.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Mì Quảng Bà Mua khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026"),
                DestinationReview("Nguyễn Bảo Ngọc", "BN", 5, "Nước dùng béo thơm vừa vặn, tôm thịt đậm đà, bánh tráng nướng giòn rụm rất ngon.", "09/10/2026"),
                DestinationReview("Phạm Gia Bảo", "GB", 4, "Quán sạch sẽ, phục vụ nhanh chóng. Món ăn giữ được nét truyền thống đặc trưng.", "08/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Bánh xèo", "Món ngon địa phương", R.drawable.discovery_food_banh_xeo, ID_BANH_XEO, "Bánh xèo giòn rụm cuốn rau sống và nước chấm đậu phộng béo bùi."),
                DestinationSuggestion("Hải sản", "Hương vị biển", R.drawable.discovery_food_nam_danh, ID_NAM_DANH, "Thưởng thức hải sản tươi ngon đậm chất miền Trung."),
                DestinationSuggestion("Chợ Hàn", "Đặc sản · Mua sắm", R.drawable.detail_cho_han, ID_CHO_HAN, "Khu chợ sầm uất với vô số đặc sản làm quà lưu niệm.")
            ),
            category = "Ẩm thực",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_DA_LAT,
            name = "Đà Lạt",
            regionBadge = "PHỐ NÚI · VIỆT NAM",
            image = R.drawable.detail_da_lat_hero,
            highlights = "Thiên nhiên · Cà phê · Nghỉ dưỡng",
            rating = "4.8",
            match = "Thiên nhiên · Nghỉ dưỡng",
            description = "Một nhịp nghỉ giữa phố núi, dành cho những buổi dạo quanh hồ, tìm quán cà phê và đón không khí trong lành.",
            time = "Buổi sáng",
            duration = "3 ngày 2 đêm",
            budget = "Từ 220.000đ",
            locationArea = "Đà Lạt · Lâm Đồng",
            locationTitle = "Trung tâm Đà Lạt",
            locationSubtitle = "Gợi ý kết hợp phố núi và thiên nhiên",
            mapArea = "Đà Lạt",
            mapFeature = "HỒ",
            latitude = CoordinateData.require(ID_DA_LAT).latitude,
            longitude = CoordinateData.require(ID_DA_LAT).longitude,
            reviewCount = 110,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Không khí mát mẻ, nhiều góc đẹp để đi bộ và chụp ảnh. Nên mang theo áo khoác khi đi vào buổi tối.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Đà Lạt khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Phố núi", "Dạo phố thật chậm", R.drawable.detail_da_lat_card_1, ID_DA_LAT_TOWN, "Dạo quanh trung tâm Đà Lạt, ngắm những con dốc và tận hưởng nhịp sống phố núi."),
                DestinationSuggestion("Cà phê", "Nhịp nghỉ trong xanh", R.drawable.detail_da_lat_card_2, ID_DA_LAT_COFFEE, "Tìm một quán cà phê giữa không gian xanh để nghỉ chân và ngắm cảnh Đà Lạt."),
                DestinationSuggestion("Thiên nhiên", "Không khí trong lành", R.drawable.detail_da_lat_card_3, ID_XUAN_HUONG, "Đón không khí trong lành, dạo quanh hồ và khám phá những khoảng xanh của phố núi.")
            ),
            category = "Điểm đến",
            areaId = "da_lat"
        ),
        DestinationSpec(
            id = ID_AN_BANG,
            name = "Biển An Bàng",
            regionBadge = "HỘI AN · VIỆT NAM",
            image = R.drawable.detail_an_bang_hero,
            highlights = "Biển · Thư giãn · Cuối tuần",
            rating = "4.8",
            match = "Thư giãn bên biển",
            description = "Dành một buổi thảnh thơi bên bãi cát, nghe sóng biển và kết hợp khám phá phố Hội trong cùng hành trình.",
            time = "Chiều mát",
            duration = "2–3 giờ",
            budget = "Tùy trải nghiệm",
            locationArea = "An Bàng · Hội An",
            locationTitle = "Bãi biển An Bàng",
            locationSubtitle = "Kết hợp biển và khám phá Hội An",
            mapArea = "An Bàng",
            mapFeature = "BIỂN",
            latitude = CoordinateData.require(ID_AN_BANG).latitude,
            longitude = CoordinateData.require(ID_AN_BANG).longitude,
            reviewCount = 123,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Bãi biển khá thoáng, cát sạch và sóng vừa phải. Ngắm hoàng hôn ở đây rất thư giãn.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Biển An Bàng khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Hội An", "Văn hóa · Biển", R.drawable.detail_an_bang_card_1, ID_HOI_AN, "Kết hợp một buổi thư giãn bên biển với hành trình khám phá văn hóa Hội An."),
                DestinationSuggestion("Phố cổ", "Khám phá thêm", R.drawable.detail_an_bang_card_2, ID_HOI_AN, "Dạo bước giữa những ngôi nhà cổ, ngắm đèn lồng và tận hưởng nhịp sống phố Hội."),
                DestinationSuggestion("Làng gốm", "Trải nghiệm bản địa", R.drawable.detail_an_bang_card_3, ID_THANH_HA, "Ghé làng gốm Thanh Hà, tìm hiểu nghề truyền thống và thử tự tay làm gốm.")
            ),
            category = "Biển",
            areaId = "hoi_an"
        ),
        DestinationSpec(
            id = ID_A_O_SHOW,
            name = "À Ố Show",
            regionBadge = "HỘI AN · VIỆT NAM",
            image = R.drawable.detail_a_o_show_hero,
            highlights = "Nghệ thuật · Sân khấu · Văn hóa",
            rating = "4.9",
            match = "Nghệ thuật bản địa",
            description = "Một đêm thưởng thức nghệ thuật với những câu chuyện bản địa được kể qua chuyển động, âm nhạc và sân khấu.",
            time = "19:30",
            duration = "Một buổi tối",
            budget = "Từ 700.000đ",
            locationArea = "Nhà hát · Hội An",
            locationTitle = "À Ố Show Hội An",
            locationSubtitle = "Lên lịch xem cùng buổi dạo phố cổ",
            mapArea = "Hội An",
            mapFeature = "SÔNG",
            latitude = CoordinateData.require(ID_A_O_SHOW).latitude,
            longitude = CoordinateData.require(ID_A_O_SHOW).longitude,
            reviewCount = 136,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Sân khấu đẹp, âm nhạc và những tiết mục tre rất ấn tượng. Một trải nghiệm văn hóa đáng xem.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé À Ố Show khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Phố cổ", "Khám phá thêm", R.drawable.detail_a_o_show_card_1, ID_HOI_AN, "Dạo phố cổ Hội An và ngắm đèn lồng trước hoặc sau buổi biểu diễn."),
                DestinationSuggestion("Hội An", "Văn hóa · Biển", R.drawable.detail_a_o_show_card_2, ID_HOI_AN, "Khám phá văn hóa phố Hội và kết hợp nghỉ ngơi bên bãi biển trong cùng hành trình."),
                DestinationSuggestion("Làng gốm", "Trải nghiệm bản địa", R.drawable.detail_a_o_show_card_3, ID_THANH_HA, "Ghé làng gốm Thanh Hà để tìm hiểu nghề thủ công và trải nghiệm làm gốm cùng người địa phương.")
            ),
            category = "Văn hóa",
            areaId = "hoi_an"
        ),
        DestinationSpec(
            id = ID_SUP_SUNRISE,
            name = "SUP đón bình minh",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.detail_sup_sunrise_hero,
            highlights = "SUP · Bình minh · Biển Mỹ Khê",
            rating = "4.9",
            match = "Năng động trên biển",
            description = "Bắt đầu ngày mới trên mặt nước, ngắm thành phố thức giấc và lưu những khoảnh khắc bên bờ biển.",
            time = "05:15",
            duration = "90 phút",
            budget = "Từ 280.000đ",
            locationArea = "Mỹ Khê · Đà Nẵng",
            locationTitle = "Khu vực SUP Mỹ Khê",
            locationSubtitle = CoordinateData.require(ID_SUP_SUNRISE).note,
            mapArea = "Mỹ Khê",
            mapFeature = "BIỂN",
            latitude = CoordinateData.require(ID_SUP_SUNRISE).latitude,
            longitude = CoordinateData.require(ID_SUP_SUNRISE).longitude,
            reviewCount = 149,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Bình minh trên mặt nước rất đẹp. Hướng dẫn viên hỗ trợ kỹ nên người mới cũng dễ làm quen.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé SUP đón bình minh khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Mỹ Khê", "Khám phá thêm", R.drawable.detail_sup_sunrise_card_1, ID_MY_KHE, "Dạo bãi biển Mỹ Khê và thư giãn bên bờ cát sau buổi chèo SUP đón bình minh."),
                DestinationSuggestion("SUP chiều", "Sắc chiều trên biển", R.drawable.detail_sup_sunrise_card_2, ID_SUP, "Thả mình trên ván chèo ngắm hoàng hôn nhuộm vàng mặt nước."),
                DestinationSuggestion("Sơn Trà", "Khám phá thêm", R.drawable.detail_sup_sunrise_card_3, ID_SON_TRA, "Tiếp tục hành trình trên những cung đường xanh của bán đảo Sơn Trà và ngắm biển từ trên cao.")
            ),
            category = "Biển",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_NIGHT_MARKET_TOUR,
            name = "Tour chợ đêm bản địa",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.detail_night_market_tour_hero,
            highlights = "Chợ đêm · Ăn vặt · Bản địa",
            rating = "4.8",
            match = "Nhịp sống bản địa",
            description = "Khám phá nhịp sống buổi tối, những món ăn nhỏ và không khí chợ đêm cùng một hành trình đậm vị địa phương.",
            time = "18:00",
            duration = "2 giờ",
            budget = "Từ 190.000đ",
            locationArea = "Sơn Trà · Đà Nẵng",
            locationTitle = "Khu chợ đêm Sơn Trà",
            locationSubtitle = CoordinateData.require(ID_NIGHT_MARKET_TOUR).note,
            mapArea = "Sơn Trà",
            mapFeature = "SÔNG",
            latitude = CoordinateData.require(ID_NIGHT_MARKET_TOUR).latitude,
            longitude = CoordinateData.require(ID_NIGHT_MARKET_TOUR).longitude,
            reviewCount = 162,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Được thử nhiều món địa phương và nghe những câu chuyện thú vị. Nên đi khi còn đói!", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Chuyến ghé Tour chợ đêm bản địa khá trọn vẹn. Nên tìm hiểu giờ tham quan và dành thêm thời gian để trải nghiệm.", "10/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Chợ đêm", "Ẩm thực bản địa", R.drawable.detail_night_market_tour_card_1, ID_CHO_DEM, "Khám phá những quầy ăn vặt và nhịp sống buổi tối tại chợ đêm Sơn Trà."),
                DestinationSuggestion("Cầu Rồng", "Dạo phố buổi tối", R.drawable.detail_night_market_tour_card_2, ID_CAU_RONG, "Dạo bên sông Hàn, ngắm Cầu Rồng lên đèn và tận hưởng không khí thành phố về đêm."),
                DestinationSuggestion("Mì Quảng", "Khám phá thêm", R.drawable.detail_night_market_tour_card_3, ID_MI_QUANG, "Thưởng thức mì Quảng đậm đà và khám phá thêm hương vị địa phương.")
            ),
            heroRating = "Gợi ý",
            category = "Ẩm thực",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = ID_MIEN_TRUNG,
            name = "Miền Trung vào mùa dịu dàng",
            regionBadge = "MIỀN TRUNG · VIỆT NAM",
            image = R.drawable.detail_mien_trung_hero,
            highlights = "Biển êm · Phố cổ · Vị địa phương",
            rating = "4.8",
            match = "12 điểm đến · 8 trải nghiệm",
            description = "Phố lên đèn, biển êm và những bữa tối đậm vị địa phương. Lưu một hành trình nhẹ nhàng qua miền Trung.",
            time = "Tháng 9–11",
            duration = "3 ngày 2 đêm",
            budget = "Theo lịch trình",
            locationArea = "Đà Nẵng · Hội An",
            locationTitle = "Hành trình miền Trung",
            locationSubtitle = "12 điểm đến · 8 trải nghiệm",
            mapArea = "Miền Trung",
            mapFeature = "BIỂN",
            latitude = CoordinateData.require(ID_MIEN_TRUNG).latitude,
            longitude = CoordinateData.require(ID_MIEN_TRUNG).longitude,
            reviewCount = 126,
            reviews = listOf(
                DestinationReview("Lê Hoàng Nam", "HN", 5, "Phố cổ rất đẹp vào buổi tối, đèn lồng và sông Hoài tạo cảm giác yên bình.", "11/10/2026"),
                DestinationReview("Trần Thu Hà", "TH", 4, "Nên đến vào chiều muộn, đi bộ ven sông và thưởng thức món ăn địa phương.", "10/10/2026")
            ),
            suggestions = listOf(
                DestinationSuggestion("Hội An", "Văn hóa · Biển", R.drawable.detail_mien_trung_card_1, ID_HOI_AN, "Dạo phố cổ Hội An, khám phá văn hóa bản địa và kết hợp một buổi nghỉ bên biển."),
                DestinationSuggestion("Mỹ Khê", "Khám phá thêm", R.drawable.detail_mien_trung_card_2, ID_MY_KHE, "Tận hưởng bãi cát dài, biển êm và những buổi dạo nhẹ bên bờ Mỹ Khê."),
                DestinationSuggestion("Chợ đêm", "Ẩm thực bản địa", R.drawable.detail_mien_trung_card_3, ID_CHO_DEM, "Ghé chợ đêm để thưởng thức những món ăn địa phương và cảm nhận nhịp sống buổi tối.")
            ),
            heroRating = "Gợi ý",
            category = "Khám phá",
            areaId = "da_nang"
        )
    )

    // Điểm đến chi tiết thực sự cho ba thẻ Đà Lạt, không dùng liên kết dự phòng không liên quan.
    // Không tạo sẵn điểm/bài đánh giá: các trải nghiệm này chưa có đánh giá lưu trên thiết bị.
    private val daLatExperiences = listOf(
        DestinationSpec(
            id = ID_DA_LAT_TOWN,
            name = "Dạo phố núi Đà Lạt",
            regionBadge = "ĐÀ LẠT · LÂM ĐỒNG",
            image = R.drawable.detail_da_lat_card_1,
            highlights = "Dạo phố · Kiến trúc · Văn hóa",
            rating = "Chưa cập nhật",
            match = "Khám phá phố núi",
            description = "Đi bộ từ khu Hòa Bình qua những con dốc quanh chợ Đà Lạt, ngắm kiến trúc phố núi và ghé các hàng quán địa phương. Nên đi giày thoải mái, mang áo khoác và chú ý xe cộ khi qua đường.",
            time = "Sáng sớm hoặc chiều mát",
            duration = "1–2 giờ",
            budget = "Miễn phí",
            locationArea = "Trung tâm Đà Lạt · Lâm Đồng",
            locationTitle = "Khu Hòa Bình, Đà Lạt",
            locationSubtitle = "Khu phố đi bộ quanh chợ Đà Lạt",
            mapArea = "Đà Lạt",
            mapFeature = "PHỐ NÚI",
            latitude = CoordinateData.require(ID_DA_LAT_TOWN).latitude,
            longitude = CoordinateData.require(ID_DA_LAT_TOWN).longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = listOf(
                DestinationSuggestion("Cà phê", "Nhịp nghỉ trong xanh", R.drawable.detail_da_lat_card_2, ID_DA_LAT_COFFEE, "Nghỉ chân bên một tách cà phê giữa phố núi."),
                DestinationSuggestion("Hồ Xuân Hương", "Dạo quanh mặt hồ", R.drawable.detail_da_lat_card_3, ID_XUAN_HUONG, "Tản bộ quanh hồ ngay trung tâm Đà Lạt.")
            ),
            category = "Văn hóa",
            areaId = "da_lat"
        ),
        DestinationSpec(
            id = ID_DA_LAT_COFFEE,
            name = "Cà phê giữa phố núi",
            regionBadge = "ĐÀ LẠT · LÂM ĐỒNG",
            image = R.drawable.detail_da_lat_card_2,
            highlights = "Cà phê · Thư giãn · Không gian xanh",
            rating = "Chưa cập nhật",
            match = "Nhịp nghỉ trong xanh",
            description = "Dành một buổi nghỉ chân tại quán cà phê có không gian xanh ở Đà Lạt. Đây là gợi ý trải nghiệm, không phải một quán cụ thể; hãy chọn quán và kiểm tra địa chỉ, giờ mở cửa, thực đơn trước khi ghé.",
            time = "Theo giờ mở cửa của quán",
            duration = "1–2 giờ",
            budget = "Theo thực đơn",
            locationArea = "Đà Lạt · Lâm Đồng",
            locationTitle = "Cà phê Đà Lạt",
            locationSubtitle = "Chọn quán phù hợp trước khi khởi hành",
            mapArea = "Đà Lạt",
            mapFeature = "CÀ PHÊ",
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = listOf(
                DestinationSuggestion("Phố núi", "Dạo phố thật chậm", R.drawable.detail_da_lat_card_1, ID_DA_LAT_TOWN, "Khám phá những con dốc quanh khu Hòa Bình."),
                DestinationSuggestion("Hồ Xuân Hương", "Không khí trong lành", R.drawable.detail_da_lat_card_3, ID_XUAN_HUONG, "Thư giãn bên hồ giữa lòng thành phố.")
            ),
            category = "Ẩm thực",
            areaId = "da_lat"
        ),
        DestinationSpec(
            id = ID_XUAN_HUONG,
            name = "Hồ Xuân Hương",
            regionBadge = "ĐÀ LẠT · LÂM ĐỒNG",
            image = R.drawable.detail_da_lat_card_3,
            highlights = "Thiên nhiên · Hồ nước · Đi bộ",
            rating = "Chưa cập nhật",
            match = "Không khí trong lành",
            description = "Đón không khí trong lành bên hồ Xuân Hương, tản bộ dưới những hàng cây và ngắm nhịp sống Đà Lạt. Buổi sáng sớm hoặc chiều mát phù hợp để đi bộ; mang áo khoác và kiểm tra thời tiết trước khi đi.",
            time = "Sáng sớm hoặc chiều mát",
            duration = "1–2 giờ",
            budget = "Miễn phí",
            locationArea = "Trung tâm Đà Lạt · Lâm Đồng",
            locationTitle = "Hồ Xuân Hương",
            locationSubtitle = CoordinateData.require(ID_XUAN_HUONG).note,
            mapArea = "Đà Lạt",
            mapFeature = "HỒ",
            latitude = CoordinateData.require(ID_XUAN_HUONG).latitude,
            longitude = CoordinateData.require(ID_XUAN_HUONG).longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = listOf(
                DestinationSuggestion("Phố núi", "Dạo phố thật chậm", R.drawable.detail_da_lat_card_1, ID_DA_LAT_TOWN, "Ghé khu Hòa Bình khám phá phố núi."),
                DestinationSuggestion("Cà phê", "Nhịp nghỉ trong xanh", R.drawable.detail_da_lat_card_2, ID_DA_LAT_COFFEE, "Nghỉ chân và thưởng thức cà phê Đà Lạt.")
            ),
            category = "Thiên nhiên",
            areaId = "da_lat"
        )
    )

    val entries: List<DestinationSpec> = (originalEntries + daLatExperiences + DestinationAdapters.buildGeneratedEntries(
        (originalEntries + daLatExperiences).map { it.id }.toSet()
    )).distinctBy { it.id }

    fun find(id: String?): DestinationSpec? = if (id == null) null else entries.firstOrNull { it.id == id }

    fun get(id: String?): DestinationSpec {
        if (id == null) return requireNotNull(find(ID_DA_NANG)) { "Legacy default destination $ID_DA_NANG not found" }
        return requireNotNull(find(id)) { "Unknown destination id: $id" }
    }

    fun supports(id: String): Boolean = find(id) != null

    /** Tra cứu thông số chuẩn cho điểm dừng đã biết trong danh mục; nếu không có, dùng thông số động mà không bịa tọa độ. */
    fun fromStop(stop: TripStop, area: String, areaId: String? = null): DestinationSpec {
        val canonicalId = stop.placeId
        val point = stop.snapshotCoordinates
        if (canonicalId != null) {
            val canonical = find(canonicalId)
            if (canonical != null) return if (point == null) canonical else canonical.copy(
                latitude = point.latitude, longitude = point.longitude, hasExplicitCoordinates = true
            )
        }
        // Điểm dừng được sao chép sang chuyến đi khác vẫn giữ định danh địa điểm (yêu thích/đánh giá).
        val dynamicId = canonicalId?.takeIf { it.isNotBlank() }
            ?: if (stop.id.startsWith("custom_")) stop.id else "custom_${stop.id}"
        val costStr = if (stop.cost > 0) {
            "Từ ${String.format(Locale.US, "%,d", stop.cost).replace(',', '.')}đ"
        } else {
            "Chưa cập nhật"
        }
        val safeTime = if (stop.time.isNotBlank()) stop.time else "Chưa cập nhật"
        val safeArea = area.ifBlank { "Chưa cập nhật" }
        return DestinationSpec(
            id = dynamicId,
            name = stop.title,
            regionBadge = "$safeArea · VIỆT NAM".uppercase(Locale.ROOT),
            image = stop.image,
            highlights = stop.category.ifBlank { "Chưa cập nhật" },
            rating = "Chưa cập nhật",
            match = "Chưa cập nhật",
            description = stop.description.ifBlank { "Chưa cập nhật" },
            time = safeTime,
            duration = "Chưa cập nhật",
            budget = costStr,
            locationArea = safeArea,
            locationTitle = stop.title,
            locationSubtitle = safeArea,
            mapArea = safeArea,
            mapFeature = stop.category.uppercase(Locale.ROOT).ifBlank { "ĐIỂM ĐẾN" },
            latitude = point?.latitude,
            longitude = point?.longitude,
            hasExplicitCoordinates = point != null,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = stop.category,
            areaId = areaId?.ifBlank { null }
        )
    }

    fun resolveStop(trip: ManualTrip, stop: TripStop): DestinationSpec =
        fromStop(stop, trip.destinationName, trip.destinationId)
}
