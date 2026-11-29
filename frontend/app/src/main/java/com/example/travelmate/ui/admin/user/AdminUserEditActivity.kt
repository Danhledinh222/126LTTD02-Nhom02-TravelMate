package com.example.travelmate.ui.admin.user

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.Patterns
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.domain.model.AdminUser
import com.example.travelmate.ui.admin.AdminTab
import com.example.travelmate.ui.admin.AdminWidgets
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.screen
import com.example.travelmate.ui.admin.AdminWidgets.text
import java.util.UUID

class AdminUserEditActivity : AppCompatActivity() {
    private val adminRepository by lazy { AdminRepository.from(this) }
    private var userId: String? = null
    private lateinit var name: EditText
    private lateinit var email: EditText
    private lateinit var phone: EditText
    private lateinit var role: Spinner
    private lateinit var status: Spinner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        userId = intent.getStringExtra("USER_ID")
        val existing = userId?.let(adminRepository::getUserById)
        val body = screen(
            if (existing == null) "Thêm người dùng" else "Sửa người dùng",
            AdminTab.USERS
        ) { finish() }.second

        body.addView(text("Dữ liệu tài khoản minh họa", 18f, AdminWidgets.INK, true))
        body.addView(text("Không tạo tài khoản đăng nhập thật. Chỉ cập nhật danh sách quản trị demo.", 12.5f, AdminWidgets.MUTED).apply {
            setPadding(0, dp(4), 0, dp(16))
        })

        val form = card()
        name = field(form, "Họ và tên *", "Nhập tên người dùng", existing?.name)
        email = field(form, "Email *", "name@example.com", existing?.email)
        phone = field(form, "Số điện thoại", "0900 000 000", existing?.phone)
        role = choice(form, "Vai trò", listOf("Người dùng", "Quản trị viên"), existing?.role)
        status = choice(form, "Trạng thái", listOf("Hoạt động", "Đã khóa"), existing?.status)
        body.addView(form)

        body.addView(TextView(this).apply {
            text = if (existing == null) "Thêm người dùng" else "Lưu thay đổi"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_admin_button_primary)
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply {
                topMargin = dp(8)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { save() }
        })

        if (existing != null) {
            body.addView(TextView(this).apply {
                text = "Xóa tài khoản demo"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFDC2626.toInt())
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_admin_button_danger)
                layoutParams = LinearLayout.LayoutParams(-1, dp(48)).apply {
                    topMargin = dp(12)
                    bottomMargin = dp(16)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    AlertDialog.Builder(this@AdminUserEditActivity)
                        .setTitle("Xóa người dùng?")
                        .setMessage("Xóa ${existing.name} khỏi danh sách ảo?")
                        .setPositiveButton("Xóa") { _, _ ->
                            adminRepository.deleteUser(existing.id)
                            finish()
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)
    }

    private fun field(parent: LinearLayout, label: String, hint: String, initial: String?) = EditText(this).also { input ->
        parent.addView(text(label, 12.5f, AdminWidgets.INK, true).apply {
            setPadding(0, dp(10), 0, dp(5))
        })
        input.hint = hint
        input.setHintTextColor(0xFF94A3B8.toInt())
        input.setText(initial.orEmpty())
        input.isSingleLine = true
        input.textSize = 13.5f
        input.setTextColor(AdminWidgets.INK)
        input.setPadding(dp(14), 0, dp(14), 0)
        input.setBackgroundResource(R.drawable.bg_admin_input_field)
        parent.addView(input, LinearLayout.LayoutParams(-1, dp(48)))
    }

    private fun choice(parent: LinearLayout, label: String, options: List<String>, initial: String?) = Spinner(this).also { spinner ->
        parent.addView(text(label, 12.5f, AdminWidgets.INK, true).apply {
            setPadding(0, dp(12), 0, dp(5))
        })
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
        spinner.setSelection(options.indexOf(initial).coerceAtLeast(0))
        spinner.setBackgroundResource(R.drawable.bg_admin_input_field)
        spinner.setPadding(dp(14), 0, dp(14), 0)
        parent.addView(spinner, LinearLayout.LayoutParams(-1, dp(48)))
    }

    private fun save() {
        val displayName = name.text.toString().trim()
        val address = email.text.toString().trim()
        if (displayName.isBlank()) {
            name.error = "Vui lòng nhập họ tên"
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
            email.error = "Email không hợp lệ"
            return
        }
        if (adminRepository.getUsers().any { it.email.equals(address, true) && it.id != userId }) {
            email.error = "Email đã tồn tại trong danh sách"
            return
        }
        val previous = userId?.let(adminRepository::getUserById)
        adminRepository.saveUser(AdminUser(
            id = previous?.id ?: "usr_${UUID.randomUUID().toString().take(8)}",
            name = displayName,
            email = address,
            phone = phone.text.toString().trim(),
            role = role.selectedItem.toString(),
            status = status.selectedItem.toString(),
            createdAt = previous?.createdAt ?: "15/11/2026",
            avatarLetters = displayName.split(" ").takeLast(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
        ))
        finish()
    }
}
