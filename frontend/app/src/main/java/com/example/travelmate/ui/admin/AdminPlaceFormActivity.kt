package com.example.travelmate.ui.admin

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminPlace
import com.example.travelmate.data.remote.AdminPlaceApiException
import com.example.travelmate.data.remote.AdminPlaceDraft
import com.example.travelmate.data.remote.AdminPlaceErrorReason
import com.example.travelmate.data.remote.AdminPlaceImage
import com.example.travelmate.data.remote.AdminPlaceValidationError
import com.example.travelmate.data.remote.AdminPlaceValidationResult
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.ReferenceBudgetJson
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_INK
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.example.travelmate.ui.destination.catalogCategoryLabel
import com.example.travelmate.ui.trip.TripImages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class AdminPlaceFormActivity : VerifiedAdminActivity() {
    private val placeId: String? by lazy { intent.getStringExtra(EXTRA_PLACE_ID) }
    private var form: Form? = null
    private var job: Job? = null
    private var awaitingServer = false
    private var writingPlace = false
    private var outcomeUnknown = false
    private var preparingImage = false
    private var pickerOpen = false
    private var pickedImage: Uri? = null
    private var pickerDraft: PickerDraft? = null
    private var keepPickerDraft = false
    private var imageDialog: AlertDialog? = null

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent(), ::acceptPickedImage)

    @VisibleForTesting
    internal fun acceptPickedImage(uri: Uri?) {
        if (!checkScope() || (!pickerOpen && testSource == null)) return
        pickerOpen = false
        pickedImage = uri
        form?.let { current ->
            keepPickerDraft = false
            pickerDraft = null
            consumePickedImage(current)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        outcomeUnknown = savedInstanceState?.getBoolean(STATE_OUTCOME_UNKNOWN) == true
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = exitForm()
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_OUTCOME_UNKNOWN, writingPlace || outcomeUnknown)
    }

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_place_form)
        findViewById<View>(R.id.btn_admin_place_form_back).setOnClickListener { exitForm() }
        if (placeId != null) findViewById<TextView>(R.id.tv_admin_place_form_title).setText(R.string.admin_place_form_edit_title)
        return findViewById<LinearLayout>(R.id.admin_place_form_content).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            }
        }
    }

    override fun renderOverview(overview: AdminOverview) = loadPlace(placeId)

    private fun loadPlace(id: String?) {
        if (!checkScope()) return
        job?.cancel()
        form = null
        showLoadStatus(R.string.admin_place_form_loading, loading = true)
        job = lifecycleScope.launch {
            try {
                val place = id?.let { testSource?.places?.get?.invoke(boundIdentity, it) ?: gateway.getPlace(boundIdentity, it) }
                val choices = if (testSource == null) gateway.listCategories(boundIdentity)
                    .filter { !it.isHidden || it.code == place?.category }.map { it.code to it.name }
                    else AdminPlaceDraft.CANONICAL_CATEGORIES.map { it to catalogCategoryLabel(it) }
                ensureActive()
                if (checkScope()) renderForm(place, choices)
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    val notFound = (error as? AdminPlaceApiException)?.reason == AdminPlaceErrorReason.NOT_FOUND
                    showLoadStatus(
                        if (notFound) R.string.admin_place_error_not_found else R.string.admin_place_form_load_error,
                        retry = !notFound
                    )
                }
            }
        }
    }

    private fun showLoadStatus(@StringRes message: Int, loading: Boolean = false, retry: Boolean = false) {
        content.removeAllViews()
        content.addView(card(paddingDp = 16).apply {
            addView(row().apply {
                if (loading) addView(adminProgressIndicator())
                addView(text(getString(message), 14f, if (loading) MUTED else DANGER_INK).apply {
                    if (!loading) adminStartIcon(this, R.drawable.ic_admin_info, tint = DANGER_INK)
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
            })
            if (retry) {
                addView(
                    adminActionButton(
                        label = R.string.admin_overview_retry,
                        tone = AdminButtonTone.SECONDARY
                    ) { loadPlace(placeId) }.apply {
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
                    }
                )
            }
        })
    }

    private fun renderForm(place: AdminPlace?, choices: List<Pair<String, String>>) {
        val restored = pickerDraft
        val retained = restored?.takeIf { it.version == place?.version }
        if (restored != null && retained == null) clearEditor()
        if (!pickerOpen) {
            keepPickerDraft = false
            pickerDraft = null
        }
        val inputs = linkedMapOf<Int, AppCompatEditText>()
        val enterText = InputType.TYPE_CLASS_TEXT
        val enterUrl = enterText or InputType.TYPE_TEXT_VARIATION_URI
        val enterCoordinate = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED

        fun LinearLayout.addField(
            viewId: Int,
            @StringRes label: Int,
            @StringRes hint: Int,
            value: String? = null,
            input: Int = enterText,
            multiline: Boolean = false,
            isDone: Boolean = false,
            readOnly: Boolean = false,
            wrapSingleLine: Boolean = false
        ): AppCompatEditText {
            addView(text(getString(label), 12.5f, INK, bold = true).apply {
                labelFor = viewId
                setPadding(0, dp(8), 0, dp(6))
            })
            return AppCompatEditText(this@AdminPlaceFormActivity).apply {
                id = viewId
                setSingleLine(!multiline)
                inputType = input
                if (multiline) {
                    minLines = 3
                    gravity = Gravity.TOP or Gravity.START
                } else {
                    minLines = 1
                    if (wrapSingleLine) {
                        // Keep a Next action for this single-line value, but wrap its display.
                        setHorizontallyScrolling(false)
                        maxLines = Int.MAX_VALUE
                    }
                }
                imeOptions = when {
                    multiline -> EditorInfo.IME_ACTION_NONE
                    isDone -> EditorInfo.IME_ACTION_DONE
                    else -> EditorInfo.IME_ACTION_NEXT
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                }
                setHint(hint)
                setText(value)
                if (readOnly) {
                    keyListener = null
                    isFocusable = false
                    isFocusableInTouchMode = false
                    isLongClickable = false
                }
                adminInputAppearance(this, readOnly = readOnly)
                if (multiline) minHeight = dp(90)
                isSaveEnabled = false
                isSaveFromParentEnabled = false
                this@addField.addView(this, LinearLayout.LayoutParams(-1, -2))
                inputs[viewId] = this
            }
        }

        val basicCard = adminSection(title = getString(R.string.admin_place_section_basic_title), paddingDp = 16).apply {
            addField(
                viewId = R.id.et_admin_place_name,
                label = R.string.admin_place_field_name_label,
                hint = R.string.admin_place_field_name_hint,
                value = place?.name,
                input = enterText or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            )
            addField(
                viewId = R.id.et_admin_place_description,
                label = R.string.admin_place_field_desc_label,
                hint = R.string.admin_place_field_desc_hint,
                value = place?.description,
                input = enterText or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                multiline = true
            )
            addField(
                viewId = R.id.et_admin_place_id,
                label = R.string.admin_place_field_id_label,
                hint = R.string.admin_place_field_id_hint,
                value = place?.id,
                readOnly = place != null
            )
            if (place != null) {
                addView(text(getString(R.string.admin_place_form_id_locked_note), 12f, MUTED).apply {
                    setPadding(0, dp(4), 0, 0)
                })
            }
        }
        val categoryCard = adminSection(
            title = getString(R.string.admin_place_field_category_label),
            icon = R.drawable.ic_filter
        )
        val categories = RadioGroup(this).apply {
            id = R.id.rg_admin_place_category
            orientation = LinearLayout.VERTICAL
            choices.forEach { (code, label) ->
                val viewId = CATEGORY_IDS.getOrNull(AdminPlaceDraft.CANONICAL_CATEGORIES.indexOf(code)) ?: View.generateViewId()
                addView(adminRadioCard(viewId, label).apply { tag = code })
                if (code == place?.category) check(viewId)
            }
        }
        categoryCard.addView(categories)

        val visitCard = adminSection(
            title = getString(R.string.admin_place_visit_section),
            description = getString(R.string.admin_place_visit_help),
            icon = R.drawable.ic_calendar
        ).apply {
            addField(R.id.et_admin_place_suggested_visit_time, R.string.dc_best_time_label,
                R.string.admin_place_visit_time_hint, place?.suggestedVisitTime, wrapSingleLine = true)
            addField(R.id.et_admin_place_suggested_duration, R.string.detail_duration_label,
                R.string.admin_place_duration_hint, place?.suggestedDuration, wrapSingleLine = true)
        }
        val budgetCard = adminSection(
            title = getString(R.string.detail_budget_label),
            description = getString(R.string.admin_place_budget_help),
            icon = R.drawable.ic_wallet
        ).apply {
            val estimate = place?.referenceBudget
            addField(R.id.et_admin_place_budget_min, R.string.admin_place_budget_min, R.string.admin_place_budget_min_hint,
                estimate?.minVndPerPerson?.toString(), InputType.TYPE_CLASS_NUMBER)
            addField(R.id.et_admin_place_budget_max, R.string.admin_place_budget_max, R.string.admin_place_budget_max_hint,
                estimate?.maxVndPerPerson?.toString(), InputType.TYPE_CLASS_NUMBER)
            addField(R.id.et_admin_place_budget_includes, R.string.admin_place_budget_includes, R.string.admin_place_budget_scope_hint,
                estimate?.includes)
        }
        val locationCard = adminSection(
            title = getString(R.string.admin_place_section_location_title),
            description = getString(R.string.admin_place_section_location_desc),
            icon = R.drawable.ic_map_pin
        ).apply {
            addField(R.id.et_admin_place_region_id, R.string.admin_place_field_region_id_label, R.string.admin_place_field_region_id_hint, place?.regionId)
            addField(R.id.et_admin_place_region_name, R.string.admin_place_field_region_name_label, R.string.admin_place_field_region_name_hint, place?.regionName)
            addField(
                viewId = R.id.et_admin_place_country_code,
                label = R.string.admin_place_field_country_label,
                hint = R.string.admin_place_field_country_hint,
                value = place?.countryCode ?: "VN",
                input = enterText or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            )
            addField(R.id.et_admin_place_latitude, R.string.admin_place_field_lat_label, R.string.admin_place_field_lat_hint, place?.latitude?.toString(), enterCoordinate)
            addField(R.id.et_admin_place_longitude, R.string.admin_place_field_lng_label, R.string.admin_place_field_lng_hint, place?.longitude?.toString(), enterCoordinate)
        }

        val verifyCard = adminSection(
            title = getString(R.string.admin_place_section_verify_title),
            description = getString(R.string.admin_place_section_verify_desc),
            icon = R.drawable.ic_admin_shield
        ).apply {
            addField(R.id.et_admin_place_source_url, R.string.admin_place_field_source_url_label, R.string.admin_place_field_https_hint, place?.sourceUrl, enterUrl)
            addField(R.id.et_admin_place_verified_on, R.string.admin_place_field_verified_on_label, R.string.admin_place_field_verified_on_hint, place?.verifiedOn)
        }

        val preview = adminRecordPhoto().apply {
            id = R.id.iv_admin_place_image_preview
            contentDescription = getString(R.string.admin_place_image_preview_cd)
        }
        val imageStatus = text("", 13f, MUTED).apply {
            id = R.id.tv_admin_place_image_status
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val pickImage = adminActionButton(
            label = R.string.admin_place_image_pick,
            id = R.id.btn_admin_place_pick_image,
            startIconRes = R.drawable.ic_journal_gallery,
            onClick = ::openImagePicker
        )
        val removeImage = adminActionButton(
            label = R.string.admin_place_image_remove,
            id = R.id.btn_admin_place_remove_image,
            tone = AdminButtonTone.OUTLINE,
            onClick = ::confirmImageRemoval
        )
        val imageProgress = row().apply {
            id = R.id.layout_admin_place_image_uploading
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
            addView(adminProgressIndicator())
            addView(text(getString(R.string.admin_place_image_uploading), 13f, TEAL, semibold = true))
        }
        val imageCard = adminSection(title = getString(R.string.admin_place_section_image_title), paddingDp = 16).apply {
            addView(preview, LinearLayout.LayoutParams(-1, dp(160)))
            addView(imageStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(imageProgress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(pickImage, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(removeImage, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        val attributionCard = adminSection(
            title = getString(R.string.admin_place_attribution),
            description = getString(R.string.admin_place_attribution_desc),
            paddingDp = 16
        ).apply {
            addField(R.id.et_admin_place_image_source_url, R.string.admin_place_field_image_source_url_label, R.string.admin_place_field_https_hint, place?.imageSourceUrl, enterUrl)
            addField(R.id.et_admin_place_image_credit, R.string.admin_place_field_image_credit_label, R.string.admin_place_field_image_credit_hint, place?.imageCredit)
            addField(R.id.et_admin_place_image_license, R.string.admin_place_field_image_license_label, R.string.admin_place_field_image_license_hint, place?.imageLicense, isDone = true)
        }

        val conflict = card(paddingDp = 16).apply {
            id = R.id.layout_admin_place_conflict
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(
                adminCalloutText(
                    message = getString(R.string.admin_place_conflict_message),
                    iconRes = R.drawable.ic_admin_info,
                    textColor = INK,
                    iconTint = AMBER_INK,
                    bold = true
                ).apply { id = R.id.tv_admin_place_conflict_message }
            )
            addView(
                adminActionButton(
                    label = R.string.admin_place_reload_latest,
                    id = R.id.btn_admin_place_reload_latest,
                    tone = AdminButtonTone.WARNING
                ) {
                    if (checkScope()) {
                        outcomeUnknown = false
                        clearEditor()
                        placeId?.let(::loadPlace)
                    }
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
            )
        }
        val error = adminCalloutText(
            message = "",
            iconRes = R.drawable.ic_admin_info,
            textColor = DANGER_INK,
            iconTint = DANGER_INK,
            semibold = true
        ).apply {
            id = R.id.tv_admin_place_form_error
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundResource(R.drawable.bg_admin_danger_panel)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val pending = card(paddingDp = 14).apply {
            id = R.id.layout_admin_place_form_pending
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(row().apply {
                addView(adminProgressIndicator())
                addView(text(getString(R.string.admin_place_form_pending), 14f, TEAL, semibold = true))
            })
        }
        val submit = adminActionButton(
            label = if (place == null) R.string.admin_place_form_submit_create else R.string.admin_place_form_submit_save,
            id = R.id.btn_admin_place_form_submit,
            tone = AdminButtonTone.PRIMARY,
            onClick = ::submit
        ).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(16) }
        }
        val current = Form(inputs, categories, conflict, error, pending, submit, place?.version,
            preview, imageStatus, imageProgress, pickImage, removeImage, place,
            if (retained != null) retained.imageUrl else place?.imageUrl, retained?.localImage)
        retained?.let { draft ->
            draft.values.forEach { (id, value) ->
                if (id != R.id.et_admin_place_id || place == null) inputs.getValue(id).setText(value)
            }
            categories.clearCheck()
            draft.categoryCode?.let { code -> categories.findViewWithTag<View>(code)?.id?.let(categories::check) }
        }
        content.removeAllViews()
        val intro = adminRecordIntro(
            getString(if (place == null) R.string.admin_place_intro_create else R.string.admin_place_intro_edit),
            getString(R.string.admin_place_intro_desc)
        )
        for (view in listOf(conflict, intro, imageCard, basicCard, categoryCard, visitCard, budgetCard, locationCard, verifyCard, attributionCard, error, pending, submit)) {
            content.addView(view)
        }
        form = current
        renderImage(current)
        if (outcomeUnknown) current.showError(R.string.admin_place_error_outcome_unknown)
        if (restored != null && retained == null) {
            current.conflict.visibility = View.VISIBLE
            current.setPending(saving = false)
        }
        consumePickedImage(current)
        retained?.let { draft ->
            findViewById<View>(R.id.scroll_admin_place_form).apply { post { scrollTo(0, draft.scrollY) } }
        }
    }

    private fun openImagePicker() {
        val current = form ?: return
        if (!canChangeImage(current)) return
        pickerDraft = PickerDraft(current.version, current.imageUrl, current.localImage,
            current.inputs.mapValues { (_, input) -> input.text?.toString().orEmpty() },
            current.selectedCategory(), findViewById<View>(R.id.scroll_admin_place_form).scrollY)
        keepPickerDraft = true
        pickerOpen = true
        try {
            imagePicker.launch("image/*")
        } catch (_: ActivityNotFoundException) {
            clearEditor()
            current.imageStatus.setText(R.string.admin_place_image_picker_error)
        }
    }

    private fun canChangeImage(current: Form): Boolean =
        !awaitingServer && !preparingImage && !pickerOpen && current.conflict.visibility != View.VISIBLE && checkScope()

    private fun consumePickedImage(current: Form) {
        val uri = pickedImage.also { pickedImage = null } ?: return
        if (!canChangeImage(current)) return
        val app = applicationContext
        preparingImage = true
        current.imageStatus.setText(R.string.admin_place_image_preparing)
        current.setPending(saving = false, preparing = true)
        job = lifecycleScope.launch {
            try {
                val preview = withContext(Dispatchers.IO) {
                    val file = TripImages.prepareUploadFile(app, uri)
                    try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.file.path, bounds)
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 960) sample *= 2
                        BitmapFactory.decodeFile(file.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                            ?: throw IOException("Cannot decode selected image")
                    } finally {
                        file.cleanup()
                    }
                }
                if (form !== current || !checkScope()) return@launch
                if (current.hasImage) current.clearAttribution()
                current.imageUrl = null
                current.localImage = LocalImage(uri, preview)
                current.error.visibility = View.GONE
                renderImage(current)
            } catch (_: IOException) {
                ensureActive()
                if (form === current && checkScope()) current.imageStatus.setText(R.string.admin_place_image_prepare_error)
            } catch (_: SecurityException) {
                ensureActive()
                if (form === current && checkScope()) current.imageStatus.setText(R.string.admin_place_image_prepare_error)
            } finally {
                if (form === current) {
                    preparingImage = false
                    current.setPending(saving = false)
                }
            }
        }
    }

    private fun renderImage(current: Form) {
        TripImages.load(current.preview, current.imageUrl, R.drawable.bg_place_placeholder, 700)
        current.localImage?.let { current.preview.setImageBitmap(it.preview) }
        current.imageStatus.setText(when {
            current.localImage != null -> R.string.admin_place_image_selected_status
            current.imageUrl != null -> R.string.admin_place_image_existing_status
            else -> R.string.admin_place_image_empty_status
        })
        current.pickImage.setText(if (current.hasImage) R.string.admin_place_image_replace else R.string.admin_place_image_pick)
        current.removeImage.visibility = if (current.hasImage) View.VISIBLE else View.GONE
    }

    private fun confirmImageRemoval() {
        val current = form ?: return
        if (!canChangeImage(current) || !current.hasImage || imageDialog?.isShowing == true) return
        imageDialog = AlertDialog.Builder(this)
            .setTitle(R.string.admin_place_image_remove)
            .setMessage(R.string.admin_place_image_remove_message)
            .setNegativeButton(R.string.admin_create_user_cancel, null)
            .setPositiveButton(R.string.admin_place_image_remove) { _, _ ->
                if (form === current && canChangeImage(current)) {
                    current.localImage = null
                    current.imageUrl = null
                    current.clearAttribution()
                    renderImage(current)
                }
            }.show()
    }

    private fun exitForm() {
        if (awaitingServer || isFinishing || !checkScope()) return
        if (form?.localImage == null) {
            finish()
        } else if (imageDialog?.isShowing != true) {
            imageDialog = AlertDialog.Builder(this)
                .setTitle(R.string.admin_place_image_discard_title)
                .setMessage(R.string.admin_place_image_discard_message)
                .setNegativeButton(R.string.admin_create_user_cancel, null)
                .setPositiveButton(R.string.admin_place_image_discard) { _, _ ->
                    if (checkScope()) finish()
                }.show()
        }
    }

    private fun cleanupImage(publicId: String) {
        if (!hasBoundAdminIdentity()) return
        val admin = boundIdentity
        val source = testSource?.places
        val client = if (source == null) gateway else null
        // Cleanup is best-effort and uses the same admin identity. The API refuses
        // deletion if this asset is already referenced by any saved record.
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (source != null) source.deleteImage(admin, publicId)
                else client?.deletePlaceImage(admin, publicId)
            } catch (_: IOException) {
                // Do not replay later with another user's credentials.
            }
        }
    }

    private fun submit() {
        val current = form ?: return
        if (!canChangeImage(current)) return
        WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
        val result = AdminPlaceDraft.validate(
            id = current.value(R.id.et_admin_place_id).takeIf { placeId == null },
            name = current.value(R.id.et_admin_place_name),
            description = current.value(R.id.et_admin_place_description),
            category = current.selectedCategory().orEmpty(),
            regionId = current.value(R.id.et_admin_place_region_id),
            regionName = current.value(R.id.et_admin_place_region_name),
            countryCode = current.value(R.id.et_admin_place_country_code),
            latitudeRaw = current.value(R.id.et_admin_place_latitude),
            longitudeRaw = current.value(R.id.et_admin_place_longitude),
            sourceUrl = current.value(R.id.et_admin_place_source_url),
            verifiedOn = current.value(R.id.et_admin_place_verified_on),
            imageUrl = current.imageUrl,
            imageSourceUrl = current.value(R.id.et_admin_place_image_source_url),
            imageCredit = current.value(R.id.et_admin_place_image_credit),
            imageLicense = current.value(R.id.et_admin_place_image_license),
            allowId = placeId == null,
            allowExistingImageUrl = current.imageUrl != null,
            hasPendingImageUpload = current.localImage != null,
            existingPlace = current.original,
            suggestedVisitTime = current.changedValue(R.id.et_admin_place_suggested_visit_time, current.original?.suggestedVisitTime),
            suggestedDuration = current.changedValue(R.id.et_admin_place_suggested_duration, current.original?.suggestedDuration)
        )
        when (result) {
            is AdminPlaceValidationResult.Invalid -> current.showError(validationMessage(result.error))
            is AdminPlaceValidationResult.Valid -> {
                val change = ReferenceBudgetJson.fromInputs(
                    current.value(R.id.et_admin_place_budget_min),
                    current.value(R.id.et_admin_place_budget_max),
                    current.value(R.id.et_admin_place_budget_includes),
                    current.original?.referenceBudget
                )
                if (change == null) current.showError(R.string.admin_place_budget_error)
                else save(current, result.draft.copy(budgetChange = change))
            }
        }
    }

    private fun save(current: Form, draft: AdminPlaceDraft) {
        val id = placeId
        val version = current.version
        if (id != null && version == null) return
        awaitingServer = true
        outcomeUnknown = false
        current.error.visibility = View.GONE
        val admin = boundIdentity
        val source = testSource?.places
        val selectedImage = current.localImage
        val app = applicationContext
        current.setPending(saving = true, uploading = selectedImage != null)
        job = lifecycleScope.launch {
            var uploaded: AdminPlaceImage? = null
            var preparingUpload = true
            var writeStarted = false
            var writeRejected = false
            try {
                if (selectedImage != null) {
                    // Keep an in-flight upload receipt available for cleanup after onPause,
                    // but never start the place write after the editor has been cancelled.
                    val saveContext = coroutineContext
                    withContext(NonCancellable) {
                        val file = withContext(Dispatchers.IO) { TripImages.prepareUploadFile(app, selectedImage.uri) }
                        try {
                            saveContext.ensureActive()
                            if (form !== current || !checkScope()) return@withContext
                            preparingUpload = false
                            uploaded = source?.uploadImage?.invoke(admin, file.toMultipartFile())
                                ?: gateway.uploadPlaceImage(admin, file.toMultipartFile())
                        } finally {
                            withContext(Dispatchers.IO) { file.cleanup() }
                        }
                    }
                    ensureActive()
                    if (uploaded == null) return@launch
                }
                if (form !== current || !checkScope()) return@launch
                current.setPending(saving = true)
                val payload = uploaded?.let { draft.copy(imageUrl = it.url) } ?: draft
                writingPlace = true
                writeStarted = true
                if (id == null) {
                    source?.create?.invoke(admin, payload) ?: gateway.createPlace(admin, payload)
                } else {
                    val expectedVersion = requireNotNull(version)
                    source?.update?.invoke(admin, id, expectedVersion, payload)
                        ?: gateway.updatePlace(admin, id, expectedVersion, payload, existingPlace = current.original)
                }
                uploaded = null
                writingPlace = false
                ensureActive()
                if (checkScope()) {
                    Toast.makeText(this@AdminPlaceFormActivity, R.string.admin_place_save_success, Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (error: AdminRejectedException) {
                writeRejected = true
                ensureActive()
                if (form === current && checkScope()) {
                    writingPlace = false
                    showRejected(error)
                }
            } catch (error: IOException) {
                val reason = (error as? AdminPlaceApiException)?.reason
                writeRejected = reason == AdminPlaceErrorReason.VERSION_CONFLICT ||
                    reason == AdminPlaceErrorReason.DUPLICATE_ID || reason == AdminPlaceErrorReason.VALIDATION ||
                    reason == AdminPlaceErrorReason.NOT_FOUND
                ensureActive()
                if (form === current && checkScope()) {
                    if (!writeStarted) {
                        current.showError(if (preparingUpload) R.string.admin_place_image_prepare_error else R.string.admin_place_image_upload_error)
                        return@launch
                    }
                    when (reason) {
                        AdminPlaceErrorReason.VERSION_CONFLICT -> if (id != null) {
                            current.conflict.visibility = View.VISIBLE
                            val scroll = findViewById<View>(R.id.scroll_admin_place_form)
                            scroll.post { scroll.scrollTo(0, 0) }
                        } else current.showError(R.string.admin_place_error_unavailable)
                        AdminPlaceErrorReason.DUPLICATE_ID -> current.showError(R.string.admin_place_error_duplicate_id)
                        AdminPlaceErrorReason.VALIDATION -> current.showError(R.string.admin_place_error_validation)
                        AdminPlaceErrorReason.NOT_FOUND -> current.showError(R.string.admin_place_error_not_found)
                        else -> {
                            outcomeUnknown = true
                            current.showError(R.string.admin_place_error_outcome_unknown)
                        }
                    }
                }
            } catch (_: SecurityException) {
                ensureActive()
                if (form === current && checkScope()) current.showError(R.string.admin_place_image_prepare_error)
            } finally {
                // A canceled or timed-out write may still commit the URL after the request ends.
                if (!writeStarted || writeRejected) uploaded?.let { cleanupImage(it.publicId) }
                if (form === current) {
                    awaitingServer = false
                    writingPlace = false
                    current.setPending(saving = false)
                }
            }
        }
    }

    override fun onDestroy() {
        clearEditor()
        super.onDestroy()
    }

    override fun clearSensitiveViews() {
        imageDialog?.dismiss()
        imageDialog = null
        if (writingPlace) outcomeUnknown = true
        writingPlace = false
        awaitingServer = false
        preparingImage = false
        job?.cancel()
        job = null
        form = null
        if (!keepPickerDraft || isFinishing || !hasBoundAdminIdentity()) clearEditor()
    }

    private fun clearEditor() {
        keepPickerDraft = false
        pickerOpen = false
        pickerDraft = null
        pickedImage = null
    }

    @StringRes
    private fun validationMessage(error: AdminPlaceValidationError): Int = when (error) {
        AdminPlaceValidationError.INVALID_ID -> R.string.admin_place_error_id
        AdminPlaceValidationError.INVALID_NAME -> R.string.admin_place_error_name
        AdminPlaceValidationError.INVALID_DESCRIPTION -> R.string.admin_place_error_description
        AdminPlaceValidationError.INVALID_CATEGORY -> R.string.admin_place_error_category
        AdminPlaceValidationError.INVALID_REGION_ID -> R.string.admin_place_error_region_id
        AdminPlaceValidationError.INVALID_REGION_NAME -> R.string.admin_place_error_region_name
        AdminPlaceValidationError.INVALID_COUNTRY_CODE -> R.string.admin_place_error_country_code
        AdminPlaceValidationError.INVALID_COORDINATES -> R.string.admin_place_error_coordinates
        AdminPlaceValidationError.INVALID_SOURCE_URL -> R.string.admin_place_error_source_url
        AdminPlaceValidationError.INVALID_VERIFIED_ON -> R.string.admin_place_error_verified_on
        AdminPlaceValidationError.INCOMPLETE_IMAGE_ATTRIBUTION -> R.string.admin_place_error_image_incomplete
        AdminPlaceValidationError.INVALID_IMAGE_URL -> R.string.admin_place_error_image_url
        AdminPlaceValidationError.INVALID_IMAGE_SOURCE_URL -> R.string.admin_place_error_image_source_url
        AdminPlaceValidationError.INVALID_IMAGE_CREDIT -> R.string.admin_place_error_image_credit
        AdminPlaceValidationError.INVALID_IMAGE_LICENSE -> R.string.admin_place_error_image_license
        AdminPlaceValidationError.INVALID_SUGGESTED_VISIT_TIME -> R.string.admin_place_error_visit_time
        AdminPlaceValidationError.INVALID_SUGGESTED_DURATION -> R.string.admin_place_error_duration
    }

    private data class LocalImage(val uri: Uri, val preview: Bitmap)

    private data class PickerDraft(
        val version: String?,
        val imageUrl: String?,
        val localImage: LocalImage?,
        val values: Map<Int, String>,
        val categoryCode: String?,
        val scrollY: Int
    )

    private class Form(
        val inputs: Map<Int, AppCompatEditText>,
        val categories: RadioGroup,
        val conflict: View,
        val error: TextView,
        val pending: View,
        val submit: AppCompatButton,
        val version: String?,
        val preview: ImageView,
        val imageStatus: TextView,
        val imageProgress: View,
        val pickImage: AppCompatButton,
        val removeImage: AppCompatButton,
        val original: AdminPlace?,
        var imageUrl: String?,
        var localImage: LocalImage?
    ) {
        val hasImage: Boolean get() = imageUrl != null || localImage != null

        fun selectedCategory() = categories.findViewById<View>(categories.checkedRadioButtonId)?.tag as? String

        fun value(id: Int) = inputs.getValue(id).text?.toString().orEmpty()

        fun changedValue(id: Int, originalValue: String?) = value(id).takeUnless { it == originalValue.orEmpty() }

        fun clearAttribution() {
            inputs.getValue(R.id.et_admin_place_image_source_url).text?.clear()
            inputs.getValue(R.id.et_admin_place_image_credit).text?.clear()
            inputs.getValue(R.id.et_admin_place_image_license).text?.clear()
        }

        fun showError(@StringRes message: Int) {
            error.setText(message)
            error.visibility = View.VISIBLE
        }

        fun setPending(saving: Boolean, uploading: Boolean = false, preparing: Boolean = false) {
            imageProgress.visibility = if (uploading) View.VISIBLE else View.GONE
            pending.visibility = if (saving && !uploading) View.VISIBLE else View.GONE
            val active = saving || preparing
            inputs.values.forEach { it.isEnabled = !active }
            for (index in 0 until categories.childCount) categories.getChildAt(index).isEnabled = !active
            val enabled = !active && conflict.visibility != View.VISIBLE
            pickImage.isEnabled = enabled
            removeImage.isEnabled = enabled
            submit.isEnabled = enabled
            submit.alpha = if (enabled) 1f else 0.55f
        }
    }

    companion object {
        internal const val EXTRA_PLACE_ID = "admin_place_id"
        private const val STATE_OUTCOME_UNKNOWN = "admin_place_outcome_unknown"
        private val CATEGORY_IDS = listOf(R.id.rb_admin_place_cat_beach, R.id.rb_admin_place_cat_nature,
            R.id.rb_admin_place_cat_food, R.id.rb_admin_place_cat_culture)
    }
}
