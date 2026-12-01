package com.example.travelmate.ui.admin

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.VisibleForTesting
import androidx.appcompat.widget.AppCompatButton
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminAccountRole
import com.example.travelmate.data.remote.AdminManagedUser
import com.example.travelmate.data.remote.AdminManagedUserPage
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminPlace
import com.example.travelmate.data.remote.AdminPlaceDraft
import com.example.travelmate.data.remote.AdminPlacePage
import com.example.travelmate.data.remote.AdminPlaceVisibilityFilter
import com.example.travelmate.data.remote.AdminUserProfileDraft
import com.example.travelmate.data.remote.AdminUserRoleFilter
import com.example.travelmate.data.remote.AdminUserStatus
import com.example.travelmate.data.remote.AdminUserStatusFilter
import com.example.travelmate.data.remote.CreatedAdminAccount
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.NewAdminAccount
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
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

    override fun renderOverview(overview: AdminOverview) {
        content.removeAllViews()
        if (overview.userCount == 0 && overview.lockedUserCount == 0 && overview.placeCount == 0) {
            showStatus(R.string.admin_overview_empty)
        }
        content.addView(card().apply {
            addView(metricRow(getString(R.string.admin_overview_users), overview.userCount, R.id.tv_metric_users_count))
            addView(metricRow(getString(R.string.admin_overview_locked_users), overview.lockedUserCount, R.id.tv_metric_locked_users_count))
            addView(metricRow(getString(R.string.admin_overview_places), overview.placeCount, R.id.tv_metric_destinations_count))
        })
        content.addView(card().apply {
            addView(text(getString(R.string.admin_overview_categories), 18f, bold = true))
            if (overview.placeCount == 0 || overview.categories.isEmpty() || overview.categories.all { it.count == 0 }) {
                addView(text(getString(R.string.admin_overview_categories_empty), 14f, MUTED).apply {
                    setPadding(0, dp(8), 0, 0)
                })
            } else {
                overview.categories.forEach { category ->
                    addView(metricRow(catalogCategoryLabel(category.code), category.count))
                }
            }
        })
        content.addView(card().apply {
            addView(text(getString(R.string.admin_places_entry_title), 18f, bold = true))
            addView(text(getString(R.string.admin_places_entry_desc), 14f, MUTED).apply {
                setPadding(0, dp(4), 0, dp(12))
            })
            addView(AppCompatButton(this@AdminDashboardActivity).apply {
                id = R.id.btn_admin_open_places
                setText(R.string.admin_places_open_button)
                isAllCaps = false
                minHeight = dp(48)
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundResource(R.drawable.bg_admin_button_primary)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setOnClickListener {
                    if (isAttachedToWindow && checkScope()) {
                        startActivity(Intent(context, AdminPlacesActivity::class.java))
                    }
                }
            })
        })
        content.addView(card().apply {
            addView(text(getString(R.string.admin_users_entry_title), 18f, bold = true))
            addView(text(getString(R.string.admin_users_entry_desc), 14f, MUTED).apply {
                setPadding(0, dp(4), 0, dp(12))
            })
            addView(AppCompatButton(this@AdminDashboardActivity).apply {
                id = R.id.btn_admin_open_users
                setText(R.string.admin_users_open_button)
                isAllCaps = false
                minHeight = dp(48)
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundResource(R.drawable.bg_admin_button_primary)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setOnClickListener {
                    if (isAttachedToWindow && checkScope()) {
                        startActivity(Intent(context, AdminUsersActivity::class.java))
                    }
                }
            })
        })
        content.addView(card().apply {
            addView(text(getString(R.string.admin_create_user_entry_title), 18f, bold = true))
            addView(text(getString(R.string.admin_create_user_entry_desc), 14f, MUTED).apply {
                setPadding(0, dp(4), 0, dp(12))
            })
            addView(AppCompatButton(this@AdminDashboardActivity).apply {
                id = R.id.btn_admin_open_create_user
                setText(R.string.admin_create_title)
                isAllCaps = false
                minHeight = dp(48)
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundResource(R.drawable.bg_admin_button_primary)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setOnClickListener {
                    if (isAttachedToWindow && checkScope()) {
                        startActivity(Intent(context, AdminCreateUserActivity::class.java))
                    }
                }
            })
        })
    }

    private fun metricRow(label: String, count: Int, countId: Int = View.NO_ID): LinearLayout = row().apply {
        minimumHeight = dp(40)
        addView(text(label, 14f).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(12) }
        })
        addView(text(count.toString(), 18f, TEAL, bold = true).apply { id = countId })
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
        val setVisibility: suspend (FirebaseSession.Identity.Online, String, Boolean, String) -> AdminPlace = { _, _, _, _ -> error("Unexpected setPlaceVisibility") }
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
        val users: UsersSource? = null
    )

    companion object {
        @VisibleForTesting
        @Volatile
        internal var debugSource: Source? = null
    }
}
