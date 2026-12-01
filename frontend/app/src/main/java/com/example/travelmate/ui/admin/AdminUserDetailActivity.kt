package com.example.travelmate.ui.admin

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminAccountRole
import com.example.travelmate.data.remote.AdminManagedUser
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AdminUserApiException
import com.example.travelmate.data.remote.AdminUserErrorReason
import com.example.travelmate.data.remote.AdminUserProfileDraft
import com.example.travelmate.data.remote.AdminUserProfileValidationError
import com.example.travelmate.data.remote.AdminUserProfileValidationResult
import com.example.travelmate.data.remote.AdminUserStatus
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

class AdminUserDetailActivity : VerifiedAdminActivity() {
    private var targetUid: String? = null
    private var views: DetailViews? = null
    private var confirmation: AlertDialog? = null
    private var job: Job? = null
    private var awaitingServer = false
    private var outcomeUnknown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        targetUid = intent.getStringExtra(EXTRA_USER_UID)?.takeIf { it.isNotBlank() }
        outcomeUnknown = savedInstanceState?.getBoolean(STATE_OUTCOME_UNKNOWN) == true
        super.onCreate(savedInstanceState)
        if (!isFinishing && targetUid == null) {
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_OUTCOME_UNKNOWN, awaitingServer || outcomeUnknown)
    }

    override fun installShell(): LinearLayout {
        setContentView(R.layout.admin_activity_user_detail)
        findViewById<View>(R.id.btn_admin_user_detail_back).setOnClickListener { finish() }
        return findViewById<LinearLayout>(R.id.admin_user_detail_content).apply {
            isSaveFromParentEnabled = false
        }
    }

    override fun renderOverview(overview: AdminOverview) {
        loadUser()
    }

    private fun loadUser() {
        val uid = targetUid ?: return
        if (!checkScope()) return
        job?.cancel()
        showStatus(R.string.admin_user_detail_loading, loading = true)
        job = lifecycleScope.launch {
            try {
                val user = testSource?.users?.get?.invoke(boundIdentity, uid)
                    ?: gateway.getUser(boundIdentity, uid)
                ensureActive()
                if (checkScope()) renderUser(user)
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) showRejected(error)
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    val notFound = (error as? AdminUserApiException)?.reason == AdminUserErrorReason.NOT_FOUND
                    showStatus(
                        if (notFound) R.string.admin_user_error_not_found else R.string.admin_user_detail_load_error,
                        retry = !notFound
                    )
                }
            }
        }
    }

    private fun renderUser(user: AdminManagedUser) {
        val isSelf = user.uid == boundIdentity.uid
        val isDeleted = user.status == AdminUserStatus.DELETED

        val conflict = card().apply {
            id = R.id.layout_admin_user_conflict
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            addView(text(getString(R.string.admin_user_conflict_message), bold = true).apply {
                id = R.id.tv_admin_user_conflict_message
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            addView(placeButton(R.string.admin_user_reload_latest, R.id.btn_admin_user_reload_latest) {
                outcomeUnknown = false
                loadUser()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            })
        }

        val infoCard = card().apply {
            addView(text(getString(R.string.admin_user_detail_info_title), 17f, INK, bold = true).apply {
                setPadding(0, 0, 0, dp(6))
            })
            addView(text(getString(R.string.admin_user_detail_uid, user.uid)).apply {
                id = R.id.tv_admin_user_detail_uid
            })
            addView(text(getString(R.string.admin_user_detail_email, user.email)).apply {
                id = R.id.tv_admin_user_detail_email
                setPadding(0, dp(4), 0, 0)
            })
            addView(text(getString(R.string.admin_user_detail_role, roleLabel(user.role))).apply {
                id = R.id.tv_admin_user_detail_role
                setPadding(0, dp(4), 0, 0)
            })
            addView(text(getString(R.string.admin_user_detail_status, statusLabel(user.status))).apply {
                id = R.id.tv_admin_user_detail_status
                setPadding(0, dp(4), 0, 0)
            })
            addView(text(getString(R.string.admin_user_detail_firebase_note), 13f, MUTED).apply {
                setPadding(0, dp(8), 0, 0)
            })
            if (isSelf) {
                addView(text(getString(R.string.admin_user_detail_self_notice), 13f, INK).apply {
                    id = R.id.tv_admin_user_self_notice
                    setBackgroundResource(R.drawable.bg_admin_badge_soft)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                })
            }
            if (isDeleted) {
                addView(text(getString(R.string.admin_user_detail_deleted_notice), 13f, INK).apply {
                    id = R.id.tv_admin_user_deleted_notice
                    setBackgroundResource(R.drawable.bg_admin_alert_peach)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                })
            }
        }

        val profileCard = card()
        profileCard.addView(text(getString(R.string.admin_user_profile_section_title), 17f, INK, bold = true).apply {
            setPadding(0, 0, 0, dp(4))
        })
        val nameInput = profileCard.inputField(
            id = R.id.et_admin_user_edit_name,
            label = R.string.admin_user_field_name_label,
            hint = R.string.admin_user_field_name_hint,
            value = user.name,
            maxLength = 150,
            enabled = !isDeleted
        )
        val locationInput = profileCard.inputField(
            id = R.id.et_admin_user_edit_location,
            label = R.string.admin_user_field_location_label,
            hint = R.string.admin_user_field_location_hint,
            value = user.location.orEmpty(),
            maxLength = 200,
            enabled = !isDeleted,
            isDone = true
        )
        val saveProfileButton = placeButton(R.string.admin_user_save_profile, R.id.btn_admin_user_save_profile, primary = true) {
            submitProfile()
        }.apply {
            isEnabled = !isDeleted
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
        profileCard.addView(saveProfileButton)

        val roleCard = card()
        roleCard.addView(text(getString(R.string.admin_user_role_section_title), 17f, INK, bold = true).apply {
            setPadding(0, 0, 0, dp(4))
        })
        val roleGroup = RadioGroup(this).apply {
            id = R.id.rg_admin_user_role
            orientation = LinearLayout.VERTICAL
            addView(roleRadio(R.id.rb_admin_user_role_user, R.string.admin_create_user_role_user, !isSelf && !isDeleted))
            addView(roleRadio(R.id.rb_admin_user_role_admin, R.string.admin_create_user_role_admin, !isSelf && !isDeleted))
            when (user.role) {
                "user" -> check(R.id.rb_admin_user_role_user)
                "admin" -> check(R.id.rb_admin_user_role_admin)
            }
        }
        val adminWarning = text(getString(R.string.admin_user_role_admin_warning), 13f, INK).apply {
            visibility = if (roleGroup.checkedRadioButtonId == R.id.rb_admin_user_role_admin && !isSelf && !isDeleted) {
                View.VISIBLE
            } else {
                View.GONE
            }
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        roleGroup.setOnCheckedChangeListener { _, checkedId ->
            adminWarning.visibility = if (checkedId == R.id.rb_admin_user_role_admin && !isSelf && !isDeleted) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        val saveRoleButton = placeButton(R.string.admin_user_save_role, R.id.btn_admin_user_save_role) {
            submitRole()
        }.apply {
            isEnabled = !isSelf && !isDeleted
            visibility = if (isSelf || isDeleted) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        roleCard.addView(roleGroup)
        roleCard.addView(adminWarning)
        roleCard.addView(saveRoleButton)

        val statusCard = card()
        statusCard.addView(text(getString(R.string.admin_user_status_section_title), 17f, INK, bold = true).apply {
            setPadding(0, 0, 0, dp(8))
        })
        val statusButtons = mutableListOf<AppCompatButton>()
        if (!isSelf) {
            when (user.status) {
                AdminUserStatus.ACTIVE -> {
                    statusButtons += addStatusActionButton(statusCard, R.id.btn_admin_user_lock, R.string.admin_user_action_lock) {
                        confirmStatusChange(user, AdminUserStatus.LOCKED)
                    }
                    statusButtons += addStatusActionButton(statusCard, R.id.btn_admin_user_delete, R.string.admin_user_action_delete) {
                        confirmStatusChange(user, AdminUserStatus.DELETED)
                    }
                }
                AdminUserStatus.LOCKED -> {
                    statusButtons += addStatusActionButton(statusCard, R.id.btn_admin_user_unlock, R.string.admin_user_action_unlock) {
                        confirmStatusChange(user, AdminUserStatus.ACTIVE)
                    }
                    statusButtons += addStatusActionButton(statusCard, R.id.btn_admin_user_delete, R.string.admin_user_action_delete) {
                        confirmStatusChange(user, AdminUserStatus.DELETED)
                    }
                }
                AdminUserStatus.DELETED -> {
                    statusButtons += addStatusActionButton(statusCard, R.id.btn_admin_user_restore, R.string.admin_user_action_restore) {
                        confirmStatusChange(user, AdminUserStatus.LOCKED)
                    }
                }
            }
        }

        val errorView = text("", 14f, INK).apply {
            id = R.id.tv_admin_user_detail_error
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        val pendingView = row().apply {
            id = R.id.layout_admin_user_detail_pending
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(ProgressBar(this@AdminUserDetailActivity).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
            addView(text(getString(R.string.admin_user_detail_pending), 14f, MUTED))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }

        content.removeAllViews()
        content.addView(conflict)
        content.addView(errorView)
        content.addView(pendingView)
        content.addView(infoCard)
        content.addView(profileCard)
        if (!isSelf && !isDeleted) content.addView(roleCard)
        if (!isSelf) content.addView(statusCard)

        val currentViews = DetailViews(
            user = user,
            isSelf = isSelf,
            isDeleted = isDeleted,
            conflict = conflict,
            error = errorView,
            pending = pendingView,
            nameInput = nameInput,
            locationInput = locationInput,
            saveProfile = saveProfileButton,
            roleGroup = roleGroup,
            saveRole = saveRoleButton,
            statusButtons = statusButtons
        )
        views = currentViews
        if (outcomeUnknown) showReloadRequired(currentViews, R.string.admin_user_error_outcome_unknown)
    }

    private fun LinearLayout.inputField(
        id: Int,
        @StringRes label: Int,
        @StringRes hint: Int,
        value: String,
        maxLength: Int,
        enabled: Boolean,
        isDone: Boolean = false
    ): AppCompatEditText {
        addView(text(getString(label), bold = true).apply {
            labelFor = id
            setPadding(0, dp(8), 0, dp(4))
        })
        return AppCompatEditText(this@AdminUserDetailActivity).apply {
            this.id = id
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = if (isDone) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
            setHint(hint)
            setText(value)
            isEnabled = enabled
            minHeight = dp(48)
            setBackgroundResource(R.drawable.bg_admin_input_field)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            this@inputField.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun roleRadio(id: Int, @StringRes label: Int, enabled: Boolean) = AppCompatRadioButton(this).apply {
        this.id = id
        setText(label)
        minHeight = dp(48)
        isEnabled = enabled
    }

    private fun addStatusActionButton(
        parent: LinearLayout,
        id: Int,
        @StringRes label: Int,
        onClick: () -> Unit
    ): AppCompatButton = placeButton(label, id, primary = false, onClick = onClick).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        parent.addView(this)
    }

    private fun submitProfile() {
        val current = views ?: return
        if (awaitingServer || current.conflict.isVisible || current.isDeleted || !checkScope()) return
        WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
        val validated = AdminUserProfileDraft.validate(
            current.nameInput.text?.toString().orEmpty(),
            current.locationInput.text?.toString()
        )
        when (validated) {
            is AdminUserProfileValidationResult.Invalid -> {
                current.showError(
                    when (validated.error) {
                        AdminUserProfileValidationError.INVALID_NAME -> R.string.admin_user_error_name
                        AdminUserProfileValidationError.INVALID_LOCATION -> R.string.admin_user_error_location
                    }
                )
            }
            is AdminUserProfileValidationResult.Valid -> {
                executeMutation(current, R.string.admin_user_profile_saved) { user ->
                    testSource?.users?.updateProfile?.invoke(boundIdentity, user.uid, user.version, validated.draft)
                        ?: gateway.updateUserProfile(boundIdentity, user.uid, user.version, validated.draft)
                }
            }
        }
    }

    private fun submitRole() {
        val current = views ?: return
        if (awaitingServer || current.conflict.isVisible || current.isSelf || current.isDeleted || !checkScope()) return
        val selectedRole = when (current.roleGroup.checkedRadioButtonId) {
            R.id.rb_admin_user_role_admin -> AdminAccountRole.ADMIN
            R.id.rb_admin_user_role_user -> AdminAccountRole.USER
            else -> return
        }
        if (selectedRole.wireValue == current.user.role) {
            current.showError(R.string.admin_user_error_role_unchanged)
            return
        }
        val isPromote = selectedRole == AdminAccountRole.ADMIN
        showConfirmDialog(
            title = if (isPromote) R.string.admin_user_confirm_promote_title else R.string.admin_user_confirm_demote_title,
            message = getString(
                if (isPromote) R.string.admin_user_confirm_promote_message else R.string.admin_user_confirm_demote_message,
                current.user.email
            ),
            positiveLabel = if (isPromote) R.string.admin_user_confirm_promote_action else R.string.admin_user_confirm_demote_action
        ) {
            val latestViews = views ?: return@showConfirmDialog
            if (latestViews !== current) return@showConfirmDialog
            executeMutation(latestViews, R.string.admin_user_role_saved) { user ->
                testSource?.users?.updateRole?.invoke(boundIdentity, user.uid, selectedRole, isPromote, user.version)
                    ?: gateway.updateUserRole(boundIdentity, user.uid, selectedRole, isPromote, user.version)
            }
        }
    }

    private fun confirmStatusChange(expectedUser: AdminManagedUser, nextStatus: AdminUserStatus) {
        val current = views ?: return
        if (awaitingServer || current.conflict.isVisible || current.user !== expectedUser || current.isSelf || !checkScope()) return
        val (title, message, action) = when (nextStatus) {
            AdminUserStatus.LOCKED -> {
                if (expectedUser.status == AdminUserStatus.DELETED) {
                    Triple(
                        R.string.admin_user_confirm_restore_title,
                        getString(R.string.admin_user_confirm_restore_message, expectedUser.email),
                        R.string.admin_user_action_restore
                    )
                } else {
                    Triple(
                        R.string.admin_user_confirm_lock_title,
                        getString(R.string.admin_user_confirm_lock_message, expectedUser.email),
                        R.string.admin_user_action_lock
                    )
                }
            }
            AdminUserStatus.ACTIVE -> Triple(
                R.string.admin_user_confirm_unlock_title,
                getString(R.string.admin_user_confirm_unlock_message, expectedUser.email),
                R.string.admin_user_action_unlock
            )
            AdminUserStatus.DELETED -> Triple(
                R.string.admin_user_confirm_delete_title,
                getString(R.string.admin_user_confirm_delete_message, expectedUser.email),
                R.string.admin_user_action_delete
            )
        }
        showConfirmDialog(title, message, action) {
            val latestViews = views ?: return@showConfirmDialog
            if (latestViews !== current || latestViews.user !== expectedUser) return@showConfirmDialog
            executeMutation(latestViews, R.string.admin_user_status_saved) { user ->
                testSource?.users?.updateStatus?.invoke(boundIdentity, user.uid, nextStatus, user.version)
                    ?: gateway.updateUserStatus(boundIdentity, user.uid, nextStatus, user.version)
            }
        }
    }

    private fun showConfirmDialog(
        @StringRes title: Int,
        message: String,
        @StringRes positiveLabel: Int,
        onConfirm: () -> Unit
    ) {
        confirmation?.dismiss()
        confirmation = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.admin_create_user_cancel, null)
            .setPositiveButton(positiveLabel) { _, _ -> onConfirm() }
            .create().also { dialog ->
                dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                dialog.setOnDismissListener { if (confirmation === dialog) confirmation = null }
                dialog.show()
            }
    }

    private fun executeMutation(
        current: DetailViews,
        @StringRes successMessage: Int,
        block: suspend (AdminManagedUser) -> AdminManagedUser
    ) {
        if (awaitingServer || !checkScope()) return
        awaitingServer = true
        outcomeUnknown = false
        current.error.visibility = View.GONE
        current.setPending(true)
        job = lifecycleScope.launch {
            try {
                val updated = block(current.user)
                ensureActive()
                if (checkScope()) {
                    awaitingServer = false
                    Toast.makeText(this@AdminUserDetailActivity, successMessage, Toast.LENGTH_SHORT).show()
                    renderUser(updated)
                }
            } catch (error: AdminRejectedException) {
                ensureActive()
                if (checkScope()) {
                    awaitingServer = false
                    showRejected(error)
                }
            } catch (error: IOException) {
                ensureActive()
                if (checkScope()) {
                    awaitingServer = false
                    when ((error as? AdminUserApiException)?.reason) {
                        AdminUserErrorReason.VERSION_CONFLICT ->
                            showReloadRequired(current, R.string.admin_user_conflict_message)
                        AdminUserErrorReason.STATE_CONFLICT ->
                            showReloadRequired(current, R.string.admin_user_error_state_conflict)
                        AdminUserErrorReason.SELF_PROTECTED -> {
                            current.setPending(false)
                            current.showError(R.string.admin_user_error_self_protected)
                        }
                        AdminUserErrorReason.LAST_ADMIN -> {
                            current.setPending(false)
                            current.showError(R.string.admin_user_error_last_admin)
                        }
                        AdminUserErrorReason.VALIDATION -> {
                            current.setPending(false)
                            current.showError(R.string.admin_user_error_validation)
                        }
                        AdminUserErrorReason.NOT_FOUND -> {
                            current.setPending(false)
                            current.showError(R.string.admin_user_error_not_found)
                        }
                        else -> {
                            outcomeUnknown = true
                            showReloadRequired(current, R.string.admin_user_error_outcome_unknown)
                        }
                    }
                }
            } finally {
                if (views === current) {
                    awaitingServer = false
                    current.setPending(false)
                }
            }
        }
    }

    private fun showReloadRequired(current: DetailViews, @StringRes message: Int) {
        current.conflict.findViewById<TextView>(R.id.tv_admin_user_conflict_message).setText(message)
        current.conflict.visibility = View.VISIBLE
        current.error.visibility = View.GONE
        current.setPending(false)
        val scroll = findViewById<View>(R.id.scroll_admin_user_detail)
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun roleLabel(role: String): String = when (role) {
        "admin" -> getString(R.string.admin_users_role_admin)
        "user" -> getString(R.string.admin_users_role_user)
        else -> getString(R.string.admin_users_role_legacy, role)
    }

    private fun statusLabel(status: AdminUserStatus): String = getString(
        when (status) {
            AdminUserStatus.ACTIVE -> R.string.admin_users_badge_active
            AdminUserStatus.LOCKED -> R.string.admin_users_badge_locked
            AdminUserStatus.DELETED -> R.string.admin_users_badge_deleted
        }
    )

    override fun clearSensitiveViews() {
        if (awaitingServer) outcomeUnknown = true
        awaitingServer = false
        confirmation?.dismiss()
        confirmation = null
        job?.cancel()
        job = null
        views = null
    }

    private class DetailViews(
        val user: AdminManagedUser,
        val isSelf: Boolean,
        val isDeleted: Boolean,
        val conflict: View,
        val error: TextView,
        val pending: View,
        val nameInput: AppCompatEditText,
        val locationInput: AppCompatEditText,
        val saveProfile: AppCompatButton,
        val roleGroup: RadioGroup,
        val saveRole: AppCompatButton,
        val statusButtons: List<AppCompatButton>
    ) {
        fun showError(@StringRes message: Int) {
            error.setText(message)
            error.visibility = View.VISIBLE
        }

        fun setPending(active: Boolean) {
            pending.visibility = if (active) View.VISIBLE else View.GONE
            val lockedOut = active || conflict.isVisible
            nameInput.isEnabled = !lockedOut && !isDeleted
            locationInput.isEnabled = !lockedOut && !isDeleted
            saveProfile.isEnabled = !lockedOut && !isDeleted
            for (index in 0 until roleGroup.childCount) {
                roleGroup.getChildAt(index).isEnabled = !lockedOut && !isSelf && !isDeleted
            }
            saveRole.isEnabled = !lockedOut && !isSelf && !isDeleted
            statusButtons.forEach { it.isEnabled = !lockedOut && !isSelf }
        }
    }

    companion object {
        internal const val EXTRA_USER_UID = "admin_user_uid"
        private const val STATE_OUTCOME_UNKNOWN = "admin_user_outcome_unknown"
    }
}
