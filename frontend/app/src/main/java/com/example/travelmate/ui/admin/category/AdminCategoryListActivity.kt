package com.example.travelmate.ui.admin.category

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.domain.model.AdminCategory
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.ui.admin.AdminNavHelper
import com.example.travelmate.ui.admin.AdminTab

class AdminCategoryListActivity : AppCompatActivity() {

    private val adminRepository by lazy { AdminRepository.from(this) }

    private lateinit var containerItems: LinearLayout
    private lateinit var tvTotalCount: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminNavHelper.requireAdmin(this)) return
        setContentView(R.layout.admin_activity_category_list)

        initViews()
        setupListeners()
        renderList()
        AdminNavHelper.setup(this, AdminTab.CATEGORIES)
    }

    override fun onResume() {
        super.onResume()
        if (!AdminNavHelper.requireAdmin(this)) return
        renderList()
    }

    private fun initViews() {
        containerItems = findViewById(R.id.container_category_items)
        tvTotalCount = findViewById(R.id.tv_category_total_count)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_cat_list_back).setOnClickListener {
            finish()
        }

        findViewById<View>(R.id.btn_add_category_top).setOnClickListener {
            startActivity(Intent(this, AdminCategoryEditActivity::class.java))
        }
    }

    private fun renderList() {
        containerItems.removeAllViews()
        val categories = adminRepository.getCategories()
        tvTotalCount.text = "${categories.size} danh mục hoạt động"

        val inflater = LayoutInflater.from(this)

        categories.forEach { cat ->
            val itemView = inflater.inflate(R.layout.admin_item_category, containerItems, false)

            val layoutIcon = itemView.findViewById<FrameLayout>(R.id.layout_cat_icon_container)
            val imgIcon = itemView.findViewById<ImageView>(R.id.img_cat_icon)
            val tvName = itemView.findViewById<TextView>(R.id.tv_cat_name)
            val tvCount = itemView.findViewById<TextView>(R.id.tv_cat_places_count)
            val btnEdit = itemView.findViewById<View>(R.id.btn_edit_cat)
            val btnDelete = itemView.findViewById<View>(R.id.btn_delete_cat)

            tvName.text = cat.name
            tvCount.text = "${cat.destinationCount} địa điểm liên kết"

            val (iconRes, tintColor, bgTint) = getCategoryVisual(cat.iconType)
            imgIcon.setImageResource(iconRes)
            imgIcon.setColorFilter(tintColor)
            layoutIcon.backgroundTintList = android.content.res.ColorStateList.valueOf(bgTint)

            btnEdit.setOnClickListener {
                val intent = Intent(this, AdminCategoryEditActivity::class.java).apply {
                    putExtra("CAT_ID", cat.id)
                }
                startActivity(intent)
            }

            btnDelete.setOnClickListener {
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
                            adminRepository.deleteCategory(cat.id)
                            Toast.makeText(this, "Đã xóa danh mục ${cat.name}", Toast.LENGTH_SHORT).show()
                            renderList()
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                }
            }

            containerItems.addView(itemView)
        }
    }

    companion object {
        fun getCategoryVisual(iconType: String): Triple<Int, Int, Int> {
            return when (iconType.lowercase()) {
                "beach" -> Triple(R.drawable.ic_beach, 0xFF0D9488.toInt(), 0xFFDEF2EF.toInt())
                "nature" -> Triple(R.drawable.ic_mountain, 0xFF10B981.toInt(), 0xFFE6F4EA.toInt())
                "food" -> Triple(R.drawable.ic_food, 0xFFF59E0B.toInt(), 0xFFFEF3C7.toInt())
                "culture" -> Triple(R.drawable.ic_culture, 0xFF8B5CF6.toInt(), 0xFFEDE9FE.toInt())
                "city" -> Triple(R.drawable.ic_city, 0xFF64748B.toInt(), 0xFFF1F5F9.toInt())
                else -> Triple(R.drawable.ic_star, 0xFF0D9488.toInt(), 0xFFDEF2EF.toInt())
            }
        }
    }
}
