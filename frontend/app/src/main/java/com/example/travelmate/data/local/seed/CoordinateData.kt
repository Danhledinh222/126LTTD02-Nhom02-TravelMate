package com.example.travelmate.data.local.seed

/**
 * Mốc bản đồ chỉ được tra theo ID địa điểm chuẩn đã có. Không so khớp tiêu đề, mã hóa địa lý,
 * dùng tọa độ thành phố làm phương án dự phòng, hoặc phụ thuộc vào singleton danh mục (sẽ gây vòng phụ thuộc).
 *
 * Đây là các điểm đại diện, KHÔNG phải lối vào, điểm hẹn hay tuyến đường đã xác minh.
 * Giữ nguyên độ chính xác của nguồn; thêm chữ số thập phân không đồng nghĩa với tọa độ chính xác đến lối vào.
 * Các tham chiếu danh mục hiện có được ghi rõ là dữ liệu cũ, không phải cơ sở kinh doanh mới được xác minh.
 * Xem docs/COORDINATE_DATA.md để biết nguồn, giới hạn và những điểm dừng cố ý không gắn ghim.
 */
object CoordinateData {
    data class Coordinate(
        val latitude: Double,
        val longitude: Double,
        val source: String,
        val note: String
    )

    /** ID không xác định và điểm dừng chung chung/chưa xác minh vẫn là null; không lấy thành phố của chuyến đi thay thế. */
    fun lookup(placeId: String): Coordinate? = coordinates[placeId]

    /** Dành cho bản ghi danh mục tĩnh có mô hình dữ liệu yêu cầu tọa độ. */
    fun require(placeId: String): Coordinate = requireNotNull(lookup(placeId)) {
        "No curated coordinate for $placeId"
    }

    private const val LEGACY = "TravelMate existing catalog reference; not independently reverified"
    private const val DA_NANG = "https://en.wikivoyage.org/w/index.php?title=Da_Nang&oldid=5413233"
    // Các điểm OSM do đợt kiểm tra tọa độ cung cấp, không phải kết quả mã hóa địa lý qua mạng bổ sung.
    private const val OSM = "OpenStreetMap/Nominatim feature point supplied in coordinate audit"

    private val myKhe = Coordinate(
        16.0606, 108.2470, "Existing Mỹ Khê beach anchor; https://en.wikivoyage.org/wiki/Da_Nang#Beaches",
        "Mốc tham khảo khu vực biển Mỹ Khê, không phải cổng vào"
    )
    private val xuanHuong = Coordinate(
        11.94508, 108.44872, "$OSM: Hồ Xuân Hương",
        "Mốc tham khảo hồ Xuân Hương, không phải lối xuống hồ"
    )
    private val sonTraMarket = Coordinate(
        16.06188, 108.23168, "$DA_NANG#Markets_and_night_markets: Son Tra Night Market",
        "Mốc chợ đêm Sơn Trà, không phải điểm hẹn tour hay điểm xem cầu phun lửa"
    )
    private val daLatMarket = Coordinate(
        11.94344, 108.43718, "$OSM: Chợ Đà Lạt",
        "Mốc khu chợ Đà Lạt, không phải một quầy ăn cụ thể"
    )

    private val coordinates: Map<String, Coordinate> = mapOf(
        // Sửa thẻ ven biển Đà Nẵng trước đây bị ghim gần sân bay.
        "da_nang" to myKhe,
        "my_khe" to myKhe,
        "son_tra" to Coordinate(16.1159, 108.2734, LEGACY, "Mốc khu vực bán đảo Sơn Trà"),
        "mi_quang" to Coordinate(16.0595, 108.2179, LEGACY, "Mốc cũ; cần xác nhận chi nhánh Bà Mua trước khi đi"),
        "ngu_hanh_son" to Coordinate(16.00333, 108.2637, "$DA_NANG#See: Marble Mountains", "Mốc danh thắng Ngũ Hành Sơn, không phải cổng vào"),
        "cho_han" to Coordinate(16.06823, 108.22432, "$DA_NANG#Markets_and_night_markets: Han Market", "Mốc khu chợ Hàn, không phải một cửa vào cụ thể"),
        "cau_rong" to Coordinate(16.061111, 108.226667, "$DA_NANG#See: Dragon Bridge", "Mốc trên cầu Rồng, không phải điểm dừng xe hay điểm xem biểu diễn"),
        "cham" to Coordinate(16.06006, 108.22307, "$DA_NANG#See: Museum of Cham Sculpture", "Mốc bảo tàng, không phải cổng vào đã xác nhận"),
        // Chỉ giữ mốc trong khu vực bãi biển: không ngụ ý có đơn vị tổ chức SUP hay điểm xuất phát.
        "sup_sunrise" to myKhe.copy(note = "Mốc khu vực Mỹ Khê; xác nhận điểm hẹn với đơn vị SUP"),
        "sup" to myKhe.copy(note = "Mốc khu vực Mỹ Khê; xác nhận điểm hẹn với đơn vị SUP"),
        "cho_dem" to sonTraMarket,
        "night_market_tour" to sonTraMarket,
        "ba_na" to Coordinate(15.9954, 107.9965, LEGACY, "Mốc khu tham quan trên núi, không phải ga cáp treo"),
        "banh_xeo" to Coordinate(16.0597, 108.2168, LEGACY, "Mốc quán từ danh mục cũ; xác nhận địa chỉ trước khi đi"),
        "nam_danh" to Coordinate(16.0871, 108.2402, LEGACY, "Mốc quán từ danh mục cũ; xác nhận địa chỉ trước khi đi"),
        "mien_trung" to Coordinate(15.98, 108.3, LEGACY, "Mốc vùng trong danh mục cũ, không phải điểm hẹn của hành trình"),
        "hoi_an" to Coordinate(15.8801, 108.3380, LEGACY, "Mốc khu vực Hội An, không phải cổng vào phố cổ"),
        "an_bang" to Coordinate(15.9147, 108.3393, LEGACY, "Mốc khu vực biển An Bàng"),
        "a_o_show" to Coordinate(15.8758, 108.3278, LEGACY, "Mốc từ danh mục cũ; xác nhận nhà hát theo vé"),
        "thanh_ha" to Coordinate(15.8843, 108.3069, LEGACY, "Mốc khu vực làng gốm Thanh Hà"),
        "da_lat" to Coordinate(11.9404, 108.4583, LEGACY, "Mốc khu vực Đà Lạt từ danh mục cũ"),
        "da_lat_town" to Coordinate(11.9425, 108.4365, LEGACY, "Mốc khu Hòa Bình, không phải một tuyến đi bộ cố định"),
        "xuan_huong" to xuanHuong,
        // da_lat_coffee là gợi ý trải nghiệm, không phải quán cà phê có tên: cố ý không gắn tọa độ.
        "nha_trang" to Coordinate(12.2388, 109.1967, LEGACY, "Mốc khu vực Nha Trang, không phải bến hay điểm hẹn tour lặn"),
        "mang_den" to Coordinate(14.6106, 108.2928, LEGACY, "Mốc khu vực Măng Đen, không phải một khu cắm trại cụ thể"),
        "phu_quoc" to Coordinate(10.2167, 103.9667, "https://en.wikivoyage.org/w/index.php?title=Phu_Quoc&oldid=5425692", "Mốc đại diện Phú Quốc tại khu Dương Đông, không phải toàn đảo hay điểm đón"),
        "sapa" to Coordinate(22.33556, 103.84194, "https://en.wikipedia.org/wiki/Sa_Pa", "Mốc khu trung tâm Sa Pa, không phải điểm xuất phát trekking"),

        // Trải nghiệm mẫu kết hợp giữ ID hiện có và dùng một địa danh có tên làm mốc.
        "trip_hue_da_nang_0" to Coordinate(16.46972, 107.57778, "https://en.wikipedia.org/wiki/Imperial_City_of_Hu%E1%BA%BF", "Mốc Đại Nội Huế, không phải toàn bộ quần thể di tích hay cổng vào"),
        // trip_hue_da_nang_1: chưa xác nhận được địa chỉ kinh doanh của Mụ Rơi nên cố ý không gắn tọa độ.
        "trip_hue_da_nang_2" to Coordinate(16.200, 108.133, "https://en.wikipedia.org/wiki/Hai_Van_Pass", "Mốc đèo Hải Vân, không phải Lăng Cô hay trung điểm hành trình"),
        "trip_hue_da_nang_4" to Coordinate(16.10032, 108.27799, "$DA_NANG#See: Linh Ung Temple", "Mốc chùa Linh Ứng Bãi Bụt, không phải toàn bán đảo hay điểm đỗ xe"),
        "trip_hue_da_nang_5" to sonTraMarket,
        "trip_quy_nhon_1" to Coordinate(13.8684773, 109.1329358, "https://vi.wikipedia.org/wiki/Th%C3%A1p_B%C3%A1nh_%C3%8Dt", "Mốc quần thể tháp Bánh Ít, không phải cổng vào"),

        // Đà Lạt: giữ các định danh trip_* đã tạo ngay cả khi địa danh có thẻ khác.
        "trip_da_lat_0" to xuanHuong,
        "trip_da_lat_1" to Coordinate(11.95028, 108.44994, "$OSM: Vườn hoa Đà Lạt", "Mốc vườn hoa thành phố, không phải cổng vào"),
        "trip_da_lat_2" to daLatMarket,
        "trip_da_lat_3" to Coordinate(11.89080, 108.42508, "$OSM: Hồ Tuyền Lâm", "Mốc hồ Tuyền Lâm; chưa xác định lối vào rừng thông hay tuyến đi bộ"),
        "trip_da_lat_4" to Coordinate(12.02651, 108.36266, "$OSM: Làng Cù Lần", "Mốc làng Cù Lần, không phải cổng vào"),
        "trip_da_lat_6" to daLatMarket,
        "trip_da_lat_7" to Coordinate(12.04726, 108.44058, "$OSM: Lang Biang", "Mốc núi Lang Biang, không phải điểm xuất phát leo núi"),

        "trip_nha_trang_1" to Coordinate(12.26528, 109.19556, "https://vi.wikipedia.org/wiki/Po_Nagar", "Mốc quần thể tháp Bà Ponagar, không phải cổng vào"),
        "trip_nha_trang_2" to Coordinate(12.25533, 109.19166, "$OSM: Chợ Đầm", "Mốc khu chợ Đầm, không phải một quầy ăn cụ thể"),
        "trip_nha_trang_3" to Coordinate(12.05001, 109.20828, "$OSM: Bãi Dài Cam Ranh", "Mốc khu vực Bãi Dài Cam Ranh, không phải lối xuống biển"),
        // Tâm hình học của Hòn Tre KHÔNG phải tọa độ của Vinpearl/VinWonders (trip_nha_trang_4).
        "trip_nha_trang_6" to Coordinate(12.16669, 109.30494, "$OSM: Hòn Mun", "Mốc đảo Hòn Mun, không phải bến tàu hay điểm lặn được phép"),

        "trip_phu_quoc_0" to Coordinate(10.05247, 104.03519, "$OSM: Bãi Sao", "Mốc khu vực Bãi Sao, không phải lối xuống biển"),
        "trip_phu_quoc_1" to Coordinate(10.17634, 104.03263, "$OSM: Hàm Ninh", "Mốc khu Hàm Ninh, không phải một quán hải sản cụ thể"),
        "trip_phu_quoc_2" to Coordinate(10.32830, 104.02464, "$OSM: Vườn Quốc gia Phú Quốc", "Tâm đại diện vườn quốc gia, không phải cổng vào hay tuyến trekking"),
        "trip_phu_quoc_3" to Coordinate(10.21630, 103.96058, "$OSM: Chợ đêm Dinh Cậu", "Mốc khu chợ đêm, không phải một quầy hàng cụ thể"),
        "trip_phu_quoc_4" to Coordinate(10.21722, 103.95643, "$OSM: Dinh Cậu", "Mốc Dinh Cậu, không phải bãi đỗ xe"),

        "trip_hoi_an_3" to Coordinate(15.87682, 108.33134, "$OSM: Chợ Hội An", "Mốc chợ Hội An, không phải một quầy hàng cụ thể"),
        "trip_hoi_an_7" to Coordinate(15.87715, 108.32600, "$OSM: Chùa Cầu", "Mốc Chùa Cầu, không phải một cửa vào cụ thể"),
        "trip_sapa_3" to Coordinate(22.303333, 103.775, "https://en.wikivoyage.org/w/index.php?title=Sa_Pa&oldid=5426945#Do: Phan Si Păng", "Mốc đỉnh Fansipan, không phải ga lên cáp treo hay điểm xuất phát"),
        // Các điểm dừng Sa Pa khác, hàng quán/đơn vị không rõ tên và địa điểm tùy chỉnh không xác định vẫn là null.
    )
}
