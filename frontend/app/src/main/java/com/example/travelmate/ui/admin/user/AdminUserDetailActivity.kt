package com.example.travelmate.ui.admin.user

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.ui.admin.AdminTab
import com.example.travelmate.ui.admin.AdminWidgets
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.screen
import com.example.travelmate.ui.admin.AdminWidgets.text

class AdminUserDetailActivity : AppCompatActivity() {
    private val adminRepository by lazy { AdminRepository.from(this) }
    private lateinit var body: LinearLayout
    private var userId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        userId = intent.getStringExtra("USER_ID")
        body = screen("Chi tiết người dùng", AdminTab.USERS) { finish() }.second
    }

    override fun onResume() {
        super.onResume()
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        render()
    }

    private fun render() {
        body.removeAllViews()
        val user = userId?.let(adminRepository::getUserById)
        if (user == null) {
            finish()
            return
        }

        // Thẻ tóm tắt hồ sơ
        body.addView(card().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(24))

            addView(text(user.avatarLetters, 22f, AdminWidgets.TEAL, true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(0xFFDEF2EF.toInt())
                    cornerRadius = dp(34).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(68), dp(68))
            })

            addView(text(user.name, 20f, AdminWidgets.INK, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, dp(4))
            })

            val isActive = user.status == "Hoạt động"
            addView(TextView(this@AdminUserDetailActivity).apply {
                text = "${user.role}  ·  ${user.status}"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (isActive) AdminWidgets.TEAL else 0xFFDC2626.toInt())
                background = GradientDrawable().apply {
                    setColor(if (isActive) 0xFFDEF2EF.toInt() else 0xFFFEE2E2.toInt())
                    cornerRadius = dp(8).toFloat()
                }
                setPadding(dp(12), dp(5), dp(12), dp(5))
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    topMargin = dp(6)
                }
            })
        })

        // Thẻ các trường thông tin
        body.addView(card().apply {
            addView(text("Thông tin tài khoản", 16f, AdminWidgets.INK, true))

            val items = listOf(
                "Email" to user.email,
                "Số điện thoại" to user.phone.ifBlank { "Chưa cập nhật" },
                "Ngày tham gia" to user.createdAt,
                "Trạng thái" to user.status
            )

            items.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    addView(View(this@AdminUserDetailActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                            topMargin = dp(12)
                            bottomMargin = dp(4)
                        }
                        setBackgroundColor(0xFFE2E8F0.toInt())
                    })
                }
                addView(text(label, 12f, AdminWidgets.MUTED).apply {
                    setPadding(0, dp(8), 0, dp(3))
                })
                addView(text(value, 14f, AdminWidgets.INK, true))
            }
        })

        // Nút chỉnh sửa
        body.addView(TextView(this).apply {
            text = "Sửa thông tin"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_admin_button_primary)
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply {
                topMargin = dp(12)
                bottomMargin = dp(16)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                startActivity(Intent(this@AdminUserDetailActivity, AdminUserEditActivity::class.java).putExtra("USER_ID", user.id))
            }
        })
    }
}
