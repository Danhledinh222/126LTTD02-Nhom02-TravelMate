package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.validation.TripCompanions
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import com.google.android.material.button.MaterialButton
import android.content.ActivityNotFoundException
import android.net.Uri
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.travelmate.ui.destination.catalogCategoryLabel
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch
import com.example.travelmate.ui.explore.DiscoveryCategory
import kotlinx.coroutines.launch
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.SeekBar
import android.os.Handler
import android.os.Looper
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.content.IntentCompat
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.ui.weather.WeatherUi
import com.example.travelmate.data.local.seed.WeatherLocations
import com.example.travelmate.ui.weather.WeatherPanelView
import com.example.travelmate.ui.destination.CatalogTripSeed
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.destination.catalogPlaceId
import com.example.travelmate.ui.destination.catalogTripIdError
import com.example.travelmate.ui.destination.editorDestination
import kotlinx.coroutines.flow.collect
import com.example.travelmate.ui.destination.recordedPlace
import com.example.travelmate.ui.destination.withRecordedPlace
import com.example.travelmate.ui.destination.toTripSeed
import com.example.travelmate.ui.destination.toTripStop
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/**
 * Quy trình từng bước tạo chuyến đi thủ công với dữ liệu lịch trình riêng cho từng điểm đến.
 *   Bước 0 - Chọn điểm đến (chọn điểm đến với dấu chọn rõ ràng và chức năng tìm kiếm)
 *   Bước 1 - Chọn thời gian & số người (ngày và thời lượng)
 *   Bước 2 - Ngân sách & loại chuyến đi (ngân sách và người đồng hành)
 *   Bước 3 - Sở thích chuyến đi & nhịp độ (sở thích và nhịp độ)
 *   Bước 4 - Địa điểm dành cho bạn (danh mục địa điểm gợi ý)
 *   Bước 5 - Lịch trình của bạn (lịch trình chi tiết với phân bổ theo ngày và chỉnh sửa - Hình 1)
 *   Bước 6 - Chuyến đi đã sẵn sàng! (màn hình tổng kết sau khi hoàn tất - Hình 2)
 */
class ManualTripActivity : SignedInActivity() {

    // region Trạng thái
    private lateinit var ui: ProfileUi
    private val viewModel: ManualTripViewModel by viewModels()

    private var stage = 0
    private var selectedDestination: TripDestination? = null
    private val catalogRegion get() = selectedDestination.explicitCatalogRegionId() != null
    private val seededCatalogEntry get() = catalogRegion && intent.hasExtra(EXTRA_CATALOG_SEED)
    private var startDate = TripDates.iso(Calendar.getInstance())
    private var endDate = TripDates.plus(startDate, 3)
    private var people = 1
    private var budget = 3_000_000L
    private var budgetText = "3000000"
    private var travelType = "Một mình"
    private val interests = mutableSetOf<String>()
    private var pace = "Cân bằng"
    private val chosenStops = mutableListOf<TripStop>()
    private val unscheduledIds = mutableSetOf<String>()
    private var activeDay = 0
    private var tripName = ""
    private var searchQuery = ""
    private var choosingSeed = false
    private var seedQuery = ""
    private var stopQuery = ""
    private var stopCategory = ""
    private var selectedStopsExpanded = false
    private var browsingCustomCatalog = false
    private var customDestinationOpen = false
    private var customDestinationName = ""
    private var savedTripId: String? = null
    private var draftId = UUID.randomUUID().toString()
    private var coverImageUrl: String? = null
    private var endedOn: String? = null
    private var baseTrip: ManualTrip? = null
    private var pendingUploadStopId: String? = null
    private var initialLoading = false
    private var initialLoadError: String? = null
    private var boundScopeKey: String? = null
    private var dirty = false

    private var editingInfo = false
    private var editingStops = false
    private var isGenerating = false
    private var calendarMonth = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
    private var selectingEnd = false
    private class RegionList(val holder: LinearLayout) {
        val rows = mutableMapOf<String, ManualRegionPreviewBinding>()
        var renderedRegions: ManualTripCatalog.RegionsState? = null
        var renderedQuery = ""

        fun updatePreviews(previews: Map<String, ManualTripCatalog.RegionPreview>) {
            rows.forEach { (id, row) -> row.update(previews[id]) }
        }
    }
    private var regionList: RegionList? = null
    private var placeList: LinearLayout? = null
    private var activeScroll: ScrollView? = null
    private var renderedStage = -1
    private var scrollY = 0
    private val generationHandler = Handler(Looper.getMainLooper())
    private val placeDetailLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (result.resultCode == Activity.RESULT_OK && checkEditorScope()) {
            val catalogSeed = IntentCompat.getSerializableExtra(
                data, DestinationDetailActivity.EXTRA_SELECTED_CATALOG_PLACE, CatalogTripSeed::class.java
            )
            if (stage == 0 && choosingSeed) {
                catalogSeed?.let { selectCatalogSeed(it) }
                return@registerForActivityResult
            }
            val stop = if (data.hasExtra(DestinationDetailActivity.EXTRA_SELECTED_CATALOG_PLACE)) {
                catalogSeed?.stop()
            } else if (data.hasExtra(DestinationDetailActivity.EXTRA_STOP_SNAPSHOT)) {
                data.recordedPlace(data.getStringExtra(DestinationDetailActivity.EXTRA_SELECTED_PLACE), boundScopeKey)?.toTripStop()
            } else {
                data.getStringExtra(DestinationDetailActivity.EXTRA_SELECTED_PLACE)?.let {
                    DestinationRepository.from(this).getDestination(it)?.toTripStop()
                }
            }
            stop?.let(::addDetailSelection)
        }
    }
    private val imagePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val targetStopId = pendingUploadStopId
        pendingUploadStopId = null
        if (uri == null) return@registerForActivityResult
        if (viewModel.isBusy) {
            toast("Đang xử lý yêu cầu khác, vui lòng đợi.")
            return@registerForActivityResult
        }
        viewModel.upload(targetStopId, uri)
        render()
    }

    // Các trường của hộp thoại hoạt động tùy chỉnh
    private var customOpen = false
    private var customTitle = ""
    private var customCategory = ""
    private var customCost = ""
    private var customTime = "09:00"
    private var customDay = 0
    // endregion

    // region Vòng đời
    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        ui = ProfileUi(this)
        boundScopeKey = savedInstanceState?.getString("boundScopeKey") ?: viewModel.scopeKey
        if (intent.hasExtra(EXTRA_DRAFT) || intent.hasExtra(EXTRA_MANUAL_HANDOFF) || intent.hasExtra(EXTRA_STORAGE_SCOPE)) {
            val launchScope = intent.getStringExtra(EXTRA_STORAGE_SCOPE)
            if (launchScope.isNullOrBlank() || launchScope != boundScopeKey) {
                finish()
                return
            }
        }
        if (!checkEditorScope()) return

        if (savedInstanceState != null) {
            restore(savedInstanceState)
            if (initialLoading && savedTripId != null && !viewModel.isBusy && viewModel.result.value == null) {
                viewModel.load(savedTripId!!)
            }
        } else if (intent.hasExtra(EXTRA_DRAFT)) {
            val draft = intent.getStringExtra(EXTRA_DRAFT)?.let(TripStore::decode)
            if (draft == null) {
                Toast.makeText(this, "Không thể mở bản nháp chuyến đi", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            load(draft)
            savedTripId = null
            dirty = true
            stage = 5
        } else if (intent.hasExtra(EXTRA_MANUAL_HANDOFF)) {
            val handoff = IntentCompat.getSerializableExtra(intent, EXTRA_MANUAL_HANDOFF, PlannerManualHandoff::class.java)
            if (handoff == null) { finish(); return }
            selectedDestination = handoff.destination()
            searchQuery = handoff.regionQuery
            if (TripDates.days(handoff.start, handoff.end) in 1..30) {
                startDate = handoff.start
                endDate = handoff.end
                calendarMonth = requireNotNull(TripDates.parse(startDate)).apply { set(Calendar.DAY_OF_MONTH, 1) }
            }
            people = handoff.people
            handoff.budgetText.toLongOrNull()?.takeIf { it in 1L..MAX_BUDGET }?.let { budget = it }
            budgetText = handoff.budgetText.ifBlank { budget.toString() }
            travelType = handoff.travelType
            interests.addAll(handoff.interests)
            pace = handoff.pace
            stage = if (handoff.chooseDestination || selectedDestination == null) 0 else 4
            dirty = true
        } else if (intent.hasExtra(EXTRA_CATALOG_SEED)) {
            val seed = IntentCompat.getSerializableExtra(intent, EXTRA_CATALOG_SEED, CatalogTripSeed::class.java)
            if (seed == null || seed.placeId.isBlank() || seed.name.isBlank()) {
                toast("Không thể mở địa điểm từ danh mục")
                finish()
                return
            }
            val stop = seed.stop()
            stop.catalogTripIdError()?.let { toast(it); finish(); return }
            applyCatalogSeed(seed, stop, seed.manualSeedDestination())
            dirty = true
        } else if (intent.hasExtra(EXTRA_PLACE_ID)) {
            val placeId = intent.getStringExtra(EXTRA_PLACE_ID).orEmpty()
            // Exact saved place or trip-stop snapshot; an ID alone is not enough to create a stop.
            val hasSnapshot = intent.hasExtra(DestinationDetailActivity.EXTRA_STOP_SNAPSHOT)
            val place = if (hasSnapshot) {
                intent.recordedPlace(placeId, boundScopeKey)
            } else {
                DestinationRepository.from(this).getDestination(placeId)
            }
            if (place == null) {
                toast("Không tìm thấy thông tin địa điểm đã lưu")
                finish()
                return
            }
            // A bare legacy ID is not a catalog region. Use only the saved area's own label.
            val areaId = place.areaId
            if (!areaId.isNullOrBlank() && place.locationArea.isNotBlank() &&
                (hasSnapshot || areaId == intent.getStringExtra(EXTRA_AREA_ID))) {
                selectedDestination = TripDestination(areaId, place.locationArea, 0, "")
            }
            chosenStops.add(place.toTripStop().also { unscheduledIds.add(it.id) })
            coverImageUrl = place.imageUrl?.trim()?.takeIf { it.isNotEmpty() }
            stage = if (selectedDestination != null) 1 else 0
            dirty = true
        } else {
            intent.getStringExtra(EXTRA_TRIP_ID)?.let { id ->
                val trip = viewModel.findTrip(id)
                if (trip != null) {
                    load(trip)
                    baseTrip = trip
                    stage = 5
                    if (viewModel.isFirebase) {
                        viewModel.load(id)
                    }
                } else if (viewModel.isFirebase) {
                    savedTripId = id
                    draftId = id
                    stage = 5
                    initialLoading = true
                    viewModel.load(id)
                } else {
                    Toast.makeText(this, "Không tìm thấy chuyến đi", Toast.LENGTH_SHORT).show()
                    finish()
                    return
                }
            }
        }

        viewModel.result.observe(this) { outcome ->
            if (outcome == null || !checkEditorScope()) return@observe
            viewModel.clearOutcome()
            handleOutcome(outcome)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })

        render()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.catalog.regions.collect { regionList?.let(::refillDestinations) } }
                launch { viewModel.catalog.regionPreviews.collect { regionList?.updatePreviews(it) } }
                launch { viewModel.catalog.places.collect { placeList?.let(::refillStops) } }
            }
        }
        if (customDestinationOpen) openCustomDestinationDialog(reset = false)
        if (customOpen) openCustomActivityDialog(reset = false)
    }

    private fun handleOutcome(outcome: ManualTripViewModel.Outcome) {
        when (outcome) {
            is ManualTripViewModel.Outcome.Loaded -> {
                initialLoading = false
                initialLoadError = null
                if (!dirty || baseTrip == null) {
                    load(outcome.trip)
                    baseTrip = outcome.trip
                    stage = 5
                }
                render()
            }
            is ManualTripViewModel.Outcome.Saved -> {
                val saved = outcome.trip
                load(saved)
                baseTrip = saved
                tripName = saved.name
                savedTripId = saved.id
                dirty = false
                editingInfo = false
                editingStops = false
                stage = 6
                render()
            }
            is ManualTripViewModel.Outcome.Image -> {
                if (outcome.stopId == null) {
                    coverImageUrl = outcome.url
                } else {
                    val idx = chosenStops.indexOfFirst { it.id == outcome.stopId }
                    if (idx >= 0) {
                        chosenStops[idx] = chosenStops[idx].copy(imageUrl = outcome.url)
                    }
                }
                dirty = true
                toast("Đã tải ảnh lên")
                render()
            }
            is ManualTripViewModel.Outcome.Deleted -> {
                dirty = false
                openTrips()
            }
            is ManualTripViewModel.Outcome.Failed -> {
                if (initialLoading) {
                    initialLoading = false
                    initialLoadError = outcome.message
                } else {
                    if (outcome.isNotFound && !dirty) {
                        baseTrip = null
                        initialLoadError = outcome.message
                    }
                    toast(outcome.message)
                }
                render()
            }
        }
    }

    override fun onSignedInResume() {
        checkEditorScope()
    }

    private fun checkEditorScope(): Boolean {
        if (isFinishing || isDestroyed) return false
        if (viewModel.isScopeCurrent && boundScopeKey == viewModel.scopeKey) return true
        finish()
        return false
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString("boundScopeKey", boundScopeKey)
        outState.putString("draft", TripStore.encode(currentTrip(tripName)))
        baseTrip?.let { outState.putString("baseTrip", TripStore.encode(it)) }
        outState.putString("savedId", savedTripId)
        outState.putString("draftId", draftId)
        outState.putString("typedTripName", tripName)
        outState.putStringArrayList("unscheduledStops", ArrayList(unscheduledIds))
        outState.putString("pendingUploadStopId", pendingUploadStopId)
        outState.putBoolean("initialLoading", initialLoading)
        outState.putString("initialLoadError", initialLoadError)
        outState.putString("destId", selectedDestination?.id.orEmpty())
        outState.putInt("stage", stage)
        outState.putString("budgetText", budgetText)
        outState.putString("query", searchQuery)
        outState.putBoolean("choosingSeed", choosingSeed)
        outState.putString("seedQuery", seedQuery)
        outState.putString("stop_query", stopQuery)
        outState.putString("stop_category", stopCategory)
        outState.putBoolean("selectedStopsExpanded", selectedStopsExpanded)
        outState.putBoolean("browsingCustomCatalog", browsingCustomCatalog)
        outState.putBoolean("customDestinationOpen", customDestinationOpen)
        outState.putString("customDestinationName", customDestinationName)
        outState.putInt("day", activeDay)
        outState.putInt("scroll_y", activeScroll?.scrollY ?: scrollY)
        outState.putBoolean("dirty", dirty)
        outState.putBoolean("editingInfo", editingInfo)
        outState.putBoolean("editingStops", editingStops)
        outState.putBoolean("customOpen", customOpen)
        outState.putString("customTitle", customTitle)
        outState.putString("customCategory", customCategory)
        outState.putString("customCost", customCost)
        outState.putString("customTime", customTime)
        outState.putInt("customDay", customDay)
        outState.putBoolean("selectingEnd", selectingEnd)
        outState.putLong("calendarMonth", calendarMonth.timeInMillis)
        // Khi màn hình tạo lại, tiếp tục từ lịch trình đã được phân bổ.
        if (isGenerating) outState.putInt("stage", 5)
    }

    private fun restore(b: Bundle) {
        draftId = b.getString("draftId", draftId)
        savedTripId = b.getString("savedId")
        baseTrip = b.getString("baseTrip")?.let(TripStore::decode)
        pendingUploadStopId = b.getString("pendingUploadStopId")
        initialLoading = b.getBoolean("initialLoading", false)
        initialLoadError = b.getString("initialLoadError")
        b.getString("draft")?.let(TripStore::decodeEditorState)?.let(::load)
        savedTripId = b.getString("savedId")
        tripName = b.getString("typedTripName", tripName).orEmpty()
        unscheduledIds.addAll(b.getStringArrayList("unscheduledStops").orEmpty())
        val destId = b.getString("destId").orEmpty()
        if (destId.isBlank()) selectedDestination = null
        stage = b.getInt("stage").coerceIn(0, 6)
        budgetText = b.getString("budgetText", budget.toString()).orEmpty()
        searchQuery = b.getString("query", "").orEmpty()
        choosingSeed = b.getBoolean("choosingSeed")
        seedQuery = b.getString("seedQuery").orEmpty()
        stopQuery = b.getString("stop_query", "").orEmpty()
        stopCategory = b.getString("stop_category", "").orEmpty()
        selectedStopsExpanded = b.getBoolean("selectedStopsExpanded")
        browsingCustomCatalog = b.getBoolean("browsingCustomCatalog")
        customDestinationOpen = b.getBoolean("customDestinationOpen")
        customDestinationName = b.getString("customDestinationName").orEmpty()
        activeDay = b.getInt("day").coerceIn(0, (dayCount() - 1).coerceAtLeast(0))
        scrollY = b.getInt("scroll_y", 0)
        renderedStage = stage
        dirty = b.getBoolean("dirty")
        editingInfo = b.getBoolean("editingInfo")
        editingStops = b.getBoolean("editingStops")
        customOpen = b.getBoolean("customOpen")
        customTitle = b.getString("customTitle", "").orEmpty()
        customCategory = b.getString("customCategory", "").orEmpty()
        customCost = b.getString("customCost", "").orEmpty()
        customTime = b.getString("customTime", "09:00").orEmpty()
        customDay = b.getInt("customDay").coerceIn(0, (dayCount() - 1).coerceAtLeast(0))
        selectingEnd = b.getBoolean("selectingEnd")
        calendarMonth.timeInMillis = b.getLong("calendarMonth", calendarMonth.timeInMillis)
    }
    // endregion

    // region Tải và dữ liệu
    private fun load(t: ManualTrip) {
        selectedDestination = t.editorDestination()
        startDate = t.startDate
        endDate = t.endDate
        people = t.people
        budget = t.budget
        budgetText = budget.toString()
        travelType = t.travelType
        interests.clear(); interests.addAll(t.interests)
        pace = t.pace
        chosenStops.clear(); chosenStops.addAll(t.stops)
        tripName = t.name
        coverImageUrl = t.coverImageUrl
        endedOn = t.endedOn
        savedTripId = t.id
        draftId = t.id
    }

    private fun currentTrip(name: String) = ManualTrip(
        id = savedTripId ?: draftId,
        name = name.ifBlank { "Chuyến đi ${selectedDestination?.name ?: "mới"}" },
        destinationId = selectedDestination?.id.orEmpty(),
        destinationName = selectedDestination?.name.orEmpty(),
        startDate = startDate, endDate = endDate,
        budget = budget, people = people,
        travelType = travelType, interests = interests.toList(),
        pace = pace, stops = chosenStops.toList(),
        endedOn = endedOn ?: baseTrip?.endedOn,
        coverImageUrl = coverImageUrl
    )

    private fun isStopSelected(stop: TripStop): Boolean = chosenStops.any {
        it.id == stop.id || (!stop.placeId.isNullOrBlank() && it.placeId == stop.placeId)
    }

    private fun addDetailSelection(stop: TripStop) {
        stop.catalogTripIdError()?.let { toast(it); return }
        if (isStopSelected(stop)) {
            Toast.makeText(this, "Địa điểm đã có trong chuyến đi", Toast.LENGTH_SHORT).show()
            return
        }
        val targetDay = if (stage == 5 || editingStops) activeDay else 0
        chosenStops.add(stop.copy(day = targetDay))
        if (stage == 4 && !editingStops) unscheduledIds.add(stop.id)
        dirty = true
        scrollY = activeScroll?.scrollY ?: scrollY
        render()
    }

    private fun openStopDetail(stop: TripStop) {
        val area = selectedDestination?.name.orEmpty()
        val areaId = selectedDestination?.id.orEmpty()
        val selected = !(stage == 0 && choosingSeed) && isStopSelected(stop)
        val intent = DestinationDetailActivity.editorIntent(this, stop.withLocalPlaceIdentity(), area, areaId, selected)
        placeDetailLauncher.launch(intent)
    }

    private fun dayCount() = TripDates.days(startDate, endDate).coerceIn(1, 30)

    private fun small(value: String, bold: Boolean = false, color: Int = ProfileUi.MUTED) =
        ui.text(value, 12f, bold, color).apply { layoutParams = LinearLayout.LayoutParams(-2, -2) }

    private fun panel() = ui.column().apply {
        background = ui.rounded(Color.WHITE, 16, BORDER)
        setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
    }

    private fun mountPanel(body: LinearLayout, view: View) {
        body.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(14) })
    }

    private fun chip(label: String, selected: Boolean = false, action: (() -> Unit)? = null) =
        small(label, true, ProfileUi.TEAL).apply {
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            background = ui.rounded(if (selected) SELECTED_BG else Color.WHITE, 12, if (selected) ProfileUi.TEAL else BORDER)
            if (action != null) {
                minimumHeight = ui.dp(48)
                minimumWidth = ui.dp(48)
                gravity = Gravity.CENTER
                isFocusable = true
                isSelected = selected
                setOnClickListener { action() }
            }
        }

    private fun summaryPanel(body: LinearLayout) {
        val box = panel()
        box.addView(ui.text("Tóm tắt chuyến đi", 14f, true))
        listOf("Điểm đến" to (selectedDestination?.name ?: "Chưa chọn điểm đến"),
            "Ngày đi" to "${TripDates.label(startDate)} – ${TripDates.label(endDate)}",
            "Thời lượng" to "${dayCount()} ngày ${dayCount() - 1} đêm",
            "Ngân sách" to TripDates.money(budgetText.toLongOrNull() ?: budget)).forEach { (key, value) ->
            ui.addGap(box, 8)
            val row = ui.row()
            row.addView(small(key), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(small(value, true, ProfileUi.INK).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 2f))
            box.addView(row)
        }
        mountPanel(body, box)
    }

    private fun compactSummary(body: LinearLayout) {
        val box = ui.column().apply {
            background = ui.rounded(SELECTED_BG, 14)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        box.addView(ui.text("${selectedDestination?.name.orEmpty()}  ·  ${dayCount()} ngày ${dayCount() - 1} đêm", 13f, true, ProfileUi.TEAL))
        ui.addGap(box, 6)
        box.addView(ui.text("$people người  ·  ${TripDates.money(budgetText.toLongOrNull() ?: budget)}  ·  $travelType", 11f, color = ProfileUi.MUTED))
        mountPanel(body, box)
    }

    private fun generationPage(body: LinearLayout) {
        sectionHead(body, "Đang tạo chuyến đi của bạn")
        subNote(body, "TravelMate đang sắp xếp các địa điểm thành một lịch trình phù hợp.")
        val image = ImageView(this).apply {
            setImageResource(R.drawable.manual_route_illustration)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(Color.WHITE, 18); clipToOutline = true
        }
        body.addView(image, LinearLayout.LayoutParams(-1, ui.dp(190)))
        ui.addGap(body, 24)
        listOf("✓  Đã ghi nhận sở thích của bạn", "✓  Đã chọn ${chosenStops.size} địa điểm phù hợp", "◌  Đang sắp xếp thời gian theo từng ngày").forEach {
            body.addView(ui.text(it, 14f, true, ProfileUi.TEAL)); ui.addGap(body, 18)
        }
        summaryPanel(body)
        subNote(body, "Chỉ một lát nữa thôi, hành trình của bạn sẽ sẵn sàng.")
    }

    override fun onDestroy() {
        regionList = null
        generationHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
    // endregion

    // region Hiển thị bố cục
    private fun render() {
        if (!checkEditorScope()) return
        regionList = null
        placeList = null
        if (renderedStage != stage) {
            scrollY = 0
            renderedStage = stage
        } else {
            scrollY = activeScroll?.scrollY ?: scrollY
        }

        val root = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -1)
            setBackgroundColor(ProfileUi.PALE)
        }

        // Thanh điều hướng trên cùng
        renderTopBar(root)

        // Vạch tiến trình (bước 0 đến 5)
        if (stage < 6) {
            renderProgressBar(root)
        }

        // Nội dung có thể cuộn
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(24)) }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        activeScroll = scrollView
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        if (initialLoading) {
            body.addView(android.widget.ProgressBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = ui.dp(32)
                }
            })
            ui.addGap(body, 12)
            body.addView(ui.text("Đang tải lịch trình...", 15f, true, ProfileUi.INK).apply {
                gravity = Gravity.CENTER
            })
        } else if (initialLoadError != null && baseTrip == null) {
            body.addView(ui.text(initialLoadError ?: "Không tìm thấy chuyến đi.", 15f, true, ProfileUi.INK))
            ui.addGap(body, 12)
            savedTripId?.let { id ->
                body.addView(ui.action("Thử lại") {
                    initialLoading = true
                    initialLoadError = null
                    viewModel.load(id)
                    render()
                })
                ui.addGap(body, 10)
            }
            body.addView(ui.action("Quay lại") { finish() })
        } else if (isGenerating) generationPage(body) else when (stage) {
            0 -> if (choosingSeed) seedPage(body) else destinationPage(body)
            1 -> datesPage(body)
            2 -> budgetPage(body)
            3 -> interestsPage(body)
            4 -> stopsPage(body)
            5 -> itineraryPage(body)
            else -> successPage(body)
        }

        val showFooter = !initialLoading && !(initialLoadError != null && baseTrip == null) &&
            stage < 6 && !isGenerating && !(stage == 0 && choosingSeed)
        if (showFooter) renderBottomBar(root)

        setContentView(root)
        ui.insets(root)
        if (showFooter) {
            val footer = root.getChildAt(root.childCount - 1)
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
                val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, 0)
                footer.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12) + maxOf(bars.bottom, ime.bottom))
                insets
            }
            androidx.core.view.ViewCompat.requestApplyInsets(root)
        }
        val restoredY = scrollY
        scrollView.post { scrollView.scrollTo(0, restoredY) }
    }

    private fun renderTopBar(root: LinearLayout) {
        val bar = ui.row().apply {
            minimumHeight = ui.dp(64)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
        }

        // Nút quay lại có nền tròn
        val backBtn = FrameLayout(this).apply {
            background = ui.rounded(Color.WHITE, 20, BORDER)
            val icon = ui.icon(R.drawable.ic_arrow_back, 18, ProfileUi.INK).apply {
                contentDescription = "Quay lại"
            }
            addView(icon, FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            isFocusable = true
            setOnClickListener { navigateBack() }
        }
        bar.addView(backBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))

        // Văn bản tiêu đề (và "Lịch trình chi tiết" để tương thích với trợ năng/kiểm thử)
        val titleText = "Tạo chuyến đi"
        val titleView = ui.text(titleText, 17f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            if (stage == 5) contentDescription = "Lịch trình chi tiết"
        }
        bar.addView(titleView)

        // Nút bên phải (menu ba chấm hoặc khoảng trống)
        if (stage == 5) {
            val menuBtn = FrameLayout(this).apply {
                background = ui.rounded(Color.WHITE, 20, BORDER)
                addView(TextView(this@ManualTripActivity).apply {
                    text = "···"
                    textSize = 18f
                    setTextColor(ProfileUi.INK)
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(-1, -1))
                contentDescription = getString(R.string.trip_manual_options)
                isFocusable = true
                setOnClickListener { showTripOptions() }
            }
            bar.addView(menuBtn, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        } else {
            bar.addView(View(this), LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        }

        root.addView(bar)
    }

    private fun renderProgressBar(root: LinearLayout) {
        val progressArea = ui.column().apply { setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(12)) }
        val label = when {
            editingInfo -> "CHỈNH SỬA THÔNG TIN"
            editingStops -> "THÊM ĐỊA ĐIỂM"
            else -> "BƯỚC ${stage + 1} / 6"
        }
        progressArea.addView(ui.text(label, 11f, true, ProfileUi.TEAL))
        ui.addGap(progressArea, 6)
        val track = FrameLayout(this).apply { background = ui.rounded(BORDER, 4) }
        val fill = View(this).apply { background = ui.rounded(ProfileUi.TEAL, 4) }
        track.addView(fill, FrameLayout.LayoutParams(0, -1))
        track.post { fill.layoutParams = FrameLayout.LayoutParams((track.width * (stage + 1) / 6f).toInt(), -1) }
        progressArea.addView(track, LinearLayout.LayoutParams(-1, ui.dp(4)))
        root.addView(progressArea)
    }

    private fun renderBottomBar(root: LinearLayout) {
        val busy = viewModel.isBusy
        val ctaLabel = when {
            stage == 5 && busy -> "Đang xử lý..."
            stage == 5 -> if (savedTripId == null) "Lưu chuyến đi" else "Lưu thay đổi"
            stage == 4 && editingStops -> "Trở về lịch trình"
            stage == 4 -> "Tạo lịch trình"
            stage == 3 && editingInfo -> "Áp dụng thay đổi"
            stage == 3 -> "Xem địa điểm phù hợp"
            else -> "Tiếp tục"
        }

        val footer = ui.column().apply {
            setBackgroundColor(Color.WHITE)
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12))
            elevation = ui.dp(6).toFloat()
        }

        val actionBtn = ui.action(ctaLabel) { continueStage() }.apply {
            contentDescription = ctaLabel
            isEnabled = !busy && when (stage) {
                0 -> selectedDestination != null
                4 -> chosenStops.isNotEmpty()
                else -> true
            }
            alpha = if (isEnabled) 1f else .45f
        }
        if (stage == 4) {
            footer.addView(ui.text("Đã chọn ${chosenStops.size} địa điểm", 12f, true, ProfileUi.TEAL))
            ui.addGap(footer, 8)
        }
        footer.addView(actionBtn)
        root.addView(footer)
    }

    private fun continueStage() {
        when (stage) {
            0 -> {
                if (selectedDestination == null) {
                    toast("Vui lòng chọn điểm đến để tiếp tục")
                    return
                }
            }
            1 -> { if (!validateDates()) return }
            2 -> { if (!validateBudget()) return }
            4 -> {
                if (chosenStops.isEmpty()) {
                    toast(getString(R.string.trip_manual_pick_at_least_one_stop))
                    return
                }
                hideKeyboard()
                // Tự động phân bổ đều các điểm dừng đã chọn vào ngày 1, 2, 3...
                if (!editingStops) {
                    autoDistributeStops()
                    isGenerating = true
                    render()
                    generationHandler.postDelayed({
                        if (!isFinishing && !isDestroyed) {
                            isGenerating = false
                            stage = 5
                            render()
                        }
                    }, 1100)
                    return
                }
            }
            5 -> {
                saveTrip()
                return
            }
            6 -> {
                openTrips()
                return
            }
        }

        when {
            editingInfo && stage == 3 -> { editingInfo = false; stage = 5 }
            editingStops && stage == 4 -> { editingStops = false; stage = 5 }
            else -> stage++
        }
        hideKeyboard()
        render()
    }
    // endregion

    // region Thành phần giao diện
    private fun sectionHead(body: LinearLayout, text: String) {
        body.addView(ui.text(text, 22f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(body, 6)
    }

    private fun subNote(body: LinearLayout, text: String) {
        body.addView(ui.text(text, 14f, color = ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(body, 16)
    }

    private fun interInput(hint: String, value: String, numeric: Boolean = false, onChanged: (String) -> Unit): EditText =
        EditText(this).apply {
            this.hint = hint
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            typeface = ResourcesCompat.getFont(this@ManualTripActivity, R.font.inter_regular)
            textSize = 15f
            setTextColor(ProfileUi.INK)
            setHintTextColor(ProfileUi.MUTED)
            setSingleLine()
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            background = ui.rounded(Color.WHITE, 14, BORDER)
            isSaveEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) }
            setText(value)
            setSelection(value.length)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    onChanged(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun configureSearch(input: EditText) {
        input.minimumHeight = ui.dp(48)
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                input.clearFocus()
                true
            } else false
        }
    }

    private fun clearSearchButton(input: EditText): TextView =
        ui.text("×", 22f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            contentDescription = "Xóa tìm kiếm"
            isFocusable = true
            visibility = if (input.text.isEmpty()) View.INVISIBLE else View.VISIBLE
            setOnClickListener { input.setText(""); input.requestFocus() }
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    visibility = if (s.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }

    private fun rowCard(
        body: LinearLayout,
        label: String,
        selected: Boolean = false,
        action: (() -> Unit)? = null
    ) {
        val row = ui.row().apply {
            background = ui.rounded(
                if (selected) SELECTED_BG else Color.WHITE, 14,
                if (selected) ProfileUi.TEAL else BORDER
            )
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            if (action != null) { isFocusable = true; setOnClickListener { action() } }
        }
        row.addView(
            ui.text(label, 15f, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        )
        if (selected) {
            row.addView(
                ui.icon(R.drawable.settings_ic_check, 20),
                LinearLayout.LayoutParams(ui.dp(20), ui.dp(20))
            )
        }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(10) })
    }
    // endregion

    // region Bước 0: Chọn điểm đến (tương ứng Hình 3 và 4)
    private fun destinationPage(body: LinearLayout) {
        sectionHead(body, getString(R.string.trip_region_picker_title))
        subNote(body, getString(R.string.trip_manual_region_help))
        selectedDestination?.let { selected ->
            val label = when {
                selected.isCustomDestination -> R.string.trip_manual_selected_custom_destination
                catalogRegion -> R.string.trip_manual_selected_region
                else -> R.string.trip_manual_selected_destination
            }
            body.addView(ui.text(getString(label, selected.name), 14f, true, ProfileUi.TEAL))
            ui.addGap(body, 12)
        }
        // Thanh tìm kiếm có biểu tượng ghim vị trí
        val searchBox = ui.row().apply {
            background = ui.rounded(Color.WHITE, 16, Color.parseColor("#E2EBE9"))
            setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4))
        }
        searchBox.addView(ui.icon(R.drawable.ic_search, 20, ProfileUi.MUTED))
        val searchInput = EditText(this).apply {
            hint = getString(R.string.trip_search_regions)
            typeface = ResourcesCompat.getFont(this@ManualTripActivity, R.font.inter_regular)
            textSize = 14f
            setTextColor(ProfileUi.INK)
            setHintTextColor(ProfileUi.MUTED)
            setSingleLine()
            background = null
            setPadding(ui.dp(10), ui.dp(12), ui.dp(10), ui.dp(12))
            isSaveEnabled = false
            setText(searchQuery)
            setSelection(searchQuery.length)
        }
        configureSearch(searchInput)
        searchBox.addView(searchInput, LinearLayout.LayoutParams(0, -2, 1f))
        searchBox.addView(clearSearchButton(searchInput), LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        searchBox.addView(FrameLayout(this).apply {
            contentDescription = "Mở bản đồ điểm đến"
            isFocusable = true
            background = ui.rounded(Color.parseColor("#FFF1EC"), 12)
            addView(ui.icon(R.drawable.ic_map_pin, 18, CORAL),
                FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            setOnClickListener { openDestinationMap() }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        body.addView(searchBox)
        ui.addGap(body, 12)
        val listHeader = ui.row()
        listHeader.addView(ui.text(getString(R.string.trip_catalog_regions), 16f, true, ProfileUi.INK),
            LinearLayout.LayoutParams(0, -2, 1f))
        listHeader.addView(chip(getString(R.string.trip_manual_destination_options)) { showDestinationOptions() })
        body.addView(listHeader)
        ui.addGap(body, 8)

        val listHolder = ui.column()
        val list = RegionList(listHolder)
        regionList = list
        body.addView(listHolder)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (regionList !== list) return
                searchQuery = s?.toString().orEmpty()
                refillDestinations(list)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        viewModel.catalog.loadRegions()
        refillDestinations(list)
    }

    private fun showDestinationOptions() {
        hideKeyboard()
        val customAction = if (selectedDestination.isCustomDestination) R.string.trip_manual_edit_custom_destination
            else R.string.trip_manual_custom_destination_action
        AlertDialog.Builder(this)
            .setTitle(R.string.trip_manual_destination_options)
            .setItems(arrayOf(getString(customAction), getString(R.string.trip_manual_find_seed))) { _, position ->
                if (position == 0) openCustomDestinationDialog(reset = true) else showSeedPicker(true)
            }
            .show()
    }

    private fun openDestinationMap() {
        val query = searchQuery.trim().ifBlank { selectedDestination?.name ?: "Việt Nam" }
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

    private fun refillDestinations(list: RegionList) {
        val state = viewModel.catalog.regions.value
        // A STARTED collector replays the state that destinationPage may already have rendered.
        if (list.renderedRegions == state && list.renderedQuery == searchQuery) return
        list.renderedRegions = state
        list.renderedQuery = searchQuery
        val holder = list.holder
        list.rows.clear()
        holder.removeAllViews()
        val regions = when (state) {
            ManualTripCatalog.RegionsState.Idle, ManualTripCatalog.RegionsState.Loading -> {
                pickerStatus(holder, "Đang tải khu vực…", loading = true)
                return
            }
            ManualTripCatalog.RegionsState.Error -> {
                pickerStatus(holder, "Không thể tải khu vực.") { viewModel.catalog.loadRegions(forceRefresh = true) }
                return
            }
            is ManualTripCatalog.RegionsState.Ready -> state.regions
        }
        val matches = regions.matchingManualRegions(searchQuery)
        if (matches.isEmpty()) {
            if (regions.isEmpty()) {
                pickerStatus(holder, "Danh mục chưa có khu vực nào.") { viewModel.catalog.loadRegions(forceRefresh = true) }
            } else {
                pickerStatus(holder, getString(R.string.trip_manual_region_not_found))
            }
            return
        }

        matches.forEach { region ->
            val dest = region.toManualDestination()
            val isSelected = selectedDestination?.id == dest.id
            val card = ui.row().apply {
                background = ui.rounded(
                    if (isSelected) SELECTED_BG else Color.WHITE, 16,
                    if (isSelected) ProfileUi.TEAL else Color.parseColor("#E2EBE9")
                )
                setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12))
                isFocusable = true
                this.isSelected = isSelected
                contentDescription = "${dest.name}, ${if (isSelected) "đã chọn" else "chọn"}"
                setOnClickListener { selectDestination(dest) }
            }

            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(Color.WHITE, 12)
                clipToOutline = true
                setImageResource(R.drawable.bg_place_placeholder)
            }
            card.addView(image, LinearLayout.LayoutParams(ui.dp(68), ui.dp(68)))
            val info = ui.column().apply { setPadding(ui.dp(12), 0, ui.dp(8), 0) }
            info.addView(ui.text(dest.name, 16f, true, ProfileUi.INK))
            if (region.countryCode.isNotBlank()) {
                ui.addGap(info, 3)
                info.addView(small(if (region.countryCode.equals("VN", true)) "Việt Nam" else region.countryCode))
            }
            val tags = small("", color = ProfileUi.TEAL).apply { visibility = View.GONE }
            info.addView(tags, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(3) })
            list.rows[region.id] = ManualRegionPreviewBinding(
                loadImage = { url -> TripImages.load(image, url, R.drawable.bg_place_placeholder, 240) },
                setPhotoDescription = { image.contentDescription = it },
                setCategories = { codes ->
                    tags.text = codes.joinToString(" · ", transform = ::catalogCategoryLabel)
                    tags.visibility = if (codes.isEmpty()) View.GONE else View.VISIBLE
                }
            )
            card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

            // Dấu chọn một đáp án bên phải (gọn và rõ ràng)
            val radioCircle = FrameLayout(this).apply {
                if (isSelected) {
                    background = ui.rounded(ProfileUi.TEAL, 12)
                    val tick = ui.icon(R.drawable.settings_ic_check, 14, Color.WHITE)
                    addView(tick, FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
                } else {
                    background = ui.rounded(Color.TRANSPARENT, 12, Color.parseColor("#C6D7D4"))
                }
            }
            card.addView(radioCircle, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))

            holder.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) })
        }
        list.updatePreviews(viewModel.catalog.regionPreviews.value)
    }

    private fun openCustomDestinationDialog(reset: Boolean) {
        if (!checkEditorScope()) return
        if (reset) {
            customDestinationName = selectedDestination?.takeIf { it.isCustomDestination }?.name
                ?: searchQuery.trim().take(MAX_CUSTOM_DESTINATION_NAME_LENGTH).dropLastWhile { it.isHighSurrogate() }
        }
        customDestinationOpen = true
        val box = ui.column().apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), 0) }
        subNote(box, getString(R.string.trip_manual_custom_destination_help))
        val nameInput = interInput(getString(R.string.trip_manual_custom_destination_hint), customDestinationName) {
            customDestinationName = it
        }.apply { filters = arrayOf(android.text.InputFilter.LengthFilter(MAX_CUSTOM_DESTINATION_NAME_LENGTH)) }
        box.addView(nameInput)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.trip_manual_custom_destination_action)
            .setView(box)
            .setNegativeButton("Hủy", null)
            .setPositiveButton(R.string.trip_manual_use_destination, null)
            .create()
        dialog.setOnDismissListener { customDestinationOpen = false }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val destination = customTripDestination(customDestinationName, selectedDestination)
                if (destination == null) {
                    nameInput.error = getString(R.string.trip_manual_custom_destination_error, MAX_CUSTOM_DESTINATION_NAME_LENGTH)
                    nameInput.requestFocus()
                } else {
                    dialog.dismiss()
                    selectDestination(destination)
                }
            }
        }
        dialog.show()
    }

    private fun showSeedPicker(show: Boolean) {
        hideKeyboard()
        choosingSeed = show
        renderedStage = -1
        render()
    }

    private fun seedPage(body: LinearLayout) {
        sectionHead(body, getString(R.string.trip_manual_find_seed))
        subNote(body, getString(R.string.trip_manual_seed_help))
        body.addView(chip(getString(R.string.trip_manual_back_to_regions)) { showSeedPicker(false) })
        ui.addGap(body, 12)
        val searchInput = interInput(getString(R.string.trip_manual_search_places), seedQuery) {
            seedQuery = it
            viewModel.catalog.browseStops(null, seedQuery, null, debounce = true)
        }
        addPlaceSearchRow(body, searchInput)
        val holder = ui.column()
        placeList = holder
        body.addView(holder)
        viewModel.catalog.browseStops(null, seedQuery, null)
        refillStops(holder)
    }

    private fun applyCatalogSeed(seed: CatalogTripSeed, stop: TripStop, destination: TripDestination?) {
        selectedDestination = destination
        if (!isStopSelected(stop)) {
            chosenStops.add(stop)
            unscheduledIds.add(stop.id)
        }
        if (coverImageUrl.isNullOrBlank()) coverImageUrl = seed.imageUrl
        choosingSeed = false
        renderedStage = -1
        stage = if (destination == null) 0 else 1
    }

    private fun selectCatalogSeed(seed: CatalogTripSeed): Boolean {
        if (!checkEditorScope() || seed.placeId.isBlank() || seed.name.isBlank()) return false
        val stop = seed.stop()
        stop.catalogTripIdError()?.let { toast(it); return false }
        val destination = seed.manualSeedDestination() ?: selectedDestination
        if (destination == null) {
            applyCatalogSeed(seed, stop, null)
            dirty = true
            render()
            return true
        }
        selectDestination(destination) { applyCatalogSeed(seed, stop, destination) }
        return true
    }

    private fun selectDestination(dest: TripDestination, afterSelection: (() -> Unit)? = null) {
        if (dest == selectedDestination && afterSelection == null) return
        val changingDestination = selectedDestination != null && selectedDestination?.id != dest?.id
        val doSelect = {
            if (checkEditorScope()) {
                if (changingDestination) {
                    chosenStops.clear()
                    unscheduledIds.clear()
                    stopQuery = ""
                    stopCategory = ""
                    browsingCustomCatalog = false
                    activeDay = 0
                }
                hideKeyboard()
                selectedDestination = dest
                afterSelection?.invoke()
                dirty = true
                render()
            }
        }
        if (changingDestination && chosenStops.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Đổi điểm đến?")
                .setMessage("Các hoạt động đã chọn sẽ được xóa. Thông tin ngày và ngân sách vẫn giữ nguyên.")
                .setNegativeButton("Giữ điểm đến", null)
                .setPositiveButton("Đổi điểm đến") { _, _ -> doSelect() }
                .show()
        } else {
            doSelect()
        }
    }
    // endregion

    // region Bước 1: Chọn thời gian & số người
    private fun datesPage(body: LinearLayout) {
        sectionHead(body, "Bạn sẽ đi khi nào?")
        subNote(body, "Chọn ngày bắt đầu và kết thúc chuyến đi (từ 1 đến 30 ngày).")

        // Ảnh biểu ngữ điểm đến
        val destBanner = ui.row().apply {
            background = ui.rounded(Color.WHITE, 14, BORDER)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        }
        destBanner.addView(ui.icon(R.drawable.ic_map_pin, 18, ProfileUi.TEAL))
        destBanner.addView(ui.text("  ${selectedDestination?.name ?: "Chưa chọn điểm đến"}", 15f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        if (!seededCatalogEntry) destBanner.addView(ui.text("Thay đổi", 13f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            isFocusable = true
            setOnClickListener { choosingSeed = false; stage = 0; render() }
        })
        body.addView(destBanner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(14) })

        val dateCards = ui.row()
        listOf(true, false).forEach { start ->
            val card = panel().apply { setOnClickListener { pickDate(start) } }
            card.addView(small(if (start) "Ngày bắt đầu" else "Ngày kết thúc"))
            ui.addGap(card, 6)
            val dateRow = ui.row()
            dateRow.addView(ui.icon(R.drawable.ic_calendar, 15, CORAL))
            dateRow.addView(small(" ${TripDates.label(if (start) startDate else endDate)}", true, ProfileUi.INK))
            card.addView(dateRow)
            dateCards.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { if (start) rightMargin = ui.dp(8) })
        }
        mountPanel(body, dateCards)

        // Nhãn thời lượng
        val days = dayCount()
        val durationPill = ui.row().apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(18) }
        }
        val pillBg = ui.row().apply {
            background = ui.rounded(SELECTED_BG, 12, ProfileUi.TEAL)
            setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
        }
        pillBg.addView(ui.text("$days ngày ${days - 1} đêm", 14f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        durationPill.addView(pillBg, LinearLayout.LayoutParams(-2, -2))
        body.addView(durationPill)
        calendarPanel(body)
        val quick = ui.row()
        listOf(3, 5, 7).forEach { count ->
            quick.addView(chip("$count ngày", dayCount() == count) {
                applyDateRange(startDate, TripDates.plus(startDate, count - 1))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        }
        body.addView(quick)
        ui.addGap(body, 16)
        summaryPanel(body)
    }

    private fun calendarPanel(body: LinearLayout) {
        val box = panel().apply {
            setPadding(ui.dp(10), ui.dp(14), ui.dp(10), ui.dp(14))
        }
        val head = ui.row()
        head.addView(chip("‹") { calendarMonth.add(Calendar.MONTH, -1); render() }.apply {
            contentDescription = "Tháng trước"
        })
        head.addView(ui.text("Tháng ${calendarMonth.get(Calendar.MONTH) + 1}, ${calendarMonth.get(Calendar.YEAR)}", 14f, true).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(chip("›") { calendarMonth.add(Calendar.MONTH, 1); render() }.apply {
            contentDescription = "Tháng sau"
        })
        box.addView(head)
        ui.addGap(box, 12)
        // Chia đều bảy cột theo chiều rộng thẻ để chọn được cả Chủ nhật mà không kéo ngang.
        val grid = ui.column()
        val labels = ui.row()
        listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").forEach {
            labels.addView(small(it).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, ui.dp(28), 1f))
        }
        grid.addView(labels)
        val offset = (calendarMonth.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val max = calendarMonth.getActualMaximum(Calendar.DAY_OF_MONTH)
        repeat((offset + max + 6) / 7) { week ->
            val row = ui.row()
            repeat(7) { col ->
                val day = week * 7 + col - offset + 1
                val cell = small(if (day in 1..max) "$day" else "").apply { gravity = Gravity.CENTER }
                if (day in 1..max) {
                    val cal = calendarMonth.clone() as Calendar
                    cal.set(Calendar.DAY_OF_MONTH, day)
                    val iso = TripDates.iso(cal)
                    val endpoint = iso == startDate || iso == endDate
                    val inRange = iso >= startDate && iso <= endDate
                    cell.background = ui.rounded(if (endpoint) ProfileUi.TEAL else if (inRange) SELECTED_BG else Color.WHITE, 10)
                    cell.setTextColor(if (endpoint) Color.WHITE else ProfileUi.INK)
                    cell.isEnabled = iso >= TripDates.iso(Calendar.getInstance())
                    cell.alpha = if (cell.isEnabled) 1f else .25f
                    cell.contentDescription = "Chọn ngày ${formatDayDate(iso)}"
                    cell.setOnClickListener {
                        if (!selectingEnd || iso < startDate) {
                            selectingEnd = true
                            applyDateRange(iso, iso)
                        } else {
                            selectingEnd = false
                            applyDateRange(startDate, iso)
                        }
                    }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, ui.dp(48), 1f).apply { setMargins(ui.dp(1), ui.dp(2), ui.dp(1), ui.dp(2)) })
            }
            grid.addView(row)
        }
        box.addView(grid)
        ui.addGap(box, 8)
        box.addView(small(if (selectingEnd) "Chọn ngày kết thúc trên lịch" else "Chạm ngày bắt đầu, sau đó chọn ngày kết thúc", false, ProfileUi.TEAL))
        mountPanel(body, box)
    }

    private fun applyDateRange(start: String, end: String) {
        val count = TripDates.days(start, end)
        if (count !in 1..30) { toast("Chuyến đi phải từ 1 đến 30 ngày"); return }
        val apply = {
            startDate = start; endDate = end
            chosenStops.indices.forEach { i -> chosenStops[i] = chosenStops[i].copy(day = chosenStops[i].day.coerceAtMost(count - 1)) }
            activeDay = activeDay.coerceAtMost(count - 1)
            dirty = true; render()
        }
        if (chosenStops.any { it.day >= count }) {
            AlertDialog.Builder(this).setTitle("Rút ngắn chuyến đi?")
                .setMessage("Hoạt động ngoài khoảng ngày mới sẽ được chuyển về ngày cuối.")
                .setNegativeButton("Hủy", null).setPositiveButton("Đổi ngày") { _, _ -> apply() }.show()
        } else apply()
    }

    private fun peopleCounter(body: LinearLayout) {
        body.addView(ui.text("Bạn đi cùng bao nhiêu người?", 14f, true))
        ui.addGap(body, 10)
        val counterRow = ui.row().apply {
            background = ui.rounded(Color.WHITE, 16, BORDER)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        val minusBtn = ui.action("−") { if (people > 1) { val selection = TripCompanions.withCount(people - 1, travelType); people = selection.people; travelType = selection.type; dirty = true; render() } }.apply {
            textSize = 20f
        }
        counterRow.addView(minusBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(44)))
        counterRow.addView(ui.text("$people người", 18f, true, ProfileUi.INK).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val plusBtn = ui.action("+") { if (people < 20) { val selection = TripCompanions.withCount(people + 1, travelType); people = selection.people; travelType = selection.type; dirty = true; render() } }.apply {
            textSize = 20f
        }
        counterRow.addView(plusBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(44)))
        body.addView(counterRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) })
    }

    private fun validateDates(): Boolean {
        val d = TripDates.days(startDate, endDate)
        if (TripDates.parse(startDate) == null || TripDates.parse(endDate) == null || d !in 1..30) {
            toast("Chuyến đi phải từ 1 đến 30 ngày")
            return false
        }
        return true
    }

    private fun pickDate(isStart: Boolean) {
        val cal = TripDates.parse(if (isStart) startDate else endDate) ?: Calendar.getInstance()
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        DatePickerDialog(this, { _, y, m, d ->
            val picked = Calendar.getInstance().apply { clear(); set(y, m, d) }
            val value = TripDates.iso(picked)
            if (isStart && picked.before(today)) { toast("Ngày bắt đầu không thể ở quá khứ"); return@DatePickerDialog }
            val newStart = if (isStart) value else startDate
            val newEnd = when {
                isStart && endDate < value -> value
                !isStart -> value
                else -> endDate
            }
            val newDays = TripDates.days(newStart, newEnd)
            if (newDays !in 1..30) { toast("Chọn ngày kết thúc trong vòng 30 ngày kể từ ngày bắt đầu"); return@DatePickerDialog }

            val affected = chosenStops.count { it.day >= newDays }
            val apply = {
                startDate = newStart; endDate = newEnd
                chosenStops.indices.forEach { i ->
                    chosenStops[i] = chosenStops[i].copy(day = chosenStops[i].day.coerceIn(0, newDays - 1))
                }
                activeDay = activeDay.coerceIn(0, newDays - 1)
                dirty = true; render()
            }
            if (affected > 0) {
                AlertDialog.Builder(this).setTitle("Rút ngắn chuyến đi?")
                    .setMessage("$affected hoạt động ngoài khoảng $newDays ngày sẽ được dồn về ngày cuối.")
                    .setNegativeButton("Hủy", null)
                    .setPositiveButton("Đổi ngày") { _, _ -> apply() }
                    .show()
            } else {
                apply()
            }
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = (if (isStart) today else TripDates.parse(startDate) ?: today).timeInMillis
            if (!isStart) {
                TripDates.parse(TripDates.plus(startDate, 29))?.let { datePicker.maxDate = it.timeInMillis }
            }
        }.show()
    }
    // endregion

    // region Bước 2: Ngân sách & loại chuyến đi
    private fun budgetPage(body: LinearLayout) {
        sectionHead(body, "Ngân sách & số người")
        subNote(body, "Chọn ngân sách, số người và loại chuyến đi.")
        val budgetBox = panel()
        budgetBox.addView(small("Ngân sách dự kiến", true))
        ui.addGap(budgetBox, 10)
        val moneyLabel = ui.text(TripDates.money(budgetText.toLongOrNull() ?: budget), 22f, true, ProfileUi.TEAL)
        budgetBox.addView(moneyLabel)
        ui.addGap(budgetBox, 8)
        budgetBox.addView(interInput("Ngân sách (₫)", budgetText, true) {
            budgetText = it
            moneyLabel.text = TripDates.money(it.toLongOrNull() ?: 0)
            dirty = true
        })
        budgetBox.addView(SeekBar(this).apply {
            max = 19
            progress = (((budgetText.toLongOrNull() ?: budget) / 500_000) - 1).toInt().coerceIn(0, 19)
            progressTintList = android.content.res.ColorStateList.valueOf(ProfileUi.TEAL)
            thumbTintList = android.content.res.ColorStateList.valueOf(ProfileUi.TEAL)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, user: Boolean) {
                    if (user) { budget = (value + 1) * 500_000L; budgetText = budget.toString(); moneyLabel.text = TripDates.money(budget); dirty = true }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) { render() }
            })
        })
        val tiers = ui.row()
        listOf("Tiết kiệm" to 3_000_000L, "Thoải mái" to 5_000_000L, "Cao cấp" to 10_000_000L).forEach { (label, amount) ->
            tiers.addView(chip(label, budgetText.toLongOrNull() == amount) {
                budget = amount; budgetText = amount.toString(); dirty = true; render()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(5) })
        }
        budgetBox.addView(tiers)
        mountPanel(body, budgetBox)
        peopleCounter(body)
        ui.addGap(body, 12)
        body.addView(ui.text("Loại chuyến đi", 15f, true))
        ui.addGap(body, 10)
        val types = ui.row()
        listOf("Một mình" to R.drawable.ic_person, "Cặp đôi" to R.drawable.ic_heart, "Bạn bè" to R.drawable.explore_ic_users, "Gia đình" to R.drawable.ic_home).forEach { (type, icon) ->
            val card = panel().apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(4), ui.dp(12), ui.dp(4), ui.dp(12))
                background = ui.rounded(if (type == travelType) SELECTED_BG else Color.WHITE, 14, if (type == travelType) ProfileUi.TEAL else BORDER)
                setOnClickListener {
                    val selection = TripCompanions.withType(type, people)
                    people = selection.people
                    travelType = selection.type
                    dirty = true
                    render()
                }
            }
            card.addView(ui.icon(icon, 22))
            ui.addGap(card, 8)
            card.addView(small(type, true, ProfileUi.INK))
            types.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        }
        body.addView(types)
        ui.addGap(body, 10)
        body.addView(ui.row().apply {
            val selected = travelType == TripCompanions.GROUP
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(if (selected) SELECTED_BG else Color.WHITE, 14,
                if (selected) ProfileUi.TEAL else BORDER)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            isFocusable = true
            isSelected = selected
            contentDescription = "Đi theo nhóm"
            addView(FrameLayout(this@ManualTripActivity).apply {
                background = ui.rounded(if (selected) ProfileUi.TEAL else 0xFFF0F6F5.toInt(), 12)
                addView(ui.icon(R.drawable.explore_ic_users, 18, if (selected) Color.WHITE else ProfileUi.TEAL),
                    FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
            ui.addGap(this, 10)
            val groupCol = ui.column()
            groupCol.addView(ui.text("Đi theo nhóm", 14f, true, ProfileUi.INK))
            groupCol.addView(ui.text("Từ 2 người trở lên", 11f, false, ProfileUi.MUTED))
            addView(groupCol, LinearLayout.LayoutParams(0, -2, 1f))
            addView(FrameLayout(this@ManualTripActivity).apply {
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
                dirty = true
                render()
            }
        })
        ui.addGap(body, 8)
        body.addView(small("Tổng số người gồm cả bạn. Kiểu đồng hành tự cập nhật khi đổi số người."))
        ui.addGap(body, 16)
        summaryPanel(body)
    }

    private fun validateBudget(): Boolean {
        val v = budgetText.toLongOrNull()
        if (v == null || v <= 0) { toast("Nhập ngân sách lớn hơn 0 ₫"); return false }
        if (v > MAX_BUDGET) { toast("Ngân sách quá lớn"); return false }
        budget = v
        return true
    }
    // endregion

    // region Bước 3: Sở thích chuyến đi & nhịp độ
    private fun interestsPage(body: LinearLayout) {
        sectionHead(body, "Bạn thích trải nghiệm gì?")
        subNote(body, "Chọn những trải nghiệm bạn muốn ưu tiên trong chuyến đi.")
        compactSummary(body)
        val options = listOf("Ẩm thực" to R.drawable.ic_food, "Thiên nhiên" to R.drawable.ic_mountain,
            "Biển" to R.drawable.ic_beach, "Văn hóa" to R.drawable.ic_culture,
            "Mua sắm" to R.drawable.ic_trip, "Giải trí" to R.drawable.ic_star)
        options.chunked(2).forEach { pair ->
            val row = ui.row()
            pair.forEach { (label, icon) ->
                val selected = label in interests
                val tile = ui.row().apply {
                    background = ui.rounded(if (selected) SELECTED_BG else Color.WHITE, 14, if (selected) ProfileUi.TEAL else BORDER)
                    setPadding(ui.dp(12), ui.dp(16), ui.dp(8), ui.dp(16))
                    minimumHeight = ui.dp(64)
                    isSelected = selected
                    contentDescription = "$label, ${if (selected) "đã chọn" else "chưa chọn"}"
                    setOnClickListener { if (!interests.add(label)) interests.remove(label); dirty = true; render() }
                }
                tile.addView(ui.icon(icon, 22))
                tile.addView(small("  $label", selected, ProfileUi.INK), LinearLayout.LayoutParams(0, -2, 1f))
                if (selected) tile.addView(ui.icon(R.drawable.settings_ic_check, 14))
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            }
            body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(10) })
        }
        body.addView(ui.text(if (interests.isEmpty()) "Bạn có thể bỏ qua và khám phá mọi trải nghiệm." else "✓ Đã chọn ${interests.size} sở thích · ${interests.joinToString(" · ")}", 12f, color = ProfileUi.TEAL))
        ui.addGap(body, 12)
        body.addView(ui.text("Nhịp độ chuyến đi", 15f, true))
        ui.addGap(body, 10)
        val paces = ui.row()
        listOf("Thong thả", "Cân bằng", "Năng động").forEach { p ->
            paces.addView(chip(p, pace == p) { pace = p; dirty = true; render() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(5) })
        }
        body.addView(paces)
        ui.addGap(body, 8)
        body.addView(ui.text("Nhịp độ được lưu để bạn tham khảo khi chỉnh sửa; chưa thay đổi cách phân bổ địa điểm hay giờ gợi ý.", 12f, color = ProfileUi.MUTED))
    }
    // endregion

    // region Bước 4: Địa điểm dành cho bạn
    private fun stopsPage(body: LinearLayout) {
        sectionHead(body, getString(R.string.trip_manual_stops_title))
        val customDestination = selectedDestination.isCustomDestination
        val name = selectedDestination?.name.orEmpty()
        subNote(body, when {
            customDestination -> getString(R.string.trip_manual_stops_custom_help, name)
            catalogRegion -> getString(R.string.trip_manual_stops_region_help, name)
            else -> getString(R.string.trip_manual_stops_nationwide_help)
        })
        if (customDestination && viewModel.isFirebase) {
            subNote(body, getString(R.string.trip_manual_remote_save_help))
        }
        if (intent.hasExtra(EXTRA_MANUAL_HANDOFF)) {
            val dates = "${TripDates.label(startDate)} – ${TripDates.label(endDate)}"
            val details = "$people người · $travelType · ${TripDates.money(budget)}"
            subNote(body, "$dates · $details")
        }
        if (customDestination && !browsingCustomCatalog) {
            body.addView(chip("+ Thêm hoạt động tùy chỉnh") { openCustomActivityDialog(true) })
            ui.addGap(body, 8)
            selectedStopsPanel(body)
            body.addView(chip(getString(R.string.trip_manual_browse_catalog)) {
                browsingCustomCatalog = true
                render()
            })
            return
        }
        val holder = ui.column()
        placeList = holder
        val searchInput = interInput(getString(R.string.trip_manual_search_places), stopQuery) {
            stopQuery = it
            browseStops(debounce = true)
        }
        addPlaceSearchRow(body, searchInput)
        ui.addGap(body, 8)
        val actions = ui.row()
        actions.addView(chip(getString(R.string.trip_manual_filter_category, stopCategoryLabel(stopCategory)),
            selected = stopCategory.isNotEmpty(), action = ::showStopCategoryPicker),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(8) })
        actions.addView(chip(getString(R.string.trip_manual_add_custom_stop)) { openCustomActivityDialog(true) },
            LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(actions)
        ui.addGap(body, 8)
        selectedStopsPanel(body)
        ui.addGap(body, 4)
        body.addView(holder)
        browseStops()
        refillStops(holder)
    }

    private fun selectedStopsPanel(body: LinearLayout) {
        if (chosenStops.isEmpty()) return
        val label = if (selectedStopsExpanded) R.string.trip_manual_hide_selected_stops else R.string.trip_manual_selected_stops
        body.addView(chip(getString(label, chosenStops.size)) {
            selectedStopsExpanded = !selectedStopsExpanded
            render()
        })
        if (!selectedStopsExpanded) return
        val selection = panel()
        chosenStops.forEach { stop ->
            val row = ui.row()
            row.addView(ui.text(stop.title, 14f, true, ProfileUi.INK).apply {
                minimumHeight = ui.dp(48)
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                setOnClickListener { openStopDetail(stop) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(chip("×") { removePickerStop(stop) }.apply { contentDescription = "Xóa ${stop.title}" })
            selection.addView(row)
        }
        mountPanel(body, selection)
    }

    private fun stopCategoryLabel(code: String) = if (code.isBlank()) "Tất cả" else catalogCategoryLabel(code)

    private fun showStopCategoryPicker() {
        hideKeyboard()
        val codes = listOf("") + DiscoveryCategory.entries.map { it.code }
        AlertDialog.Builder(this)
            .setTitle(R.string.trip_manual_filter_title)
            .setSingleChoiceItems(codes.map(::stopCategoryLabel).toTypedArray(), codes.indexOf(stopCategory)) { dialog, index ->
                dialog.dismiss()
                stopCategory = codes[index]
                render()
            }
            .show()
    }

    private fun addPlaceSearchRow(body: LinearLayout, input: EditText) {
        configureSearch(input)
        val row = ui.row()
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(clearSearchButton(input), LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        body.addView(row)
    }

    private fun browseStops(debounce: Boolean = false) {
        viewModel.catalog.browseStops(selectedDestination, stopQuery, DiscoveryCategory.fromCode(stopCategory), debounce)
    }

    private fun pickerStatus(body: LinearLayout, message: String, loading: Boolean = false, retry: (() -> Unit)? = null) {
        if (loading) {
            body.addView(android.widget.ProgressBar(this), LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            ui.addGap(body, 8)
        }
        body.addView(ui.text(message, 14f, color = ProfileUi.MUTED).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        if (retry != null) {
            ui.addGap(body, 8)
            body.addView(chip("Thử lại", action = retry))
        }
    }

    private fun refillStops(body: LinearLayout) {
        body.removeAllViews()
        val state = viewModel.catalog.places.value ?: return
        if (state.places.isNotEmpty()) {
            body.addView(small("Đã tải ${state.places.size} địa điểm", color = ProfileUi.TEAL))
            ui.addGap(body, 10)
        }
        val seedPicker = stage == 0 && choosingSeed
        state.places.forEach { place -> body.addView(catalogStopCard(place, seedPicker)) }
        when (state.status) {
            DiscoveryCatalogSearch.Status.LOADING -> pickerStatus(body,
                if (state.places.isEmpty()) "Đang tải địa điểm…" else "Đang tải thêm địa điểm…", loading = true)
            DiscoveryCatalogSearch.Status.ERROR -> pickerStatus(body,
                if (state.places.isEmpty()) "Không thể tải địa điểm." else "Không thể tải thêm địa điểm.",
                retry = viewModel.catalog::retryStops)
            DiscoveryCatalogSearch.Status.READY -> {
                if (state.places.isEmpty()) {
                    pickerStatus(body, if (seedPicker) "Không tìm thấy địa điểm. Hãy thử từ khóa khác."
                        else "Không có địa điểm phù hợp. Hãy thử từ khóa khác hoặc chọn Tất cả.")
                }
                if (state.nextPage != null) body.addView(chip("Tải thêm địa điểm", action = viewModel.catalog::loadMoreStops))
            }
        }
    }

    private fun removePickerStop(stop: TripStop) {
        if (chosenStops.removeAll { it.id == stop.id }) {
            unscheduledIds.remove(stop.id)
            dirty = true
            render()
        }
    }

    private fun catalogStopCard(place: CatalogPlace, seedPicker: Boolean): View {
        val selected = if (seedPicker) null else chosenStops.selectedCatalogStop(place)
        val stop = selected ?: place.toTripStop()
        val stopSelected = selected != null
        return panel().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) }
            if (stopSelected) background = ui.rounded(SELECTED_BG, 16, ProfileUi.TEAL)
            if (!place.imageUrl.isNullOrBlank()) {
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    TripImages.load(this, place.imageUrl, R.drawable.bg_place_placeholder)
                }, LinearLayout.LayoutParams(-1, ui.dp(148)))
                ui.addGap(this, 8)
            }
            addView(ui.text(place.name, 17f, true, ProfileUi.INK))
            addView(small("${place.categoryName ?: catalogCategoryLabel(place.category)} · ${place.regionName}", color = ProfileUi.TEAL))
            if (place.description.isNotBlank()) {
                ui.addGap(this, 6)
                addView(ui.text(place.description, 13f, color = ProfileUi.MUTED).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }
            ui.addGap(this, 6)
            addView(WeatherUi.text(context, "").also { WeatherUi.bindBadge(it, place) }, LinearLayout.LayoutParams(-2, -2))
            ui.addGap(this, if (seedPicker) 8 else 12)
            if (seedPicker) {
                addView(chip("Chi tiết ↗") { openStopDetail(stop) }.apply {
                    contentDescription = getString(R.string.manual_stop_picker_view_details, place.name)
                })
                addView(chip(getString(R.string.trip_manual_seed_action)) { selectCatalogSeed(place.toTripSeed()) }.apply {
                    contentDescription = getString(R.string.trip_manual_seed_action_description, place.name)
                })
            } else {
                val stacked = resources.configuration.fontScale >= 1.3f
                val actions = if (stacked) ui.column() else ui.row()
                fun actionSize() = if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f)
                actions.addView(stopActionButton(
                    R.string.manual_stop_picker_details, R.drawable.ic_arrow_up_right,
                    getString(R.string.manual_stop_picker_view_details, place.name)
                ) { openStopDetail(stop) }, actionSize())
                ui.addGap(actions, 8)
                actions.addView(stopActionButton(
                    if (stopSelected) R.string.manual_stop_picker_selected else R.string.manual_stop_picker_add,
                    if (stopSelected) R.drawable.settings_ic_check else R.drawable.ic_plus,
                    getString(if (stopSelected) R.string.manual_stop_picker_unselect else R.string.manual_stop_picker_select, place.name),
                    primary = true, selected = stopSelected
                ) {
                    if (selected != null) removePickerStop(selected) else addDetailSelection(stop)
                }, actionSize())
                addView(actions)
            }
        }
    }

    private fun stopActionButton(label: Int, iconRes: Int, description: String,
                                 primary: Boolean = false, selected: Boolean = false, action: () -> Unit) =
        MaterialButton(this).apply {
            val filled = primary && !selected
            val ink = if (filled) Color.WHITE else ProfileUi.TEAL
            setText(label)
            textSize = 14f
            typeface = ResourcesCompat.getFont(context, R.font.inter_semibold)
            isAllCaps = false
            setSingleLine(false)
            ellipsize = null
            setTextColor(ink)
            setIconResource(iconRes)
            iconTint = ColorStateList.valueOf(ink)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconSize = ui.dp(18)
            iconPadding = ui.dp(6)
            insetTop = 0
            insetBottom = 0
            minWidth = ui.dp(48)
            minHeight = ui.dp(48)
            setPaddingRelative(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            cornerRadius = ui.dp(12)
            strokeWidth = ui.dp(1)
            strokeColor = ColorStateList.valueOf(if (primary) ProfileUi.TEAL else ProfileUi.BORDER)
            backgroundTintList = ColorStateList.valueOf(when {
                filled -> ProfileUi.TEAL
                selected -> ProfileUi.MINT
                else -> Color.WHITE
            })
            rippleColor = context.getColorStateList(if (filled) R.color.ripple_dark else R.color.ripple_light)
            isSelected = selected
            contentDescription = description
            isFocusable = true
            setOnClickListener { action() }
        }

    /**
     * Phân bổ đều các điểm dừng đã chọn vào mọi ngày của chuyến đi,
     * với giờ tham quan hợp lý (ví dụ 08:30, 11:30, 15:00, 18:30).
     */
    private fun autoDistributeStops() {
        val scheduled = chosenStops.scheduleNewStops(unscheduledIds, dayCount())
        chosenStops.clear()
        chosenStops.addAll(scheduled)
        unscheduledIds.clear()
    }
    // endregion

    // region Bước 5: Lịch trình của bạn
    private fun itineraryPage(body: LinearLayout) {
        val destName = selectedDestination?.name ?: "mới"
        val displayTripName = if (tripName.isNotBlank()) tripName else "Chuyến đi $destName"

        // Ảnh điểm đến với lớp chuyển màu giúp chữ dễ đọc và tiêu đề có thể chỉnh sửa.
        body.setPadding(0, 0, 0, ui.dp(24))
        val hero = FrameLayout(this)
        hero.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            TripImages.loadCover(this, currentTrip(displayTripName), 900)
        }, FrameLayout.LayoutParams(-1, -1))
        hero.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#080D2F35"), Color.parseColor("#EE0D2F35")))
        }, FrameLayout.LayoutParams(-1, -1))
        val heroCard = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(14), ui.dp(20), ui.dp(16))
        }

        // Hàng trên cùng của vùng nổi bật: nút đổi ảnh bìa và nút chỉnh sửa ở bên phải
        val heroTop = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        heroTop.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val coverBtn = ui.text(if (viewModel.isBusy) "Đang tải..." else "Đổi ảnh bìa", 12f, true, Color.WHITE).apply {
            background = ui.rounded(Color.parseColor("#4D000000"), 16)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            isFocusable = true
            isEnabled = !viewModel.isBusy
            setOnClickListener { pickImage(null) }
        }
        heroTop.addView(coverBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(8) })
        val editPencil = FrameLayout(this).apply {
            background = ui.rounded(Color.parseColor("#33FFFFFF"), 16)
            val icon = ui.icon(R.drawable.settings_ic_edit, 16, Color.WHITE)
            addView(icon, FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
            isFocusable = true
            setOnClickListener { openRenameDialog() }
        }
        heroTop.addView(editPencil, LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)))
        heroCard.addView(heroTop)
        heroCard.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        // Tiêu đề và khoảng ngày
        heroCard.addView(ui.text(displayTripName, 22f, true, Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(heroCard, 4)
        heroCard.addView(ui.text(
            "${TripDates.label(startDate)} – ${TripDates.label(endDate)}  ·  ${dayCount()} ngày ${dayCount() - 1} đêm",
            13f, false, Color.parseColor("#D0E2E0")
        ).apply { layoutParams = LinearLayout.LayoutParams(-1, -2) })
        ui.addGap(heroCard, 14)

        // 3 nhãn dạng viên thuốc bán trong suốt trong vùng nổi bật
        val chipsRow = ui.row().apply { layoutParams = LinearLayout.LayoutParams(-2, -2) }
        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsRow)
        }
        fun addHeroChip(iconRes: Int, textVal: String) {
            val chip = ui.row().apply {
                background = ui.rounded(Color.parseColor("#26FFFFFF"), 12)
                setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
            }
            chip.addView(ui.icon(iconRes, 14, Color.WHITE))
            chip.addView(ui.text(" $textVal", 12f, false, Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
            chipsRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(8) })
        }
        addHeroChip(R.drawable.ic_person, "$people người")
        addHeroChip(R.drawable.ic_wallet, TripDates.money(budget))
        addHeroChip(R.drawable.ic_map_pin, "${chosenStops.size} địa điểm")
        heroCard.addView(chipsScroll, LinearLayout.LayoutParams(-1, -2))

        hero.addView(heroCard, FrameLayout.LayoutParams(-1, -1))
        body.addView(hero, LinearLayout.LayoutParams(-1, ui.dp(218)))
        val content = ui.column().apply { setPadding(ui.dp(20), ui.dp(14), ui.dp(20), 0) }
        body.addView(content)
        itineraryContent(content)
    }

    private fun itineraryContent(body: LinearLayout) {
        if (intent.hasExtra(EXTRA_DRAFT)) {
            val preview = panel().apply { background = ui.rounded(SELECTED_BG, 16) }
            preview.addView(ui.text(PlannerDraftPresentation.heading(intent), 15f, true, ProfileUi.TEAL))
            ui.addGap(preview, 6)
            preview.addView(ui.text(PlannerDraftPresentation.description(intent), 12f, color = ProfileUi.MUTED))
            ui.addGap(preview, 10)
            preview.addView(chip("Điều chỉnh yêu cầu") { confirmLeave() })
            body.addView(preview)
            ui.addGap(body, 16)
        }

        // 2. Các thẻ ngày có thể cuộn ngang
        val tabRow = ui.row()
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        }
        var activeTabRef: View? = null
        val totalDays = dayCount()
        repeat(totalDays) { d ->
            val isActive = d == activeDay
            val tab = ui.text("Ngày ${d + 1}", 14f, true, if (isActive) Color.WHITE else ProfileUi.TEAL).apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(10))
                background = ui.rounded(if (isActive) ProfileUi.TEAL else Color.WHITE, 12, if (isActive) null else BORDER)
                isFocusable = true
                setOnClickListener { activeDay = d; render() }
            }
            tabRow.addView(tab, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(8) })
            if (isActive) activeTabRef = tab
        }
        body.addView(tabScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(16) })
        tabScroll.post { activeTabRef?.let { tabScroll.scrollTo((it.left - ui.dp(16)).coerceAtLeast(0), 0) } }

        // 3. Tiêu đề ngày đang chọn (ví dụ "Ngày 1 - Thứ Năm", "08/10/2026", nhãn "3 điểm đến")
        val currentDayDate = TripDates.plus(startDate, activeDay)
        val dayStops = chosenStops.filter { it.day == activeDay }.sortedBy { it.time }

        val dayHeaderRow = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) }
        }
        val dayTitleCol = ui.column()
        dayTitleCol.addView(ui.text("Ngày ${activeDay + 1} - ${getDayOfWeekLabel(currentDayDate)}", 18f, true, ProfileUi.INK))
        ui.addGap(dayTitleCol, 2)
        dayTitleCol.addView(ui.text(formatDayDate(currentDayDate), 13f, false, ProfileUi.MUTED))
        dayHeaderRow.addView(dayTitleCol, LinearLayout.LayoutParams(0, -2, 1f))

        val dayBadge = ui.row().apply {
            background = ui.rounded(SELECTED_BG, 10, ProfileUi.TEAL)
            setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
        }
        dayBadge.addView(ui.text("${dayStops.size} địa điểm", 12f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        dayHeaderRow.addView(dayBadge, LinearLayout.LayoutParams(-2, -2))
        body.addView(dayHeaderRow)
        body.addView(WeatherPanelView(this).apply {
            id = R.id.weather_day_card
            configure(WeatherLocations.forTripDay(this@ManualTripActivity, currentTrip(tripName), activeDay), currentDayDate)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(16) })

        // 4. Các điểm dừng của ngày đang chọn
        if (dayStops.isNotEmpty()) {
            dayStops.forEach { stop ->
                val timelineRow = ui.row().apply { gravity = Gravity.TOP }
                val rail = ui.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                rail.addView(small(stop.time, true, ProfileUi.TEAL))
                ui.addGap(rail, 6)
                rail.addView(View(this).apply { background = ui.rounded(ProfileUi.TEAL, 4) }, LinearLayout.LayoutParams(ui.dp(7), ui.dp(7)))
                rail.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(ui.dp(2), ui.dp(83)))
                timelineRow.addView(rail, LinearLayout.LayoutParams(ui.dp(48), -2))
                val card = ui.row().apply {
                    background = ui.rounded(Color.WHITE, 14, Color.parseColor("#E2EBE9"))
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                    isFocusable = true
                    contentDescription = "${stop.time}, ${stop.title}. Nhấn để xem chi tiết"
                    setOnClickListener { openStopDetail(stop) }
                }

                val hasPhoto = !stop.imageUrl.isNullOrBlank()
                if (hasPhoto) {
                    val imgView = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = ui.rounded(Color.TRANSPARENT, 10)
                        clipToOutline = true
                        isFocusable = true
                        contentDescription = stop.title
                        TripImages.loadStop(this, stop, size = 240)
                        setOnClickListener { openStopDetail(stop) }
                    }
                    card.addView(imgView, LinearLayout.LayoutParams(ui.dp(70), ui.dp(86)))
                }

                val info = ui.column().apply {
                    setPadding(ui.dp(12), 0, ui.dp(6), 0)
                    isFocusable = true
                    setOnClickListener { openStopDetail(stop) }
                }
                info.addView(ui.text(stop.title, 14f, true, ProfileUi.INK).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                })
                ui.addGap(info, 3)
                info.addView(ui.text(stop.category, 11f, color = ProfileUi.TEAL).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                })
                ui.addGap(info, 6)
                info.addView(ui.text("Chi phí dự kiến:", 10f, color = ProfileUi.MUTED))
                info.addView(ui.text(stop.plannedCostLabel(), 12f, true))
                card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                val actions = ui.column()
                actions.addView(FrameLayout(this).apply {
                    contentDescription = "Chỉnh sửa ${stop.title}"
                    isFocusable = true
                    addView(ui.icon(R.drawable.settings_ic_edit, 20),
                        FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
                    setOnClickListener { editStop(stop) }
                }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
                actions.addView(small("×", true, CORAL).apply {
                    textSize = 22f
                    gravity = Gravity.CENTER
                    isFocusable = true
                    contentDescription = "Xóa ${stop.title}"
                    setOnClickListener { confirmRemoveStop(stop) }
                }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
                card.addView(actions, LinearLayout.LayoutParams(ui.dp(48), -2))
                timelineRow.addView(card, LinearLayout.LayoutParams(0, -2, 1f))
                body.addView(timelineRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(10) })
            }
        }

        // 5. Thẻ "Một ngày theo cách của bạn" (như trong Hình 1)
        val freeDayCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, Color.parseColor("#E2EBE9"))
            setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
        }
        freeDayCard.addView(ui.text("Một ngày theo cách của bạn", 16f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(freeDayCard, 4)
        freeDayCard.addView(ui.text("Dành thời gian khám phá tự do hoặc bổ sung trải nghiệm bạn yêu thích.", 13f, color = ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(freeDayCard, 14)
        val addActBtn = chip("+ Thêm hoạt động tùy chỉnh") {
            openCustomActivityDialog(reset = true)
        }
        freeDayCard.addView(addActBtn)
        if (dayStops.isEmpty()) body.addView(freeDayCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(12) })

        // 6. Nút viền nét đứt: + Thêm địa điểm
        val dashedBtn = ui.row().apply {
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = ui.dp(14).toFloat()
                setStroke(ui.dp(1), ProfileUi.TEAL, ui.dp(6).toFloat(), ui.dp(4).toFloat())
            }
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            gravity = Gravity.CENTER
            isFocusable = true
            setOnClickListener {
                editingStops = true
                stage = 4
                render()
            }
        }
        dashedBtn.addView(ui.text("+ Thêm địa điểm", 14f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        body.addView(dashedBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(16) })

        // 7. Thẻ ước tính chi phí: Chi phí dự kiến toàn chuyến
        val totalCost = chosenStops.plannedCostTotal()
        val costCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 16, Color.parseColor("#E2EBE9"))
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        }
        costCard.addView(ui.text("Chi phí dự kiến toàn chuyến", 14f, true))
        ui.addGap(costCard, 8)
        if (totalCost == null) {
            costCard.addView(ui.text(UNKNOWN_PLANNED_COST, 16f, true, ProfileUi.MUTED))
            ui.addGap(costCard, 4)
            costCard.addView(ui.text("Một số hoạt động chưa có giá dự kiến.", 11f, color = ProfileUi.MUTED))
        } else {
            costCard.addView(moneyText(totalCost, 26, ProfileUi.TEAL))
            ui.addGap(costCard, 4)
            costCard.addView(ui.text("Tổng chi phí các hoạt động đã chọn", 11f, color = ProfileUi.MUTED))
        }
        ui.addGap(costCard, 16)
        costCard.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
        ui.addGap(costCard, 14)

        // Số tiền hiển thị đủ chiều rộng để vẫn dễ đọc với ngân sách lớn và thiết bị màn hình hẹp.
        costCard.addView(ui.text("Ngân sách chuyến đi", 12f, color = ProfileUi.MUTED))
        ui.addGap(costCard, 4)
        costCard.addView(moneyText(budget, 17, ProfileUi.INK))
        ui.addGap(costCard, 12)
        if (totalCost != null) {
            val remaining = budget - totalCost
            val balanceColor = if (remaining >= 0) ProfileUi.TEAL else CORAL
            val balance = ui.column().apply {
                background = ui.rounded(if (remaining >= 0) SELECTED_BG else Color.parseColor("#FFF1EC"), 12)
                setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            }
            balance.addView(ui.text(if (remaining >= 0) "Ngân sách còn lại" else "Vượt ngân sách", 12f, color = balanceColor))
            ui.addGap(balance, 4)
            balance.addView(moneyText(kotlin.math.abs(remaining), 19, balanceColor))
            costCard.addView(balance)
        }
        body.addView(costCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(14) })

        val selection = panel()
        val selectionHeader = ui.row()
        selectionHeader.addView(ui.icon(R.drawable.ic_map_pin, 18))
        selectionHeader.addView(ui.text("  ${chosenStops.size} địa điểm trong chuyến đi", 14f, true), LinearLayout.LayoutParams(0, -2, 1f))
        selection.addView(selectionHeader)
        ui.addGap(selection, 6)
        selection.addView(ui.text("Được sắp xếp trong ${dayCount()} ngày · Chạm địa điểm để xem ngày tương ứng", 11f, color = ProfileUi.MUTED))
        ui.addGap(selection, 12)
        val preview = ui.row()
        chosenStops.take(4).forEach { stop ->
            preview.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(SELECTED_BG, 10); clipToOutline = true
                contentDescription = stop.title
                TripImages.loadStop(this, stop, R.drawable.ic_map_pin, 200)
                setOnClickListener { activeDay = stop.day; render() }
            }, LinearLayout.LayoutParams(0, ui.dp(54), 1f).apply { rightMargin = ui.dp(6) })
        }
        selection.addView(preview)
        val details = ui.column().apply { visibility = View.GONE }
        chosenStops.sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time }).forEach { stop ->
            val item = ui.row().apply {
                setPadding(0, ui.dp(10), 0, ui.dp(10))
                setOnClickListener { activeDay = stop.day; render() }
            }
            item.addView(ui.text(stop.title, 12f, true).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(small("Ngày ${stop.day + 1}  ›", true, ProfileUi.TEAL).apply { setPadding(ui.dp(10), 0, 0, 0) })
            details.addView(item)
        }
        selection.addView(details)
        if (chosenStops.isNotEmpty()) {
            ui.addGap(selection, 10)
            selection.addView(ui.text("Xem tất cả ${chosenStops.size} địa điểm  ⌄", 12f, true, ProfileUi.TEAL).apply {
                minimumHeight = ui.dp(44)
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                setOnClickListener {
                    val expand = details.visibility != View.VISIBLE
                    details.visibility = if (expand) View.VISIBLE else View.GONE
                    text = if (expand) "Thu gọn danh sách  ⌃" else "Xem tất cả ${chosenStops.size} địa điểm  ⌄"
                }
            })
        }
        mountPanel(body, selection)
        body.addView(chip("+ Thêm hoạt động tùy chỉnh") { openCustomActivityDialog(true) })
    }

    private fun moneyText(amount: Long, size: Int, color: Int) = ui.text(TripDates.money(amount), size.toFloat(), true, color).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        setSingleLine(true)
        setHorizontallyScrolling(false)
        ellipsize = null
        // Dùng toàn bộ hàng và tự điều chỉnh cỡ chữ thay vì xuống dòng hoặc cắt bớt số tiền.
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            this, 12, size, 1, android.util.TypedValue.COMPLEX_UNIT_SP
        )
    }

    private fun confirmRemoveStop(stop: TripStop) {
        AlertDialog.Builder(this).setTitle("Xóa hoạt động?").setMessage(stop.title)
            .setNegativeButton("Hủy", null).setPositiveButton("Xóa") { _, _ ->
                chosenStops.removeAll { it.id == stop.id }; unscheduledIds.remove(stop.id); dirty = true; render()
            }.show()
    }

    private fun getDayOfWeekLabel(isoDate: String): String {
        val cal = TripDates.parse(isoDate) ?: return "Thứ Năm"
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Thứ Hai"
            Calendar.TUESDAY -> "Thứ Ba"
            Calendar.WEDNESDAY -> "Thứ Tư"
            Calendar.THURSDAY -> "Thứ Năm"
            Calendar.FRIDAY -> "Thứ Sáu"
            Calendar.SATURDAY -> "Thứ Bảy"
            Calendar.SUNDAY -> "Chủ Nhật"
            else -> "Thứ Năm"
        }
    }

    private fun formatDayDate(isoDate: String): String {
        val parts = isoDate.split("-")
        if (parts.size == 3) {
            return "${parts[2]}/${parts[1]}/${parts[0]}"
        }
        return isoDate
    }

    private fun openRenameDialog() {
        val input = EditText(this).apply {
            hint = "Tên chuyến đi"
            setText(tripName.ifBlank { "Chuyến đi ${selectedDestination?.name ?: "mới"}" })
            setSingleLine()
            setTextColor(ProfileUi.INK)
            textSize = 14f
            background = ui.rounded(ProfileUi.PALE, 12, ProfileUi.BORDER)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        }
        val inputContainer = FrameLayout(this).apply {
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(4))
            addView(input, FrameLayout.LayoutParams(-1, -2))
        }
        AlertDialog.Builder(this)
            .setTitle("Đổi tên chuyến đi")
            .setView(inputContainer)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu") { _, _ ->
                tripName = input.text.toString().trim()
                dirty = true
                render()
            }.show()
    }

    private fun pickImage(stopId: String?) {
        if (!viewModel.isFirebase) {
            toast("Vui lòng đăng nhập bằng tài khoản để tải ảnh lên.")
            return
        }
        if (viewModel.isBusy) {
            toast("Đang xử lý yêu cầu khác, vui lòng đợi.")
            return
        }
        pendingUploadStopId = stopId
        imagePickerLauncher.launch("image/*")
    }

    private fun showTripOptions() {
        AlertDialog.Builder(this)
            .setItems(arrayOf("Đổi tên chuyến đi", "Đổi ảnh bìa", "Chỉnh sửa thông tin", "Chọn thêm địa điểm", "Xóa chuyến đi")) { _, which ->
                when (which) {
                    0 -> openRenameDialog()
                    1 -> pickImage(null)
                    2 -> { editingInfo = true; stage = if (seededCatalogEntry) 1 else 0; render() }
                    3 -> { editingStops = true; stage = 4; render() }
                    4 -> confirmDelete()
                }
            }.show()
    }

    private fun editStop(stop: TripStop) {
        AlertDialog.Builder(this).setTitle(stop.title)
            .setItems(arrayOf(
                "Đổi giờ (${stop.time})",
                "Chuyển sang ngày khác (hiện: Ngày ${stop.day + 1})",
                "Đổi ảnh địa điểm",
                "Xóa hoạt động"
            )) { _, which ->
                when (which) {
                    0 -> {
                        val parts = stop.time.split(":")
                        TimePickerDialog(this, { _, h, m ->
                            updateStop(stop) { it.copy(time = String.format(Locale.ROOT, "%02d:%02d", h, m)) }
                        }, (parts.firstOrNull()?.toIntOrNull() ?: 9).coerceIn(0, 23),
                            (parts.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 59), true).show()
                    }
                    1 -> AlertDialog.Builder(this).setTitle("Chuyển hoạt động sang ngày")
                        .setItems(Array(dayCount()) { "Ngày ${it + 1}" }) { _, day ->
                            activeDay = day
                            updateStop(stop) { it.copy(day = day) }
                        }.setNegativeButton("Hủy", null).show()
                    2 -> pickImage(stop.id)
                    3 -> AlertDialog.Builder(this).setTitle("Xóa hoạt động?").setMessage(stop.title)
                        .setNegativeButton("Hủy", null)
                        .setPositiveButton("Xóa") { _, _ -> chosenStops.removeAll { it.id == stop.id }; unscheduledIds.remove(stop.id); dirty = true; render() }
                        .show()
                }
            }.setNegativeButton("Đóng", null).show()
    }

    private fun updateStop(old: TripStop, transform: (TripStop) -> TripStop) {
        val idx = chosenStops.indexOfFirst { it.id == old.id }
        if (idx >= 0) chosenStops[idx] = transform(chosenStops[idx])
        dirty = true; render()
    }

    private fun openCustomActivityDialog(reset: Boolean) {
        if (reset) {
            customTitle = ""; customCategory = ""; customCost = ""
            customTime = "09:00"; customDay = activeDay
        }
        customOpen = true

        val box = ui.column().apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(8)) }
        val titleEt = interInput("Tên hoạt động *", customTitle) { customTitle = it }
        val catEt = interInput("Danh mục (không bắt buộc)", customCategory) { customCategory = it }
        val costEt = interInput("Chi phí (₫) *", customCost, true) { customCost = it }

        val timeLbl = arrayOf(customTime)
        val timeBtn = ui.action("Giờ: ${timeLbl[0]}") {}
        timeBtn.setOnClickListener {
            val parts = timeLbl[0].split(":")
            TimePickerDialog(this, { _, h, m ->
                timeLbl[0] = String.format(Locale.ROOT, "%02d:%02d", h, m)
                customTime = timeLbl[0]
                timeBtn.text = "Giờ: ${timeLbl[0]}"
            }, (parts.firstOrNull()?.toIntOrNull() ?: 9).coerceIn(0, 23),
                (parts.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 59), true).show()
        }

        val dayLbl = arrayOf(customDay)
        val dayBtn = ui.action("Ngày ${dayLbl[0] + 1}") {}
        dayBtn.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Chọn ngày")
                .setItems(Array(dayCount()) { "Ngày ${it + 1}" }) { _, sel ->
                    dayLbl[0] = sel
                    customDay = sel
                    dayBtn.text = "Ngày ${sel + 1}"
                }.show()
        }

        box.addView(titleEt)
        box.addView(catEt)
        box.addView(costEt)
        ui.addGap(box, 8)
        box.addView(timeBtn)
        ui.addGap(box, 8)
        box.addView(dayBtn)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Thêm hoạt động")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Thêm", null)
            .create()

        dialog.setOnDismissListener { customOpen = false }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val amount = customCost.toLongOrNull()
                when {
                    customTitle.trim().isEmpty() -> { titleEt.error = "Nhập tên hoạt động"; titleEt.requestFocus() }
                    customTitle.trim().length > 120 -> { titleEt.error = "Tối đa 120 ký tự"; titleEt.requestFocus() }
                    amount == null || amount < 0 || amount > MAX_BUDGET -> {
                        costEt.error = "Nhập chi phí hợp lệ (0 – ${TripDates.money(MAX_BUDGET)})"
                        costEt.requestFocus()
                    }
                    else -> {
                        val safeDay = customDay.coerceIn(0, dayCount() - 1)
                        chosenStops.add(
                            TripStop(
                                title = customTitle.trim(),
                                category = customCategory.trim().ifBlank { "Khác" },
                                image = 0,
                                cost = amount,
                                day = safeDay,
                                time = customTime
                            ).withLocalPlaceIdentity()
                        )
                        activeDay = safeDay
                        dirty = true
                        dialog.dismiss()
                        render()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun saveTrip() {
        if (!checkEditorScope()) return
        if (!validateDates() || !validateBudget()) return
        if (viewModel.isBusy) { toast("Đang xử lý yêu cầu, vui lòng đợi."); return }
        val name = tripName.trim().ifBlank { "Chuyến đi ${selectedDestination?.name ?: "mới"}" }
        val trip = currentTrip(name)
        val error = trip.catalogTripIdError() ?: viewModel.validationError(trip)
        if (error != null) { toast(error); return }
        val isNew = savedTripId == null
        if (!isNew && viewModel.isFirebase && baseTrip?.id != trip.id) {
            toast("Thiếu bản gốc của chuyến đi. Vui lòng tải lại.")
            return
        }
        viewModel.save(trip, isNew = isNew, base = baseTrip)
        render()
    }

    private fun confirmDelete() {
        if (!checkEditorScope()) return
        val id = savedTripId ?: return
        if (viewModel.isBusy) { toast("Đang xử lý yêu cầu, vui lòng đợi."); return }
        AlertDialog.Builder(this).setTitle("Xóa chuyến đi?")
            .setMessage("Chuyến đi và toàn bộ lịch trình sẽ bị xóa.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ ->
                viewModel.delete(id)
                render()
            }.show()
    }
    // endregion

    // region Bước 6: Chuyến đi đã sẵn sàng!
    private fun successPage(body: LinearLayout) {
        ui.addGap(body, 20)

        // Hình minh họa dấu tích chúc mừng
        val celebrationBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, ui.dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }
        val checkCircle = FrameLayout(this).apply {
            background = ui.rounded(ProfileUi.TEAL, 28)
            val icon = ui.icon(R.drawable.settings_ic_check, 28, Color.WHITE)
            addView(icon, FrameLayout.LayoutParams(ui.dp(28), ui.dp(28), Gravity.CENTER))
        }
        celebrationBox.addView(checkCircle, FrameLayout.LayoutParams(ui.dp(56), ui.dp(56), Gravity.CENTER))
        body.addView(celebrationBox)

        ui.addGap(body, 14)
        body.addView(ui.text("Chuyến đi đã sẵn sàng!", 24f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(4) }
        })
        body.addView(ui.text("Kế hoạch của bạn đã được lưu thành công.", 14f, color = ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        ui.addGap(body, 20)

        // Thẻ tổng kết chuyến đi nổi bật
        val summaryCard = ui.column().apply {
            background = ui.rounded(Color.WHITE, 18, Color.parseColor("#E2EBE9"))
            elevation = ui.dp(4).toFloat()
        }

        // Ảnh nổi bật bo tròn góc trên
        val heroHeader = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, ui.dp(140))
        }
        val heroIv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    ui.dp(18).toFloat(), ui.dp(18).toFloat(),
                    ui.dp(18).toFloat(), ui.dp(18).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
            clipToOutline = true
            TripImages.loadCover(this, currentTrip(tripName), 900)
        }
        heroHeader.addView(heroIv, FrameLayout.LayoutParams(-1, -1))

        // Lớp chuyển màu tối phủ lên ảnh nổi bật
        val heroGradient = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#40000000"), Color.parseColor("#B30A242B"))
            ).apply {
                cornerRadii = floatArrayOf(
                    ui.dp(18).toFloat(), ui.dp(18).toFloat(),
                    ui.dp(18).toFloat(), ui.dp(18).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
        }
        heroHeader.addView(heroGradient, FrameLayout.LayoutParams(-1, -1))

        // Nội dung trên ảnh: nhãn ở góc trên trái, tiêu đề và ngày ở phía dưới
        val heroContent = ui.column().apply {
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        }
        val topBadge = ui.row().apply {
            background = ui.rounded(Color.WHITE, 10)
            setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
        }
        topBadge.addView(ui.icon(R.drawable.ic_map_pin, 12, ProfileUi.TEAL))
        val destUpper = selectedDestination?.name.orEmpty().ifBlank { "Chưa chọn điểm đến" }.uppercase(Locale.ROOT)
        topBadge.addView(ui.text(" $destUpper - ${chosenStops.size} ĐỊA ĐIỂM", 10f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        heroContent.addView(topBadge, LinearLayout.LayoutParams(-2, -2))
        heroContent.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        heroContent.addView(ui.text(tripName.ifBlank { "Chuyến đi ${selectedDestination?.name ?: "mới"}" }, 20f, true, Color.WHITE))
        ui.addGap(heroContent, 2)
        heroContent.addView(ui.text("${formatDayDate(startDate)} – ${formatDayDate(endDate)}", 13f, false, Color.parseColor("#E0F2F1")))
        heroHeader.addView(heroContent, FrameLayout.LayoutParams(-1, -1))
        summaryCard.addView(heroHeader)

        // Phần thân thẻ: 3 nhãn dạng viên thuốc
        val cardBody = ui.column().apply {
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(16))
        }
        val pillsRow = ui.row().apply { layoutParams = LinearLayout.LayoutParams(-2, -2) }
        val pillsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(pillsRow)
        }
        fun addBodyPill(iconRes: Int, textVal: String) {
            val pill = ui.row().apply {
                background = ui.rounded(SELECTED_BG, 10)
                setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
            }
            pill.addView(ui.icon(iconRes, 13, ProfileUi.TEAL))
            pill.addView(ui.text(" $textVal", 12f, true, ProfileUi.TEAL).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
            pillsRow.addView(pill, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
        }
        val days = dayCount()
        addBodyPill(R.drawable.ic_calendar, "$days ngày ${days - 1} đêm")
        addBodyPill(R.drawable.ic_person, "$people người")
        addBodyPill(R.drawable.ic_map_pin, "${chosenStops.size} địa điểm")
        cardBody.addView(pillsScroll, LinearLayout.LayoutParams(-1, -2))
        ui.addGap(cardBody, 12)

        // Đặt số tiền bên dưới nhãn để hai phần không tranh chỗ theo chiều ngang.
        val budgetBanner = ui.column().apply {
            background = ui.rounded(SELECTED_BG, 12)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
        }
        val budgetLabel = ui.row()
        budgetLabel.addView(ui.icon(R.drawable.ic_wallet, 16, ProfileUi.TEAL))
        budgetLabel.addView(ui.text("  Ngân sách", 13f, false, ProfileUi.INK),
            LinearLayout.LayoutParams(0, -2, 1f))
        budgetBanner.addView(budgetLabel)
        ui.addGap(budgetBanner, 6)
        budgetBanner.addView(moneyText(budget, 17, ProfileUi.TEAL))
        cardBody.addView(budgetBanner)
        ui.addGap(cardBody, 16)

        // Dòng thời gian lịch trình tóm tắt: "Lịch trình xem nhanh"
        val itTop = ui.row()
        itTop.addView(ui.text("Lịch trình xem nhanh", 15f, true, ProfileUi.INK).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val dayCountBadge = ui.row().apply {
            background = ui.rounded(Color.parseColor("#FFF2EE"), 10)
            setPadding(ui.dp(8), ui.dp(3), ui.dp(8), ui.dp(3))
        }
        dayCountBadge.addView(ui.text("$days ngày", 11f, true, CORAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        itTop.addView(dayCountBadge, LinearLayout.LayoutParams(-2, -2))
        cardBody.addView(itTop)
        ui.addGap(cardBody, 10)

        // Các mục trên dòng thời gian
        repeat(days) { d ->
            val stopsOnDay = chosenStops.count { it.day == d }
            val itemRow = ui.row().apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(8) }
            }
            // Dấu chấm chỉ báo
            val dot = FrameLayout(this).apply {
                background = ui.rounded(Color.WHITE, 7, ProfileUi.TEAL)
                val innerDot = View(this@ManualTripActivity).apply { background = ui.rounded(ProfileUi.TEAL, 3) }
                addView(innerDot, FrameLayout.LayoutParams(ui.dp(6), ui.dp(6), Gravity.CENTER))
            }
            itemRow.addView(dot, LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)))
            itemRow.addView(ui.text("  Ngày ${d + 1}", 14f, true, ProfileUi.INK).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })

            val statusText = when {
                stopsOnDay > 0 -> "$stopsOnDay hoạt động"
                d == days - 1 -> "Ngày trở về"
                else -> "Khám phá tự do"
            }
            val statusBadge = ui.row().apply {
                background = ui.rounded(Color.parseColor("#F2F8F7"), 8)
                setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
            }
            statusBadge.addView(ui.text(statusText, 11f, false, ProfileUi.MUTED).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
            itemRow.addView(statusBadge, LinearLayout.LayoutParams(-2, -2))
            cardBody.addView(itemRow)
        }

        summaryCard.addView(cardBody)
        body.addView(summaryCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(20) })

        // Ghi chú hỗ trợ: "Bạn có thể chỉnh sửa lịch trình bất kỳ lúc nào."
        val helperRow = ui.row().apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(16) }
        }
        helperRow.addView(ui.icon(R.drawable.settings_ic_edit, 14, ProfileUi.MUTED))
        helperRow.addView(ui.text(" Bạn có thể chỉnh sửa lịch trình bất kỳ lúc nào.", 13f, false, ProfileUi.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        body.addView(helperRow)

        // Các nút hành động:
        // 1. Nút chính: Xem chuyến đi →
        val primaryBtn = ui.action("Xem chuyến đi  →") {
            openTrips()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, ui.dp(52)).apply { bottomMargin = ui.dp(10) }
        }
        body.addView(primaryBtn)

        // 2. Nút phụ: Chia sẻ chuyến đi
        val shareBtn = ui.row().apply {
            background = ui.rounded(Color.WHITE, 14, ProfileUi.TEAL)
            minimumHeight = ui.dp(52)
            gravity = Gravity.CENTER
            isFocusable = true
            setOnClickListener {
                val text = "$tripName – ${selectedDestination?.name.orEmpty()}\n${TripDates.label(startDate)} – ${TripDates.label(endDate)}\n" +
                        chosenStops.sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time })
                            .joinToString("\n") { "Ngày ${it.day + 1}, ${it.time}: ${it.title}" }
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Chia sẻ chuyến đi"))
            }
        }
        shareBtn.addView(ui.text("Chia sẻ chuyến đi", 14f, true, ProfileUi.TEAL).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        })
        body.addView(shareBtn, LinearLayout.LayoutParams(-1, ui.dp(52)).apply { bottomMargin = ui.dp(12) })

        // 3. Liên kết văn bản: Về trang chủ
        val homeLink = ui.text("Về trang chủ", 14f, true, ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
            isFocusable = true
            setOnClickListener {
                startActivity(Intent(this@ManualTripActivity, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                })
                finish()
            }
        }
        body.addView(homeLink, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(24) })
    }
    // endregion

    // region Điều hướng
    private fun navigateBack() {
        if (isGenerating) {
            generationHandler.removeCallbacksAndMessages(null)
            isGenerating = false
            render()
            return
        }
        when {
            stage == 6 -> {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                })
                finish()
            }
            editingInfo && stage > (if (seededCatalogEntry) 1 else 0) -> { stage--; render() }
            editingInfo -> { editingInfo = false; stage = 5; render() }
            seededCatalogEntry && stage == 1 -> confirmLeave()
            stage == 0 && choosingSeed -> showSeedPicker(false)
            editingStops -> { editingStops = false; stage = 5; render() }
            stage == 5 && (savedTripId != null || intent.hasExtra(EXTRA_DRAFT)) -> confirmLeave()
            stage > 0 -> { stage--; render() }
            else -> confirmLeave()
        }
    }

    private fun confirmLeave() {
        if (!dirty) { finish(); return }
        AlertDialog.Builder(this).setTitle("Rời trình chỉnh sửa?")
            .setMessage("Các thay đổi chưa lưu sẽ bị bỏ. Chuyến đi đã lưu trước đó không bị thay đổi.")
            .setNegativeButton("Tiếp tục chỉnh sửa", null)
            .setPositiveButton("Bỏ thay đổi") { _, _ -> finish() }
            .show()
    }

    private fun openTrips() {
        val tripId = savedTripId
        if (tripId != null && (viewModel.findTrip(tripId) != null || baseTrip?.id == tripId)) {
            // Xóa các màn hình lập kế hoạch đã hoàn tất (kể cả quy trình AI) khỏi ngăn xếp lịch sử.
            // Màn hình chi tiết giờ nằm ngay trên Trang chủ, không nằm trên màn hình lưu.
            startActivities(arrayOf(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                ),
                TripDetailActivity.intent(this, tripId)
            ))
            finish()
        } else {
            startActivity(MainActivity.tripsIntent(this))
            finish()
        }
    }
    // endregion

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val EXTRA_TRIP_ID = "trip_id"
        private const val EXTRA_DRAFT = "trip_draft"
        internal const val EXTRA_MANUAL_HANDOFF = "planner_manual_handoff"

        internal fun intentForHandoff(context: Context, scopeKey: String, handoff: PlannerManualHandoff): Intent =
            intentForScope(context, scopeKey).putExtra(EXTRA_MANUAL_HANDOFF, handoff)
        private const val EXTRA_STORAGE_SCOPE = "trip_storage_scope"
        private const val EXTRA_PLACE_ID = "trip_initial_place_id"
        private const val EXTRA_AREA_ID = "trip_initial_area_id"
        private const val EXTRA_CATALOG_SEED = "trip_initial_catalog_seed"

        fun intentForDraft(
            context: Context,
            draft: ManualTrip,
            scopeKey: String = AuthRepository.from(context).activeStorageScopeKey()
        ): Intent =
            Intent(context, ManualTripActivity::class.java)
                .putExtra(EXTRA_DRAFT, TripStore.encode(draft))
                .putExtra(EXTRA_STORAGE_SCOPE, scopeKey)

        internal fun intentForScope(context: Context, scopeKey: String): Intent =
            Intent(context, ManualTripActivity::class.java).putExtra(EXTRA_STORAGE_SCOPE, scopeKey)

        fun intentForCatalogPlace(context: Context, place: CatalogPlace): Intent =
            Intent(context, ManualTripActivity::class.java).putExtra(EXTRA_CATALOG_SEED, place.toTripSeed())

        fun intentForPlace(context: Context, placeId: String, areaId: String?): Intent =
            intentForScope(context, AuthRepository.from(context).activeStorageScopeKey())
                .putExtra(EXTRA_PLACE_ID, placeId)
                .putExtra(EXTRA_AREA_ID, areaId)

        internal fun intentForPlace(context: Context, spec: DestinationSpec, scopeKey: String?): Intent =
            Intent(context, ManualTripActivity::class.java)
                .putExtra(EXTRA_STORAGE_SCOPE, scopeKey)
                .putExtra(EXTRA_PLACE_ID, spec.id)
                .withRecordedPlace(spec, scopeKey)

        private const val BORDER = 0xFFD6E7E4.toInt()
        private const val SELECTED_BG = 0xFFDEF5F2.toInt()
        private const val CORAL = 0xFFC04B22.toInt()
        private const val MAX_BUDGET = 999_999_999_999L

        fun intent(context: Context, tripId: String? = null): Intent =
            Intent(context, ManualTripActivity::class.java).apply {
                if (tripId != null) {
                    putExtra(EXTRA_TRIP_ID, tripId)
                    putExtra(EXTRA_STORAGE_SCOPE, AuthRepository.from(context).activeStorageScopeKey())
                }
            }
    }
}
