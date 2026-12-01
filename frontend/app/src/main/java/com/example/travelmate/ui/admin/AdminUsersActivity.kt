package com.example.travelmate.ui.admin

import android.content.Intent
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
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
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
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
        val filters = card()
        val search = AppCompatEditText(this).apply {
            id = R.id.et_admin_users_search
            setHint(R.string.admin_users_search_hint)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            this.filters = arrayOf(InputFilter.LengthFilter(200))
            setBackgroundResource(R.drawable.bg_admin_input_field)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minHeight = dp(48)
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setText(appliedQuery)
        }
        fun applySearch() {
            if (!checkScope()) return
            WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
            appliedQuery = search.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            loadPage(1)
        }
        search.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_SEARCH).also { if (it) applySearch() }
        }
        val searchButton = placeButton(R.string.admin_users_search_action, R.id.btn_admin_users_search) {
            applySearch()
        }
        filters.addView(row().apply {
            addView(search, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            addView(searchButton)
        })

        val roleGroup = filterGroup(
            ROLE_CHIP_IDS,
            ROLE_CHIP_LABELS.map(::getString),
            roleFilter.ordinal
        ) { index ->
            val next = AdminUserRoleFilter.entries[index]
            if (next != roleFilter) {
                roleFilter = next
                loadPage(1)
            }
        }
        val statusGroup = filterGroup(
            STATUS_CHIP_IDS,
            STATUS_CHIP_LABELS.map(::getString),
            statusFilter.ordinal
        ) { index ->
            val next = AdminUserStatusFilter.entries[index]
            if (next != statusFilter) {
                statusFilter = next
                loadPage(1)
            }
        }

        filters.addView(text(getString(R.string.admin_users_filter_role), bold = true).apply {
            setPadding(0, dp(10), 0, dp(2))
        })
        filters.addView(roleGroup)
        filters.addView(text(getString(R.string.admin_users_filter_status), bold = true).apply {
            setPadding(0, dp(8), 0, dp(2))
        })
        filters.addView(statusGroup)

        val createButton = placeButton(R.string.admin_users_create_button, R.id.btn_admin_users_create, primary = true) {
            if (checkScope()) startActivity(Intent(this, AdminCreateUserActivity::class.java))
        }
        filters.addView(createButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val status = text("", color = MUTED).apply {
            id = R.id.tv_admin_users_status
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        val retry = placeButton(R.string.admin_overview_retry, R.id.btn_admin_users_retry) { loadPage(1) }
        val list = LinearLayout(this).apply {
            id = R.id.layout_admin_users_list
            orientation = LinearLayout.VERTICAL
        }
        val more = placeButton(R.string.admin_users_load_more, R.id.btn_admin_users_load_more) {
            loadPage(page + 1)
        }
        content.removeAllViews()
        for (view in listOf(filters, status, retry, list, more)) content.addView(view)
        views = Results(status, retry, list, more)
        loadPage(1)
    }

    private fun filterGroup(ids: List<Int>, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) =
        ChipGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            ids.forEachIndexed { index, chipId ->
                addView(Chip(this@AdminUsersActivity).apply {
                    id = chipId
                    text = labels[index]
                    isCheckable = true
                    setEnsureMinTouchTargetSize(true)
                })
            }
            check(ids[selected])
            setOnCheckedStateChangeListener { _, checkedIds ->
                val index = ids.indexOf(checkedIds.singleOrNull())
                if (index >= 0 && checkScope()) onSelect(index)
            }
        }

    private fun loadPage(requestedPage: Int) {
        val current = views ?: return
        if (!checkScope()) return
        job?.cancel()
        if (requestedPage == 1) {
            page = 0
            items.clear()
            current.list.removeAllViews()
        }
        current.more.visibility = View.GONE
        current.retry.visibility = View.GONE
        current.status.setStatus(R.string.admin_users_loading)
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
                current.status.setStatus(R.string.admin_users_empty.takeIf { items.isEmpty() })
                current.more.visibility = if (result.hasMore) View.VISIBLE else View.GONE
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) {
                    current.status.setStatus(R.string.admin_users_load_error)
                    current.retry.visibility = View.VISIBLE
                    current.retry.setOnClickListener { loadPage(requestedPage) }
                }
            }
        }
    }

    private fun renderItems(current: Results) {
        current.list.removeAllViews()
        items.values.forEach { user ->
            current.list.addView(card().apply {
                addView(text(user.name, 17f, INK, bold = true))
                addView(text(getString(R.string.admin_users_row_meta, user.email, roleLabel(user.role)), color = MUTED))
                addView(text(getString(R.string.admin_users_row_uid, user.uid), 12f, MUTED).apply {
                    setPadding(0, dp(2), 0, 0)
                })
                user.location?.let { loc ->
                    addView(text(getString(R.string.admin_users_row_location, loc), 13f, MUTED).apply {
                        setPadding(0, dp(2), 0, 0)
                    })
                }
                addView(row().apply {
                    setPadding(0, dp(8), 0, 0)
                    addView(statusBadge(user.status))
                    if (user.uid == boundIdentity.uid) {
                        addView(text(getString(R.string.admin_users_badge_self), 12f, TEAL, bold = true).apply {
                            setBackgroundResource(R.drawable.bg_admin_badge_soft)
                            setPadding(dp(10), dp(5), dp(10), dp(5))
                            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
                        })
                    }
                })
                addView(placeButton(R.string.admin_users_open_detail) { openDetail(user.uid) }.apply {
                    contentDescription = "${getString(R.string.admin_users_open_detail)} ${user.email}"
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                })
            })
        }
    }

    private fun statusBadge(status: AdminUserStatus) = text(
        getString(
            when (status) {
                AdminUserStatus.ACTIVE -> R.string.admin_users_badge_active
                AdminUserStatus.LOCKED -> R.string.admin_users_badge_locked
                AdminUserStatus.DELETED -> R.string.admin_users_badge_deleted
            }
        ),
        12f,
        if (status == AdminUserStatus.ACTIVE) TEAL else INK,
        bold = true
    ).apply {
        setBackgroundResource(if (status == AdminUserStatus.ACTIVE) R.drawable.bg_admin_badge_soft else R.drawable.bg_admin_alert_peach)
        setPadding(dp(10), dp(5), dp(10), dp(5))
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

    private fun TextView.setStatus(@StringRes message: Int?) {
        if (message != null) setText(message) else text = ""
        visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private class Results(
        val status: TextView,
        val retry: AppCompatButton,
        val list: LinearLayout,
        val more: AppCompatButton
    )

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
