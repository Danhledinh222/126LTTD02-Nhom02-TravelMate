package com.example.travelmate.ui.admin

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.BuildConfig
import com.example.travelmate.R
import com.example.travelmate.data.remote.ADMIN_REVIEW_MAX_PAGE
import com.example.travelmate.data.remote.AdminGateway
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AdminReview
import com.example.travelmate.data.remote.AdminReviewApiException
import com.example.travelmate.data.remote.AdminReviewDecision
import com.example.travelmate.data.remote.AdminReviewFilter
import com.example.travelmate.data.remote.AdminReviewPage
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_INK
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.monogramAvatar
import com.example.travelmate.ui.admin.AdminWidgets.pillBadge
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

class AdminReviewsActivity : VerifiedAdminActivity() {
    private val reviews by lazy { (if (BuildConfig.DEBUG) debugGateway else null) ?: gateway }
    private var filter = AdminReviewFilter.ALL
    private var shown: AdminReviewPage? = null
    private var loadJob: Job? = null
    private var decisionJob: Job? = null
    private var dialog: AlertDialog? = null
    private var mutating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        filter = AdminReviewFilter.entries.firstOrNull { it.name == savedInstanceState?.getString(STATE_FILTER) }
            ?: if (intent.getBooleanExtra(EXTRA_REPORTED, false)) AdminReviewFilter.REPORTED else AdminReviewFilter.ALL
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_FILTER, filter.name)
    }

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_reviews)
        findViewById<View>(R.id.btn_admin_reviews_back).setOnClickListener { finish() }
        return findViewById(R.id.admin_reviews_content)
    }

    override fun renderOverview(overview: AdminOverview) = loadPage(1)

    override fun clearSensitiveViews() {
        loadJob?.cancel()
        decisionJob?.cancel()
        dialog?.dismiss()
        dialog = null
        shown = null
        mutating = false
    }

    private fun loadPage(page: Int) {
        if (mutating || !checkScope()) return
        loadJob?.cancel()
        shown = null
        drawShell(R.string.admin_review_loading, loading = true)
        val requestedFilter = filter
        loadJob = lifecycleScope.launch {
            try {
                val result = reviews.listReviews(boundIdentity, requestedFilter, page)
                ensureActive()
                if (!checkScope()) return@launch
                shown = result
                drawShell()
                renderPage(result)
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) drawShell(R.string.admin_review_load_error, retry = { loadPage(page) })
            }
        }
    }

    private fun drawShell(@StringRes message: Int? = null, loading: Boolean = false, retry: (() -> Unit)? = null) {
        content.removeAllViews()
        findViewById<ScrollView>(R.id.admin_reviews_scroll).scrollTo(0, 0)
        content.addView(card(paddingDp = 12).apply {
            addView(adminFilterChipGroup(FILTER_IDS, AdminReviewFilter.entries.map { getString(it.label) }, filter.ordinal,
                canSelect = { !mutating && dialog == null && checkScope() }) { index ->
                val next = AdminReviewFilter.entries[index]
                if (filter != next) {
                    filter = next
                    loadPage(1)
                }
            }.apply { FILTER_IDS.forEach { findViewById<View>(it).isEnabled = !mutating } })
        })
        if (message != null) content.addView(card(paddingDp = 16).apply {
            addView(row().apply {
                if (loading) addView(adminProgressIndicator())
                addView(text(getString(message), 14f, MUTED).apply {
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
            })
            if (retry != null) addView(adminActionButton(R.string.admin_overview_retry, onClick = retry),
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        })
    }

    private fun renderPage(result: AdminReviewPage) {
        content.addView(text(getString(R.string.admin_review_counts, result.count, result.reportedCount), 13f, MUTED, bold = true).apply {
            id = R.id.tv_admin_review_count
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(dp(4), dp(2), dp(4), dp(12))
        })
        if (result.items.isEmpty()) content.addView(card().apply { addView(text(getString(R.string.admin_review_empty), 14f, MUTED)) })
        result.items.forEach { content.addView(reviewCard(it)) }
        if (result.page > 1 || result.hasMore) content.addView(row().apply {
            gravity = Gravity.END
            if (result.page > 1) addView(adminActionButton(R.string.admin_review_previous) { loadPage(result.page - 1) })
            if (result.hasMore && result.page < ADMIN_REVIEW_MAX_PAGE) addView(adminActionButton(R.string.admin_review_next) { loadPage(result.page + 1) },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        })
    }

    private fun reviewCard(review: AdminReview) = card(paddingDp = 16).apply {
        val (color, background) = when (review.status) {
            AdminReviewFilter.REPORTED -> DANGER_INK to R.drawable.bg_admin_alert_peach
            AdminReviewFilter.HIDDEN -> MUTED to R.drawable.bg_admin_badge_slate
            else -> TEAL to R.drawable.bg_admin_badge_soft
        }
        addView(row().apply {
            addView(monogramAvatar(review.author, 40, textSizeSp = 13f))
            addView(LinearLayout(this@AdminReviewsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(review.author, 15f, bold = true))
                addView(text(review.updatedAt.take(10).split('-').asReversed().joinToString("/"), 12f, MUTED))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10); marginEnd = dp(6) })
            addView(pillBadge(getString(review.status.label), color, background))
        })
        addView(row().apply {
            addView(text(review.placeName, 13f, TEAL, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("★".repeat(review.stars) + "☆".repeat(5 - review.stars), 16f, AMBER_INK).apply {
                contentDescription = getString(R.string.admin_review_stars, review.stars)
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        addView(text(review.text, 14f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        if (review.status == AdminReviewFilter.REPORTED) {
            val reason = review.reportReason?.takeIf(String::isNotBlank)?.let { getString(R.string.admin_review_report_reason, it) }
                ?: getString(R.string.admin_review_report_received)
            addView(text(reason, 13f, DANGER_INK).apply {
                setBackgroundResource(R.drawable.bg_admin_alert_peach)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        addView(row().apply {
            gravity = Gravity.END
            fun addAction(@StringRes label: Int, id: Int, action: AdminReviewDecision, tone: AdminButtonTone) {
                addView(adminActionButton(label, id = id, tone = tone) { requestDecision(review, action) },
                    LinearLayout.LayoutParams(-2, -2).apply { if (childCount > 0) marginStart = dp(6) })
            }
            if (review.status != AdminReviewFilter.VALID)
                addAction(R.string.admin_review_keep, R.id.btn_admin_review_keep, AdminReviewDecision.KEEP, AdminButtonTone.SECONDARY)
            if (review.status != AdminReviewFilter.HIDDEN)
                addAction(R.string.admin_review_hide, R.id.btn_admin_review_hide, AdminReviewDecision.HIDE, AdminButtonTone.WARNING)
            addAction(R.string.admin_review_remove, R.id.btn_admin_review_remove, AdminReviewDecision.REMOVE, AdminButtonTone.DANGER)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    private fun requestDecision(review: AdminReview, action: AdminReviewDecision) {
        if (mutating || dialog != null || !checkScope() || shown?.items?.contains(review) != true) return
        if (action == AdminReviewDecision.KEEP) {
            submitDecision(review, action)
            return
        }
        val hiding = action == AdminReviewDecision.HIDE
        dialog = AlertDialog.Builder(this)
            .setTitle(if (hiding) R.string.admin_review_hide_title else R.string.admin_review_remove_title)
            .setMessage(getString(if (hiding) R.string.admin_review_hide_confirm else R.string.admin_review_remove_confirm,
                review.author, review.placeName))
            .setNegativeButton(R.string.admin_create_user_cancel, null)
            .setPositiveButton(if (hiding) R.string.admin_review_hide else R.string.admin_review_remove) { _, _ -> submitDecision(review, action) }
            .create().also { confirmation ->
                confirmation.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                confirmation.setOnDismissListener { if (dialog === confirmation) dialog = null }
                confirmation.show()
            }
    }

    private fun submitDecision(review: AdminReview, action: AdminReviewDecision) {
        if (mutating || !checkScope() || shown?.items?.contains(review) != true) return
        mutating = true
        shown = null
        drawShell(R.string.admin_review_saving, loading = true)
        decisionJob = lifecycleScope.launch {
            try {
                reviews.decideReview(boundIdentity, review.ticket, action)
                ensureActive()
                if (checkScope()) {
                    mutating = false
                    Toast.makeText(this@AdminReviewsActivity, R.string.admin_review_saved, Toast.LENGTH_SHORT).show()
                    loadPage(1)
                }
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    mutating = false
                    val message = if ((error as? AdminReviewApiException)?.statusCode == 409) R.string.admin_review_conflict
                        else R.string.admin_review_decision_error
                    // Never retry a non-idempotent write automatically, even on an ambiguous transport error.
                    drawShell(message, retry = { loadPage(1) })
                }
            }
        }
    }

    private val AdminReviewFilter.label: Int get() = when (this) {
        AdminReviewFilter.ALL -> R.string.admin_review_all
        AdminReviewFilter.REPORTED -> R.string.admin_review_reported
        AdminReviewFilter.VALID -> R.string.admin_review_valid
        AdminReviewFilter.HIDDEN -> R.string.admin_review_hidden
    }

    internal companion object {
        const val EXTRA_REPORTED = "admin_open_reported_reviews"
        private const val STATE_FILTER = "admin_review_filter"
        private val FILTER_IDS = listOf(R.id.chip_admin_review_all, R.id.chip_admin_review_reported,
            R.id.chip_admin_review_valid, R.id.chip_admin_review_hidden)
        @Volatile internal var debugGateway: AdminGateway? = null
    }
}
