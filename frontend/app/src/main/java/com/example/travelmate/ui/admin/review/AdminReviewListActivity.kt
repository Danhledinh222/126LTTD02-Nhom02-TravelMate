package com.example.travelmate.ui.admin.review

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.ui.admin.AdminNavHelper
import com.example.travelmate.ui.admin.AdminTab

class AdminReviewListActivity : AppCompatActivity() {

    private val adminRepository by lazy { AdminRepository.from(this) }

    private lateinit var containerItems: LinearLayout
    private lateinit var layoutChips: LinearLayout
    private lateinit var tvCountBanner: TextView

    private var selectedFilter: String = "Tất cả"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminNavHelper.requireAdmin(this)) return
        setContentView(R.layout.admin_activity_review_list)

        initViews()
        setupListeners()
        setupFilterChips()
        renderList()
        AdminNavHelper.setup(this, AdminTab.REVIEWS)
    }

    override fun onResume() {
        super.onResume()
        if (!AdminNavHelper.requireAdmin(this)) return
        renderList()
    }

    private fun initViews() {
        containerItems = findViewById(R.id.container_review_items)
        layoutChips = findViewById(R.id.layout_review_filter_chips)
        tvCountBanner = findViewById(R.id.tv_review_count_banner)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_review_list_back).setOnClickListener {
            finish()
        }
    }

    private fun setupFilterChips() {
        layoutChips.removeAllViews()
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        listOf("Tất cả", "Bị báo cáo", "Hợp lệ", "Đã ẩn").forEachIndexed { index, filterName ->
            val isSelected = filterName == selectedFilter
            val chip = TextView(this).apply {
                text = filterName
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
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    if (index > 0) marginStart = dp(8)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedFilter = filterName
                    setupFilterChips()
                    renderList()
                }
            }
            layoutChips.addView(chip)
        }
    }

    private fun renderList() {
        containerItems.removeAllViews()
        val allReviews = adminRepository.getReviews()
        val filtered = allReviews.filter { review ->
            selectedFilter == "Tất cả" || review.status == selectedFilter
        }

        val pendingCount = adminRepository.getPendingReviewCount()
        tvCountBanner.text = "${filtered.size} đánh giá · $pendingCount cần kiểm tra"

        if (filtered.isEmpty()) {
            val emptyState = TextView(this).apply {
                text = "Chưa có đánh giá trong trạng thái này."
                textSize = 14f
                setTextColor(0xFF94A3B8.toInt())
                setPadding(0, 48, 0, 0)
                gravity = android.view.Gravity.CENTER
            }
            containerItems.addView(emptyState)
            return
        }

        val inflater = LayoutInflater.from(this)
        filtered.forEach { review ->
            val itemView = inflater.inflate(R.layout.admin_item_review, containerItems, false)
            val tvAvatar = itemView.findViewById<TextView>(R.id.tv_review_avatar)
            val tvAuthor = itemView.findViewById<TextView>(R.id.tv_review_author)
            val tvDate = itemView.findViewById<TextView>(R.id.tv_review_date)
            val tvStatus = itemView.findViewById<TextView>(R.id.tv_review_status)
            val tvDestination = itemView.findViewById<TextView>(R.id.tv_review_destination)
            val tvRating = itemView.findViewById<TextView>(R.id.tv_review_rating)
            val tvContent = itemView.findViewById<TextView>(R.id.tv_review_content)
            val tvReportReason = itemView.findViewById<TextView>(R.id.tv_review_report_reason)
            val btnValid = itemView.findViewById<View>(R.id.btn_review_valid)
            val btnHide = itemView.findViewById<View>(R.id.btn_review_hide)
            val btnDelete = itemView.findViewById<View>(R.id.btn_review_delete)

            tvAvatar.text = review.authorName.split(" ").takeLast(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
            tvAuthor.text = review.authorName
            tvDate.text = review.date
            tvStatus.text = review.status
            tvDestination.text = review.destinationName
            tvRating.text = "★".repeat(review.rating.coerceIn(0, 5)) + "☆".repeat((5 - review.rating).coerceAtLeast(0))
            tvContent.text = review.content

            val density = resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            tvStatus.setPadding(dp(10), dp(4), dp(10), dp(4))

            when (review.status) {
                "Bị báo cáo" -> {
                    tvStatus.setTextColor(0xFFDC2626.toInt())
                    tvStatus.background = GradientDrawable().apply {
                        setColor(0xFFFEE2E2.toInt())
                        cornerRadius = dp(8).toFloat()
                    }
                    tvReportReason.visibility = View.VISIBLE
                    tvReportReason.text = review.reportReason ?: "Đã nhận báo cáo từ cộng đồng"
                    btnValid.visibility = View.VISIBLE
                    btnHide.visibility = View.VISIBLE
                }
                "Đã ẩn" -> {
                    tvStatus.setTextColor(0xFF547777.toInt())
                    tvStatus.background = GradientDrawable().apply {
                        setColor(0xFFF1F5F9.toInt())
                        cornerRadius = dp(8).toFloat()
                    }
                    tvReportReason.visibility = View.GONE
                    btnValid.visibility = View.VISIBLE
                    btnHide.visibility = View.GONE
                }
                else -> {
                    tvStatus.setTextColor(0xFF0A5C6B.toInt())
                    tvStatus.background = GradientDrawable().apply {
                        setColor(0xFFDEF2EF.toInt())
                        cornerRadius = dp(8).toFloat()
                    }
                    tvReportReason.visibility = View.GONE
                    btnValid.visibility = View.GONE
                    btnHide.visibility = View.VISIBLE
                }
            }

            btnValid.setOnClickListener {
                adminRepository.markReviewValid(review.id)
                Toast.makeText(this, "Đã giữ lại đánh giá", Toast.LENGTH_SHORT).show()
                renderList()
            }

            btnHide.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Ẩn đánh giá")
                    .setMessage("Ẩn đánh giá của ${review.authorName} về ${review.destinationName}?")
                    .setPositiveButton("Ẩn") { _, _ ->
                        adminRepository.hideReview(review.id)
                        Toast.makeText(this, "Đã ẩn đánh giá", Toast.LENGTH_SHORT).show()
                        renderList()
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            }

            btnDelete.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Xóa đánh giá")
                    .setMessage("Bạn có chắc chắn muốn xóa đánh giá này? Hành động không thể hoàn tác trong phiên demo.")
                    .setPositiveButton("Xóa") { _, _ ->
                        adminRepository.deleteReview(review.id)
                        Toast.makeText(this, "Đã xóa đánh giá", Toast.LENGTH_SHORT).show()
                        renderList()
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            }

            containerItems.addView(itemView)
        }
    }
}
