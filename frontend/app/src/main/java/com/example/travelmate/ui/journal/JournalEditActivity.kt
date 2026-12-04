package com.example.travelmate.ui.journal

import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.domain.model.*
import com.example.travelmate.ui.trip.*

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import android.animation.ValueAnimator
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.TripRepository
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import java.util.UUID

class JournalEditActivity : SignedInActivity() {

    private lateinit var ui: ProfileUi
    private lateinit var journalRepository: JournalRepository
    private lateinit var tripRepository: TripRepository
    private var boundScopeKey: String? = null
    private var restoredTitle: String? = null
    private var restoredBody: String? = null
    private var tripLoadGeneration = 0
    private var editorBuilt = false

    private var tripId: String = ""
    private var entryId: String? = null
    private var originalEntry: JournalEntry? = null
    private var stopId: String? = null
    private val requireVisitedStop get() = intent.getBooleanExtra(EXTRA_REQUIRE_VISIT, false)

    private var trip: ManualTrip? = null
    private var experienceDate: String = ""
    private var selectedEmotion: String = ""
    private val photos: ArrayList<String> = arrayListOf()

    private lateinit var dateText: TextView
    private lateinit var dateErrorText: TextView
    private lateinit var emotionGroup: LinearLayout
    private lateinit var titleInput: EditText
    private lateinit var bodyInput: EditText
    private lateinit var photosContainer: LinearLayout
    private lateinit var photoLoadingIndicator: TextView

    private var returnToTrip: Boolean = false
    private lateinit var importer: JournalPhotoImports

    private var pendingCameraUri: Uri? = null

    private val galleryPicker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        importPhotos(uris)
    }

    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success: Boolean ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            importPhotos(listOf(uri))
        }
    }

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        ui = ProfileUi(this)
        tripRepository = TripRepository.from(this)
        boundScopeKey = if (savedInstanceState?.containsKey(KEY_TRIP_SCOPE) == true) {
            savedInstanceState.getString(KEY_TRIP_SCOPE)
        } else if (intent.hasExtra(KEY_TRIP_SCOPE)) intent.getStringExtra(KEY_TRIP_SCOPE)
        else tripRepository.storageScopeKey
        journalRepository = JournalRepository.from(this)
        if (!isBoundToCurrentTripScope()) {
            finish()
            return
        }

        tripId = savedInstanceState?.getString(KEY_TRIP_ID)
            ?: intent.getStringExtra(EXTRA_TRIP_ID).orEmpty()
        entryId = savedInstanceState?.getString(KEY_ENTRY_ID)
            ?: intent.getStringExtra(EXTRA_ENTRY_ID)
        returnToTrip = savedInstanceState?.getBoolean(KEY_RETURN_TO_TRIP, false)
            ?: intent.getBooleanExtra(EXTRA_RETURN_TO_TRIP, false)
        restoredTitle = savedInstanceState?.getString(KEY_TITLE)
        restoredBody = savedInstanceState?.getString(KEY_BODY)

        importer = ViewModelProvider(this)[JournalPhotoImports::class.java]
        importer.result.observe(this) { result ->
            if (result != null && isBoundToCurrentTripScope()) {
                if (result.photos.isNotEmpty()) {
                    photos.addAll(result.photos)
                    if (::photosContainer.isInitialized) renderPhotos()
                }
                if (result.failed > 0) {
                    Toast.makeText(this, "Không thể tải ${result.failed} ảnh. Vui lòng thử lại.", Toast.LENGTH_SHORT).show()
                }
                importer.result.value = null
            }
        }
        importer.busy.observe(this) { busy ->
            if (::photoLoadingIndicator.isInitialized) {
                photoLoadingIndicator.visibility = if (busy) View.VISIBLE else View.GONE
            }
        }

        if (entryId != null) {
            originalEntry = journalRepository.find(tripId, entryId!!)
            if (originalEntry == null) {
                Toast.makeText(this, "Bài nhật ký không còn tồn tại.", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
        }

        stopId = if (originalEntry != null) originalEntry?.stopId
            else if (savedInstanceState?.containsKey(KEY_STOP_ID) == true) savedInstanceState.getString(KEY_STOP_ID)
            else intent.getStringExtra(EXTRA_STOP_ID)

        if (savedInstanceState != null) {
            experienceDate = savedInstanceState.getString(KEY_DATE, "")
            selectedEmotion = savedInstanceState.getString(KEY_EMOTION, "")
            val savedPhotos = savedInstanceState.getStringArrayList(KEY_PHOTOS)
            if (savedPhotos != null) {
                photos.clear()
                photos.addAll(savedPhotos)
            }
            savedInstanceState.getString(KEY_PENDING_CAMERA_URI)?.let {
                pendingCameraUri = Uri.parse(it)
            }
        } else {
            originalEntry?.let { entry ->
                experienceDate = entry.experienceDate
                selectedEmotion = entry.emotion
                photos.clear()
                photos.addAll(entry.photos)
            } ?: run {
                experienceDate = intent.getStringExtra(EXTRA_INITIAL_DATE).orEmpty()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                checkUnsavedAndExit()
            }
        })

        val localTrip = tripRepository.resolveTrip(tripId)
        if (localTrip != null) {
            if (!initializeWithTrip(localTrip)) return
            if (tripRepository.isFirebaseSessionActive()) {
                val request = ++tripLoadGeneration
                tripRepository.loadTripDetailAsync(tripId) { result ->
                    if (request != tripLoadGeneration || isFinishing || isDestroyed || !isBoundToCurrentTripScope()) {
                        return@loadTripDetailAsync
                    }
                    if (result is TripRepository.RemoteOpResult.Success) {
                        trip = result.data.trip
                    }
                }
            }
        } else if (tripRepository.isFirebaseSessionActive() && tripId.isNotBlank()) {
            loadMissingTripAsync()
        } else {
            Toast.makeText(this, "Không tìm thấy chuyến đi.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onSignedInResume() {
        if (!isBoundToCurrentTripScope()) {
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::tripRepository.isInitialized && !isBoundToCurrentTripScope()) {
            window.decorView.visibility = View.INVISIBLE
            finish()
        }
    }

    override fun onDestroy() {
        tripLoadGeneration++
        super.onDestroy()
    }

    private fun isBoundToCurrentTripScope(): Boolean =
        tripRepository.isScopeCurrent() && boundScopeKey == tripRepository.storageScopeKey

    private fun initializeWithTrip(loadedTrip: ManualTrip): Boolean {
        trip = loadedTrip
        // Khi sửa bài đã có, không gán lại liên kết từ dữ liệu điền sẵn của bên gọi (kể cả nhật ký cũ
        // chưa liên kết). Chỉ bài mới nhận định danh điểm dừng được truyền vào rõ ràng.
        if (originalEntry == null && stopId != null && loadedTrip.stops.none { it.id == stopId }) {
            Toast.makeText(this, "Điểm dừng không còn trong lịch trình. Vui lòng chọn lại điểm dừng.", Toast.LENGTH_SHORT).show()
            finish()
            return false
        }
        if (!checkRequiredVisit()) return false
        editorBuilt = true
        buildLayout()
        return true
    }

    private fun loadMissingTripAsync() {
        val request = ++tripLoadGeneration
        showTripLoadState(loading = true, message = "Đang tải thông tin chuyến đi...")
        tripRepository.loadTripDetailAsync(tripId) { result ->
            if (request != tripLoadGeneration || isFinishing || isDestroyed) return@loadTripDetailAsync
            if (!isBoundToCurrentTripScope()) {
                finish()
                return@loadTripDetailAsync
            }
            when (result) {
                is TripRepository.RemoteOpResult.Success -> {
                    initializeWithTrip(result.data.trip)
                }
                is TripRepository.RemoteOpResult.Error -> {
                    if (result.isNotFound) {
                        Toast.makeText(this, "Không tìm thấy chuyến đi.", Toast.LENGTH_SHORT).show()
                        finish()
                    } else {
                        showTripLoadState(loading = false, message = result.message)
                    }
                }
            }
        }
    }

    private fun showTripLoadState(loading: Boolean, message: String) {
        val root = ui.column().apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(ProfileUi.PALE)
        }
        val topBar = ui.row().apply {
            setBackgroundColor(Color.WHITE)
            minimumHeight = ui.dp(64)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(20), ui.dp(8))
            addView(FrameLayout(this@JournalEditActivity).apply {
                id = R.id.journal_back
                layoutParams = LinearLayout.LayoutParams(ui.dp(48), ui.dp(48))
                contentDescription = "Quay lại"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                isFocusable = true
                background = ui.rounded(0xFFF5FAF8.toInt(), 14)
                setOnClickListener { finish() }
                addView(ui.icon(R.drawable.ic_arrow_back, 21),
                    FrameLayout.LayoutParams(ui.dp(21), ui.dp(21), Gravity.CENTER))
            })
            addView(ui.text(if (originalEntry != null) "Chỉnh sửa nhật ký" else "Viết nhật ký", 20f, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(8) }
            })
        }
        root.addView(topBar)
        val body = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            gravity = Gravity.CENTER
            setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24))
        }
        if (loading) {
            body.addView(android.widget.ProgressBar(this))
            ui.addGap(body, 14)
        }
        body.addView(ui.text(message, 14.5f, !loading, if (loading) ProfileUi.MUTED else ProfileUi.INK).apply {
            gravity = Gravity.CENTER
        })
        if (!loading) {
            ui.addGap(body, 16)
            body.addView(ui.action("Thử lại") { loadMissingTripAsync() })
            ui.addGap(body, 10)
            body.addView(ui.text("Quay lại", 14f, true, ProfileUi.TEAL).apply {
                gravity = Gravity.CENTER
                minHeight = ui.dp(44)
                isFocusable = true
                setOnClickListener { finish() }
            })
        }
        root.addView(body)
        setContentView(root)
        ui.insets(root)
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_TRIP_SCOPE, boundScopeKey)
        outState.putString(KEY_TRIP_ID, tripId)
        outState.putString(KEY_ENTRY_ID, entryId)
        outState.putString(KEY_STOP_ID, stopId)
        outState.putBoolean(KEY_RETURN_TO_TRIP, returnToTrip)
        outState.putString(KEY_DATE, experienceDate)
        outState.putString(KEY_EMOTION, selectedEmotion)
        val titleToSave = if (::titleInput.isInitialized) titleInput.text.toString() else restoredTitle
        if (titleToSave != null) outState.putString(KEY_TITLE, titleToSave)
        val bodyToSave = if (::bodyInput.isInitialized) bodyInput.text.toString() else restoredBody
        if (bodyToSave != null) outState.putString(KEY_BODY, bodyToSave)
        outState.putStringArrayList(KEY_PHOTOS, ArrayList(photos))
        pendingCameraUri?.let { outState.putString(KEY_PENDING_CAMERA_URI, it.toString()) }
    }

    private fun buildLayout() {
        val root = ui.column().apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(ProfileUi.PALE)
        }

        // Thanh trên cùng
        val isEditing = originalEntry != null
        val topBar = ui.row().apply {
            setBackgroundColor(Color.WHITE)
            minimumHeight = ui.dp(64)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(20), ui.dp(8))
            val back = FrameLayout(this@JournalEditActivity).apply {
                id = R.id.journal_back
                layoutParams = LinearLayout.LayoutParams(ui.dp(48), ui.dp(48))
                contentDescription = "Quay lại"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                isFocusable = true
                background = ui.rounded(0xFFF5FAF8.toInt(), 14)
                setOnClickListener { checkUnsavedAndExit() }
                addView(ui.icon(R.drawable.ic_arrow_back, 21),
                    FrameLayout.LayoutParams(ui.dp(21), ui.dp(21), Gravity.CENTER))
            }
            addView(back)
            val titleText = if (isEditing) "Chỉnh sửa nhật ký" else "Viết nhật ký"
            val titleView = ui.text(titleText, 20f, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(8) }
            }
            addView(titleView)
        }
        root.addView(topBar)

        val scroll = ScrollView(this).apply {
            id = R.id.journal_edit_scroll
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val content = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(24))
        }

        // Thẻ thông tin đầu trang của chuyến đi
        val tripCard = ui.card(14).apply {
            background = ui.rounded(0xFFE4F1EE.toInt(), 16)
            addView(ui.text(trip?.name ?: "", 16f, true, ProfileUi.INK))
            ui.addGap(this, 4)
            val dates = "${TripDates.label(trip?.startDate ?: "")} – ${TripDates.label(trip?.endDate ?: "")}"
            val days = TripDates.days(trip?.startDate ?: "", trip?.endDate ?: "")
            val subtitle = "$dates · $days ngày ${if (days > 1) "${days - 1} đêm" else ""}".trim()
            addView(ui.text(subtitle, 12f, color = ProfileUi.MUTED))
        }
        content.addView(tripCard)
        stopId?.let { linkedId ->
            val associatedStop = trip?.stops?.firstOrNull { it.id == linkedId }
            ui.addGap(content, 10)
            content.addView(ui.text(
                associatedStop?.let { "Điểm dừng liên kết: ${it.title}" }
                    ?: "Điểm dừng liên kết không còn trong lịch trình. Nhật ký vẫn giữ liên kết đã lưu.",
                12.5f, color = ProfileUi.TEAL
            ).apply {
                id = R.id.journal_associated_stop
                // Đây là gợi ý về liên kết, không phải bộ chọn hay trường có thể chỉnh sửa.
                setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            })
        }
        ui.addGap(content, 18)

        // 1. Chọn ngày trải nghiệm
        content.addView(ui.text("Ngày trải nghiệm", 14f, true))
        ui.addGap(content, 6)

        val datePickerCard = ui.row().apply {
            id = R.id.journal_date
            background = ui.rounded(Color.WHITE, 14, 0xFFDFECEA.toInt())
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            isFocusable = true
            isClickable = true
            addView(ui.icon(R.drawable.ic_calendar, 18, ProfileUi.TEAL).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ui.dp(10)
            })
            val dateLabel = if (experienceDate.isNotEmpty()) {
                val dayOffset = TripDates.days(trip?.startDate ?: "", experienceDate) - 1
                if (dayOffset >= 0) "Ngày ${dayOffset + 1} · ${TripDates.label(experienceDate)}"
                else TripDates.label(experienceDate)
            } else {
                "Chọn ngày trải nghiệm"
            }
            dateText = ui.text(dateLabel, 14f, experienceDate.isNotEmpty(), if (experienceDate.isNotEmpty()) ProfileUi.INK else ProfileUi.MUTED).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            addView(dateText)
            addView(ui.icon(R.drawable.ic_arrow_right, 14, ProfileUi.MUTED))
            setOnClickListener { showDatePickerBottomSheet() }
        }
        content.addView(datePickerCard)

        dateErrorText = ui.text("", 11.5f, false, 0xFFD32F2F.toInt()).apply {
            id = R.id.journal_date_error
            visibility = View.GONE
            setPadding(ui.dp(4), ui.dp(4), 0, 0)
        }
        content.addView(dateErrorText)
        ui.addGap(content, 18)

        // 2. Chọn cảm xúc
        content.addView(ui.text("Cảm xúc của bạn", 14f, true))
        ui.addGap(content, 8)

        emotionGroup = ui.row().apply { id = R.id.journal_emotions }
        renderEmotionChips()
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(emotionGroup)
        })
        ui.addGap(content, 18)

        // 3. Tiêu đề
        content.addView(ui.text("Tiêu đề", 14f, true))
        ui.addGap(content, 6)

        val initialTitle = restoredTitle
            ?: originalEntry?.title
            ?: intent.getStringExtra(EXTRA_INITIAL_TITLE).orEmpty()
        titleInput = EditText(this).apply {
            id = R.id.journal_title_input
            setText(initialTitle)
            hint = "Tiêu đề trang nhật ký..."
            setHintTextColor(0xFF8BA5A5.toInt())
            textSize = 15f
            setTextColor(ProfileUi.INK)
            background = ui.rounded(Color.WHITE, 14, 0xFFDFECEA.toInt())
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            isSingleLine = true
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_regular)
            includeFontPadding = false
        }
        content.addView(titleInput)
        ui.addGap(content, 18)

        // 4. Nội dung nhiều dòng
        content.addView(ui.text("Nội dung nhật ký", 14f, true))
        ui.addGap(content, 6)

        val initialBody = restoredBody
            ?: originalEntry?.body ?: ""
        bodyInput = EditText(this).apply {
            id = R.id.journal_body_input
            setText(initialBody)
            hint = "Kể lại những khoảnh khắc, cảm xúc và kỉ niệm của bạn hôm nay..."
            setHintTextColor(0xFF8BA5A5.toInt())
            textSize = 14.5f
            setTextColor(ProfileUi.INK)
            background = ui.rounded(Color.WHITE, 14, 0xFFDFECEA.toInt())
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_regular)
            includeFontPadding = false
        }
        content.addView(bodyInput)
        ui.addGap(content, 18)

        // 5. Thêm ảnh kỷ niệm
        val photoHeader = ui.row().apply {
            addView(ui.text("Ảnh kỷ niệm", 14f, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(ui.text("Tùy chọn", 12f, color = ProfileUi.MUTED).apply {
                // ProfileUi.text mặc định là MATCH_PARENT, khiến tiêu đề có trọng số không còn chiều rộng
                // và xuống dòng thành một vùng trống quá lớn.
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
        }
        content.addView(photoHeader)
        ui.addGap(content, 10)

        val photoScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val photoRow = ui.row().apply { layoutParams = LinearLayout.LayoutParams(-2, -2) }
        photosContainer = ui.row().apply {
            id = R.id.journal_photos
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        }
        photoRow.addView(photosContainer)

        val addPhotoBtn = ui.column().apply {
            id = R.id.journal_add_photo
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ui.dp(78), ui.dp(78))
            background = ui.rounded(0xFFE4F1EE.toInt(), 14, 0xFF7BB5AC.toInt())
            addView(ui.icon(R.drawable.ic_plus, 20, ProfileUi.TEAL))
            ui.addGap(this, 4)
            addView(ui.text("Thêm ảnh", 10.5f, true, ProfileUi.TEAL).apply { gravity = Gravity.CENTER })
            isFocusable = true
            isClickable = true
            setOnClickListener { showPhotoSourceBottomSheet() }
        }
        photoRow.addView(addPhotoBtn)
        photoScroll.addView(photoRow)
        content.addView(photoScroll)
        photoLoadingIndicator = ui.text("Đang xử lý ảnh...", 11.5f, false, ProfileUi.TEAL).apply {
            visibility = if (importer.busy.value == true) View.VISIBLE else View.GONE
            setPadding(0, ui.dp(6), 0, 0)
        }
        content.addView(photoLoadingIndicator)
        renderPhotos()

        scroll.addView(content)
        root.addView(scroll)

        // 6. Cụm nút Lưu nháp và Lưu nhật ký ghim cố định ở chân màn hình
        val bottomBar = ui.column().apply {
            id = R.id.journal_bottom_bar
            setBackgroundColor(Color.WHITE)
            elevation = ui.dp(8).toFloat()
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12))

            val actionsRow = ui.row()
            val draftBtn = ui.text("Lưu nháp", 14f, true, ProfileUi.TEAL).apply {
                id = R.id.journal_save_draft
                minHeight = ui.dp(48)
                gravity = Gravity.CENTER
                background = ui.rounded(Color.WHITE, 14, ProfileUi.TEAL)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(10) }
                isFocusable = true
                isClickable = true
                setOnClickListener { saveEntry(asDraft = true) }
            }
            actionsRow.addView(draftBtn)

            val saveBtn = ui.text("Lưu nhật ký", 14f, true, Color.WHITE).apply {
                id = R.id.journal_save_entry
                minHeight = ui.dp(48)
                gravity = Gravity.CENTER
                background = ui.rounded(ProfileUi.TEAL, 14)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1.2f)
                isFocusable = true
                isClickable = true
                setOnClickListener { saveEntry(asDraft = false) }
            }
            actionsRow.addView(saveBtn)
            addView(actionsRow)
        }
        root.addView(bottomBar)

        setContentView(root)
        ui.insets(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, 0)
            bottomBar.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12) + maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun renderEmotionChips() {
        emotionGroup.removeAllViews()
        val emotions = listOf(
            "Vui vẻ" to "😊",
            "Hạnh phúc" to "🥰",
            "Bình yên" to "🌿",
            "Hào hứng" to "✨"
        )
        emotions.forEachIndexed { index, (label, emoji) ->
            val isSelected = selectedEmotion == label
            val chip = ui.row().apply {
                background = ui.rounded(
                    if (isSelected) 0xFFDEF2EF.toInt() else Color.WHITE,
                    14,
                    if (isSelected) ProfileUi.TEAL else 0xFFDFECEA.toInt()
                )
                setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    if (index > 0) marginStart = ui.dp(8)
                }
                this.isSelected = isSelected
                contentDescription = label
                addView(ui.text(emoji, 13f).apply {
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(4) }
                })
                addView(ui.text(label, 12f, isSelected, if (isSelected) ProfileUi.TEAL else ProfileUi.INK))
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    selectedEmotion = if (selectedEmotion == label) "" else label
                    renderEmotionChips()
                }
            }
            emotionGroup.addView(chip)
        }
    }

    private fun renderPhotos() {
        photosContainer.removeAllViews()
        photos.forEachIndexed { index, photoRef ->
            val container = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(ui.dp(78), ui.dp(78)).apply {
                    marginEnd = ui.dp(10)
                }
            }
            val thumbnail = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(-1, -1)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(0xFFE4F1EE.toInt(), 14)
                clipToOutline = true
                isClickable = true
                contentDescription = "Ảnh kỷ niệm ${index + 1}"
                setOnClickListener {
                    JournalImages.show(this@JournalEditActivity, photoRef)
                }
            }
            JournalImages.load(thumbnail, photoRef, size = 180)
            container.addView(thumbnail)

            val removeBtn = TextView(this).apply {
                text = "✕"
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                // Huy hiệu 24dp nằm trong vùng nhấn 48dp; toàn bộ góc này xử lý thao tác xóa.
                val left = ui.dp(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 4 else 20)
                val right = ui.dp(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 20 else 4)
                background = android.graphics.drawable.InsetDrawable(
                    ui.rounded(0xCC000000.toInt(), 12), left, ui.dp(4), right, ui.dp(20)
                )
                setPadding(left, ui.dp(4), right, ui.dp(20))
                layoutParams = FrameLayout.LayoutParams(ui.dp(48), ui.dp(48), Gravity.TOP or Gravity.END)
                isFocusable = true
                contentDescription = "Xóa ảnh ${index + 1}"
                setOnClickListener {
                    photos.removeAt(index)
                    renderPhotos()
                }
            }
            container.addView(removeBtn)
            photosContainer.addView(container)
        }
    }

    private fun showDatePickerBottomSheet() {
        val trip = this.trip ?: return
        val sheet = BottomSheetDialog(this)
        val root = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(20))
            addView(ui.text("Chọn ngày trải nghiệm", 17f, true))
            ui.addGap(this, 12)
        }
        val daysList = ui.column()
        val actualEnd = trip.endedOn ?: trip.endDate
        val days = maxOf(1, TripDates.days(trip.startDate, actualEnd))
        for (i in 0 until days) {
            val dateIso = TripDates.plus(trip.startDate, i)
            val isSelected = experienceDate == dateIso
            val row = ui.row().apply {
                background = ui.rounded(if (isSelected) 0xFFDEF2EF.toInt() else Color.WHITE, 12, if (isSelected) ProfileUi.TEAL else 0xFFDFECEA.toInt())
                setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
                isFocusable = true
                isClickable = true
                val label = "Ngày ${i + 1} · ${TripDates.label(dateIso)}"
                addView(ui.text(label, 14f, isSelected, if (isSelected) ProfileUi.TEAL else ProfileUi.INK).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                if (isSelected) {
                    addView(ui.icon(R.drawable.settings_ic_check, 16, ProfileUi.TEAL))
                }
                setOnClickListener {
                    experienceDate = dateIso
                    val dayOffset = TripDates.days(trip.startDate, experienceDate) - 1
                    dateText.text = "Ngày ${dayOffset + 1} · ${TripDates.label(experienceDate)}"
                    dateText.setTextColor(ProfileUi.INK)
                    dateErrorText.visibility = View.GONE
                    sheet.dismiss()
                }
            }
            daysList.addView(row)
            ui.addGap(daysList, 8)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(daysList)
        }
        root.addView(scroll)
        sheet.setContentView(root)
        sheet.show()
    }

    private fun showPhotoSourceBottomSheet() {
        val sheet = BottomSheetDialog(this)
        val content = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(24))
            addView(ui.text("Thêm ảnh kỷ niệm", 17f, true))
            ui.addGap(this, 14)

            // Chọn từ thư viện
            val galleryRow = ui.row().apply {
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                background = ui.rounded(Color.WHITE, 12, 0xFFDFECEA.toInt())
                addView(ui.icon(R.drawable.ic_journal_gallery, 22, ProfileUi.TEAL).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = ui.dp(12)
                })
                addView(ui.text("Chọn từ thư viện ảnh", 14f, true))
                isClickable = true
                setOnClickListener {
                    sheet.dismiss()
                    try {
                        galleryPicker.launch("image/*")
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this@JournalEditActivity, "Không tìm thấy thư viện ảnh.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            addView(galleryRow)
            ui.addGap(this, 10)

            // Chụp ảnh mới
            val cameraRow = ui.row().apply {
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                background = ui.rounded(Color.WHITE, 12, 0xFFDFECEA.toInt())
                addView(ui.icon(R.drawable.ic_journal_camera, 22, ProfileUi.TEAL).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = ui.dp(12)
                })
                addView(ui.text("Chụp ảnh mới", 14f, true))
                isClickable = true
                setOnClickListener {
                    sheet.dismiss()
                    launchCameraCapture()
                }
            }
            addView(cameraRow)
            ui.addGap(this, 14)

            // Để sau / Hủy
            val cancelRow = ui.text("Để sau", 13.5f, true, ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
                minHeight = ui.dp(44)
                setOnClickListener { sheet.dismiss() }
            }
            addView(cancelRow)
        }
        sheet.setContentView(content)
        sheet.show()
    }

    private fun launchCameraCapture() {
        try {
            val cameraDir = File(cacheDir, "camera_photos").apply { mkdirs() }
            val tempFile = File.createTempFile("camera_", ".jpg", cameraDir)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", tempFile)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } catch (_: Exception) {
            Toast.makeText(this, "Không thể khởi động máy ảnh.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importPhotos(uris: List<Uri>) {
        if (::importer.isInitialized && !isFinishing && isBoundToCurrentTripScope()) importer.import(uris)
    }

    private fun checkRequiredVisit(): Boolean {
        if (!requireVisitedStop || stopId?.let { it in tripRepository.visitedIds(tripId) } == true) return true
        Toast.makeText(this, R.string.journal_route_stop_unavailable, Toast.LENGTH_SHORT).show()
        finish()
        return false
    }

    private fun saveEntry(asDraft: Boolean) {
        if (isFinishing || isDestroyed || !isBoundToCurrentTripScope()) {
            finish()
            return
        }
        if (!checkRequiredVisit()) return
        if (importer.busy.value == true) {
            Toast.makeText(this, "Đang xử lý ảnh, vui lòng đợi trong giây lát...", Toast.LENGTH_SHORT).show()
            return
        }
        val title = titleInput.text.toString().trim()
        val body = bodyInput.text.toString().trim()

        if (asDraft) {
            val hasContent = title.isNotEmpty() || body.isNotEmpty() || selectedEmotion.isNotEmpty() || photos.isNotEmpty()
            if (!hasContent) {
                Toast.makeText(this, "Vui lòng nhập ít nhất một nội dung hoặc ảnh để lưu nháp.", Toast.LENGTH_SHORT).show()
                return
            }
            val id = entryId ?: originalEntry?.id ?: UUID.randomUUID().toString()
            val entry = JournalEntry(
                id = id,
                tripId = tripId,
                experienceDate = experienceDate,
                emotion = selectedEmotion,
                title = title,
                body = body,
                photos = photos.toList(),
                isDraft = true,
                createdAt = originalEntry?.createdAt ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                stopId = stopId
            )
            val success = journalRepository.save(entry, requireVisitedStop)
            if (success) {
                Toast.makeText(this, "Đã lưu bản nháp", Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                if (returnToTrip) {
                    startActivity(TripJournalActivity.intent(this, tripId, scopeKey = boundScopeKey))
                }
                finish()
            } else {
                Toast.makeText(this, "Không thể lưu bản nháp. Vui lòng thử lại.", Toast.LENGTH_SHORT).show()
            }
        } else {
            var hasError = false
            if (experienceDate.isEmpty()) {
                dateErrorText.visibility = View.VISIBLE
                dateErrorText.text = "Vui lòng chọn ngày trải nghiệm"
                findViewById<ScrollView>(R.id.journal_edit_scroll).smoothScrollTo(0, 0)
                hasError = true
            } else {
                dateErrorText.visibility = View.GONE
            }
            if (title.isEmpty()) {
                titleInput.error = "Vui lòng nhập tiêu đề"
                if (!hasError) titleInput.requestFocus()
                hasError = true
            }
            if (body.isEmpty()) {
                bodyInput.error = "Vui lòng nhập nội dung nhật ký"
                if (!hasError) bodyInput.requestFocus()
                hasError = true
            }
            if (hasError) return

            val id = entryId ?: originalEntry?.id ?: UUID.randomUUID().toString()
            val entry = JournalEntry(
                id = id,
                tripId = tripId,
                experienceDate = experienceDate,
                emotion = selectedEmotion,
                title = title,
                body = body,
                photos = photos.toList(),
                isDraft = false,
                createdAt = originalEntry?.createdAt ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                stopId = stopId
            )
            val success = journalRepository.save(entry, requireVisitedStop)
            if (success) {
                Toast.makeText(this, "Đã lưu nhật ký", Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                if (returnToTrip) {
                    startActivity(TripJournalActivity.intent(this, tripId, scopeKey = boundScopeKey))
                }
                finish()
            } else {
                Toast.makeText(this, "Không thể lưu nhật ký. Vui lòng kiểm tra lại ngày của chuyến đi.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun hasUnsavedChanges(): Boolean {
        val currentTitle = if (::titleInput.isInitialized) titleInput.text.toString().trim() else ""
        val currentBody = if (::bodyInput.isInitialized) bodyInput.text.toString().trim() else ""
        return if (originalEntry == null) {
            // Dữ liệu điền sẵn khi mở màn hình chỉ là gợi ý, không phải chỉnh sửa của người dùng hay bản nháp tự động lưu.
            currentTitle != intent.getStringExtra(EXTRA_INITIAL_TITLE).orEmpty().trim() ||
                    currentBody.isNotEmpty() || selectedEmotion.isNotEmpty() ||
                    experienceDate != intent.getStringExtra(EXTRA_INITIAL_DATE).orEmpty() || photos.isNotEmpty()
        } else {
            val original = originalEntry!!
            currentTitle != original.title ||
                    currentBody != original.body ||
                    selectedEmotion != original.emotion ||
                    experienceDate != original.experienceDate ||
                    photos != original.photos
        }
    }

    private fun checkUnsavedAndExit() {
        if (!editorBuilt) {
            finish()
            return
        }
        if (importer.busy.value == true) {
            Toast.makeText(this, "Đang xử lý ảnh, vui lòng đợi trong giây lát...", Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasUnsavedChanges()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Thay đổi chưa lưu")
            .setMessage("Bạn có thay đổi chưa lưu. Bạn có muốn lưu bản nháp trước khi rời đi không?")
            .setPositiveButton("Lưu nháp") { _, _ -> saveEntry(asDraft = true) }
            .setNegativeButton("Bỏ thay đổi") { _, _ -> finish() }
            .setNeutralButton("Tiếp tục viết", null)
            .show()
    }

    companion object {
        private const val EXTRA_TRIP_ID = "extra_trip_id"
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val EXTRA_STOP_ID = "extra_stop_id"
        private const val EXTRA_REQUIRE_VISIT = "journal_require_visited_stop"
        private const val EXTRA_RETURN_TO_TRIP = "return_to_trip"
        const val EXTRA_INITIAL_DATE = "extra_initial_date"
        const val EXTRA_INITIAL_TITLE = "extra_initial_title"

        private const val KEY_TRIP_SCOPE = "key_trip_scope"
        private const val KEY_RETURN_TO_TRIP = "key_return_to_trip"
        private const val KEY_TRIP_ID = "key_trip_id"
        private const val KEY_ENTRY_ID = "key_entry_id"
        private const val KEY_STOP_ID = "key_stop_id"
        private const val KEY_DATE = "key_date"
        private const val KEY_EMOTION = "key_emotion"
        private const val KEY_TITLE = "key_title"
        private const val KEY_BODY = "key_body"
        private const val KEY_PHOTOS = "key_photos"
        private const val KEY_PENDING_CAMERA_URI = "key_pending_camera_uri"

        fun intent(
            context: Context,
            tripId: String,
            entryId: String? = null,
            returnToTrip: Boolean = false,
            initialDate: String? = null,
            initialTitle: String? = null,
            stopId: String? = null,
            requireVisitedStop: Boolean = false,
            scopeKey: String? = TripRepository.from(context).storageScopeKey
        ): Intent =
            Intent(context, JournalEditActivity::class.java).apply {
                putExtra(KEY_TRIP_SCOPE, scopeKey)
                putExtra(EXTRA_REQUIRE_VISIT, requireVisitedStop)
                putExtra(EXTRA_TRIP_ID, tripId)
                if (entryId != null) putExtra(EXTRA_ENTRY_ID, entryId)
                putExtra(EXTRA_RETURN_TO_TRIP, returnToTrip)
                if (initialDate != null) putExtra(EXTRA_INITIAL_DATE, initialDate)
                if (initialTitle != null) putExtra(EXTRA_INITIAL_TITLE, initialTitle)
                if (stopId != null) putExtra(EXTRA_STOP_ID, stopId)
            }
    }
}
