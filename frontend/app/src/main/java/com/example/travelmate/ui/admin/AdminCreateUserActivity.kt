package com.example.travelmate.ui.admin

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminAccountCreateErrorReason
import com.example.travelmate.data.remote.AdminAccountCreateException
import com.example.travelmate.data.remote.AdminAccountRole
import com.example.travelmate.data.remote.AdminAccountValidationError
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.CreatedAdminAccount
import com.example.travelmate.data.remote.NewAdminAccount
import com.example.travelmate.data.remote.NewAdminAccountResult
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException

class AdminCreateUserActivity : VerifiedAdminActivity() {
    private var form: Form? = null
    private var confirmation: AlertDialog? = null
    private var pendingAccount: NewAdminAccount? = null
    private var submitJob: Job? = null
    private var awaitingServer = false
    private var outcomeUnknown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        outcomeUnknown = savedInstanceState?.getBoolean(STATE_OUTCOME_UNKNOWN) == true
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Preserve only the warning, never a draft, request, or server result.
        outState.putBoolean(STATE_OUTCOME_UNKNOWN, awaitingServer || outcomeUnknown)
    }

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_create_user)
        findViewById<View>(R.id.btn_admin_create_back).setOnClickListener { finish() }
        return findViewById<LinearLayout>(R.id.admin_create_user_content).apply {
            if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            }
        }
    }

    override fun renderOverview(overview: AdminOverview) {
        content.removeAllViews()
        content.addView(card().apply {
            addView(text(getString(R.string.admin_create_user_notice), 14f, MUTED))
        })
        val fields = card()
        val email = fields.field(R.id.et_admin_create_email, R.string.admin_create_user_email_label,
            R.string.admin_create_user_email_hint, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val name = fields.field(R.id.et_admin_create_name, R.string.admin_create_user_name_label,
            R.string.admin_create_user_name_hint, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val password = fields.field(R.id.et_admin_create_password, R.string.admin_create_user_password_label,
            R.string.admin_create_user_password_hint, InputType.TYPE_TEXT_VARIATION_PASSWORD)
        fields.addView(text(getString(R.string.admin_create_user_role_label), bold = true).apply {
            setPadding(0, dp(16), 0, 0)
        })
        val roles = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(roleOption(R.id.rb_admin_create_role_user, R.string.admin_create_user_role_user))
            addView(roleOption(R.id.rb_admin_create_role_admin, R.string.admin_create_user_role_admin))
            check(R.id.rb_admin_create_role_user)
        }
        val warning = text(getString(R.string.admin_create_user_role_admin_warning), 14f, INK).apply {
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        roles.setOnCheckedChangeListener { _, id ->
            warning.visibility = if (id == R.id.rb_admin_create_role_admin) View.VISIBLE else View.GONE
        }
        val attested = AppCompatCheckBox(this).apply {
            id = R.id.cb_admin_create_email_verified
            setText(R.string.admin_create_user_attestation_label)
            minHeight = dp(48)
        }
        email.doAfterTextChanged { attested.isChecked = false }
        fields.addView(roles)
        fields.addView(warning)
        fields.addView(attested)
        content.addView(fields)

        val status = text("", 14f, INK).apply {
            id = R.id.tv_admin_create_error
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        val pending = row().apply {
            id = R.id.layout_admin_create_pending
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(ProgressBar(this@AdminCreateUserActivity).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
            addView(text(getString(R.string.admin_create_user_pending), 14f, MUTED))
        }
        val submit = AppCompatButton(this).apply {
            id = R.id.btn_admin_create_submit
            setText(R.string.admin_create_user_submit)
            isAllCaps = false
            minHeight = dp(48)
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_admin_button_primary)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            setOnClickListener { submit() }
        }
        content.addView(status)
        content.addView(pending)
        content.addView(submit)
        form = Form(email, name, password, roles, attested, status, pending, submit)
        if (outcomeUnknown) form?.showError(R.string.admin_create_user_error_unavailable)
    }

    private fun LinearLayout.field(id: Int, @StringRes label: Int, @StringRes hint: Int, input: Int): AppCompatEditText {
        addView(text(getString(label), bold = true).apply {
            labelFor = id
            setPadding(0, dp(8), 0, dp(4))
        })
        return AppCompatEditText(this@AdminCreateUserActivity).apply {
            this.id = id
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or input
            imeOptions = if (input == InputType.TYPE_TEXT_VARIATION_PASSWORD) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
            setHint(hint)
            minHeight = dp(48)
            setBackgroundResource(R.drawable.bg_admin_input_field)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            this@field.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun roleOption(id: Int, @StringRes label: Int) = AppCompatRadioButton(this).apply {
        this.id = id
        setText(label)
        minHeight = dp(48)
    }

    private fun submit() {
        val currentForm = form ?: return
        if (pendingAccount != null || !checkScope()) return
        WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
        if (!currentForm.attested.isChecked) {
            currentForm.password.text?.clear()
            currentForm.showError(R.string.admin_create_user_error_attestation)
            return
        }
        val role = if (currentForm.roles.checkedRadioButtonId == R.id.rb_admin_create_role_admin) {
            AdminAccountRole.ADMIN
        } else {
            AdminAccountRole.USER
        }
        val password = currentForm.password.text?.let { value ->
            CharArray(value.length) { value[it] }.also { value.clear() }
        } ?: CharArray(0)
        val result = NewAdminAccount.validated(
            currentForm.email.text?.toString().orEmpty(),
            password,
            currentForm.name.text?.toString().orEmpty(),
            role
        )
        when (result) {
            is NewAdminAccountResult.Invalid -> currentForm.showError(when (result.error) {
                AdminAccountValidationError.INVALID_EMAIL -> R.string.admin_create_user_error_email
                AdminAccountValidationError.INVALID_PASSWORD -> R.string.admin_create_user_error_password
                AdminAccountValidationError.INVALID_NAME -> R.string.admin_create_user_error_name
            })
            is NewAdminAccountResult.Valid -> {
                pendingAccount = result.account
                currentForm.status.visibility = View.GONE
                if (role == AdminAccountRole.ADMIN) confirmAdmin(result.account) else send(result.account)
            }
        }
    }

    private fun confirmAdmin(account: NewAdminAccount) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.admin_create_user_confirm_admin_title)
            .setMessage(getString(R.string.admin_create_user_confirm_admin_message, account.email))
            .setNegativeButton(R.string.admin_create_user_cancel, null)
            .setPositiveButton(R.string.admin_create_user_confirm_admin_action) { _, _ -> send(account) }
            .create()
        confirmation = dialog
        dialog.setOnDismissListener {
            if (confirmation === dialog) confirmation = null
            if (pendingAccount === account && !awaitingServer) {
                account.clearPassword()
                pendingAccount = null
            }
        }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    private fun send(account: NewAdminAccount) {
        val currentForm = form ?: return
        if (pendingAccount !== account || awaitingServer || !checkScope()) return
        awaitingServer = true
        outcomeUnknown = false
        currentForm.setPending(true)
        currentForm.attested.isChecked = false
        submitJob = lifecycleScope.launch {
            try {
                val result = testSource?.create?.invoke(boundIdentity, account) ?: gateway.createUser(boundIdentity, account)
                ensureActive()
                if (checkScope()) showSuccess(result)
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) {
                    awaitingServer = false
                    showStatus(if (error.isUnauthorized) R.string.admin_overview_auth_required else R.string.admin_overview_forbidden)
                }
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    val problem = error as? AdminAccountCreateException
                    val reference = problem?.recoveryId
                    outcomeUnknown = problem?.reason !in setOf(AdminAccountCreateErrorReason.DUPLICATE_EMAIL, AdminAccountCreateErrorReason.VALIDATION)
                    if (problem?.reason == AdminAccountCreateErrorReason.RECOVERY_REQUIRED && reference != null) {
                        currentForm.status.text = getString(R.string.admin_create_user_error_recovery, reference)
                        currentForm.status.visibility = View.VISIBLE
                    } else {
                        currentForm.showError(when (problem?.reason) {
                            AdminAccountCreateErrorReason.DUPLICATE_EMAIL -> R.string.admin_create_user_error_duplicate
                            AdminAccountCreateErrorReason.VALIDATION -> R.string.admin_create_user_error_validation
                            else -> R.string.admin_create_user_error_unavailable
                        })
                    }
                }
            } finally {
                account.clearPassword()
                if (pendingAccount === account) {
                    pendingAccount = null
                    awaitingServer = false
                    if (form === currentForm) currentForm.setPending(false)
                }
            }
        }
    }

    private fun showSuccess(result: CreatedAdminAccount) {
        form?.clear()
        form = null
        content.removeAllViews()
        content.addView(card().apply {
            id = R.id.layout_admin_create_result
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(text(getString(R.string.admin_create_user_success_title), 18f, bold = true).apply {
                setPadding(0, 0, 0, dp(8))
            })
            addView(text(getString(R.string.admin_create_user_result_uid, result.uid)).apply {
                id = R.id.tv_admin_created_uid
            })
            addView(text(getString(R.string.admin_create_user_result_email, result.email)).apply {
                id = R.id.tv_admin_created_email
            })
            addView(text(getString(R.string.admin_create_user_result_name, result.name)).apply {
                id = R.id.tv_admin_created_name
            })
            val role = if (result.role == AdminAccountRole.ADMIN) R.string.admin_create_user_role_admin else R.string.admin_create_user_role_user
            addView(text(getString(R.string.admin_create_user_result_role, getString(role))).apply {
                id = R.id.tv_admin_created_role
            })
        })
        findViewById<View>(R.id.scroll_admin_create_user).scrollTo(0, 0)
    }

    override fun clearSensitiveViews() {
        if (awaitingServer) outcomeUnknown = true
        awaitingServer = false
        pendingAccount?.clearPassword()
        pendingAccount = null
        confirmation?.dismiss()
        confirmation = null
        submitJob?.cancel()
        submitJob = null
        form?.clear()
        form = null
    }

    private class Form(
        val email: AppCompatEditText,
        val name: AppCompatEditText,
        val password: AppCompatEditText,
        val roles: RadioGroup,
        val attested: AppCompatCheckBox,
        val status: TextView,
        val pending: View,
        val submit: AppCompatButton
    ) {
        fun clear() {
            password.text?.clear()
            email.text?.clear()
            name.text?.clear()
        }

        fun showError(@StringRes message: Int) {
            status.setText(message)
            status.visibility = View.VISIBLE
        }

        fun setPending(active: Boolean) {
            pending.visibility = if (active) View.VISIBLE else View.GONE
            for (view in listOf(email, name, password, attested, submit)) view.isEnabled = !active
            for (i in 0 until roles.childCount) roles.getChildAt(i).isEnabled = !active
            submit.alpha = if (active) 0.55f else 1f
        }
    }

    private companion object { const val STATE_OUTCOME_UNKNOWN = "admin_create_outcome_unknown" }
}
