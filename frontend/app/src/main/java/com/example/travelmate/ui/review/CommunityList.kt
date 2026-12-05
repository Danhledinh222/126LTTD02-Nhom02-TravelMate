package com.example.travelmate.ui.review

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.lifecycle.Lifecycle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.CommunityReviews
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.databinding.CommunityReviewListBinding
import com.example.travelmate.databinding.DetailReviewPreviewBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One bounded page at a time. A filter never changes the meaning of the place-wide summary. */
internal class CommunityList(
    private val activity: AppCompatActivity,
    private val binding: CommunityReviewListBinding,
    private val id: String,
    private val validSession: () -> Boolean,
    var page: Int,
    var stars: Int,
    private val api: CommunityReviews = CommunityReviews.from(activity)
) {
    private var load: Job? = null
    private var reportJob: Job? = null
    private var reportDialog: AlertDialog? = null
    private val reasons = listOf(
        CommunityReviews.ReportReason.IRRELEVANT to R.string.community_report_irrelevant,
        CommunityReviews.ReportReason.SPAM to R.string.community_report_spam,
        CommunityReviews.ReportReason.ABUSE to R.string.community_report_abuse,
        CommunityReviews.ReportReason.PRIVACY to R.string.community_report_privacy
    )
    private fun filterLabel(n: Int) = if (n == 0) activity.getString(R.string.community_all_stars)
        else activity.getString(R.string.community_n_stars, n)

    init {
        binding.root.isVisible = true
        binding.communityFilter.setOnClickListener {
            MaterialAlertDialogBuilder(activity).setTitle(R.string.community_title)
                .setSingleChoiceItems((0..5).map(::filterLabel).toTypedArray(), stars) { dialog, index ->
                    stars = index
                    page = 1
                    dialog.dismiss()
                    refresh()
                }.show()
        }
        binding.communityRetry.setOnClickListener { refresh() }
        binding.communityNext.setOnClickListener { page++; refresh() }
        binding.communityPrevious.setOnClickListener { page--; refresh() }
    }

    fun refresh() {
        if (!validSession()) return
        load?.cancel()
        reportDialog?.dismiss()
        val viewer = api.reporter()
        binding.communityItems.removeAllViews()
        binding.communityStatus.setText(R.string.community_loading)
        binding.communityStatus.isVisible = true
        binding.communitySummary.isVisible = false
        binding.communityFilter.text = filterLabel(stars)
        binding.communityPrevious.isVisible = page > 1
        binding.communityRetry.isVisible = false
        binding.communityNext.isVisible = false
        load = activity.lifecycleScope.launch {
            val result = try {
                api.list(id, page = page, stars = stars.takeIf { it > 0 }, viewer = viewer)
            } catch (e: CommunityReviews.RequestFailed) {
                if (validSession()) {
                    binding.communityStatus.setText(if (e.status == 404) R.string.community_missing else R.string.community_failure)
                    binding.communityRetry.isVisible = true
                }
                return@launch
            }
            if (!validSession()) return@launch
            binding.communitySummary.text = result.average?.let { activity.getString(R.string.community_summary, it, result.count) }
                ?: activity.getString(R.string.community_empty)
            binding.communitySummary.isVisible = true
            binding.communityStatus.setText(R.string.community_filtered_empty)
            binding.communityStatus.isVisible = result.items.isEmpty() && result.count > 0
            binding.communityNext.isVisible = result.hasMore
            result.items.forEach { item ->
                val card = DetailReviewPreviewBinding.inflate(activity.layoutInflater, binding.communityItems, false)
                card.detailPreviewAuthor.text = item.author
                card.detailPreviewAvatar.text = item.initials
                card.detailPreviewBody.text = item.text
                card.detailPreviewDate.text = item.dateLabel
                card.detailPreviewStars.apply {
                    text = "★".repeat(item.stars) + "☆".repeat(5 - item.stars)
                    contentDescription = activity.getString(R.string.reviews_stars_description, item.stars)
                }
                if (viewer != null && item.reportRef != null) {
                    card.root.addView(AppCompatButton(activity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                        id = R.id.community_report_action
                        setText(R.string.community_report_action)
                        isAllCaps = false
                        isSaveEnabled = false
                        contentDescription = activity.getString(R.string.community_report_for_author, item.author)
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END }
                        setOnClickListener { confirmReport(this, viewer, item.reportRef) }
                    })
                }
                binding.communityItems.addView(card.root)
            }
        }
    }

    private fun canReport(viewer: FirebaseSession.Identity.Online) =
        activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && validSession() && api.reporter() === viewer

    private fun confirmReport(action: View, viewer: FirebaseSession.Identity.Online, ref: String) {
        if (!canReport(viewer) || !action.isAttachedToWindow || reportDialog != null || reportJob?.isActive == true) return
        var selectedReason: CommunityReviews.ReportReason? = null
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.community_report_title)
            .setSingleChoiceItems(reasons.map { activity.getString(it.second) }.toTypedArray(), -1) { target, index ->
                selectedReason = reasons[index].first
                (target as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.community_report_send) { _, _ ->
                val reason = selectedReason
                if (reason != null && action.isAttachedToWindow && canReport(viewer)) submitReport(action, viewer, ref, reason)
            }.create()
        reportDialog = dialog
        dialog.setOnDismissListener { if (reportDialog === dialog) reportDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
    }

    private fun submitReport(action: View, viewer: FirebaseSession.Identity.Online, ref: String, reason: CommunityReviews.ReportReason) {
        if (reportJob?.isActive == true) return
        action.isEnabled = false
        reportJob = activity.lifecycleScope.launch {
            try {
                api.report(id, viewer, ref, reason)
                if (canReport(viewer)) {
                    Toast.makeText(activity, R.string.community_report_sent, Toast.LENGTH_SHORT).show()
                    refresh()
                }
            } catch (failure: CommunityReviews.RequestFailed) {
                if (!canReport(viewer)) return@launch
                val message = when (failure.status) {
                    401 -> R.string.community_auth_required
                    403 -> R.string.community_report_forbidden
                    409 -> R.string.community_report_stale
                    else -> R.string.community_report_failed
                }
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                // Never replay a write automatically. Fetch a fresh reference before another attempt.
                refresh()
            }
        }
    }
}
