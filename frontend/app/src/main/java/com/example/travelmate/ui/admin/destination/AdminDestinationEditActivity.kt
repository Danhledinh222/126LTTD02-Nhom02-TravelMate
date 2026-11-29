package com.example.travelmate.ui.admin.destination

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.example.travelmate.R
import com.example.travelmate.domain.model.AdminDestination
import com.example.travelmate.data.repository.AdminRepository
import java.util.UUID

class AdminDestinationEditActivity : AppCompatActivity() {

    private val adminRepository by lazy { AdminRepository.from(this) }

    private lateinit var tvFormTitle: TextView
    private lateinit var tvFormHeading: TextView
    private lateinit var btnDeleteTop: TextView
    private lateinit var imgCover: ImageView
    private lateinit var layoutSampleImages: LinearLayout

    private lateinit var etName: EditText
    private lateinit var etDesc: EditText
    private lateinit var etAddress: EditText
    private lateinit var etCity: EditText
    private lateinit var spinnerCategory: Spinner
    private lateinit var etPrice: EditText
    private lateinit var switchFeatured: SwitchCompat
    private lateinit var tvFeaturedStatus: TextView
    private lateinit var etRating: EditText
    private lateinit var etLat: EditText
    private lateinit var etLng: EditText
    private lateinit var btnSave: TextView

    private var destinationId: String? = null
    private var selectedImageRes: Int = R.drawable.img_my_khe

    private val samplePhotos = listOf(
        "Mỹ Khê" to R.drawable.img_my_khe,
        "Sơn Trà" to R.drawable.img_son_tra,
        "Bà Nà" to R.drawable.discovery_nature_ba_na,
        "Hội An" to R.drawable.img_hoi_an,
        "Mì Quảng" to R.drawable.img_mi_quang,
        "Đà Lạt" to R.drawable.img_da_lat,
        "Bảo tàng Chăm" to R.drawable.discovery_culture_cham,
        "An Bàng" to R.drawable.discovery_trend_anbang,
        "Cầu Rồng" to R.drawable.img_da_nang
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)) return
        setContentView(R.layout.admin_activity_destination_edit)
        com.example.travelmate.ui.admin.AdminNavHelper.applySystemInsets(this)

        destinationId = intent.getStringExtra("DEST_ID")

        initViews()
        setupListeners()
        setupCategoriesSpinner()
        setupSampleImages()
        loadDataIfEditing()
    }

    override fun onResume() {
        super.onResume()
        com.example.travelmate.ui.admin.AdminNavHelper.requireAdmin(this)
    }

    private fun initViews() {
        tvFormTitle = findViewById(R.id.tv_dest_form_title)
        tvFormHeading = findViewById(R.id.tv_dest_form_heading)
        btnDeleteTop = findViewById(R.id.btn_dest_delete_top)
        imgCover = findViewById(R.id.img_dest_form_cover)
        layoutSampleImages = findViewById(R.id.layout_sample_images)

        etName = findViewById(R.id.et_dest_name)
        etDesc = findViewById(R.id.et_dest_desc)
        etAddress = findViewById(R.id.et_dest_address)
        etCity = findViewById(R.id.et_dest_city)
        spinnerCategory = findViewById(R.id.spinner_dest_category)
        etPrice = findViewById(R.id.et_dest_price)
        switchFeatured = findViewById(R.id.switch_dest_featured)
        tvFeaturedStatus = findViewById(R.id.tv_featured_status)
        etRating = findViewById(R.id.et_dest_rating)
        etLat = findViewById(R.id.et_dest_lat)
        etLng = findViewById(R.id.et_dest_lng)
        btnSave = findViewById(R.id.btn_save_destination)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_dest_edit_back).setOnClickListener {
            finish()
        }

        switchFeatured.setOnCheckedChangeListener { _, isChecked ->
            tvFeaturedStatus.text = if (isChecked) "Đang bật" else "Đang tắt"
            tvFeaturedStatus.setTextColor(if (isChecked) 0xFF0D9488.toInt() else 0xFF64748B.toInt())
        }

        btnSave.setOnClickListener {
            saveDestination()
        }

        btnDeleteTop.setOnClickListener {
            destinationId?.let { id ->
                AlertDialog.Builder(this)
                    .setTitle("Xác nhận xóa")
                    .setMessage("Bạn có chắc chắn muốn xóa địa điểm này?")
                    .setPositiveButton("Xóa") { _, _ ->
                        adminRepository.deleteDestination(id)
                        Toast.makeText(this, "Đã xóa địa điểm", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            }
        }
    }

    private fun setupCategoriesSpinner() {
        val categories = adminRepository.getCategories().map { it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, categories)
        spinnerCategory.adapter = adapter
    }

    private fun setupSampleImages() {
        layoutSampleImages.removeAllViews()
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        samplePhotos.forEach { (label, resId) ->
            val isSelected = resId == selectedImageRes

            val chip = TextView(this).apply {
                text = label
                textSize = 12f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(6), dp(12), dp(6))

                if (isSelected) {
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(0xFF0D9488.toInt())
                        cornerRadius = dp(16).toFloat()
                    }
                } else {
                    setTextColor(0xFF334155.toInt())
                    background = GradientDrawable().apply {
                        setColor(0xFFF1F5F9.toInt())
                        cornerRadius = dp(16).toFloat()
                    }
                }

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }

                setOnClickListener {
                    selectedImageRes = resId
                    imgCover.setImageResource(resId)
                    setupSampleImages()
                }
            }
            layoutSampleImages.addView(chip)
        }
    }

    private fun loadDataIfEditing() {
        val id = destinationId ?: return
        val dest = adminRepository.getDestinationById(id) ?: return

        tvFormTitle.text = "Sửa địa điểm"
        tvFormHeading.text = "Cập nhật địa điểm"
        btnDeleteTop.visibility = View.VISIBLE
        btnSave.text = "Lưu thay đổi"

        etName.setText(dest.name)
        etDesc.setText(dest.description)
        etAddress.setText(dest.address)
        etCity.setText(dest.city)
        etPrice.setText(dest.price.toString())
        switchFeatured.isChecked = dest.isFeaturedHome
        tvFeaturedStatus.text = if (dest.isFeaturedHome) "Đang bật" else "Đang tắt"
        tvFeaturedStatus.setTextColor(if (dest.isFeaturedHome) 0xFF0D9488.toInt() else 0xFF64748B.toInt())
        etRating.setText(if (dest.rating > 0) dest.rating.toString() else "")
        dest.latitude?.let { etLat.setText(it.toString()) }
        dest.longitude?.let { etLng.setText(it.toString()) }

        if (dest.imageRes != 0) {
            selectedImageRes = dest.imageRes
            imgCover.setImageResource(selectedImageRes)
            setupSampleImages()
        }

        // Đặt mục được chọn trong spinner danh mục
        val categories = adminRepository.getCategories().map { it.name }
        val catIndex = categories.indexOfFirst { it.equals(dest.category, ignoreCase = true) }
        if (catIndex >= 0) {
            spinnerCategory.setSelection(catIndex)
        }
    }

    private fun saveDestination() {
        val name = etName.text.toString().trim()
        val desc = etDesc.text.toString().trim()
        val city = etCity.text.toString().trim()
        val address = etAddress.text.toString().trim()
        val category = spinnerCategory.selectedItem?.toString() ?: "Biển"
        val priceStr = etPrice.text.toString().trim()
        val price = priceStr.toLongOrNull() ?: 0L
        val ratingStr = etRating.text.toString().trim()
        val rating = ratingStr.toDoubleOrNull() ?: 0.0
        val lat = etLat.text.toString().trim().toDoubleOrNull()
        val lng = etLng.text.toString().trim().toDoubleOrNull()
        val isFeatured = switchFeatured.isChecked

        if (name.isEmpty()) {
            etName.error = "Vui lòng nhập tên địa điểm"
            etName.requestFocus()
            return
        }

        if (city.isEmpty()) {
            etCity.error = "Vui lòng nhập thành phố"
            etCity.requestFocus()
            return
        }

        if (desc.isEmpty()) {
            etDesc.error = "Vui lòng nhập mô tả"
            etDesc.requestFocus()
            return
        }

        val id = destinationId ?: "dest_${UUID.randomUUID().toString().take(8)}"
        val item = AdminDestination(
            id = id,
            name = name,
            city = city,
            category = category,
            rating = rating,
            price = price,
            isFeaturedHome = isFeatured,
            description = desc,
            address = address,
            latitude = lat,
            longitude = lng,
            imageRes = selectedImageRes
        )

        adminRepository.saveDestination(item)
        Toast.makeText(this, "✓ Đã lưu thông tin địa điểm", Toast.LENGTH_SHORT).show()
        finish()
    }
}
