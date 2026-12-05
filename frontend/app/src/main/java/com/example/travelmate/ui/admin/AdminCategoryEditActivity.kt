package com.example.travelmate.ui.admin

import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminCategory
import com.example.travelmate.data.remote.AdminCategoryApiException
import com.example.travelmate.data.remote.AdminCategoryDraft
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.adminCategoryCodePattern
import com.example.travelmate.data.remote.adminCategoryIcons
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.text
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

class AdminCategoryEditActivity : VerifiedAdminActivity() {
    private val code by lazy { intent.getStringExtra(EXTRA_CODE) }
    private var job: Job? = null
    private var dialog: AlertDialog? = null
    private var writing = false
    private var outcomeUnknown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        outcomeUnknown = savedInstanceState?.getBoolean(STATE_OUTCOME) == true
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!writing) finish() }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_OUTCOME, writing || outcomeUnknown)
    }

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_categories)
        findViewById<TextView>(R.id.tv_admin_categories_title).setText(if (code == null)
            R.string.admin_categories_add else R.string.admin_categories_edit)
        findViewById<View>(R.id.btn_admin_categories_back).setOnClickListener { if (!writing) finish() }
        return findViewById<LinearLayout>(R.id.admin_categories_content).apply {
            if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if (Build.VERSION.SDK_INT >= 30) importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
    }

    override fun renderOverview(overview: AdminOverview) { loadEditor() }

    private fun loadEditor() {
        val key = code
        if (key == null) { renderEditor(null); return }
        if (!adminCategoryCodePattern.matches(key)) { showStatus(R.string.admin_categories_invalid); return }
        job = lifecycleScope.launch {
            try {
                val category = gateway.getCategory(boundIdentity, key)
                ensureActive(); if (checkScope()) renderEditor(category)
            } catch (e: AdminRejectedException) {
                ensureActive(); if (checkScope()) showRejected(e)
            } catch (e: IOException) {
                ensureActive()
                if (checkScope()) {
                    val missing = (e as? AdminCategoryApiException)?.status == 404
                    showStatus(if (missing) R.string.admin_categories_missing else R.string.admin_overview_load_error, retry = !missing)
                }
            }
        }
    }

    private fun renderEditor(category: AdminCategory?) {
        content.removeAllViews()
        if (outcomeUnknown) {
            content.addView(card().apply {
                addView(text(getString(R.string.admin_categories_uncertain), 14f, DANGER_INK, bold = true))
            })
            if (category == null) return // return to the refreshed list to reconcile an unknown create
            outcomeUnknown = false // freshly fetched version makes subsequent edits safe
        }
        val panel = card()
        content.addView(panel)
        fun field(label: Int, limit: Int, value: String?, locked: Boolean = false, multi: Boolean = false): AppCompatEditText {
            val id = View.generateViewId()
            panel.addView(text(getString(label), 13f, MUTED, bold = true).apply {
                labelFor = id
                setPadding(0, dp(10), 0, dp(4))
            })
            return AppCompatEditText(this).apply {
                this.id = id
                setSingleLine(!multi)
                inputType = InputType.TYPE_CLASS_TEXT or if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
                if (multi) minLines = 3
                imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                filters = arrayOf(InputFilter.LengthFilter(limit))
                setText(value)
                isSaveEnabled = false
                if (locked) { keyListener = null; isFocusable = false }
                adminInputAppearance(this, readOnly = locked)
                panel.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val codeField = field(R.string.admin_categories_code, 64, category?.code, locked = category != null)
        if (category == null) panel.addView(text(getString(R.string.admin_categories_code_help), 12f, MUTED))
        val name = field(R.string.admin_categories_name, 80, category?.name)
        val description = field(R.string.admin_categories_description, 500, category?.description, multi = true)
        panel.addView(text(getString(R.string.admin_categories_icon), 13f, MUTED, bold = true).apply {
            setPadding(0, dp(12), 0, dp(4))
        })
        val options = resources.getStringArray(R.array.admin_category_icon_choices)
        val ids = adminCategoryIcons.map { View.generateViewId() }
        val icons = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            ids.forEachIndexed { index, id ->
                addView(adminRadioCard(id, options[index]).apply {
                    adminStartIcon(this, categoryIcon(adminCategoryIcons[index]), tint = TEAL)
                })
            }
            check(ids[adminCategoryIcons.indexOf(category?.icon ?: "star")])
        }
        panel.addView(icons)
        val preview = text("", 16f, INK, bold = true).apply { setPadding(0, dp(12), 0, dp(6)) }
        panel.addView(preview)
        fun selectedIcon() = adminCategoryIcons[ids.indexOf(icons.checkedRadioButtonId).coerceAtLeast(0)]
        fun updatePreview() {
            preview.text = name.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: getString(R.string.admin_categories_preview)
            adminStartIcon(preview, categoryIcon(selectedIcon()), tint = TEAL)
        }
        name.doAfterTextChanged { updatePreview() }
        icons.setOnCheckedChangeListener { _, _ -> updatePreview() }
        updatePreview()
        val error = text("", 14f, DANGER_INK, bold = true).apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        panel.addView(error)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(actions)
        val reload = adminActionButton(R.string.admin_overview_retry) { loadEditor() }.apply { visibility = View.GONE }
        panel.addView(reload)
        fun status(message: Int) { error.setText(message); error.visibility = View.VISIBLE }
        fun commit(action: suspend () -> Unit) {
            if (writing || !checkScope()) return
            writing = true
            actions.visibility = View.GONE
            status(R.string.admin_overview_loading)
            job = lifecycleScope.launch {
                try {
                    action()
                    ensureActive()
                    if (checkScope()) {
                        Toast.makeText(this@AdminCategoryEditActivity, R.string.admin_categories_saved, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                } catch (e: AdminRejectedException) {
                    ensureActive(); if (checkScope()) { writing = false; showRejected(e) }
                } catch (e: IOException) {
                    ensureActive()
                    if (checkScope()) {
                        val api = e as? AdminCategoryApiException
                        val message = when (api?.problem) {
                            "category_version_conflict" -> R.string.admin_categories_stale
                            "category_in_use" -> R.string.admin_categories_linked
                            "category_duplicate" -> R.string.admin_categories_duplicate
                            "category_protected" -> R.string.admin_categories_protected
                            else -> when (api?.status) {
                                400, 422 -> R.string.admin_categories_invalid
                                404 -> R.string.admin_categories_missing
                                else -> R.string.admin_categories_uncertain
                            }
                        }
                        status(message)
                        when (message) {
                            R.string.admin_categories_stale, R.string.admin_categories_linked -> reload.visibility = View.VISIBLE
                            R.string.admin_categories_uncertain -> {
                                outcomeUnknown = true
                                if (category != null) reload.visibility = View.VISIBLE
                            }
                            R.string.admin_categories_missing -> Unit
                            else -> actions.visibility = View.VISIBLE
                        }
                    }
                } finally { writing = false }
            }
        }
        actions.addView(adminActionButton(R.string.admin_categories_save, tone = AdminButtonTone.PRIMARY) {
            val draft = AdminCategoryDraft(codeField.text.toString().trim(), name.text.toString().trim(),
                description.text.toString().trim(), selectedIcon())
            if (!adminCategoryCodePattern.matches(draft.code) || draft.name.isEmpty()) status(R.string.admin_categories_invalid)
            else commit { gateway.saveCategory(boundIdentity, draft, category?.version) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        if (category != null && !category.isBuiltIn) {
            val hide = !category.isHidden
            val label = if (hide) R.string.admin_categories_hide else R.string.admin_categories_restore
            actions.addView(adminActionButton(label, tone = AdminButtonTone.OUTLINE) {
                confirm(label, getString(if (hide) R.string.admin_categories_hide_note else R.string.admin_categories_restore_note, category.name)) {
                    commit { gateway.setCategoryVisibility(boundIdentity, category, hide) }
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            if (category.placeCount == 0) actions.addView(adminActionButton(R.string.admin_categories_delete, tone = AdminButtonTone.DANGER) {
                confirm(R.string.admin_categories_delete, getString(R.string.admin_categories_delete_note, category.name)) {
                    commit { gateway.deleteCategory(boundIdentity, category) }
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            else actions.addView(text(getString(R.string.admin_categories_linked), 13f, MUTED).apply { setPadding(0, dp(10), 0, 0) })
        }
    }

    private fun confirm(title: Int, message: String, action: () -> Unit) {
        if (!checkScope() || dialog?.isShowing == true) return
        dialog = AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(title) { _, _ -> action() }.show()
    }

    override fun clearSensitiveViews() {
        if (writing) outcomeUnknown = true
        writing = false
        job?.cancel(); job = null
        dialog?.dismiss(); dialog = null
    }

    companion object {
        internal const val EXTRA_CODE = "admin_category_code"
        private const val STATE_OUTCOME = "admin_category_outcome_unknown"
    }
}
