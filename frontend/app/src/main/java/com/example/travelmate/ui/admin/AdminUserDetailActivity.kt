package com.example.travelmate.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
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
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_BG
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_INK
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_BG
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MINT_BG
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.SURFACE_BORDER
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.divider
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.monogramAvatar
import com.example.travelmate.ui.admin.AdminWidgets.pillBadge
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.sectionHeader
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
        val isAdmin = user.role == "admin"
        val (avatarBg, avatarStroke, avatarText) = avatarPalette(user.status, isAdmin)

        val conflict = card(paddingDp = 16).apply {
            id = R.id.layout_admin_user_conflict
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            addView(calloutText(
                message = getString(R.string.admin_user_conflict_message),
                iconRes = R.drawable.ic_admin_info,
                textColor = INK,
                iconTint = AMBER_INK,
                bold = true
            ).apply {
                id = R.id.tv_admin_user_conflict_message
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            addView(
                adminActionButton(
                    label = R.string.admin_user_reload_latest,
                    id = R.id.btn_admin_user_reload_latest,
                    tone = AdminButtonTone.WARNING
                ) {
                    outcomeUnknown = false
                    loadUser()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                }
            )
        }

        val summaryCard = card(paddingDp = 18).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(monogramAvatar(
                nameOrEmail = user.name.ifBlank { user.email },
                sizeDp = 68,
                bgColor = avatarBg,
                strokeColor = avatarStroke,
                textColor = avatarText,
                textSizeSp = 22f
            ))
            addView(text(user.name.ifBlank { user.email }, 20f, INK, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(8))
            })
            addView(statusBadge(user.status), LinearLayout.LayoutParams(-2, -2))
            if (isSelf) {
                addView(text(getString(R.string.admin_users_badge_self), 11.5f, TEAL, semibold = true).apply {
                    setPadding(0, dp(6), 0, 0)
                })
            }
        }
        val infoCard = card(paddingDp = 16).apply {
            addView(text(getString(R.string.admin_user_detail_info_title), 16f, INK, bold = true).apply {
                setPadding(0, 0, 0, dp(12))
            })
            addView(infoRow(
                iconRes = R.drawable.ic_admin_mail,
                label = getString(R.string.admin_user_detail_email, user.email),
                id = R.id.tv_admin_user_detail_email
            ))
            addView(divider(topDp = 8, bottomDp = 8))
            addView(infoRow(
                iconRes = R.drawable.ic_admin_key,
                label = getString(R.string.admin_user_detail_uid, user.uid),
                id = R.id.tv_admin_user_detail_uid
            ))
            addView(divider(topDp = 8, bottomDp = 8))
            addView(infoRow(
                iconRes = R.drawable.ic_admin_shield,
                label = getString(R.string.admin_user_detail_role, roleLabel(user.role)),
                id = R.id.tv_admin_user_detail_role,
                textColor = if (isAdmin) TEAL else INK,
                semibold = isAdmin
            ))
            addView(divider(topDp = 8, bottomDp = 8))
            addView(infoRow(
                iconRes = R.drawable.ic_admin_lock,
                label = getString(R.string.admin_user_detail_status, statusLabel(user.status)),
                id = R.id.tv_admin_user_detail_status,
                textColor = statusTextColor(user.status),
                semibold = true
            ))

            addView(
                calloutText(
                    message = getString(R.string.admin_user_detail_firebase_note),
                    iconRes = R.drawable.ic_admin_info,
                    textColor = MUTED,
                    iconTint = MUTED
                ).apply {
                    setBackgroundResource(R.drawable.bg_admin_badge_slate)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                }
            )
            if (isSelf) {
                addView(
                    calloutText(
                        message = getString(R.string.admin_user_detail_self_notice),
                        iconRes = R.drawable.ic_admin_shield,
                        textColor = TEAL,
                        iconTint = TEAL,
                        semibold = true
                    ).apply {
                        id = R.id.tv_admin_user_self_notice
                        setBackgroundResource(R.drawable.bg_admin_badge_soft)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                    }
                )
            }
            if (isDeleted) {
                addView(
                    calloutText(
                        message = getString(R.string.admin_user_detail_deleted_notice),
                        iconRes = R.drawable.ic_admin_info,
                        textColor = DANGER_INK,
                        iconTint = DANGER_INK,
                        semibold = true
                    ).apply {
                        id = R.id.tv_admin_user_deleted_notice
                        setBackgroundResource(R.drawable.bg_admin_danger_panel)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                    }
                )
            }
        }

        val profileCard = card(paddingDp = 18)
        profileCard.addView(
            sectionHeader(
                title = getString(R.string.admin_user_profile_section_title),
                subtitle = getString(R.string.admin_user_profile_section_desc),
                iconRes = R.drawable.ic_person
            ).apply { setPadding(0, 0, 0, dp(8)) }
        )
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
        val saveProfileButton = adminActionButton(
            label = R.string.admin_user_save_profile,
            id = R.id.btn_admin_user_save_profile,
            tone = AdminButtonTone.PRIMARY
        ) {
            submitProfile()
        }.apply {
            isEnabled = !isDeleted
            alpha = if (isDeleted) 0.5f else 1f
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        }
        profileCard.addView(saveProfileButton)

        val roleCard = card(paddingDp = 18)
        roleCard.addView(
            sectionHeader(
                title = getString(R.string.admin_user_role_section_title),
                subtitle = getString(R.string.admin_user_role_section_desc),
                iconRes = R.drawable.ic_admin_shield
            ).apply { setPadding(0, 0, 0, dp(10)) }
        )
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
        val adminWarning = calloutText(
            message = getString(R.string.admin_user_role_admin_warning),
            iconRes = R.drawable.ic_admin_info,
            textColor = AMBER_INK,
            iconTint = AMBER_INK
        ).apply {
            visibility = if (roleGroup.checkedRadioButtonId == R.id.rb_admin_user_role_admin && !isSelf && !isDeleted) {
                View.VISIBLE
            } else {
                View.GONE
            }
            setBackgroundResource(R.drawable.bg_admin_alert_peach)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        }
        roleGroup.setOnCheckedChangeListener { _, checkedId ->
            adminWarning.visibility = if (checkedId == R.id.rb_admin_user_role_admin && !isSelf && !isDeleted) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        val saveRoleButton = adminActionButton(
            label = R.string.admin_user_save_role,
            id = R.id.btn_admin_user_save_role,
            tone = AdminButtonTone.SECONDARY
        ) {
            submitRole()
        }.apply {
            isEnabled = !isSelf && !isDeleted
            visibility = if (isSelf || isDeleted) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
        roleCard.addView(roleGroup)
        roleCard.addView(adminWarning)
        roleCard.addView(saveRoleButton)

        val statusCard = card(paddingDp = 18)
        val statusIconRes = when (user.status) {
            AdminUserStatus.ACTIVE -> R.drawable.ic_admin_unlock
            AdminUserStatus.LOCKED -> R.drawable.ic_admin_lock
            AdminUserStatus.DELETED -> R.drawable.ic_admin_restore
        }
        val (statusIconTint, statusIconBg) = when (user.status) {
            AdminUserStatus.ACTIVE -> TEAL to MINT_BG
            AdminUserStatus.LOCKED -> AMBER_INK to AMBER_BG
            AdminUserStatus.DELETED -> DANGER_INK to DANGER_BG
        }
        val statusDesc = getString(
            when (user.status) {
                AdminUserStatus.ACTIVE -> R.string.admin_user_status_section_desc_active
                AdminUserStatus.LOCKED -> R.string.admin_user_status_section_desc_locked
                AdminUserStatus.DELETED -> R.string.admin_user_status_section_desc_deleted
            }
        )
        statusCard.addView(
            sectionHeader(
                title = getString(R.string.admin_user_status_section_title),
                subtitle = statusDesc,
                iconRes = statusIconRes,
                iconTint = statusIconTint,
                iconBgColor = statusIconBg
            ).apply { setPadding(0, 0, 0, dp(10)) }
        )

        val statusButtons = mutableListOf<AppCompatButton>()
        if (!isSelf) {
            when (user.status) {
                AdminUserStatus.ACTIVE -> {
                    statusButtons += addStatusActionButton(
                        parent = statusCard,
                        id = R.id.btn_admin_user_lock,
                        label = R.string.admin_user_action_lock,
                        tone = AdminButtonTone.WARNING,
                        iconRes = R.drawable.ic_admin_lock
                    ) {
                        confirmStatusChange(user, AdminUserStatus.LOCKED)
                    }
                    addDangerZone(statusCard, statusButtons) {
                        confirmStatusChange(user, AdminUserStatus.DELETED)
                    }
                }
                AdminUserStatus.LOCKED -> {
                    statusButtons += addStatusActionButton(
                        parent = statusCard,
                        id = R.id.btn_admin_user_unlock,
                        label = R.string.admin_user_action_unlock,
                        tone = AdminButtonTone.PRIMARY,
                        iconRes = R.drawable.ic_admin_unlock
                    ) {
                        confirmStatusChange(user, AdminUserStatus.ACTIVE)
                    }
                    addDangerZone(statusCard, statusButtons) {
                        confirmStatusChange(user, AdminUserStatus.DELETED)
                    }
                }
                AdminUserStatus.DELETED -> {
                    statusButtons += addStatusActionButton(
                        parent = statusCard,
                        id = R.id.btn_admin_user_restore,
                        label = R.string.admin_user_action_restore,
                        tone = AdminButtonTone.SECONDARY,
                        iconRes = R.drawable.ic_admin_restore
                    ) {
                        confirmStatusChange(user, AdminUserStatus.LOCKED)
                    }
                }
            }
        }

        val errorView = calloutText(
            message = "",
            iconRes = R.drawable.ic_admin_info,
            textColor = DANGER_INK,
            iconTint = DANGER_INK,
            semibold = true
        ).apply {
            id = R.id.tv_admin_user_detail_error
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundResource(R.drawable.bg_admin_danger_panel)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val pendingView = card(paddingDp = 14).apply {
            id = R.id.layout_admin_user_detail_pending
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(row().apply {
                addView(ProgressBar(this@AdminUserDetailActivity).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) })
                addView(text(getString(R.string.admin_user_detail_pending), 14f, TEAL, semibold = true))
            })
        }

        content.removeAllViews()
        content.addView(conflict)
        content.addView(errorView)
        content.addView(pendingView)
        content.addView(summaryCard)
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

    private fun infoRow(
        @DrawableRes iconRes: Int,
        label: String,
        id: Int,
        textColor: Int = INK,
        semibold: Boolean = false
    ) = row().apply {
        addView(ImageView(this@AdminUserDetailActivity).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(MUTED)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(10) }
        })
        addView(text(label, 13.5f, textColor, semibold = semibold).apply {
            this.id = id
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
    }

    private fun calloutText(
        message: String,
        @DrawableRes iconRes: Int,
        textColor: Int,
        iconTint: Int,
        bold: Boolean = false,
        semibold: Boolean = false
    ) = text(message, 13f, textColor, bold = bold, semibold = semibold).apply {
        val drawable = ContextCompat.getDrawable(this@AdminUserDetailActivity, iconRes)?.mutate()?.also {
            DrawableCompat.setTint(it, iconTint)
            it.setBounds(0, 0, dp(18), dp(18))
        }
        compoundDrawablePadding = dp(10)
        setCompoundDrawablesRelative(drawable, null, null, null)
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
        addView(text(getString(label), 12.5f, MUTED, bold = true).apply {
            labelFor = id
            setPadding(0, dp(8), 0, dp(6))
        })
        return AppCompatEditText(this@AdminUserDetailActivity).apply {
            this.id = id
            setSingleLine(true)
            textSize = 14.5f
            setTextColor(if (enabled) INK else MUTED)
            setHintTextColor(0xFF7B9A9A.toInt())
            typeface = runCatching { ResourcesCompat.getFont(this@AdminUserDetailActivity, R.font.inter_regular) }.getOrNull()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = if (isDone) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
            setHint(hint)
            setText(value)
            isEnabled = enabled
            minHeight = dp(48)
            setBackgroundResource(R.drawable.bg_admin_input_selector)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            this@inputField.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun roleRadio(id: Int, @StringRes label: Int, enabled: Boolean) = AppCompatRadioButton(this).apply {
        this.id = id
        setText(label)
        textSize = 14f
        setTextColor(INK)
        typeface = runCatching { ResourcesCompat.getFont(this@AdminUserDetailActivity, R.font.inter_semibold) }.getOrNull()
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(TEAL, MUTED)
        )
        setBackgroundResource(R.drawable.bg_admin_radio_card)
        setPadding(dp(12), dp(12), dp(14), dp(12))
        minHeight = dp(52)
        isEnabled = enabled
        layoutParams = RadioGroup.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun addStatusActionButton(
        parent: LinearLayout,
        id: Int,
        @StringRes label: Int,
        tone: AdminButtonTone,
        @DrawableRes iconRes: Int,
        onClick: () -> Unit
    ): AppCompatButton = adminActionButton(
        label = label,
        id = id,
        tone = tone,
        startIconRes = iconRes,
        onClick = onClick
    ).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        parent.addView(this)
    }

    private fun addDangerZone(
        parent: LinearLayout,
        statusButtons: MutableList<AppCompatButton>,
        onDelete: () -> Unit
    ) {
        parent.addView(divider(topDp = 14, bottomDp = 12))
        parent.addView(text(getString(R.string.admin_user_danger_zone_label), 12f, DANGER_INK, bold = true))
        parent.addView(text(getString(R.string.admin_user_danger_zone_note), 12f, MUTED).apply {
            setPadding(0, dp(3), 0, dp(10))
        })
        statusButtons += adminActionButton(
            label = R.string.admin_user_action_delete,
            id = R.id.btn_admin_user_delete,
            tone = AdminButtonTone.DANGER,
            startIconRes = R.drawable.ic_trash,
            onClick = onDelete
        ).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            parent.addView(this)
        }
    }

    private fun statusBadge(status: AdminUserStatus) = when (status) {
        AdminUserStatus.ACTIVE -> pillBadge(
            label = getString(R.string.admin_users_badge_active),
            textColor = TEAL,
            backgroundRes = R.drawable.bg_admin_badge_soft,
            dotColor = 0xFF148573.toInt()
        )
        AdminUserStatus.LOCKED -> pillBadge(
            label = getString(R.string.admin_users_badge_locked),
            textColor = AMBER_INK,
            backgroundRes = R.drawable.bg_admin_badge_amber,
            dotColor = 0xFFD9820B.toInt()
        )
        AdminUserStatus.DELETED -> pillBadge(
            label = getString(R.string.admin_users_badge_deleted),
            textColor = DANGER_INK,
            backgroundRes = R.drawable.bg_admin_badge_danger,
            dotColor = DANGER_INK
        )
    }

    private fun avatarPalette(status: AdminUserStatus, isAdmin: Boolean): Triple<Int, Int, Int> = when {
        status == AdminUserStatus.DELETED -> Triple(DANGER_BG, 0xFFF7C4C0.toInt(), DANGER_INK)
        status == AdminUserStatus.LOCKED -> Triple(AMBER_BG, 0xFFF4D39B.toInt(), AMBER_INK)
        isAdmin -> Triple(TEAL, TEAL, Color.WHITE)
        else -> Triple(MINT_BG, SURFACE_BORDER, TEAL)
    }

    private fun statusTextColor(status: AdminUserStatus): Int = when (status) {
        AdminUserStatus.ACTIVE -> TEAL
        AdminUserStatus.LOCKED -> AMBER_INK
        AdminUserStatus.DELETED -> DANGER_INK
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
