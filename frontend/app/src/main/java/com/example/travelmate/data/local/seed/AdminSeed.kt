package com.example.travelmate.data.local.seed

import com.example.travelmate.R
import com.example.travelmate.domain.model.AdminCategory
import com.example.travelmate.domain.model.AdminDestination
import com.example.travelmate.domain.model.AdminReview
import com.example.travelmate.domain.model.AdminUser

/** Dữ liệu minh họa dành riêng cho màn hình quản trị, không lấy từ tài khoản thật. */
internal object AdminSeed {
    // Chỉ dùng chung định danh tham chiếu; các trường hiển thị và chỉnh sửa thuộc riêng bản demo.
    private val catalogIds = mapOf(
        "dest_1" to DestinationCatalog.ID_MY_KHE,
        "dest_2" to DestinationCatalog.ID_SON_TRA,
        "dest_3" to DestinationCatalog.ID_BA_NA,
        "dest_4" to DestinationCatalog.ID_HOI_AN,
        "dest_5" to DestinationCatalog.ID_MI_QUANG,
        "dest_6" to DestinationCatalog.ID_DA_LAT,
        "dest_7" to DestinationCatalog.ID_CHAM,
        "dest_8" to DestinationCatalog.ID_AN_BANG,
        "dest_9" to DestinationCatalog.ID_CAU_RONG
    )

    fun catalogId(adminId: String): String? = catalogIds[adminId]

    fun destinations() = listOf(
        AdminDestination(
            id = "dest_1",
            name = "Biển Mỹ Khê",
            city = "Đà Nẵng",
            category = "Biển",
            rating = 4.9,
            price = 0L,
            isFeaturedHome = true,
            description = "Một trong những bãi biển đẹp nhất hành tinh với bãi cát trắng mịn, nước trong xanh và sóng êm đềm.",
            address = "Võ Nguyên Giáp, Phước Mỹ, Sơn Trà, Đà Nẵng",
            latitude = 16.0592,
            longitude = 108.2458,
            imageRes = R.drawable.img_my_khe
        ),
        AdminDestination(
            id = "dest_2",
            name = "Bán đảo Sơn Trà",
            city = "Đà Nẵng",
            category = "Thiên nhiên",
            rating = 4.9,
            price = 0L,
            isFeaturedHome = true,
            description = "Lá phổi xanh của Đà Nẵng với hệ sinh thái đa dạng, đỉnh Bàn Cờ và chùa Linh Ứng uy nghiêm.",
            address = "Thọ Quang, Sơn Trà, Đà Nẵng",
            latitude = 16.1158,
            longitude = 108.2764,
            imageRes = R.drawable.img_son_tra
        ),
        AdminDestination(
            id = "dest_3",
            name = "Bà Nà Hills",
            city = "Đà Nẵng",
            category = "Thiên nhiên",
            rating = 4.7,
            price = 750000L,
            isFeaturedHome = true,
            description = "Khu du lịch trên đỉnh núi Chúa với Cầu Vàng nổi tiếng thế giới và khí hậu 4 mùa trong một ngày.",
            address = "Hòa Ninh, Hòa Vang, Đà Nẵng",
            latitude = 15.9984,
            longitude = 107.9880,
            imageRes = R.drawable.discovery_nature_ba_na
        ),
        AdminDestination(
            id = "dest_4",
            name = "Phố cổ Hội An",
            city = "Hội An",
            category = "Văn hóa",
            rating = 4.9,
            price = 80000L,
            isFeaturedHome = true,
            description = "Di sản văn hóa thế giới với những ngôi nhà cổ mái ngói rêu phong, đèn lồng lung linh và dòng sông Hoài thơ mộng.",
            address = "Minh An, Hội An, Quảng Nam",
            latitude = 15.8801,
            longitude = 108.3380,
            imageRes = R.drawable.img_hoi_an
        ),
        AdminDestination(
            id = "dest_5",
            name = "Mì Quảng Bà Mua",
            city = "Đà Nẵng",
            category = "Ẩm thực",
            rating = 4.8,
            price = 45000L,
            isFeaturedHome = true,
            description = "Món ăn đặc sản đậm đà hương vị xứ Quảng với nước dùng thanh ngọt, bánh tráng nướng giòn rụm và rau sống tươi ngon.",
            address = "19 Trần Bình Trọng, Hải Châu, Đà Nẵng",
            latitude = 16.0655,
            longitude = 108.2190,
            imageRes = R.drawable.img_mi_quang
        ),
        AdminDestination(
            id = "dest_6",
            name = "Đà Lạt",
            city = "Đà Lạt",
            category = "Thiên nhiên",
            rating = 4.8,
            price = 220000L,
            isFeaturedHome = true,
            description = "Thành phố ngàn hoa với không khí se lạnh, những đồi thông bạt ngàn và cảnh quan thơ mộng say đắm lòng người.",
            address = "Thành phố Đà Lạt, Lâm Đồng",
            latitude = 11.9404,
            longitude = 108.4583,
            imageRes = R.drawable.img_da_lat
        ),
        AdminDestination(
            id = "dest_7",
            name = "Bảo tàng Chăm",
            city = "Đà Nẵng",
            category = "Văn hóa",
            rating = 4.7,
            price = 60000L,
            isFeaturedHome = true,
            description = "Nơi lưu giữ bộ sưu tập hiện vật điêu khắc Chăm Pa quy mô nhất thế giới với niên đại từ thế kỷ thứ 7 đến 15.",
            address = "Số 02 2 Tháng 9, Bình Hiên, Hải Châu, Đà Nẵng",
            latitude = 16.0601,
            longitude = 108.2235,
            imageRes = R.drawable.discovery_culture_cham
        ),
        AdminDestination(
            id = "dest_8",
            name = "Biển An Bàng",
            city = "Hội An",
            category = "Biển",
            rating = 4.8,
            price = 120000L,
            isFeaturedHome = true,
            description = "Bãi biển yên bình giữ trọn nét hoang sơ, làn nước biển trong vắt và nhiều quán cà phê phong cách nhiệt đới.",
            address = "Cẩm An, Hội An, Quảng Nam",
            latitude = 15.9189,
            longitude = 108.3364,
            imageRes = R.drawable.discovery_trend_anbang
        ),
        AdminDestination(
            id = "dest_9",
            name = "Cầu Rồng",
            city = "Đà Nẵng",
            category = "Văn hóa",
            rating = 0.0,
            price = 0L,
            isFeaturedHome = true,
            description = "Biểu tượng hiện đại của thành phố Đà Nẵng với kiến trúc rồng thép vươn ra biển Đông, có màn phun lửa và phun nước cuối tuần.",
            address = "Nguyễn Văn Linh, Phước Ninh, Hải Châu, Đà Nẵng",
            latitude = 16.0611,
            longitude = 108.2272,
            imageRes = R.drawable.img_da_nang
        )
    )

    fun categories() = listOf(
        AdminCategory("cat_1", "Biển", "beach", 2),
        AdminCategory("cat_2", "Thiên nhiên", "nature", 3),
        AdminCategory("cat_3", "Ẩm thực", "food", 1),
        AdminCategory("cat_4", "Văn hóa", "culture", 2),
        AdminCategory("cat_5", "Thành phố", "city", 0)
    )

    fun users() = listOf(
        AdminUser(
            id = "usr_1",
            name = "Nguyễn Minh Anh",
            email = "minhanh@example.com",
            phone = "0901 234 567",
            role = "Người dùng",
            status = "Hoạt động",
            createdAt = "12/09/2026",
            avatarLetters = "MA"
        ),
        AdminUser(
            id = "usr_2",
            name = "Lê Hoàng Nam",
            email = "hoangnam@example.com",
            phone = "0912 345 678",
            role = "Người dùng",
            status = "Hoạt động",
            createdAt = "15/09/2026",
            avatarLetters = "HN"
        ),
        AdminUser(
            id = "usr_3",
            name = "Trần Thu Hà",
            email = "thuha@example.com",
            phone = "0987 654 321",
            role = "Người dùng",
            status = "Đã khóa",
            createdAt = "18/09/2026",
            avatarLetters = "TH"
        ),
        AdminUser(
            id = "usr_4",
            name = "Phạm Gia Bảo",
            email = "giabao@example.com",
            phone = "0933 112 233",
            role = "Người dùng",
            status = "Hoạt động",
            createdAt = "20/09/2026",
            avatarLetters = "GB"
        ),
        AdminUser(
            id = "usr_5",
            name = "Trần Lan Ngọc",
            email = "lanngoc@example.com",
            phone = "0977 889 900",
            role = "Người dùng",
            status = "Hoạt động",
            createdAt = "24/09/2026",
            avatarLetters = "LN"
        ),
        AdminUser(
            id = "usr_6",
            name = "Quản trị viên TravelMate",
            email = "admin@travelmate.vn",
            phone = "0900 000 001",
            role = "Quản trị viên",
            status = "Hoạt động",
            createdAt = "01/09/2026",
            avatarLetters = "AD"
        )
    )

    fun reviews() = listOf(
        AdminReview(
            id = "rev_1",
            authorName = "Nguyễn Minh Anh",
            date = "27/09/2026",
            destinationName = "Biển Mỹ Khê",
            rating = 5,
            content = "Biển sạch, dễ di chuyển. Buổi sáng khá yên tĩnh và phù hợp đi dạo.",
            status = "Hợp lệ",
            reportReason = null
        ),
        AdminReview(
            id = "rev_2",
            authorName = "Lê Hoàng Nam",
            date = "25/09/2026",
            destinationName = "Bán đảo Sơn Trà",
            rating = 4,
            content = "Cảnh đẹp nhưng đường lên một số đoạn khá dốc. Nên kiểm tra thời tiết trước khi đi.",
            status = "Hợp lệ",
            reportReason = null
        ),
        AdminReview(
            id = "rev_3",
            authorName = "Trần Thu Hà",
            date = "22/09/2026",
            destinationName = "Phố cổ Hội An",
            rating = 3,
            content = "Nội dung đang chờ quản trị viên kiểm tra sau phản ánh của người dùng.",
            status = "Bị báo cáo",
            reportReason = "Lý do: nội dung không liên quan đến địa điểm"
        )
    )

    fun accountGrowth(): List<Pair<String, Int>> = listOf(
        "01" to 1,
        "05" to 1,
        "10" to 2,
        "15" to 2,
        "20" to 3,
        "25" to 3,
        "30" to 4
    )
}
