package com.example.travelmate.data.local.seed

import com.example.travelmate.R
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.local.seed.CoordinateData
import java.text.Normalizer
import java.util.Locale

import com.example.travelmate.domain.model.*

/** Gợi ý cục bộ được chọn lọc, không phản ánh tình trạng khả dụng hay khoảng cách thực tế tới người dùng. */
object DiscoveryCatalog {
    val categories = listOf(
        DiscoveryCategory(0, "Biển", "Nắng đẹp, cát mềm và những trải nghiệm xanh trong đang chờ bạn.",
            "Tìm bãi biển, hoạt động...", R.drawable.ic_beach,
            listOf("Bãi biển", "Hoàng hôn", "Thể thao nước"), listOf(
                DiscoveryPlace("my_khe", "Biển Mỹ Khê", "Miễn phí", "Đà Nẵng", "Bãi biển · Ngắm hoàng hôn", "4.9", R.drawable.discovery_beach_my_khe, "96% hợp với bạn", setOf(0, 1), CoordinateData.require("my_khe").latitude, CoordinateData.require("my_khe").longitude, "Dạo bộ trên bờ cát, tắm biển và ngắm hoàng hôn. Gợi ý đi sớm, tuân thủ hướng dẫn cứu hộ và chỉ bơi trong khu vực an toàn."),
                DiscoveryPlace("an_bang", "Biển An Bàng", "Từ 120k", "Hội An · Quảng Nam", "Thư giãn · Beach club", "4.8", R.drawable.discovery_beach_an_bang, "92% hợp với bạn", setOf(0, 1), CoordinateData.require("an_bang").latitude, CoordinateData.require("an_bang").longitude, "Một buổi thư giãn bên biển Hội An, kết hợp quán nhỏ và beach club. Giá tham khảo là chi phí dịch vụ, không phải vé vào bãi biển."),
                DiscoveryPlace("nha_trang", "Vịnh Nha Trang", "Từ 350k", "Khánh Hòa", "Vịnh biển · Lặn ngắm san hô", "4.8", R.drawable.discovery_beach_nha_trang, "90% hợp với bạn", setOf(0, 2), CoordinateData.require("nha_trang").latitude, CoordinateData.require("nha_trang").longitude, "Khám phá vịnh và trải nghiệm lặn ngắm san hô cùng đơn vị được cấp phép. Không chạm hoặc làm hỏng san hô; lịch hoạt động phụ thuộc thời tiết."),
                DiscoveryPlace("sup", "SUP lúc hoàng hôn", "Từ 280k", "Mỹ Khê · Đà Nẵng", "Thể thao nước · 90 phút", "4.9", R.drawable.discovery_beach_sup, "95% hợp với bạn", setOf(1, 2), CoordinateData.require("sup").latitude, CoordinateData.require("sup").longitude, "Gợi ý chèo SUP buổi chiều với áo phao và người hướng dẫn. Bản đồ chỉ đánh dấu khu vực Mỹ Khê, chưa xác nhận điểm hẹn hay đơn vị tổ chức. Giá và lịch hoạt động mang tính tham khảo; ứng dụng chưa hỗ trợ đặt chỗ trực tiếp.")
            ), listOf(
                DiscoveryExperience("Tắm biển", "06:00–18:00", R.drawable.ic_beach, "Chọn khu vực có cứu hộ, kiểm tra cờ báo và không xuống nước khi biển động.", 0),
                DiscoveryExperience("Hoàng hôn", "Đẹp nhất 17:30", R.drawable.ic_sun, "Mang theo máy ảnh và đến trước giờ hoàng hôn khoảng 30 phút để chọn vị trí.", 1),
                DiscoveryExperience("Thể thao", "12 trải nghiệm", R.drawable.ic_beach, "Gợi ý chèo SUP, lặn ngắm san hô và các hoạt động thể thao biển hấp dẫn.", 2)
            ), "Mỹ Khê ít đông hơn trước 7 giờ sáng — lưu lại cho lịch trình ngày mai."),
        DiscoveryCategory(1, "Thiên nhiên", "Đi giữa rừng xanh, săn mây và tìm lại nhịp thở thật chậm.",
            "Tìm cung đường, điểm cắm trại...", R.drawable.ic_mountain,
            listOf("Ngắm cảnh", "Săn mây", "Cắm trại"), listOf(
                DiscoveryPlace("son_tra", "Bán đảo Sơn Trà", "Miễn phí", "Đà Nẵng", "Rừng nguyên sinh · Ngắm cảnh", "4.9", R.drawable.discovery_nature_son_tra, "94% hợp với bạn", setOf(0), CoordinateData.require("son_tra").latitude, CoordinateData.require("son_tra").longitude, "Gợi ý khám phá cảnh rừng và biển của Sơn Trà vào buổi sáng. Tuân thủ khu vực được phép tham quan, không cho động vật hoang dã ăn."),
                DiscoveryPlace("ba_na", "Bà Nà Hills", "Từ 750k", "Hòa Vang · Đà Nẵng", "Núi · Cáp treo · Ngắm cảnh", "4.7", R.drawable.discovery_nature_ba_na, "91% hợp với bạn", setOf(0, 1), CoordinateData.require("ba_na").latitude, CoordinateData.require("ba_na").longitude, "Cáp treo, cảnh núi và điểm tham quan trên cao. Giá mang tính tham khảo; vui lòng kiểm tra giá vé và giờ mở cửa chính thức trước khi đi."),
                DiscoveryPlace("da_lat", "Đà Lạt", "Từ 220k", "Lâm Đồng", "Thông reo · Săn mây", "4.8", R.drawable.discovery_nature_da_lat, "93% hợp với bạn", setOf(1), CoordinateData.require("da_lat").latitude, CoordinateData.require("da_lat").longitude, "Dạo giữa rừng thông và đón bình minh. Mang áo ấm, kiểm tra thời tiết và lựa chọn cung đường phù hợp với sức khỏe."),
                DiscoveryPlace("mang_den", "Cắm trại Măng Đen", "Từ 690k", "Kon Tum", "Cắm trại · 2 ngày 1 đêm", "4.8", R.drawable.discovery_nature_mang_den, "92% hợp với bạn", setOf(2), CoordinateData.require("mang_den").latitude, CoordinateData.require("mang_den").longitude, "Một gợi ý nghỉ giữa thiên nhiên trong hai ngày. Cắm trại tại khu vực được phép, mang rác về và tránh đốt lửa khi có nguy cơ cháy rừng.")
            ), listOf(
                DiscoveryExperience("Trekking", "Chuẩn bị trước khi đi", R.drawable.ic_mountain, "Chọn cung đường vừa sức, mang theo đủ nước uống và nên đi cùng người có kinh nghiệm."),
                DiscoveryExperience("Săn mây", "Đón bình minh", R.drawable.ic_mountain, "Gợi ý đón bình minh và săn mây từ các điểm có lối đi an toàn.", 1),
                DiscoveryExperience("Cắm trại", "6 khu an toàn", R.drawable.ic_mountain, "Nên liên hệ ban quản lý khu cắm trại để xác nhận điều kiện thời tiết và an toàn thực tế trước khi khởi hành.", 2)
            ), "Sơn Trà đẹp nhất từ 5:30–8:00; mang áo khoác nhẹ và giày bám tốt."),
        DiscoveryCategory(2, "Ẩm thực", "Theo hương vị bản địa, từ quán nhỏ lâu năm đến chợ đêm náo nhiệt.",
            "Tìm món ngon, khu ẩm thực...", R.drawable.ic_food,
            listOf("Món địa phương", "Dưới 200k", "Quán lâu năm"), listOf(
                DiscoveryPlace("mi_quang", "Mì Quảng Bà Mua", "Từ 45k", "Hải Châu · Đà Nẵng", "Món địa phương · Quán lâu năm", "4.8", R.drawable.discovery_food_mi_quang, "97% hợp khẩu vị", setOf(0, 1, 2), CoordinateData.require("mi_quang").latitude, CoordinateData.require("mi_quang").longitude, "Gợi ý thưởng thức mì Quảng với rau sống và bánh tráng. Báo trước dị ứng thực phẩm; địa điểm bản đồ là mốc tham khảo, hãy xác nhận chi nhánh muốn đến."),
                DiscoveryPlace("nam_danh", "Hải sản Năm Đảnh", "Từ 180k", "Sơn Trà · Đà Nẵng", "Hải sản · Quán địa phương", "4.7", R.drawable.discovery_food_nam_danh, "94% hợp khẩu vị", setOf(0, 1), CoordinateData.require("nam_danh").latitude, CoordinateData.require("nam_danh").longitude, "Gợi ý ăn hải sản cùng bạn bè và chia sẻ nhiều món. Kiểm tra giá tại quán và thông báo các dị ứng hải sản trước khi gọi món."),
                DiscoveryPlace("cho_dem", "Chợ đêm Sơn Trà", "Từ 30k", "Sơn Trà · Đà Nẵng", "Chợ đêm · Ăn vặt", "4.6", R.drawable.discovery_food_cho_dem, "92% hợp khẩu vị", setOf(0, 1), CoordinateData.require("cho_dem").latitude, CoordinateData.require("cho_dem").longitude, "Dạo chợ và thử các món ăn vặt buổi tối. Giá tham khảo cho mỗi món; chú ý bảo quản tư trang và chọn quầy ăn uống sạch sẽ."),
                DiscoveryPlace("banh_xeo", "Bánh xèo Bà Dưỡng", "Từ 70k", "Hải Châu · Đà Nẵng", "Đặc sản · Bình dân", "4.8", R.drawable.discovery_food_banh_xeo, "96% hợp khẩu vị", setOf(0, 1, 2), CoordinateData.require("banh_xeo").latitude, CoordinateData.require("banh_xeo").longitude, "Gợi ý bánh xèo, rau cuốn và nước chấm đậm đà hương vị miền Trung.")
            ), listOf(
                DiscoveryExperience("Món bản địa", "28 quán ngon", R.drawable.ic_food, "Khám phá mì Quảng, bánh xèo và những món địa phương hấp dẫn.", 0),
                DiscoveryExperience("Hải sản", "Tươi trong ngày", R.drawable.ic_food, "Tham khảo Hải sản Năm Đảnh trong danh sách; xác nhận chất lượng và giá tại quán.", query = "Năm Đảnh"),
                DiscoveryExperience("Chợ đêm", "Buổi tối", R.drawable.ic_food, "Gợi ý dạo chợ đêm Sơn Trà thưởng thức ẩm thực đường phố.", query = "chợ đêm")
            ), "Đi nhóm 3–4 người để gọi được nhiều món hơn và chia sẻ chi phí."),
        DiscoveryCategory(3, "Văn hóa", "Chạm vào ký ức miền Trung qua phố cổ, nghệ thuật và những làng nghề.",
            "Tìm di sản, bảo tàng, làng nghề...", R.drawable.ic_culture,
            listOf("Di sản", "Nghệ thuật", "Bảo tàng / Làng nghề"), listOf(
                DiscoveryPlace("hoi_an", "Phố cổ Hội An", "Từ 80k", "Quảng Nam", "Di sản UNESCO · Kiến trúc", "4.9", R.drawable.discovery_culture_hoi_an, "95% hợp với bạn", setOf(0), CoordinateData.require("hoi_an").latitude, CoordinateData.require("hoi_an").longitude, "Dạo phố cổ và tìm hiểu kiến trúc, đời sống địa phương bình yên."),
                DiscoveryPlace("cham", "Bảo tàng Điêu khắc Chăm", "Từ 60k", "Hải Châu · Đà Nẵng", "Bảo tàng · Lịch sử", "4.7", R.drawable.discovery_culture_cham, "92% hợp với bạn", setOf(0, 2), CoordinateData.require("cham").latitude, CoordinateData.require("cham").longitude, "Tìm hiểu nghệ thuật điêu khắc và lịch sử Chăm pa đặc sắc."),
                DiscoveryPlace("thanh_ha", "Làng gốm Thanh Hà", "Từ 100k", "Hội An · Quảng Nam", "Làng nghề · Workshop", "4.8", R.drawable.discovery_culture_thanh_ha, "94% hợp với bạn", setOf(0, 1, 2), CoordinateData.require("thanh_ha").latitude, CoordinateData.require("thanh_ha").longitude, "Gặp nghệ nhân và tìm hiểu quy trình làm gốm truyền thống."),
                DiscoveryPlace("a_o_show", "À Ố Show Hội An", "Từ 700k", "Phố cổ Hội An · Quảng Nam", "Nghệ thuật · Biểu diễn", "4.9", R.drawable.discovery_culture_a_o_show, "93% hợp với bạn", setOf(1), CoordinateData.require("a_o_show").latitude, CoordinateData.require("a_o_show").longitude, "Gợi ý xem nghệ thuật biểu diễn buổi tối tại Hội An.")
            ), listOf(
                DiscoveryExperience("Tham quan", "12 điểm di sản", R.drawable.ic_culture, "Tìm hiểu phố cổ và các bảo tàng di sản.", 0),
                DiscoveryExperience("Nghệ thuật", "7 trải nghiệm", R.drawable.ic_culture, "Khám phá biểu diễn và nghề gốm truyền thống.", 1),
                DiscoveryExperience("Làng nghề", "Làm gốm", R.drawable.ic_culture, "Gợi ý một buổi làm gốm tại làng gốm Thanh Hà.", query = "làng nghề")
            ), "Hội An dịu nhất sau 16:00; ở lại đến tối để ngắm phố lên đèn.")
    )

    fun category(index: Int): DiscoveryCategory = categories.getOrElse(index) { categories.first() }

    // Khởi tạo trễ để tránh vòng phụ thuộc: DestinationCatalog tạo một số mục chuẩn từ các danh mục.
    // Đặt các thẻ chọn lọc lên trước, sau đó thêm mọi địa điểm chuẩn khác với siêu dữ liệu thực.
    val globalPlaces: List<DiscoveryPlace> by lazy {
        val curated = categories.flatMap { it.places }
        val existing = curated.map { it.id }.toSet()
        curated + DestinationCatalog.entries.filter { it.id !in existing }.map { spec ->
            DiscoveryPlace(
                spec.id, spec.name, spec.budget, spec.locationArea,
                listOf(spec.category, spec.highlights).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                spec.rating, spec.image, spec.match, emptySet(), spec.latitude, spec.longitude, spec.description
            )
        }
    }

    private val globalSearchText: Map<String, String> by lazy {
        val categoryLabels = categories.flatMap { group -> group.places.map { it.id to group.title } }.toMap()
        globalPlaces.associate { place -> place.id to normalize(
            "${place.name} ${place.location} ${place.type} ${place.description} ${categoryLabels[place.id].orEmpty()}"
        ) }
    }

    /** Điểm vào một thẻ tương thích ngược. -1 nghĩa là không có thẻ; thẻ 0 là bộ lọc thực. */
    fun search(category: DiscoveryCategory, query: String, filter: Int = -1): List<DiscoveryPlace> =
        search(category, query, DiscoveryFilters(tags = if (filter < 0) emptySet() else setOf(filter)))

    /** Danh mục null sẽ tìm trong mọi danh mục; các thẻ riêng của từng danh mục được chủ ý bỏ qua. */
    fun search(category: DiscoveryCategory?, query: String, filters: DiscoveryFilters): List<DiscoveryPlace> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        val source = category?.places ?: globalPlaces
        val results = source.filter { place ->
            val cost = parsePriceVnd(place.price)
            val text = if (category == null) globalSearchText.getValue(place.id)
                else normalize("${place.name} ${place.location} ${place.type} ${place.description} ${category.title}")
            (category == null || filters.tags.all { it in place.tags }) &&
                (!filters.freeOnly || cost == 0L) &&
                (filters.maxCostVnd == null || (cost != null && cost <= filters.maxCostVnd)) &&
                (filters.minRating == null || (parseRating(place.rating)?.let { it >= filters.minRating } == true)) &&
                words.all { it in text }
        }.distinctBy { it.id }
        // Sắp xếp ổn định giữ thứ tự chọn lọc khi giá trị bằng nhau. Giá/mức đánh giá chưa biết xếp cuối.
        return when (filters.sort) {
            DiscoverySort.RECOMMENDED -> results
            DiscoverySort.RATING -> results.sortedByDescending { parseRating(it.rating) ?: Double.NEGATIVE_INFINITY }
            DiscoverySort.COST_ASCENDING -> results.sortedWith(compareBy<DiscoveryPlace> { parsePriceVnd(it.price) == null }
                .thenBy { parsePriceVnd(it.price) ?: Long.MAX_VALUE })
        }
    }

    fun searchAll(query: String, filters: DiscoveryFilters = DiscoveryFilters()): List<DiscoveryPlace> =
        search(null, query, filters)

    /** Giá niêm yết thấp nhất tính bằng VND, không tự đoán giá thiếu là 0. */
    fun parsePriceVnd(price: String): Long? {
        val text = normalize(price)
        if (text == "mien phi" || text == "free") return 0L
        val raw = Normalizer.normalize(price.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace('đ', 'd').replace('₫', 'd')
            .replace(Regex("\\s+"), " ").trim()
        val match = Regex("^(?:tu\\s+)?(\\d[\\d., ]*)\\s*(k|nghin|ngan|trieu|tr|vnd|d)?(?=\\s|/|$|[-–])").find(raw) ?: return null
        val unit = match.groupValues[2]
        val number = match.groupValues[1].trim()
        val value = if (unit in setOf("k", "nghin", "ngan", "trieu", "tr")) {
            number.replace(" ", "").replace(',', '.').toDoubleOrNull()
        } else number.replace(Regex("[., ]"), "").toDoubleOrNull()
        val multiplier = when (unit) { "k", "nghin", "ngan" -> 1_000; "trieu", "tr" -> 1_000_000; else -> 1 }
        return value?.times(multiplier)?.takeIf { it.isFinite() && it >= 0 && it < Long.MAX_VALUE.toDouble() }?.toLong()
    }

    fun parseRating(rating: String): Double? = rating.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..5.0 }

    fun inferCategory(query: String, fallback: Int = 0): Int {
        if (query.isBlank()) return category(fallback).index
        val cleaned = normalize(query)
        val labelMatch = categories.firstOrNull { normalize(it.title) == cleaned }
        if (labelMatch != null) return labelMatch.index
        val matches = categories.map { it to search(it, query).size }
        return matches.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first?.index ?: category(fallback).index
    }

    internal fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val strippedAccents = decomposed.replace(Regex("\\p{M}+"), "").replace('đ', 'd')
        // Thay dấu câu bằng khoảng trắng để hỗ trợ truy vấn như "hoang-hon" hoặc "À, Ố"
        return strippedAccents.replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
