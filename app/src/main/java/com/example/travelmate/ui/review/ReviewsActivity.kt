package com.example.travelmate.ui.review

import com.example.travelmate.R
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.travelmate.databinding.ActivityReviewsBinding
import com.example.travelmate.databinding.ItemDestinationReviewBinding
import com.google.android.material.snackbar.Snackbar
import kotlin.math.roundToInt

/** Các đánh giá cộng đồng cho một địa điểm, cùng đánh giá có thể chỉnh sửa được lưu trên thiết bị này. */
class ReviewsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReviewsBinding
    private lateinit var destinationRepository: DestinationRepository
    private lateinit var reviewRepository: ReviewRepository
    private lateinit var destinationId: String
    private lateinit var filters: List<Pair<TextView, Int>>
    private var selectedRating = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        binding = ActivityReviewsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        destinationId = intent.getStringExtra(DestinationCatalog.EXTRA_DESTINATION) ?: "da_nang"
        destinationRepository = DestinationRepository.from(this)
        reviewRepository = ReviewRepository.from(this)
        selectedRating = (savedInstanceState?.getInt(KEY_FILTER) ?: 0).coerceIn(0, 5)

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

        filters = listOf(
            binding.reviewsFilterAll to 0,
            binding.reviewsFilterFive to 5,
            binding.reviewsFilterFour to 4,
            binding.reviewsFilterThree to 3,
            binding.reviewsFilterTwo to 2,
            binding.reviewsFilterOne to 1
        )
        filters.forEach { (chip, rating) ->
            chip.contentDescription = if (rating == 0) {
                getString(R.string.reviews_filter_all_description)
            } else {
                getString(R.string.reviews_filter_description, rating)
            }
            chip.setOnClickListener {
                selectedRating = rating
                render()
                binding.reviewsScroll.smoothScrollTo(0, 0)
            }
        }
        binding.reviewsBack.setOnClickListener { finish() }
        binding.reviewsWrite.setOnClickListener {
            if (supportFragmentManager.findFragmentByTag(WRITE_REVIEW_TAG) == null) {
                WriteReviewSheet.newInstance(destinationId).apply {
                    onSaved = {
                        render()
                        showPublishSnackbar()
                    }
                }.show(supportFragmentManager, WRITE_REVIEW_TAG)
            }
        }
        // FragmentManager có thể khôi phục bảng chọn sau khi xoay màn hình; gắn lại callback không được lưu của nó.
        (supportFragmentManager.findFragmentByTag(WRITE_REVIEW_TAG) as? WriteReviewSheet)
            ?.onSaved = {
                render()
                showPublishSnackbar()
            }
        val spec = requireNotNull(destinationRepository.getDestination(destinationId))
        binding.reviewsDestination.text = spec.name
        binding.reviewsReferenceScore.text = spec.rating
        binding.reviewsReferenceCount.text = getString(R.string.reviews_reference_count_format, spec.reviewCount)
        val scoreFloat = spec.rating.toFloatOrNull() ?: 0f
        binding.reviewsSummaryStars.contentDescription = getString(R.string.reviews_summary_stars_description_format, spec.rating)
        addStars(binding.reviewsSummaryStars, scoreFloat.roundToInt().coerceIn(0, 5))
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::reviewRepository.isInitialized) render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_FILTER, selectedRating)
        super.onSaveInstanceState(outState)
    }

    private fun render() {
        val hasOwnReview = reviewRepository.ownReview(destinationId) != null
        binding.reviewsLocalCount.visibility = if (hasOwnReview) View.VISIBLE else View.GONE
        binding.reviewsWrite.setText(
            if (hasOwnReview) R.string.reviews_edit else R.string.reviews_write
        )
        filters.forEach { (chip, rating) ->
            val selected = selectedRating == rating
            chip.isSelected = selected
            val background = chip.background.mutate() as GradientDrawable
            background.setColor(color(if (selected) R.color.pale_teal else R.color.white))
            background.setStroke(dp(1), color(if (selected) R.color.primary else R.color.border))
            chip.setTextColor(color(if (selected) R.color.primary else R.color.text_secondary))
        }

        // Sắp xếp ổn định chỉ ghim đánh giá cục bộ; giữ nguyên thứ tự mẫu mới nhất trước của kho dữ liệu.
        val reviews = reviewRepository.reviews(destinationId)
            .filter { selectedRating == 0 || it.stars == selectedRating }
            .sortedByDescending { it.own }
        binding.reviewsOwnFirst.visibility = if (reviews.any { it.own }) View.VISIBLE else View.GONE
        binding.reviewsList.removeAllViews()
        reviews.forEach { review ->
            val card = ItemDestinationReviewBinding.inflate(layoutInflater, binding.reviewsList, false)
            card.reviewAvatar.text = review.initials
            card.reviewAuthor.text = review.author
            card.reviewDate.text = review.dateLabel
            card.reviewBody.text = review.text
            card.reviewOwnBadge.visibility = if (review.own) View.VISIBLE else View.GONE
            card.reviewStars.contentDescription = getString(R.string.reviews_stars_description, review.stars)
            addStars(card.reviewStars, review.stars)
            binding.reviewsList.addView(card.root)
        }
        binding.reviewsEmpty.visibility = if (reviews.isEmpty()) View.VISIBLE else View.GONE
        binding.reviewsEmptyBody.text = getString(
            R.string.reviews_empty_body, selectedRating, requireNotNull(destinationRepository.getDestination(destinationId)).name
        )
    }

    private fun showPublishSnackbar() {
        val destName = requireNotNull(destinationRepository.getDestination(destinationId)).name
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
        private const val KEY_FILTER = "reviews_selected_rating"
        private const val WRITE_REVIEW_TAG = "write_review"

        fun intent(context: Context, destinationId: String): Intent {
            return Intent(context, ReviewsActivity::class.java).apply {
                putExtra(DestinationCatalog.EXTRA_DESTINATION, destinationId)
            }
        }
    }
}
