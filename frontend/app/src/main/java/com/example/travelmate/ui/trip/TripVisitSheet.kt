package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.data.local.preferences.TripVisited
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.preferences.TripExpenses
import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Phải xác nhận rõ ràng: mở, đóng hay xoay màn hình khi bảng này hiển thị đều không ghi nhận lượt ghé thăm. */
class TripVisitSheet : BottomSheetDialogFragment() {
    private lateinit var amount: EditText
    private lateinit var note: EditText
    private lateinit var error: TextView
    private var selectedDateIso: String = ""
    private var boundScopeKey: String? = null
    private var saved = false
    private var saving = false
    private var saveButton: View? = null
    private var freeButton: View? = null
    private var laterButton: View? = null
    private var unmarkButton: View? = null

    companion object {
        const val TAG = "trip_visit_sheet"
        const val RESULT = "trip_visit_saved"

        fun newInstance(tripId: String, stopId: String) = TripVisitSheet().apply {
            arguments = Bundle().apply {
                putString("trip_id", tripId)
                putString("stop_id", stopId)
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val context = requireContext()
        val ui = ProfileUi(requireActivity() as androidx.appcompat.app.AppCompatActivity)
        val tripId = requireArguments().getString("trip_id").orEmpty()
        val stopId = requireArguments().getString("stop_id").orEmpty()
        val tripRepository = TripRepository.from(context)
        boundScopeKey = state?.getString("bound_scope_key") ?: tripRepository.storageScopeKey
        val trip = tripRepository.resolveTrip(tripId)
        val stop = trip?.stops?.find { it.id == stopId }
        val existing = tripRepository.expenseForStop(tripId, stopId)
        val visited = stopId in tripRepository.visitedIds(tripId)
        val recordedVisitDate = tripRepository.visitedDate(tripId, stopId)

        // Khởi tạo ngày ghé thăm: trạng thái đã lưu > ngày chi phí hiện có > ngày ghé thăm đã ghi nhận > hôm nay
        selectedDateIso = state?.getString("selected_date_iso")
            ?: existing?.date?.let { raw ->
                val parts = raw.split("/")
                if (parts.size == 3) "${parts[2]}-${parts[1]}-${parts[0]}"
                else raw.takeIf { TripDates.parse(it) != null }
            }
            ?: recordedVisitDate
            ?: TripHistoryData.today()

        val root = ui.column().apply {
            id = R.id.trip_visit_sheet
            background = ui.rounded(Color.WHITE, 24)
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(20))
            isFocusableInTouchMode = true
        }
        root.addView(View(context).apply { background = ui.rounded(0xFFD8E5E3.toInt(), 2) },
            LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val header = ui.row()
        header.addView(ui.text(if (visited) "Cập nhật tham quan" else "Xác nhận đã tham quan", 19f, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ui.text("×", 28f, color = ProfileUi.MUTED).apply {
            id = R.id.trip_visit_close
            gravity = Gravity.CENTER
            contentDescription = "Đóng, không lưu thay đổi"
            isFocusable = true
            setOnClickListener { dismiss() }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        root.addView(header)

        val body = ui.column()
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // --- 1. Thẻ thông tin địa điểm trực quan ---
        val stopCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            background = ui.rounded(ProfileUi.PALE, 14, 0xFFD8E5E3.toInt())
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
        }
        val spec = if (trip != null && stop != null) DestinationCatalog.resolveStop(trip, stop) else null
        val fallbackRes = stop?.image?.takeIf { it != 0 }
            ?: spec?.image?.takeIf { it != 0 }
            ?: R.drawable.img_da_nang

        val thumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(Color.TRANSPARENT, 12)
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            if (stop != null) {
                TripImages.loadStop(this, stop, fallbackRes, 200)
            } else {
                setImageResource(fallbackRes)
            }
        }
        stopCard.addView(thumb, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
        ui.addGap(stopCard, 12)

        val cardInfo = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        cardInfo.addView(ui.text(stop?.title ?: "Không tìm thấy địa điểm", 16f, true, ProfileUi.INK))
        ui.addGap(cardInfo, 2)

        val itineraryText = if (trip != null && stop != null) {
            val stopDateLabel = TripDates.label(TripDates.plus(trip.startDate, stop.day))
            "Ngày ${stop.day + 1} ($stopDateLabel) · ${stop.time}"
        } else "Chỉ ghi nhận cho địa điểm này trong chuyến đi."
        cardInfo.addView(ui.text(itineraryText, 11f, false, ProfileUi.TEAL))
        ui.addGap(cardInfo, 2)

        val estimateText = if (stop != null && stop.cost > 0) "Dự toán ban đầu: ${TripDates.money(stop.cost)}"
            else "Địa điểm miễn phí (0 ₫)"
        cardInfo.addView(ui.text(estimateText, 11f, false, ProfileUi.MUTED))

        stopCard.addView(cardInfo)
        body.addView(stopCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ui.addGap(body, 12)

        // --- 2. Thẻ ngày tham quan tương tác: Hôm nay · Có thể đổi ---
        val dateRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            background = ui.rounded(ProfileUi.PALE, 12, 0xFFD8E5E3.toInt())
            minimumHeight = ui.dp(48)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            isFocusable = true
            contentDescription = "Ngày tham quan, chạm để thay đổi"
        }
        dateRow.addView(ui.icon(R.drawable.ic_calendar, 18, ProfileUi.TEAL),
            LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)))
        ui.addGap(dateRow, 10)

        val dateTextCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val dateTitle = TextView(context).apply {
            text = "Ngày tham quan"
            textSize = 11f
            setTextColor(ProfileUi.MUTED)
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_regular)
            includeFontPadding = false
        }
        val dateValueView = TextView(context).apply {
            textSize = 13f
            setTextColor(ProfileUi.INK)
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_bold)
            includeFontPadding = false
        }
        dateTextCol.addView(dateTitle)
        dateTextCol.addView(dateValueView)
        dateRow.addView(dateTextCol)

        ui.addGap(dateRow, 8)

        val changeDateBadge = TextView(context).apply {
            text = "Đổi ngày"
            textSize = 12f
            setTextColor(ProfileUi.TEAL)
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_bold)
            background = ui.rounded(Color.WHITE, 8)
            setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dateRow.addView(changeDateBadge)

        fun renderDateDisplay() {
            val todayIso = TripHistoryData.today()
            val dateLabel = TripDates.label(selectedDateIso).ifBlank { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date()) }
            dateValueView.text = if (selectedDateIso == todayIso) "Hôm nay ($dateLabel)"
                else dateLabel
        }
        renderDateDisplay()

        val pickDateAction = View.OnClickListener {
            val cal = TripDates.parse(selectedDateIso) ?: Calendar.getInstance()
            val picker = DatePickerDialog(
                context,
                { _, year, month, dayOfMonth ->
                    selectedDateIso = String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, dayOfMonth)
                    renderDateDisplay()
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            )
            trip?.let { t ->
                val startMs = TripDates.parse(t.startDate)?.timeInMillis
                val endMs = TripDates.parse(t.endDate)?.timeInMillis
                val maxLimit = maxOf(System.currentTimeMillis(), endMs ?: System.currentTimeMillis())
                if (startMs != null && startMs <= maxLimit) {
                    picker.datePicker.minDate = startMs
                }
                picker.datePicker.maxDate = maxLimit
            }
            picker.show()
        }
        dateRow.setOnClickListener(pickDateAction)
        body.addView(dateRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ui.addGap(body, 14)

        // --- 3. Chi phí thực tế (không bắt buộc) ---
        body.addView(ui.text("Chi phí thực tế (không bắt buộc)", 14f, true))
        ui.addGap(body, 6)

        amount = EditText(context).apply {
            id = R.id.trip_visit_amount
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(12))
            hint = "Nhập số tiền đã chi"
            contentDescription = "Chi phí thực tế (đồng)"
            textSize = 20f
            minHeight = ui.dp(56)
            background = ui.rounded(ProfileUi.PALE, 12, 0xFFD8E5E3.toInt())
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
            setText(state?.getString("amount") ?: existing?.amount?.toString()
                ?: stop?.cost?.takeIf { it > 0 }?.toString().orEmpty())
            setSelectAllOnFocus(true)
        }
        body.addView(amount)
        ui.addGap(body, 6)

        // Phản hồi đối chiếu ngân sách trực quan theo thời gian thực
        val budgetDiffView = ui.text("", 12f, false, ProfileUi.MUTED)
        body.addView(budgetDiffView)

        fun updateBudgetComparison(rawText: String) {
            val entered = rawText.trim().toLongOrNull()
            val stopCost = stop?.cost ?: 0L
            if (entered == null) {
                budgetDiffView.text = if (existing != null) "Đã ghi nhận ngày ${existing.date}. Lưu sẽ cập nhật khoản cũ, không cộng trùng."
                    else "Dự kiến: ${TripDates.money(stopCost)} · Chỉ cộng vào thực tế khi bạn xác nhận."
                budgetDiffView.setTextColor(ProfileUi.MUTED)
            } else {
                if (stopCost > 0) {
                    when {
                        entered == stopCost -> {
                            budgetDiffView.text = "✓ Bằng đúng chi phí dự kiến ban đầu (${TripDates.money(stopCost)})"
                            budgetDiffView.setTextColor(ProfileUi.TEAL)
                        }
                        entered < stopCost -> {
                            budgetDiffView.text = "🟢 Tiết kiệm hơn dự toán: -${TripDates.money(stopCost - entered)}"
                            budgetDiffView.setTextColor(0xFF2E7D32.toInt())
                        }
                        else -> {
                            budgetDiffView.text = "🟠 Vượt dự toán ban đầu: +${TripDates.money(entered - stopCost)}"
                            budgetDiffView.setTextColor(0xFFD84315.toInt())
                        }
                    }
                } else {
                    if (entered == 0L) {
                        budgetDiffView.text = "✓ Không phát sinh chi phí cho địa điểm này"
                        budgetDiffView.setTextColor(ProfileUi.TEAL)
                    } else {
                        budgetDiffView.text = "Khoản chi phát sinh mới: ${TripDates.money(entered)}"
                        budgetDiffView.setTextColor(ProfileUi.INK)
                    }
                }
            }
        }
        updateBudgetComparison(amount.text.toString())
        amount.doAfterTextChanged {
            error.visibility = View.GONE
            updateBudgetComparison(it?.toString().orEmpty())
        }

        ui.addGap(body, 14)

        // --- 4. Ghi chú (không bắt buộc) ---
        body.addView(ui.text("Ghi chú (không bắt buộc)", 13f, true))
        ui.addGap(body, 6)
        note = EditText(context).apply {
            id = R.id.trip_visit_note
            hint = "Ví dụ: Vé tham quan, gửi xe, quà lưu niệm…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(InputFilter.LengthFilter(300))
            textSize = 14f
            minHeight = ui.dp(56)
            maxLines = 3
            background = ui.rounded(ProfileUi.PALE, 12, 0xFFD8E5E3.toInt())
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
            setText(state?.getString("note") ?: existing?.note.orEmpty())
        }
        body.addView(note)

        error = ui.text("", 12f, color = 0xFFB34838.toInt()).apply {
            id = R.id.trip_visit_error
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        body.addView(error)
        ui.addGap(body, 18)

        // --- 5. Nút hành động trực quan ---
        val saveAction = ui.action(if (visited) "Lưu thay đổi" else "Xác nhận & lưu chi phí") { persist(false, false) }.apply {
            id = R.id.trip_visit_save
        }
        saveButton = saveAction
        body.addView(saveAction)

        fun secondary(idValue: Int, label: String, action: () -> Unit): TextView {
            ui.addGap(body, 8)
            val view = ui.text(label, 14f, true, ProfileUi.TEAL).apply {
                id = idValue
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(48)
                setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
                background = ui.rounded(ProfileUi.PALE, 12)
                isFocusable = true
                setOnClickListener { action() }
            }
            body.addView(view)
            return view
        }

        freeButton = secondary(R.id.trip_visit_free, "Không tốn phí (0 ₫)") { persist(true, false) }
        laterButton = if (existing == null) {
            secondary(R.id.trip_visit_later, "Đã tham quan, nhập chi phí sau") { persist(false, true) }
        } else null
        if (visited && trip != null && isOngoing(trip)) {
            unmarkButton = secondary(R.id.trip_visit_unmark, "Bỏ đánh dấu đã tham quan") {
                if (saved || saving) return@secondary
                androidx.appcompat.app.AlertDialog.Builder(context)
                    .setTitle("Bỏ đánh dấu đã tham quan?")
                    .setMessage("Chi phí đã ghi nhận vẫn được giữ lại. Bạn có thể sửa hoặc xóa riêng trong tab Ngân sách.")
                    .setNegativeButton("Hủy", null)
                    .setPositiveButton("Bỏ đánh dấu") { _, _ ->
                        if (saved || saving) return@setPositiveButton
                        setActionsEnabled(false)
                        saving = true
                        tripRepository.setVisitedAsync(tripId, stopId, false, null) { result ->
                            saving = false
                            if (!isAdded || activity?.isFinishing == true || activity?.isDestroyed == true) return@setVisitedAsync
                            val currentRepo = TripRepository.from(requireContext())
                            if (!currentRepo.isScopeCurrent() || boundScopeKey != currentRepo.storageScopeKey) {
                                dismissAllowingStateLoss()
                                return@setVisitedAsync
                            }
                            when (result) {
                                is TripRepository.RemoteOpResult.Success ->
                                    finishSave("Đã bỏ đánh dấu · Chi phí vẫn được giữ lại")
                                is TripRepository.RemoteOpResult.Error -> {
                                    setActionsEnabled(true)
                                    showError(result.message)
                                }
                            }
                        }
                    }.show()
            }
        }
        ui.addGap(body, 8)
        return root
    }

    override fun onStart() {
        super.onStart()
        val repo = TripRepository.from(requireContext())
        if (!repo.isScopeCurrent() || (boundScopeKey != null && boundScopeKey != repo.storageScopeKey)) {
            dismissAllowingStateLoss()
            return
        }
        val sheet = dialog as? BottomSheetDialog ?: return
        sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.background = ColorDrawable(Color.TRANSPARENT)
        sheet.behavior.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        val root = requireView()
        val ui = ProfileUi(requireActivity() as androidx.appcompat.app.AppCompatActivity)
        ViewCompat.setOnApplyWindowInsetsListener(root) { target, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val status = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val height = resources.displayMetrics.heightPixels - maxOf(nav.bottom, ime.bottom) - status.top
            target.layoutParams = target.layoutParams.apply { this.height = minOf(ui.dp(760), (height * .92f).toInt()) }
            target.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12) + if (ime.bottom > 0) 0 else nav.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::amount.isInitialized) outState.putString("amount", amount.text.toString())
        if (::note.isInitialized) outState.putString("note", note.text.toString())
        outState.putString("selected_date_iso", selectedDateIso)
        outState.putString("bound_scope_key", boundScopeKey)
        super.onSaveInstanceState(outState)
    }

    private fun isOngoing(trip: ManualTrip): Boolean =
        trip.endedOn == null && TripHistoryData.today() in trip.startDate..trip.endDate

    private fun persist(free: Boolean, later: Boolean) {
        if (saved || saving) return
        val context = requireContext()
        val tripId = requireArguments().getString("trip_id").orEmpty()
        val stopId = requireArguments().getString("stop_id").orEmpty()
        val tripRepository = TripRepository.from(context)
        val trip = tripRepository.resolveTrip(tripId)
        val stop = trip?.stops?.find { it.id == stopId }
        val visited = stopId in tripRepository.visitedIds(tripId)
        if (trip == null || stop == null) {
            showError("Địa điểm không còn trong chuyến đi. Vui lòng mở lại lịch trình.")
            return
        }
        if (TripHistoryData.today() < trip.startDate || (!isOngoing(trip) && !visited)) {
            showError("Chỉ xác nhận tham quan khi chuyến đi đang diễn ra.")
            return
        }
        val finalDateFormatted = TripDates.label(selectedDateIso).ifBlank {
            SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
        }
        if (!later) {
            val value = if (free) 0L else amount.text.toString().trim().toLongOrNull()
            if (value == null || value !in 0..TripExpenses.MAX_AMOUNT) {
                showError("Vui lòng nhập số tiền hợp lệ, hoặc chọn nhập chi phí sau.")
                amount.requestFocus()
                return
            }
            setActionsEnabled(false)
            saving = true
            tripRepository.recordVisitAsync(
                tripId = tripId,
                stopId = stopId,
                visitDate = selectedDateIso,
                expense = ExpenseItem(stop.title, value, finalDateFormatted, stopId = stopId, note = note.text.toString().trim())
            ) { result ->
                saving = false
                if (!isAdded || activity?.isFinishing == true || activity?.isDestroyed == true) return@recordVisitAsync
                val currentRepo = TripRepository.from(requireContext())
                if (!currentRepo.isScopeCurrent() || boundScopeKey != currentRepo.storageScopeKey) {
                    dismissAllowingStateLoss()
                    return@recordVisitAsync
                }
                when (result) {
                    is TripRepository.RemoteOpResult.Success -> {
                        finishSave("Đã lưu · Chi tiêu thực tế đã cập nhật")
                    }
                    is TripRepository.RemoteOpResult.Error -> {
                        setActionsEnabled(true)
                        showError(result.message)
                    }
                }
            }
        } else {
            setActionsEnabled(false)
            saving = true
            tripRepository.setVisitedAsync(tripId, stopId, true, selectedDateIso) { result ->
                saving = false
                if (!isAdded || activity?.isFinishing == true || activity?.isDestroyed == true) return@setVisitedAsync
                val currentRepo = TripRepository.from(requireContext())
                if (!currentRepo.isScopeCurrent() || boundScopeKey != currentRepo.storageScopeKey) {
                    dismissAllowingStateLoss()
                    return@setVisitedAsync
                }
                when (result) {
                    is TripRepository.RemoteOpResult.Success -> {
                        finishSave("Đã tham quan · Bạn có thể bổ sung chi phí sau")
                    }
                    is TripRepository.RemoteOpResult.Error -> {
                        setActionsEnabled(true)
                        showError(result.message)
                    }
                }
            }
        }
    }

    private fun setActionsEnabled(enabled: Boolean) {
        saveButton?.isEnabled = enabled
        freeButton?.isEnabled = enabled
        laterButton?.isEnabled = enabled
        unmarkButton?.isEnabled = enabled
        val alpha = if (enabled) 1f else 0.55f
        saveButton?.alpha = alpha
        freeButton?.alpha = alpha
        laterButton?.alpha = alpha
        unmarkButton?.alpha = alpha
    }

    private fun showError(message: String) {
        error.text = message
        error.visibility = View.VISIBLE
        error.announceForAccessibility(message)
    }

    private fun finishSave(message: String) {
        saved = true
        parentFragmentManager.setFragmentResult(RESULT, Bundle().apply { putString("message", message) })
        dismiss()
    }
}
