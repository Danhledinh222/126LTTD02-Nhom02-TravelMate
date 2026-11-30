package com.example.travelmate.ui.weather

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.remote.weather.*
import com.example.travelmate.data.repository.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.domain.logic.*

import com.example.travelmate.R
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.app.Dialog
import android.os.Bundle
import android.content.ContextWrapper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.travelmate.ui.profile.ProfileUi
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/** Các tham số vẫn còn sau khi tạo lại; yêu cầu thuộc về bảng đang gắn, không thuộc Activity cũ. */
class WeatherDetailSheet : BottomSheetDialogFragment() {
    companion object {
        private const val TAG = "weather_details"
        fun show(context: Context, location: WeatherLocation?, date: String?) {
            var host = context
            while (host is ContextWrapper && host !is AppCompatActivity) host = host.baseContext
            val activity = host as? AppCompatActivity ?: return
            val manager = activity.supportFragmentManager
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            WeatherDetailSheet().apply {
                arguments = Bundle().apply {
                    putString("date", date)
                    location?.let {
                        putBoolean("located", true)
                        it.latitude?.let { lat -> putDouble("latitude", lat) }
                        it.longitude?.let { lon -> putDouble("longitude", lon) }
                        putString("label", it.label)
                        putBoolean("area", it.isArea)
                        putString("scope", it.scopeNote)
                        putString("place_id", it.placeId)
                    }
                }
            }.show(manager, TAG)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val activity = requireActivity() as AppCompatActivity
        val args = requireArguments()
        val date = args.getString("date")
        fun coordinate(key: String): Double? = if (args.containsKey(key)) args.getDouble(key) else null
        val location = if (args.getBoolean("located")) WeatherLocation(coordinate("latitude"),
            coordinate("longitude"), args.getString("label").orEmpty(), args.getBoolean("area"),
            args.getString("scope").orEmpty(), args.getString("place_id")) else null
        val ui = ProfileUi(activity)
        val dialog = BottomSheetDialog(activity, theme)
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
        val titleText = if (date == null) "Thời tiết hiện tại" else "Thời tiết ngày ghé"
        headings.addView(ui.text(titleText, 20f, true).apply { ViewCompat.setAccessibilityHeading(this, true) })
        if (date != null) {
            ui.addGap(headings, 4)
            headings.addView(ui.text(weatherDisplayDate(date), 12f, color = ProfileUi.MUTED))
        }
        header.addView(headings, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ui.text("×", 26f, color = ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
            contentDescription = "Đóng chi tiết thời tiết"
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x1F0A5C6B), ui.rounded(ProfileUi.PALE, 24), null)
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)).apply { marginStart = ui.dp(12) })
        root.addView(header)
        ui.addGap(root, 16)

        val fullPanel = WeatherPanelView(activity).apply {
            expanded = true
            configure(location, date)
        }
        val scroll = NestedScrollView(activity).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(fullPanel)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
        dialog.setContentView(root)
        dialog.behavior.apply {
            peekHeight = activity.resources.displayMetrics.heightPixels
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.background = ColorDrawable(Color.TRANSPARENT)
            ViewCompat.setOnApplyWindowInsetsListener(root) { target, insets ->
                val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                target.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(20) + nav.bottom)
                insets
            }
            ViewCompat.requestApplyInsets(root)
        }
        return dialog
    }
}
