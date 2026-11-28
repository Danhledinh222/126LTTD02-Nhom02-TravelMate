package com.example.travelmate.ui.auth

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Parcelable
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.text.method.PasswordTransformationMethod
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.BundleCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.domain.validation.AuthValidation
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Chứa bốn biểu mẫu xác thực và giữ lại các view khi chuyển giữa các chế độ. */
class AuthActivity : AppCompatActivity() {
    enum class Mode { LOGIN, REGISTER, FORGOT, CHECK }
    private var mode = Mode.LOGIN
    internal lateinit var authRepository: AuthRepository
        private set
    private lateinit var scroll: NestedScrollView
    internal var resetEmail = ""
    private var notice = ""
    private var topInset = 0
    private var resetDialog: AlertDialog? = null
    private var resetView: View? = null
    private var loadingView: View? = null
    private var openingHome = false
    private val loginModel by lazy { ViewModelProvider(this)[LoginViewModel::class.java] }
    internal val loginFragment get() = supportFragmentManager.findFragmentByTag(Mode.LOGIN.name) as LoginFragment
    internal val forgotFragment get() = supportFragmentManager.findFragmentByTag(Mode.FORGOT.name) as ForgotFragment

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContentView(R.layout.auth_activity)
        authRepository = AuthRepository.from(this)
        scroll = findViewById(R.id.auth_scroll)
        if (savedInstanceState == null && authRepository.isSignedIn()) { openHome(); return }
        mode = savedInstanceState?.getString("auth_mode")?.let { value -> Mode.entries.firstOrNull { it.name == value } } ?: Mode.LOGIN
        resetEmail = savedInstanceState?.getString("auth_reset_email").orEmpty()
        notice = savedInstanceState?.getString("auth_notice").orEmpty()
        findViewById<TextView>(R.id.auth_wordmark).text = HtmlCompat.fromHtml(getString(R.string.auth_brand_title), HtmlCompat.FROM_HTML_MODE_LEGACY)
        // Giao dịch được thực hiện đồng bộ để Activity.findViewById có thể truy cập các ID và
        // bản nháp của các bảng được khôi phục vẫn gắn với giao diện dù vùng chứa bị ẩn.
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.auth_login_container, LoginFragment(), Mode.LOGIN.name)
                .add(R.id.auth_register_container, RegisterFragment(), Mode.REGISTER.name)
                .add(R.id.auth_forgot_container, ForgotFragment(), Mode.FORGOT.name)
                .add(R.id.auth_check_container, CheckEmailFragment(), Mode.CHECK.name)
                .commitNow()
        }
        configureInsets()
        loginModel.state.observe(this) { state ->
            if (!openingHome) {
                if (state.busy) showLoading(false) else hideLoading()
            }
            state.demoResetSuccess?.let { ok ->
                loginModel.consumeDemoResetResult()
                if (ok) {
                    resetDialog?.dismiss()
                    loginFragment.setEmailAndClearPassword(resetEmail)
                    navigate(Mode.LOGIN, getString(R.string.auth_success_password_reset))
                } else {
                    resetView?.findViewById<TextView>(R.id.auth_reset_error)?.apply {
                        val message = getString(R.string.auth_err_reset_no_pending)
                        if (text.toString() != message) text = message
                        visibility = View.VISIBLE
                    }
                }
            }
        }
        findViewById<View>(R.id.auth_back).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (loginModel.state.value?.busy == true || openingHome) return
                when (mode) {
                    Mode.CHECK -> navigate(Mode.FORGOT)
                    Mode.REGISTER, Mode.FORGOT -> navigate(Mode.LOGIN)
                    Mode.LOGIN -> finish()
                }
            }
        })
        render()
        if (savedInstanceState?.getBoolean("auth_reset_open") == true && mode == Mode.CHECK) {
            showResetDialog(BundleCompat.getSparseParcelableArray(savedInstanceState, "auth_reset_views", Parcelable::class.java))
        }
    }

    private fun configureInsets() {
        val row = findViewById<View>(R.id.auth_brand_row)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            topInset = safe.top
            row.setPadding(dp(24) + safe.left, dp(18) + safe.top, dp(24) + safe.right, 0)
            view.setPadding(safe.left, 0, safe.right, maxOf(safe.bottom, ime.bottom))
            updateHeader()
            insets
        }
        ViewCompat.requestApplyInsets(scroll)
    }

    private fun render() {
        val pairs = listOf(
            Mode.LOGIN to (R.id.auth_login_container to R.id.auth_login_panel),
            Mode.REGISTER to (R.id.auth_register_container to R.id.auth_register_panel),
            Mode.FORGOT to (R.id.auth_forgot_container to R.id.auth_forgot_panel),
            Mode.CHECK to (R.id.auth_check_container to R.id.auth_check_panel)
        )
        pairs.forEach { (screen, ids) ->
            val visible = if (screen == mode) View.VISIBLE else View.GONE
            findViewById<View>(ids.first)?.visibility = visible
            findViewById<View>(ids.second)?.visibility = visible
        }
        findViewById<View>(R.id.auth_back).visibility = if (mode == Mode.LOGIN) View.GONE else View.VISIBLE
        (supportFragmentManager.findFragmentByTag(Mode.CHECK.name) as? CheckEmailFragment)?.updateEmail()
        updateHeader()
        if (notice.isNotBlank() && mode == Mode.LOGIN) loginFragment.showNotice(notice)
    }

    private fun updateHeader() {
        findViewById<View>(R.id.auth_header).layoutParams = findViewById<View>(R.id.auth_header).layoutParams.apply {
            height = dp(if (mode == Mode.REGISTER) 184 else 260) + maxOf(0, topInset - dp(28))
        }
        findViewById<View>(R.id.auth_logo).layoutParams = findViewById<View>(R.id.auth_logo).layoutParams.apply {
            width = dp(if (mode == Mode.LOGIN) 44 else 36)
            height = width
        }
        val headline = findViewById<TextView>(R.id.auth_headline)
        headline.setText(when (mode) {
            Mode.LOGIN -> R.string.auth_header_login
            Mode.REGISTER -> R.string.auth_header_register
            Mode.FORGOT -> R.string.auth_header_forgot
            Mode.CHECK -> R.string.auth_header_check
        })
        headline.textSize = when (mode) { Mode.LOGIN -> 28f; Mode.REGISTER -> 16f; else -> 24f }
        headline.typeface = androidx.core.content.res.ResourcesCompat.getFont(this, if (mode == Mode.LOGIN) R.font.inter_bold else R.font.inter_semibold)
        (headline.layoutParams as android.widget.FrameLayout.LayoutParams).bottomMargin = dp(if (mode == Mode.REGISTER) 42 else 48)
    }

    internal fun navigate(next: Mode, message: String = "") {
        hideKeyboard()
        currentFocus?.clearFocus()
        mode = next
        notice = message
        loginFragment.showNotice("")
        (supportFragmentManager.findFragmentByTag(Mode.REGISTER.name) as RegisterFragment).clearErrors()
        forgotFragment.clearError()
        render()
        scroll.post { scroll.scrollTo(0, 0) }
    }
    internal fun setNotice(value: String) { notice = value }
    internal fun clearNotice() { notice = "" }

    internal fun showResetDialog(restoredViews: SparseArray<Parcelable>? = null) {
        if (resetDialog?.isShowing == true) return
        val content = layoutInflater.inflate(R.layout.auth_reset_dialog, null)
        content.findViewById<TextView>(R.id.auth_reset_error).accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        resetView = content
        configurePasswordToggle(R.id.auth_reset_password, R.id.auth_reset_toggle, content)
        configurePasswordToggle(R.id.auth_reset_confirm, R.id.auth_reset_confirm_toggle, content)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.auth_reset_dialog_title)
            .setView(content)
            .setNegativeButton(R.string.auth_button_cancel, null)
            .setPositiveButton(R.string.auth_button_update_password, null)
            .create()
        resetDialog = dialog
        dialog.setOnDismissListener { resetDialog = null; resetView = null }
        dialog.setOnShowListener {
            restoredViews?.let { content.restoreHierarchyState(it) }
            val submit = {
                if (loginModel.state.value?.busy != true) {
                    val password = content.findViewById<EditText>(R.id.auth_reset_password).text.toString()
                    val confirmation = content.findViewById<EditText>(R.id.auth_reset_confirm).text.toString()
                    val error = when {
                        !AuthValidation.validPassword(password) -> getString(R.string.auth_err_password_rule)
                        password != confirmation -> getString(R.string.auth_err_password_mismatch)
                        else -> ""
                    }
                    content.findViewById<TextView>(R.id.auth_reset_error).apply {
                        if (text.toString() != error) text = error
                        visibility = if (error.isEmpty()) View.GONE else View.VISIBLE
                    }
                    if (error.isEmpty()) {
                        loginModel.resetDemoPassword(password)
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
            content.findViewById<EditText>(R.id.auth_reset_confirm).setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) { submit(); true } else false
            }
        }
        dialog.show()
    }

    private fun configurePasswordToggle(fieldId: Int, toggleId: Int, root: View) {
        val field = root.findViewById<EditText>(fieldId)
        val toggle = root.findViewById<ImageButton>(toggleId)
        toggle.setOnClickListener {
            val show = field.transformationMethod is PasswordTransformationMethod
            val selection = field.selectionStart.coerceAtLeast(0)
            field.transformationMethod = if (show) null else PasswordTransformationMethod.getInstance()
            field.setSelection(selection.coerceAtMost(field.length()))
            toggle.setImageResource(if (show) R.drawable.auth_ic_eye_off else R.drawable.auth_ic_eye)
            toggle.contentDescription = getString(if (show) R.string.auth_hide_password else R.string.auth_show_password)
        }
    }

    internal fun showSocialInfo() {
        MaterialAlertDialogBuilder(this).setTitle(R.string.auth_social_dialog_title)
            .setMessage(R.string.auth_social_dialog_body)
            .setPositiveButton(R.string.auth_dialog_close, null).show()
    }
    internal fun infoDialog(title: Int, body: Int) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(body).setPositiveButton(R.string.auth_dialog_close, null).show()
    }

    internal fun showLoading(home: Boolean) {
        val parent = findViewById<ViewGroup>(android.R.id.content)
        val overlay = loadingView ?: layoutInflater.inflate(R.layout.view_auth_loading, parent, false).also {
            parent.addView(it)
            loadingView = it
        }
        overlay.findViewById<TextView>(R.id.auth_loading_title).setText(if (home) R.string.loading_home_title else R.string.loading_login_title)
        overlay.findViewById<TextView>(R.id.auth_loading_body).setText(if (home) R.string.loading_home_body else R.string.loading_login_body)
        scroll.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        ViewCompat.setOnApplyWindowInsetsListener(overlay) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(overlay)
        androidx.core.view.WindowCompat.getInsetsController(window, overlay).isAppearanceLightStatusBars = true
    }
    internal fun hideLoading() {
        loadingView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        loadingView = null
        scroll.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        androidx.core.view.WindowCompat.getInsetsController(window, scroll).isAppearanceLightStatusBars = false
    }
    internal fun openHome() {
        if (openingHome) return
        openingHome = true
        hideKeyboard()
        showLoading(true)
        loadingView?.postOnAnimation {
            if (!isFinishing && !isDestroyed) {
                val homeIntent = Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                val options = android.app.ActivityOptions.makeCustomAnimation(
                    this, R.anim.screen_fade_in, R.anim.screen_fade_out
                ).toBundle()
                startActivity(homeIntent, options)
                finish()
            }
        }
    }
    internal fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(scroll.windowToken, 0)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("auth_mode", mode.name)
        outState.putString("auth_reset_email", resetEmail)
        outState.putString("auth_notice", notice)
        if (resetDialog?.isShowing == true) {
            outState.putBoolean("auth_reset_open", true)
            val state = SparseArray<Parcelable>()
            resetView?.saveHierarchyState(state)
            outState.putSparseParcelableArray("auth_reset_views", state)
        }
    }
    companion object {
        fun intent(context: Context): Intent = Intent(context, AuthActivity::class.java)
    }
}
