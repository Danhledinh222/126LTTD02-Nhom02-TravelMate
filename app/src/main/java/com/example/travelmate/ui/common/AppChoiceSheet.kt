package com.example.travelmate.ui.common

import com.example.travelmate.R
import com.example.travelmate.ui.profile.ProfileUi
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Bảng chọn thao tác dùng chung. Chọn hoặc đóng một mục không tự động ghi dữ liệu. */
object AppChoiceSheet {
    data class Choice(
        val title: String,
        val subtitle: String = "",
        val icon: Int = R.drawable.ic_calendar,
        val image: Int? = null,
        val enabled: Boolean = true,
        val badge: String? = null,
        /** Tiêu đề phần tùy chọn được hiển thị phía trên mục này khi không null. */
        val sectionHeader: String? = null,
        val onClick: () -> Unit
    )

    fun show(
        activity: AppCompatActivity,
        title: String,
        subtitle: String = "",
        items: List<Choice>,
        primaryAction: Choice? = null,
        emptyMessage: String = "Không có mục nào khả dụng",
        onDismiss: () -> Unit = {}
    ): BottomSheetDialog {
        val ui = ProfileUi(activity)
        val dialog = BottomSheetDialog(activity)
        // Cho menu ngắn tự co giãn, nhưng giữ phần đầu/cuối luôn hiển thị với danh sách dài.
        val root = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cap = (resources.displayMetrics.heightPixels * .85f).toInt()
                val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) cap
                    else minOf(cap, MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = ui.rounded(Color.WHITE, 24)
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(20))
        }
        root.addView(View(activity).apply { background = ui.rounded(0xFFD8E5E3.toInt(), 2) },
            LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        ui.addGap(root, 8)
        val header = ui.row()
        val headings = ui.column()
        headings.addView(ui.text(title, 20f, true).apply { ViewCompat.setAccessibilityHeading(this, true) })
        if (subtitle.isNotBlank()) {
            ui.addGap(headings, 6)
            headings.addView(ui.text(subtitle, 13f, color = ProfileUi.MUTED))
        }
        header.addView(headings, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ui.text("×", 26f, color = ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
            contentDescription = "Đóng"
            background = RippleDrawable(ColorStateList.valueOf(0x1F0A5C6B), ui.rounded(ProfileUi.PALE, 24), null)
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)).apply { marginStart = ui.dp(12) })
        root.addView(header)
        ui.addGap(root, 20)

        val body = ui.column()
        val scroll = ScrollView(activity).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
        if (items.isEmpty()) {
            body.addView(ui.text(emptyMessage, 14f, color = ProfileUi.MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(12), ui.dp(24), ui.dp(12), ui.dp(24))
            })
        }
        items.forEachIndexed { index, item ->
            item.sectionHeader?.let { header ->
                if (index > 0) ui.addGap(body, 6)
                body.addView(ui.text(header, 11f, true, ProfileUi.MUTED).apply {
                    letterSpacing = 0.06f
                    setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(6))
                    ViewCompat.setAccessibilityHeading(this, true)
                })
            }
            if (index > 0 && item.sectionHeader == null) ui.addGap(body, 10)
            val row = ui.row().apply {
                minimumHeight = ui.dp(76)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                background = RippleDrawable(ColorStateList.valueOf(0x1F0A5C6B),
                    ui.rounded(0xFFF7FAFA.toInt(), 16, 0xFFDFE9E8.toInt()), null)
                isEnabled = item.enabled
                alpha = if (item.enabled) 1f else .5f
                isFocusable = true
                setOnClickListener {
                    if (item.enabled) {
                        dialog.dismiss()
                        item.onClick()
                    }
                }
            }
            val visual = ImageView(activity).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                if (item.image != null && item.image != 0) {
                    setImageResource(item.image)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(Color.TRANSPARENT, 12)
                    clipToOutline = true
                } else {
                    setImageResource(item.icon)
                    imageTintList = ColorStateList.valueOf(ProfileUi.TEAL)
                    background = ui.rounded(0xFFE7F2F0.toInt(), 12)
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                }
            }
            row.addView(visual, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            ui.addGap(row, 12)
            val labels = ui.column()
            labels.addView(ui.text(item.title, 14f, true))
            if (item.subtitle.isNotBlank()) {
                ui.addGap(labels, 4)
                labels.addView(ui.text(item.subtitle, 12f, color = ProfileUi.MUTED))
            }
            // Các nhãn nằm dưới văn bản, không chen vào một cột hẹp riêng trên màn hình nhỏ.
            item.badge?.let {
                ui.addGap(labels, 4)
                labels.addView(ui.text(it, 11f, true, ProfileUi.TEAL))
            }
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            ui.addGap(row, 10)
            row.addView(ui.icon(R.drawable.ic_arrow_right, 18, ProfileUi.MUTED))
            body.addView(row)
        }
        primaryAction?.let { action ->
            ui.addGap(root, 16)
            val button = ui.row().apply {
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(52)
                setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), ui.rounded(ProfileUi.TEAL, 14), null)
                isEnabled = action.enabled
                isFocusable = true
                setOnClickListener {
                    if (action.enabled) {
                        dialog.dismiss()
                        action.onClick()
                    }
                }
            }
            button.addView(ui.icon(action.icon, 20, Color.WHITE))
            ui.addGap(button, 10)
            button.addView(ui.text(action.title, 14f, true, Color.WHITE), LinearLayout.LayoutParams(-2, -2))
            root.addView(button)
        }
        dialog.setContentView(root)
        dialog.behavior.apply {
            peekHeight = activity.resources.displayMetrics.heightPixels
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.background = ColorDrawable(Color.TRANSPARENT)
            dialog.behavior.apply {
                peekHeight = activity.resources.displayMetrics.heightPixels
                state = BottomSheetBehavior.STATE_EXPANDED
                skipCollapsed = true
            }
            ViewCompat.setOnApplyWindowInsetsListener(root) { target, insets ->
                val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                target.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(20) + nav.bottom)
                insets
            }
            ViewCompat.requestApplyInsets(root)
        }
        dialog.show()
        // Các callback tham chiếu Activity này, nên không khôi phục fragment trống, không hoạt động khi xoay màn hình.
        activity.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                dialog.dismiss()
                owner.lifecycle.removeObserver(this)
            }
        }.also { observer ->
            dialog.setOnDismissListener {
                activity.lifecycle.removeObserver(observer)
                onDismiss()
            }
        })
        return dialog
    }
}
