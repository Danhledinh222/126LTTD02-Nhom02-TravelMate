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
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.travelmate.R
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.databinding.ActivityReviewsBinding
import com.google.android.material.snackbar.Snackbar

/** Đánh giá cá nhân của một địa điểm, được lưu và chỉnh sửa trên thiết bị này. */
class ReviewsActivity : SignedInActivity() {

    private lateinit var binding: ActivityReviewsBinding
    private lateinit var tripRepository: TripRepository
    private lateinit var reviewRepository: ReviewRepository
    private lateinit var destinationId: String
    private var boundScopeKey: String? = null
    private var communityList: CommunityList? = null

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        tripRepository = TripRepository.from(this)
        val currentScopeKey = tripRepository.storageScopeKey
        if (intent.hasExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE) &&
            intent.getStringExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE) != currentScopeKey
        ) {
            finish()
            return
        }
        boundScopeKey = if (savedInstanceState?.containsKey(KEY_SCOPE) == true) {
            savedInstanceState.getString(KEY_SCOPE)
        } else {
            currentScopeKey
        }
        if (!canRenderScope()) return
        val id = intent.getStringExtra(DestinationDetailActivity.EXTRA_DESTINATION)
        reviewRepository = ReviewRepository.from(this)
        val catalogId = intent.getStringExtra(DestinationDetailActivity.EXTRA_CATALOG_PLACE_ID)
        val destination = if (catalogId == null) id?.let(reviewRepository::reviewPlace) else null
        val communityName = intent.getStringExtra(EXTRA_CATALOG_NAME)?.takeIf { it.isNotBlank() }
        if (destination == null && (catalogId.isNullOrBlank() || communityName == null)) {
            Toast.makeText(this, R.string.legacy_destination_not_found, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        destinationId = destination?.id ?: requireNotNull(catalogId)
        val name = destination?.name ?: requireNotNull(communityName)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        binding = ActivityReviewsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.reviewsDestination.text = name

        WindowCompat.getInsetsController(window, binding.root).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)

        if (catalogId != null) {
            binding.reviewsTitle.setText(R.string.community_title)
            binding.reviewsCard.root.visibility = View.GONE
            binding.reviewsEmpty.visibility = View.GONE
            binding.reviewsNote.setText(R.string.community_disclosure)
            binding.reviewsWrite.setText(if (tripRepository.isFirebaseSessionActive()) R.string.community_write else R.string.community_auth_required)
            binding.reviewsWrite.isEnabled = tripRepository.isFirebaseSessionActive()
            communityList = CommunityList(this, binding.reviewsCommunity, catalogId, ::canRenderScope,
                savedInstanceState?.getInt(KEY_PAGE, 1) ?: 1, savedInstanceState?.getInt(KEY_STARS) ?: 0)
        }
        val onReviewSaved = {
            if (canRenderScope()) {
                val list = communityList
                if (list == null) {
                    render()
                    showPublishSnackbar(name)
                } else {
                    list.page = 1
                    list.stars = 0
                    list.refresh()
                    Snackbar.make(binding.root, R.string.community_saved, Snackbar.LENGTH_SHORT).show()
                }
            }
        }
        binding.reviewsBack.setOnClickListener { finish() }
        binding.reviewsWrite.setOnClickListener {
            if (!canRenderScope() || supportFragmentManager.isStateSaved) return@setOnClickListener
            if (supportFragmentManager.findFragmentByTag(WRITE_REVIEW_TAG) == null) {
                val sheet = if (catalogId == null) WriteReviewSheet.newInstance(destinationId)
                    else WriteReviewSheet.communityInstance(destinationId, name)
                sheet.apply { onSaved = onReviewSaved }.show(supportFragmentManager, WRITE_REVIEW_TAG)
            }
        }
        (supportFragmentManager.findFragmentByTag(WRITE_REVIEW_TAG) as? WriteReviewSheet)?.onSaved = onReviewSaved
    }

    override fun onSignedInResume() {
        if (!canRenderScope()) return
        if (::binding.isInitialized) {
            val list = communityList
            if (list == null) render() else list.refresh()
        }
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_SCOPE, boundScopeKey)
        communityList?.let {
            outState.putInt(KEY_PAGE, it.page)
            outState.putInt(KEY_STARS, it.stars)
        }
    }

    private fun canRenderScope(): Boolean {
        if (isFinishing || isDestroyed) return false
        val current = TripRepository.from(this)
        if (tripRepository.isScopeCurrent() && current.isScopeCurrent() && boundScopeKey == current.storageScopeKey) {
            return true
        }
        finish()
        return false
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
        private const val KEY_SCOPE = "reviews_storage_scope"
        private const val KEY_PAGE = "community_page"
        private const val KEY_STARS = "community_stars"
        private const val EXTRA_CATALOG_NAME = "community_catalog_name"

        internal fun communityIntent(context: Context, id: String, name: String): Intent =
            Intent(context, ReviewsActivity::class.java)
                .putExtra(DestinationDetailActivity.EXTRA_CATALOG_PLACE_ID, id)
                .putExtra(EXTRA_CATALOG_NAME, name)
                .putExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE, TripRepository.from(context).storageScopeKey)

        fun intent(context: Context, destinationId: String): Intent =
            Intent(context, ReviewsActivity::class.java)
                .putExtra(DestinationDetailActivity.EXTRA_DESTINATION, destinationId)
                .putExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE, TripRepository.from(context).storageScopeKey)
    }
}
