package com.example.travelmate.ui.admin

import android.content.Intent
import android.text.TextUtils
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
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
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_INK
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.divider
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.example.travelmate.ui.destination.catalogCategoryLabel
import com.example.travelmate.ui.trip.TripImages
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
        if (testSource != null) {
            renderPlaceList(AdminPlaceDraft.CANONICAL_CATEGORIES.map { it to catalogCategoryLabel(it) })
            return
        }
        job = lifecycleScope.launch {
            try {
                val choices = gateway.listCategories(boundIdentity).map { it.code to it.name }
                ensureActive()
                if (checkScope()) renderPlaceList(choices)
            } catch (e: AdminRejectedException) {
                ensureActive(); if (checkScope()) showRejected(e)
            } catch (_: IOException) {
                ensureActive(); if (checkScope()) showStatus(R.string.admin_overview_load_error, retry = true)
            }
        }
    }

    private fun renderPlaceList(choices: List<Pair<String, String>>) {
        val add = adminDirectoryAddButton(R.string.admin_places_add, R.id.btn_admin_places_add) { openForm() }
        val search = adminRecordSearchInput(R.id.et_admin_places_search, R.string.admin_places_search_hint, appliedQuery, 120)
        fun applySearch() {
            if (changingVisibility || !checkScope()) return
            WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
            appliedQuery = search.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            loadPage(1)
        }
        val searchRow = adminRecordSearchRow(search, R.id.btn_admin_places_search, R.string.admin_places_search_action, ::applySearch)
        val searchButton = searchRow.findViewById<View>(R.id.btn_admin_places_search)

        val visibilityGroup = adminFilterChipGroup(
            ids = VISIBILITY_IDS,
            labels = VISIBILITY_LABELS.map(::getString),
            selected = visibility.ordinal,
            canSelect = { !changingVisibility && checkScope() }
        ) { index ->
            val next = AdminPlaceVisibilityFilter.entries[index]
            if (next != visibility) {
                visibility = next
                loadPage(1)
            }
        }
        val categories = choices.map { it.first }
        if (category !in categories) category = null
        val categoryGroup = adminFilterChipGroup(
            ids = listOf(CATEGORY_IDS.first()) + categories.map { code ->
                CATEGORY_IDS.getOrNull(AdminPlaceDraft.CANONICAL_CATEGORIES.indexOf(code) + 1)
                    ?.takeIf { it != CATEGORY_IDS.first() } ?: View.generateViewId()
            },
            labels = listOf(getString(R.string.admin_places_filter_cat_all)) + choices.map { it.second },
            selected = categories.indexOf(category).let { it + 1 },
            canSelect = { !changingVisibility && checkScope() }
        ) { index ->
            val next = categories.getOrNull(index - 1)
            if (next != category) {
                category = next
                loadPage(1)
            }
        }

        val filters = adminDirectoryFilters(
            searchRow,
            adminRecordFilterStrip(R.string.admin_places_filter_visibility, visibilityGroup),
            adminRecordFilterStrip(R.string.admin_places_filter_category, categoryGroup)
        )

        val notice = adminCalloutText(
            message = "",
            iconRes = R.drawable.ic_admin_info,
            textColor = INK,
            iconTint = AMBER_INK,
            semibold = true
        ).apply {
            id = R.id.tv_admin_places_conflict
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }

        val countLabel = text("", 12.5f, MUTED, semibold = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
            setPadding(0, 0, 0, dp(10))
        }

        val statusSpinner = adminProgressIndicator().apply {
            visibility = View.GONE
        }
        val status = text("", 14f, MUTED).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val retry = adminActionButton(
            label = R.string.admin_overview_retry,
            id = R.id.btn_admin_places_retry,
            tone = AdminButtonTone.SECONDARY
        ) { loadPage(1) }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
        val statusCard = card(paddingDp = 16).apply {
            visibility = View.GONE
            addView(row().apply {
                addView(statusSpinner)
                addView(status)
            })
            addView(retry)
        }

        val list = LinearLayout(this).apply {
            id = R.id.layout_admin_places_list
            orientation = LinearLayout.VERTICAL
        }
        val more = adminActionButton(
            label = R.string.admin_places_load_more,
            id = R.id.btn_admin_places_load_more,
            tone = AdminButtonTone.OUTLINE
        ) { loadPage(page + 1) }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        }

        content.removeAllViews()
        content.addView(adminDirectoryIntro(R.string.admin_places_hero_title, getString(R.string.admin_places_hero_desc), add))
        content.addView(filters)
        for (view in listOf(notice, countLabel, statusCard, list, more)) content.addView(view)
        val controls = listOf(search, searchButton, add) +
            (0 until visibilityGroup.childCount).map { visibilityGroup.getChildAt(it) } +
            (0 until categoryGroup.childCount).map { categoryGroup.getChildAt(it) }
        views = Results(notice, countLabel, statusCard, statusSpinner, status, retry, list, more, controls)
        loadPage(1)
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
            current.countLabel.visibility = View.GONE
        }
        current.more.visibility = View.GONE
        current.retry.visibility = View.GONE
        current.showStatus(R.id.layout_admin_places_loading, R.string.admin_places_loading, loading = true)
        val requestedQuery = appliedQuery
        val requestedCategory = category
        val requestedVisibility = visibility
        job = lifecycleScope.launch {
            try {
                val result = testSource?.places?.list?.invoke(
                    boundIdentity,
                    requestedQuery,
                    requestedCategory,
                    null,
                    requestedVisibility,
                    requestedPage,
                    PAGE_SIZE
                ) ?: gateway.listPlaces(
                    boundIdentity,
                    requestedQuery,
                    requestedCategory,
                    visibility = requestedVisibility,
                    page = requestedPage,
                    pageSize = PAGE_SIZE
                )
                ensureActive()
                if (!checkScope()) return@launch
                page = result.page
                result.items.forEach { items[it.id] = it }
                renderItems(current)
                if (items.isEmpty()) {
                    current.countLabel.visibility = View.GONE
                    current.showStatus(R.id.tv_admin_places_empty, R.string.admin_places_empty)
                } else {
                    current.countLabel.text = getString(R.string.admin_places_results_count, items.size)
                    current.countLabel.visibility = View.VISIBLE
                    current.showStatus(R.id.tv_admin_places_empty, null)
                }
                current.more.visibility = if (result.hasMore) View.VISIBLE else View.GONE
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) {
                    current.showStatus(R.id.tv_admin_places_error, R.string.admin_places_load_error)
                    current.retry.visibility = View.VISIBLE
                    current.retry.setOnClickListener { loadPage(requestedPage, notice) }
                }
            }
        }
    }

    private fun renderItems(current: Results) {
        current.list.removeAllViews()
        items.values.forEach { place ->
            current.list.addView(adminDirectoryCard().apply {
                val body = adminRecordIdentityText().apply {
                    addView(adminRecordTitle(place.name))
                    val details = getString(R.string.admin_places_row_details, place.regionName,
                        place.categoryName ?: catalogCategoryLabel(place.category))
                    addView(text(details, 13f, MUTED).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(3), 0, 0)
                    })
                    if (place.verifiedOn.isNotBlank()) {
                        addView(text(getString(R.string.admin_places_row_verified_on, place.verifiedOn), 12f, MUTED).apply {
                            setPadding(0, dp(3), 0, 0)
                        })
                    }
                }
                addView(adminRecordIdentityRow(placeThumbnail(place), THUMBNAIL_DP, body))
                addView(divider(topDp = 8, bottomDp = 0))
                addView(androidx.appcompat.widget.SwitchCompat(this@AdminPlacesActivity).apply {
                    setText(R.string.admin_places_featured)
                    setTextColor(INK)
                    textSize = 13f
                    minHeight = dp(48)
                    switchPadding = dp(8)
                    isChecked = place.isHomeFeatured
                    contentDescription = getString(R.string.admin_places_featured_for, place.name)
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked != place.isHomeFeatured) changePlaceFlag(place, homeFeatured = true)
                    }
                })
                if (place.isHidden && place.isHomeFeatured) {
                    addView(text(getString(R.string.admin_places_featured_hidden), 12f, MUTED))
                }
                val visAction = visibilityAction(place)
                addView(adminRecordFooter(
                    adminVisibilityBadge(place.isHidden, R.string.admin_places_badge_active, R.string.admin_places_badge_hidden),
                    adminActionButton(R.string.admin_places_edit) { openForm(place.id) }.apply {
                        contentDescription = "${getString(R.string.admin_places_edit)} ${place.name}"
                    },
                    adminActionButton(
                        label = visAction,
                        tone = if (place.isHidden) AdminButtonTone.SECONDARY else AdminButtonTone.WARNING
                    ) { confirmVisibility(place) }.apply { contentDescription = "${getString(visAction)} ${place.name}" }
                ))
            })
        }
    }

    private fun placeThumbnail(place: AdminPlace) = adminRecordPhoto().apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        TripImages.load(this, place.imageUrl, R.drawable.bg_place_placeholder, size = dp(THUMBNAIL_DP))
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
            .setPositiveButton(visibilityAction(place)) { _, _ -> changePlaceFlag(place, homeFeatured = false) }
            .create().also { confirmation ->
                confirmation.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                confirmation.setOnDismissListener { if (dialog === confirmation) dialog = null }
                confirmation.show()
            }
    }

    private fun changePlaceFlag(place: AdminPlace, homeFeatured: Boolean) {
        val current = views ?: return
        if (changingVisibility || items[place.id] !== place || !checkScope()) return
        job?.cancel()
        changingVisibility = true
        current.notice.setNotice(null)
        current.controls.forEach { it.isEnabled = false }
        current.list.removeAllViews()
        current.countLabel.visibility = View.GONE
        current.more.visibility = View.GONE
        current.retry.visibility = View.GONE
        current.showStatus(
            R.id.layout_admin_places_loading,
            if (homeFeatured) R.string.admin_places_featured_pending else R.string.admin_places_visibility_pending,
            loading = true
        )
        job = lifecycleScope.launch {
            val notice = try {
                if (homeFeatured) {
                    testSource?.places?.setHomeFeatured?.invoke(boundIdentity, place.id, !place.isHomeFeatured, place.version)
                        ?: gateway.setPlaceHomeFeatured(boundIdentity, place.id, !place.isHomeFeatured, place.version)
                    R.string.admin_places_featured_updated
                } else {
                    testSource?.places?.setVisibility?.invoke(boundIdentity, place.id, !place.isHidden, place.version)
                        ?: gateway.setPlaceVisibility(boundIdentity, place.id, !place.isHidden, place.version)
                    R.string.admin_places_visibility_updated
                }
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
                return@launch
            } catch (error: IOException) {
                when ((error as? AdminPlaceApiException)?.reason) {
                    AdminPlaceErrorReason.VERSION_CONFLICT -> R.string.admin_places_version_conflict_reloaded
                    AdminPlaceErrorReason.NOT_FOUND -> R.string.admin_places_not_found
                    else -> if (homeFeatured) R.string.admin_places_featured_error else R.string.admin_places_visibility_error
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

    private inner class Results(
        val notice: TextView,
        val countLabel: TextView,
        val statusCard: LinearLayout,
        val statusSpinner: ProgressBar,
        val status: TextView,
        val retry: AppCompatButton,
        val list: LinearLayout,
        val more: AppCompatButton,
        val controls: List<View>
    ) {
        fun showStatus(id: Int, @StringRes message: Int?, loading: Boolean = false) {
            status.id = id
            if (message != null) {
                status.setText(message)
                status.visibility = View.VISIBLE
                statusSpinner.visibility = if (loading) View.VISIBLE else View.GONE
                val isError = id == R.id.tv_admin_places_error
                val color = if (isError) DANGER_INK else MUTED
                status.setTextColor(color)
                if (loading) {
                    status.setCompoundDrawablesRelative(null, null, null, null)
                } else {
                    adminStartIcon(status, R.drawable.ic_admin_info, tint = color)
                }
                statusCard.visibility = View.VISIBLE
            } else {
                status.text = ""
                status.visibility = View.GONE
                statusSpinner.visibility = View.GONE
                statusCard.visibility = View.GONE
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val THUMBNAIL_DP = 60
        val VISIBILITY_IDS = listOf(R.id.chip_admin_places_vis_all, R.id.chip_admin_places_vis_active, R.id.chip_admin_places_vis_hidden)
        val VISIBILITY_LABELS = listOf(R.string.admin_places_filter_vis_all, R.string.admin_places_filter_vis_active, R.string.admin_places_filter_vis_hidden)
        val CATEGORY_IDS = listOf(R.id.chip_admin_places_cat_all, R.id.chip_admin_places_cat_beach,
            R.id.chip_admin_places_cat_nature, R.id.chip_admin_places_cat_food, R.id.chip_admin_places_cat_culture)
    }
}
