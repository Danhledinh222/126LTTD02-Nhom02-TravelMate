package com.example.travelmate.ui.admin.user

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.domain.model.AdminUser
import com.example.travelmate.ui.admin.AdminTab
import com.example.travelmate.ui.admin.AdminWidgets
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.screen
import com.example.travelmate.ui.admin.AdminWidgets.text

class AdminUserListActivity : AppCompatActivity() {
    private val adminRepository by lazy { AdminRepository.from(this) }
    private lateinit var body: LinearLayout
    private lateinit var list: LinearLayout
    private var query = ""
    private var filter = "Tất cả"
    private lateinit var filters: LinearLayout
    private lateinit var summary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        body = screen("Quản lý người dùng", AdminTab.USERS) { finish() }.second

        // Tiêu đề và nút Thêm ở phần đầu
        body.addView(row().apply {
            addView(text("Tài khoản demo", 18f, AdminWidgets.INK, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(TextView(this@AdminUserListActivity).apply {
                text = "+ Thêm"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_admin_button_primary)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                layoutParams = LinearLayout.LayoutParams(-2, dp(38))
                isClickable = true
                isFocusable = true
                setOnClickListener { startActivity(Intent(this@AdminUserListActivity, AdminUserEditActivity::class.java)) }
            })
        })

        body.addView(text("Thao tác chỉ thay đổi dữ liệu ảo trong phiên chạy này.", 12f, AdminWidgets.MUTED).apply {
            setPadding(0, dp(6), 0, dp(12))
        })

        // Thanh tìm kiếm với ic_search
        val searchContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_admin_search_bar)
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(-1, dp(44))

            addView(ImageView(this@AdminUserListActivity).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(0xFF64748B.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })

            val searchEdit = EditText(this@AdminUserListActivity).apply {
                hint = "Tìm theo tên, email hoặc số điện thoại"
                setHintTextColor(0xFF94A3B8.toInt())
                setTextColor(AdminWidgets.INK)
                textSize = 13.5f
                isSingleLine = true
                background = null
                setPadding(dp(10), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(-1, -1)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        query = s?.toString()?.trim().orEmpty()
                        render()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }
            addView(searchEdit)
        }
        body.addView(searchContainer)

        // Hàng các chip lọc
        filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val scrollChips = HorizontalScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalScrollBarEnabled = false
            addView(filters)
        }
        body.addView(scrollChips)

        // Dải hiển thị tổng số lượng
        summary = text("", 12f, AdminWidgets.MUTED, true).apply {
            setPadding(0, dp(2), 0, dp(10))
        }
        body.addView(summary)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(list)

        renderFilters()
        render()
    }

    override fun onResume() {
        super.onResume()
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        if (::list.isInitialized) render()
    }

    private fun renderFilters() {
        filters.removeAllViews()
        val options = listOf("Tất cả", "Hoạt động", "Đã khóa", "Quản trị viên")
        options.forEachIndexed { index, option ->
            val isSelected = option == filter
            val chip = TextView(this).apply {
                text = option
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(8), dp(14), dp(8))
                if (isSelected) {
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(AdminWidgets.TEAL)
                        cornerRadius = dp(20).toFloat()
                    }
                } else {
                    setTextColor(AdminWidgets.MUTED)
                    background = GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(20).toFloat()
                        setStroke(dp(1), 0xFFE2E8F0.toInt())
                    }
                }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    if (index > 0) marginStart = dp(8)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    filter = option
                    renderFilters()
                    render()
                }
            }
            filters.addView(chip)
        }
    }

    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val all = adminRepository.getUsers()
        val shown = all.filter { user ->
            (filter == "Tất cả" || if (filter == "Quản trị viên") user.role == filter else user.status == filter) &&
                (query.isEmpty() || user.name.contains(query, true) || user.email.contains(query, true) || user.phone.contains(query, true))
        }

        summary.text = "${shown.size} người dùng · ${adminRepository.getActiveUserCount()} hoạt động · ${adminRepository.getLockedUserCount()} đã khóa"

        if (shown.isEmpty()) {
            list.addView(text("Không tìm thấy người dùng phù hợp.", 14f, AdminWidgets.MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(50), 0, dp(50))
            })
            return
        }

        shown.forEach { user -> list.addView(userCard(user)) }
    }

    private fun userCard(user: AdminUser) = card().apply {
        // Hàng 1: ảnh đại diện, tên và email, nhãn trạng thái
        addView(row().apply {
            // Ảnh đại diện
            addView(text(user.avatarLetters.ifBlank { user.name.take(2).uppercase() }, 14f, AdminWidgets.TEAL, true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(0xFFDEF2EF.toInt())
                    cornerRadius = dp(22).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
            })

            // Thông tin
            addView(LinearLayout(this@AdminUserListActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(text(user.name, 15f, AdminWidgets.INK, true))
                addView(text(user.email, 12.5f, AdminWidgets.MUTED).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            })

            // Nhãn trạng thái
            val isActive = user.status == "Hoạt động"
            addView(TextView(this@AdminUserListActivity).apply {
                text = if (isActive) "Đang mở" else "Đã khóa"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (isActive) AdminWidgets.TEAL else 0xFFDC2626.toInt())
                background = GradientDrawable().apply {
                    setColor(if (isActive) 0xFFDEF2EF.toInt() else 0xFFFEE2E2.toInt())
                    cornerRadius = dp(8).toFloat()
                }
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
        })

        // Hàng 2: phụ đề
        addView(text("${user.role}  ·  Tham gia ${user.createdAt}", 12f, AdminWidgets.MUTED).apply {
            setPadding(0, dp(10), 0, dp(12))
        })

        // Hàng 3: các nút thao tác
        addView(row().apply {
            addView(TextView(this@AdminUserListActivity).apply {
                text = "Chi tiết"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(AdminWidgets.TEAL)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_admin_button_secondary)
                setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(-2, dp(34))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    startActivity(Intent(this@AdminUserListActivity, AdminUserDetailActivity::class.java).putExtra("USER_ID", user.id))
                }
            })

            addView(TextView(this@AdminUserListActivity).apply {
                text = "Sửa"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(AdminWidgets.TEAL)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_admin_button_secondary)
                setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(-2, dp(34)).apply { marginStart = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    startActivity(Intent(this@AdminUserListActivity, AdminUserEditActivity::class.java).putExtra("USER_ID", user.id))
                }
            })

            val isActive = user.status == "Hoạt động"
            addView(TextView(this@AdminUserListActivity).apply {
                text = if (isActive) "Khóa" else "Mở khóa"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (isActive) 0xFFDC2626.toInt() else AdminWidgets.TEAL)
                gravity = Gravity.CENTER
                setBackgroundResource(if (isActive) R.drawable.bg_admin_button_danger else R.drawable.bg_admin_button_secondary)
                setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(-2, dp(34)).apply { marginStart = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    AlertDialog.Builder(this@AdminUserListActivity)
                        .setTitle(if (isActive) "Khóa tài khoản?" else "Mở khóa tài khoản?")
                        .setMessage("Thay đổi trạng thái demo của ${user.name}?")
                        .setPositiveButton("Xác nhận") { _, _ ->
                            adminRepository.toggleUserStatus(user.id)
                            render()
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                }
            })
        })
    }
}
