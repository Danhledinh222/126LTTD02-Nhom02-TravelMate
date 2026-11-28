package com.example.travelmate.ui.profile

import com.example.travelmate.ui.MainActivity
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.TravelPlace
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.review.WriteReviewSheet
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.example.travelmate.ui.trip.ManualTripActivity
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.trip.TripScreenRefresh
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.data.local.seed.TripCatalog
import com.example.travelmate.core.util.TripDates

/** Các bộ sưu tập hồ sơ dựa trên tùy chọn địa điểm đã có, dùng chung trên thiết bị. */
class ProfileCollectionActivity : AppCompatActivity() {
    private lateinit var ui: ProfileUi
    private lateinit var destinationRepository: DestinationRepository
    private lateinit var reviewRepository: ReviewRepository
    private val tripRepository: TripRepository get() = TripRepository.from(this)
    private var boundScopeKey: String? = null
    private var page = PAGE_SAVED
    private val tripRefresher = TripScreenRefresh()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ProfileUi(this)
        destinationRepository = DestinationRepository.from(this)
        reviewRepository = ReviewRepository.from(this)
        boundScopeKey = savedInstanceState?.getString("bound_scope_key") ?: tripRepository.storageScopeKey
        if (savedInstanceState != null && (!tripRepository.isScopeCurrent() || boundScopeKey != tripRepository.storageScopeKey)) {
            finish()
            return
        }
        page = (savedInstanceState?.getString(KEY_PAGE) ?: intent.getStringExtra(EXTRA_PAGE))
            ?.takeIf { it in PAGES } ?: PAGE_SAVED
        attachReviewCallback()
        render()
    }

    override fun onResume() {
        super.onResume()
        if (!tripRepository.isScopeCurrent() || boundScopeKey != tripRepository.storageScopeKey) {
            finish()
            return
        }
        // Mục yêu thích, lượt ghé thăm và đánh giá có thể đã thay đổi trên màn hình địa điểm.
        if (page == PAGE_TRIPS) {
            tripRefresher.refresh(this) {
                if (!isFinishing && !isDestroyed) render()
            }
        } else {
            render()
        }
        attachReviewCallback()
    }

    override fun onDestroy() {
        tripRefresher.invalidate()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("bound_scope_key", boundScopeKey)
        outState.putString(KEY_PAGE, page)
        super.onSaveInstanceState(outState)
    }

    private fun render() {
        val content = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(28))
        }
        val title = when (page) {
            PAGE_WISHLIST -> {
                showWishlist(content)
                "Những nơi muốn đến"
            }
            PAGE_VISITED -> {
                showVisited(content)
                "Địa điểm đã ghé"
            }
            PAGE_REVIEWS -> {
                showReviews(content)
                "Đánh giá của tôi"
            }
            PAGE_FOOTPRINTS -> {
                showFootprints(content)
                "Dấu chân của bạn"
            }
            PAGE_TRIPS -> {
                showTrips(content)
                "Chuyến đi của tôi"
            }
            else -> {
                showSaved(content)
                "Danh sách yêu thích"
            }
        }
        ui.mount(title, content)
    }

    private fun showSaved(content: LinearLayout) {
        subtitle(content, "Những nơi bạn muốn khám phá")
        val places = destinationRepository.saved()
        banner(content, places.size, "Bộ sưu tập yêu thích", "Lưu cảm hứng cho chuyến đi tiếp theo")
        section(content, "Địa điểm đã lưu", places.size)
        if (places.isEmpty()) {
            emptyState(content, "Chưa có địa điểm yêu thích", "Chạm vào trái tim ở một địa điểm để lưu cảm hứng cho hành trình tiếp theo.")
        } else {
            places.forEach { addPlaceRow(content, it) }
            link(content, "Xem những nơi muốn đến") { openCollection(PAGE_WISHLIST) }
        }
        localNote(content)
    }

    private fun showWishlist(content: LinearLayout) {
        subtitle(content, "Bộ sưu tập đã lưu · TravelMate")
        val places = destinationRepository.saved()
        section(content, "Cảm hứng cho chuyến đi", places.size)
        if (places.isEmpty()) {
            emptyState(content, "Bộ sưu tập đang chờ bạn", "Lưu những địa điểm bạn yêu thích khi khám phá TravelMate. Chúng sẽ xuất hiện ở đây.")
        } else {
            places.forEach { addPlaceRow(content, it, large = true) }
        }
        ui.addGap(content, 8)
        content.addView(ui.text("Tự chọn điểm dừng trong trình tạo chuyến đi; các địa điểm đã lưu không được tự động thêm vào lịch trình.", 13f, color = MUTED), fullWidth())
        ui.addGap(content, 12)
        content.addView(ui.action("Tạo chuyến đi thủ công") { createTrip() }, fullWidth())
        link(content, "Xem chuyến đi đã lưu") { openCollection(PAGE_TRIPS) }
        localNote(content)
    }

    private fun showVisited(content: LinearLayout) {
        subtitle(content, "Những nơi bạn đã đánh dấu là đã ghé")
        val places = destinationRepository.visited()
        banner(content, places.size, "Những điểm dừng đáng nhớ", "Lưu lại những nơi bạn đã khám phá")
        section(content, "Địa điểm đã ghé", places.size)
        if (places.isEmpty()) {
            emptyState(content, "Chưa có địa điểm đã ghé", "Đánh dấu “Đã ghé” trên trang địa điểm để lưu lại dấu chân của bạn.")
        } else {
            places.forEach { addPlaceRow(content, it) }
        }
        link(content, "Xem dấu chân của bạn") { openCollection(PAGE_FOOTPRINTS) }
        localNote(content)
    }

    private fun showReviews(content: LinearLayout) {
        val reviews = reviewRepository.ownReviews()
        subtitle(content, "${reviews.size} đánh giá từ những chuyến đi của bạn.")
        if (reviews.isEmpty()) {
            emptyState(content, "Chia sẻ trải nghiệm đầu tiên", "Đánh giá của bạn sẽ xuất hiện ở đây sau khi bạn viết và lưu đánh giá trên trang địa điểm.", showExplore = false)
        } else {
            reviews.forEach { (destination, review) ->
                val card = ui.card()
                card.addView(ui.text(destination.name, 17f, true), fullWidth())
                ui.addGap(card, 8)
                val rating = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
                rating.addView(ui.text("★".repeat(review.stars.coerceIn(0, 5)), 19f, color = GOLD), LinearLayout.LayoutParams(-2, -2))
                if (review.stars < 5) {
                    rating.addView(ui.text("★".repeat((5 - review.stars).coerceIn(0, 5)), 19f, color = MUTED_STAR), LinearLayout.LayoutParams(-2, -2))
                }
                rating.contentDescription = "${review.stars} trên 5 sao"
                rating.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                for (index in 0 until rating.childCount) {
                    rating.getChildAt(index).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                card.addView(rating, fullWidth())
                ui.addGap(card, 12)
                card.addView(ui.text(review.text, 14f).apply { setLineSpacing(ui.dp(4).toFloat(), 1f) }, fullWidth())
                ui.addGap(card, 12)
                card.addView(ui.text(review.dateLabel, 12f, color = MUTED), fullWidth())
                ui.addGap(card, 8)
                val edit = linkView("Chỉnh sửa đánh giá") { editReview(destination.id) }
                card.addView(edit, fullWidth())
                card.setOnClickListener { editReview(destination.id) }
                content.addView(card, fullWidth())
                ui.addGap(content, 12)
            }
        }
        localNote(content)
        link(content, "Xem địa điểm đã ghé") { openCollection(PAGE_VISITED) }
        content.addView(ui.action("Khám phá trải nghiệm mới") { explore() }, fullWidth())
    }

    private fun showFootprints(content: LinearLayout) {
        subtitle(content, "Nhìn lại những hành trình đã hoàn thành.")
        val places = destinationRepository.visited()
        // Ứng dụng lưu các địa điểm đã ghé thăm, không lưu lịch trình đã hoàn thành hay ngày đi.
        content.addView(ui.text("Dấu chân được tổng hợp từ những địa điểm bạn đã đánh dấu là đã ghé. Chưa có thông tin về ngày đi hoặc hành trình hoàn thành.", 13f, color = MUTED), fullWidth())
        ui.addGap(content, 20)
        section(content, "Dấu chân đã lưu", places.size)
        if (places.isEmpty()) {
            emptyState(content, "Hành trình bắt đầu từ một điểm đến", "Chưa có dấu chân được lưu. Những địa điểm bạn đánh dấu “Đã ghé” sẽ xuất hiện ở đây.")
        } else {
            places.forEach { place ->
                val card = ui.card(12)
                card.addView(thumbnail(place.image, 16), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(176)))
                ui.addGap(card, 12)
                card.addView(ui.text(place.title, 17f, true), fullWidth())
                ui.addGap(card, 4)
                card.addView(ui.text(place.subtitle, 13f, color = MUTED), fullWidth())
                ui.addGap(card, 8)
                card.addView(ui.text("Đã đánh dấu là đã ghé", 12f, true, PRIMARY), fullWidth())
                card.setOnClickListener { startActivity(DestinationDetailActivity.intent(this, place.id)) }
                content.addView(card, fullWidth())
                ui.addGap(content, 12)
            }
        }
        link(content, "Xem danh sách địa điểm đã ghé") { openCollection(PAGE_VISITED) }
        localNote(content)
    }

    private fun showTrips(content: LinearLayout) {
        val signedIn = tripRepository.isFirebaseSessionActive()
        subtitle(content, if (signedIn) "Những chuyến đi được đồng bộ trên tài khoản của bạn" else "Những chuyến đi đã lưu trên thiết bị")
        tripRefresher.showStatus(ui, content) {
            tripRefresher.refresh(this) { if (!isFinishing && !isDestroyed) render() }
        }
        val trips = tripRepository.allTrips()
        val manualNames = trips.map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
        val legacyNames = if (signedIn) {
            emptyList()
        } else {
            destinationRepository.legacyTripNames()
                .filterNot { it.lowercase(Locale.ROOT) in manualNames }.sorted()
        }
        section(content, "Chuyến đi của bạn", trips.size + legacyNames.size)
        if (trips.isEmpty() && legacyNames.isEmpty()) {
            emptyState(content, "Chưa có chuyến đi được lưu", "Tạo chuyến đi thủ công, chọn ngày đi và điểm dừng rồi lưu lịch trình của bạn.", showExplore = false)
        } else {
            // Mỗi lịch trình tạo thủ công có định danh riêng, ngay cả khi hai chuyến đi trùng tên.
            trips.forEach { trip ->
                val card = ui.card(12)
                val fallback = trip.stops.firstOrNull()?.image?.takeIf { it != 0 }
                    ?: destinationRepository.places().firstOrNull { it.id == trip.destinationId }?.image?.takeIf { it != 0 }
                    ?: TripImages.coverFallback(trip)
                card.addView(ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(SURFACE, 16)
                    clipToOutline = true
                    TripImages.load(this, trip.coverImageUrl, fallback, 600)
                }, LinearLayout.LayoutParams(-1, ui.dp(168)))
                ui.addGap(card, 12)
                card.addView(ui.text(trip.name, 18f, true), fullWidth())
                ui.addGap(card, 5)
                card.addView(ui.text(trip.destinationName, 13f, color = MUTED), fullWidth())
                ui.addGap(card, 8)
                card.addView(ui.text("${tripDate(trip.startDate)} – ${tripDate(trip.endDate)}", 13f, true, PRIMARY), fullWidth())
                ui.addGap(card, 6)
                val budget = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(trip.budget)
                card.addView(ui.text("${trip.people} người · Ngân sách $budget đ", 13f, color = MUTED), fullWidth())
                ui.addGap(card, 6)
                card.addView(ui.text("${trip.stops.size} điểm dừng · Mở để chỉnh sửa", 12f, color = MUTED), fullWidth())
                card.isFocusable = true
                card.setOnClickListener { startActivity(ManualTripActivity.intent(this, trip.id)) }
                content.addView(card, fullWidth())
                ui.addGap(content, 12)
            }
            legacyNames.forEach { name ->
                val card = ui.card()
                val row = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
                val text = ui.column()
                text.addView(ui.text(name, 16f, true), fullWidth())
                ui.addGap(text, 6)
                text.addView(ui.text("Tên chuyến đi đã lưu · Trên thiết bị", 12f, color = MUTED), fullWidth())
                row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(chevron())
                card.addView(row, fullWidth())
                card.isFocusable = true
                card.setOnClickListener {
                    AlertDialog.Builder(this)
                        .setTitle(name)
                        .setMessage("Mục này chỉ lưu tên chuyến đi từ phiên bản trước. Chưa có lịch trình chi tiết, ngày đi hoặc trạng thái hoàn thành cho chuyến đi này.")
                        .setPositiveButton("Khám phá địa điểm") { _, _ -> explore() }
                        .setNegativeButton("Đóng", null)
                        .show()
                }
                content.addView(card, fullWidth())
                ui.addGap(content, 12)
            }
        }
        ui.addGap(content, 8)
        content.addView(ui.action("Tạo chuyến đi mới") { createTrip() }, fullWidth())
        ui.addGap(content, 12)
        content.addView(ui.text("Lưu lịch trình không tự đánh dấu địa điểm là đã ghé hoặc chuyến đi là đã hoàn thành.", 12f, color = MUTED), fullWidth())
        if (!signedIn) localNote(content)
    }

    private fun tripDate(value: String): String = try {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(value)
        if (date == null) value else SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(date)
    } catch (_: Exception) {
        value
    }

    private fun addPlaceRow(content: LinearLayout, place: TravelPlace, large: Boolean = false) {
        val card = ui.card(12)
        val row = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val imageSize = if (large) 104 else 76
        row.addView(thumbnail(place.image), LinearLayout.LayoutParams(ui.dp(imageSize), ui.dp(if (large) 112 else 76)))
        val labels = ui.column().apply { setPadding(ui.dp(12), ui.dp(4), ui.dp(4), ui.dp(4)) }
        labels.addView(ui.text(place.title, if (large) 17f else 16f, true), fullWidth())
        ui.addGap(labels, 6)
        labels.addView(ui.text(place.subtitle, 12f, color = MUTED).apply { setLineSpacing(ui.dp(2).toFloat(), 1f) }, fullWidth())
        row.addView(labels, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(chevron())
        card.addView(row, fullWidth())
        card.setOnClickListener { startActivity(DestinationDetailActivity.intent(this, place.id)) }
        content.addView(card, fullWidth())
        ui.addGap(content, 12)
    }

    private fun thumbnail(image: Int, radius: Int = 12) = ImageView(this).apply {
        setImageResource(image)
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = ui.rounded(SURFACE, radius)
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun chevron() = ui.text("›", 28f, color = PRIMARY).apply {
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(ui.dp(24), LinearLayout.LayoutParams.WRAP_CONTENT)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun subtitle(content: LinearLayout, value: String) {
        content.addView(ui.text(value, 14f, color = MUTED).apply { setLineSpacing(ui.dp(3).toFloat(), 1f) }, fullWidth())
        ui.addGap(content, 24)
    }

    private fun banner(content: LinearLayout, count: Int, title: String, description: String) {
        val banner = ui.column().apply {
            background = ui.rounded(PRIMARY, 20)
            setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20))
        }
        banner.addView(ui.text("$count địa điểm", 13f, true, WHITE), fullWidth())
        ui.addGap(banner, 10)
        banner.addView(ui.text(title, 21f, true, WHITE), fullWidth())
        ui.addGap(banner, 8)
        banner.addView(ui.text(description, 13f, color = 0xFFD8ECEB.toInt()), fullWidth())
        content.addView(banner, fullWidth())
        ui.addGap(content, 24)
    }

    private fun section(content: LinearLayout, title: String, count: Int) {
        val row = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(ui.text(title, 18f, true), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ui.text(count.toString(), 13f, true, PRIMARY).apply {
            // ProfileUi.text mặc định dùng MATCH_PARENT cho đoạn văn độc lập.
            // Trong hàng ngang có trọng số, phần đếm phải giữ chiều rộng tự nhiên;
            // nếu không, nó sẽ chiếm chỗ của tiêu đề và làm cả hàng giãn rộng.
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = ui.dp(12)
            }
            gravity = Gravity.CENTER
            setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
            background = ui.rounded(0xFFE0EFED.toInt(), 12)
            contentDescription = "$title: $count"
        })
        content.addView(row, fullWidth())
        ui.addGap(content, 16)
    }

    private fun emptyState(content: LinearLayout, title: String, description: String, showExplore: Boolean = true) {
        val card = ui.card(20)
        card.addView(ui.text(title, 18f, true), fullWidth())
        ui.addGap(card, 10)
        card.addView(ui.text(description, 14f, color = MUTED).apply { setLineSpacing(ui.dp(4).toFloat(), 1f) }, fullWidth())
        if (showExplore) {
            ui.addGap(card, 20)
            card.addView(ui.action("Khám phá địa điểm") { explore() }, fullWidth())
        }
        content.addView(card, fullWidth())
        ui.addGap(content, 16)
    }

    private fun localNote(content: LinearLayout) {
        ui.addGap(content, 8)
        content.addView(ui.text("Dữ liệu được lưu trên thiết bị này.", 12f, color = MUTED).apply {
            gravity = Gravity.CENTER
        }, fullWidth())
        ui.addGap(content, 12)
    }

    private fun linkView(label: String, onClick: () -> Unit): TextView = ui.text(label, 14f, true, PRIMARY).apply {
        minHeight = ui.dp(48)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, ui.dp(10), 0, ui.dp(10))
        setOnClickListener { onClick() }
    }

    private fun link(content: LinearLayout, label: String, onClick: () -> Unit) {
        content.addView(linkView(label, onClick), fullWidth())
        ui.addGap(content, 8)
    }

    private fun createTrip() {
        startActivity(ManualTripActivity.intent(this))
    }

    private fun editReview(destinationId: String) {
        if (supportFragmentManager.isStateSaved) return
        val existing = supportFragmentManager.findFragmentByTag(REVIEW_TAG) as? WriteReviewSheet
        if (existing != null) {
            existing.onSaved = { render() }
            return
        }
        WriteReviewSheet.newInstance(destinationId).apply {
            onSaved = { render() }
        }.show(supportFragmentManager, REVIEW_TAG)
    }

    private fun attachReviewCallback() {
        (supportFragmentManager.findFragmentByTag(REVIEW_TAG) as? WriteReviewSheet)?.onSaved = { render() }
    }

    private fun explore() = startActivity(MainActivity.exploreIntent(this))

    private fun openCollection(target: String) = startActivity(intent(this, target))

    private fun fullWidth() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    companion object {
        private const val EXTRA_PAGE = "profile_collection_page"
        private const val KEY_PAGE = "profile_collection_saved_page"
        private const val REVIEW_TAG = "write_review"
        private const val PAGE_SAVED = "saved"
        private const val PAGE_WISHLIST = "wishlist"
        private const val PAGE_VISITED = "visited"
        private const val PAGE_REVIEWS = "reviews"
        private const val PAGE_FOOTPRINTS = "footprints"
        private const val PAGE_TRIPS = "trips"
        private val PAGES = setOf(PAGE_SAVED, PAGE_WISHLIST, PAGE_VISITED, PAGE_REVIEWS, PAGE_FOOTPRINTS, PAGE_TRIPS)
        private val PRIMARY = 0xFF0A5C6B.toInt()
        private val SURFACE = 0xFFF2F8F7.toInt()
        private val MUTED = 0xFF547777.toInt()
        private val WHITE = 0xFFFFFFFF.toInt()
        private val GOLD = 0xFFFFB246.toInt()
        private val MUTED_STAR = 0xFFD9E4E2.toInt()

        fun intent(context: Context, page: String): Intent =
            Intent(context, ProfileCollectionActivity::class.java).putExtra(EXTRA_PAGE, page)
    }
}
