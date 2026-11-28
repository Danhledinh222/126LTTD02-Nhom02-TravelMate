package com.example.travelmate.ui.destination
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.data.repository.DestinationRepository

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.viewModels
import com.example.travelmate.R
import com.example.travelmate.ui.common.AppChoiceSheet
import com.example.travelmate.ui.common.BaseFragment
import com.example.travelmate.databinding.ActivityDestinationDetailBinding
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.ui.destination.PlaceTripActions
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.ui.review.ReviewsActivity
import com.example.travelmate.ui.review.WriteReviewSheet
import com.example.travelmate.data.local.seed.TripCatalog
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.ui.trip.ManualTripActivity
import com.example.travelmate.core.util.TripDates
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.text.NumberFormat
import java.util.Locale

/** Quản lý bố cục chi tiết, tương tác và trạng thái hộp thoại; activity chỉ chứa fragment này. */
class DestinationDetailFragment : BaseFragment<ActivityDestinationDetailBinding>(ActivityDestinationDetailBinding::inflate) {
    private val model: DestinationDetailViewModel by viewModels()
    private val spec: DestinationSpec get() = requireNotNull(model.spec)
    private val hostIntent: Intent get() = requireActivity().intent
    private val editorMode: Boolean get() = hostIntent.getBooleanExtra(DestinationDetailActivity.EXTRA_EDITOR, false)
    private var crossRegionDialog: androidx.appcompat.app.AlertDialog? = null
    private var loadingTripPicker = false
    private val relatedDetail = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (editorMode && result.resultCode == Activity.RESULT_OK) {
            requireActivity().setResult(Activity.RESULT_OK, result.data)
            requireActivity().finish()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val destId = savedInstanceState?.getString(DestinationCatalog.EXTRA_DESTINATION)
            ?: hostIntent.getStringExtra(DestinationCatalog.EXTRA_DESTINATION)
        if (model.load(destId ?: DestinationCatalog.ID_DA_NANG) == null) {
            android.widget.Toast.makeText(requireContext(), "Không tìm thấy thông tin địa điểm", android.widget.Toast.LENGTH_SHORT).show()
            requireActivity().finish()
            return
        }
        WindowCompat.getInsetsController(requireActivity().window, binding.root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            show(WindowInsetsCompat.Type.statusBars())
        }
        bindDestination()
        configureInsets()
        updateFavoriteUi()
        updateVisitedUi()
        updateAddUi()
        configureInteractions()
        if (savedInstanceState != null) {
            model.tripChoiceStep = savedInstanceState.getString(KEY_CHOICE_STEP)
            model.pendingTripId = savedInstanceState.getString(KEY_PENDING_TRIP_ID)
            when (model.tripChoiceStep) {
                STEP_CHOOSE_TRIP -> showAddToTripDialog(pickAnotherTrip = true)
                STEP_CHOOSE_DAY -> model.pendingTripId?.let { id ->
                    val trip = model.findTrip(id)
                    if (trip != null) chooseDay(trip) else model.tripChoiceStep = null
                }
                STEP_CONFIRM_CROSS -> model.pendingTripId?.let { id ->
                    val trip = model.findTrip(id)
                    if (trip != null) confirmCrossRegion(trip) else model.tripChoiceStep = null
                }
            }
        }
        (parentFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet)
            ?.onSaved = { if (isBindingAvailable) updateReviewUi() }
    }

    override fun onResume() {
        super.onResume()
        if (model.spec == null || !isBindingAvailable) return
        model.refresh()
        updateFavoriteUi()
        updateVisitedUi()
        updateReviewUi()
        updateAddUi()
        if (model.isFirebaseSession && !editorMode) {
            val contextTripId = hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_CONTEXT_TRIP)
            if (contextTripId != null) {
                model.loadTripDetailAsync(contextTripId) {
                    if (isBindingAvailable) updateAddUi()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        model.spec?.let { outState.putString(DestinationCatalog.EXTRA_DESTINATION, it.id) }
        outState.putString(KEY_CHOICE_STEP, model.tripChoiceStep)
        outState.putString(KEY_PENDING_TRIP_ID, model.pendingTripId)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        crossRegionDialog?.dismiss()
        crossRegionDialog = null
        (parentFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet)?.onSaved = null
        super.onDestroyView()
    }

    private fun <T : View> findViewById(id: Int): T = binding.root.findViewById(id)

    private fun bindDestination() {
        requireActivity().title = spec.name
        findViewById<com.example.travelmate.ui.weather.WeatherPanelView>(R.id.detail_weather)
            .configure(com.example.travelmate.data.local.seed.WeatherLocations.forSpec(spec))
        binding.detailHeroImage.setImageResource(spec.image)
        binding.detailHeroImage.contentDescription = spec.name
        setText(R.id.detail_region, spec.regionBadge)
        setText(R.id.detail_title, spec.name)
        setText(R.id.detail_highlights, spec.highlights)
        setText(R.id.detail_hero_rating, "★ ${spec.heroRating}")
        setText(R.id.detail_hero_match, spec.match)
        setText(R.id.detail_description, spec.description)
        setText(R.id.detail_time, spec.time)
        setText(R.id.detail_duration, spec.duration)
        setText(R.id.detail_cost, spec.budget)
        setText(R.id.detail_budget, spec.budget)
        setText(R.id.detail_location_area, spec.locationArea)
        setText(R.id.detail_location_title, spec.locationTitle)
        setText(R.id.detail_location_subtitle, spec.locationSubtitle)
        setText(R.id.detail_map_area, spec.mapArea)
        setText(R.id.detail_map_feature, spec.mapFeature)
        findViewById<View>(R.id.detail_map).contentDescription =
            getString(R.string.detail_map_destination, spec.locationTitle)
        findViewById<ImageView>(R.id.detail_map_image).setImageDrawable(null)
        findViewById<View>(R.id.detail_map_labels).visibility = View.GONE
        findViewById<InlineGoogleMapView>(R.id.detail_google_map).showSinglePlace(spec)
        setText(R.id.detail_review_rating, spec.rating)
        val starCount = kotlin.math.round(spec.rating.toDoubleOrNull() ?: 0.0).toInt().coerceIn(0, 5)
        findViewById<TextView>(R.id.detail_summary_stars).apply {
            text = "★".repeat(starCount) + "☆".repeat(5 - starCount)
            contentDescription = getString(R.string.reviews_stars_description, starCount)
        }
        val hasSuggestions = spec.suggestions.isNotEmpty()
        findViewById<View>(R.id.detail_suggestions_header).visibility = if (hasSuggestions) View.VISIBLE else View.GONE
        findViewById<View>(R.id.detail_suggestions_row).visibility = if (hasSuggestions) View.VISIBLE else View.GONE
        val cards = listOf(R.id.detail_card_beach, R.id.detail_card_nature, R.id.detail_card_food)
        val images = listOf(R.id.detail_suggestion_image, R.id.detail_suggestion_image_nature, R.id.detail_suggestion_image_food)
        val titles = listOf(R.id.detail_suggestion_title, R.id.detail_suggestion_title_nature, R.id.detail_suggestion_title_food)
        val subtitles = listOf(R.id.detail_suggestion_subtitle, R.id.detail_suggestion_subtitle_nature, R.id.detail_suggestion_subtitle_food)
        setText(R.id.detail_suggestions_count, getString(R.string.detail_suggestions_total, spec.suggestions.take(3).size))
        cards.forEachIndexed { index, id ->
            val card = findViewById<View>(id)
            val suggestion = spec.suggestions.getOrNull(index)
            card.visibility = if (suggestion == null) View.GONE else View.VISIBLE
            if (suggestion != null) {
                findViewById<ImageView>(images[index]).setImageResource(suggestion.image)
                setText(titles[index], suggestion.title)
                setText(subtitles[index], suggestion.subtitle)
                card.setOnClickListener {
                    val target = suggestion.destinationId
                    if (target != null && (DestinationCatalog.supports(target) || DestinationRepository.from(requireContext()).getDestination(target) != null)) {
                        val nextIntent = if (editorMode) DestinationDetailActivity.editorIntent(requireContext(), target, hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_AREA).orEmpty(), hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_AREA_ID))
                            else DestinationDetailActivity.intent(requireContext(), target)
                        if (editorMode) relatedDetail.launch(nextIntent) else startActivity(nextIntent)
                    } else {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle(suggestion.title)
                            .setMessage(suggestion.description.ifBlank { suggestion.subtitle })
                            .setPositiveButton(R.string.detail_dialog_close, null)
                            .show()
                    }
                }
            }
        }
        listOf(R.id.detail_review_one, R.id.detail_review_two).forEachIndexed { index, id ->
            val container = findViewById<LinearLayout>(id)
            val review = spec.reviews.getOrNull(index)
            container.visibility = if (review == null) View.GONE else View.VISIBLE
            container.removeAllViews()
            container.setPadding(0, 0, 0, 0)
            container.background = null
            if (review != null) addReviewPreview(container, review, false)
        }
    }

    private fun setText(id: Int, text: String) {
        findViewById<TextView>(id).text = text
    }

    private fun configureInsets() {
        val bottomActionBar = findViewById<View>(R.id.detail_bottom_action_bar)
        val baseHeroHeight = (290 * resources.displayMetrics.density).toInt()
        val topControls = findViewById<View>(R.id.detail_top_controls)
        val heroView = findViewById<View>(R.id.detail_hero)
        val heroInfo = findViewById<View>(R.id.detail_hero_info)
        var statusBarHeight = 0
        fun updateHeroHeight() {
            val required = heroInfo.measuredHeight + topControls.measuredHeight
            val height = maxOf(baseHeroHeight + statusBarHeight, required)
            if (heroView.layoutParams.height != height) heroView.updateLayoutParams { this.height = height }
        }
        heroInfo.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateHeroHeight() }
        topControls.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateHeroHeight() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(navBars.left, 0, navBars.right, if (keyboardVisible) ime.bottom else 0)
            statusBarHeight = statusBars.top
            topControls.setPadding(topControls.paddingLeft,
                statusBars.top + (10 * resources.displayMetrics.density).toInt(),
                topControls.paddingRight, (10 * resources.displayMetrics.density).toInt())
            updateHeroHeight()
            bottomActionBar.setPadding(bottomActionBar.paddingLeft, bottomActionBar.paddingTop,
                bottomActionBar.paddingRight, (20 * resources.displayMetrics.density).toInt() + navBars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
        val toolbarColor = ContextCompat.getColor(requireContext(), R.color.background)
        fun updateToolbar() {
            val fadeEnd = (heroView.height - topControls.height).coerceAtLeast(1)
            val fadeStart = (fadeEnd - 64 * resources.displayMetrics.density).coerceAtLeast(0f)
            val progress = ((binding.detailScroll.scrollY - fadeStart) /
                (fadeEnd - fadeStart).coerceAtLeast(1f)).coerceIn(0f, 1f)
            topControls.setBackgroundColor(((progress * 255).toInt() shl 24) or (toolbarColor and 0x00FFFFFF))
            WindowCompat.getInsetsController(requireActivity().window, binding.root).isAppearanceLightStatusBars = progress >= 0.5f
        }
        binding.detailScroll.setOnScrollChangeListener(
            androidx.core.widget.NestedScrollView.OnScrollChangeListener { _, _, _, _, _ -> updateToolbar() })
        topControls.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateToolbar() }
        binding.detailScroll.post { if (isBindingAvailable) updateToolbar() }
    }

    private fun configureInteractions() {
        binding.detailBack.setOnClickListener { requireActivity().finish() }
        binding.detailFavorite.setOnClickListener {
            val favorite = model.toggleFavorite()
            updateFavoriteUi()
            showMessage(getString(if (favorite) R.string.detail_saved_destination else R.string.detail_removed_destination, spec.name))
        }
        findViewById<View>(R.id.detail_visited).setOnClickListener {
            val visited = model.toggleVisited()
            updateVisitedUi()
            showMessage(getString(if (visited) R.string.detail_visited_marked else R.string.detail_visited_unmarked))
        }
        binding.detailAdd.setOnClickListener { showAddToTripDialog() }
        findViewById<View>(R.id.detail_all_reviews).setOnClickListener {
            startActivity(ReviewsActivity.intent(requireContext(), spec.id))
        }
        findViewById<View>(R.id.detail_write_review).setOnClickListener {
            if (parentFragmentManager.findFragmentByTag("write_review") == null) {
                WriteReviewSheet.newInstance(spec.id).apply {
                    onSaved = { if (isBindingAvailable) updateReviewUi() }
                }.show(parentFragmentManager, "write_review")
            }
        }
        val openMapAction = View.OnClickListener { openMap() }
        findViewById<View>(R.id.detail_map).setOnClickListener(openMapAction)
        findViewById<View>(R.id.detail_location).setOnClickListener(openMapAction)
    }

    private fun updateFavoriteUi() {
        binding.detailFavoriteIcon.setImageResource(
            if (model.isFavorite) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        binding.detailFavorite.isSelected = model.isFavorite
        binding.detailFavorite.contentDescription = getString(
            if (model.isFavorite) R.string.detail_unfavorite_destination else R.string.detail_favorite_destination, spec.name)
    }

    private fun updateVisitedUi() {
        findViewById<TextView>(R.id.detail_visited).apply {
            isSelected = model.isVisited
            text = getString(if (model.isVisited) R.string.detail_visited_label_selected else R.string.detail_visited_label)
            setTextColor(ContextCompat.getColor(context, if (model.isVisited) R.color.primary else R.color.text_primary))
        }
    }

    private fun showAddToTripDialog(pickAnotherTrip: Boolean = false) {
        if (editorMode) {
            if (hostIntent.getBooleanExtra(DestinationDetailActivity.EXTRA_ALREADY_SELECTED, false)) {
                showMessage("Địa điểm đã có trong lịch trình hiện tại")
                return
            }
            requireActivity().setResult(Activity.RESULT_OK, Intent().putExtra(DestinationDetailActivity.EXTRA_SELECTED_PLACE, spec.id))
            requireActivity().finish()
            return
        }
        if (loadingTripPicker || model.isMutatingTrip) {
            showMessage("Đang cập nhật lịch trình, vui lòng đợi.")
            return
        }
        val contextTripId = hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_CONTEXT_TRIP)
        if (contextTripId != null && !pickAnotherTrip) {
            if (model.isFirebaseSession) {
                loadingTripPicker = true
                model.loadTripDetailAsync(contextTripId) { result ->
                    loadingTripPicker = false
                    if (!isBindingAvailable) return@loadTripDetailAsync
                    when (result) {
                        is TripRepository.RemoteOpResult.Success -> {
                            updateAddUi()
                            selectTrip(result.data.trip)
                        }
                        is TripRepository.RemoteOpResult.Error -> {
                            val cached = model.findTrip(contextTripId)
                            if (cached != null && !result.isNotFound) {
                                selectTrip(cached)
                            } else {
                                showMessage(result.message)
                            }
                        }
                    }
                }
                return
            }
            val trip = model.findContextTrip(contextTripId)
            if (trip == null) {
                showMessage("Chuyến đi mẫu hoặc đã xóa không thể chỉnh sửa. Hãy tạo bản sao từ màn chuyến đi.")
            } else if (model.findTrip(contextTripId) == null) {
                if (model.tripContainsSpec(trip)) {
                    showMessage("${spec.name} đã có trong ${trip.name}")
                } else {
                    showMessage("Chuyến đi mẫu không thể chỉnh sửa trực tiếp. Hãy tạo bản sao từ màn chuyến đi.")
                }
            } else {
                selectTrip(trip)
            }
            return
        }
        if (model.isFirebaseSession) {
            loadingTripPicker = true
            model.refreshTripsAsync { result ->
                loadingTripPicker = false
                if (!isBindingAvailable) return@refreshTripsAsync
                if (result is TripRepository.RemoteOpResult.Error) {
                    val cached = model.availableTrips()
                    if (cached.isEmpty()) {
                        showMessage(result.message)
                        return@refreshTripsAsync
                    }
                    showMessage(result.message)
                }
                presentTripChooser()
            }
            return
        }
        presentTripChooser()
    }

    private fun presentTripChooser() {
        val generation = model.beginTripChoice(STEP_CHOOSE_TRIP)
        val trips = model.availableTrips()
        val placeArea = spec.areaId?.takeIf { it.isNotBlank() }
        val sameRegion = trips.filter { placeArea != null && it.destinationId == placeArea }
        val otherRegion = trips.filter { placeArea == null || it.destinationId != placeArea }

        fun tripChoice(trip: ManualTrip, sectionHeader: String? = null): AppChoiceSheet.Choice {
            val daysCount = TripDates.days(trip.startDate, trip.endDate)
            val alreadyContains = model.tripContainsSpec(trip)
            val destName = TripCatalog.destination(trip.destinationId)?.name ?: trip.destinationName
            return AppChoiceSheet.Choice(
                title = trip.name,
                subtitle = "Khởi hành: ${TripDates.label(trip.startDate)} · $daysCount ngày · $destName",
                icon = R.drawable.ic_trip,
                badge = if (alreadyContains) "Đã có" else null,
                sectionHeader = sectionHeader
            ) { selectTrip(trip) }
        }
        val choices = mutableListOf<AppChoiceSheet.Choice>()
        sameRegion.forEachIndexed { i, trip -> choices.add(tripChoice(trip, if (i == 0) "CÙNG KHU VỰC" else null)) }
        otherRegion.forEachIndexed { i, trip -> choices.add(tripChoice(trip, if (i == 0) "KHÁC KHU VỰC" else null)) }
        val createNewChoice = AppChoiceSheet.Choice(
            title = "Tạo chuyến đi mới", subtitle = "Lên lịch trình riêng và thêm địa điểm này",
            icon = R.drawable.ic_plus
        ) { startActivity(ManualTripActivity.intentForPlace(requireContext(), spec.id, spec.areaId)) }
        AppChoiceSheet.show(
            activity = requireActivity() as AppCompatActivity,
            title = getString(R.string.detail_add_trip_title),
            subtitle = "Chọn chuyến đi bạn muốn thêm ${spec.name}",
            items = choices,
            primaryAction = createNewChoice,
            emptyMessage = "Chưa có chuyến đi sắp tới nào",
            onDismiss = { model.clearTripChoice(generation) }
        )
    }

    private fun selectTrip(trip: ManualTrip) {
        val areaId = spec.areaId?.takeIf { it.isNotBlank() }
        if (areaId != null && trip.destinationId != areaId && !model.tripContainsSpec(trip)) {
            confirmCrossRegion(trip)
        } else chooseDay(trip)
    }

    private fun chooseDay(trip: ManualTrip) {
        if (model.tripContainsSpec(trip)) {
            showMessage("${spec.name} đã có trong ${trip.name}")
            return
        }
        val generation = model.beginTripChoice(STEP_CHOOSE_DAY, trip.id)
        val days = TripDates.days(trip.startDate, trip.endDate)
        val dayChoices = (0 until days).map { day ->
            val dayDate = TripDates.label(TripDates.plus(trip.startDate, day))
            val currentDayStops = trip.stops.count { it.day == day }
            AppChoiceSheet.Choice(
                title = "Ngày ${day + 1}", subtitle = "$dayDate · Hiện có $currentDayStops điểm đến",
                icon = R.drawable.ic_calendar
            ) {
                if (model.isMutatingTrip) {
                    showMessage("Đang thêm địa điểm vào lịch trình...")
                    return@Choice
                }
                val targetName = spec.name
                model.addSpecToTripAsync(trip.id, day) { outcome ->
                    if (!isBindingAvailable) return@addSpecToTripAsync
                    showMessage(when (outcome.result) {
                        PlaceTripActions.Result.ADDED -> "Đã thêm $targetName vào ${trip.name}, ngày ${day + 1}"
                        PlaceTripActions.Result.DUPLICATE -> "Địa điểm đã có trong chuyến đi"
                        PlaceTripActions.Result.PAST -> "Không thể thêm địa điểm vào chuyến đi đã kết thúc"
                        PlaceTripActions.Result.MISSING -> outcome.message ?: "Chuyến đi không còn tồn tại"
                        PlaceTripActions.Result.INVALID -> outcome.message ?: "Chưa thể lưu thay đổi. Vui lòng thử lại."
                    })
                    updateAddUi()
                }
            }
        }
        AppChoiceSheet.show(
            activity = requireActivity() as AppCompatActivity,
            title = "Thêm vào ${trip.name}",
            subtitle = "Chọn ngày tham quan cho ${spec.name}",
            items = dayChoices,
            onDismiss = { model.clearTripChoice(generation) }
        )
    }

    private fun confirmCrossRegion(trip: ManualTrip) {
        val generation = model.beginTripChoice(STEP_CONFIRM_CROSS, trip.id)
        val placeAreaName = spec.areaId?.let { TripCatalog.destination(it)?.name }
            ?: spec.locationArea.split("·").first().trim()
        val tripAreaName = TripCatalog.destination(trip.destinationId)?.name ?: trip.destinationName
        crossRegionDialog?.dismiss()
        crossRegionDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Địa điểm khác khu vực")
            .setMessage("Địa điểm này thuộc $placeAreaName, còn chuyến đi của bạn ở $tripAreaName. Bạn vẫn muốn thêm?")
            .setNegativeButton("Chọn chuyến khác") { _, _ -> showAddToTripDialog(pickAnotherTrip = true) }
            .setPositiveButton("Vẫn thêm") { _, _ -> chooseDay(trip) }
            .setOnDismissListener { model.clearTripChoice(generation) }
            .show()
    }

    private fun updateAddUi() {
        val selected = editorMode && hostIntent.getBooleanExtra(DestinationDetailActivity.EXTRA_ALREADY_SELECTED, false)
        val trip = hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_CONTEXT_TRIP)?.let(model::findContextTrip)
        val exists = selected || (trip != null && model.tripContainsSpec(trip))
        findViewById<TextView>(R.id.detail_add_label).text = when {
            exists -> "Đã có trong lịch trình"
            editorMode -> "Thêm vào lịch trình"
            else -> getString(R.string.detail_add_trip)
        }
    }

    private fun updateReviewUi() {
        val own = model.ownReview()
        findViewById<TextView>(R.id.detail_write_review).setText(
            if (own != null) R.string.review_edit_title else R.string.wr_title)
        setText(R.id.detail_review_count, getString(
            R.string.detail_reviews_total,
            NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(spec.reviewCount)))
        val ownContainer = findViewById<LinearLayout>(R.id.detail_own_review)
        ownContainer.removeAllViews()
        ownContainer.visibility = if (own == null) View.GONE else View.VISIBLE
        if (own != null) addReviewPreview(ownContainer, own, true)
    }

    private fun addReviewPreview(container: LinearLayout, review: DestinationReview, own: Boolean) {
        val card = layoutInflater.inflate(R.layout.detail_review_preview, container, false)
        if (!own) card.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = 0 }
        card.findViewById<TextView>(R.id.detail_preview_avatar).text = review.initials
        card.findViewById<TextView>(R.id.detail_preview_author).text = if (own) {
            "${review.author} · ${getString(R.string.reviews_own_badge)}"
        } else review.author
        card.findViewById<TextView>(R.id.detail_preview_date).text = review.dateLabel
        card.findViewById<TextView>(R.id.detail_preview_body).text = review.text
        card.findViewById<TextView>(R.id.detail_preview_stars).apply {
            val stars = review.stars.coerceIn(1, 5)
            text = "★".repeat(stars) + "☆".repeat(5 - stars)
            contentDescription = getString(R.string.reviews_stars_description, stars)
        }
        container.addView(card)
    }

    private fun openMap() {
        val lat = spec.latitude
        val lng = spec.longitude
        if (lat != null && lng != null) {
            startActivity(InteractiveMapActivity.placeIntent(requireContext(), spec.id))
            return
        }
        val query = if (spec.locationTitle.isNotBlank() && spec.locationTitle != "Chưa cập nhật") {
            "geo:0,0?q=${Uri.encode("${spec.locationTitle}, ${spec.locationArea}")}"
        } else {
            showMessage(getString(R.string.detail_map_unavailable))
            return
        }
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(query)), getString(R.string.detail_map_chooser)))
        } catch (_: Exception) {
            showMessage(getString(R.string.detail_map_unavailable))
        }
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT)
            .setAnchorView(findViewById<View>(R.id.detail_bottom_action_bar))
            .setBackgroundTint(ContextCompat.getColor(requireContext(), R.color.text_primary))
            .setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
            .apply {
                view.elevation = 0f
                view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.typeface =
                    androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.inter_regular)
            }.show()
    }

    private companion object {
        const val KEY_CHOICE_STEP = "key_choice_step"
        const val KEY_PENDING_TRIP_ID = "key_pending_trip_id"
        const val STEP_CHOOSE_TRIP = "choose_trip"
        const val STEP_CHOOSE_DAY = "choose_day"
        const val STEP_CONFIRM_CROSS = "confirm_cross"
    }
}
