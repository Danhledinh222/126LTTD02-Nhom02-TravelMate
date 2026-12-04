package com.example.travelmate.ui.admin

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.BuildConfig
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminGateway
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.TripScope
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

/** Sensitive views are valid only in the foreground, after a server check for this exact session. */
abstract class VerifiedAdminActivity : AppCompatActivity() {
    internal val testSource by lazy { if (BuildConfig.DEBUG) AdminDashboardActivity.debugSource else null }
    internal val gateway by lazy { AdminGateway.from(applicationContext) }
    private val session by lazy {
        testSource?.session ?: AuthRepository.from(this).takeIf { it.isAdmin() }?.firebaseSession
    }
    internal lateinit var boundIdentity: FirebaseSession.Identity.Online
        private set
    protected lateinit var content: LinearLayout
        private set
    private var loadJob: Job? = null
    private var scopeJob: Job? = null
    private var tabBar: View? = null

    protected abstract fun installShell(): LinearLayout
    protected abstract fun renderOverview(overview: AdminOverview)
    protected open fun clearSensitiveViews() {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val identity = adminIdentity()
        if (identity == null || (savedInstanceState != null &&
                savedInstanceState.getString(STATE_SCOPE) != TripScope.key(identity))) {
            closeForScopeLoss()
            return
        }
        boundIdentity = identity
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        content = installShell().apply { isSaveFromParentEnabled = false }
        tabBar = AdminNavHelper.installTabs(this, ::checkScope)
        AdminNavHelper.applySystemInsets(this)
    }

    override fun onResume() {
        super.onResume()
        if (!::content.isInitialized || !checkScope()) return
        loadOverview()
        scopeJob = lifecycleScope.launch {
            while (!isFinishing) {
                delay(250L)
                if (!checkScope()) break
            }
        }
    }

    override fun onPause() {
        clearForeground()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::boundIdentity.isInitialized && adminIdentity() === boundIdentity) {
            outState.putString(STATE_SCOPE, TripScope.key(boundIdentity))
        }
    }

    private fun adminIdentity(): FirebaseSession.Identity.Online? =
        (session?.activeIdentity() as? FirebaseSession.Identity.Online)?.takeIf {
            it.uid.isNotBlank() && it.role == "admin"
        }

    protected fun hasBoundAdminIdentity(): Boolean =
        ::boundIdentity.isInitialized && adminIdentity() === boundIdentity

    protected fun checkScope(): Boolean {
        if (isFinishing || isDestroyed) return false
        if (hasBoundAdminIdentity()) return true
        closeForScopeLoss()
        return false
    }

    private fun clearForeground() {
        scopeJob?.cancel()
        loadJob?.cancel()
        tabBar?.visibility = View.GONE
        if (::content.isInitialized) {
            clearSensitiveViews()
            content.removeAllViews()
        }
    }

    private fun closeForScopeLoss() {
        clearForeground()
        if (!isFinishing && !isDestroyed) {
            Toast.makeText(this, R.string.admin_overview_forbidden, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun loadOverview() {
        if (!checkScope()) return
        loadJob?.cancel()
        showStatus(R.string.admin_overview_loading, loading = true)
        loadJob = lifecycleScope.launch {
            try {
                val overview = testSource?.overview?.invoke(boundIdentity.uid) ?: gateway.overview(boundIdentity.uid)
                ensureActive()
                if (checkScope()) {
                    renderOverview(overview)
                    tabBar?.visibility = View.VISIBLE
                }
            } catch (rejected: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showStatus(if (rejected.isUnauthorized) R.string.admin_overview_auth_required else R.string.admin_overview_forbidden)
            } catch (_: IOException) {
                ensureActive()
                if (checkScope()) showStatus(R.string.admin_overview_load_error, retry = true)
            }
        }
    }

    protected fun showRejected(error: AdminRejectedException) {
        tabBar?.visibility = View.GONE
        showStatus(if (error.isUnauthorized) R.string.admin_overview_auth_required else R.string.admin_overview_forbidden)
    }

    protected fun showStatus(@StringRes message: Int, loading: Boolean = false, retry: Boolean = false) {
        clearSensitiveViews()
        content.removeAllViews()
        content.addView(card().apply {
            addView(row().apply {
                if (loading) {
                    addView(ProgressBar(this@VerifiedAdminActivity).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
                }
                addView(text(getString(message), 14f, MUTED).apply {
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
            })
            if (retry) addView(Button(this@VerifiedAdminActivity).apply {
                setText(R.string.admin_overview_retry)
                setOnClickListener { loadOverview() }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) }
            })
        })
    }

    private companion object { const val STATE_SCOPE = "admin_overview_scope" }
}
