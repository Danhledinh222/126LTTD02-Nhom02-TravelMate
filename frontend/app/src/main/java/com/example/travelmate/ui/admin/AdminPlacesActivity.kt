package com.example.travelmate.ui.admin

import android.content.Intent
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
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
import com.example.travelmate.data.remote.AdminPlaceVisibilityFilter
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.example.travelmate.ui.destination.catalogCategoryLabel
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

class AdminPlacesActivity : VerifiedAdminActivity() {
    private var views: Results? = null
    private var job: Job? = null
    private var dialog: AlertDialog? = null
    private var appliedQuery: String? = null
    private var category: String? = null
    private var visibility = AdminPlaceVisibilityFilter.ALL
    private var page = 0
    private val items = linkedMapOf<String, AdminPlace>()
    private var changingVisibility = false

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_places)
        findViewById<View>(R.id.btn_admin_places_back).setOnClickListener { finish() }
        return findViewById(R.id.admin_places_content)
    }

    override fun renderOverview(overview: AdminOverview) {
        val filters = card()
        val search = AppCompatEditText(this).apply {
            id = R.id.et_admin_places_search
            setHint(R.string.admin_places_search_hint)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            this.filters = arrayOf(InputFilter.LengthFilter(120))
            setBackgroundResource(R.drawable.bg_admin_input_field)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minHeight = dp(48)
            setText(appliedQuery)
        }
        fun applySearch() {
            if (changingVisibility || !checkScope()) return
            WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
            appliedQuery = search.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            loadPage(1)
        }
        search.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_SEARCH).also { if (it) applySearch() }
        }
        val searchButton = placeButton(R.string.admin_places_search_action, R.id.btn_admin_places_search) { applySearch() }
        filters.addView(row().apply {
            addView(search, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            addView(searchButton)
        })
        val visibilityGroup = filterGroup(
            VISIBILITY_IDS, VISIBILITY_LABELS.map(::getString), visibility.ordinal
        ) { index ->
            val next = AdminPlaceVisibilityFilter.entries[index]
            if (next != visibility) {
                visibility = next
                loadPage(1)
            }
        }
        val categories = AdminPlaceDraft.CANONICAL_CATEGORIES
        val categoryGroup = filterGroup(
            CATEGORY_IDS,
            listOf(getString(R.string.admin_places_filter_cat_all)) + categories.map(::catalogCategoryLabel),
            categories.indexOf(category).let { it + 1 }
        ) { index ->
            val next = categories.getOrNull(index - 1)
            if (next != category) {
                category = next
                loadPage(1)
            }
        }
        filters.addView(text(getString(R.string.admin_places_filter_visibility), bold = true).apply {
            setPadding(0, dp(10), 0, dp(2))
        })
        filters.addView(visibilityGroup)
        filters.addView(text(getString(R.string.admin_place_field_category_label), bold = true).apply {
            setPadding(0, dp(8), 0, dp(2))
        })
        filters.addView(categoryGroup)
        val add = placeButton(R.string.admin_places_add, R.id.btn_admin_places_add, primary = true) { openForm() }
        filters.addView(add, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val notice = text("").apply {
            id = R.id.tv_admin_places_conflict
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        val status = text("", color = MUTED).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val retry = placeButton(R.string.admin_overview_retry, R.id.btn_admin_places_retry) { loadPage(1) }
        val list = LinearLayout(this).apply {
            id = R.id.layout_admin_places_list
            orientation = LinearLayout.VERTICAL
        }
        val more = placeButton(R.string.admin_places_load_more, R.id.btn_admin_places_load_more) { loadPage(page + 1) }
        content.removeAllViews()
        for (view in listOf(filters, notice, status, retry, list, more)) content.addView(view)
        val controls = listOf(search, searchButton, add) +
            (VISIBILITY_IDS.map { visibilityGroup.findViewById<View>(it) }) +
            (CATEGORY_IDS.map { categoryGroup.findViewById<View>(it) })
        views = Results(notice, status, retry, list, more, controls)
        loadPage(1)
    }

    private fun filterGroup(ids: List<Int>, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) =
        ChipGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            ids.forEachIndexed { index, chipId ->
                addView(Chip(this@AdminPlacesActivity).apply {
                    id = chipId
                    text = labels[index]
                    isCheckable = true
                    setEnsureMinTouchTargetSize(true)
                })
            }
            check(ids[selected])
            setOnCheckedStateChangeListener { _, checkedIds ->
                val index = ids.indexOf(checkedIds.singleOrNull())
                if (index >= 0 && !changingVisibility && checkScope()) onSelect(index)
            }
        }

    private fun loadPage(requestedPage: Int, @StringRes notice: Int? = null) {
        val current = views ?: return
        if (changingVisibility || !checkScope()) return
        job?.cancel()
        current.notice.setNotice(notice)
        if (notice != null) current.notice.post {
            val bounds = android.graphics.Rect()
            current.notice.getDrawingRect(bounds)
            current.notice.requestRectangleOnScreen(bounds)
        }
        if (requestedPage == 1) {
            page = 0
            items.clear()
            current.list.removeAllViews()
        }
        current.more.visibility = View.GONE
        current.retry.visibility = View.GONE
        current.status.setStatus(R.id.layout_admin_places_loading, R.string.admin_places_loading)
        val requestedQuery = appliedQuery
        val requestedCategory = category
        val requestedVisibility = visibility
        job = lifecycleScope.launch {
            try {
                val result = testSource?.places?.list?.invoke(boundIdentity, requestedQuery, requestedCategory, null,
                    requestedVisibility, requestedPage, PAGE_SIZE)
                    ?: gateway.listPlaces(boundIdentity, requestedQuery, requestedCategory, visibility = requestedVisibility,
                        page = requestedPage, pageSize = PAGE_SIZE)
                ensureActive()
                if (!checkScope()) return@launch
                page = result.page
                result.items.forEach { items[it.id] = it }
                renderItems(current)
                current.status.setStatus(R.id.tv_admin_places_empty, R.string.admin_places_empty.takeIf { items.isEmpty() })
                current.more.visibility = if (result.hasMore) View.VISIBLE else View.GONE
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) {
                    current.status.setStatus(R.id.tv_admin_places_error, R.string.admin_places_load_error)
                    current.retry.visibility = View.VISIBLE
                    current.retry.setOnClickListener { loadPage(requestedPage, notice) }
                }
            }
        }
    }

    private fun renderItems(current: Results) {
        current.list.removeAllViews()
        items.values.forEach { place ->
            current.list.addView(card().apply {
                addView(text(place.name, 17f, bold = true))
                addView(text(getString(R.string.admin_places_row_details, place.regionName, catalogCategoryLabel(place.category)), color = MUTED))
                addView(text(getString(if (place.isHidden) R.string.admin_places_badge_hidden else R.string.admin_places_badge_active),
                    color = TEAL, bold = true).apply {
                    setBackgroundResource(if (place.isHidden) R.drawable.bg_admin_alert_peach else R.drawable.bg_admin_badge_soft)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) }
                })
                addView(row().apply {
                    addView(placeButton(R.string.admin_places_edit) { openForm(place.id) }.apply {
                        contentDescription = "${getString(R.string.admin_places_edit)} ${place.name}"
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                    val visAction = visibilityAction(place)
                    addView(placeButton(visAction) { confirmVisibility(place) }.apply {
                        contentDescription = "${getString(visAction)} ${place.name}"
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    setPadding(0, dp(10), 0, 0)
                })
            })
        }
    }

    private fun openForm(id: String? = null) {
        if (views == null || changingVisibility || !checkScope()) return
        startActivity(Intent(this, AdminPlaceFormActivity::class.java).apply {
            if (id != null) putExtra(AdminPlaceFormActivity.EXTRA_PLACE_ID, id)
        })
    }

    private fun confirmVisibility(place: AdminPlace) {
        if (changingVisibility || items[place.id] !== place || !checkScope()) return
        val hidden = place.isHidden
        dialog = AlertDialog.Builder(this)
            .setTitle(if (hidden) R.string.admin_places_confirm_restore_title else R.string.admin_places_confirm_hide_title)
            .setMessage(getString(if (hidden) R.string.admin_places_confirm_restore_message else R.string.admin_places_confirm_hide_message, place.name))
            .setNegativeButton(R.string.admin_create_user_cancel, null)
            .setPositiveButton(visibilityAction(place)) { _, _ -> changeVisibility(place) }
            .create().also { confirmation ->
                confirmation.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                confirmation.setOnDismissListener { if (dialog === confirmation) dialog = null }
                confirmation.show()
            }
    }

    private fun changeVisibility(place: AdminPlace) {
        val current = views ?: return
        if (changingVisibility || items[place.id] !== place || !checkScope()) return
        job?.cancel()
        changingVisibility = true
        current.notice.setNotice(null)
        current.controls.forEach { it.isEnabled = false }
        current.list.removeAllViews()
        current.more.visibility = View.GONE
        current.retry.visibility = View.GONE
        current.status.setStatus(R.id.layout_admin_places_loading, R.string.admin_places_visibility_pending)
        job = lifecycleScope.launch {
            val notice = try {
                testSource?.places?.setVisibility?.invoke(boundIdentity, place.id, !place.isHidden, place.version)
                    ?: gateway.setPlaceVisibility(boundIdentity, place.id, !place.isHidden, place.version)
                R.string.admin_places_visibility_updated
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
                return@launch
            } catch (error: IOException) {
                when ((error as? AdminPlaceApiException)?.reason) {
                    AdminPlaceErrorReason.VERSION_CONFLICT -> R.string.admin_places_version_conflict_reloaded
                    AdminPlaceErrorReason.NOT_FOUND -> R.string.admin_places_not_found
                    else -> R.string.admin_places_visibility_error
                }
            }
            ensureActive()
            if (checkScope()) {
                changingVisibility = false
                current.controls.forEach { it.isEnabled = true }
                loadPage(1, notice)
            }
        }
    }

    override fun clearSensitiveViews() {
        job?.cancel()
        job = null
        dialog?.dismiss()
        dialog = null
        views = null
        items.clear()
        page = 0
        changingVisibility = false
    }

    private fun visibilityAction(place: AdminPlace): Int =
        if (place.isHidden) R.string.admin_places_restore else R.string.admin_places_hide

    private fun TextView.setNotice(@StringRes message: Int?) {
        if (message != null) setText(message) else text = ""
        visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private fun TextView.setStatus(id: Int, @StringRes message: Int?) {
        this.id = id
        setNotice(message)
    }

    private class Results(
        val notice: TextView,
        val status: TextView,
        val retry: AppCompatButton,
        val list: LinearLayout,
        val more: AppCompatButton,
        val controls: List<View>
    )

    private companion object {
        const val PAGE_SIZE = 20
        val VISIBILITY_IDS = listOf(R.id.chip_admin_places_vis_all, R.id.chip_admin_places_vis_active, R.id.chip_admin_places_vis_hidden)
        val VISIBILITY_LABELS = listOf(R.string.admin_places_filter_vis_all, R.string.admin_places_filter_vis_active, R.string.admin_places_filter_vis_hidden)
        val CATEGORY_IDS = listOf(R.id.chip_admin_places_cat_all, R.id.chip_admin_places_cat_beach,
            R.id.chip_admin_places_cat_nature, R.id.chip_admin_places_cat_food, R.id.chip_admin_places_cat_culture)
    }
}
