package com.example.travelmate.ui.admin

import android.content.Intent
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatButton
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminManagedUser
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AdminUserRoleFilter
import com.example.travelmate.data.remote.AdminUserStatus
import com.example.travelmate.data.remote.AdminUserStatusFilter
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

class AdminUsersActivity : VerifiedAdminActivity() {
    private var views: Results? = null
    private var job: Job? = null
    private var appliedQuery: String? = null
    private var roleFilter = AdminUserRoleFilter.ALL
    private var statusFilter = AdminUserStatusFilter.ALL
    private var page = 0
    private val items = linkedMapOf<String, AdminManagedUser>()

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_users)
        findViewById<View>(R.id.btn_admin_users_back).setOnClickListener { finish() }
        return findViewById<LinearLayout>(R.id.admin_users_content).apply {
            isSaveFromParentEnabled = false
        }
    }

    override fun renderOverview(overview: AdminOverview) {
        val add = adminDirectoryAddButton(R.string.admin_users_create_button, R.id.btn_admin_users_create) {
            if (checkScope()) startActivity(Intent(this, AdminCreateUserActivity::class.java))
        }
        val search = adminRecordSearchInput(R.id.et_admin_users_search, R.string.admin_users_search_hint, appliedQuery, 200)
        fun applySearch() {
            if (!checkScope()) return
            WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
            appliedQuery = search.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            loadPage(1)
        }
        val searchRow = adminRecordSearchRow(search, R.id.btn_admin_users_search, R.string.admin_users_search_action, ::applySearch)
        val roleGroup = adminFilterChipGroup(
            ROLE_CHIP_IDS,
            ROLE_CHIP_LABELS.map(::getString),
            roleFilter.ordinal,
            canSelect = ::checkScope
        ) { index ->
            val next = AdminUserRoleFilter.entries[index]
            if (next != roleFilter) {
                roleFilter = next
                loadPage(1)
            }
        }
        val statusGroup = adminFilterChipGroup(
            STATUS_CHIP_IDS,
            STATUS_CHIP_LABELS.map(::getString),
            statusFilter.ordinal,
            canSelect = ::checkScope
        ) { index ->
            val next = AdminUserStatusFilter.entries[index]
            if (next != statusFilter) {
                statusFilter = next
                loadPage(1)
            }
        }

        val countLabel = text("", 12.5f, MUTED, semibold = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(10))
        }

        val statusSpinner = adminProgressIndicator().apply { visibility = View.GONE }
        val status = text("", 14f, MUTED).apply {
            id = R.id.tv_admin_users_status
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val retry = adminActionButton(
            label = R.string.admin_overview_retry,
            id = R.id.btn_admin_users_retry,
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
            id = R.id.layout_admin_users_list
            orientation = LinearLayout.VERTICAL
        }
        val more = adminActionButton(
            label = R.string.admin_users_load_more,
            id = R.id.btn_admin_users_load_more,
            tone = AdminButtonTone.OUTLINE
        ) {
            loadPage(page + 1)
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        }
        content.removeAllViews()
        content.addView(adminDirectoryIntro(R.string.admin_users_hero_title, getString(R.string.admin_users_hero_desc), add))
        content.addView(
            adminDirectoryFilters(
                searchRow,
                adminRecordFilterStrip(R.string.admin_users_filter_status, statusGroup),
                adminRecordFilterStrip(R.string.admin_users_filter_role, roleGroup)
            )
        )
        for (view in listOf(countLabel, statusCard, list, more)) content.addView(view)
        views = Results(countLabel, statusCard, statusSpinner, status, retry, list, more, overview.userCount, overview.lockedUserCount)
        loadPage(1)
    }

    private fun loadPage(requestedPage: Int) {
        val current = views ?: return
        if (!checkScope()) return
        job?.cancel()
        if (requestedPage == 1) {
            page = 0
            items.clear()
            current.list.removeAllViews()
            current.countLabel.visibility = View.GONE
        }
        current.more.visibility = View.GONE
        current.retry.visibility = View.GONE
        current.showStatus(R.string.admin_users_loading, loading = true)
        val requestedQuery = appliedQuery
        val requestedRole = roleFilter
        val requestedStatus = statusFilter
        job = lifecycleScope.launch {
            try {
                val result = testSource?.users?.list?.invoke(
                    boundIdentity,
                    requestedQuery,
                    requestedRole,
                    requestedStatus,
                    requestedPage,
                    PAGE_SIZE
                ) ?: gateway.listUsers(
                    boundIdentity,
                    requestedQuery,
                    requestedRole,
                    requestedStatus,
                    requestedPage,
                    PAGE_SIZE
                )
                ensureActive()
                if (!checkScope()) return@launch
                page = result.page
                result.items.forEach { items[it.uid] = it }
                renderItems(current)
                if (items.isEmpty()) {
                    current.countLabel.visibility = View.GONE
                    current.showStatus(R.string.admin_users_empty)
                } else {
                    current.countLabel.text = getString(R.string.admin_users_directory_counts, items.size, current.total, current.locked)
                    current.countLabel.visibility = View.VISIBLE
                    current.showStatus(null)
                }
                current.more.visibility = if (result.hasMore) View.VISIBLE else View.GONE
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) {
                    current.showStatus(R.string.admin_users_load_error)
                    current.retry.visibility = View.VISIBLE
                    current.retry.setOnClickListener { loadPage(requestedPage) }
                }
            }
        }
    }

    private fun renderItems(current: Results) {
        current.list.removeAllViews()
        items.values.forEach { user ->
            val isSelf = user.uid == boundIdentity.uid

            val displayName = user.name.ifBlank { user.email }
            val role = roleLabel(user.role)
            val metadata = user.location?.takeIf(String::isNotBlank)?.let { location ->
                getString(R.string.admin_users_row_meta, role, location)
            } ?: role
            current.list.addView(adminDirectoryCard().apply {
                val body = adminRecordIdentityText().apply {
                    addView(adminRecordTitle(displayName))
                    addView(text(user.email, 13f, MUTED).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(3), 0, 0)
                    })
                    addView(text(metadata, 12.5f, MUTED).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(3), 0, 0)
                    })
                    if (isSelf) {
                        addView(text(getString(R.string.admin_users_badge_self), 12f, TEAL, semibold = true).apply {
                            setPadding(0, dp(3), 0, 0)
                        })
                    }
                }
                addView(adminRecordIdentityRow(monogramAvatar(displayName, sizeDp = 42, textSizeSp = 14f), 42, body))
                addView(adminRecordFooter(statusBadge(user.status),
                    adminActionButton(R.string.admin_users_detail_short) { openDetail(user.uid) }.apply {
                        contentDescription = "${getString(R.string.admin_users_open_detail)} ${user.email}"
                    }
                ))
            })
        }
    }

    private fun statusBadge(status: AdminUserStatus) = when (status) {
        AdminUserStatus.ACTIVE -> pillBadge(
            label = getString(R.string.admin_users_badge_active),
            textColor = TEAL,
            backgroundRes = R.drawable.bg_admin_badge_soft
        )
        AdminUserStatus.LOCKED -> pillBadge(
            label = getString(R.string.admin_users_badge_locked),
            textColor = DANGER_INK,
            backgroundRes = R.drawable.bg_admin_badge_danger
        )
        AdminUserStatus.DELETED -> pillBadge(
            label = getString(R.string.admin_users_badge_deleted),
            textColor = MUTED,
            backgroundRes = R.drawable.bg_admin_badge_slate
        )
    }

    private fun roleLabel(role: String): String = when (role) {
        "admin" -> getString(R.string.admin_users_role_admin)
        "user" -> getString(R.string.admin_users_role_user)
        else -> getString(R.string.admin_users_role_legacy, role)
    }

    private fun openDetail(uid: String) {
        if (!checkScope()) return
        startActivity(Intent(this, AdminUserDetailActivity::class.java).apply {
            putExtra(AdminUserDetailActivity.EXTRA_USER_UID, uid)
        })
    }

    override fun clearSensitiveViews() {
        job?.cancel()
        job = null
        views = null
        items.clear()
        page = 0
    }

    private class Results(
        val countLabel: TextView,
        val statusCard: LinearLayout,
        val statusSpinner: ProgressBar,
        val status: TextView,
        val retry: AppCompatButton,
        val list: LinearLayout,
        val more: AppCompatButton,
        val total: Int,
        val locked: Int
    ) {
        fun showStatus(@StringRes message: Int?, loading: Boolean = false) {
            if (message != null) {
                status.setText(message)
                status.visibility = View.VISIBLE
                statusSpinner.visibility = if (loading) View.VISIBLE else View.GONE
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
        val ROLE_CHIP_IDS = listOf(
            R.id.chip_admin_users_role_all,
            R.id.chip_admin_users_role_user,
            R.id.chip_admin_users_role_admin
        )
        val ROLE_CHIP_LABELS = listOf(
            R.string.admin_users_filter_role_all,
            R.string.admin_users_filter_role_user,
            R.string.admin_users_filter_role_admin
        )
        val STATUS_CHIP_IDS = listOf(
            R.id.chip_admin_users_status_all,
            R.id.chip_admin_users_status_active,
            R.id.chip_admin_users_status_locked,
            R.id.chip_admin_users_status_deleted
        )
        val STATUS_CHIP_LABELS = listOf(
            R.string.admin_users_filter_status_all,
            R.string.admin_users_filter_status_active,
            R.string.admin_users_filter_status_locked,
            R.string.admin_users_filter_status_deleted
        )
    }
}
