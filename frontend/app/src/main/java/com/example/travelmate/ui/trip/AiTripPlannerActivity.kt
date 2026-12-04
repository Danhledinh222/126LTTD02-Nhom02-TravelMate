package com.example.travelmate.ui.trip

import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.travelmate.ui.destination.catalogCategoryLabel
import com.example.travelmate.ui.trip.ManualTripCatalog.RegionPreview
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.validation.TripCompanions
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Generation
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Interest
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Pace
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Preferences
import com.example.travelmate.ui.trip.AiTripPlannerViewModel.Regions
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import com.example.travelmate.core.util.TripDates
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import java.util.Calendar

/** Quy trình lập kế hoạch bằng AI với danh mục thật và bước duyệt bản nháp trước khi lưu. */
class AiTripPlannerActivity : SignedInActivity() {
    private lateinit var ui: ProfileUi
    private lateinit var boundScopeKey: String
    private val viewModel: AiTripPlannerViewModel by viewModels {
        viewModelFactory { initializer { AiTripPlannerViewModel.create(applicationContext, boundScopeKey) } }
    }
    private var page = INFO
    private var destinationId = ""
    private var destinationName = ""
    private var pendingDestination = ""
    private var start = ""
    private var end = ""
    private var pendingStart = ""
    private var pendingEnd = ""
    private var month = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
    private var choosingEnd = false
    private var people = 1
    private var travelType = "Một mình"
    private var budgetText = ""
    private var pace = Pace.BALANCED
    private val interests = linkedSetOf<Interest>()
    private var searchQuery = ""
    private var activeScroll: ScrollView? = null
    private var renderedPage = -1
    private var renderedRegions: Regions? = null
    private var refillRegionList: (() -> Unit)? = null
    private var generationError: String? = null
    private val regionPreviews = LinkedHashMap<String, RegionPreview>()
    private fun regionPhoto(id: String) = regionPreviews[id]?.photo?.url
    private var regionPreviewsRequested = false

    private val today get() = TripDates.iso(Calendar.getInstance())
    private val destination get() = viewModel.region(destinationId)
    private val budget get() = budgetText.toLongOrNull() ?: 0L

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        val intentScope = intent.getStringExtra(EXTRA_SCOPE)
        if (intentScope.isNullOrBlank() ||
            (savedInstanceState != null && savedInstanceState.getString(EXTRA_SCOPE) != intentScope)
        ) {
            finish()
            return
        }
        boundScopeKey = intentScope
        // Resolve the restored session before consulting its in-memory identity in the ViewModel.
        if (intentScope != AuthRepository.from(this).activeStorageScopeKey()) {
            finish()
            return
        }
        if (!checkScope()) return
        ui = ProfileUi(this)
        savedInstanceState?.let { b ->
            page = b.getInt("page").coerceIn(INFO, GENERATING)
            destinationId = b.getString("destination", "")
            destinationName = b.getString("destinationName", "")
            pendingDestination = b.getString("pendingDestination", "")
            start = b.getString("start", "")
            end = b.getString("end", "")
            pendingStart = b.getString("pendingStart", "")
            pendingEnd = b.getString("pendingEnd", "")
            month.timeInMillis = b.getLong("month", month.timeInMillis)
            choosingEnd = b.getBoolean("choosingEnd")
            people = b.getInt("people", 1)
            travelType = b.getString("travelType", "Một mình").ifBlank { "Một mình" }
            budgetText = b.getString("budget", "")
            pace = Pace.entries.find { it.code == b.getString("pace") } ?: Pace.BALANCED
            val selected = b.getStringArrayList("interests").orEmpty()
            interests.addAll(Interest.entries.filter { it.code in selected })
            searchQuery = b.getString("searchQuery", "")
            generationError = b.getString("generationError")
            if (page == GENERATING && viewModel.generation.value == Generation.Idle) {
                // The process died: don't replay an operation that might already have cost a call.
                page = REVIEW
                generationError = "Không thể khôi phục kết quả yêu cầu trước. Chưa lưu chuyến đi."
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        viewModel.loadRegions()
        loadRegionPreviews()
        observePlanner()
        render()
    }

    private fun loadRegionPreviews() {
        if (regionPreviewsRequested || AiTripPlannerViewModel.debugSource != null) return
        regionPreviewsRequested = true
        lifecycleScope.launch {
            val loaded = runCatching {
                CatalogRepository.from(applicationContext).places(page = 1, pageSize = 100).items
            }.getOrNull() ?: return@launch
            if (!checkScope()) return@launch
            loaded.forEach { place ->
                if (place.regionId.isNotBlank()) {
                    regionPreviews[place.regionId] = (regionPreviews[place.regionId] ?: RegionPreview()).including(place)
                }
            }
            if (regionPreviews.isEmpty()) return@launch
            when (page) {
                DESTINATION -> refillRegionList?.invoke()
                INFO, REVIEW -> render()
            }
        }
    }

    private fun checkScope(): Boolean {
        if (isFinishing || isDestroyed) return false
        val ok = ::boundScopeKey.isInitialized && boundScopeKey == viewModel.scopeKey && viewModel.checkScope()
        if (!ok) {
            finish()
            return false
        }
        return true
    }

    private fun observePlanner() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    viewModel.regions.collect { state ->
                        if (!checkScope() || state == renderedRegions) return@collect
                        if (page == DESTINATION) refillRegionList?.invoke() else render()
                    }
                }
                launch {
                    viewModel.generation.collect { state ->
                        if (!checkScope()) return@collect
                        when (state) {
                            Generation.Idle -> Unit
                            Generation.Running -> {
                                generationError = null
                                if (page != GENERATING) {
                                    page = GENERATING
                                    render()
                                }
                            }
                            Generation.ScopeChanged -> finish()
                            is Generation.Failed -> {
                                generationError = state.message
                                viewModel.clearGeneration()
                                page = REVIEW
                                render()
                            }
                            is Generation.Ready -> completeGeneration(state)
                        }
                    }
                }
            }
        }
    }

    override fun onSignedInResume() {
        checkScope()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        if (!::boundScopeKey.isInitialized || isFinishing || !checkScope()) return
        outState.putString(EXTRA_SCOPE, boundScopeKey)
        outState.putInt("page", page)
        outState.putString("destination", destinationId)
        outState.putString("destinationName", destinationName)
        outState.putString("pendingDestination", pendingDestination)
        outState.putString("start", start)
        outState.putString("end", end)
        outState.putString("pendingStart", pendingStart)
        outState.putString("pendingEnd", pendingEnd)
        outState.putLong("month", month.timeInMillis)
        outState.putBoolean("choosingEnd", choosingEnd)
        outState.putInt("people", people)
        outState.putString("travelType", travelType)
        outState.putString("budget", budgetText)
        outState.putString("pace", pace.code)
        outState.putStringArrayList("interests", ArrayList(interests.map(Interest::code)))
        outState.putString("searchQuery", searchQuery)
        outState.putString("generationError", generationError)
    }

    private fun cancelGeneration() {
        viewModel.clearGeneration()
    }

    private fun back() {
        when (page) {
            DESTINATION, DATES -> page = INFO
            TASTE -> page = INFO
            REVIEW -> {
                generationError = null
                page = TASTE
            }
            GENERATING -> {
                cancelGeneration()
                page = REVIEW
            }
            else -> { finish(); return }
        }
        render()
    }

    private fun go(target: Int) {
        hideKeyboard()
        if (target == DESTINATION) viewModel.loadRegions()
        if (page == REVIEW && target != REVIEW) generationError = null
        page = target
        render()
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun render() {
        if (isFinishing || isDestroyed || !checkScope()) return
        refillRegionList = null
        val pageChanged = renderedPage != page
        val scrollYToRestore = if (!pageChanged) activeScroll?.scrollY ?: 0 else 0
        renderedPage = page
        renderedRegions = viewModel.regions.value

        val root = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -1)
            setBackgroundColor(ProfileUi.PALE)
        }

        // Thanh điều hướng trên cùng
        val header = ui.row().apply {
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            setBackgroundColor(Color.WHITE)
        }
        val backBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 14, BORDER)
            isFocusable = true
            contentDescription = "Quay lại"
            setOnClickListener { back() }
            val arrow = ui.icon(R.drawable.ic_arrow_back, 18, ProfileUi.INK)
            addView(arrow, FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            addTouchEffect(this)
        }
        header.addView(backBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))

        val titleText = when (page) {
            DESTINATION -> "Chọn điểm đến"
            DATES -> "Chọn ngày đi"
            else -> "TravelMate"
        }
        val titleView = ui.text(titleText, 17f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.dp(12) })

        if (page in INFO..REVIEW || page == GENERATING) {
            val badge = ui.row().apply {
                background = ui.rounded(SELECTED_BG, 12, ProfileUi.TEAL)
                setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
            }
            badge.addView(ui.icon(R.drawable.ic_star, 12, ProfileUi.TEAL))
            ui.addGap(badge, 4)
            val badgeText = if (page == GENERATING) "Đang tạo bản nháp" else "Bước ${page + 1}/3"
            badge.addView(ui.text(badgeText, 11f, true, ProfileUi.TEAL))
            header.addView(badge, LinearLayout.LayoutParams(-2, -2))
        }
        root.addView(header)

        // Thanh tiến trình (chỉ có ở bước 1..3; các màn hình chọn không có thanh tiến trình)
        if (page in INFO..REVIEW || page == GENERATING) {
            val progress = ui.row().apply {
                setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8))
                setBackgroundColor(Color.WHITE)
            }
            repeat(3) { i ->
                val bar = View(this).apply {
                    background = ui.rounded(if (page == GENERATING || i <= page) ProfileUi.TEAL else 0xFFE2EBE9.toInt(), 3)
                }
                progress.addView(bar, LinearLayout.LayoutParams(0, ui.dp(5), 1f).apply {
                    if (i > 0) leftMargin = ui.dp(6)
                })
            }
            root.addView(progress)
        }

        // Bóng tiêu đề / đường phân cách
        val headerDivider = View(this).apply {
            setBackgroundColor(0xFFE8ECEB.toInt())
        }
        root.addView(headerDivider, LinearLayout.LayoutParams(-1, ui.dp(1)))

        // Nội dung có thể cuộn
        val body = ui.column().apply {
            setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(36))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Chân trang cố định
        val footerDivider = View(this).apply {
            setBackgroundColor(0xFFE8ECEB.toInt())
        }
        root.addView(footerDivider, LinearLayout.LayoutParams(-1, ui.dp(1)))

        val footer = ui.column().apply {
            setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(14))
            setBackgroundColor(Color.WHITE)
        }
        val nextBtn = ui.action(when (page) {
            DESTINATION -> "Xác nhận điểm đến  →"
            DATES -> "Xác nhận ngày đi  →"
            TASTE -> "Tiếp theo · Xem lại yêu cầu  →"
            REVIEW -> if (generationError == null) "✦  Tạo lịch trình của tôi" else "Thử tạo lại"
            else -> "Tiếp theo · Gu du lịch  →"
        }) { advance() }
        addTouchEffect(nextBtn)
        footer.addView(nextBtn, LinearLayout.LayoutParams(-1, -2))

        fun updateNext() {
            nextBtn.isEnabled = when (page) {
                INFO -> informationError() == null
                DESTINATION -> viewModel.region(pendingDestination) != null
                DATES -> datesValid(pendingStart, pendingEnd)
                TASTE -> interests.isNotEmpty()
                else -> informationError() == null && interests.isNotEmpty()
            }
            nextBtn.alpha = if (nextBtn.isEnabled) 1f else .45f
        }

        when (page) {
            INFO -> information(body, ::updateNext)
            DESTINATION -> destinations(body, ::updateNext)
            DATES -> dates(body)
            TASTE -> taste(body, ::updateNext)
            REVIEW -> review(body)
            GENERATING -> generationPage(body)
        }
        updateNext()
        val hasFooter = page != GENERATING
        if (hasFooter) root.addView(footer) else footerDivider.visibility = View.GONE

        setContentView(root)
        activeScroll = scroll
        if (pageChanged) {
            body.alpha = 0f
            body.translationY = ui.dp(12).toFloat()
            body.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } else {
            scroll.post { scroll.scrollTo(0, scrollYToRestore) }
        }
        ui.insets(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottom = maxOf(bars.bottom, ime.bottom)
            view.setPadding(bars.left, bars.top, bars.right, if (hasFooter) 0 else bottom)
            if (hasFooter) {
                footer.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(14) + bottom)
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // ─── TRANG 0: THÔNG TIN CHUYẾN ĐI (1/3) ───────────────────────────────────

    private fun information(body: LinearLayout, changed: () -> Unit) {
        title(body, "Một chuyến đi,\nđúng gu của bạn.", getString(R.string.trip_ai_info_help))

        // 1. Thẻ điểm đến
        val destCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 18, if (destination != null) ProfileUi.TEAL else BORDER)
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            isFocusable = true
            setOnClickListener {
                pendingDestination = destinationId
                go(DESTINATION)
            }
            addTouchEffect(this)
        }
        val destRow = ui.row()
        val destImg = ImageView(this).apply {
            TripImages.load(this, destination?.id?.let(::regionPhoto), R.drawable.bg_place_placeholder, 240)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(Color.WHITE, 14)
            clipToOutline = true
        }
        destRow.addView(destImg, LinearLayout.LayoutParams(ui.dp(84), ui.dp(84)))

        val destCol = ui.column().apply {
            setPadding(ui.dp(14), 0, 0, 0)
        }
        destCol.addView(ui.text("KHU VỰC TRONG DANH MỤC", 11f, true, ProfileUi.MUTED))
        ui.addGap(destCol, 2)
        destCol.addView(ui.text(destination?.name ?: "Chưa chọn điểm đến", 18f, true, ProfileUi.INK))
        ui.addGap(destCol, 6)
        val linkRow = ui.row()
        linkRow.addView(ui.icon(R.drawable.ic_map_pin, 14, ProfileUi.TEAL))
        ui.addGap(linkRow, 4)
        linkRow.addView(ui.text(if (destination != null) "Đổi điểm đến →" else "Chọn điểm đến →", 13f, true, ProfileUi.TEAL))
        destCol.addView(linkRow)
        destRow.addView(destCol, LinearLayout.LayoutParams(0, -2, 1f))
        destCard.addView(destRow)
        body.addView(destCard)
        gap(body, 14)

        // 2. Các thẻ chọn ngày (2 cột)
        val dateRow = ui.row()
        val startBox = makeDateBox("Ngày đi", start, R.drawable.ic_calendar, ProfileUi.TEAL) { openDates() }
        val endBox = makeDateBox("Ngày về", end, R.drawable.ic_calendar, CORAL) { openDates() }
        dateRow.addView(startBox, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        dateRow.addView(endBox, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.dp(6) })
        body.addView(dateRow)
        gap(body, 20)

        // 3. Mục người đồng hành: "Bạn đi cùng ai?"
        val compSectionHeader = ui.row()
        compSectionHeader.addView(ui.icon(R.drawable.ic_person, 18, ProfileUi.TEAL))
        ui.addGap(compSectionHeader, 8)
        compSectionHeader.addView(ui.text("Bạn đi cùng ai?", 16f, true, ProfileUi.INK))
        body.addView(compSectionHeader)
        gap(body, 4)
        body.addView(ui.text("Để AI gợi ý lịch trình và trải nghiệm phù hợp nhất", 12f, false, ProfileUi.MUTED))
        gap(body, 12)

        val companionOptions = listOf(
            Triple("Một mình", R.drawable.ic_person, "1 người"),
            Triple("Cặp đôi", R.drawable.ic_heart, "2 người"),
            Triple("Bạn bè", R.drawable.ic_trip, "Nhóm bạn"),
            Triple("Gia đình", R.drawable.ic_home, "Cả nhà")
        )

        val companionTiles = mutableListOf<Pair<String, View>>()

        companionOptions.chunked(2).forEach { pair ->
            val row = ui.row()
            pair.forEachIndexed { i, (label, iconRes, subText) ->
                val isSelected = label == travelType
                val tile = ui.row().apply {
                    background = ui.rounded(if (isSelected) SELECTED_BG else Color.WHITE, 16, if (isSelected) ProfileUi.TEAL else BORDER)
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                    minimumHeight = ui.dp(58)
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    contentDescription = label
                    addTouchEffect(this)
                }

                val iconBox = FrameLayout(this).apply {
                    background = ui.rounded(if (isSelected) ProfileUi.TEAL else 0xFFF0F6F5.toInt(), 12)
                    addView(ui.icon(iconRes, 18, if (isSelected) Color.WHITE else ProfileUi.MUTED),
                        FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
                }
                tile.addView(iconBox, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
                ui.addGap(tile, 10)

                val labelCol = ui.column()
                labelCol.addView(ui.text(label, 14f, true, ProfileUi.INK))
                labelCol.addView(ui.text(subText, 11f, false, ProfileUi.MUTED))
                tile.addView(labelCol, LinearLayout.LayoutParams(0, -2, 1f))

                // Vòng tròn đánh dấu
                val checkCircle = FrameLayout(this).apply {
                    background = ui.rounded(if (isSelected) ProfileUi.TEAL else Color.WHITE, 10, if (isSelected) null else BORDER)
                    if (isSelected) {
                        val check = ui.icon(R.drawable.settings_ic_check, 10, Color.WHITE)
                        addView(check, FrameLayout.LayoutParams(ui.dp(10), ui.dp(10), Gravity.CENTER))
                    }
                }
                tile.addView(checkCircle, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))

                tile.setOnClickListener {
                    val selection = TripCompanions.withType(label, people)
                    people = selection.people
                    travelType = selection.type
                    render()
                }

                companionTiles.add(label to tile)
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (i > 0) leftMargin = ui.dp(10)
                })
            }
            body.addView(row)
            gap(body, 10)
        }

        body.addView(ui.row().apply {
            val selected = travelType == TripCompanions.GROUP
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(if (selected) SELECTED_BG else Color.WHITE, 14,
                if (selected) ProfileUi.TEAL else BORDER)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            isFocusable = true
            isSelected = selected
            contentDescription = "Đi theo nhóm"
            addView(FrameLayout(this@AiTripPlannerActivity).apply {
                background = ui.rounded(if (selected) ProfileUi.TEAL else 0xFFF0F6F5.toInt(), 12)
                addView(ui.icon(R.drawable.explore_ic_users, 18, if (selected) Color.WHITE else ProfileUi.TEAL),
                    FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
            ui.addGap(this, 10)
            val groupCol = ui.column()
            groupCol.addView(ui.text("Đi theo nhóm", 14f, true, ProfileUi.INK))
            groupCol.addView(ui.text("Từ 2 người trở lên", 11f, false, ProfileUi.MUTED))
            addView(groupCol, LinearLayout.LayoutParams(0, -2, 1f))
            addView(FrameLayout(this@AiTripPlannerActivity).apply {
                background = ui.rounded(if (selected) ProfileUi.TEAL else Color.WHITE, 10,
                    if (selected) null else BORDER)
                if (selected) {
                    addView(ui.icon(R.drawable.settings_ic_check, 10, Color.WHITE),
                        FrameLayout.LayoutParams(ui.dp(10), ui.dp(10), Gravity.CENTER))
                }
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))
            setOnClickListener {
                val selection = TripCompanions.withType(TripCompanions.GROUP, people)
                people = selection.people
                travelType = selection.type
                render()
            }
            addTouchEffect(this)
        })
        gap(body, 10)
        body.addView(ui.text("Tổng số người gồm cả bạn. Không tự suy đoán quan hệ từ số người.", 11f, false, ProfileUi.MUTED))
        gap(body, 10)

        // Bộ điều chỉnh từng bước: "Chọn số người"
        val countRow = ui.row().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
            gravity = Gravity.CENTER_VERTICAL
        }
        val countIcon = FrameLayout(this).apply {
            background = ui.rounded(0xFFF0F6F5.toInt(), 12)
            addView(ui.icon(R.drawable.ic_person, 18, ProfileUi.TEAL),
                FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
        }
        countRow.addView(countIcon, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
        ui.addGap(countRow, 12)

        val countLabelCol = ui.column()
        countLabelCol.addView(ui.text("Chọn số người", 14f, true, ProfileUi.INK))
        countLabelCol.addView(ui.text(if (travelType.isNotBlank()) "Chuyến đi $travelType · $people người" else "Số thành viên tham gia", 11f, false, ProfileUi.MUTED))
        countRow.addView(countLabelCol, LinearLayout.LayoutParams(0, -2, 1f))

        val minusBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            isFocusable = true
            isEnabled = people > 1
            alpha = if (isEnabled) 1f else .35f
            contentDescription = "Giảm số người"
            setOnClickListener {
                if (people > 1) {
                    val selection = TripCompanions.withCount(people - 1, travelType)
                    people = selection.people
                    travelType = selection.type
                    render()
                }
            }
            val t = ui.text("−", 18f, true, ProfileUi.INK).apply { gravity = Gravity.CENTER }
            addView(t, FrameLayout.LayoutParams(-1, -1))
            addTouchEffect(this)
        }
        countRow.addView(minusBtn, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))

        val countVal = ui.text("$people", 16f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
        }
        countRow.addView(countVal, LinearLayout.LayoutParams(ui.dp(40), -2))

        val plusBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            isFocusable = true
            isEnabled = people < 20
            alpha = if (isEnabled) 1f else .35f
            contentDescription = "Tăng số người"
            setOnClickListener {
                if (people < 20) {
                    val selection = TripCompanions.withCount(people + 1, travelType)
                    people = selection.people
                    travelType = selection.type
                    render()
                }
            }
            val t = ui.text("+", 18f, true, ProfileUi.INK).apply { gravity = Gravity.CENTER }
            addView(t, FrameLayout.LayoutParams(-1, -1))
            addTouchEffect(this)
        }
        countRow.addView(plusBtn, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))
        body.addView(countRow)
        gap(body, 20)

        // 4. Mục ngân sách: "Bạn muốn dành bao nhiêu?" (giao diện cải tiến với vạch 0 và các nút chọn thông minh)
        val budgetHeader = ui.row()
        budgetHeader.addView(ui.icon(R.drawable.ic_wallet, 18, ProfileUi.TEAL))
        ui.addGap(budgetHeader, 8)
        budgetHeader.addView(ui.text("Bạn muốn dành bao nhiêu?", 16f, true, ProfileUi.INK))
        body.addView(budgetHeader)
        gap(body, 4)
        body.addView(ui.text("Ngân sách tổng cho cả chuyến đi", 12f, false, ProfileUi.MUTED))
        gap(body, 12)

        val budgetBox = ui.column().apply {
            background = ui.rounded(0xFFF7FAF9.toInt(), 18, ProfileUi.TEAL)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(16))
        }
        val bHead = ui.row()
        val walletIconCircle = FrameLayout(this).apply {
            background = ui.rounded(SELECTED_BG, 10)
            addView(ui.icon(R.drawable.ic_wallet, 16, ProfileUi.TEAL),
                FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
        }
        bHead.addView(walletIconCircle, LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)))
        ui.addGap(bHead, 8)
        bHead.addView(ui.text("NGÂN SÁCH DỰ KIẾN · VNĐ", 11f, true, ProfileUi.TEAL), LinearLayout.LayoutParams(0, -2, 1f))
        budgetBox.addView(bHead)
        gap(budgetBox, 10)

        // Thẻ nhập liệu không có gạch chân thừa
        val inputCard = ui.row().apply {
            background = ui.rounded(Color.WHITE, 14, BORDER)
            setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
            gravity = Gravity.CENTER_VERTICAL
        }
        val dongSymbol = ui.text("₫", 22f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
        }
        inputCard.addView(dongSymbol, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(10) })

        val editInput = EditText(this).apply {
            hint = "Nhập số tiền"
            setHintTextColor(ProfileUi.MUTED)
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(12))
            textSize = 22f
            typeface = ResourcesCompat.getFont(this@AiTripPlannerActivity, R.font.inter_bold)
            setTextColor(ProfileUi.INK)
            setSingleLine()
            background = null
            setPadding(0, ui.dp(6), 0, ui.dp(6))
            setText(budgetText)
            contentDescription = "Ngân sách tổng bằng đồng"
        }
        val formattedLabel = ui.text(if (budget > 0) TripDates.money(budget) else "Ví dụ: 5.000.000 ₫", 12f, true, ProfileUi.TEAL)
        val perPersonLabel = ui.text(if (budget > 0) "Khoảng ${TripDates.money(budget / people)}/người" else "", 12f, false, ProfileUi.MUTED)

        editInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                budgetText = s.toString().trim()
                formattedLabel.text = if (budget > 0) TripDates.money(budget) else "Nhập ngân sách lớn hơn 0 ₫"
                perPersonLabel.text = if (budget > 0) "Khoảng ${TripDates.money(budget / people)}/người" else ""
                changed()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        inputCard.addView(editInput, LinearLayout.LayoutParams(0, -2, 1f))
        budgetBox.addView(inputCard)
        gap(budgetBox, 6)

        budgetBox.addView(formattedLabel)
        gap(budgetBox, 4)
        budgetBox.addView(perPersonLabel)
        body.addView(budgetBox)
        gap(body, 12)

        // Các nút chọn giá trị có sẵn
        val presetRow = ui.row()
        listOf(1_000_000L, 3_000_000L, 5_000_000L, 10_000_000L).forEachIndexed { i, value ->
            val isSelected = budget == value
            val chip = ui.text("${value / 1_000_000} triệu", 12f, isSelected, if (isSelected) Color.WHITE else ProfileUi.INK).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(if (isSelected) ProfileUi.TEAL else Color.WHITE, 14, if (isSelected) ProfileUi.TEAL else BORDER)
                setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
                isFocusable = true
                setOnClickListener {
                    editInput.setText(value.toString())
                    editInput.setSelection(editInput.text.length)
                }
                addTouchEffect(this)
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i > 0) leftMargin = ui.dp(6)
            })
        }
        body.addView(presetRow)
    }

    private fun makeDateBox(label: String, value: String, iconRes: Int, iconTint: Int, onClick: () -> Unit): View {
        return ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            isFocusable = true
            setOnClickListener { onClick() }
            addTouchEffect(this)

            val row = ui.row()
            val iconCircle = FrameLayout(this@AiTripPlannerActivity).apply {
                background = ui.rounded(if (iconTint == CORAL) 0xFFFFF1EC.toInt() else SELECTED_BG, 10)
                addView(ui.icon(iconRes, 14, iconTint),
                    FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
            }
            row.addView(iconCircle, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            ui.addGap(row, 8)
            row.addView(ui.text(label, 12f, false, ProfileUi.MUTED))
            addView(row)
            ui.addGap(this, 8)
            addView(ui.text(if (value.isBlank()) "Chưa chọn" else TripDates.label(value), 14f, true, ProfileUi.INK))
        }
    }

    // ─── TRANG 3: CHỌN ĐIỂM ĐẾN (KHÔNG CÓ THANH TIẾN TRÌNH) ─────────────────────────────

    private fun destinations(body: LinearLayout, changed: () -> Unit) {
        title(body, getString(R.string.trip_region_picker_title), getString(R.string.trip_ai_region_help))

        // Thanh tìm kiếm cải tiến với nút ghim bản đồ màu san hô (giống hệt chế độ lập kế hoạch thủ công)
        val searchBox = ui.row().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(6), ui.dp(6))
            gravity = Gravity.CENTER_VERTICAL
        }
        searchBox.addView(ui.icon(R.drawable.ic_search, 20, ProfileUi.MUTED))
        ui.addGap(searchBox, 8)

        val searchInput = EditText(this).apply {
            hint = getString(R.string.trip_search_regions)
            typeface = ResourcesCompat.getFont(this@AiTripPlannerActivity, R.font.inter_regular)
            textSize = 14f
            setSingleLine()
            background = null
            setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
            setTextColor(ProfileUi.INK)
            setHintTextColor(ProfileUi.MUTED)
            setText(searchQuery)
            setSelection(searchQuery.length)
            minimumHeight = ui.dp(48)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, _ ->
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    hideKeyboard()
                    clearFocus()
                    true
                } else false
            }
        }
        searchBox.addView(searchInput, LinearLayout.LayoutParams(0, -2, 1f))

        val clearBtn = ui.text("×", 22f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            contentDescription = "Xóa tìm kiếm"
            isFocusable = true
            visibility = if (searchInput.text.isEmpty()) View.INVISIBLE else View.VISIBLE
            setOnClickListener {
                searchInput.setText("")
                searchInput.requestFocus()
            }
        }
        searchBox.addView(clearBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))

        // Nút ghim bản đồ màu san hô (giống hệt chế độ thủ công)
        val mapBtn = FrameLayout(this).apply {
            contentDescription = "Mở bản đồ điểm đến"
            isFocusable = true
            background = ui.rounded(Color.parseColor("#FFF1EC"), 12)
            addView(ui.icon(R.drawable.ic_map_pin, 18, CORAL),
                FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            setOnClickListener { openDestinationMap() }
            addTouchEffect(this)
        }
        searchBox.addView(mapBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        body.addView(searchBox)
        gap(body, 18)

        body.addView(ui.text(getString(R.string.trip_catalog_regions), 17f, true, ProfileUi.INK))
        gap(body, 12)

        val listHolder = ui.column()
        body.addView(listHolder)

        fun retryRegions(container: LinearLayout) {
            gap(container, 12)
            container.addView(ui.action("Thử tải lại") { viewModel.loadRegions(forceRefresh = true) })
        }

        fun showManualOption(message: Int = R.string.trip_ai_manual_fallback_help) {
            gap(listHolder, 8)
            listHolder.addView(ui.text(getString(message), 12f, false, ProfileUi.MUTED))
            listHolder.addView(manualFallbackButton())
        }

        fun refill(query: String) {
            listHolder.removeAllViews()
            changed()
            val state = viewModel.regions.value
            renderedRegions = state
            val regions = when (state) {
                is Regions.Ready -> state.items
                Regions.Failed -> {
                    listHolder.addView(ui.text("Không thể tải danh mục điểm đến.", 14f, false, ProfileUi.INK))
                    retryRegions(listHolder)
                    showManualOption(R.string.trip_ai_manual_catalog_unavailable)
                    return
                }
                Regions.Idle, Regions.Loading -> {
                    listHolder.addView(ui.text("Đang tải danh mục điểm đến…", 14f, false, ProfileUi.MUTED))
                    return
                }
            }
            if (regions.isEmpty()) {
                listHolder.addView(ui.text("Danh mục chưa có khu vực nào.", 14f, false, ProfileUi.MUTED))
                retryRegions(listHolder)
                showManualOption()
                return
            }
            val matches = regions.matchingManualRegions(query)
            viewModel.region(pendingDestination)?.let { selected ->
                listHolder.addView(ui.text("Đã chọn: ${selected.name}" +
                    if (matches.none { it.id == selected.id }) " · ngoài kết quả tìm kiếm" else "",
                    14f, true, ProfileUi.TEAL))
                gap(listHolder, 12)
            }
            if (matches.isEmpty()) {
                listHolder.addView(ui.text(getString(R.string.trip_ai_regions_no_match), 14f, false, ProfileUi.MUTED))
                showManualOption()
                return
            }
            matches.forEach { d ->
                val isSelected = d.id == pendingDestination
                val card = ui.row().apply {
                    background = ui.rounded(if (isSelected) SELECTED_BG else Color.WHITE, 16, if (isSelected) ProfileUi.TEAL else BORDER)
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12))
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    contentDescription = d.name
                    setOnClickListener {
                        hideKeyboard()
                        pendingDestination = d.id
                        refill(searchInput.text.toString())
                    }
                    addTouchEffect(this)
                }
                val preview = regionPreviews[d.id]
                val img = ImageView(this).apply {
                    TripImages.load(this, preview?.photo?.url, R.drawable.bg_place_placeholder, 240)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(Color.WHITE, 12)
                    clipToOutline = true
                    contentDescription = preview?.photo?.placeName
                }
                card.addView(img, LinearLayout.LayoutParams(ui.dp(68), ui.dp(68)))

                val info = ui.column().apply { setPadding(ui.dp(12), 0, ui.dp(8), 0) }
                info.addView(ui.text(d.name, 16f, true, ProfileUi.INK))
                ui.addGap(info, 2)
                info.addView(ui.text(regionSubtitle(d), 12f, false, ProfileUi.MUTED))
                val tags = preview?.categoryCodes.orEmpty().joinToString(" · ", transform = ::catalogCategoryLabel)
                if (tags.isNotEmpty()) {
                    ui.addGap(info, 2)
                    info.addView(ui.text(tags, 12f, false, ProfileUi.MUTED))
                }
                card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

                // Dấu chọn một đáp án
                val radio = FrameLayout(this).apply {
                    background = ui.rounded(if (isSelected) ProfileUi.TEAL else Color.WHITE, 12, if (isSelected) null else BORDER)
                    if (isSelected) {
                        val check = ui.icon(R.drawable.settings_ic_check, 12, Color.WHITE)
                        addView(check, FrameLayout.LayoutParams(ui.dp(12), ui.dp(12), Gravity.CENTER))
                    }
                }
                card.addView(radio, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))

                listHolder.addView(card)
                gap(listHolder, 10)
            }
        }

        refillRegionList = { refill(searchQuery) }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearBtn.visibility = if (s.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
                searchQuery = s?.toString().orEmpty()
                refill(searchQuery)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        refill(searchQuery)
    }

    private fun regionSubtitle(region: CatalogRegion): String = when {
        region.countryCode.equals("VN", ignoreCase = true) -> "Việt Nam"
        region.countryCode.isNotBlank() -> region.countryCode
        else -> "Điểm đến"
    }

    private fun openDestinationMap() {
        val query = searchQuery.trim().ifBlank { viewModel.region(pendingDestination)?.name ?: "Việt Nam" }
        val encoded = Uri.encode(query)
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")))
            } catch (_: ActivityNotFoundException) {
                toast("Không tìm thấy ứng dụng bản đồ hoặc trình duyệt trên thiết bị")
            }
        }
    }

    // ─── TRANG 4: CHỌN NGÀY ĐI (KHÔNG CÓ THANH TIẾN TRÌNH) ──────────────────────────────

    private fun openDates() {
        pendingStart = start
        pendingEnd = end
        choosingEnd = false
        month = (TripDates.parse(start) ?: Calendar.getInstance()).apply { set(Calendar.DAY_OF_MONTH, 1) }
        go(DATES)
    }

    private fun dates(body: LinearLayout) {
        title(body, "Bạn sẽ đi khi nào?", "Chọn ngày bắt đầu và ngày kết thúc · Tối đa 30 ngày.")

        // Nhãn điểm đến
        val destBadge = ui.row().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            gravity = Gravity.CENTER_VERTICAL
        }
        destBadge.addView(ui.icon(R.drawable.ic_map_pin, 18, ProfileUi.TEAL))
        ui.addGap(destBadge, 10)
        val destInfo = ui.column()
        destInfo.addView(ui.text(destination?.name ?: "Chưa chọn điểm đến", 15f, true, ProfileUi.INK))
        destInfo.addView(ui.text(destination?.let(::regionSubtitle) ?: "Việt Nam", 11f, false, ProfileUi.MUTED))
        destBadge.addView(destInfo, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(destBadge)
        gap(body, 14)

        // Các thẻ chọn ngày
        val dateRow = ui.row()
        val sBox = makeDateBox("Ngày bắt đầu", pendingStart, R.drawable.ic_calendar, ProfileUi.TEAL) { choosingEnd = false; render() }
        val eBox = makeDateBox("Ngày kết thúc", pendingEnd, R.drawable.ic_calendar, CORAL) { choosingEnd = true; render() }
        dateRow.addView(sBox, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        dateRow.addView(eBox, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.dp(6) })
        body.addView(dateRow)
        gap(body, 16)

        // Lịch theo tháng
        val calCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
        }
        val head = ui.row()
        val canPrev = TripDates.iso(month) > today.take(7) + "-01"
        val prevBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            isFocusable = true
            isEnabled = canPrev
            alpha = if (canPrev) 1f else .35f
            setOnClickListener { month.add(Calendar.MONTH, -1); render() }
            val t = ui.text("‹", 18f, true, ProfileUi.INK).apply { gravity = Gravity.CENTER }
            addView(t, FrameLayout.LayoutParams(-1, -1))
            addTouchEffect(this)
        }
        head.addView(prevBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))

        val mTitle = ui.text("Tháng ${month.get(Calendar.MONTH) + 1}, ${month.get(Calendar.YEAR)}", 16f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
        }
        head.addView(mTitle, LinearLayout.LayoutParams(0, -2, 1f))

        val nextBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            isFocusable = true
            setOnClickListener { month.add(Calendar.MONTH, 1); render() }
            val t = ui.text("›", 18f, true, ProfileUi.INK).apply { gravity = Gravity.CENTER }
            addView(t, FrameLayout.LayoutParams(-1, -1))
            addTouchEffect(this)
        }
        head.addView(nextBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        calCard.addView(head)
        gap(calCard, 12)

        // Lưới ngày trong tháng chia đều 7 cột hiển thị trọn vẹn trong thẻ, không bị cuộn ngang.
        val grid = ui.column()
        // Tiêu đề các thứ trong tuần
        val week = ui.row()
        listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").forEachIndexed { i, label ->
            val w = ui.text(label, 12f, true, if (i == 6) CORAL else ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
            }
            week.addView(w, LinearLayout.LayoutParams(0, ui.dp(30), 1f))
        }
        grid.addView(week)

        val offset = (month.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val total = month.getActualMaximum(Calendar.DAY_OF_MONTH)
        repeat((offset + total + 6) / 7) { w ->
            val r = ui.row()
            repeat(7) { c ->
                val day = w * 7 + c - offset + 1
                val date = if (day in 1..total) {
                    TripDates.iso((month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, day) })
                } else ""
                val edge = date.isNotEmpty() && (date == pendingStart || date == pendingEnd)
                val inRange = date.isNotEmpty() && pendingStart.isNotBlank() && pendingEnd.isNotBlank() &&
                    date >= pendingStart && date <= pendingEnd
                val cell = ui.text(if (date.isBlank()) "" else "$day", 13f, edge,
                    if (edge) Color.WHITE else if (date < today) 0xFFCBD5E1.toInt() else ProfileUi.INK).apply {
                    gravity = Gravity.CENTER
                    if (edge) {
                        background = ui.rounded(ProfileUi.TEAL, 20)
                    } else if (inRange) {
                        background = ui.rounded(SELECTED_BG, 0)
                    }
                    isEnabled = date.isNotBlank() && date >= today
                    contentDescription = if (date.isNotBlank()) "Chọn ngày ${TripDates.label(date)}" else null
                    setOnClickListener {
                        if (!choosingEnd || pendingStart.isBlank() || date < pendingStart) {
                            pendingStart = date
                            pendingEnd = ""
                            choosingEnd = true
                        } else if (TripDates.days(pendingStart, date) <= 30) {
                            pendingEnd = date
                            choosingEnd = false
                        } else {
                            toast("Chuyến đi tối đa 30 ngày")
                        }
                        render()
                    }
                }
                r.addView(cell, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
            }
            grid.addView(r)
        }
        calCard.addView(grid)
        body.addView(calCard)
        gap(body, 14)

        // Chỉ báo thời lượng
        val daysCount = if (datesValid(pendingStart, pendingEnd)) TripDates.days(pendingStart, pendingEnd) else 0
        val durText = if (daysCount > 0) {
            "◷  $daysCount ngày ${daysCount - 1} đêm · Đã chọn"
        } else if (choosingEnd) {
            "Chọn ngày kết thúc"
        } else {
            "Chọn ngày bắt đầu"
        }
        body.addView(ui.text(durText, 13f, true, ProfileUi.TEAL))
        gap(body, 18)

        body.addView(ui.text("Chọn nhanh", 15f, true, ProfileUi.INK))
        gap(body, 10)
        val quick = ui.row()
        listOf(3, 5, 7).forEach { d ->
            val btn = ui.text("$d ngày", 13f, false, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(Color.WHITE, 14, BORDER)
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
                isFocusable = true
                setOnClickListener {
                    if (pendingStart.isBlank() || pendingStart < today) pendingStart = today
                    pendingEnd = TripDates.plus(pendingStart, d - 1)
                    choosingEnd = false
                    render()
                }
                addTouchEffect(this)
            }
            quick.addView(btn, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
        }
        body.addView(quick)
    }

    // ─── TRANG 1: GU DU LỊCH CỦA BẠN (2/3) ────────────────────────────────────

    private fun taste(body: LinearLayout, changed: () -> Unit) {
        title(body, "Gu du lịch của bạn là gì?", "Chọn những trải nghiệm bạn yêu thích để định hình hành trình.")

        val interestSectionHeader = ui.row()
        interestSectionHeader.addView(ui.icon(R.drawable.ic_compass, 18, ProfileUi.TEAL))
        ui.addGap(interestSectionHeader, 8)
        interestSectionHeader.addView(ui.text("Bạn thích trải nghiệm gì?", 16f, true, ProfileUi.INK))
        body.addView(interestSectionHeader)
        gap(body, 4)
        body.addView(ui.text("Ưu tiên các sở thích đã chọn. Nếu ít điểm phù hợp, lịch trình có thể gồm loại địa điểm khác.", 12f, false, ProfileUi.MUTED))
        gap(body, 12)

        val interestOptions = listOf(
            Interest.FOOD to R.drawable.ic_food,
            Interest.NATURE to R.drawable.ic_mountain,
            Interest.BEACH to R.drawable.ic_beach,
            Interest.CULTURE to R.drawable.ic_culture
        )

        interestOptions.chunked(2).forEach { pair ->
            val row = ui.row()
            pair.forEachIndexed { i, (interest, iconRes) ->
                val isSelected = interest in interests
                val label = interest.label
                val card = ui.row().apply {
                    background = ui.rounded(if (isSelected) SELECTED_BG else Color.WHITE, 16, if (isSelected) ProfileUi.TEAL else BORDER)
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                    minimumHeight = ui.dp(60)
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    contentDescription = "$label, ${if (isSelected) "đã chọn" else "chưa chọn"}"
                    addTouchEffect(this)
                }

                // Ô biểu tượng có nền khi được chọn
                val iconBox = FrameLayout(this).apply {
                    background = ui.rounded(if (isSelected) ProfileUi.TEAL else 0xFFF0F6F5.toInt(), 12)
                    addView(ui.icon(iconRes, 20, if (isSelected) Color.WHITE else ProfileUi.MUTED),
                        FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
                }
                card.addView(iconBox, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))
                ui.addGap(card, 10)

                val labelView = ui.text(label, 14f, true, ProfileUi.INK)
                card.addView(labelView, LinearLayout.LayoutParams(0, -2, 1f))

                // Vòng tròn đánh dấu
                val check = FrameLayout(this).apply {
                    background = ui.rounded(if (isSelected) ProfileUi.TEAL else Color.WHITE, 10, if (isSelected) null else BORDER)
                    if (isSelected) {
                        val checkIcon = ui.icon(R.drawable.settings_ic_check, 10, Color.WHITE)
                        addView(checkIcon, FrameLayout.LayoutParams(ui.dp(10), ui.dp(10), Gravity.CENTER))
                    }
                }
                card.addView(check, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))

                card.setOnClickListener {
                    if (!interests.add(interest)) interests.remove(interest)
                    changed()
                    render()
                }

                row.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (i > 0) leftMargin = ui.dp(10)
                })
            }
            body.addView(row)
            gap(body, 10)
        }

        val counterBadge = ui.row().apply {
            background = ui.rounded(SELECTED_BG, 12, ProfileUi.TEAL)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
        }
        counterBadge.addView(ui.icon(R.drawable.ic_star, 14, ProfileUi.TEAL))
        ui.addGap(counterBadge, 6)
        counterBadge.addView(ui.text(if (interests.isEmpty()) "Vui lòng chọn ít nhất 1 sở thích" else "✓ Đã chọn ${interests.size} sở thích", 12f, true, ProfileUi.TEAL))
        body.addView(counterBadge)
        gap(body, 22)

        // Mục: Nhịp độ chuyến đi
        val paceSectionHeader = ui.row()
        paceSectionHeader.addView(ui.icon(R.drawable.ic_sun, 18, ProfileUi.TEAL))
        ui.addGap(paceSectionHeader, 8)
        paceSectionHeader.addView(ui.text("Nhịp độ chuyến đi", 16f, true, ProfileUi.INK))
        body.addView(paceSectionHeader)
        gap(body, 4)
        body.addView(ui.text("Bạn muốn tận hưởng hành trình theo cách nào?", 12f, false, ProfileUi.MUTED))
        gap(body, 12)

        val paceOptions = listOf(
            Triple(Pace.RELAXED, "Ít điểm đến, nhiều thời gian thư giãn", R.drawable.ic_sun),
            Triple(Pace.BALANCED, "Khám phá và nghỉ ngơi vừa đủ", R.drawable.ic_compass),
            Triple(Pace.ACTIVE, "Nhiều trải nghiệm, lịch trình phong phú", R.drawable.ic_mountain)
        )
        paceOptions.forEach { (option, desc, iconRes) ->
            val label = option.label
            val isSelected = pace == option
            val pCard = ui.row().apply {
                background = ui.rounded(if (isSelected) SELECTED_BG else Color.WHITE, 16, if (isSelected) ProfileUi.TEAL else BORDER)
                setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                contentDescription = "$label, $desc"
                setOnClickListener {
                    pace = option
                    render()
                }
                addTouchEffect(this)
            }
            val pIconBox = FrameLayout(this).apply {
                background = ui.rounded(if (isSelected) ProfileUi.TEAL else 0xFFF0F6F5.toInt(), 12)
                addView(ui.icon(iconRes, 20, if (isSelected) Color.WHITE else ProfileUi.MUTED),
                    FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
            }
            pCard.addView(pIconBox, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))
            ui.addGap(pCard, 12)
            val pCol = ui.column()
            pCol.addView(ui.text(label, 15f, true, ProfileUi.INK))
            ui.addGap(pCol, 2)
            pCol.addView(ui.text(desc, 12f, false, ProfileUi.MUTED))
            pCard.addView(pCol, LinearLayout.LayoutParams(0, -2, 1f))

            val radio = FrameLayout(this).apply {
                background = ui.rounded(if (isSelected) ProfileUi.TEAL else Color.WHITE, 10, if (isSelected) null else BORDER)
                if (isSelected) {
                    val dot = ui.icon(R.drawable.settings_ic_check, 10, Color.WHITE)
                    addView(dot, FrameLayout.LayoutParams(ui.dp(10), ui.dp(10), Gravity.CENTER))
                }
            }
            pCard.addView(radio, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))

            body.addView(pCard)
            gap(body, 10)
        }
    }

    // ─── TRANG 2: XÁC NHẬN YÊU CẦU (3/3) ──────────────────────────────────────

    private fun review(body: LinearLayout) {
        title(body, "Sẵn sàng cho\nchuyến đi của bạn?", "Kiểm tra một lần, để lịch trình gần với điều bạn mong muốn.")

        generationError?.let { message ->
            val errorCard = ui.column().apply {
                background = ui.rounded(0xFFFFF4F1.toInt(), 16, CORAL)
                setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            }
            errorCard.addView(ui.text("Chưa tạo được lịch trình", 14f, true, CORAL))
            ui.addGap(errorCard, 6)
            errorCard.addView(ui.text(message, 13f, false, ProfileUi.INK))
            ui.addGap(errorCard, 6)
            errorCard.addView(ui.text("Chưa lưu chuyến đi nào. Bạn có thể thử lại hoặc tự lên lịch trình.", 12f, false, ProfileUi.MUTED))
            errorCard.addView(manualFallbackButton())
            body.addView(errorCard)
            gap(body, 14)
        }

        val summaryCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            clipToOutline = true
        }

        // Ảnh nổi bật
        val heroImg = ImageView(this).apply {
            TripImages.load(this, destination?.id?.let(::regionPhoto), R.drawable.bg_place_placeholder, 900)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        summaryCard.addView(heroImg, LinearLayout.LayoutParams(-1, ui.dp(160)))

        val summaryContent = ui.column().apply {
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(16))
        }

        // Tên điểm đến + nút chỉnh sửa
        val headRow = ui.row()
        val destCol = ui.column()
        destCol.addView(ui.text(destination?.name.orEmpty(), 20f, true, ProfileUi.INK))
        ui.addGap(destCol, 2)
        destCol.addView(ui.text(destination?.let(::regionSubtitle) ?: "Việt Nam", 12f, false, ProfileUi.MUTED))
        headRow.addView(destCol, LinearLayout.LayoutParams(0, -2, 1f))

        val editInfoBtn = ui.text("Sửa", 13f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
            isFocusable = true
            setOnClickListener { go(INFO) }
            addTouchEffect(this)
        }
        headRow.addView(editInfoBtn, LinearLayout.LayoutParams(-2, -2))
        summaryContent.addView(headRow)
        gap(summaryContent, 16)

        // Lưới thông tin chi tiết 2x2
        val g1 = ui.row().apply { minimumHeight = ui.dp(60) }
        g1.addView(summaryDetailBox(R.drawable.ic_calendar, "Thời lượng", "${TripDates.days(start, end)} ngày ${TripDates.days(start, end) - 1} đêm"),
            LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = ui.dp(6) })
        g1.addView(summaryDetailBox(R.drawable.ic_person, "Người đồng hành", "$travelType · $people người"),
            LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = ui.dp(6) })
        summaryContent.addView(g1)
        gap(summaryContent, 10)

        val g2 = ui.row().apply { minimumHeight = ui.dp(60) }
        g2.addView(summaryDetailBox(R.drawable.ic_wallet, "Ngân sách tổng", TripDates.money(budget)),
            LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = ui.dp(6) })
        g2.addView(summaryDetailBox(R.drawable.ic_compass, "Nhịp độ", pace.label),
            LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = ui.dp(6) })
        summaryContent.addView(g2)
        gap(summaryContent, 16)

        // Đường phân cách
        summaryContent.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
        gap(summaryContent, 14)

        // Mục sở thích
        val tasteHead = ui.row()
        tasteHead.addView(ui.text("Gu du lịch của bạn", 14f, true, ProfileUi.INK), LinearLayout.LayoutParams(0, -2, 1f))
        val editTasteBtn = ui.text("Sửa", 13f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
            isFocusable = true
            setOnClickListener { go(TASTE) }
            addTouchEffect(this)
        }
        tasteHead.addView(editTasteBtn, LinearLayout.LayoutParams(-2, -2))
        summaryContent.addView(tasteHead)
        gap(summaryContent, 10)

        summaryContent.addView(ui.text(interests.joinToString(" · ") { it.label }, 13f, false, ProfileUi.MUTED))
        summaryCard.addView(summaryContent)
        body.addView(summaryCard)
        gap(body, 16)

        // Thẻ ghi chú
        val noteCard = ui.column().apply {
            background = ui.rounded(SELECTED_BG, 16, ProfileUi.TEAL)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        }
        val noteHead = ui.row()
        noteHead.addView(ui.icon(R.drawable.ic_star, 18, ProfileUi.TEAL))
        ui.addGap(noteHead, 8)
        noteHead.addView(ui.text("Lịch trình đề xuất", 14f, true, ProfileUi.INK))
        noteCard.addView(noteHead)
        gap(noteCard, 6)
        noteCard.addView(ui.text(getString(R.string.trip_ai_review_note), 12f, false, ProfileUi.MUTED))
        ui.addGap(noteCard, 2)
        noteCard.addView(ui.text("Bạn có thể đổi địa điểm, thời gian và thứ tự trước khi lưu.", 11f, false, ProfileUi.MUTED))
        body.addView(noteCard)
    }

    private fun generationPage(body: LinearLayout) {
        body.gravity = Gravity.CENTER_HORIZONTAL
        // Leave room for the status and cancel action on compact screens; large text can still scroll.
        val compact = resources.configuration.screenHeightDp < 680
        gap(body, if (compact) 8 else 22)
        body.addView(ui.text("MỘT CHÚT NỮA THÔI", 11f, true, ProfileUi.TEAL).apply {
            letterSpacing = .16f
            gravity = Gravity.CENTER
        })
        gap(body, if (compact) 12 else 24)
        val orbitSize = if (compact) 144 else 192
        val spinnerSize = if (compact) 118 else 156
        val iconRingSize = if (compact) 82 else 106
        val starSize = if (compact) 32 else 40
        val orbit = FrameLayout(this).apply {
            background = ui.rounded(SELECTED_BG, orbitSize / 2)
        }
        orbit.addView(android.widget.ProgressBar(this).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(ProfileUi.TEAL)
            contentDescription = "Đang tạo lịch trình"
        }, FrameLayout.LayoutParams(ui.dp(spinnerSize), ui.dp(spinnerSize), Gravity.CENTER))
        orbit.addView(FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, iconRingSize / 2)
            elevation = ui.dp(4).toFloat()
            addView(ui.icon(R.drawable.ic_star, starSize, ProfileUi.TEAL),
                FrameLayout.LayoutParams(ui.dp(starSize), ui.dp(starSize), Gravity.CENTER))
        }, FrameLayout.LayoutParams(ui.dp(iconRingSize), ui.dp(iconRingSize), Gravity.CENTER))
        body.addView(orbit, LinearLayout.LayoutParams(ui.dp(orbitSize), ui.dp(orbitSize)))
        if (android.provider.Settings.Global.getFloat(
                contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        ) {
            orbit.startAnimation(android.view.animation.ScaleAnimation(
                .95f, 1.03f, .95f, 1.03f,
                android.view.animation.Animation.RELATIVE_TO_SELF, .5f,
                android.view.animation.Animation.RELATIVE_TO_SELF, .5f
            ).apply {
                duration = 900
                repeatCount = android.view.animation.Animation.INFINITE
                repeatMode = android.view.animation.Animation.REVERSE
                interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            })
        }
        gap(body, 26)
        body.addView(ui.text("Đang tạo lịch trình\ncủa riêng bạn", 26f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
        })
        gap(body, 10)
        body.addView(ui.text("Một hành trình hợp gu, từng ngày đầy cảm hứng.", 13f, false, ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
        })
        gap(body, 24)
        val card = ui.column().apply {
            background = ui.rounded(Color.WHITE, 22, BORDER)
            setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
        }
        val destinationRow = ui.row()
        destinationRow.addView(ui.icon(R.drawable.ic_trip, 24, ProfileUi.TEAL))
        ui.addGap(destinationRow, 10)
        destinationRow.addView(ui.text("${destination?.name.orEmpty()} · ${TripDates.days(start, end)} ngày", 15f, true, ProfileUi.INK))
        card.addView(destinationRow)
        gap(card, 12)
        card.addView(ui.text("Đang tạo lịch trình từ danh mục đã xác minh…", 12f, false, ProfileUi.MUTED).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        body.addView(card, LinearLayout.LayoutParams(-1, -2))
        gap(body, 18)
        body.addView(ui.text("Chưa lưu chuyến đi nào.\nBạn có thể chỉnh sửa mọi thứ trước khi lưu.", 11f, false, ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
        })
        gap(body, 16)
        body.addView(ui.text("Hủy và quay lại chỉnh yêu cầu", 13f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            isFocusable = true
            setOnClickListener { back() }
            addTouchEffect(this)
        })
    }

    private fun completeGeneration(result: Generation.Ready) {
        if (!checkScope()) return
        viewModel.clearGeneration()
        generationError = null
        // Từ màn hình chỉnh sửa chưa lưu, quay lại bước xem lại, không quay về màn hình đang tải.
        page = REVIEW
        render()
        val editor = PlannerDraftPresentation.attach(
            ManualTripActivity.intentForDraft(this, result.draft, boundScopeKey), result.origin, result.openDays
        )
        toast(PlannerDraftPresentation.heading(editor))
        startActivity(editor)
    }

    private fun manualFallbackButton(): View = ui.text(getString(R.string.trip_ai_manual_fallback), 13f, true, ProfileUi.TEAL).apply {
        gravity = Gravity.CENTER
        background = ui.rounded(Color.WHITE, 12, BORDER)
        minimumHeight = ui.dp(48)
        setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
        isFocusable = true
        setOnClickListener { openManualFallback() }
        addTouchEffect(this)
    }

    private fun openManualFallback() {
        if (!checkScope()) return
        val fromPicker = page == DESTINATION
        if (!fromPicker && (page != REVIEW || generationError == null || viewModel.generation.value != Generation.Idle)) return
        val region = if (fromPicker) viewModel.region(pendingDestination) ?: destination else destination
        val handoff = PlannerManualHandoff(
            regionId = region?.id ?: destinationId,
            regionName = region?.name ?: destinationName,
            start = start,
            end = end,
            people = people,
            budgetText = budgetText,
            travelType = travelType,
            interests = ArrayList(interests.map(Interest::label)),
            pace = pace.label,
            regionQuery = searchQuery.take(MAX_CUSTOM_DESTINATION_NAME_LENGTH).dropLastWhile { it.isHighSurrogate() },
            chooseDestination = fromPicker
        )
        hideKeyboard()
        startActivity(ManualTripActivity.intentForHandoff(this, boundScopeKey, handoff))
    }

    private fun summaryDetailBox(iconRes: Int, label: String, value: String): View {
        val col = ui.column().apply {
            background = ui.rounded(0xFFF7FAF9.toInt(), 12, BORDER)
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            minimumHeight = ui.dp(56)
        }
        val top = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ui.icon(iconRes, 14, ProfileUi.TEAL))
        ui.addGap(top, 6)
        top.addView(ui.text(label, 11f, false, ProfileUi.MUTED))
        col.addView(top)
        ui.addGap(col, 4)
        col.addView(ui.text(value, 13f, true, ProfileUi.INK).apply {
            // Dành cùng một vùng hai dòng cho mọi giá trị; hiển thị đầy đủ nhãn người đồng hành.
            minLines = 2
            gravity = Gravity.TOP
        }, LinearLayout.LayoutParams(-1, -2))
        return col
    }

    // ─── HÀNH ĐỘNG VÀ KIỂM TRA HỢP LỆ ────────────────────────────────────────────────

    private fun advance() {
        when (page) {
            DESTINATION -> {
                val selected = viewModel.region(pendingDestination) ?: return
                destinationId = selected.id
                destinationName = selected.name
                go(INFO)
            }
            DATES -> {
                if (datesValid(pendingStart, pendingEnd)) {
                    start = pendingStart
                    end = pendingEnd
                    go(INFO)
                }
            }
            INFO -> {
                val error = informationError()
                if (error == null) go(TASTE) else toast(error)
            }
            TASTE -> {
                if (interests.isNotEmpty()) go(REVIEW) else toast("Vui lòng chọn ít nhất 1 sở thích")
            }
            REVIEW -> {
                val error = informationError()
                val dest = destination
                if (error != null || dest == null) {
                    toast(error ?: "Vui lòng chọn điểm đến")
                    go(INFO)
                    return
                }
                if (interests.isEmpty()) {
                    toast("Vui lòng chọn ít nhất 1 sở thích")
                    go(TASTE)
                    return
                }
                if (!checkScope()) return
                generationError = null
                viewModel.generate(Preferences(dest, start, end, people, budget, travelType, pace, interests.toList()))
            }
        }
    }

    private fun informationError(): String? = when {
        destination == null -> "Vui lòng chọn điểm đến"
        !datesValid(start, end) -> "Vui lòng chọn ngày đi và ngày về hợp lệ"
        travelType.isBlank() -> "Vui lòng chọn người đồng hành"
        budget <= 0 || budget > 999_999_999_999L -> "Vui lòng nhập ngân sách hợp lệ, lớn hơn 0 ₫"
        else -> null
    }

    private fun datesValid(from: String, to: String) = from >= today && TripDates.days(from, to) in 1..30

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun title(body: LinearLayout, heading: String, subtitle: String) {
        body.addView(ui.text(heading, 24f, true, ProfileUi.INK))
        gap(body, 6)
        body.addView(ui.text(subtitle, 13f, false, ProfileUi.MUTED))
        gap(body, 18)
    }

    private fun gap(body: LinearLayout, height: Int = 14) = ui.addGap(body, height)

    private fun addTouchEffect(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(100).start()
                }
            }
            false
        }
    }

    companion object {
        private const val INFO = 0
        private const val TASTE = 1
        private const val REVIEW = 2
        private const val DESTINATION = 3
        private const val DATES = 4
        private const val GENERATING = 5

        private const val BORDER = 0xFFD6E7E4.toInt()
        private const val SELECTED_BG = 0xFFDEF3F0.toInt()
        private const val CORAL = 0xFFC04B22.toInt()
        private const val EXTRA_SCOPE = "planner_scope"

        fun intent(context: Context): Intent =
            intent(context, AuthRepository.from(context).activeStorageScopeKey())

        internal fun intent(context: Context, scopeKey: String): Intent =
            Intent(context, AiTripPlannerActivity::class.java).putExtra(EXTRA_SCOPE, scopeKey)
    }
}
