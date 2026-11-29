package com.example.travelmate.ui.admin

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.ui.admin.category.AdminCategoryListActivity
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.ui.admin.destination.AdminDestinationListActivity
import com.example.travelmate.ui.admin.review.AdminReviewListActivity
import com.example.travelmate.ui.admin.AdminNavHelper
import com.example.travelmate.ui.admin.AdminTab
import com.example.travelmate.ui.admin.user.AdminUserListActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AdminDashboardActivity : AppCompatActivity() {

    private val adminRepository by lazy { AdminRepository.from(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminNavHelper.requireAdmin(this)) return
        setContentView(R.layout.admin_activity_dashboard)

        setupHeader()
        setupMetricCards()
        setupChartToggles()
        setupCategoryDistribution()
        setupQuickActions()
        AdminNavHelper.setup(this, AdminTab.DASHBOARD)
    }

    override fun onResume() {
        super.onResume()
        if (!AdminNavHelper.requireAdmin(this)) return
        updateMetricCounts()
        setupCategoryDistribution()
        updatePendingReviews()
    }

    private fun setupHeader() {
        findViewById<View>(R.id.btn_admin_back).setOnClickListener {
            finish()
        }

        val tvDate = findViewById<TextView>(R.id.tv_admin_date)
        val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        tvDate.text = dateFormat.format(Date())
    }

    private fun setupMetricCards() {
        findViewById<View>(R.id.btn_metric_destinations).setOnClickListener {
            startActivity(Intent(this, AdminDestinationListActivity::class.java))
        }

        findViewById<View>(R.id.btn_metric_users).setOnClickListener {
            startActivity(Intent(this, AdminUserListActivity::class.java))
        }

        findViewById<View>(R.id.btn_metric_categories).setOnClickListener {
            startActivity(Intent(this, AdminCategoryListActivity::class.java))
        }

        findViewById<View>(R.id.btn_metric_reviews).setOnClickListener {
            startActivity(Intent(this, AdminReviewListActivity::class.java))
        }

        updateMetricCounts()
    }

    private fun updateMetricCounts() {
        findViewById<TextView>(R.id.tv_metric_destinations_count)?.text =
            adminRepository.getDestinations().size.toString()

        findViewById<TextView>(R.id.tv_metric_users_count)?.text =
            adminRepository.getUsers().size.toString()

        findViewById<TextView>(R.id.tv_metric_categories_count)?.text =
            adminRepository.getCategories().size.toString()

        findViewById<TextView>(R.id.tv_metric_reviews_count)?.text =
            adminRepository.getReviews().size.toString()
    }

    private fun setupChartToggles() {
        val btnCumulative = findViewById<TextView>(R.id.btn_toggle_cumulative) ?: return
        val btnNew = findViewById<TextView>(R.id.btn_toggle_new) ?: return

        btnCumulative.setOnClickListener {
            btnCumulative.setBackgroundResource(R.drawable.bg_admin_badge_soft)
            btnCumulative.setTextColor(0xFF0D2F35.toInt())
            btnCumulative.typeface = android.graphics.Typeface.DEFAULT_BOLD

            btnNew.setBackgroundResource(R.drawable.bg_admin_item_card)
            btnNew.setTextColor(0xFF547777.toInt())
            btnNew.typeface = android.graphics.Typeface.DEFAULT
        }

        btnNew.setOnClickListener {
            btnNew.setBackgroundResource(R.drawable.bg_admin_badge_soft)
            btnNew.setTextColor(0xFF0D2F35.toInt())
            btnNew.typeface = android.graphics.Typeface.DEFAULT_BOLD

            btnCumulative.setBackgroundResource(R.drawable.bg_admin_item_card)
            btnCumulative.setTextColor(0xFF547777.toInt())
            btnCumulative.typeface = android.graphics.Typeface.DEFAULT
        }
    }

    private fun setupCategoryDistribution() {
        val container = findViewById<LinearLayout>(R.id.layout_category_distribution) ?: return
        container.removeAllViews()

        val distribution = adminRepository.getCategoryDistribution()
        val totalPlaces = distribution.sumOf { it.second }.coerceAtLeast(1)

        val colors = listOf(
            0xFF0A5C6B.toInt(), // Biển - Xanh mòng két đậm của thương hiệu
            0xFF10B981.toInt(), // Thiên nhiên - Xanh lá
            0xFFF59E0B.toInt(), // Ẩm thực - Cam/Hổ phách
            0xFF8B5CF6.toInt(), // Văn hóa - Tím
            0xFF547777.toInt()  // Thành phố - Xanh mòng két ánh xám
        )

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        distribution.forEachIndexed { index, (catName, count) ->
            val color = colors[index % colors.size]

            val itemLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = dp(14)
                }
            }

            // Hàng chứa nhãn và số lượng
            val labelRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            val tvName = TextView(this).apply {
                text = catName
                textSize = 13.5f
                setTextColor(0xFF0D2F35.toInt())
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvCount = TextView(this).apply {
                text = "$count địa điểm"
                textSize = 12f
                setTextColor(0xFF547777.toInt())
            }

            labelRow.addView(tvName)
            labelRow.addView(tvCount)
            itemLayout.addView(labelRow)

            // Thanh tiến trình
            val progressTrack = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(8)
                ).apply {
                    topMargin = dp(6)
                }
                background = GradientDrawable().apply {
                    setColor(0xFFF1F5F9.toInt())
                    cornerRadius = dp(4).toFloat()
                }
            }

            val progressFill = View(this).apply {
                val ratio = if (count == 0) 0.02f else (count.toFloat() / totalPlaces).coerceIn(0.05f, 1f)
                layoutParams = FrameLayout.LayoutParams(
                    (resources.displayMetrics.widthPixels * ratio * 0.70f).toInt(),
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = dp(4).toFloat()
                }
            }

            progressTrack.addView(progressFill)
            itemLayout.addView(progressTrack)

            container.addView(itemLayout)
        }
    }

    private fun updatePendingReviews() {
        val pendingCount = adminRepository.getPendingReviewCount()
        val alertCard = findViewById<View>(R.id.btn_alert_reviews)
        val tvAlertTitle = findViewById<TextView>(R.id.tv_alert_title)

        if (pendingCount > 0) {
            alertCard.visibility = View.VISIBLE
            tvAlertTitle.text = "$pendingCount đánh giá cần xem xét"
        } else {
            alertCard.visibility = View.GONE
        }
    }

    private fun setupQuickActions() {
        findViewById<View>(R.id.btn_action_destinations).setOnClickListener {
            startActivity(Intent(this, AdminDestinationListActivity::class.java))
        }

        findViewById<View>(R.id.btn_action_categories).setOnClickListener {
            startActivity(Intent(this, AdminCategoryListActivity::class.java))
        }

        findViewById<View>(R.id.btn_action_users).setOnClickListener {
            startActivity(Intent(this, AdminUserListActivity::class.java))
        }

        findViewById<View>(R.id.btn_action_reviews).setOnClickListener {
            startActivity(Intent(this, AdminReviewListActivity::class.java))
        }

        findViewById<View>(R.id.btn_alert_reviews).setOnClickListener {
            startActivity(Intent(this, AdminReviewListActivity::class.java))
        }
    }
}
