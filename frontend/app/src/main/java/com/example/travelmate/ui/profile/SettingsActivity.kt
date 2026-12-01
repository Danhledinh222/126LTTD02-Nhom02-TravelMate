package com.example.travelmate.ui.profile

import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.ProfileRepository
import com.example.travelmate.ui.auth.AuthActivity
import com.example.travelmate.ui.trip.TripImages
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView

class SettingsActivity : AppCompatActivity() {
    private lateinit var store: ProfileRepository
    private lateinit var avatar: ImageView
    private lateinit var name: TextView
    private lateinit var email: TextView
    private enum class DialogType { LANGUAGE, LANGUAGE_NOTICE, LOGOUT }
    private var activeDialog: Dialog? = null
    private var activeDialogType: DialogType? = null
    private var pendingLocale: String? = null
    private var refreshGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProfileRepository.from(this)
        val content = SettingsUi.page(this, R.string.settings_title)
        content.addView(SettingsUi.text(this, getString(R.string.settings_intro), 14, secondary = true),
            SettingsUi.lp(bottom = 24, context = this))
        content.addView(SettingsUi.card(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            avatar = SettingsUi.avatar(this@SettingsActivity, 48).apply {
                id = R.id.settings_avatar
            }
            addView(avatar)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(SettingsUi.dp(context, 14), 0, 0, 0)
                name = SettingsUi.text(context, "", 15, bold = true).apply {
                    id = R.id.settings_profile_name
                }
                email = SettingsUi.text(context, "", 12, secondary = true).apply {
                    id = R.id.settings_profile_email
                }
                addView(name)
                addView(email, SettingsUi.lp(top = 5, context = context))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        section(content, R.string.settings_account_section)
        group(content, listOf(
            Entry(R.string.settings_personal, R.string.settings_personal_description, R.drawable.ic_person) {
                startActivity(Intent(this, ProfileEditActivity::class.java))
            },
            Entry(R.string.settings_interests, R.string.settings_interests_description, R.drawable.ic_heart) {
                startActivity(ProfilePreferencesActivity.intent(this, "interests"))
            }
        ))
        section(content, R.string.settings_app_section)
        group(content, listOf(
            Entry(R.string.settings_notifications, R.string.settings_notifications_description, R.drawable.settings_ic_bell) {
                startActivity(ProfilePreferencesActivity.intent(this, "notifications"))
            },
            Entry(R.string.settings_language, R.string.settings_language_description, R.drawable.settings_ic_language, true) {
                showLanguage()
            }
        ))
        section(content, R.string.settings_support_section)
        group(content, listOf(
            Entry(R.string.settings_help, R.string.settings_help_description, R.drawable.settings_ic_help) {
                startActivity(ProfilePreferencesActivity.intent(this, "help"))
            }
        ))
        content.addView(SettingsUi.row(this, getString(R.string.settings_logout), null,
            R.drawable.settings_ic_logout, tint = R.color.coral).apply {
            background = SettingsUi.shape(context, R.color.white, 18, R.color.coral)
            setOnClickListener { confirmLogout() }
        }, SettingsUi.lp(top = 24, context = this))
        content.addView(SettingsUi.text(this, getString(R.string.settings_footer), 12, secondary = true).apply {
            gravity = Gravity.CENTER
        }, SettingsUi.lp(top = 28, bottom = 12, context = this))
        pendingLocale = savedInstanceState?.getString(KEY_PENDING_LOCALE)?.takeIf { it == "vi" || it == "en" }
        when (savedInstanceState?.getString(KEY_DIALOG)) {
            DialogType.LANGUAGE.name -> showLanguage()
            DialogType.LANGUAGE_NOTICE.name -> showLanguageNotice()
            DialogType.LOGOUT.name -> confirmLogout()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (activeDialog?.isShowing == true) {
            outState.putString(KEY_DIALOG, activeDialogType?.name)
            outState.putString(KEY_PENDING_LOCALE, pendingLocale)
        }
    }

    override fun onDestroy() {
        refreshGeneration++
        // Gỡ listener trước khi đóng: việc tạo lại không được xóa trạng thái hộp thoại đã lưu.
        activeDialog?.setOnDismissListener(null)
        activeDialog?.dismiss()
        activeDialog = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized) {
            bindProfileSummary()
            if (store.isFirebaseSessionActive()) {
                val requestGeneration = ++refreshGeneration
                store.refreshProfileAsync {
                    if (!isFinishing && !isDestroyed && refreshGeneration == requestGeneration) {
                        bindProfileSummary()
                    }
                }
            }
        }
    }

    private fun bindProfileSummary() {
        name.text = store.name()
        email.text = store.email().ifEmpty { getString(R.string.settings_guest_email) }
        SettingsUi.loadAvatar(avatar, store.avatarUri())
    }

    private fun section(content: LinearLayout, title: Int) {
        content.addView(SettingsUi.text(this, getString(title), 18, true), SettingsUi.lp(top = 28, bottom = 12, context = this))
    }

    private data class Entry(val title: Int, val description: Int, val icon: Int,
                             val language: Boolean = false, val action: () -> Unit)
    private fun group(content: LinearLayout, entries: List<Entry>) {
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SettingsUi.shape(context, R.color.white, 18)
            entries.forEachIndexed { index, entry ->
                if (index > 0) addView(View(context).apply {
                    setBackgroundColor(SettingsUi.color(context, R.color.border))
                }, LinearLayout.LayoutParams(-1, SettingsUi.dp(context, 1)).apply {
                    marginStart = SettingsUi.dp(context, 16)
                    marginEnd = SettingsUi.dp(context, 16)
                })
                addView(SettingsUi.row(context, getString(entry.title), getString(entry.description), entry.icon,
                    pill = if (entry.language) getString(R.string.settings_vietnamese) else null).apply {
                    setOnClickListener { entry.action() }
                })
            }
        })
    }

    private fun showLanguage() {
        val (dialog, body) = SettingsUi.dialog(this, getString(R.string.settings_language), getString(R.string.settings_language_note))
        body.addView(SettingsUi.row(this, getString(R.string.settings_vietnamese), null, R.drawable.settings_ic_check).apply {
            setOnClickListener { store.setLocale("vi"); dialog.dismiss() }
        }, SettingsUi.lp(top = 14, context = this))
        body.addView(SettingsUi.row(this, getString(R.string.settings_english), getString(R.string.settings_language_note), R.drawable.settings_ic_language).apply {
            setOnClickListener {
                dialog.dismiss()
                showLanguageNotice()
            }
        }, SettingsUi.lp(top = 10, context = this))
        body.addView(SettingsUi.button(this, getString(R.string.settings_close), false) { dialog.dismiss() }, SettingsUi.lp(top = 18, context = this))
        showDialog(dialog, DialogType.LANGUAGE, pendingLocale ?: store.locale())
    }

    private fun showLanguageNotice() {
        val (dialog, body) = SettingsUi.dialog(this, getString(R.string.settings_english), getString(R.string.settings_language_note))
        body.addView(SettingsUi.button(this, getString(R.string.settings_close), false) { dialog.dismiss() }, SettingsUi.lp(top = 24, context = this))
        // Tùy chọn tiếng Anh chỉ để tham khảo cho đến khi có hỗ trợ bản dịch; không lưu lựa chọn này tại đây.
        showDialog(dialog, DialogType.LANGUAGE_NOTICE, "en")
    }

    private fun showDialog(dialog: Dialog, type: DialogType, locale: String? = null) {
        activeDialog?.dismiss()
        activeDialog = dialog
        activeDialogType = type
        pendingLocale = locale
        dialog.setOnDismissListener {
            if (activeDialog === dialog) {
                activeDialog = null
                activeDialogType = null
                pendingLocale = null
            }
        }
        SettingsUi.show(dialog)
    }

    private fun confirmLogout() {
        val (dialog, body) = SettingsUi.dialog(this, getString(R.string.settings_logout_title), getString(R.string.settings_logout_description))
        body.addView(SettingsUi.button(this, getString(R.string.settings_logout), true, R.color.coral) {
            AuthRepository.from(this).logout()
            dialog.dismiss()
            startActivity(Intent(this, AuthActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }, SettingsUi.lp(top = 24, context = this))
        body.addView(SettingsUi.button(this, getString(R.string.settings_stay), false) { dialog.dismiss() }, SettingsUi.lp(top = 12, context = this))
        showDialog(dialog, DialogType.LOGOUT)
    }

    companion object {
        private const val KEY_DIALOG = "settings_dialog"
        private const val KEY_PENDING_LOCALE = "settings_pending_locale"
    }
}

/** Chỉ dùng chung trong luồng cài đặt; không thay đổi giao diện chung hay điều hướng của ứng dụng. */
internal object SettingsUi {
    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density + .5f).toInt()
    fun color(context: Context, id: Int) = ContextCompat.getColor(context, id)
    fun lp(top: Int = 0, bottom: Int = 0, context: Context) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(context, top)
        bottomMargin = dp(context, bottom)
    }
    fun shape(context: Context, fill: Int, radius: Int = 18, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color(context, fill))
        cornerRadius = dp(context, radius).toFloat()
        stroke?.let { setStroke(dp(context, 1), color(context, it)) }
    }
    fun text(context: Context, value: String, size: Int, bold: Boolean = false, secondary: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        typeface = ResourcesCompat.getFont(context, when {
            bold && size >= 18 -> R.font.inter_bold
            bold -> R.font.inter_semibold
            else -> R.font.inter_regular
        })
        setTextColor(color(context, if (secondary) R.color.text_secondary else R.color.text_primary))
        includeFontPadding = false
        setLineSpacing(dp(context, 3).toFloat(), 1f)
    }
    fun page(activity: AppCompatActivity, title: Int): LinearLayout {
        activity.enableEdgeToEdge(SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(context, R.color.background))
        }
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 12), dp(context, 8), dp(context, 24), dp(context, 8))
        }
        header.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ColorStateList.valueOf(color(context, R.color.text_primary))
            contentDescription = activity.getString(R.string.settings_back)
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
            background = RippleDrawable(ColorStateList.valueOf(color(context, R.color.ripple_light)), null, shape(context, R.color.white))
            setOnClickListener { activity.finish() }
        }, LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)))
        header.addView(text(activity, activity.getString(title), 20, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(activity, 8) })
        root.addView(header)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 24), dp(context, 16), dp(context, 24), dp(context, 28))
        }
        root.addView(NestedScrollView(activity).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        activity.setContentView(root)
        ViewCompat.requestApplyInsets(root)
        return content
    }
    fun card(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(context, R.color.white, 18)
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
    }
    fun row(context: Context, title: String, description: String?, icon: Int, pill: String? = null, tint: Int = R.color.primary): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 76)
            setPadding(dp(context, 16), dp(context, 18), dp(context, 16), dp(context, 18))
            background = RippleDrawable(ColorStateList.valueOf(color(context, R.color.ripple_light)), shape(context, R.color.white), shape(context, R.color.white))
            addView(ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(color(context, tint))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(context, 22), dp(context, 22)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(context, title, 14, true).apply { if (tint == R.color.coral) setTextColor(color(context, tint)) })
                if (description != null) addView(text(context, description, 12, secondary = true), lp(top = 6, context = context))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(context, 14); marginEnd = dp(context, 8) })
            if (pill != null) addView(text(context, pill, 10, true).apply {
                setTextColor(color(context, R.color.primary))
                background = shape(context, R.color.pale_teal, 12)
                setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 6))
            }) else if (tint != R.color.coral) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_arrow_right)
                imageTintList = ColorStateList.valueOf(color(context, R.color.text_secondary))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)))
        }
    }
    fun button(context: Context, label: String, filled: Boolean = true, tint: Int = R.color.primary, action: () -> Unit) = text(context, label, 15, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(context, 52)
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        setTextColor(color(context, if (filled) R.color.white else tint))
        background = RippleDrawable(ColorStateList.valueOf(color(context, R.color.ripple_light)), shape(context, if (filled) tint else R.color.white, 16, if (filled) null else R.color.border), shape(context, R.color.white, 16))
        setOnClickListener { action() }
    }
    fun avatar(context: Context, size: Int) = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size))
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = shape(context, R.color.pale_teal, size)
        clipToOutline = true
        contentDescription = context.getString(R.string.settings_avatar)
        loadAvatar(this, null)
    }
    fun loadAvatar(view: ImageView, uri: String?) {
        TripImages.loadAvatar(view, uri, R.drawable.ic_default_avatar, size = 256)
    }
    fun dialog(context: Context, title: String, description: String): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(context)
        val body = card(context).apply {
            setPadding(dp(context, 24), dp(context, 28), dp(context, 24), dp(context, 24))
            addView(text(context, title, 22, true))
            addView(text(context, description, 14, secondary = true), lp(top = 12, context = context))
        }
        dialog.setContentView(NestedScrollView(context).apply { addView(body) })
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        return dialog to body
    }
    fun show(dialog: Dialog) {
        dialog.show()
        val width = minOf(dp(dialog.context, 392), dialog.context.resources.displayMetrics.widthPixels - dp(dialog.context, 48))
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    fun message(context: Context, title: String, description: String) {
        val (dialog, body) = dialog(context, title, description)
        body.addView(button(context, context.getString(R.string.settings_close), false) { dialog.dismiss() }, lp(top = 24, context = context))
        show(dialog)
    }
}
