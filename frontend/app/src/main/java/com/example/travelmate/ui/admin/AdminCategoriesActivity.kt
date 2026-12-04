package com.example.travelmate.ui.admin

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminCategory
import com.example.travelmate.data.remote.AdminCategoryApiException
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.text
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

class AdminCategoriesActivity : VerifiedAdminActivity() {
    private var job: Job? = null
    private var dialog: AlertDialog? = null
    private var deleting = false
    private var pendingNotice: Int? = null

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_categories)
        findViewById<View>(R.id.btn_admin_categories_back).setOnClickListener { finish() }
        return findViewById(R.id.admin_categories_content)
    }

    override fun renderOverview(overview: AdminOverview) = loadRows()

    private fun loadRows() {
        job = lifecycleScope.launch {
            try {
                val rows = testSource?.listCategories?.invoke(boundIdentity) ?: gateway.listCategories(boundIdentity)
                ensureActive()
                if (checkScope()) renderRows(rows)
            } catch (e: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(e)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) showStatus(R.string.admin_overview_load_error, retry = true)
            }
        }
    }

    private fun renderRows(rows: List<AdminCategory>) {
        content.removeAllViews()
        val active = rows.count { !it.isHidden }
        val add = adminDirectoryAddButton(R.string.admin_categories_add, R.id.btn_admin_category_add) { openEditor(null) }
        content.addView(adminDirectoryIntro(R.string.admin_categories_subtitle, getString(R.string.admin_categories_rules), add))
        pendingNotice?.let { message ->
            content.addView(card(paddingDp = 12).apply {
                addView(text(getString(message), 14f, DANGER_INK, bold = true).apply {
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                })
            })
            pendingNotice = null
        }
        content.addView(text(getString(R.string.admin_categories_summary, active, rows.size - active), 13f, MUTED, semibold = true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        rows.forEach { content.addView(categoryCard(it)) }
    }

    private fun categoryCard(category: AdminCategory): LinearLayout = adminDirectoryCard().apply {
        val (iconTint, iconBackground) = categoryPalette(category.icon)
        val icon = ImageView(this@AdminCategoriesActivity).apply {
            setImageResource(categoryIcon(category.icon))
            imageTintList = ColorStateList.valueOf(iconTint)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                setColor(iconBackground)
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val body = adminRecordIdentityText().apply {
            addView(adminRecordTitle(category.name))
            addView(text(getString(R.string.admin_categories_links, category.placeCount), 13f, MUTED).apply {
                setPadding(0, dp(3), 0, 0)
            })
            if (category.isBuiltIn) {
                addView(text(getString(R.string.admin_categories_planner), 12f, MUTED).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            }
        }
        addView(adminRecordIdentityRow(icon, 42, body))
        val visibility = adminVisibilityBadge(category.isHidden, R.string.admin_categories_active, R.string.admin_categories_hidden)
        val edit = adminActionButton(R.string.admin_categories_edit_action) { openEditor(category.code) }.apply {
            contentDescription = getString(R.string.admin_categories_edit_a11y, category.name)
        }
        if (!category.isBuiltIn && category.placeCount == 0) {
            val delete = adminActionButton(R.string.admin_categories_delete_action, tone = AdminButtonTone.DANGER) {
                confirmDelete(category)
            }.apply { contentDescription = getString(R.string.admin_categories_delete_a11y, category.name) }
            addView(adminRecordFooter(visibility, edit, delete))
        } else {
            addView(adminRecordFooter(visibility, edit))
        }
    }

    private fun openEditor(code: String?) {
        if (!deleting && checkScope()) startActivity(Intent(this, AdminCategoryEditActivity::class.java).apply {
            code?.let { putExtra(AdminCategoryEditActivity.EXTRA_CODE, it) }
        })
    }

    private fun confirmDelete(category: AdminCategory) {
        if (!checkScope() || deleting || dialog?.isShowing == true || category.isBuiltIn || category.placeCount != 0) return
        dialog = AlertDialog.Builder(this).setTitle(R.string.admin_categories_delete)
            .setMessage(getString(R.string.admin_categories_delete_note, category.name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.admin_categories_delete_action) { _, _ -> deleteCategory(category) }.show()
    }

    private fun deleteCategory(category: AdminCategory) {
        if (!checkScope() || deleting) return
        showStatus(R.string.admin_overview_loading, loading = true)
        deleting = true
        job = lifecycleScope.launch {
            try {
                gateway.deleteCategory(boundIdentity, category)
                ensureActive()
                if (checkScope()) Toast.makeText(this@AdminCategoriesActivity, R.string.admin_categories_deleted, Toast.LENGTH_SHORT).show()
            } catch (e: AdminRejectedException) {
                ensureActive()
                if (checkScope()) { deleting = false; showRejected(e) }
                return@launch
            } catch (e: IOException) {
                ensureActive()
                pendingNotice = when ((e as? AdminCategoryApiException)?.problem) {
                    "category_in_use" -> R.string.admin_categories_linked
                    "category_version_conflict" -> R.string.admin_categories_stale_refreshed
                    "category_protected" -> R.string.admin_categories_protected
                    else -> if ((e as? AdminCategoryApiException)?.status == 404) R.string.admin_categories_missing
                        else R.string.admin_categories_uncertain
                }
            }
            deleting = false
            if (checkScope()) loadRows()
        }
    }

    override fun clearSensitiveViews() {
        if (deleting) pendingNotice = R.string.admin_categories_uncertain
        deleting = false
        job?.cancel()
        job = null
        dialog?.dismiss()
        dialog = null
    }
}

internal fun categoryIcon(key: String) = when (key) {
    "beach" -> R.drawable.ic_beach
    "nature" -> R.drawable.ic_mountain
    "food" -> R.drawable.ic_food
    "culture" -> R.drawable.ic_culture
    "city" -> R.drawable.ic_map_pin
    else -> R.drawable.ic_star
}

private fun categoryPalette(key: String): Pair<Int, Int> = when (key) {
    "nature" -> 0xFF08754F.toInt() to 0xFFE6F4EA.toInt()
    "food" -> 0xFF945200.toInt() to 0xFFFEF3C7.toInt()
    "culture" -> 0xFF6D39C0.toInt() to 0xFFEDE9FE.toInt()
    "city" -> 0xFF475569.toInt() to 0xFFF1F5F9.toInt()
    else -> TEAL to 0xFFDEF2EF.toInt()
}
