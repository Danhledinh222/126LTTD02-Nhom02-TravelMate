package com.example.travelmate.ui.trip
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R

/**
 * Bảng chọn phía dưới dùng chung, theo thiết kế của người dùng.
 * Cho phép người dùng chọn giữa trình lập kế hoạch AI và quy trình thủ công.
 */
object TripCreationSheet {

    private fun findActivity(context: Context): AppCompatActivity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is AppCompatActivity) return current
            current = current.baseContext
        }
        return null
    }

    fun show(context: Context, onDismiss: (() -> Unit)? = null) {
        val activity = findActivity(context) ?: return
        show(activity, onDismiss)
    }

    fun show(activity: AppCompatActivity, onDismiss: (() -> Unit)? = null) {
        val ui = ProfileUi(activity)
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density + 0.5f).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                val radius = dp(24).toFloat()
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }

        // Dấu tay nắm để kéo
        val handle = View(activity).apply {
            background = ui.rounded(0xFFD6E2E0.toInt(), 3)
        }
        root.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(16)
        })

        // Hàng tiêu đề có tên và nút đóng
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(activity).apply {
            text = "Bắt đầu hành trình của bạn"
            textSize = 18f
            setTextColor(ProfileUi.INK)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_bold)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        headerRow.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))

        val closeBtn = FrameLayout(activity).apply {
            background = ui.rounded(Color.WHITE, 20, 0xFFE0EAE8.toInt())
            isFocusable = true
            isClickable = true
            contentDescription = "Đóng"
            setOnClickListener { dialog.dismiss() }
            val x = TextView(activity).apply {
                text = "✕"
                textSize = 14f
                setTextColor(ProfileUi.INK)
                gravity = Gravity.CENTER
            }
            addView(x, FrameLayout.LayoutParams(-1, -1))
        }
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(dp(36), dp(36)))
        root.addView(headerRow, LinearLayout.LayoutParams(-1, -2))

        // Tiêu đề phụ
        val subtitle = TextView(activity).apply {
            text = "Bạn muốn TravelMate đồng hành theo cách nào?"
            textSize = 13f
            setTextColor(ProfileUi.MUTED)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_regular)
        }
        root.addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
            bottomMargin = dp(18)
        })

        // Lựa chọn 1: Lập kế hoạch bằng AI
        val aiCard = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(0xFFEAF5F4.toInt(), 18, ProfileUi.TEAL)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            isFocusable = true
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                activity.startActivity(AiTripPlannerActivity.intent(activity))
            }
        }
        val aiIcon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_star)
            setColorFilter(ProfileUi.TEAL)
        }
        aiCard.addView(aiIcon, LinearLayout.LayoutParams(dp(24), dp(24)))

        val aiTextCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        aiTextCol.addView(TextView(activity).apply {
            text = "Lên lịch trình với AI"
            textSize = 15f
            setTextColor(ProfileUi.INK)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_bold)
        })
        aiTextCol.addView(TextView(activity).apply {
            text = "Chọn gu du lịch, nhận gợi ý theo từng ngày."
            textSize = 12f
            setTextColor(ProfileUi.MUTED)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_regular)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

        val aiBadge = TextView(activity).apply {
            text = "✦ Tạo với AI"
            textSize = 11f
            setTextColor(ProfileUi.TEAL)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_semibold)
            background = ui.rounded(Color.WHITE, 8)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                activity.startActivity(AiTripPlannerActivity.intent(activity))
            }
        }
        aiTextCol.addView(aiBadge, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })

        aiCard.addView(aiTextCol, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        root.addView(aiCard, LinearLayout.LayoutParams(-1, -2))

        // Lựa chọn 2: Lập kế hoạch thủ công
        val manualCard = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(Color.WHITE, 18, 0xFFD6E7E4.toInt())
            setPadding(dp(16), dp(16), dp(16), dp(16))
            isFocusable = true
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                activity.startActivity(ManualTripActivity.intent(activity))
            }
        }
        val manualIcon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_calendar)
            setColorFilter(ProfileUi.TEAL)
        }
        manualCard.addView(manualIcon, LinearLayout.LayoutParams(dp(24), dp(24)))

        val manualTextCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        manualTextCol.addView(TextView(activity).apply {
            text = "Tự lên lịch trình"
            textSize = 15f
            setTextColor(ProfileUi.INK)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_bold)
        })
        manualTextCol.addView(TextView(activity).apply {
            text = "Tự chọn điểm dừng và sắp xếp hành trình."
            textSize = 12f
            setTextColor(ProfileUi.MUTED)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_regular)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

        val manualBadge = TextView(activity).apply {
            text = "✎ Tạo thủ công"
            textSize = 11f
            setTextColor(ProfileUi.TEAL)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_semibold)
            background = ui.rounded(ProfileUi.PALE, 8)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                activity.startActivity(ManualTripActivity.intent(activity))
            }
        }
        manualTextCol.addView(manualBadge, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })

        manualCard.addView(manualTextCol, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        root.addView(manualCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // Ghi chú cuối bảng
        val footerNote = TextView(activity).apply {
            text = "Cả hai cách đều cho phép chỉnh sửa và lưu chuyến đi."
            textSize = 12f
            setTextColor(ProfileUi.MUTED)
            typeface = ResourcesCompat.getFont(activity, R.font.inter_regular)
        }
        root.addView(footerNote, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(18)
            bottomMargin = dp(4)
        })

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(dp(20) + bars.left, dp(12), dp(20) + bars.right, dp(24) + bars.bottom)
            insets
        }

        dialog.setContentView(root)
        dialog.window?.let { win ->
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            win.setGravity(Gravity.BOTTOM)
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            win.setDimAmount(0.45f)
            WindowCompat.setDecorFitsSystemWindows(win, false)
            WindowCompat.getInsetsController(win, root).isAppearanceLightNavigationBars = true
        }
        onDismiss?.let { dialog.setOnDismissListener { it() } }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        ViewCompat.requestApplyInsets(root)
    }
}
