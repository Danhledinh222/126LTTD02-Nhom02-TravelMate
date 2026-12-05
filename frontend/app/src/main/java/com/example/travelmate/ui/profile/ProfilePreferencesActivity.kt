package com.example.travelmate.ui.profile

import com.example.travelmate.R
import com.example.travelmate.data.repository.ProfileRepository
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.trip.TripCreationSheet
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/** Các tùy chọn hồ sơ và hướng dẫn sử dụng có lối tắt đến màn hình thực tế. */
class ProfilePreferencesActivity : SignedInActivity() {
    private lateinit var store: ProfileRepository
    private lateinit var page: String
    private val selected = linkedSetOf<String>()
    private var activeDialog: Dialog? = null

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        store = ProfileRepository.from(this)
        if (!store.isScopeCurrent() || (savedInstanceState != null &&
                savedInstanceState.getString(KEY_SCOPE) != store.storageScopeKey)) {
            finish()
            return
        }
        page = intent.getStringExtra(EXTRA_PAGE)?.takeIf { it in setOf("interests", "notifications", "help") } ?: "interests"
        val title = when (page) {
            "notifications" -> R.string.settings_notifications
            "help" -> R.string.settings_help
            else -> R.string.settings_interests_title
        }
        val content = SettingsUi.page(this, title)
        val description = when (page) {
            "notifications" -> R.string.settings_notifications_intro
            "help" -> R.string.settings_help_intro
            else -> R.string.settings_interests_intro
        }
        content.addView(SettingsUi.text(this, getString(description), 14, secondary = true),
            SettingsUi.lp(bottom = 24, context = this))
        if (page == "help") {
            help(content)
            return
        }
        selected.addAll(savedInstanceState?.getStringArrayList(KEY_SELECTED)
            ?: (if (page == "notifications") store.notifications() else store.interests()))
        if (page == "notifications") {
            choice(content, "trip_reminders", R.string.settings_trip_reminders, R.drawable.settings_ic_bell, R.string.settings_trip_reminders_description)
            choice(content, "itinerary_updates", R.string.settings_itinerary_updates, R.drawable.ic_calendar, R.string.settings_itinerary_updates_description)
            choice(content, "recommendations", R.string.settings_recommendations, R.drawable.ic_map_pin, R.string.settings_recommendations_description)
        } else {
            choice(content, "beach", R.string.settings_beach, R.drawable.ic_beach)
            choice(content, "nature", R.string.settings_nature, R.drawable.ic_mountain)
            choice(content, "food", R.string.settings_food, R.drawable.ic_food)
            choice(content, "culture", R.string.settings_culture, R.drawable.ic_culture)
        }
        content.addView(SettingsUi.text(this, getString(if (page == "notifications") R.string.settings_local_preferences else R.string.settings_interests_local), 12, secondary = true),
            SettingsUi.lp(top = 8, bottom = 24, context = this))
        content.addView(SettingsUi.button(this, getString(if (page == "notifications") R.string.settings_save_notifications else R.string.settings_save_interests)) {
            if (!store.isScopeCurrent()) {
                finish()
                return@button
            }
            if (page == "notifications") store.saveNotifications(selected) else store.saveInterests(selected)
            android.widget.Toast.makeText(this, R.string.settings_preferences_saved, android.widget.Toast.LENGTH_SHORT).show()
            finish()
        }, SettingsUi.lp(top = 8, context = this))
    }

    private fun choice(content: LinearLayout, id: String, title: Int, icon: Int, description: Int? = null) {
        val row = SettingsUi.card(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = SettingsUi.dp(context, if (description == null) 88 else 110)
        }
        row.addView(ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(SettingsUi.color(context, R.color.primary))
            background = SettingsUi.shape(context, R.color.pale_teal, 14)
            setPadding(SettingsUi.dp(context, 11), SettingsUi.dp(context, 11), SettingsUi.dp(context, 11), SettingsUi.dp(context, 11))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(SettingsUi.dp(this, 44), SettingsUi.dp(this, 44)))
        val status = SettingsUi.text(this, "", 12, secondary = true)
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsUi.text(context, getString(title), 15, true))
            if (description != null) addView(SettingsUi.text(context, getString(description), 12, secondary = true), SettingsUi.lp(top = 6, context = context))
            addView(status, SettingsUi.lp(top = 6, context = context))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = SettingsUi.dp(this@ProfilePreferencesActivity, 14); marginEnd = SettingsUi.dp(this@ProfilePreferencesActivity, 12) })
        val check = ImageView(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(SettingsUi.dp(context, 4), SettingsUi.dp(context, 4), SettingsUi.dp(context, 4), SettingsUi.dp(context, 4))
        }
        row.addView(check, LinearLayout.LayoutParams(SettingsUi.dp(this, 26), SettingsUi.dp(this, 26)))
        fun render() {
            val active = id in selected
            row.isSelected = active
            row.background = SettingsUi.shape(this, R.color.white, 18, if (active) R.color.primary else R.color.border)
            check.background = SettingsUi.shape(this, if (active) R.color.primary else R.color.white, 13, if (active) null else R.color.border)
            check.setImageResource(if (active) R.drawable.settings_ic_check else android.R.color.transparent)
            check.imageTintList = ColorStateList.valueOf(SettingsUi.color(this, R.color.white))
            status.setText(if (active) R.string.settings_selected else R.string.settings_unselected)
            row.contentDescription = listOfNotNull(getString(title), description?.let { getString(it) }, status.text.toString()).joinToString(". ")
            ViewCompat.setStateDescription(row, status.text)
        }
        row.isFocusable = true
        ViewCompat.setAccessibilityDelegate(row, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.CheckBox"
                info.isCheckable = true
                info.isChecked = id in selected
            }
        })
        row.setOnClickListener {
            if (!selected.add(id)) selected.remove(id)
            render()
        }
        render()
        content.addView(row, SettingsUi.lp(bottom = 14, context = this))
    }

    private data class HelpTopic(
        val title: Int,
        val body: Int,
        val icon: Int,
        val actionLabel: Int,
        val onAction: () -> Unit
    )

    private fun help(content: LinearLayout) {
        content.addView(SettingsUi.card(this).apply {
            addView(SettingsUi.text(context, getString(R.string.settings_quick_guide), 18, true))
            addView(SettingsUi.text(context, getString(R.string.settings_quick_guide_body), 14, secondary = true), SettingsUi.lp(top = 12, context = context))
        }, SettingsUi.lp(bottom = 24, context = this))
        listOf(
            HelpTopic(
                R.string.settings_help_trips,
                R.string.settings_guide_trips,
                R.drawable.ic_calendar,
                R.string.settings_guide_action_create_trip
            ) { TripCreationSheet.show(this) },
            HelpTopic(
                R.string.settings_help_map,
                R.string.settings_guide_map,
                R.drawable.ic_map_pin,
                R.string.settings_guide_action_open_explore
            ) {
                startActivity(MainActivity.exploreIntent(this))
                finish()
            },
            HelpTopic(
                R.string.settings_help_manage,
                R.string.settings_guide_manage,
                R.drawable.ic_trip,
                R.string.settings_guide_action_open_trips
            ) {
                startActivity(MainActivity.tripsIntent(this))
                finish()
            },
            HelpTopic(
                R.string.settings_help_security,
                R.string.settings_guide_security,
                R.drawable.settings_ic_help,
                R.string.settings_guide_action_open_account
            ) {
                startActivity(Intent(this, ProfileEditActivity::class.java))
            }
        ).forEach { topic ->
            content.addView(SettingsUi.row(this, getString(topic.title), null, topic.icon).apply {
                background = SettingsUi.shape(context, R.color.white, 18, R.color.border)
                setOnClickListener {
                    activeDialog?.dismiss()
                    activeDialog = SettingsUi.message(
                        this@ProfilePreferencesActivity,
                        getString(topic.title),
                        getString(topic.body),
                        actionLabel = getString(topic.actionLabel),
                        onAction = topic.onAction
                    ).apply {
                        setOnDismissListener { if (activeDialog === this) activeDialog = null }
                    }
                }
            }, SettingsUi.lp(bottom = 14, context = this))
        }
    }

    override fun onDestroy() {
        activeDialog?.setOnDismissListener(null)
        activeDialog?.dismiss()
        activeDialog = null
        super.onDestroy()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_SCOPE, store.storageScopeKey)
        outState.putStringArrayList(KEY_SELECTED, ArrayList(selected))
    }

    companion object {
        private const val EXTRA_PAGE = "settings_page"
        private const val KEY_SCOPE = "settings_scope"
        private const val KEY_SELECTED = "settings_selection_draft"
        @JvmStatic
        fun intent(context: Context, page: String): Intent =
            Intent(context, ProfilePreferencesActivity::class.java).putExtra(EXTRA_PAGE, page)
    }
}
