package com.example.travelmate.auth.ui

import android.text.method.PasswordTransformationMethod
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.travelmate.R

/** Hành vi chung của biểu mẫu; mỗi màn hình xác thực có view và các listener riêng. */
abstract class AuthFormFragment(layout: Int) : Fragment(layout) {
    protected val host get() = requireActivity() as AuthActivity
    protected fun edit(id: Int): EditText = requireView().findViewById(id)
    protected fun text(id: Int): TextView = requireView().findViewById(id)
    protected fun value(id: Int) = edit(id).text.toString()
    protected fun click(id: Int, action: () -> Unit) {
        requireView().findViewById<View>(id).setOnClickListener { action() }
    }
    protected fun done(id: Int, action: () -> Unit) {
        edit(id).setOnEditorActionListener { _, code, _ ->
            if (code == EditorInfo.IME_ACTION_DONE) { action(); true } else false
        }
    }
    protected fun toggle(fieldId: Int, toggleId: Int) {
        val field = edit(fieldId)
        val toggle = requireView().findViewById<ImageButton>(toggleId)
        toggle.setOnClickListener {
            val show = field.transformationMethod is PasswordTransformationMethod
            val selection = field.selectionStart.coerceAtLeast(0)
            field.transformationMethod = if (show) null else PasswordTransformationMethod.getInstance()
            field.setSelection(selection.coerceAtMost(field.length()))
            toggle.setImageResource(if (show) R.drawable.auth_ic_eye_off else R.drawable.auth_ic_eye)
            toggle.contentDescription = getString(if (show) R.string.auth_hide_password else R.string.auth_show_password)
        }
    }
    protected fun validEmail(email: String, field: Int): Boolean {
        edit(field).error = null
        if (email.isBlank()) { fieldError(field, R.string.auth_err_email_empty); return false }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) { fieldError(field, R.string.auth_err_email_invalid); return false }
        return true
    }
    protected fun fieldError(id: Int, message: Int) {
        edit(id).error = getString(message)
        edit(id).requestFocus()
    }
    protected fun showError(id: Int, message: String) {
        text(id).apply {
            if (text.toString() != message) text = message
            visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        }
    }
    protected fun liveError(id: Int) {
        text(id).accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
}
