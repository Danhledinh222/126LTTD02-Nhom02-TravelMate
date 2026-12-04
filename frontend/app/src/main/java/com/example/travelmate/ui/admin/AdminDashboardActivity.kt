package com.example.travelmate.ui.admin

import android.graphics.Typeface
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.VisibleForTesting
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminAccountRole
import com.example.travelmate.data.remote.AdminCategory
import com.example.travelmate.data.remote.AdminManagedUser
import com.example.travelmate.data.remote.AdminManagedUserPage
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminPlace
import com.example.travelmate.data.remote.AdminPlaceDraft
import com.example.travelmate.data.remote.AdminPlaceImage
import com.example.travelmate.data.remote.AdminPlacePage
import com.example.travelmate.data.remote.AdminPlaceVisibilityFilter
import com.example.travelmate.data.remote.AdminUserProfileDraft
import com.example.travelmate.data.remote.AdminUserRoleFilter
import com.example.travelmate.data.remote.AdminUserStatus
import com.example.travelmate.data.remote.AdminUserStatusFilter
import com.example.travelmate.data.remote.CreatedAdminAccount
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.NewAdminAccount
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.example.travelmate.ui.destination.catalogCategoryLabel

class AdminDashboardActivity : VerifiedAdminActivity() {
    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_dashboard)
        findViewById<View>(R.id.btn_admin_back).setOnClickListener { finish() }
        return findViewById(R.id.admin_overview_content)
    }

    private var cumulative = true

    override fun renderOverview(overview: AdminOverview) {
        content.removeAllViews()
        if (overview.userCount == 0 && overview.lockedUserCount == 0 && overview.placeCount == 0) {
            showStatus(R.string.admin_overview_empty)
        }
        val body = layoutInflater.inflate(R.layout.admin_dashboard_metrics, content, false)
        content.addView(body)
        fun textView(id: Int) = body.findViewById<TextView>(id)
        fun open(id: Int, screen: Class<out VerifiedAdminActivity>) {
            body.findViewById<View>(id).setOnClickListener {
                if (checkScope()) startActivity(Intent(this, screen))
            }
        }
        textView(R.id.tv_admin_date).text = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())
        textView(R.id.tv_metric_destinations_count).text = overview.placeCount.toString()
        textView(R.id.tv_metric_users_count).text = overview.userCount.toString()
        textView(R.id.tv_metric_categories_count).text = overview.categoryCount.toString()
        textView(R.id.tv_metric_reviews_count).text = overview.reviewCount?.toString() ?: getString(R.string.admin_ref_unknown)
        open(R.id.btn_metric_destinations, AdminPlacesActivity::class.java)
        open(R.id.btn_metric_users, AdminUsersActivity::class.java)
        open(R.id.btn_metric_categories, AdminCategoriesActivity::class.java)
        open(R.id.btn_metric_reviews, AdminReviewsActivity::class.java)
        open(R.id.btn_admin_open_places, AdminPlacesActivity::class.java)
        open(R.id.btn_admin_open_users, AdminUsersActivity::class.java)
        open(R.id.btn_action_categories, AdminCategoriesActivity::class.java)
        open(R.id.btn_action_reviews, AdminReviewsActivity::class.java)

        val chart = body.findViewById<AdminAccountGrowthChartView>(R.id.chart_growth)
        val total = textView(R.id.tv_monthly_new_users)
        val cumulativeButton = textView(R.id.btn_toggle_cumulative)
        val dailyButton = textView(R.id.btn_toggle_new)
        val growth = overview.accountGrowth
        if (growth == null) {
            total.text = getString(R.string.admin_ref_unknown)
            cumulativeButton.isEnabled = false
            dailyButton.isEnabled = false
            chart.visibility = View.GONE
            textView(R.id.tv_growth_caption).setText(R.string.admin_ref_growth_unavailable)
        } else {
            val month = growth.month.substring(5, 7).toInt()
            total.text = growth.daily.sum().toString()
            textView(R.id.tv_growth_month).text = getString(R.string.admin_ref_month, month)
            textView(R.id.tv_growth_caption).text = getString(R.string.admin_ref_growth_caption,
                "01–${growth.daily.size}/${growth.month.substring(5, 7)}/${growth.month.take(4)}")
            fun updateChart() {
                chart.show(growth.daily, cumulative)
                val points = if (cumulative) growth.daily.runningFold(0, Int::plus).drop(1) else growth.daily
                chart.contentDescription = (if (cumulative) cumulativeButton.text else dailyButton.text).toString() + ": " +
                    points.mapIndexed { i, value -> getString(R.string.admin_ref_day_value, i + 1, value) }.joinToString("; ")
                for ((button, selected) in listOf(cumulativeButton to cumulative, dailyButton to !cumulative)) {
                    button.isSelected = selected
                    button.setTextColor(if (selected) INK else MUTED)
                    button.setBackgroundResource(if (selected) R.drawable.bg_admin_badge_soft else R.drawable.bg_admin_item_card)
                    button.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                }
            }
            cumulativeButton.setOnClickListener { if (checkScope()) { cumulative = true; updateChart() } }
            dailyButton.setOnClickListener { if (checkScope()) { cumulative = false; updateChart() } }
            updateChart()
        }
        val distribution = body.findViewById<LinearLayout>(R.id.layout_category_distribution)
        if (overview.categories.none { it.count > 0 }) {
            distribution.addView(text(getString(R.string.admin_overview_categories_empty), 13f, MUTED))
        } else {
            overview.categories.forEachIndexed { index, category ->
                val label = category.name ?: catalogCategoryLabel(category.code)
                distribution.addView(row().apply {
                    minimumHeight = dp(26)
                    addView(text(label, 13f, INK, semibold = true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(text(category.count.toString(), 13f, MUTED, bold = true))
                })
                val colors = intArrayOf(TEAL, 0xFF10B981.toInt(), 0xFFF59E0B.toInt(), 0xFF8B5CF6.toInt(), MUTED)
                val fraction = (category.count.toFloat() / overview.placeCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                distribution.addView(row().apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    setBackgroundResource(R.drawable.bg_admin_info_panel)
                    layoutParams = LinearLayout.LayoutParams(-1, dp(8)).apply { bottomMargin = dp(8) }
                    if (fraction > 0f) addView(View(this@AdminDashboardActivity).apply {
                        background = GradientDrawable().apply { setColor(colors[index % colors.size]); cornerRadius = dp(4).toFloat() }
                    }, LinearLayout.LayoutParams(0, -1, fraction))
                    if (fraction < 1f) addView(View(this@AdminDashboardActivity), LinearLayout.LayoutParams(0, -1, 1f - fraction))
                })
            }
        }
        val alert = body.findViewById<View>(R.id.btn_alert_reviews)
        alert.visibility = if (overview.reportedReviewCount > 0) View.VISIBLE else View.GONE
        if (overview.reportedReviewCount > 0) {
            textView(R.id.tv_alert_title).text = getString(R.string.admin_ref_reported, overview.reportedReviewCount)
            alert.setOnClickListener {
                if (checkScope()) startActivity(Intent(this, AdminReviewsActivity::class.java)
                    .putExtra(AdminReviewsActivity.EXTRA_REPORTED, true))
            }
        }
        (body as LinearLayout).addView(text(getString(R.string.admin_overview_locked_users), 13f, MUTED).apply {
            setPadding(0, dp(12), 0, dp(4))
        })
        body.addView(text(overview.lockedUserCount.toString(), 14f, INK, bold = true).apply { id = R.id.tv_metric_locked_users_count })
        body.addView(adminActionButton(
            label = R.string.admin_create_title,
            id = R.id.btn_admin_open_create_user,
            tone = AdminButtonTone.SECONDARY
        ) { if (checkScope()) startActivity(Intent(this, AdminCreateUserActivity::class.java)) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    @VisibleForTesting
    internal class PlacesSource(
        val list: suspend (
            admin: FirebaseSession.Identity.Online,
            query: String?,
            category: String?,
            regionId: String?,
            visibility: AdminPlaceVisibilityFilter,
            page: Int,
            pageSize: Int
        ) -> AdminPlacePage = { _, _, _, _, _, _, _ -> error("Unexpected listPlaces") },
        val get: suspend (FirebaseSession.Identity.Online, String) -> AdminPlace = { _, _ -> error("Unexpected getPlace") },
        val create: suspend (FirebaseSession.Identity.Online, AdminPlaceDraft) -> AdminPlace = { _, _ -> error("Unexpected createPlace") },
        val update: suspend (FirebaseSession.Identity.Online, String, String, AdminPlaceDraft) -> AdminPlace = { _, _, _, _ -> error("Unexpected updatePlace") },
        val setVisibility: suspend (FirebaseSession.Identity.Online, String, Boolean, String) -> AdminPlace = { _, _, _, _ -> error("Unexpected setPlaceVisibility") },
        val setHomeFeatured: suspend (FirebaseSession.Identity.Online, String, Boolean, String) -> AdminPlace = { _, _, _, _ -> error("Unexpected setPlaceHomeFeatured") },
        val uploadImage: suspend (FirebaseSession.Identity.Online, TravelMateApiClient.MultipartFile) -> AdminPlaceImage = { _, _ -> error("Unexpected uploadPlaceImage") },
        val deleteImage: suspend (FirebaseSession.Identity.Online, String) -> Unit = { _, _ -> error("Unexpected deletePlaceImage") }
    )

    @VisibleForTesting
    internal class UsersSource(
        val list: suspend (
            admin: FirebaseSession.Identity.Online,
            query: String?,
            role: AdminUserRoleFilter,
            status: AdminUserStatusFilter,
            page: Int,
            pageSize: Int
        ) -> AdminManagedUserPage = { _, _, _, _, _, _ -> error("Unexpected listUsers") },
        val get: suspend (FirebaseSession.Identity.Online, String) -> AdminManagedUser = { _, _ -> error("Unexpected getUser") },
        val updateProfile: suspend (FirebaseSession.Identity.Online, String, String, AdminUserProfileDraft) -> AdminManagedUser = { _, _, _, _ -> error("Unexpected updateUserProfile") },
        val updateRole: suspend (FirebaseSession.Identity.Online, String, AdminAccountRole, Boolean, String) -> AdminManagedUser = { _, _, _, _, _ -> error("Unexpected updateUserRole") },
        val updateStatus: suspend (FirebaseSession.Identity.Online, String, AdminUserStatus, String) -> AdminManagedUser = { _, _, _, _ -> error("Unexpected updateUserStatus") }
    )

    @VisibleForTesting
    internal class Source(
        val session: FirebaseSession,
        val overview: suspend (String) -> AdminOverview,
        val create: suspend (FirebaseSession.Identity.Online, NewAdminAccount) -> CreatedAdminAccount = { _, _ -> error("Unexpected create") },
        val places: PlacesSource? = null,
        val users: UsersSource? = null,
        val listCategories: (suspend (FirebaseSession.Identity.Online) -> List<AdminCategory>)? = null
    )

    companion object {
        @VisibleForTesting
        @Volatile
        internal var debugSource: Source? = null
    }
}
