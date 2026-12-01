package com.example.travelmate.ui.admin

import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminPlace
import com.example.travelmate.data.remote.AdminPlaceApiException
import com.example.travelmate.data.remote.AdminPlaceDraft
import com.example.travelmate.data.remote.AdminPlaceErrorReason
import com.example.travelmate.data.remote.AdminPlaceValidationError
import com.example.travelmate.data.remote.AdminPlaceValidationResult
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.example.travelmate.ui.destination.catalogCategoryLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

class AdminPlaceFormActivity : VerifiedAdminActivity() {
    private val placeId: String? by lazy { intent.getStringExtra(EXTRA_PLACE_ID) }
    private var form: Form? = null
    private var job: Job? = null
    private var awaitingServer = false
    private var outcomeUnknown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        outcomeUnknown = savedInstanceState?.getBoolean(STATE_OUTCOME_UNKNOWN) == true
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_OUTCOME_UNKNOWN, awaitingServer || outcomeUnknown)
    }

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_place_form)
        findViewById<View>(R.id.btn_admin_place_form_back).setOnClickListener { finish() }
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

    override fun renderOverview(overview: AdminOverview) {
        val id = placeId
        if (id == null) renderForm(null) else loadPlace(id)
    }

    private fun loadPlace(id: String) {
        if (!checkScope()) return
        job?.cancel()
        form = null
        outcomeUnknown = false
        showLoadStatus(R.string.admin_place_form_loading)
        job = lifecycleScope.launch {
            try {
                val place = testSource?.places?.get?.invoke(boundIdentity, id) ?: gateway.getPlace(boundIdentity, id)
                ensureActive()
                if (checkScope()) renderForm(place)
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    val notFound = (error as? AdminPlaceApiException)?.reason == AdminPlaceErrorReason.NOT_FOUND
                    showLoadStatus(if (notFound) R.string.admin_place_error_not_found else R.string.admin_place_form_load_error,
                        retry = if (notFound) null else id)
                }
            }
        }
    }

    private fun showLoadStatus(@StringRes message: Int, retry: String? = null) {
        content.removeAllViews()
        content.addView(card().apply {
            addView(text(getString(message)).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE })
            if (retry != null) addView(placeButton(R.string.admin_overview_retry) { loadPlace(retry) })
        })
    }

    private fun renderForm(place: AdminPlace?) {
        val fields = card()
        val inputs = linkedMapOf<Int, AppCompatEditText>()
        val enterText = InputType.TYPE_CLASS_TEXT
        val enterUrl = enterText or InputType.TYPE_TEXT_VARIATION_URI
        val enterCoordinate = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        fun addField(viewId: Int, @StringRes label: Int, @StringRes hint: Int, value: String? = null,
            input: Int = enterText, multiline: Boolean = false): AppCompatEditText {
            fields.addView(text(getString(label), bold = true).apply {
                labelFor = viewId
                setPadding(0, dp(10), 0, dp(4))
            })
            return AppCompatEditText(this).apply {
                id = viewId
                setSingleLine(!multiline)
                inputType = input
                minLines = if (multiline) 3 else 1
                imeOptions = if (multiline) EditorInfo.IME_ACTION_NONE else EditorInfo.IME_ACTION_NEXT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                }
                minHeight = dp(48)
                setHint(hint)
                setText(value)
                setBackgroundResource(R.drawable.bg_admin_input_field)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isSaveEnabled = false
                isSaveFromParentEnabled = false
                fields.addView(this, LinearLayout.LayoutParams(-1, -2))
                inputs[viewId] = this
            }
        }
        val idField = addField(R.id.et_admin_place_id, R.string.admin_place_field_id_label, R.string.admin_place_field_id_hint, place?.id)
        if (place != null) {
            idField.keyListener = null
            idField.isFocusable = false
            idField.isFocusableInTouchMode = false
            idField.isLongClickable = false
        }
        addField(R.id.et_admin_place_name, R.string.admin_place_field_name_label, R.string.admin_place_field_name_hint, place?.name,
            enterText or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        addField(R.id.et_admin_place_description, R.string.admin_place_field_desc_label, R.string.admin_place_field_desc_hint, place?.description,
            enterText or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiline = true)
        fields.addView(text(getString(R.string.admin_place_field_category_label), bold = true).apply {
            setPadding(0, dp(12), 0, 0)
        })
        val categories = RadioGroup(this).apply {
            id = R.id.rg_admin_place_category
            orientation = LinearLayout.VERTICAL
            CATEGORY_IDS.forEachIndexed { index, id ->
                addView(AppCompatRadioButton(this@AdminPlaceFormActivity).apply {
                    this.id = id
                    text = catalogCategoryLabel(AdminPlaceDraft.CANONICAL_CATEGORIES[index])
                    minHeight = dp(48)
                })
            }
            val selected = AdminPlaceDraft.CANONICAL_CATEGORIES.indexOf(place?.category)
            if (selected >= 0) check(CATEGORY_IDS[selected])
        }
        fields.addView(categories)
        addField(R.id.et_admin_place_region_id, R.string.admin_place_field_region_id_label, R.string.admin_place_field_region_id_hint, place?.regionId)
        addField(R.id.et_admin_place_region_name, R.string.admin_place_field_region_name_label, R.string.admin_place_field_region_name_hint, place?.regionName)
        addField(R.id.et_admin_place_country_code, R.string.admin_place_field_country_label, R.string.admin_place_field_country_hint, place?.countryCode ?: "VN",
            enterText or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        addField(R.id.et_admin_place_latitude, R.string.admin_place_field_lat_label, R.string.admin_place_field_lat_hint, place?.latitude?.toString(), enterCoordinate)
        addField(R.id.et_admin_place_longitude, R.string.admin_place_field_lng_label, R.string.admin_place_field_lng_hint, place?.longitude?.toString(), enterCoordinate)
        addField(R.id.et_admin_place_source_url, R.string.admin_place_field_source_url_label, R.string.admin_place_field_https_hint, place?.sourceUrl, enterUrl)
        addField(R.id.et_admin_place_verified_on, R.string.admin_place_field_verified_on_label, R.string.admin_place_field_verified_on_hint, place?.verifiedOn)
        fields.addView(text(getString(R.string.admin_place_image_section_title), bold = true).apply { setPadding(0, dp(20), 0, 0) })
        addField(R.id.et_admin_place_image_url, R.string.admin_place_field_image_url_label, R.string.admin_place_field_https_hint, place?.imageUrl, enterUrl)
        addField(R.id.et_admin_place_image_source_url, R.string.admin_place_field_image_source_url_label, R.string.admin_place_field_https_hint, place?.imageSourceUrl, enterUrl)
        addField(R.id.et_admin_place_image_credit, R.string.admin_place_field_image_credit_label, R.string.admin_place_field_image_credit_hint, place?.imageCredit)
        addField(R.id.et_admin_place_image_license, R.string.admin_place_field_image_license_label, R.string.admin_place_field_image_license_hint, place?.imageLicense)

        val conflict = card().apply {
            id = R.id.layout_admin_place_conflict
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(text(getString(R.string.admin_place_conflict_message)).apply { id = R.id.tv_admin_place_conflict_message })
            addView(placeButton(R.string.admin_place_reload_latest, R.id.btn_admin_place_reload_latest) {
                placeId?.let(::loadPlace)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        val error = text("").apply {
            id = R.id.tv_admin_place_form_error
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val pending = text(getString(R.string.admin_place_form_pending)).apply {
            id = R.id.layout_admin_place_form_pending
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        val submit = placeButton(if (place == null) R.string.admin_place_form_submit_create else R.string.admin_place_form_submit_save,
            R.id.btn_admin_place_form_submit, primary = true, onClick = ::submit).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(16) }
        }
        val current = Form(inputs, categories, conflict, error, pending, submit, place?.version)
        content.removeAllViews()
        for (view in listOf(conflict, fields, error, pending, submit)) content.addView(view)
        form = current
        if (outcomeUnknown) current.showError(R.string.admin_place_error_outcome_unknown)
    }

    private fun submit() {
        val current = form ?: return
        if (awaitingServer || current.conflict.visibility == View.VISIBLE || !checkScope()) return
        WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
        val categoryIndex = CATEGORY_IDS.indexOf(current.categories.checkedRadioButtonId)
        val result = AdminPlaceDraft.validate(
            id = current.value(R.id.et_admin_place_id).takeIf { placeId == null },
            name = current.value(R.id.et_admin_place_name),
            description = current.value(R.id.et_admin_place_description),
            category = AdminPlaceDraft.CANONICAL_CATEGORIES.getOrNull(categoryIndex).orEmpty(),
            regionId = current.value(R.id.et_admin_place_region_id),
            regionName = current.value(R.id.et_admin_place_region_name),
            countryCode = current.value(R.id.et_admin_place_country_code),
            latitudeRaw = current.value(R.id.et_admin_place_latitude),
            longitudeRaw = current.value(R.id.et_admin_place_longitude),
            sourceUrl = current.value(R.id.et_admin_place_source_url),
            verifiedOn = current.value(R.id.et_admin_place_verified_on),
            imageUrl = current.value(R.id.et_admin_place_image_url),
            imageSourceUrl = current.value(R.id.et_admin_place_image_source_url),
            imageCredit = current.value(R.id.et_admin_place_image_credit),
            imageLicense = current.value(R.id.et_admin_place_image_license),
            allowId = placeId == null
        )
        when (result) {
            is AdminPlaceValidationResult.Invalid -> current.showError(validationMessage(result.error))
            is AdminPlaceValidationResult.Valid -> save(current, result.draft)
        }
    }

    private fun save(current: Form, draft: AdminPlaceDraft) {
        val id = placeId
        val version = current.version
        if (id != null && version == null) return
        awaitingServer = true
        outcomeUnknown = false
        current.error.visibility = View.GONE
        current.setPending(true)
        job = lifecycleScope.launch {
            try {
                if (id == null) {
                    testSource?.places?.create?.invoke(boundIdentity, draft) ?: gateway.createPlace(boundIdentity, draft)
                } else {
                    val expectedVersion = requireNotNull(version)
                    testSource?.places?.update?.invoke(boundIdentity, id, expectedVersion, draft)
                        ?: gateway.updatePlace(boundIdentity, id, expectedVersion, draft)
                }
                ensureActive()
                if (checkScope()) {
                    Toast.makeText(this@AdminPlaceFormActivity, R.string.admin_place_save_success, Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) {
                    awaitingServer = false
                    showRejected(error)
                }
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    when ((error as? AdminPlaceApiException)?.reason) {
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
            } finally {
                if (form === current) {
                    awaitingServer = false
                    current.setPending(false)
                }
            }
        }
    }

    override fun clearSensitiveViews() {
        if (awaitingServer) outcomeUnknown = true
        awaitingServer = false
        job?.cancel()
        job = null
        form = null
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
    }

    private class Form(
        val inputs: Map<Int, AppCompatEditText>,
        val categories: RadioGroup,
        val conflict: View,
        val error: TextView,
        val pending: View,
        val submit: AppCompatButton,
        val version: String?
    ) {
        fun value(id: Int) = inputs.getValue(id).text?.toString().orEmpty()

        fun showError(@StringRes message: Int) {
            error.setText(message)
            error.visibility = View.VISIBLE
        }

        fun setPending(active: Boolean) {
            pending.visibility = if (active) View.VISIBLE else View.GONE
            inputs.values.forEach { it.isEnabled = !active }
            for (index in 0 until categories.childCount) categories.getChildAt(index).isEnabled = !active
            submit.isEnabled = !active && conflict.visibility != View.VISIBLE
        }
    }

    companion object {
        internal const val EXTRA_PLACE_ID = "admin_place_id"
        private const val STATE_OUTCOME_UNKNOWN = "admin_place_outcome_unknown"
        private val CATEGORY_IDS = listOf(R.id.rb_admin_place_cat_beach, R.id.rb_admin_place_cat_nature,
            R.id.rb_admin_place_cat_food, R.id.rb_admin_place_cat_culture)
    }
}
