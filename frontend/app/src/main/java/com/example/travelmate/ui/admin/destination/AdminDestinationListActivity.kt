package com.example.travelmate.ui.admin.destination

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.example.travelmate.R
import com.example.travelmate.domain.model.AdminDestination
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.ui.admin.AdminNavHelper
import com.example.travelmate.ui.admin.AdminTab
import java.text.DecimalFormat

class AdminDestinationListActivity : AppCompatActivity() {

    private val adminRepository by lazy { AdminRepository.from(this) }

    private lateinit var containerItems: LinearLayout
    private lateinit var layoutEmpty: LinearLayout
    private lateinit var tvCountBanner: TextView
    private lateinit var etSearch: EditText
    private lateinit var layoutChips: LinearLayout

    private var selectedCategory: String = "Tất cả"
    private var searchQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminNavHelper.requireAdmin(this)) return
        setContentView(R.layout.admin_activity_destination_list)

        initViews()
        setupListeners()
        setupCategoryChips()
        renderList()
        AdminNavHelper.setup(this, AdminTab.DESTINATIONS)
    }

    override fun onResume() {
        super.onResume()
        if (!AdminNavHelper.requireAdmin(this)) return
        setupCategoryChips()
        renderList()
    }

    private fun initViews() {
        containerItems = findViewById(R.id.container_dest_items)
        layoutEmpty = findViewById(R.id.layout_dest_empty)
        tvCountBanner = findViewById(R.id.tv_dest_count_banner)
        etSearch = findViewById(R.id.et_dest_search)
        layoutChips = findViewById(R.id.layout_dest_category_chips)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_dest_list_back).setOnClickListener {
            finish()
        }

        findViewById<View>(R.id.btn_add_destination_top).setOnClickListener {
            startActivity(Intent(this, AdminDestinationEditActivity::class.java))
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                renderList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun setupCategoryChips() {
        layoutChips.removeAllViews()
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val allCategories = listOf("Tất cả") + adminRepository.getCategories().map { it.name }

        allCategories.forEachIndexed { index, catName ->
            val isSelected = catName.equals(selectedCategory, ignoreCase = true)

            val chip = TextView(this).apply {
                text = catName
                textSize = 12.5f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(8), dp(14), dp(8))

                if (isSelected) {
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(0xFF0A5C6B.toInt())
                        cornerRadius = dp(20).toFloat()
                    }
                } else {
                    setTextColor(0xFF547777.toInt())
                    background = GradientDrawable().apply {
                        setColor(0xFFFFFFFF.toInt())
                        cornerRadius = dp(20).toFloat()
                        setStroke(dp(1), 0xFFE2E8F0.toInt())
                    }
                }

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) marginStart = dp(8)
                }

                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedCategory = catName
                    setupCategoryChips()
                    renderList()
                }
            }
            layoutChips.addView(chip)
        }
    }

    private fun renderList() {
        containerItems.removeAllViews()

        val allItems = adminRepository.getDestinations()
        val filtered = allItems.filter { dest ->
            val matchesCategory = selectedCategory == "Tất cả" || dest.category.equals(selectedCategory, ignoreCase = true)
            val matchesSearch = searchQuery.isEmpty() ||
                    dest.name.contains(searchQuery, ignoreCase = true) ||
                    dest.city.contains(searchQuery, ignoreCase = true) ||
                    dest.category.contains(searchQuery, ignoreCase = true)
            matchesCategory && matchesSearch
        }

        tvCountBanner.text = "${filtered.size} địa điểm · thư viện TravelMate"

        if (filtered.isEmpty()) {
            layoutEmpty.visibility = View.VISIBLE
            containerItems.visibility = View.GONE
            return
        }

        layoutEmpty.visibility = View.GONE
        containerItems.visibility = View.VISIBLE

        val inflater = LayoutInflater.from(this)
        val priceFormatter = DecimalFormat("#,###")

        filtered.forEach { dest ->
            val itemView = inflater.inflate(R.layout.admin_item_destination, containerItems, false)

            val imgThumb = itemView.findViewById<ImageView>(R.id.img_dest_thumb)
            val tvName = itemView.findViewById<TextView>(R.id.tv_dest_name)
            val tvCityCategory = itemView.findViewById<TextView>(R.id.tv_dest_city_category)
            val tvRatingPrice = itemView.findViewById<TextView>(R.id.tv_dest_rating_price)
            val switchFeatured = itemView.findViewById<SwitchCompat>(R.id.switch_featured)
            val btnEdit = itemView.findViewById<View>(R.id.btn_edit_dest)
            val btnDelete = itemView.findViewById<View>(R.id.btn_delete_dest)

            if (dest.imageRes != 0) {
                imgThumb.setImageResource(dest.imageRes)
            } else {
                imgThumb.setImageResource(R.drawable.img_my_khe)
            }

            tvName.text = dest.name
            tvCityCategory.text = "${dest.city} · ${dest.category}"

            val ratingText = if (dest.rating > 0.0) "★ ${dest.rating}" else "Chưa có đánh giá"
            val priceText = if (dest.price > 0) "${priceFormatter.format(dest.price)}đ" else "Miễn phí"
            tvRatingPrice.text = "$ratingText · $priceText"

            switchFeatured.isChecked = dest.isFeaturedHome
            switchFeatured.setOnCheckedChangeListener { _, isChecked ->
                dest.isFeaturedHome = isChecked
                adminRepository.saveDestination(dest)
                Toast.makeText(
                    this,
                    if (isChecked) "Đã bật đề xuất ${dest.name} trên Trang chủ" else "Đã tắt đề xuất ${dest.name}",
                    Toast.LENGTH_SHORT
                ).show()
            }

            btnEdit.setOnClickListener {
                val intent = Intent(this, AdminDestinationEditActivity::class.java).apply {
                    putExtra("DEST_ID", dest.id)
                }
                startActivity(intent)
            }

            btnDelete.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Xác nhận xóa")
                    .setMessage("Bạn có chắc chắn muốn xóa địa điểm \"${dest.name}\"?")
                    .setPositiveButton("Xóa") { _, _ ->
                        adminRepository.deleteDestination(dest.id)
                        Toast.makeText(this, "Đã xóa ${dest.name}", Toast.LENGTH_SHORT).show()
                        renderList()
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            }

            containerItems.addView(itemView)
        }
    }
}
