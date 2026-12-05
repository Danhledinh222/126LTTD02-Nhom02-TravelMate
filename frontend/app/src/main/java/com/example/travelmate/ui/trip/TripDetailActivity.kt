package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.data.local.preferences.MAX_AMOUNT
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.journal.TripJournalActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import com.google.android.material.snackbar.Snackbar
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Tổng quan chỉ đọc với các thẻ lịch trình, ngân sách và địa điểm lân cận. */
class TripDetailActivity : SignedInActivity() {

    private lateinit var ui: ProfileUi
    private val viewModel: TripDetailViewModel by viewModels()
    private var tripId: String = ""
    private var currentTrip: ManualTrip? = null
    private var currentExpenses: List<ExpenseItem> = emptyList()
    private var isLoadingDetail = false
    private var hasFreshDetail = false
    private var loadErrorMessage: String? = null
    private var isMutating = false
        get() = field || viewModel.completing
    private var detailRequestToken = 0
    private var boundScopeKey: String? = null
    private var activeTab: Int = 0 // 0: Tổng quan, 1: Lịch trình, 2: Ngân sách, 3: Khám phá
    private var selectedDay: Int = 0
    private var scroll: ScrollView? = null
    private var scrollY = 0
    private var renderedTab = -1
    private var activeSnackbar: Snackbar? = null
    private var activeDialog: AlertDialog? = null
    private var dialogDraft: TripDialogDraft? = null
    private var expenseDeleteDialog: AlertDialog? = null

    companion object {
        private const val EXTRA_TRIP_ID = "extra_trip_id"
        private const val EXTRA_INITIAL_TAB = "extra_initial_tab"
        private val BORDER = 0xFFD8E5E3.toInt()
        private val CHIP_BG = 0xFFDEF2EF.toInt()
        // Màu nhấn cho chữ: giữ nhãn nhỏ và số tiền âm dễ đọc trên thẻ nền trắng.
        private val LABEL_TEAL = 0xFF386A70.toInt()
        private val NEGATIVE_TEXT = 0xFFA9362E.toInt()

        fun intent(context: Context, tripId: String, initialTab: Int = 0) =
            Intent(context, TripDetailActivity::class.java).apply {
                putExtra(EXTRA_TRIP_ID, tripId)
                putExtra(EXTRA_INITIAL_TAB, initialTab)
            }
    }

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        ui = ProfileUi(this)
        boundScopeKey = savedInstanceState?.getString("bound_scope_key") ?: viewModel.storageScopeKey
        if (savedInstanceState != null && (!viewModel.isScopeCurrent || boundScopeKey != viewModel.storageScopeKey)) {
            finish()
            return
        }
        tripId = savedInstanceState?.getString("trip_id") ?: intent.getStringExtra(EXTRA_TRIP_ID).orEmpty()
        activeTab = savedInstanceState?.getInt("active_tab")
            ?: intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, 3)
        selectedDay = savedInstanceState?.getInt("selected_day") ?: 0
        scrollY = savedInstanceState?.getInt("scroll_y") ?: 0
        dialogDraft = TripDialogDraft.fromBundle(savedInstanceState?.getBundle("active_dialog_draft"))
        renderedTab = activeTab
        loadLocalTrip()
        viewModel.completion.observe(this) { if (it != null) showCompletionIfResumed() }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = showCompletionIfResumed()
        })
        supportFragmentManager.setFragmentResultListener(TripVisitSheet.RESULT, this) { _, result ->
            loadTrip()
            render()
            showBudgetSnackbar(result.getString("message").orEmpty())
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
    }

    private fun navigateBack() {
        if (isTaskRoot) {
            startActivity(Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            })
            finish()
        } else {
            finish()
        }
    }

    override fun onSignedInResume() {
        if (!viewModel.isScopeCurrent || boundScopeKey != viewModel.storageScopeKey) {
            finish()
            return
        }
        scrollY = scroll?.scrollY ?: scrollY
        loadTrip()
        render()
        restoreActiveDialog()
    }

    private fun showCompletionIfResumed() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || isFinishing || isDestroyed) return
        val completion = viewModel.consumeCompletion() ?: return
        if (!viewModel.isScopeCurrent || completion.scope != boundScopeKey) {
            finish()
            return
        }
        if (completion.tripId != tripId) return
        when (val result = completion.result) {
            is TripRepository.RemoteOpResult.Success -> {
                currentTrip = result.data
                startActivity(TripJournalActivity.intent(this, result.data.id))
            }
            is TripRepository.RemoteOpResult.Error -> Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString("bound_scope_key", boundScopeKey)
        outState.putString("trip_id", tripId)
        outState.putInt("active_tab", activeTab)
        outState.putInt("selected_day", selectedDay)
        outState.putInt("scroll_y", scroll?.scrollY ?: scrollY)
        // Lệnh gọi lại khi đóng có thể bị xếp hàng: không mở lại hộp thoại vừa lưu hoặc hủy.
        if (activeDialog?.isShowing != false) dialogDraft?.let { draft ->
            draft.focusedInputId = (activeDialog?.currentFocus as? EditText)?.id ?: draft.focusedInputId
            outState.putBundle("active_dialog_draft", draft.toBundle())
        }
    }

    override fun onDestroy() {
        // Gỡ liên kết trước: hủy cửa sổ cũ không có nghĩa là người dùng bỏ bản nháp.
        activeDialog?.setOnDismissListener(null)
        activeDialog?.dismiss()
        activeDialog = null
        expenseDeleteDialog?.dismiss()
        expenseDeleteDialog = null
        super.onDestroy()
    }

    private fun restoreActiveDialog() {
        if (activeDialog != null) return
        val draft = dialogDraft ?: return
        if (viewModel.isFirebase && !hasFreshDetail && isLoadingDetail) return
        val trip = currentTrip
        if (trip == null || (viewModel.findTrip(trip.id) == null && !viewModel.isFirebase)) {
            if (!isLoadingDetail) dialogDraft = null
            return
        }
        when (draft.type) {
            TripDialogDraft.Type.RENAME -> promptRenameTrip(trip)
            TripDialogDraft.Type.BUDGET -> promptAdjustBudget(trip)
            TripDialogDraft.Type.EXPENSE -> {
                val existing = draft.expenseId?.let { id -> loadExpenses(trip.id).find { it.id == id } }
                if (draft.expenseId != null && existing == null) dialogDraft = null
                else promptAddExpense(existing)
            }
        }
    }

    private fun showDraftDialog(dialog: AlertDialog, draft: TripDialogDraft) {
        activeDialog = dialog
        dialogDraft = draft
        dialog.setOnDismissListener {
            // Việc đóng bất đồng bộ hộp thoại cũ không được xóa bản nháp mới hơn hoặc đã khôi phục.
            if (activeDialog === dialog) {
                activeDialog = null
                if (dialogDraft === draft) dialogDraft = null
            }
        }
        dialog.show()
        if (draft.focusedInputId != 0) dialog.findViewById<View>(draft.focusedInputId)?.requestFocus()
    }

    private fun EditText.doneHidesKeyboard() {
        imeOptions = EditorInfo.IME_ACTION_DONE
        setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                // Nút Hoàn tất chỉ kết thúc nhập liệu, không tự thay đổi tài chính hay ngầm xác nhận.
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(windowToken, 0)
                true
            } else false
        }
    }

    private fun loadLocalTrip() {
        val local = viewModel.findTrip(tripId)
        if (local != null) {
            currentTrip = local
            currentExpenses = viewModel.expenses(tripId)
        } else {
            currentTrip = null
            currentExpenses = emptyList()
        }
    }

    private fun loadTrip() {
        loadLocalTrip()
        refreshDetailAsync()
    }

    private fun refreshDetailAsync() {
        val token = ++detailRequestToken
        isLoadingDetail = true
        loadErrorMessage = null
        viewModel.loadTripDetailAsync(tripId) { result ->
            if (isFinishing || isDestroyed || token != detailRequestToken) return@loadTripDetailAsync
            if (!viewModel.isScopeCurrent || boundScopeKey != viewModel.storageScopeKey) {
                finish()
                return@loadTripDetailAsync
            }
            isLoadingDetail = false
            when (result) {
                is TripRepository.RemoteOpResult.Success -> {
                    hasFreshDetail = true
                    currentTrip = result.data.trip
                    currentExpenses = result.data.expenses
                    loadErrorMessage = null
                    render()
                    restoreActiveDialog()
                }
                is TripRepository.RemoteOpResult.Error -> {
                    if (result.isNotFound) {
                        currentTrip = null
                        currentExpenses = emptyList()
                        dialogDraft = null
                    }
                    loadErrorMessage = result.message
                    render()
                    restoreActiveDialog()
                }
            }
        }
    }

    private fun render() {
        val trip = currentTrip
        if (trip == null) {
            val root = ui.column().apply {
                setBackgroundColor(ProfileUi.PALE)
                setPadding(ui.dp(24), ui.dp(32), ui.dp(24), ui.dp(24))
            }
            root.addView(ui.titleBar("Chi tiết chuyến đi"))
            if (isLoadingDetail) {
                gap(root, 20)
                root.addView(ProgressBar(this), LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
                gap(root, 12)
                root.addView(ui.text("Đang tải chi tiết chuyến đi...", 15f, true))
            } else {
                root.addView(ui.text(loadErrorMessage ?: "Không tìm thấy chuyến đi.", 16f, true))
                gap(root, 12)
                if (loadErrorMessage != null) {
                    root.addView(ui.action("Thử lại") {
                        loadTrip()
                        render()
                    })
                    gap(root, 10)
                }
                root.addView(ui.action("Về danh sách chuyến đi") { finish() })
            }
            setContentView(root)
            ui.insets(root)
            return
        }

        if (renderedTab != activeTab) {
            scrollY = 0
            renderedTab = activeTab
        } else {
            scrollY = scroll?.scrollY ?: scrollY
        }

        val root = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -1)
            setBackgroundColor(ProfileUi.PALE)
        }

        // Thanh điều hướng trên cùng
        root.addView(buildTopBar(trip))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        this.scroll = scroll
        val body = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Phần đầu nổi bật
        body.addView(buildHeroHeader(trip))

        // 4 thẻ điều hướng ngang
        body.addView(buildTabBar())

        // Khung nội dung thẻ
        val content = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), 0)
        }
        body.addView(content)

        val err = loadErrorMessage
        if (err != null) {
            val banner = ui.row().apply {
                background = ui.rounded(0xFFFDF0ED.toInt(), 12, 0xFFE8B4A8.toInt())
                setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
                gravity = Gravity.CENTER_VERTICAL
            }
            banner.addView(ui.text(err, 12f, false, NEGATIVE_TEXT), LinearLayout.LayoutParams(0, -2, 1f))
            gap(banner, 8)
            banner.addView(ui.text("Thử lại", 12f, true, ProfileUi.TEAL).apply {
                setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
                background = ui.rounded(Color.WHITE, 10, BORDER)
                isFocusable = true
                setOnClickListener {
                    loadTrip()
                    render()
                }
            })
            content.addView(banner)
            gap(content, 12)
        } else if (isLoadingDetail && viewModel.isFirebase) {
            val syncNote = ui.text("Đang cập nhật dữ liệu mới nhất…", 12f, false, ProfileUi.MUTED)
            content.addView(syncNote)
            gap(content, 10)
        }

        if (TripLifecycle.isPast(trip, TripDates.iso(java.util.Calendar.getInstance()))) {
            val pastBanner = ui.text("Chuyến đi đã kết thúc · Xem tổng kết chuyến đi →", 12f, true, ProfileUi.TEAL).apply {
                background = ui.rounded(CHIP_BG, 10)
                setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
                isFocusable = true
                setOnClickListener {
                    startActivity(TripSummaryActivity.intent(this@TripDetailActivity, trip.id))
                }
            }
            content.addView(pastBanner)
            gap(content, 8)
            content.addView(ui.action("Mở nhật ký hành trình") {
                if (viewModel.isScopeCurrent && boundScopeKey == viewModel.storageScopeKey) {
                    startActivity(TripJournalActivity.intent(this, trip.id))
                }
            })
            gap(content, 16)
        }

        when (activeTab) {
            0 -> renderOverviewTab(content, trip)
            1 -> renderItineraryTab(content, trip)
            2 -> renderBudgetTab(content, trip)
            3 -> renderExploreTab(content, trip)
        }

        setContentView(root)
        ui.insets(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(navBars.left, statusBars.top, navBars.right, 0)
            body.setPadding(0, 0, 0, ui.dp(16) + maxOf(navBars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)
        val restoredY = scrollY
        scroll.post { scroll.scrollTo(0, restoredY) }
    }

    // ─── Thanh trên cùng ─────────────────────────────────────────────────────────────

    private fun buildTopBar(trip: ManualTrip): View {
        val bar = ui.row().apply {
            setBackgroundColor(Color.WHITE)
            minimumHeight = ui.dp(60)
            setPadding(ui.dp(8), ui.dp(4), ui.dp(16), ui.dp(4))
        }

        // Nút quay lại
        val backBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            isFocusable = true
            contentDescription = "Quay lại"
            addView(ui.text("←", 20f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { navigateBack() }
        }
        bar.addView(backBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply {
            marginStart = ui.dp(8)
            marginEnd = ui.dp(12)
        })

        // Tiêu đề
        bar.addView(ui.text("Chi tiết chuyến đi", 17f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, -2, 1f))

        val homeBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            contentDescription = "Về trang chủ"
            isFocusable = true
            addView(ui.icon(R.drawable.ic_home, 20, ProfileUi.TEAL),
                FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
            setOnClickListener {
                startActivity(Intent(this@TripDetailActivity, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                ))
                finish()
            }
        }
        bar.addView(homeBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply {
            marginEnd = ui.dp(8)
        })

        // Menu tùy chọn (···)
        val menuBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 18, BORDER)
            isFocusable = true
            contentDescription = "Tùy chọn chuyến đi"
            addView(ui.text("···", 18f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { showTripOptions(trip) }
        }
        bar.addView(menuBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))

        return bar
    }

    // ─── Phần đầu nổi bật ─────────────────────────────────────────────────────────

    private fun buildHeroHeader(trip: ManualTrip): View {
        val header = ui.column().apply { setBackgroundColor(ProfileUi.INK) }
        val hero = FrameLayout(this)

        // Ảnh bìa
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            TripImages.loadCover(this, trip, 900)
        }
        hero.addView(img, FrameLayout.LayoutParams(-1, ui.dp(160)))

        // Lớp phủ chuyển màu
        hero.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#15000000"), Color.parseColor("#990D2F35"))
            )
        }, FrameLayout.LayoutParams(-1, ui.dp(160)))

        // Nút chia sẻ ở góc trên phải
        val shareBtn = ui.row().apply {
            background = ui.rounded(Color.WHITE, 16)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
            isFocusable = true
            contentDescription = "Chia sẻ chuyến đi"
            setOnClickListener { shareTrip(trip) }
        }
        shareBtn.addView(ui.icon(R.drawable.ic_trip, 14, ProfileUi.INK))
        gap(shareBtn, 6)
        shareBtn.addView(ui.text("Chia sẻ", 11f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        hero.addView(shareBtn, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(0, ui.dp(12), ui.dp(16), 0)
        })

        header.addView(hero)

        // Thông tin chuyến đi nằm dưới ảnh bìa, trên nền tối đồng bộ với vùng nổi bật
        val infoCol = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(14), ui.dp(20), ui.dp(16))
        }

        infoCol.addView(ui.text(trip.name, 22f, true, Color.WHITE).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        gap(infoCol, 6)

        val days = TripDates.days(trip.startDate, trip.endDate)
        infoCol.addView(ui.text(
            "${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}  ·  $days ngày ${days - 1} đêm",
            13f, false, Color.parseColor("#D6EAE7")
        ))
        gap(infoCol, 12)

        // 3 nhãn thông tin bổ sung
        val chips = ui.row()
        fun addHeroChip(iconRes: Int, textVal: String) {
            val chip = ui.row().apply {
                background = ui.rounded(Color.parseColor("#26FFFFFF"), 14)
                setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
            }
            chip.addView(ui.icon(iconRes, 14, Color.WHITE))
            gap(chip, 6)
            chip.addView(ui.text(textVal, 12f, true, Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
            chips.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(8) })
        }

        addHeroChip(R.drawable.ic_person, "${trip.people} người")
        addHeroChip(R.drawable.ic_wallet, TripDates.money(trip.budget))
        addHeroChip(R.drawable.ic_map_pin, "${trip.stops.size} địa điểm")

        val chipScroll = HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }
        infoCol.addView(chipScroll, LinearLayout.LayoutParams(-1, -2))

        header.addView(infoCol)
        return header
    }

    // ─── 4 thẻ điều hướng ngang ───────────────────────────────────────────────────

    private fun buildTabBar(): View {
        val tabLayout = ui.row().apply {
            setBackgroundColor(Color.WHITE)
            minimumHeight = ui.dp(48)
            setPadding(ui.dp(12), 0, ui.dp(12), 0)
        }

        val tabTitles = listOf("Tổng quan", "Lịch trình", "Ngân sách", "Khám phá")
        tabTitles.forEachIndexed { index, title ->
            val isActive = activeTab == index
            val tabView = ui.column().apply {
                gravity = Gravity.CENTER
                isFocusable = true
                contentDescription = "Tab $title"
                setOnClickListener {
                    if (activeTab != index) {
                        activeTab = index
                        scrollY = 0
                        render()
                    }
                }
            }

            val label = ui.text(
                title,
                13f,
                isActive,
                if (isActive) ProfileUi.TEAL else ProfileUi.MUTED
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(12), 0, ui.dp(10))
            }
            tabView.addView(label)

            // Vạch dưới chỉ báo
            val indicator = View(this).apply {
                setBackgroundColor(if (isActive) ProfileUi.TEAL else Color.TRANSPARENT)
            }
            tabView.addView(indicator, LinearLayout.LayoutParams(-1, ui.dp(3)))

            tabLayout.addView(tabView, LinearLayout.LayoutParams(0, -2, 1f))
        }

        return tabLayout
    }

    // ─── THẺ 1: TỔNG QUAN ────────────────────────────────────────────────────

    private fun renderOverviewTab(content: LinearLayout, trip: ManualTrip) {
        // Mục: Tổng quan chuyến đi
        content.addView(ui.text("Tổng quan chuyến đi", 18f, true, ProfileUi.INK))
        gap(content, 12)

        // Khung thông tin dạng lưới 2x2
        val grid1 = ui.row()
        grid1.addView(overviewInfoBox(R.drawable.ic_map_pin, "Điểm đến", trip.destinationName),
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        grid1.addView(overviewInfoBox(R.drawable.ic_calendar, "Thời gian", "${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.dp(6) })
        content.addView(grid1)
        gap(content, 10)

        val days = TripDates.days(trip.startDate, trip.endDate)
        val grid2 = ui.row()
        grid2.addView(overviewInfoBox(R.drawable.ic_trip, "Thời lượng", "$days ngày ${days - 1} đêm"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        grid2.addView(overviewInfoBox(R.drawable.ic_person, "Số người", "${trip.people} người"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.dp(6) })
        content.addView(grid2)
        gap(content, 14)

        renderTripManagement(content, trip)
        gap(content, 14)

        // Thẻ danh sách chi tiết
        val detailCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
        }

        // Hàng 1: Đã chọn X địa điểm (hàng được làm nổi bật)
        val stopsRow = ui.row().apply {
            setPadding(0, ui.dp(12), 0, ui.dp(12))
            isFocusable = true
            setOnClickListener { activeTab = 3; render() }
        }
        stopsRow.addView(ui.icon(R.drawable.ic_map_pin, 20, ProfileUi.TEAL))
        gap(stopsRow, 12)
        stopsRow.addView(ui.text("Đã chọn ${trip.stops.size} địa điểm", 14f, true, ProfileUi.TEAL),
            LinearLayout.LayoutParams(0, -2, 1f))
        stopsRow.addView(ui.text("Xem →", 13f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        detailCard.addView(stopsRow)

        fun addDetailRow(iconRes: Int, title: String, value: String) {
            detailCard.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
            val row = ui.row().apply { setPadding(0, ui.dp(12), 0, ui.dp(12)) }
            row.addView(ui.icon(iconRes, 20, ProfileUi.MUTED))
            gap(row, 12)
            val col = ui.column()
            col.addView(ui.text(title, 11f, true, LABEL_TEAL))
            gap(col, 4)
            col.addView(ui.text(value, 13f, true, ProfileUi.INK))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            detailCard.addView(row)
        }

        addDetailRow(R.drawable.ic_heart, "Trải nghiệm đã chọn", trip.interests.joinToString(" · ").ifBlank { "Tự do khám phá" })
        addDetailRow(R.drawable.ic_person, "Loại chuyến đi", trip.travelType)
        addDetailRow(R.drawable.ic_compass, "Nhịp độ chuyến đi", trip.pace)

        content.addView(detailCard)
        gap(content, 24)

        // Mục: Lịch trình sắp tới
        content.addView(ui.text("Lịch trình sắp tới", 16f, true, ProfileUi.INK))
        gap(content, 12)

        val day0Stops = trip.stops.filter { it.day == 0 }
        val schedCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        }

        val schedHead = ui.row()
        val dayTitleCol = ui.column()
        dayTitleCol.addView(ui.text("Ngày 1 · ${TripDates.label(trip.startDate)}", 15f, true, ProfileUi.INK))
        schedHead.addView(dayTitleCol, LinearLayout.LayoutParams(0, -2, 1f))
        schedHead.addView(ui.text("${day0Stops.size} hoạt động", 11f, true, ProfileUi.TEAL).apply {
            background = ui.rounded(CHIP_BG, 10)
            setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        schedCard.addView(schedHead)
        gap(schedCard, 12)

        if (day0Stops.isEmpty()) {
            schedCard.addView(ui.text("Chưa có hoạt động cho ngày đầu tiên.", 12f, false, ProfileUi.MUTED))
        } else {
            day0Stops.sortedBy { it.time }.take(3).forEach { stop ->
                val stopRow = ui.row().apply {
                    setPadding(0, ui.dp(8), 0, ui.dp(8))
                    isFocusable = true
                    contentDescription = stop.title
                    setOnClickListener {
                        startActivity(DestinationDetailActivity.tripIntent(this@TripDetailActivity, trip, stop))
                    }
                }
                stopRow.addView(ui.text(stop.time, 13f, true, ProfileUi.TEAL).apply {
                    layoutParams = LinearLayout.LayoutParams(ui.dp(56), -2)
                })
                stopRow.addView(View(this).apply {
                    background = ui.rounded(ProfileUi.TEAL, 4)
                }, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply {
                    marginStart = ui.dp(2)
                    marginEnd = ui.dp(12)
                })
                val col = ui.column()
                col.addView(ui.text(stop.title, 14f, true, ProfileUi.INK))
                gap(col, 2)
                col.addView(ui.text(stop.category, 12f, false, LABEL_TEAL))
                stopRow.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                schedCard.addView(stopRow)
            }
        }

        gap(schedCard, 10)
        schedCard.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
        gap(schedCard, 8)
        val viewAllSched = ui.text("Xem toàn bộ lịch trình →", 12f, true, ProfileUi.TEAL).apply {
            isFocusable = true
            setPadding(0, ui.dp(4), 0, ui.dp(4))
            setOnClickListener { activeTab = 1; render() }
        }
        schedCard.addView(viewAllSched)
        content.addView(schedCard)
        gap(content, 24)

        // Mục: Ngân sách
        content.addView(ui.text("Ngân sách", 16f, true, ProfileUi.INK))
        gap(content, 12)

        val totalCost = trip.stops.plannedCostTotal()
        val budgetCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        }

        val bHead = ui.row()
        bHead.addView(ui.icon(R.drawable.ic_wallet, 18, ProfileUi.TEAL))
        gap(bHead, 6)
        bHead.addView(ui.text("Chi phí các địa điểm đã chọn", 13f, true, ProfileUi.INK),
            LinearLayout.LayoutParams(0, -2, 1f))
        if (totalCost != null) {
            bHead.addView(ui.text(TripDates.money(totalCost), 14f, true, ProfileUi.TEAL), LinearLayout.LayoutParams(-2, -2))
        }
        budgetCard.addView(bHead)
        gap(budgetCard, 10)

        // Tiến trình
        if (totalCost != null) {
            addPlannedCostProgress(budgetCard, totalCost, trip.budget)
            gap(budgetCard, 12)
        }

        // 3 ô thông tin
        val bBoxes = ui.column()
        fun addBBox(label: String, amount: Long?, col: Int) {
            val b = ui.column().apply {
                background = ui.rounded(CHIP_BG, 10)
                setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            }
            b.addView(ui.text(label, 12f, true, LABEL_TEAL))
            gap(b, 6)
            b.addView(plannedCostText(amount, if (label == "Còn lại") 19f else 17f, col))
            bBoxes.addView(b, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(6) })
        }
        addBBox("Ngân sách", trip.budget, ProfileUi.INK)
        addBBox("Dự kiến", totalCost, ProfileUi.INK)
        if (totalCost != null) {
            val rem = trip.budget - totalCost
            addBBox("Còn lại", rem, if (rem >= 0) ProfileUi.TEAL else NEGATIVE_TEXT)
        }
        budgetCard.addView(bBoxes)

        gap(budgetCard, 10)
        budgetCard.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
        gap(budgetCard, 8)
        val viewBudgetLink = ui.text("Xem chi tiết ngân sách →", 12f, true, ProfileUi.TEAL).apply {
            isFocusable = true
            setPadding(0, ui.dp(4), 0, ui.dp(4))
            setOnClickListener { activeTab = 2; render() }
        }
        budgetCard.addView(viewBudgetLink)
        content.addView(budgetCard)
        gap(content, 24)

        // Mục: Không nên bỏ lỡ (điểm nổi bật trên Figma)
        val hHeader = ui.row()
        hHeader.addView(ui.text("Không nên bỏ lỡ", 16f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        hHeader.addView(ui.text("${trip.stops.size} trải nghiệm", 12f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        content.addView(hHeader)
        gap(content, 12)

        val stopsPreview = ui.row()
        trip.stops.take(6).forEach { stop ->
            val pCard = ui.column().apply {
                background = ui.rounded(Color.WHITE, 14, BORDER)
                clipToOutline = true
                isFocusable = true
                contentDescription = stop.title
                setOnClickListener {
                    startActivity(DestinationDetailActivity.tripIntent(this@TripDetailActivity, trip, stop))
                }
            }
            pCard.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                TripImages.loadStop(this, stop, R.drawable.bg_place_placeholder, 360)
            }, LinearLayout.LayoutParams(ui.dp(140), ui.dp(95)))

            val pInfo = ui.column().apply { setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(10)) }
            pInfo.addView(ui.text(stop.title, 13f, true, ProfileUi.INK).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            gap(pInfo, 3)
            pInfo.addView(ui.text("Khám phá thêm →", 11f, true, ProfileUi.TEAL))
            pCard.addView(pInfo)

            stopsPreview.addView(pCard, LinearLayout.LayoutParams(ui.dp(140), -2).apply {
                rightMargin = ui.dp(10)
            })
        }

        content.addView(HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            isHorizontalScrollBarEnabled = false
            addView(stopsPreview)
        })
        gap(content, 8)
        content.addView(ui.text("Đã chọn ${trip.stops.size} địa điểm · Xem tất cả →", 12f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.END
            isFocusable = true
            setOnClickListener { activeTab = 3; render() }
        })
        gap(content, 24)

        // Mục: Hành động nhanh
        content.addView(ui.text("Hành động nhanh", 16f, true, ProfileUi.INK))
        gap(content, 14)

        val actionsRow = ui.row()
        fun addQuickAction(iconRes: Int, label: String, onClick: () -> Unit) {
            val col = ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                isFocusable = true
                contentDescription = label
                setOnClickListener { onClick() }
            }
            val btn = FrameLayout(this).apply {
                background = ui.rounded(CHIP_BG, 26)
                addView(ui.icon(iconRes, 22, ProfileUi.TEAL), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            }
            col.addView(btn, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)))
            gap(col, 6)
            col.addView(ui.text(label, 11f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
            })
            actionsRow.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }

        addQuickAction(R.drawable.ic_map_pin, "Thêm\nđịa điểm") { addMoreStops() }
        addQuickAction(R.drawable.ic_wallet, "Thêm\nchi phí") { promptAddExpense() }
        addQuickAction(R.drawable.ic_trip, "Chia sẻ\nchuyến đi") { shareTrip(trip) }

        content.addView(actionsRow)
    }

    private fun overviewInfoBox(iconRes: Int, title: String, value: String): View {
        val box = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            minimumHeight = ui.dp(128)
        }
        val iconCircle = FrameLayout(this).apply {
            background = ui.rounded(CHIP_BG, 16)
            addView(ui.icon(iconRes, 16, ProfileUi.TEAL), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        box.addView(iconCircle, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
        gap(box, 8)
        val col = ui.column()
        col.addView(ui.text(title, 11f, true, LABEL_TEAL))
        gap(col, 4)
        col.addView(ui.text(value, 14f, true, ProfileUi.INK).apply {
            setLineSpacing(ui.dp(4).toFloat(), 1f)
        })
        box.addView(col, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    // ─── THẺ 2: LỊCH TRÌNH ───────────────────────────────────────────────────

    private fun renderItineraryTab(content: LinearLayout, trip: ManualTrip) {
        content.addView(ui.text("Lịch trình của bạn", 18f, true, ProfileUi.INK))
        gap(content, 4)
        content.addView(ui.text("Chọn một ngày để xem các địa điểm và thời gian đã lưu.", 12f, false, ProfileUi.MUTED))
        gap(content, 14)

        val days = TripDates.days(trip.startDate, trip.endDate)
        selectedDay = selectedDay.coerceIn(0, (days - 1).coerceAtLeast(0))

        // Hàng thẻ ngày
        val dayRow = ui.row()
        for (i in 0 until days) {
            val isDayActive = selectedDay == i
            val tab = ui.text("Ngày ${i + 1}", 13f, isDayActive,
                if (isDayActive) Color.WHITE else ProfileUi.INK).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(if (isDayActive) ProfileUi.TEAL else Color.WHITE, 12, BORDER)
                setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
                isFocusable = true
                contentDescription = "Chọn Ngày ${i + 1}"
                setOnClickListener {
                    // Phản hồi của ngày trước không được che các thao tác tại điểm dừng của ngày này.
                    activeSnackbar?.dismiss()
                    activeSnackbar = null
                    selectedDay = i
                    scrollY = scroll?.scrollY ?: scrollY
                    render()
                }
            }
            dayRow.addView(tab, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(8) })
        }

        content.addView(HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            isHorizontalScrollBarEnabled = false
            addView(dayRow)
        })
        gap(content, 12)

        // ── Thẻ tóm tắt ngân sách trong thẻ lịch trình ─────────────────────────
        val visitedIds = TripRepository.from(this).visitedIds(trip.id)
        val expenses = loadExpenses(trip.id)
        val actualTotal = expenses.sumOf { it.amount }
        val dayStopsAll = trip.stops.filter { it.day == selectedDay }.sortedBy { it.time }
        val dayPlanned = dayStopsAll.plannedCostTotal()
        val daySpent = dayStopsAll.sumOf { stop ->
            expenses.firstOrNull { it.stopId == stop.id }?.amount ?: 0L
        }

        val budgetCard = ui.column().apply {
            id = R.id.trip_schedule_budget
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            contentDescription = "Tóm tắt ngân sách trong lịch trình"
        }
        // Hàng 1: biểu tượng + nhãn + tổng chi tiêu
        val bRow1 = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        bRow1.addView(ui.icon(R.drawable.ic_wallet, 16, ProfileUi.TEAL))
        gap(bRow1, 6)
        bRow1.addView(ui.text("Ngân sách ${TripDates.money(trip.budget)}", 13f, true, ProfileUi.INK),
            LinearLayout.LayoutParams(0, -2, 1f))
        budgetCard.addView(bRow1)
        gap(budgetCard, 8)

        // Hàng 2: thanh tiến trình
        val bTrack = FrameLayout(this).apply {
            id = R.id.trip_schedule_budget_progress
            background = ui.rounded(BORDER, 4)
        }
        val budgetRatio = (actualTotal.toFloat() / trip.budget.coerceAtLeast(1L)).coerceIn(0f, 1f)
        val barColor = if (actualTotal > trip.budget) Color.parseColor("#FF6B5B") else ProfileUi.TEAL
        val bFill = View(this).apply { background = ui.rounded(barColor, 4) }
        bTrack.addView(bFill, FrameLayout.LayoutParams(0, -1))
        bTrack.post {
            bFill.layoutParams = FrameLayout.LayoutParams((bTrack.width * budgetRatio).toInt(), -1)
        }
        budgetCard.addView(bTrack, LinearLayout.LayoutParams(-1, ui.dp(5)))
        gap(budgetCard, 8)

        // Hàng 3: đã chi + còn lại
        val bRow3 = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val remaining = trip.budget - actualTotal
        bRow3.addView(ui.text("Tổng đã chi: ${TripDates.money(actualTotal)}", 12f, true, ProfileUi.INK).apply {
            id = R.id.trip_schedule_budget_spent
        }, LinearLayout.LayoutParams(0, -2, 1f))
        gap(bRow3, 8)
        bRow3.addView(ui.text("Còn lại: ${TripDates.money(remaining)}", 12f, true,
            if (remaining >= 0) ProfileUi.TEAL else NEGATIVE_TEXT).apply {
            id = R.id.trip_schedule_budget_remaining
        }, LinearLayout.LayoutParams(-2, -2))
        budgetCard.addView(bRow3)

        // Hàng 3b: ghi chú trạng thái (vượt ngân sách / đúng kế hoạch)
        val statusNote = when {
            actualTotal == 0L -> "Chưa ghi nhận chi phí thực tế"
            remaining < 0 -> "Đã vượt ngân sách ${TripDates.money(-remaining)}"
            remaining == 0L -> "Đúng ngân sách dự kiến"
            else -> "Trong ngân sách · còn ${(remaining * 100 / trip.budget.coerceAtLeast(1L))}%"
        }
        gap(budgetCard, 4)
        budgetCard.addView(ui.text(statusNote, 12f, remaining < 0,
            if (remaining < 0) NEGATIVE_TEXT else LABEL_TEAL).apply {
            id = R.id.trip_schedule_budget_status
        })

        // Đường phân cách
        gap(budgetCard, 8)
        budgetCard.addView(View(this).apply { setBackgroundColor(BORDER) },
            LinearLayout.LayoutParams(-1, ui.dp(1)))
        gap(budgetCard, 8)

        // Hàng 4: chi tiết theo ngày + liên kết xem chi tiết
        val bRow4 = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val dayInfo = ui.column()
        val dayPlannedText = if (dayPlanned == null) "Ngày ${selectedDay + 1}: dự kiến $UNKNOWN_PLANNED_COST"
            else "Ngày ${selectedDay + 1}: dự kiến ${TripDates.money(dayPlanned)}"
        dayInfo.addView(ui.text(dayPlannedText, 12f, false, LABEL_TEAL).apply {
            id = R.id.trip_schedule_day_planned
        })
        if (daySpent > 0L || dayStopsAll.any { it.id in visitedIds }) {
            gap(dayInfo, 2)
            dayInfo.addView(ui.text("Thực chi ngày ${selectedDay + 1}: ${TripDates.money(daySpent)}", 12f, true, ProfileUi.TEAL).apply {
                id = R.id.trip_schedule_day_spent
            })
        }
        bRow4.addView(dayInfo, LinearLayout.LayoutParams(0, -2, 1f))
        gap(bRow4, 8)
        bRow4.addView(ui.text("Chi tiết ›", 12f, true, ProfileUi.TEAL).apply {
            id = R.id.trip_schedule_budget_detail
            isFocusable = true
            minimumWidth = ui.dp(48)
            minimumHeight = ui.dp(48)
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(ui.dp(12), 0, ui.dp(4), 0)
            contentDescription = "Xem chi tiết ngân sách"
            setOnClickListener { activeTab = 2; scrollY = 0; render() }
        }, LinearLayout.LayoutParams(-2, -2))
        budgetCard.addView(bRow4)

        content.addView(budgetCard)
        gap(content, 14)

        // ── Tiêu đề mục theo ngày ───────────────────────────────────────────────
        val currentDayDate = TripDates.plus(trip.startDate, selectedDay)
        val dayStops = dayStopsAll

        content.addView(ui.text("Ngày ${selectedDay + 1} · ${TripDates.label(currentDayDate)}", 16f, true, ProfileUi.INK))
        gap(content, 4)
        val canVisit = trip.endedOn == null && TripHistoryData.today() in trip.startDate..trip.endDate
        content.addView(ui.text("${dayStops.size} địa điểm · Đã tham quan ${dayStops.count { it.id in visitedIds }}/${dayStops.size}", 12f, false, ProfileUi.MUTED))
        gap(content, 8)
        content.addView(ui.text(when {
            TripHistoryData.today() < trip.startDate -> "Có thể xác nhận tham quan từ ngày ${TripDates.label(trip.startDate)}."
            !canVisit -> "Chuyến đi đã kết thúc. Bạn vẫn có thể sửa chi phí đã ghi nhận."
            else -> "Bấm Ghi nhận tham quan tại địa điểm bạn đã ghé để xác nhận và nhập chi phí thực tế."
        }, 12f, false, LABEL_TEAL))
        gap(content, 14)

        content.addView(com.example.travelmate.ui.weather.WeatherPanelView(this).apply {
            id = R.id.weather_day_card
            configure(com.example.travelmate.data.local.seed.WeatherLocations.forTripDay(this@TripDetailActivity, trip, selectedDay), currentDayDate)
        }, LinearLayout.LayoutParams(-1, -2))
        gap(content, 16)

        if (dayStops.isEmpty()) {
            val emptyDay = ui.column().apply {
                background = ui.rounded(Color.WHITE, 16, BORDER)
                setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24))
                gravity = Gravity.CENTER_HORIZONTAL
            }
            emptyDay.addView(ui.text("Chưa có địa điểm cho ngày này", 14f, true, ProfileUi.INK))
            gap(emptyDay, 6)
            emptyDay.addView(ui.text("Bấm Chỉnh sửa lịch trình để phân bổ hoặc thêm địa điểm.", 12f, false, ProfileUi.MUTED))
            content.addView(emptyDay)
        } else {
            dayStops.forEach { stop ->
                val row = ui.row().apply { gravity = Gravity.TOP }
                val visited = stop.id in visitedIds
                val exp = expenses.firstOrNull { it.stopId == stop.id }

                // Cột thời gian có dấu chấm
                val timeCol = ui.column().apply {
                    layoutParams = LinearLayout.LayoutParams(ui.dp(56), -2)
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                timeCol.addView(ui.text(stop.time, 12f, true, ProfileUi.TEAL))
                gap(timeCol, 6)
                timeCol.addView(View(this).apply {
                    background = ui.rounded(if (visited) 0xFF1E7E34.toInt() else ProfileUi.TEAL, 5)
                }, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)))
                timeCol.addView(View(this).apply {
                    setBackgroundColor(BORDER)
                }, LinearLayout.LayoutParams(ui.dp(2), ui.dp(70)))
                row.addView(timeCol)

                // Thẻ hoạt động
                val aCard = ui.column().apply {
                    background = ui.rounded(Color.WHITE, 16, BORDER)
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12))
                    isFocusable = true
                    contentDescription = "Xem chi tiết ${stop.title}"
                    setOnClickListener {
                        startActivity(DestinationDetailActivity.tripIntent(this@TripDetailActivity, trip, stop))
                    }
                }

                val topRow = ui.row().apply { gravity = Gravity.TOP }
                // Ảnh thu nhỏ
                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(CHIP_BG, 12)
                    clipToOutline = true
                    TripImages.loadStop(this, stop, R.drawable.bg_place_placeholder, 200)
                }
                topRow.addView(thumb, LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)))
                gap(topRow, 14)

                // Thông tin
                val aInfo = ui.column()
                aInfo.addView(ui.text(stop.title, 14f, true, ProfileUi.INK).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                gap(aInfo, 4)
                aInfo.addView(ui.text(stop.category, 11f, false, ProfileUi.MUTED))
                gap(aInfo, 4)
                val costLabel = "Dự kiến: ${stop.plannedCostLabel()}"
                aInfo.addView(ui.text(costLabel, 12f, true, if (stop.hasUnknownCatalogCost) ProfileUi.MUTED else ProfileUi.TEAL))
                topRow.addView(aInfo, LinearLayout.LayoutParams(0, -2, 1f))
                aCard.addView(topRow)

                gap(aCard, 10)
                val visitButton = ui.text(if (visited) "✓ Đã tham quan" else "Ghi nhận tham quan", 13f, true,
                    if (visited) 0xFF1E7E34.toInt() else ProfileUi.TEAL).apply {
                    gravity = Gravity.CENTER
                    minimumHeight = ui.dp(48)
                    setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
                    background = ui.rounded(if (visited) 0xFFE6F4EA.toInt() else CHIP_BG, 12)
                    contentDescription = if (visited) "Xem hoặc sửa ghi nhận ${stop.title}"
                        else "Xác nhận đã tham quan ${stop.title}"
                    isEnabled = canVisit || visited
                    isFocusable = isEnabled
                    alpha = if (isEnabled) 1f else .45f
                    setOnClickListener { activeSnackbar?.dismiss(); showVisitSheet(trip, stop) }
                }
                aCard.addView(visitButton)
                if (visited || exp != null) {
                    gap(aCard, 6)
                    aCard.addView(ui.text(when {
                        exp == null -> "Chưa nhập chi phí"
                        exp.amount == 0L -> "Không phát sinh chi phí · 0đ"
                        else -> "Đã chi: ${TripDates.money(exp.amount)}"
                    }, 12f, false, ProfileUi.MUTED))
                }

                row.addView(aCard, LinearLayout.LayoutParams(0, -2, 1f))
                content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(8) })
            }
        }

        gap(content, 20)
        // Nút hành động lớn: Chỉnh sửa lịch trình
        content.addView(ui.action("Chỉnh sửa lịch trình") { editTrip() })
    }

    // ─── THẺ 3: NGÂN SÁCH ───────────────────────────────────────────────────

    private fun renderBudgetTab(content: LinearLayout, trip: ManualTrip) {
        content.addView(ui.text("Ngân sách chuyến đi", 18f, true, ProfileUi.INK))
        gap(content, 4)
        content.addView(ui.text("Dự toán và chi tiêu thực tế được theo dõi riêng.", 12f, false, LABEL_TEAL))
        gap(content, 14)
        renderActualExpenses(content, trip)
        gap(content, 24)

        val totalCost = trip.stops.plannedCostTotal()

        // Thẻ tổng quan ngân sách
        val bCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16))
        }

        val bHeader = ui.row()
        bHeader.addView(ui.icon(R.drawable.ic_wallet, 20, ProfileUi.TEAL))
        gap(bHeader, 6)
        bHeader.addView(ui.text("Chi phí dự kiến", 14f, true, ProfileUi.INK), LinearLayout.LayoutParams(0, -2, 1f))
        bCard.addView(bHeader)
        gap(bCard, 10)
        bCard.addView(plannedCostText(totalCost, 28f, ProfileUi.INK))
        gap(bCard, 16)

        // Thanh tiến trình
        if (totalCost != null) {
            addPlannedCostProgress(bCard, totalCost, trip.budget)
            gap(bCard, 14)
        }

        // 3 ô thông tin
        val boxesRow = ui.column()
        fun addBox(lbl: String, amt: Long?, color: Int) {
            val b = ui.column().apply {
                background = ui.rounded(CHIP_BG, 12)
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            }
            b.addView(ui.text(lbl, 12f, true, LABEL_TEAL))
            gap(b, 6)
            b.addView(plannedCostText(amt, if (lbl.startsWith("Còn lại")) 19f else 18f, color))
            boxesRow.addView(b, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(6) })
        }
        addBox("Ngân sách", trip.budget, ProfileUi.INK)
        addBox("Dự kiến", totalCost, ProfileUi.INK)
        if (totalCost != null) {
            val rem = trip.budget - totalCost
            addBox("Còn lại dự toán", rem, if (rem >= 0) ProfileUi.TEAL else NEGATIVE_TEXT)
        }
        bCard.addView(boxesRow)
        gap(bCard, 12)

        bCard.addView(ui.text("Giá tham khảo · chưa phải chi tiêu thực tế", 12f, false, LABEL_TEAL))
        gap(bCard, 12)

        // Nút: Điều chỉnh ngân sách
        val adjustBtn = ui.text("Điều chỉnh ngân sách", 13f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(Color.WHITE, 12, BORDER)
            minimumHeight = ui.dp(44)
            isFocusable = true
            setOnClickListener { promptAdjustBudget(trip) }
        }
        bCard.addView(adjustBtn)
        content.addView(bCard)
        gap(content, 24)

        // Mục: Chi phí dự kiến theo địa điểm
        content.addView(ui.text("Chi phí dự kiến theo địa điểm", 16f, true, ProfileUi.INK))
        gap(content, 4)
        content.addView(ui.text("Đã chọn ${trip.stops.size} địa điểm", 12f, false, ProfileUi.MUTED))
        gap(content, 12)

        trip.stops.forEach { stop ->
            val sCard = ui.row().apply {
                background = ui.rounded(Color.WHITE, 16, BORDER)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12))
                isFocusable = true
                contentDescription = stop.title
                setOnClickListener {
                    startActivity(DestinationDetailActivity.tripIntent(this@TripDetailActivity, trip, stop))
                }
            }
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(CHIP_BG, 12)
                clipToOutline = true
                TripImages.loadStop(this, stop, R.drawable.bg_place_placeholder, 200)
            }
            sCard.addView(img, LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)))
            gap(sCard, 14)

            val sInfo = ui.column()
            sInfo.addView(ui.text(stop.title, 14f, true, ProfileUi.INK).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            gap(sInfo, 4)
            sInfo.addView(ui.text(stop.category, 11f, false, ProfileUi.MUTED))
            gap(sInfo, 4)
            sInfo.addView(ui.text(stop.plannedCostLabel(), 13f, true, if (stop.hasUnknownCatalogCost) ProfileUi.MUTED else ProfileUi.TEAL))
            sCard.addView(sInfo, LinearLayout.LayoutParams(0, -2, 1f))

            content.addView(sCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(10) })
        }

        gap(content, 6)
        content.addView(ui.text(
            "Giá tham khảo cho lịch trình đã chọn; có thể thay đổi tùy thời điểm. Chưa bao gồm lưu trú, di chuyển và các khoản chi cá nhân.",
            12f, false, LABEL_TEAL
        ))
        gap(content, 24)
    }

    private fun renderActualExpenses(content: LinearLayout, trip: ManualTrip) {
        content.addView(ui.text("Chi tiêu thực tế", 16f, true, ProfileUi.INK))
        gap(content, 4)
        content.addView(ui.text("Ghi nhận khoản chi trong và sau chuyến đi.", 12f, false, ProfileUi.MUTED))
        gap(content, 12)

        val actualExpenses = loadExpenses(trip.id)
        val actualTotal = actualExpenses.sumOf { it.amount }

        val actualCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16))
        }

        val actRow = ui.row()
        val c1 = ui.column()
        c1.addView(ui.text("Tổng đã chi", 12f, true, LABEL_TEAL))
        gap(c1, 4)
        c1.addView(moneyText(actualTotal, 18f, ProfileUi.TEAL).apply {
            id = R.id.trip_actual_total
        })
        actRow.addView(c1, LinearLayout.LayoutParams(0, -2, 1f))

        val c2 = ui.column().apply { gravity = Gravity.END }
        c2.addView(ui.text("Ngân sách còn lại", 12f, true, LABEL_TEAL))
        val actualRem = trip.budget - actualTotal
        gap(c2, 4)
        c2.addView(moneyText(actualRem, 18f, if (actualRem >= 0) ProfileUi.TEAL else NEGATIVE_TEXT).apply {
            id = R.id.trip_actual_remaining
        })
        actRow.addView(c2, LinearLayout.LayoutParams(0, -2, 1f))
        actualCard.addView(actRow)
        gap(actualCard, 14)

        val expContainer = ui.column().apply {
            id = R.id.trip_actual_expenses
        }
        if (actualExpenses.isEmpty()) {
            val emptyAct = ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, ui.dp(12), 0, ui.dp(12))
            }
            emptyAct.addView(ui.icon(R.drawable.ic_wallet, 28, ProfileUi.MUTED))
            gap(emptyAct, 8)
            emptyAct.addView(ui.text("Bạn chưa ghi nhận khoản chi nào cho chuyến đi này", 12f, false, ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
            })
            expContainer.addView(emptyAct)
        } else {
            actualExpenses.forEach { exp ->
                val expRow = ui.column().apply {
                    setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
                    minimumHeight = ui.dp(64)
                    isFocusable = true
                    contentDescription = "Sửa khoản chi ${exp.title}"
                    setOnClickListener { promptAddExpense(exp) }
                }
                expRow.addView(ui.text(exp.title, 14f, true, ProfileUi.INK))
                expRow.addView(ui.text(if (exp.stopId != null) "${exp.date} · Từ lịch trình · Chạm để sửa"
                    else "${exp.date} · Khoản phát sinh · Chạm để sửa", 11f, false, ProfileUi.MUTED))
                if (exp.note.isNotBlank()) expRow.addView(ui.text(exp.note, 12f, false, ProfileUi.MUTED))
                expRow.addView(moneyText(exp.amount, 16f, ProfileUi.TEAL))
                gap(expRow, 8)
                expRow.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
                expContainer.addView(expRow)
            }
        }
        actualCard.addView(expContainer)

        gap(actualCard, 14)
        actualCard.addView(ui.action("+ Thêm khoản chi") { promptAddExpense() })
        content.addView(actualCard)
    }

    // ─── THẺ 4: KHÁM PHÁ ────────────────────────────────────────────────────

    private fun renderExploreTab(content: LinearLayout, trip: ManualTrip) {
        content.addView(ui.text("Địa điểm trong chuyến đi", 18f, true, ProfileUi.INK))
        gap(content, 4)
        content.addView(ui.text("${trip.destinationName} · ${trip.stops.size} địa điểm", 12f, false, ProfileUi.MUTED))
        gap(content, 14)

        val completed = TripLifecycle.isPast(trip, TripHistoryData.today())
        val confirmedIds = if (completed) viewModel.visitedIds(trip.id) else emptySet()
        // Ảnh và chữ chiếm các vùng được đo riêng, kể cả khi cỡ chữ lớn.
        trip.stops.sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time }).forEach { stop ->
            val card = ui.column().apply {
                background = ui.rounded(Color.WHITE, 18, BORDER)
                clipToOutline = true
                isFocusable = true
                contentDescription = stop.title
                setOnClickListener {
                    startActivity(DestinationDetailActivity.tripIntent(this@TripDetailActivity, trip, stop))
                }
            }
            card.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                TripImages.loadStop(this, stop, R.drawable.bg_place_placeholder, 640)
            }, LinearLayout.LayoutParams(-1, ui.dp(150)))
            val info = ui.column().apply {
                setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(16))
            }
            info.addView(ui.text("${stop.category} · Ngày ${stop.day + 1} · ${stop.time}", 11f, true, ProfileUi.TEAL))
            gap(info, 8)
            info.addView(ui.text(stop.title, 17f, true, ProfileUi.INK))
            if (stop.description.isNotBlank()) {
                gap(info, 8)
                info.addView(ui.text(stop.description, 13f, false, ProfileUi.MUTED))
            }
            gap(info, 12)
            val priceText = when {
                stop.hasUnknownCatalogCost -> UNKNOWN_PLANNED_COST
                stop.cost == 0L -> "Miễn phí"
                else -> "Giá tham khảo · ${TripDates.money(stop.cost)}"
            }
            info.addView(ui.text(priceText, 13f, true, if (stop.hasUnknownCatalogCost) ProfileUi.MUTED else ProfileUi.TEAL))
            if (!completed || stop.id in confirmedIds) {
                gap(info, 12)
                info.addView(ui.text("Xem vị trí trên bản đồ ↗", 13f, true, ProfileUi.TEAL).apply {
                    minimumHeight = ui.dp(48)
                    gravity = Gravity.CENTER
                    background = ui.rounded(CHIP_BG, 12)
                    isFocusable = true
                    setOnClickListener { openMap(stop.id) }
                })
            }
            card.addView(info)
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(16) })
        }

        gap(content, 18)
        content.addView(ui.text("Xem vị trí trên bản đồ", 16f, true, ProfileUi.INK))
        gap(content, 4)
        content.addView(ui.text(
            if (completed) "Bản đồ chỉ hiển thị các điểm đã xác nhận ghé có tọa độ."
            else "Bản đồ hiển thị các điểm trong lịch trình có tọa độ.",
            12f, false, ProfileUi.MUTED
        ))
        gap(content, 12)

        // Thẻ xem trước bản đồ
        val mapCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            clipToOutline = true
            isFocusable = true
            contentDescription = "Mở bản đồ ${trip.destinationName}"
            setOnClickListener { openMap() }
        }

        mapCard.addView(com.example.travelmate.ui.map.InlineGoogleMapView(this).apply {
            showTripRoute(trip, visitedOnly = completed)
        }, LinearLayout.LayoutParams(-1, ui.dp(170)))

        val mapBar = ui.row().apply {
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(14))
        }
        val fCol = ui.column()
        fCol.addView(ui.text("${trip.destinationName} · ${trip.stops.size} địa điểm", 13f, true, ProfileUi.INK))
        gap(fCol, 2)
        fCol.addView(ui.text("Chạm để xem các điểm dừng trên bản đồ", 11f, false, ProfileUi.MUTED))
        mapBar.addView(fCol, LinearLayout.LayoutParams(0, -2, 1f))

        val arrowBtn = FrameLayout(this).apply {
            background = ui.rounded(ProfileUi.TEAL, 16)
            addView(ui.text("→", 16f, true, Color.WHITE).apply {
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
        }
        mapBar.addView(arrowBtn, LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)))
        mapCard.addView(mapBar)

        content.addView(mapCard)
        gap(content, 16)

        // Nút: Mở bản đồ
        content.addView(ui.action("Mở bản đồ") { openMap() })
        gap(content, 10)

        // Nút: Thêm địa điểm vào chuyến đi
        val addStopBtn = ui.text("Thêm địa điểm vào chuyến đi", 14f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(Color.WHITE, 16, BORDER)
            minimumHeight = ui.dp(52)
            isFocusable = true
            setOnClickListener { addMoreStops() }
        }
        content.addView(addStopBtn)
    }

    private fun gap(parent: LinearLayout, size: Int) = ui.addGap(parent, size)

    private fun addPlannedCostProgress(card: LinearLayout, total: Long?, budget: Long) {
        if (total == null) return
        val track = FrameLayout(this).apply { background = ui.rounded(BORDER, 4) }
        val fill = View(this).apply { background = ui.rounded(ProfileUi.TEAL, 4) }
        track.addView(fill, FrameLayout.LayoutParams(0, -1))
        track.post {
            val ratio = (total.toFloat() / budget.coerceAtLeast(1L)).coerceIn(0f, 1f)
            fill.layoutParams = FrameLayout.LayoutParams((track.width * ratio).toInt(), -1)
        }
        card.addView(track, LinearLayout.LayoutParams(-1, ui.dp(6)))
    }

    private fun plannedCostText(amount: Long?, size: Float, color: Int): TextView =
        if (amount == null) ui.text(UNKNOWN_PLANNED_COST, 14f, true, ProfileUi.MUTED)
        else moneyText(amount, size, color)

    private fun moneyText(amount: Long, size: Float, color: Int) =
        ui.text(TripDates.money(amount), size, true, color).apply {
            maxLines = 1
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 10, size.toInt(), 1, android.util.TypedValue.COMPLEX_UNIT_SP
            )
        }

    // ─── Hành động và hàm hỗ trợ ───────────────────────────────────────────────────

    /** Phản hồi sau khi ghé thăm dễ đọc, có thể tương tác (khác Toast) và cho biết ngân sách còn lại. */
    private fun showBudgetSnackbar(message: String) {
        val trip = currentTrip ?: return
        val remaining = trip.budget - loadExpenses(trip.id).sumOf { it.amount }
        val budgetText = if (remaining >= 0) "Còn lại ${TripDates.money(remaining)}"
            else "Vượt ngân sách ${TripDates.money(-remaining)}"
        val text = if (message.isBlank()) budgetText else "$message\n$budgetText"
        val anchor = findViewById<View>(android.R.id.content) ?: return
        Snackbar.make(anchor, text, Snackbar.LENGTH_LONG).apply {
            setAction("Xem ngân sách") {
                activeTab = 2
                scrollY = 0
                render()
            }
            setActionTextColor(Color.parseColor("#7FE0D3"))
            (view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text))?.maxLines = 3
            val feedbackScroll = scroll
            val originalMargin = (feedbackScroll?.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
            addCallback(object : Snackbar.Callback() {
                override fun onShown(sb: Snackbar?) {
                    // Chừa khoảng trống thực trong khung nhìn: chỉ đệm nội dung vẫn khiến thông báo
                    // chặn thao tác chạm vào các nút mà Espresso/người dùng nhìn thấy sau thanh thông báo.
                    val params = feedbackScroll?.layoutParams as? android.view.ViewGroup.MarginLayoutParams ?: return
                    params.bottomMargin = originalMargin + view.height
                    feedbackScroll.layoutParams = params
                }
                override fun onDismissed(sb: Snackbar?, event: Int) {
                    val params = feedbackScroll?.layoutParams as? android.view.ViewGroup.MarginLayoutParams
                    if (params != null) {
                        params.bottomMargin = originalMargin
                        feedbackScroll.layoutParams = params
                    }
                    if (activeSnackbar === sb) activeSnackbar = null
                }
            })
            activeSnackbar = this
        }.show()
        // Material quản lý thời gian hiển thị phù hợp với trợ năng; khoảng trống trong khung nhìn giữ các thao tác tại điểm dừng không bị che.
    }
    private fun showVisitSheet(trip: ManualTrip, stop: TripStop) {
        activeSnackbar?.dismiss()
        activeSnackbar = null
        if (supportFragmentManager.findFragmentByTag(TripVisitSheet.TAG) != null ||
            supportFragmentManager.isStateSaved) return
        val savedTrip = viewModel.findTrip(trip.id) ?: currentTrip ?: return
        val visited = stop.id in viewModel.visitedIds(trip.id)
        if (savedTrip.stops.none { it.id == stop.id }) return
        val today = TripHistoryData.today()
        if (today < savedTrip.startDate || (!visited && TripLifecycle.isPast(savedTrip, today))) {
            Toast.makeText(this, "Chỉ xác nhận tham quan khi chuyến đi đang diễn ra.", Toast.LENGTH_SHORT).show()
            loadTrip()
            render()
            return
        }
        TripVisitSheet.newInstance(trip.id, stop.id).show(supportFragmentManager, TripVisitSheet.TAG)
        supportFragmentManager.executePendingTransactions()
    }

    private fun renderTripManagement(content: LinearLayout, trip: ManualTrip) {
        val today = TripDates.iso(Calendar.getInstance())
        val error = TripLifecycle.completionError(trip, today)
        val status = when {
            trip.endedOn != null -> "Đã kết thúc ngày ${TripDates.label(trip.endedOn)}"
            today < trip.startDate -> "Chưa bắt đầu"
            today > trip.endDate -> "Đã kết thúc theo lịch"
            else -> "Đang diễn ra"
        }
        val heading = ui.row()
        heading.addView(ui.text("Quản lý chuyến đi", 14f, true), LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(ui.text(status, 11f, false, ProfileUi.MUTED), LinearLayout.LayoutParams(-2, -2))
        content.addView(heading)
        gap(content, 8)
        val buttons = ui.row()
        fun button(label: String, primary: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
            val view = ui.text(label, 13f, true,
                if (primary) Color.WHITE else if (label == "Xóa") 0xFFD84335.toInt() else ProfileUi.INK).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(if (primary) ProfileUi.TEAL else Color.WHITE, 16, BORDER)
                setPadding(ui.dp(4), ui.dp(12), ui.dp(4), ui.dp(12))
                minHeight = ui.dp(48)
                isEnabled = enabled
                alpha = if (enabled) 1f else .45f
                isFocusable = enabled
                contentDescription = if (!enabled && error != null) "$label. $error" else label
                setOnClickListener { action() }
            }
            buttons.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (buttons.childCount > 0) leftMargin = ui.dp(6)
            })
        }
        button("Chỉnh sửa") { editTrip() }
        button("Kết thúc sớm", primary = true,
            enabled = error == null) { confirmEndTrip() }
        button("Xóa") { confirmDeleteTrip(trip) }
        content.addView(buttons)
    }

    private fun confirmEndTrip() {
        if (isMutating) return
        val trip = viewModel.findTrip(tripId) ?: currentTrip ?: return
        val error = TripLifecycle.completionError(trip, TripDates.iso(Calendar.getInstance()))
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            loadTrip()
            render()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Kết thúc chuyến đi sớm?")
            .setMessage("Nhật ký sẽ mở ngay sau khi kết thúc. Lịch trình và chi tiêu vẫn được giữ nguyên.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Kết thúc") { _, _ ->
                if (!isMutating && viewModel.isScopeCurrent && boundScopeKey == viewModel.storageScopeKey) {
                    viewModel.completeTrip(tripId)
                }
            }
            .show()
    }

    private fun showTripOptions(trip: ManualTrip) {
        val options = arrayOf("Về trang chủ", "Chỉnh sửa chuyến đi", "Đổi tên chuyến đi", "Xóa chuyến đi")
        AlertDialog.Builder(this)
            .setTitle(trip.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        startActivity(Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        })
                        finish()
                    }
                    1 -> editTrip()
                    2 -> promptRenameTrip(trip)
                    3 -> confirmDeleteTrip(trip)
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun editTrip() {
        if (!viewModel.isScopeCurrent || boundScopeKey != viewModel.storageScopeKey) {
            finish()
            return
        }
        if (!viewModel.isFirebase && viewModel.findTrip(tripId) == null) {
            Toast.makeText(this, "Chuyến đi không còn tồn tại.", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(ManualTripActivity.intent(this, tripId))
    }

    private fun addMoreStops() = editTrip()

    private fun promptRenameTrip(trip: ManualTrip) {
        if (activeDialog != null) return
        val draft = dialogDraft?.takeIf { it.type == TripDialogDraft.Type.RENAME }
            ?: TripDialogDraft(TripDialogDraft.Type.RENAME, trip.name)
        val input = EditText(this).apply {
            id = R.id.trip_rename_input
            setSingleLine(true)
            doneHidesKeyboard()
            setText(draft.input)
            setSelection(text.length)
            setTextColor(ProfileUi.INK)
            textSize = 14f
            background = ui.rounded(ProfileUi.PALE, 12, ProfileUi.BORDER)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            doAfterTextChanged { draft.input = it.toString(); error = null }
        }
        val inputContainer = FrameLayout(this).apply {
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(4))
            addView(input, FrameLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Đổi tên chuyến đi")
            .setView(inputContainer)
            .setPositiveButton("Lưu", null)
            .setNegativeButton("Hủy", null)
            .create()
        dialog.setOnShowListener {
            val saveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveBtn.setOnClickListener {
                if (isMutating) return@setOnClickListener
                val newName = input.text.toString().trim()
                if (newName.isBlank()) {
                    input.error = "Vui lòng nhập tên chuyến đi."
                    input.requestFocus()
                    return@setOnClickListener
                }
                isMutating = true
                saveBtn.isEnabled = false
                viewModel.renameTripAsync(trip.id, newName) { result ->
                    isMutating = false
                    if (isFinishing || isDestroyed) return@renameTripAsync
                    when (result) {
                        is TripRepository.RemoteOpResult.Success -> {
                            currentTrip = result.data
                            if (dialog.isShowing) dialog.dismiss()
                            render()
                        }
                        is TripRepository.RemoteOpResult.Error -> {
                            saveBtn.isEnabled = true
                            input.error = result.message
                            input.requestFocus()
                        }
                    }
                }
            }
        }
        showDraftDialog(dialog, draft)
    }

    private fun confirmDeleteTrip(trip: ManualTrip) {
        if (isMutating) return
        AlertDialog.Builder(this)
            .setTitle("Xóa chuyến đi?")
            .setMessage("Bạn có chắc muốn xóa “${trip.name}”? Hành động này không thể hoàn tác.")
            .setPositiveButton("Xóa") { _, _ ->
                if (isMutating) return@setPositiveButton
                isMutating = true
                viewModel.deleteTripAsync(trip.id) { result ->
                    isMutating = false
                    if (isFinishing || isDestroyed) return@deleteTripAsync
                    when (result) {
                        is TripRepository.RemoteOpResult.Success -> {
                            Toast.makeText(this, "Đã xóa chuyến đi", Toast.LENGTH_SHORT).show()
                            finish()
                        }
                        is TripRepository.RemoteOpResult.Error -> {
                            Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun promptAdjustBudget(trip: ManualTrip) {
        if (!viewModel.isFirebase && viewModel.findTrip(tripId) == null) return
        if (activeDialog != null) return
        val draft = dialogDraft?.takeIf { it.type == TripDialogDraft.Type.BUDGET }
            ?: TripDialogDraft(TripDialogDraft.Type.BUDGET, trip.budget.toString())
        val input = EditText(this).apply {
            id = R.id.trip_budget_input
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            doneHidesKeyboard()
            setText(draft.input)
            setSelection(text.length)
            setTextColor(ProfileUi.INK)
            textSize = 14f
            background = ui.rounded(ProfileUi.PALE, 12, ProfileUi.BORDER)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            doAfterTextChanged { draft.input = it.toString(); error = null }
        }
        val inputContainer = FrameLayout(this).apply {
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(4))
            addView(input, FrameLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Điều chỉnh ngân sách (₫)")
            .setView(inputContainer)
            .setPositiveButton("Cập nhật", null)
            .setNegativeButton("Hủy", null)
            .create()
        dialog.setOnShowListener {
            val saveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveBtn.setOnClickListener {
                if (isMutating) return@setOnClickListener
                val newBudget = input.text.toString().trim().toLongOrNull()
                if (newBudget == null || newBudget <= 0) {
                    input.error = "Vui lòng nhập ngân sách lớn hơn 0."
                    input.requestFocus()
                    return@setOnClickListener
                }
                isMutating = true
                saveBtn.isEnabled = false
                viewModel.updateBudgetAsync(trip.id, newBudget) { result ->
                    isMutating = false
                    if (isFinishing || isDestroyed) return@updateBudgetAsync
                    when (result) {
                        is TripRepository.RemoteOpResult.Success -> {
                            currentTrip = result.data
                            if (dialog.isShowing) dialog.dismiss()
                            render()
                        }
                        is TripRepository.RemoteOpResult.Error -> {
                            saveBtn.isEnabled = true
                            input.error = result.message
                            input.requestFocus()
                        }
                    }
                }
            }
        }
        showDraftDialog(dialog, draft)
    }

    private fun promptAddExpense(existing: ExpenseItem? = null) {
        if ((!viewModel.isFirebase && viewModel.findTrip(tripId) == null) || activeDialog != null) return
        val editingTripId = tripId
        val draft = dialogDraft?.takeIf { it.type == TripDialogDraft.Type.EXPENSE }
            ?: TripDialogDraft(TripDialogDraft.Type.EXPENSE, existing?.title.orEmpty(),
                existing?.amount?.toString().orEmpty(), expenseId = existing?.id)
        val layout = ui.column().apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12)) }
        val titleInput = EditText(this).apply {
            id = R.id.trip_expense_title_input
            hint = "Tên khoản chi (ví dụ: Vé tham quan, ăn trưa)"
            filters = arrayOf(android.text.InputFilter.LengthFilter(150))
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_NEXT
            setText(draft.input)
            doAfterTextChanged { draft.input = it.toString() }
        }
        val amtInput = EditText(this).apply {
            id = R.id.trip_expense_amount_input
            hint = "Số tiền (₫)"
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(12))
            setSingleLine(true)
            doneHidesKeyboard()
            setText(draft.amount)
            doAfterTextChanged {
                draft.amount = it.toString()
                error = null
            }
        }
        titleInput.nextFocusForwardId = amtInput.id
        titleInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_NEXT) {
                amtInput.requestFocus()
                true
            } else false
        }
        layout.addView(titleInput)
        gap(layout, 8)
        layout.addView(amtInput)
        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing != null) "Sửa khoản chi thực tế" else "Thêm khoản chi thực tế")
            .setView(layout)
            .setPositiveButton(if (existing != null) "Lưu" else "Thêm", null)
            .setNegativeButton("Hủy", null)
        if (existing != null) builder.setNeutralButton("Xóa", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            val saveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val deleteBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            saveBtn.setOnClickListener {
                if (isMutating) return@setOnClickListener
                val amt = amtInput.text.toString().trim().toLongOrNull()
                if (amt == null || amt !in 0L..MAX_AMOUNT) {
                    amtInput.error = "Vui lòng nhập số tiền hợp lệ (0đ nếu không phát sinh)."
                    amtInput.requestFocus()
                    return@setOnClickListener
                }
                if (currentTrip == null && viewModel.findTrip(editingTripId) == null) {
                    Toast.makeText(this, "Chuyến đi không còn tồn tại.", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    return@setOnClickListener
                }
                val title = titleInput.text.toString().trim().ifBlank { "Khoản chi" }
                val date = existing?.date ?: SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
                val item = existing?.copy(title = title, amount = amt)
                    ?: ExpenseItem(title, amt, date, id = draft.newExpenseId)
                isMutating = true
                saveBtn.isEnabled = false
                deleteBtn?.isEnabled = false
                viewModel.saveExpenseAsync(editingTripId, item) { result ->
                    isMutating = false
                    if (isFinishing || isDestroyed) return@saveExpenseAsync
                    when (result) {
                        is TripRepository.RemoteOpResult.Success -> {
                            currentExpenses = result.data
                            if (dialog.isShowing) dialog.dismiss()
                            render()
                        }
                        is TripRepository.RemoteOpResult.Error -> {
                            saveBtn.isEnabled = true
                            deleteBtn?.isEnabled = true
                            amtInput.error = result.message
                            amtInput.requestFocus()
                        }
                    }
                }
            }
            if (existing != null) deleteBtn?.setOnClickListener {
                if (isMutating) return@setOnClickListener
                expenseDeleteDialog?.dismiss()
                expenseDeleteDialog = AlertDialog.Builder(this)
                    .setTitle("Xóa khoản chi?")
                    .setMessage("Chỉ xóa khoản chi này. Trạng thái đã tham quan và dự toán vẫn được giữ nguyên.")
                    .setNegativeButton("Hủy", null)
                    .setPositiveButton("Xóa") { _, _ ->
                        if (isMutating) return@setPositiveButton
                        isMutating = true
                        saveBtn.isEnabled = false
                        deleteBtn.isEnabled = false
                        viewModel.removeExpenseAsync(editingTripId, existing.id) { result ->
                            isMutating = false
                            if (isFinishing || isDestroyed) return@removeExpenseAsync
                            when (result) {
                                is TripRepository.RemoteOpResult.Success -> {
                                    currentExpenses = result.data
                                    if (dialog.isShowing) dialog.dismiss()
                                    render()
                                }
                                is TripRepository.RemoteOpResult.Error -> {
                                    saveBtn.isEnabled = true
                                    deleteBtn.isEnabled = true
                                    Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }.show()
            }
        }
        showDraftDialog(dialog, draft)
    }

    private fun shareTrip(trip: ManualTrip) {
        val days = TripDates.days(trip.startDate, trip.endDate)
        val stopsSummary = trip.stops.take(5).joinToString(", ") { it.title }
        val text = "Kế hoạch du lịch của tôi: ${trip.name} tại ${trip.destinationName}\n" +
                "Thời gian: ${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)} ($days ngày)\n" +
                "Địa điểm: $stopsSummary\n" +
                "Cùng khám phá trên TravelMate!"
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        startActivity(Intent.createChooser(sendIntent, "Chia sẻ chuyến đi qua"))
    }

    private fun openMap(stopId: String? = null) {
        val trip = currentTrip ?: return
        if (!viewModel.isScopeCurrent || viewModel.storageScopeKey != boundScopeKey) return
        startActivity(com.example.travelmate.ui.map.InteractiveMapActivity.tripIntent(
            this, trip.id, visitedOnly = TripLifecycle.isPast(trip, TripHistoryData.today()), focusStopId = stopId
        ))
    }

    // ─── Lưu chi phí ─────────────────────────────────────────────────

    private fun loadExpenses(id: String): List<ExpenseItem> =
        if (id == tripId && (currentTrip != null || currentExpenses.isNotEmpty())) currentExpenses
        else viewModel.expenses(id)
}
