package com.example.travelmate.ui.review

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.travelmate.R
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.databinding.ActivityReviewsBinding
import com.google.android.material.snackbar.Snackbar

/** Đánh giá cá nhân của một địa điểm, được lưu và chỉnh sửa trên thiết bị này. */
class ReviewsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReviewsBinding
    private lateinit var reviewRepository: ReviewRepository
    private lateinit var destinationId: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(DestinationCatalog.EXTRA_DESTINATION)
        val destination = id?.takeIf { it.isNotBlank() }?.let { DestinationRepository.from(this).getDestination(it) }
        if (destination == null) {
            Toast.makeText(this, R.string.legacy_destination_not_found, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        destinationId = destination.id
        reviewRepository = ReviewRepository.from(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        binding = ActivityReviewsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.reviewsDestination.text = destination.name

        WindowCompat.getInsetsController(window, binding.root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)

        val onReviewSaved = {
            render()
            showPublishSnackbar(destination.name)
        }
        binding.reviewsBack.setOnClickListener { finish() }
        binding.reviewsWrite.setOnClickListener {
            if (supportFragmentManager.findFragmentByTag(WRITE_REVIEW_TAG) == null) {
                WriteReviewSheet.newInstance(destinationId).apply {
                    onSaved = onReviewSaved
                }.show(supportFragmentManager, WRITE_REVIEW_TAG)
            }
        }
        (supportFragmentManager.findFragmentByTag(WRITE_REVIEW_TAG) as? WriteReviewSheet)?.onSaved = onReviewSaved
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) render()
    }

    private fun render() {
        val own = reviewRepository.ownReview(destinationId)
        val card = binding.reviewsCard
        card.root.visibility = if (own == null) View.GONE else View.VISIBLE
        binding.reviewsEmpty.visibility = if (own == null) View.VISIBLE else View.GONE
        binding.reviewsWrite.setText(if (own == null) R.string.reviews_write else R.string.reviews_edit)
        if (own == null) return

        card.reviewAvatar.text = own.initials
        card.reviewAuthor.text = own.author
        card.reviewDate.text = own.dateLabel
        card.reviewBody.text = own.text
        card.reviewOwnBadge.visibility = View.VISIBLE
        card.reviewStars.contentDescription = getString(R.string.reviews_stars_description, own.stars)
        addStars(card.reviewStars, own.stars)
    }

    private fun showPublishSnackbar(destName: String) {
        Snackbar.make(binding.root, getString(R.string.reviews_publish_success, destName), Snackbar.LENGTH_SHORT)
            .setAnchorView(binding.reviewsWrite)
            .setBackgroundTint(color(R.color.text_primary))
            .setTextColor(color(R.color.white))
            .apply {
                view.elevation = 0f
                view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.typeface =
                    ResourcesCompat.getFont(this@ReviewsActivity, R.font.inter_regular)
            }
            .show()
    }

    private fun addStars(container: LinearLayout, stars: Int) {
        container.removeAllViews()
        repeat(5) { index ->
            container.addView(ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                    if (index > 0) marginStart = dp(2)
                }
                setImageResource(if (index < stars) R.drawable.ic_review_star_filled else R.drawable.ic_star)
                imageTintList = ColorStateList.valueOf(
                    color(if (index < stars) R.color.star_amber else R.color.border)
                )
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }
    }

    private fun color(resource: Int) = ContextCompat.getColor(this, resource)

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val WRITE_REVIEW_TAG = "write_review"

        fun intent(context: Context, destinationId: String): Intent =
            Intent(context, ReviewsActivity::class.java).putExtra(DestinationCatalog.EXTRA_DESTINATION, destinationId)
    }
}
