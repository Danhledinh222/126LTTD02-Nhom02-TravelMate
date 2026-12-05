package com.example.travelmate.ui.trip

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.ui.common.AppChoiceSheet
import com.example.travelmate.ui.common.TabNav
import com.example.travelmate.ui.profile.ProfileCollectionActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.validation.TripLifecycle
import java.util.Calendar
import java.util.Locale

/**
 * Bảng tổng quan chuyến đi theo bản mẫu Figma:
 * - Tiêu đề/tiêu đề phụ + một nút kêu gọi tạo chuyến đi
 * - Thẻ nổi bật cho chuyến đi sắp tới
 * - Các thẻ chuyến đi đã qua xếp ngang
 * - Các thẻ đang lên kế hoạch với tiến độ thực tế
 * - Mục yêu thích
 * - Danh sách lịch trình của tôi dạng thu gọn
 *
 * Chỉ hiển thị chuyến đi thực của người dùng; không có nhãn demo/mẫu hay dữ liệu giả.
 */
class TripsFragment : Fragment() {

    private lateinit var ui: ProfileUi
    private val viewModel: TripsViewModel by viewModels()
    private var scroll: ScrollView? = null
    private var dashboardRoot: LinearLayout? = null
    private val today get() = TripDates.iso(Calendar.getInstance())

    companion object {
        private val BORDER = 0xFFD6E7E4.toInt()
        private val CHIP_BG = 0xFFDEF2EF.toInt()
        private val CORAL = 0xFFFF6B5B.toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.restore(savedInstanceState)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        ui = ProfileUi(requireActivity() as AppCompatActivity)
        val root = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -1)
            setBackgroundColor(ProfileUi.PALE)
        }
        dashboardRoot = root
        render()
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (requireActivity() is MainActivity) {
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val controller = findNavController()
                    if (!controller.popBackStack()) {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        if (dashboardRoot != null) {
            val resetScroll = viewModel.refreshFromCache()
            render(resetScroll)
            triggerRefresh()
        }
    }

    private fun triggerRefresh() {
        viewModel.refreshAsync { resetScroll ->
            if (isAdded && dashboardRoot != null) {
                render(resetScroll)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        viewModel.setScrollY(scroll?.scrollY ?: viewModel.scrollY)
        viewModel.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        viewModel.setScrollY(scroll?.scrollY ?: viewModel.scrollY)
        scroll = null
        dashboardRoot = null
        super.onDestroyView()
    }

    private fun render(resetScroll: Boolean = false) {
        // Sau khi tạo chuyến đi, chuyển đến thẻ mới; khi quay lại thông thường thì giữ nguyên vị trí.
        val y = if (resetScroll) 0 else scroll?.scrollY ?: viewModel.scrollY
        val root = dashboardRoot ?: return
        root.removeAllViews()

        val body = ui.column().apply {
            layoutParams = FrameLayout.LayoutParams(-1, -2)
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(20))
        }

        val newScroll = ScrollView(requireContext()).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        scroll = newScroll
        root.addView(newScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Thanh nhấn màu đỏ
        body.addView(View(requireContext()).apply {
            background = ui.rounded(CORAL, 2)
        }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(4)))
        ui.addGap(body, 8)

        // Tiêu đề và tiêu đề phụ cỡ lớn
        body.addView(ui.text("Chuyến đi", 28f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 4)
        body.addView(ui.text("Lên kế hoạch. Lưu giữ. Tiếp tục hành trình.", 13f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 16)

        // Một nút hành động chính: + Tạo chuyến đi
        val createBtn = ui.action("+ Tạo chuyến đi") { showCreateTripDialog() }
        body.addView(createBtn, LinearLayout.LayoutParams(-1, ui.dp(50)).apply { bottomMargin = ui.dp(16) })

        // Dùng chung với bộ đếm trên hồ sơ; chuyến đi đã lưu luôn đứng đầu bất kể ngày đi.
        val dashboard = viewModel.dashboard
        val allTrips = dashboard.trips
        val upcomingTrips = dashboard.upcoming
        val pastTrips = dashboard.past
        val inPlanningTrips = dashboard.planning

        val errorMsg = viewModel.errorMessage
        if (errorMsg != null && allTrips.isNotEmpty()) {
            body.addView(buildErrorBanner(errorMsg), marginBottom())
        }

        if (allTrips.isEmpty()) {
            when {
                viewModel.isLoading -> body.addView(buildLoadingState())
                errorMsg != null -> body.addView(buildErrorState(errorMsg))
                else -> body.addView(buildEmptyState("Chưa có chuyến đi nào", "Lên kế hoạch đầu tiên để lưu lại hành trình của bạn."))
            }
            ui.addGap(body, 24)
            renderPastSection(body, pastTrips)
            ui.addGap(body, 24)
            buildFavoritesSection(body)
        } else {
            // ─── 1. CHUYẾN ĐI SẮP TỚI (THẺ NỔI BẬT) ───
            renderUpcomingSection(body, upcomingTrips)

            // ─── 2. CHUYẾN ĐI ĐÃ QUA (THẺ XẾP NGANG) ───
            ui.addGap(body, 24)
            renderPastSection(body, pastTrips)

            // ─── 3. ĐANG LÊN KẾ HOẠCH (THẺ KẾ HOẠCH) ───
            if (inPlanningTrips.isNotEmpty()) {
                ui.addGap(body, 24)
                renderPlanningSection(body, inPlanningTrips)
            }

            // ─── 4. DANH SÁCH YÊU THÍCH ───
            ui.addGap(body, 24)
            buildFavoritesSection(body)

            // ─── 5. LỊCH TRÌNH CỦA TÔI (THẺ THU GỌN) ───
            ui.addGap(body, 24)
            renderMyItinerariesSection(body, allTrips)
        }

        // Thanh điều hướng cố định phía dưới
        val nav = layoutInflater.inflate(R.layout.home_bottom_nav, root, false)
        val baseNavHeight = ui.dp((68 * resources.configuration.fontScale.coerceAtLeast(1f)).toInt())
        root.addView(nav, LinearLayout.LayoutParams(-1, baseNavHeight))

        // Xử lý khoảng đệm cho giao diện tràn viền: gộp khoảng đệm điều hướng hệ thống vào nền thanh điều hướng
        requireActivity().enableEdgeToEdge(
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        WindowCompat.getInsetsController(requireActivity().window, root).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())

            view.setPadding(systemBars.left, systemBars.top, systemBars.right, if (keyboardVisible) ime.bottom else 0)

            nav.updateLayoutParams {
                height = baseNavHeight + (if (keyboardVisible) 0 else systemBars.bottom)
            }
            nav.setPadding(nav.paddingLeft, 0, nav.paddingRight, if (keyboardVisible) 0 else systemBars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)

        configureNavigation()
        newScroll.post { if (dashboardRoot === root && scroll === newScroll) newScroll.scrollTo(0, y) }
    }

    private fun showCreateTripDialog() {
        TripCreationSheet.show(requireActivity() as AppCompatActivity)
    }

    private fun showTripList(title: String, trips: List<ManualTrip>) {
        val activity = requireActivity() as? AppCompatActivity ?: return
        AppChoiceSheet.show(
            activity = activity,
            title = title,
            subtitle = if (trips.isEmpty()) "" else "${trips.size} chuyến đi · Chọn để mở chi tiết",
            items = trips.map { trip ->
                val days = TripDates.days(trip.startDate, trip.endDate)
                AppChoiceSheet.Choice(
                    title = trip.name,
                    subtitle = "${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)} · $days ngày",
                    icon = R.drawable.ic_trip,
                    onClick = { openDetail(trip) }
                )
            },
            emptyMessage = "Chưa có chuyến đi nào trong danh sách này."
        )
    }

    // ─── MỤC 1: SẮP TỚI ─────────────────────────────────────────────────

    private fun renderUpcomingSection(body: LinearLayout, upcoming: List<ManualTrip>) {
        val secRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        secRow.addView(ui.text("Chuyến đi sắp tới", 17f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        secRow.addView(ui.text("Xem tất cả", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            isFocusable = true
            contentDescription = "Xem tất cả chuyến đi sắp tới"
            setOnClickListener { showTripList("Chuyến đi sắp tới", upcoming) }
        })
        body.addView(secRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 12)

        if (upcoming.isNotEmpty()) {
            body.addView(buildFeaturedUpcomingCard(upcoming.first()), marginBottom())
        } else {
            val emptyCard = ui.column().apply {
                layoutParams = marginBottom()
                background = ui.rounded(Color.WHITE, 16, BORDER)
                setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(18))
                gravity = Gravity.CENTER_HORIZONTAL
            }
            emptyCard.addView(ui.text("Chưa có chuyến đi sắp tới", 14f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            }, LinearLayout.LayoutParams(-2, -2))
            ui.addGap(emptyCard, 4)
            emptyCard.addView(ui.text("Lên kế hoạch mới để chuẩn bị cho hành trình tiếp theo.", 12f, false, ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            }, LinearLayout.LayoutParams(-2, -2))
            body.addView(emptyCard, marginBottom())
        }
    }

    // ─── MỤC 2: CHUYẾN ĐI ĐÃ QUA ───────────────────────────────────────────────

    private fun renderPastSection(body: LinearLayout, past: List<ManualTrip>) {
        val secRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        secRow.addView(ui.text("Chuyến đi đã qua", 17f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        secRow.addView(ui.text("Xem tất cả →", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            isFocusable = true
            contentDescription = "Xem tất cả chuyến đi đã qua"
            setOnClickListener { startActivity(TripHistoryActivity.intent(requireContext())) }
        })
        body.addView(secRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 12)

        if (past.isEmpty()) {
            body.addView(buildEmptyState(
                "Chưa có chuyến đi đã qua",
                "Các chuyến đi đã kết thúc sẽ xuất hiện tại đây."
            ))
            return
        }

        val pastRow = ui.row().apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        }
        past.forEach { trip ->
            pastRow.addView(buildPastCard(trip), LinearLayout.LayoutParams(ui.dp(160), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = ui.dp(12)
            })
        }
        val pastScroll = HorizontalScrollView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            isHorizontalScrollBarEnabled = false
            addView(pastRow, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        body.addView(pastScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    // ─── MỤC 3: ĐANG LÊN KẾ HOẠCH ──────────────────────────────────────────────

    private fun renderPlanningSection(body: LinearLayout, inPlanning: List<ManualTrip>) {
        val secRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        secRow.addView(ui.text("Đang lên kế hoạch", 17f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        secRow.addView(ui.text("Xem tất cả", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            isFocusable = true
            contentDescription = "Xem các chuyến đi đang lên kế hoạch"
            setOnClickListener { showTripList("Đang lên kế hoạch", inPlanning) }
        })
        body.addView(secRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 12)

        inPlanning.take(1).forEach { trip ->
            body.addView(buildPlanningCard(trip), marginBottom())
        }
    }

    private fun buildPlanningCard(trip: ManualTrip): View {
        val days = TripDates.days(trip.startDate, trip.endDate)
        val plannedDays = trip.stops.map { it.day }.filter { it in 0 until days }.distinct().size
        val missingDays = (days - plannedDays).coerceAtLeast(0)
        val pct = ((plannedDays.toFloat() / days.coerceAtLeast(1)) * 100).toInt().coerceIn(0, 100)

        val card = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            isFocusable = true
            contentDescription = "${trip.name}, đang lên kế hoạch"
            setOnClickListener { openDetail(trip) }
        }

        // Hàng 1: tiêu đề và nhãn trạng thái
        val topRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        topRow.addView(ui.text(trip.name, 15f, true, ProfileUi.INK).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })

        val statusPill = ui.text(
            if (missingDays > 0) "Thiếu $missingDays ngày" else "Đang lên kế hoạch",
            10f,
            true,
            0xFFC04B22.toInt()
        ).apply {
            background = ui.rounded(0xFFFFF0E4.toInt(), 10)
            setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        }
        topRow.addView(statusPill)
        card.addView(topRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(card, 4)

        // Hàng 2: tiêu đề phụ
        val subText = ui.text(
            "${trip.destinationName} · ${trip.stops.size} hoạt động · $days ngày (${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)})",
            12f,
            false,
            ProfileUi.INK
        ).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        card.addView(subText, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(card, 10)

        // Hàng 3: văn bản tiến độ
        val pRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        pRow.addView(ui.text("Tiến độ: $pct% ($plannedDays/$days ngày đã xếp)", 11f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        pRow.addView(ui.text("$pct%", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        card.addView(pRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(card, 6)

        // Thanh tiến trình
        val track = FrameLayout(requireContext()).apply {
            background = ui.rounded(BORDER, 3)
            layoutParams = LinearLayout.LayoutParams(-1, ui.dp(4))
        }
        val fill = View(requireContext()).apply { background = ui.rounded(ProfileUi.TEAL, 3) }
        track.addView(fill, FrameLayout.LayoutParams(0, -1))
        track.post {
            fill.layoutParams = FrameLayout.LayoutParams((track.width * (pct / 100f)).toInt(), -1)
        }
        card.addView(track, LinearLayout.LayoutParams(-1, ui.dp(4)))
        ui.addGap(card, 12)

        // Nút kêu gọi hành động
        val linkRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        linkRow.addView(ui.text("Tiếp tục lên kế hoạch →", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        card.addView(linkRow, LinearLayout.LayoutParams(-1, -2))

        return card
    }

    // ─── MỤC 4: YÊU THÍCH ────────────────────────────────────────────────

    private data class FavoritePreview(val title: String, val imageUrl: String?, val fallbackRes: Int)

    private fun buildFavoritesSection(body: LinearLayout) {
        val dashboard = viewModel.dashboard
        val catalog = CatalogRepository.from(requireContext())
        val preview = dashboard.savedCatalogIds.asSequence()
            .mapNotNull { id -> catalog.cachedPlace(id)?.takeIf { it.id == id } }
            .firstOrNull()
            ?.let { FavoritePreview(it.name, it.imageUrl, R.drawable.bg_place_placeholder) }
            ?: dashboard.saved.firstOrNull()?.let { FavoritePreview(it.title, it.imageUrl, it.image) }
        val totalSaved = dashboard.totalSavedCount

        val fRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        fRow.addView(ui.text("Danh sách yêu thích", 17f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        fRow.addView(ui.text("Xem tất cả", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            isFocusable = true
            contentDescription = "Xem tất cả danh sách yêu thích"
            setOnClickListener { startActivity(ProfileCollectionActivity.intent(requireContext(), "saved")) }
        })
        body.addView(fRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 12)

        val card = ui.row().apply {
            layoutParams = marginBottom()
            background = ui.rounded(Color.WHITE, 16, BORDER)
            clipToOutline = true
            isFocusable = true
            contentDescription = "Danh sách yêu thích, chạm để xem"
            setOnClickListener { startActivity(ProfileCollectionActivity.intent(requireContext(), "saved")) }
        }

        if (preview != null) {
            card.addView(ImageView(requireContext()).apply {
                TripImages.load(this, preview.imageUrl, preview.fallbackRes, 240)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, LinearLayout.LayoutParams(ui.dp(84), ui.dp(84)))
        } else {
            val emptyBox = FrameLayout(requireContext()).apply {
                background = ui.rounded(CHIP_BG, 12)
                layoutParams = LinearLayout.LayoutParams(ui.dp(84), ui.dp(84))
                addView(ui.icon(R.drawable.ic_heart, 26, ProfileUi.TEAL), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            }
            card.addView(emptyBox, LinearLayout.LayoutParams(ui.dp(84), ui.dp(84)))
        }

        horizontalGap(card, 12)
        val info = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setPadding(0, ui.dp(12), ui.dp(12), ui.dp(12))
        }
        info.addView(ui.text("ĐÃ LƯU", 10f, true, CORAL).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(info, 2)
        val previewTitle = preview?.title ?: "Những nơi muốn đến"
        info.addView(ui.text(previewTitle, 14f, true, ProfileUi.INK).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(info, 4)
        val subtitle = when {
            totalSaved == 0 -> "Lưu các địa điểm bạn muốn ghé thăm"
            else -> "$totalSaved địa điểm đã lưu"
        }
        info.addView(ui.text(subtitle, 11f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

        body.addView(card, marginBottom())
    }

    // ─── MỤC 5: LỊCH TRÌNH CỦA TÔI ───────────────────────────────────────────

    private fun renderMyItinerariesSection(body: LinearLayout, trips: List<ManualTrip>) {
        val secRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        secRow.addView(ui.text("Lịch trình của tôi", 17f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        secRow.addView(ui.text("Xem tất cả (${trips.size})", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            isFocusable = true
            contentDescription = "Xem tất cả lịch trình của tôi"
            setOnClickListener { showTripList("Lịch trình của tôi", trips) }
        })
        body.addView(secRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(body, 12)

        // Giữ bản xem trước trên bảng tổng quan đa dạng mà không gộp hoặc xóa chuyến đi đã lưu.
        // Mọi chuyến đi đều có thể xem qua “Xem tất cả”, kể cả những lần ghé thăm lặp lại.
        trips.distinctBy { it.destinationId }.take(4).forEach { trip ->
            body.addView(buildCompactTripCard(trip), marginBottom())
        }
    }

    // ─── HÀM TẠO THẺ ───────────────────────────────────────────────────────

    private fun buildFeaturedUpcomingCard(trip: ManualTrip): View {
        val card = ui.column().apply {
            background = ui.rounded(Color.WHITE, 20, BORDER)
            clipToOutline = true
            isFocusable = true
            contentDescription = "${trip.name}, chạm để xem chi tiết chuyến đi"
            setOnClickListener { openDetail(trip) }
        }

        val hero = FrameLayout(requireContext())
        val img = ImageView(requireContext()).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            TripImages.loadCover(this, trip, 900)
        }
        hero.addView(img, FrameLayout.LayoutParams(-1, ui.dp(170)))

        hero.addView(View(requireContext()).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, Color.parseColor("#CC0D2F35"))
            )
        }, FrameLayout.LayoutParams(-1, ui.dp(170)))

        val badge = ui.text(trip.destinationName, 11f, true, ProfileUi.TEAL).apply {
            background = ui.rounded(Color.WHITE, 12)
            setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
                setMargins(ui.dp(14), ui.dp(14), 0, 0)
            }
        }
        hero.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(ui.dp(14), ui.dp(14), 0, 0)
        })

        val title = ui.text(trip.name, 18f, true, Color.WHITE).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                setMargins(ui.dp(16), 0, ui.dp(16), ui.dp(14))
            }
        }
        hero.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(ui.dp(16), 0, ui.dp(16), ui.dp(14))
        })

        card.addView(hero, LinearLayout.LayoutParams(-1, ui.dp(170)))

        val content = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(14))
        }

        // Dòng 1: ngày theo lịch (tách riêng để chứa cỡ chữ lớn hơn)
        val dateRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        dateRow.addView(ui.icon(R.drawable.ic_calendar, 14, ProfileUi.TEAL))
        horizontalGap(dateRow, 6)
        dateRow.addView(ui.text("${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}", 13f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        content.addView(dateRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(content, 6)

        // Dòng 2: thời lượng / địa điểm (tách riêng để chứa cỡ chữ lớn hơn)
        val days = TripDates.days(trip.startDate, trip.endDate)
        val durRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        durRow.addView(ui.icon(R.drawable.ic_map_pin, 14, CORAL))
        horizontalGap(durRow, 6)
        durRow.addView(ui.text("$days ngày ${days - 1} đêm", 12f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        content.addView(durRow, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(content, 10)

        // Dòng 3: nhãn tiến độ và chấm màu san hô
        val plannedDays = trip.stops.map { it.day }.filter { it in 0 until days }.distinct().size
        val pct = ((plannedDays.toFloat() / days.coerceAtLeast(1)) * 100).toInt().coerceIn(0, 100)
        val row2 = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        row2.addView(ui.text("Đã lên kế hoạch $pct%", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        row2.addView(View(requireContext()).apply {
            background = ui.rounded(CORAL, 4)
        }, LinearLayout.LayoutParams(ui.dp(7), ui.dp(7)))
        content.addView(row2, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(content, 6)

        // Dòng 4: thanh tiến trình
        val track = FrameLayout(requireContext()).apply {
            background = ui.rounded(BORDER, 3)
            layoutParams = LinearLayout.LayoutParams(-1, ui.dp(5))
        }
        val fill = View(requireContext()).apply { background = ui.rounded(ProfileUi.TEAL, 3) }
        track.addView(fill, FrameLayout.LayoutParams(0, -1))
        track.post {
            fill.layoutParams = FrameLayout.LayoutParams((track.width * (pct / 100f)).toInt(), -1)
        }
        content.addView(track, LinearLayout.LayoutParams(-1, ui.dp(5)))
        ui.addGap(content, 10)

        // Dòng 5: số điểm dừng + nút mũi tên tròn
        val row4 = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        row4.addView(ui.text("${trip.stops.size} hoạt động đã được sắp xếp", 12f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })

        val arrowCircle = FrameLayout(requireContext()).apply {
            background = ui.rounded(CHIP_BG, 18)
            addView(ui.text("→", 18f, true, ProfileUi.TEAL).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            }, FrameLayout.LayoutParams(-1, -1))
        }
        row4.addView(arrowCircle, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
        content.addView(row4, LinearLayout.LayoutParams(-1, -2))

        card.addView(content, LinearLayout.LayoutParams(-1, -2))
        return card
    }

    private fun buildPastCard(trip: ManualTrip): View {
        val card = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            clipToOutline = true
            isFocusable = true
            contentDescription = "${trip.name}, xem kỷ niệm"
            setOnClickListener { startActivity(TripSummaryActivity.intent(requireContext(), trip.id)) }
        }

        val img = ImageView(requireContext()).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            TripImages.loadCover(this, trip, 480)
        }
        card.addView(img, LinearLayout.LayoutParams(-1, ui.dp(105)))

        val info = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(12))
        }
        info.addView(ui.text(trip.name, 13f, true, ProfileUi.INK).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(info, 4)
        info.addView(ui.text("Xem kỷ niệm →", 11f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        card.addView(info, LinearLayout.LayoutParams(-1, -2))

        return card
    }

    private fun buildCompactTripCard(trip: ManualTrip): View {
        val card = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            clipToOutline = true
            isFocusable = true
            contentDescription = "${trip.name}, xem chi tiết"
            setOnClickListener { openDetail(trip) }
        }

        val row = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setPadding(ui.dp(10), ui.dp(10), ui.dp(12), ui.dp(10))
        }

        val thumb = ImageView(requireContext()).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(CHIP_BG, 12)
            clipToOutline = true
            TripImages.loadCover(this, trip, 320)
        }
        row.addView(thumb, LinearLayout.LayoutParams(ui.dp(78), ui.dp(78)))
        horizontalGap(row, 12)

        val col = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        col.addView(ui.text(trip.destinationName.uppercase(Locale.ROOT), 10f, true, CORAL).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(col, 2)
        col.addView(ui.text(trip.name, 14f, true, ProfileUi.INK).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(col, 4)
        val days = TripDates.days(trip.startDate, trip.endDate)
        col.addView(ui.text("${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}", 11f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(col, 2)
        col.addView(ui.text("$days ngày · ${trip.stops.size} địa điểm", 11f, false, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

        card.addView(row, LinearLayout.LayoutParams(-1, -2))
        return card
    }

    private fun buildEmptyState(title: String, subtitle: String): View {
        return ui.column().apply {
            layoutParams = marginBottom()
            background = ui.rounded(Color.WHITE, 18, BORDER)
            setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24))
            gravity = Gravity.CENTER_HORIZONTAL

            addView(ui.iconBadge(R.drawable.ic_compass, 56, 26), LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
            ui.addGap(this, 12)
            addView(ui.text(title, 16f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            }, LinearLayout.LayoutParams(-2, -2))
            ui.addGap(this, 6)
            addView(ui.text(subtitle, 12f, false, ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
                setLineSpacing(ui.dp(2).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            }, LinearLayout.LayoutParams(-2, -2))
            ui.addGap(this, 14)
            addView(ui.action("Bắt đầu lên kế hoạch") {
                showCreateTripDialog()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(-1, ui.dp(48))
            }, LinearLayout.LayoutParams(-1, ui.dp(48)))
        }
    }

    private fun buildLoadingState(): View {
        return ui.column().apply {
            layoutParams = marginBottom()
            background = ui.rounded(Color.WHITE, 18, BORDER)
            setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24))
            gravity = Gravity.CENTER_HORIZONTAL
            addView(android.widget.ProgressBar(requireContext()), LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
            ui.addGap(this, 10)
            addView(ui.text("Đang đồng bộ chuyến đi...", 14f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-2, -2))
        }
    }

    private fun buildErrorState(message: String): View {
        return ui.column().apply {
            layoutParams = marginBottom()
            background = ui.rounded(Color.WHITE, 18, BORDER)
            setPadding(ui.dp(20), ui.dp(22), ui.dp(20), ui.dp(22))
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ui.text("Không thể tải chuyến đi", 15f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-2, -2))
            ui.addGap(this, 6)
            addView(ui.text(message, 12f, false, ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-2, -2))
            ui.addGap(this, 12)
            addView(ui.action("Thử lại") {
                triggerRefresh()
                render()
            }, LinearLayout.LayoutParams(-1, ui.dp(46)))
        }
    }

    private fun buildErrorBanner(message: String): View {
        return ui.row().apply {
            background = ui.rounded(0xFFFFF3F0.toInt(), 14, 0xFFF3C6BD.toInt())
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text(message, 12f, false, 0xFF8C2F23.toInt()), LinearLayout.LayoutParams(0, -2, 1f))
            horizontalGap(this, 8)
            addView(ui.text("Thử lại", 12f, true, ProfileUi.TEAL).apply {
                setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
                background = ui.rounded(Color.WHITE, 10, BORDER)
                isFocusable = true
                setOnClickListener {
                    triggerRefresh()
                    render()
                }
            })
        }
    }

    private fun openDetail(trip: ManualTrip) {
        if (TripLifecycle.isPast(trip, today)) {
            startActivity(TripSummaryActivity.intent(requireContext(), trip.id))
        } else {
            startActivity(TripDetailActivity.intent(requireContext(), trip.id))
        }
    }

    private fun horizontalGap(parent: LinearLayout, size: Int) {
        parent.addView(View(requireContext()), LinearLayout.LayoutParams(ui.dp(size), 1))
    }

    private fun marginBottom() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) }

    private fun configureNavigation() {
        val root = dashboardRoot ?: return
        listOf(
            Triple(R.id.tab_home_icon, R.id.tab_home_text, false),
            Triple(R.id.tab_explore_icon, R.id.tab_explore_text, false),
            Triple(R.id.tab_trips_icon, R.id.tab_trips_text, true),
            Triple(R.id.tab_profile_icon, R.id.tab_profile_text, false)
        ).forEach { (iconId, textId, active) ->
            root.findViewById<ImageView>(iconId).apply {
                if (active) setBackgroundResource(R.drawable.bg_nav_active) else background = null
                imageTintList = ColorStateList.valueOf(if (active) Color.WHITE else ProfileUi.MUTED)
            }
            root.findViewById<TextView>(textId).apply {
                setTextColor(if (active) ProfileUi.TEAL else ProfileUi.MUTED)
                typeface = ResourcesCompat.getFont(requireContext(), if (active) R.font.inter_bold else R.font.inter_regular)
            }
        }

        root.findViewById<View>(R.id.tab_home).setOnClickListener {
            if (requireActivity() is MainActivity) {
                TabNav.navigateMainTab(findNavController(), R.id.homeFragment)
            } else {
                TabNav.openTab(requireActivity(), MainActivity::class.java, finishCurrent = true)
            }
        }
        root.findViewById<View>(R.id.tab_explore).setOnClickListener {
            if (requireActivity() is MainActivity) {
                TabNav.navigateMainTab(findNavController(), R.id.exploreFragment)
            } else {
                startActivity(MainActivity.exploreIntent(requireContext()))
                requireActivity().finish()
            }
        }
        root.findViewById<View>(R.id.tab_profile).setOnClickListener {
            if (requireActivity() is MainActivity) {
                TabNav.navigateMainTab(findNavController(), R.id.profileFragment)
            } else {
                startActivity(MainActivity.profileIntent(requireContext()))
                requireActivity().finish()
            }
        }
        root.findViewById<View>(R.id.tab_trips).apply {
            isSelected = true
            setOnClickListener { scroll?.smoothScrollTo(0, 0) }
        }
    }
}
