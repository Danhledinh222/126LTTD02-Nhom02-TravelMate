package com.example.travelmate.ui.admin.category

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.domain.model.AdminCategory
import com.example.travelmate.data.repository.AdminRepository
import java.util.UUID

class AdminCategoryEditActivity : AppCompatActivity() {

    private val adminRepository by lazy { AdminRepository.from(this) }

    private lateinit var tvFormTitle: TextView
    private lateinit var tvFormHeading: TextView
    private lateinit var btnDeleteTop: TextView
    private lateinit var imgPreviewIcon: ImageView
    private lateinit var tvPreviewName: TextView
    private lateinit var etName: EditText
    private lateinit var layoutIconChoices: LinearLayout
    private lateinit var btnSave: TextView

    private var categoryId: String? = null
    private var selectedIconType: String = "beach"

    private val availableIcons = listOf(
        "beach" to R.drawable.ic_beach,
        "nature" to R.drawable.ic_mountain,
        "food" to R.drawable.ic_food,
        "culture" to R.drawable.ic_culture,
        "city" to R.drawable.ic_city,
        "star" to R.drawable.ic_star
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        setContentView(R.layout.admin_activity_category_edit)
        com.example.travelmate.ui.admin.AdminNavHelper.applySystemInsets(this)

        categoryId = intent.getStringExtra("CAT_ID")

        initViews()
        setupListeners()
        setupIconChoices()
        loadDataIfEditing()
        updatePreview()
    }

    override fun onResume() {
        super.onResume()
        com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)
    }

    private fun initViews() {
        tvFormTitle = findViewById(R.id.tv_cat_form_title)
        tvFormHeading = findViewById(R.id.tv_cat_form_heading)
        btnDeleteTop = findViewById(R.id.btn_cat_delete_top)
        imgPreviewIcon = findViewById(R.id.img_preview_cat_icon)
        tvPreviewName = findViewById(R.id.tv_preview_cat_name)
        etName = findViewById(R.id.et_cat_name)
        layoutIconChoices = findViewById(R.id.layout_icon_choices)
        btnSave = findViewById(R.id.btn_save_category)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_cat_edit_back).setOnClickListener {
            finish()
        }

        etName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updatePreview()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnSave.setOnClickListener {
            saveCategory()
        }

        btnDeleteTop.setOnClickListener {
            categoryId?.let { id ->
                val cat = adminRepository.getCategoryById(id) ?: return@let
                if (cat.destinationCount > 0) {
                    AlertDialog.Builder(this)
                        .setTitle("Không thể xóa")
                        .setMessage("Danh mục \"${cat.name}\" đang có ${cat.destinationCount} địa điểm liên kết. Vui lòng chuyển hoặc xóa các địa điểm này trước khi xóa danh mục.")
                        .setPositiveButton("Đã hiểu", null)
                        .show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Xác nhận xóa")
                        .setMessage("Bạn có chắc chắn muốn xóa danh mục \"${cat.name}\"?")
                        .setPositiveButton("Xóa") { _, _ ->
                            adminRepository.deleteCategory(id)
                            Toast.makeText(this, "Đã xóa danh mục", Toast.LENGTH_SHORT).show()
                            finish()
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                }
            }
        }
    }

    private fun setupIconChoices() {
        layoutIconChoices.removeAllViews()
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        availableIcons.forEach { (type, resId) ->
            val isSelected = type.equals(selectedIconType, ignoreCase = true)

            val box = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                    marginEnd = dp(10)
                }
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    if (isSelected) {
                        setColor(0xFFDEF2EF.toInt())
                        setStroke(dp(2), 0xFF0A5C6B.toInt())
                    } else {
                        setColor(0xFFF1F5F9.toInt())
                    }
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedIconType = type
                    setupIconChoices()
                    updatePreview()
                }
            }

            val icon = ImageView(this).apply {
                setImageResource(resId)
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                setColorFilter(if (isSelected) 0xFF0A5C6B.toInt() else 0xFF547777.toInt())
            }

            box.addView(icon)
            layoutIconChoices.addView(box)
        }
    }

    private fun updatePreview() {
        val name = etName.text.toString().trim()
        tvPreviewName.text = if (name.isEmpty()) "Tên danh mục" else name

        val (iconRes, tintColor) = when (selectedIconType.lowercase()) {
            "beach" -> R.drawable.ic_beach to 0xFF0D9488.toInt()
            "nature" -> R.drawable.ic_mountain to 0xFF10B981.toInt()
            "food" -> R.drawable.ic_food to 0xFFF59E0B.toInt()
            "culture" -> R.drawable.ic_culture to 0xFF8B5CF6.toInt()
            "city" -> R.drawable.ic_city to 0xFF64748B.toInt()
            else -> R.drawable.ic_star to 0xFF0D9488.toInt()
        }
        imgPreviewIcon.setImageResource(iconRes)
        imgPreviewIcon.setColorFilter(tintColor)
        tvPreviewName.setTextColor(tintColor)
    }

    private fun loadDataIfEditing() {
        val id = categoryId ?: return
        val cat = adminRepository.getCategoryById(id) ?: return

        tvFormTitle.text = "Sửa danh mục"
        tvFormHeading.text = "Cập nhật danh mục"
        btnDeleteTop.visibility = View.VISIBLE
        btnSave.text = "Lưu thay đổi"

        etName.setText(cat.name)
        selectedIconType = cat.iconType
        setupIconChoices()
        updatePreview()
    }

    private fun saveCategory() {
        val name = etName.text.toString().trim()
        if (name.isEmpty()) {
            etName.error = "Vui lòng nhập tên danh mục"
            etName.requestFocus()
            return
        }

        val id = categoryId ?: "cat_${UUID.randomUUID().toString().take(8)}"
        val existing = adminRepository.getCategoryById(id)
        val count = existing?.destinationCount ?: 0

        val item = AdminCategory(
            id = id,
            name = name,
            iconType = selectedIconType,
            destinationCount = count
        )

        adminRepository.saveCategory(item)
        Toast.makeText(this, "✓ Đã lưu danh mục $name", Toast.LENGTH_SHORT).show()
        finish()
    }
}
