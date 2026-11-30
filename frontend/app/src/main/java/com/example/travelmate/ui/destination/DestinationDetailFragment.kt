package com.example.travelmate.ui.destination
import com.example.travelmate.domain.model.DestinationSpec

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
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
import com.example.travelmate.data.local.seed.CoordinateData
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.ui.destination.PlaceTripActions
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.ui.review.ReviewsActivity
import com.example.travelmate.ui.review.WriteReviewSheet
import com.example.travelmate.data.local.seed.TripCatalog
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.ui.trip.ManualTripActivity
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.core.util.TripDates
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.util.Locale
import kotlin.math.roundToInt

/** Quản lý bố cục chi tiết, tương tác và trạng thái hộp thoại; activity chỉ chứa fragment này. */
class DestinationDetailFragment : BaseFragment<ActivityDestinationDetailBinding>(ActivityDestinationDetailBinding::inflate) {
    private val model: DestinationDetailViewModel by viewModels()
    private val spec: DestinationSpec get() = requireNotNull(model.spec)
    private val currentPlaceName: String get() = if (catalogMode) requireNotNull(model.catalogPlace).name else spec.name
    private val currentAreaId: String? get() = if (catalogMode) model.catalogPlace?.regionId?.takeIf { it.isNotBlank() } else spec.areaId?.takeIf { it.isNotBlank() }
    private val currentAreaName: String
        get() = if (catalogMode) {
            model.catalogPlace?.regionName?.trim().orEmpty().ifBlank { "khu vực khác" }
        } else {
            spec.areaId?.let { TripCatalog.destination(it)?.name } ?: spec.locationArea.split("·").first().trim()
        }
    private val hostIntent: Intent get() = requireActivity().intent
    private val catalogPlaceId: String? get() = hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_CATALOG_PLACE_ID)
    private val catalogMode: Boolean get() = hostIntent.hasExtra(DestinationDetailActivity.EXTRA_CATALOG_PLACE_ID)
    private val editorMode: Boolean get() = hostIntent.getBooleanExtra(DestinationDetailActivity.EXTRA_EDITOR, false)
    private var crossRegionDialog: androidx.appcompat.app.AlertDialog? = null
    private var restoreTripChoiceOnLoad = false
    private var loadingTripPicker = false
    private var catalogStateOverlay: FrameLayout? = null
    private var catalogLoadingGroup: View? = null
    private var catalogErrorGroup: View? = null
    private var catalogErrorMessage: TextView? = null
    private var catalogAttributionCard: LinearLayout? = null
    private var toolbarUpdater: (() -> Unit)? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        WindowCompat.getInsetsController(requireActivity().window, binding.root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            show(WindowInsetsCompat.Type.statusBars())
        }
        if (savedInstanceState != null) {
            model.tripChoiceStep = savedInstanceState.getString(KEY_CHOICE_STEP)
            model.pendingTripId = savedInstanceState.getString(KEY_PENDING_TRIP_ID)
        }
        if (catalogMode) {
            restoreTripChoiceOnLoad = savedInstanceState != null && model.tripChoiceStep != null
            setupCatalogMode()
            configureInsets()
            model.catalogState.observe(viewLifecycleOwner, ::renderCatalogState)
            model.loadCatalogPlace(catalogPlaceId.orEmpty())
            return
        }
        val destId = savedInstanceState?.getString(DestinationCatalog.EXTRA_DESTINATION)
            ?: hostIntent.getStringExtra(DestinationCatalog.EXTRA_DESTINATION)
        if (destId.isNullOrBlank() || model.load(destId) == null) {
            binding.root.visibility = View.GONE
            android.widget.Toast.makeText(requireContext(), R.string.legacy_destination_not_found, android.widget.Toast.LENGTH_SHORT).show()
            requireActivity().finish()
            return
        }
        bindDestination()
        configureInsets()
        updateFavoriteUi()
        updateVisitedUi()
        updateReviewUi()
        updateAddUi()
        configureInteractions()
        if (savedInstanceState != null) {
            restoreTripChoice()
        }
        (parentFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet)
            ?.onSaved = { if (isBindingAvailable) updateReviewUi() }
    }

    override fun onResume() {
        super.onResume()
        if (!isBindingAvailable) return
        if (catalogMode) {
            model.refresh()
            model.catalogPlace?.let {
                updateFavoriteUi(it.name)
                updateAddUi()
            }
            if (model.isFirebaseSession && !editorMode) {
                val contextTripId = hostIntent.getStringExtra(DestinationDetailActivity.EXTRA_CONTEXT_TRIP)
                if (contextTripId != null) {
                    model.loadTripDetailAsync(contextTripId) {
                        if (isBindingAvailable) updateAddUi()
                    }
                }
            }
            return
        }
        if (model.spec == null) return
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
        if (!catalogMode) {
            model.spec?.let { outState.putString(DestinationCatalog.EXTRA_DESTINATION, it.id) }
        }
        outState.putString(KEY_CHOICE_STEP, model.tripChoiceStep)
        outState.putString(KEY_PENDING_TRIP_ID, model.pendingTripId)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        crossRegionDialog?.dismiss()
        crossRegionDialog = null
        catalogStateOverlay = null
        catalogLoadingGroup = null
        catalogErrorGroup = null
        catalogErrorMessage = null
        catalogAttributionCard = null
        toolbarUpdater = null
        (parentFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet)?.onSaved = null
        super.onDestroyView()
    }

    private fun <T : View> findViewById(id: Int): T = binding.root.findViewById(id)

    private fun bindDestination() {
        requireActivity().title = spec.name
        // Local stops can carry the user's time, cost and notes. The built-in entries only have estimates.
        val isSeededPlace = spec === DestinationCatalog.find(spec.id)
        findViewById<com.example.travelmate.ui.weather.WeatherPanelView>(R.id.detail_weather)
            .configure(com.example.travelmate.data.local.seed.WeatherLocations.forSpec(spec))
        binding.detailHeroImage.setImageResource(spec.image)
        binding.detailHeroImage.contentDescription = spec.name
        setText(R.id.detail_region, spec.regionBadge)
        setText(R.id.detail_title, spec.name)
        setText(R.id.detail_highlights, spec.highlights)
        setText(R.id.detail_description, spec.description)
        val time = findViewById<TextView>(R.id.detail_time)
        (time.parent?.parent as? View)?.visibility = if (isSeededPlace) View.GONE else View.VISIBLE
        if (!isSeededPlace) {
            time.text = spec.time
            (findViewById<View>(R.id.detail_duration).parent as? View)?.visibility = View.GONE
            setText(R.id.detail_cost, spec.budget)
        }
        val budget = findViewById<TextView>(R.id.detail_budget)
        (budget.parent as? View)?.visibility = View.GONE // Local cost, when present, is shown with the stop details.
        setText(R.id.detail_location_area, spec.locationArea)
        setText(R.id.detail_location_title, spec.locationTitle)
        val locationNote = if (isSeededPlace) CoordinateData.lookup(spec.id)?.note.orEmpty() else spec.locationSubtitle
        findViewById<TextView>(R.id.detail_location_subtitle).apply {
            text = locationNote
            visibility = if (locationNote.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.detail_map).contentDescription =
            getString(R.string.detail_map_destination, spec.locationTitle)
        findViewById<ImageView>(R.id.detail_map_image).setImageDrawable(null)
        findViewById<View>(R.id.detail_map_labels).visibility = View.GONE
        findViewById<InlineGoogleMapView>(R.id.detail_google_map).showSinglePlace(spec)
        (binding.detailHeroRating.parent as? View)?.visibility = View.GONE
        findViewById<View>(R.id.detail_suggestions_header).visibility = View.GONE
        findViewById<View>(R.id.detail_suggestions_row).visibility = View.GONE
        (findViewById<View>(R.id.detail_review_rating).parent as? View)?.visibility = View.GONE
        findViewById<View>(R.id.detail_review_one).visibility = View.GONE
        findViewById<View>(R.id.detail_review_two).visibility = View.GONE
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
            if (!isBindingAvailable) return
            if (catalogMode && model.catalogState.value !is DestinationDetailViewModel.CatalogState.Success) {
                topControls.setBackgroundColor(Color.TRANSPARENT)
                WindowCompat.getInsetsController(requireActivity().window, binding.root).isAppearanceLightStatusBars = true
                return
            }
            val fadeEnd = (heroView.height - topControls.height).coerceAtLeast(1)
            val fadeStart = (fadeEnd - 64 * resources.displayMetrics.density).coerceAtLeast(0f)
            val progress = ((binding.detailScroll.scrollY - fadeStart) /
                (fadeEnd - fadeStart).coerceAtLeast(1f)).coerceIn(0f, 1f)
            topControls.setBackgroundColor(((progress * 255).toInt() shl 24) or (toolbarColor and 0x00FFFFFF))
            WindowCompat.getInsetsController(requireActivity().window, binding.root).isAppearanceLightStatusBars = progress >= 0.5f
        }
        toolbarUpdater = ::updateToolbar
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

    private fun updateFavoriteUi(placeName: String = currentPlaceName) {
        binding.detailFavoriteIcon.setImageResource(
            if (model.isFavorite) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        binding.detailFavorite.isSelected = model.isFavorite
        binding.detailFavorite.contentDescription = getString(
            if (model.isFavorite) R.string.detail_unfavorite_destination else R.string.detail_favorite_destination, placeName)
    }

    private fun updateVisitedUi() {
        findViewById<TextView>(R.id.detail_visited).apply {
            isSelected = model.isVisited
            text = getString(if (model.isVisited) R.string.detail_visited_label_selected else R.string.detail_visited_label)
            setTextColor(ContextCompat.getColor(context, if (model.isVisited) R.color.primary else R.color.text_primary))
        }
    }

    private fun showAddToTripDialog(pickAnotherTrip: Boolean = false) {
        if (catalogMode && model.catalogPlace == null) return
        if (editorMode) {
            if (hostIntent.getBooleanExtra(DestinationDetailActivity.EXTRA_ALREADY_SELECTED, false)) {
                showMessage("Địa điểm đã có trong lịch trình hiện tại")
                return
            }
            val selection = Intent().apply {
                if (catalogMode) {
                    putExtra(DestinationDetailActivity.EXTRA_SELECTED_CATALOG_PLACE, requireNotNull(model.catalogPlace).toTripSeed())
                } else {
                    putExtra(DestinationDetailActivity.EXTRA_SELECTED_PLACE, spec.id)
                }
            }
            requireActivity().setResult(Activity.RESULT_OK, selection)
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
                if (tripContainsCurrentPlace(trip)) {
                    showMessage("$currentPlaceName đã có trong ${trip.name}")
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

    private fun tripContainsCurrentPlace(trip: ManualTrip): Boolean =
        if (catalogMode) model.tripContainsCatalogPlace(trip) else model.tripContainsSpec(trip)

    private fun matchesTripRegion(trip: ManualTrip, areaId: String?): Boolean =
        areaId != null && (
            trip.destinationId == areaId ||
                trip.destinationId == "${CatalogPlace.SAVED_STATE_PREFIX}$areaId"
            )

    private fun restoreTripChoice() {
        val step = model.tripChoiceStep ?: return
        if (step == STEP_CHOOSE_TRIP) {
            showAddToTripDialog(pickAnotherTrip = true)
            return
        }
        val tripId = model.pendingTripId
        val generation = model.beginTripChoice(step, tripId)
        fun reopen(trip: ManualTrip?) {
            model.clearTripChoice(generation)
            when {
                trip == null -> showMessage("Chuyến đi không còn tồn tại")
                step == STEP_CHOOSE_DAY -> chooseDay(trip)
                step == STEP_CONFIRM_CROSS -> confirmCrossRegion(trip)
            }
        }
        val cached = tripId?.let(model::findTrip)
        if (cached != null || tripId == null || !model.isFirebaseSession) {
            reopen(cached)
        } else {
            loadingTripPicker = true
            model.loadTripDetailAsync(tripId) { result ->
                loadingTripPicker = false
                if (!isBindingAvailable) return@loadTripDetailAsync
                reopen((result as? TripRepository.RemoteOpResult.Success)?.data?.trip)
            }
        }
    }

    private fun addCurrentPlaceToTripAsync(
        tripId: String,
        day: Int,
        onResult: (PlaceTripActions.Outcome) -> Unit
    ) {
        if (catalogMode) {
            model.addCatalogPlaceToTripAsync(tripId, day, onResult)
        } else {
            model.addSpecToTripAsync(tripId, day, onResult)
        }
    }

    private fun presentTripChooser() {
        val generation = model.beginTripChoice(STEP_CHOOSE_TRIP)
        val trips = model.availableTrips()
        val placeArea = currentAreaId
        val placeName = currentPlaceName
        val sameRegion = trips.filter { matchesTripRegion(it, placeArea) }
        val otherRegion = trips.filterNot { matchesTripRegion(it, placeArea) }

        fun tripChoice(trip: ManualTrip, sectionHeader: String? = null): AppChoiceSheet.Choice {
            val daysCount = TripDates.days(trip.startDate, trip.endDate)
            val alreadyContains = tripContainsCurrentPlace(trip)
            val destName = if (trip.destinationId.startsWith(CatalogPlace.SAVED_STATE_PREFIX)) {
                trip.destinationName
            } else {
                TripCatalog.destination(trip.destinationId)?.name ?: trip.destinationName
            }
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
        ) {
            val nextIntent = if (catalogMode) {
                val place = model.catalogPlace ?: return@Choice
                ManualTripActivity.intentForCatalogPlace(requireContext(), place)
            } else {
                ManualTripActivity.intentForPlace(requireContext(), spec.id, currentAreaId)
            }
            startActivity(nextIntent)
        }
        AppChoiceSheet.show(
            activity = requireActivity() as AppCompatActivity,
            title = getString(R.string.detail_add_trip_title),
            subtitle = "Chọn chuyến đi bạn muốn thêm $placeName",
            items = choices,
            primaryAction = createNewChoice,
            emptyMessage = "Chưa có chuyến đi sắp tới nào",
            onDismiss = { model.clearTripChoice(generation) }
        )
    }

    private fun selectTrip(trip: ManualTrip) {
        val areaId = currentAreaId
        if (areaId != null && !matchesTripRegion(trip, areaId) && !tripContainsCurrentPlace(trip)) {
            confirmCrossRegion(trip)
        } else chooseDay(trip)
    }

    private fun chooseDay(trip: ManualTrip) {
        val placeName = currentPlaceName
        if (tripContainsCurrentPlace(trip)) {
            showMessage("$placeName đã có trong ${trip.name}")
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
                addCurrentPlaceToTripAsync(trip.id, day) { outcome ->
                    if (!isBindingAvailable) return@addCurrentPlaceToTripAsync
                    showMessage(when (outcome.result) {
                        PlaceTripActions.Result.ADDED -> "Đã thêm $placeName vào ${trip.name}, ngày ${day + 1}"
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
            subtitle = "Chọn ngày tham quan cho $placeName",
            items = dayChoices,
            onDismiss = { model.clearTripChoice(generation) }
        )
    }

    private fun confirmCrossRegion(trip: ManualTrip) {
        val generation = model.beginTripChoice(STEP_CONFIRM_CROSS, trip.id)
        val placeAreaName = currentAreaName
        val tripAreaName = if (trip.destinationId.startsWith(CatalogPlace.SAVED_STATE_PREFIX)) {
            trip.destinationName
        } else {
            TripCatalog.destination(trip.destinationId)?.name ?: trip.destinationName
        }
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
        val exists = selected || (trip != null && tripContainsCurrentPlace(trip))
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
        val ownContainer = findViewById<LinearLayout>(R.id.detail_own_review)
        ownContainer.removeAllViews()
        ownContainer.visibility = if (own == null) View.GONE else View.VISIBLE
        if (own != null) addReviewPreview(ownContainer, own)
    }

    private fun addReviewPreview(container: LinearLayout, review: DestinationReview) {
        val card = layoutInflater.inflate(R.layout.detail_review_preview, container, false)
        card.findViewById<TextView>(R.id.detail_preview_avatar).text = review.initials
        card.findViewById<TextView>(R.id.detail_preview_author).text =
            "${review.author} · ${getString(R.string.reviews_own_badge)}"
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

    private fun setupCatalogMode() {
        binding.detailBack.setOnClickListener { requireActivity().finish() }
        binding.detailFavorite.visibility = View.GONE
        binding.detailBottomActionBar.visibility = View.GONE
        binding.detailScroll.visibility = View.GONE

        binding.detailHeroImage.setImageDrawable(null)
        findViewById<ImageView>(R.id.detail_map_image).setImageDrawable(null)
        binding.detailRegion.text = ""
        binding.detailTitle.text = ""
        binding.detailHighlights.text = ""
        setText(R.id.detail_description, "")
        setText(R.id.detail_location_area, "")
        setText(R.id.detail_location_title, "")
        setText(R.id.detail_location_subtitle, "")
        configureCatalogMapClick(enabled = false, place = null)

        hideSampleAndLegacySections()

        val context = requireContext()
        val overlay = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.background))
            isClickable = true
            isFocusable = false
            visibility = View.GONE
        }

        val loadingGroup = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(80), dp(24), dp(24))
            addView(
                ProgressBar(context).apply {
                    isIndeterminate = true
                    indeterminateTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary))
                },
                LinearLayout.LayoutParams(dp(40), dp(40))
            )
            addView(
                TextView(context).apply {
                    text = getString(R.string.detail_catalog_loading)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 14f
                    gravity = Gravity.CENTER
                    typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(14)
                }
            )
        }

        val errorMsgView = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = ResourcesCompat.getFont(context, R.font.inter_regular)
        }
        val errorGroup = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(80), dp(24), dp(24))
            visibility = View.GONE
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_map_pin)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(dp(40), dp(40))
            )
            addView(
                TextView(context).apply {
                    text = getString(R.string.detail_catalog_error_title)
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 17f
                    gravity = Gravity.CENTER
                    typeface = ResourcesCompat.getFont(context, R.font.inter_bold)
                    ViewCompat.setAccessibilityHeading(this, true)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(14)
                }
            )
            addView(
                errorMsgView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                }
            )
            val actionsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            actionsRow.addView(
                MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = getString(R.string.detail_dialog_close)
                    minHeight = dp(48)
                    isAllCaps = false
                    typeface = ResourcesCompat.getFont(context, R.font.inter_semibold)
                    setTextColor(ContextCompat.getColor(context, R.color.primary))
                    strokeColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary))
                    setOnClickListener { requireActivity().finish() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            actionsRow.addView(
                MaterialButton(context).apply {
                    text = getString(R.string.home_catalog_retry)
                    minHeight = dp(48)
                    isAllCaps = false
                    typeface = ResourcesCompat.getFont(context, R.font.inter_semibold)
                    backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary))
                    setTextColor(ContextCompat.getColor(context, R.color.white))
                    setOnClickListener { model.loadCatalogPlace(catalogPlaceId.orEmpty(), forceRefresh = true) }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(12)
                }
            )
            addView(
                actionsRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(20)
                }
            )
        }

        val errorScroll = ScrollView(context).apply {
            isFillViewport = true
            visibility = View.GONE
            addView(
                errorGroup.apply { visibility = View.VISIBLE },
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        overlay.addView(
            loadingGroup,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        overlay.addView(
            errorScroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val topControlsIndex = binding.detailRoot.indexOfChild(binding.detailTopControls)
        binding.detailRoot.addView(
            overlay,
            if (topControlsIndex >= 0) topControlsIndex else binding.detailRoot.childCount,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        catalogStateOverlay = overlay
        catalogLoadingGroup = loadingGroup
        catalogErrorGroup = errorScroll
        catalogErrorMessage = errorMsgView
    }

    private fun hideSampleAndLegacySections() {
        (binding.detailHeroRating.parent as? View)?.visibility = View.GONE
        (findViewById<View>(R.id.detail_time).parent?.parent as? View)?.visibility = View.GONE
        findViewById<View>(R.id.detail_suggestions_header).visibility = View.GONE
        findViewById<View>(R.id.detail_suggestions_row).visibility = View.GONE
        (findViewById<View>(R.id.detail_all_reviews).parent as? View)?.visibility = View.GONE
        (findViewById<View>(R.id.detail_review_rating).parent as? View)?.visibility = View.GONE
        findViewById<View>(R.id.detail_own_review).visibility = View.GONE
        findViewById<View>(R.id.detail_review_one).visibility = View.GONE
        findViewById<View>(R.id.detail_review_two).visibility = View.GONE
        (findViewById<View>(R.id.detail_visited).parent as? View)?.visibility = View.GONE
    }

    private fun renderCatalogState(state: DestinationDetailViewModel.CatalogState) {
        if (!isBindingAvailable) return
        when (state) {
            DestinationDetailViewModel.CatalogState.Idle,
            DestinationDetailViewModel.CatalogState.Loading -> {
                binding.detailScroll.visibility = View.GONE
                catalogStateOverlay?.visibility = View.VISIBLE
                catalogLoadingGroup?.visibility = View.VISIBLE
                catalogErrorGroup?.visibility = View.GONE
                toolbarUpdater?.invoke()
            }
            is DestinationDetailViewModel.CatalogState.Error -> {
                binding.detailScroll.visibility = View.GONE
                catalogStateOverlay?.visibility = View.VISIBLE
                catalogLoadingGroup?.visibility = View.GONE
                catalogErrorGroup?.visibility = View.VISIBLE
                catalogErrorMessage?.text = state.message
                toolbarUpdater?.invoke()
            }
            is DestinationDetailViewModel.CatalogState.Success -> {
                bindCatalogPlace(state.place)
                catalogStateOverlay?.visibility = View.GONE
                binding.detailScroll.visibility = View.VISIBLE
                binding.detailScroll.post { if (isBindingAvailable) toolbarUpdater?.invoke() }
                if (restoreTripChoiceOnLoad) {
                    restoreTripChoiceOnLoad = false
                    restoreTripChoice()
                }
            }
        }
    }

    private fun bindCatalogPlace(place: CatalogPlace) {
        hideSampleAndLegacySections()
        requireActivity().title = place.name
        binding.detailHeroImage.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.step_bg))
        val hasValidImageUrl = TripRemoteGateway.isValidPublicHttpsUrl(place.imageUrl)
        binding.detailHeroImage.scaleType = if (hasValidImageUrl) {
            ImageView.ScaleType.CENTER_CROP
        } else {
            ImageView.ScaleType.CENTER
        }
        TripImages.load(binding.detailHeroImage, place.imageUrl, R.drawable.bg_place_placeholder, size = 1200)
        binding.detailHeroImage.contentDescription = place.name

        val regionText = CatalogDetailFormatter.formatRegionHeader(place.regionName, place.countryCode)
        binding.detailRegion.visibility = if (regionText.isEmpty()) View.GONE else View.VISIBLE
        binding.detailRegion.text = regionText

        binding.detailTitle.text = place.name

        val highlightsText = formatCatalogHighlights(place)
        binding.detailHighlights.visibility = if (highlightsText.isEmpty()) View.GONE else View.VISIBLE
        binding.detailHighlights.text = highlightsText

        val descriptionText = place.description.trim()
        findViewById<TextView>(R.id.detail_description).apply {
            visibility = if (descriptionText.isEmpty()) View.GONE else View.VISIBLE
            text = descriptionText
        }

        val areaText = place.regionName.trim().ifEmpty { place.countryCode.trim() }
        findViewById<TextView>(R.id.detail_location_area).apply {
            visibility = if (areaText.isEmpty()) View.GONE else View.VISIBLE
            text = areaText
        }
        setText(R.id.detail_location_title, place.name)
        setText(R.id.detail_location_subtitle, buildCatalogLocationSubtitle(place))

        findViewById<com.example.travelmate.ui.weather.WeatherPanelView>(R.id.detail_weather).apply {
            visibility = View.VISIBLE
            configure(com.example.travelmate.data.local.seed.WeatherLocations.forCatalogPlace(place))
        }

        binding.detailFavorite.visibility = View.VISIBLE
        updateFavoriteUi(place.name)
        binding.detailFavorite.setOnClickListener {
            val favorite = model.toggleFavorite()
            updateFavoriteUi(place.name)
            showMessage(getString(if (favorite) R.string.detail_saved_destination else R.string.detail_removed_destination, place.name))
        }

        binding.detailBottomActionBar.visibility = View.VISIBLE
        updateAddUi()
        binding.detailAdd.setOnClickListener { showAddToTripDialog() }

        findViewById<ImageView>(R.id.detail_map_image).setImageDrawable(null)
        findViewById<View>(R.id.detail_map_labels).visibility = View.GONE
        findViewById<InlineGoogleMapView>(R.id.detail_google_map).showCatalogPlace(place)
        configureCatalogMapClick(
            enabled = CatalogDetailFormatter.hasValidCoordinates(place.latitude, place.longitude),
            place = place
        )

        bindCatalogAttribution(place)
    }

    private fun configureCatalogMapClick(enabled: Boolean, place: CatalogPlace?) {
        val mapView = findViewById<View>(R.id.detail_map)
        val locationView = findViewById<View>(R.id.detail_location)
        if (!enabled || place == null) {
            mapView.apply {
                setOnClickListener(null)
                isClickable = false
                isFocusable = false
                foreground = null
                contentDescription = null
            }
            locationView.apply {
                setOnClickListener(null)
                isClickable = false
                isFocusable = false
                foreground = null
            }
            return
        }
        val context = requireContext()
        val outValue = android.util.TypedValue()
        val rippleRes = if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
            outValue.resourceId
        } else {
            0
        }
        val openAction = View.OnClickListener {
            startActivity(InteractiveMapActivity.catalogPlaceIntent(requireContext(), place.id))
        }
        mapView.apply {
            isClickable = true
            isFocusable = true
            foreground = if (rippleRes != 0) ContextCompat.getDrawable(context, rippleRes) else null
            contentDescription = getString(R.string.detail_map_destination, place.name)
            setOnClickListener(openAction)
        }
        locationView.apply {
            isClickable = true
            isFocusable = true
            foreground = if (rippleRes != 0) ContextCompat.getDrawable(context, rippleRes) else null
            setOnClickListener(openAction)
        }
    }


    private fun bindCatalogAttribution(place: CatalogPlace) {
        val container = binding.detailContent.root as ViewGroup
        catalogAttributionCard?.let { container.removeView(it) }
        catalogAttributionCard = null

        val verified = place.verifiedOn.trim().takeIf { it.isNotEmpty() }
        val credit = place.imageCredit?.trim()?.takeIf { it.isNotEmpty() }
        val license = place.imageLicense?.trim()?.takeIf { it.isNotEmpty() }
        val placeSourceUrl = place.sourceUrl.trim().takeIf { TripRemoteGateway.isValidPublicHttpsUrl(it) }
        val rawSourceText = if (placeSourceUrl == null) place.sourceUrl.trim().takeIf { it.isNotEmpty() } else null
        val imageSourceUrl = place.imageSourceUrl?.trim()
            ?.takeIf { TripRemoteGateway.isValidPublicHttpsUrl(it) && it != placeSourceUrl }

        if (verified == null && credit == null && license == null &&
            placeSourceUrl == null && rawSourceText == null && imageSourceUrl == null
        ) {
            return
        }

        val context = requireContext()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_rounded_card_border)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        card.addView(
            TextView(context).apply {
                text = getString(R.string.detail_catalog_attribution_title)
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                textSize = 15f
                typeface = ResourcesCompat.getFont(context, R.font.inter_bold)
                ViewCompat.setAccessibilityHeading(this, true)
            }
        )

        if (verified != null) {
            card.addView(
                TextView(context).apply {
                    text = getString(R.string.detail_catalog_verified_on, verified)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12f
                    typeface = ResourcesCompat.getFont(context, R.font.inter_regular)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6)
                }
            )
        }

        if (credit != null || license != null) {
            val imageInfo = listOfNotNull(
                credit?.let { getString(R.string.detail_catalog_image_credit, it) },
                license?.let { getString(R.string.detail_catalog_image_license, it) }
            ).joinToString(" · ")
            card.addView(
                TextView(context).apply {
                    text = imageInfo
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12f
                    typeface = ResourcesCompat.getFont(context, R.font.inter_regular)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            )
        }

        if (rawSourceText != null) {
            card.addView(
                TextView(context).apply {
                    text = getString(R.string.detail_catalog_source_raw, rawSourceText)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12f
                    typeface = ResourcesCompat.getFont(context, R.font.inter_regular)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            )
        }

        if (placeSourceUrl != null) {
            card.addView(
                createAttributionLinkButton(
                    label = getString(R.string.detail_catalog_source_link),
                    accessibilityLabel = getString(R.string.detail_catalog_source_link_cd, place.name),
                    url = placeSourceUrl
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                }
            )
        }

        if (imageSourceUrl != null) {
            card.addView(
                createAttributionLinkButton(
                    label = getString(R.string.detail_catalog_image_source_link),
                    accessibilityLabel = getString(R.string.detail_catalog_image_source_link_cd, place.name),
                    url = imageSourceUrl
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                }
            )
        }

        container.addView(
            card,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            }
        )
        catalogAttributionCard = card
    }

    private fun createAttributionLinkButton(label: String, accessibilityLabel: String, url: String): TextView {
        val context = requireContext()
        return TextView(context).apply {
            text = "$label ↗"
            contentDescription = accessibilityLabel
            setTextColor(ContextCompat.getColor(context, R.color.primary))
            textSize = 13f
            typeface = ResourcesCompat.getFont(context, R.font.inter_semibold)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundResource(R.drawable.bg_outlined_button)
            isClickable = true
            isFocusable = true
            val outValue = android.util.TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                foreground = ContextCompat.getDrawable(context, outValue.resourceId)
            }
            setOnClickListener { openExternalUrl(url) }
        }
    }

    private fun openExternalUrl(url: String) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            showMessage(getString(R.string.detail_catalog_browser_unavailable))
        } catch (_: Exception) {
            showMessage(getString(R.string.detail_catalog_link_error))
        }
    }

    private fun formatCatalogHighlights(place: CatalogPlace): String {
        val categoryLabel = formatCatalogCategory(place.category)
        val distanceLabel = formatDistanceKm(place.distanceKm)?.let {
            getString(R.string.detail_catalog_distance_prefix, it)
        }
        return listOfNotNull(
            categoryLabel.takeIf { it.isNotEmpty() },
            distanceLabel
        ).joinToString(" · ")
    }

    private fun buildCatalogLocationSubtitle(place: CatalogPlace): String {
        val distance = formatDistanceKm(place.distanceKm)?.let {
            getString(R.string.detail_catalog_distance_from_you, it)
        }
        val coords = CatalogDetailFormatter.formatCoordinates(place.latitude, place.longitude)
        val region = place.regionName.trim().takeIf { it.isNotEmpty() }
        return listOfNotNull(distance ?: region, coords).joinToString(" · ")
    }

    private fun formatCatalogCategory(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
        "beach" -> getString(R.string.beach)
        "nature" -> getString(R.string.nature)
        "food" -> getString(R.string.food)
        "culture" -> getString(R.string.culture)
        "landmark" -> getString(R.string.detail_catalog_category_landmark)
        "museum" -> getString(R.string.detail_catalog_category_museum)
        "park" -> getString(R.string.detail_catalog_category_park)
        else -> raw.trim()
    }

    private fun formatDistanceKm(distanceKm: Double?): String? {
        if (distanceKm == null || !distanceKm.isFinite() || distanceKm < 0.0) return null
        return if (distanceKm < 1.0) {
            getString(R.string.home_distance_m, (distanceKm * 1000.0).roundToInt().coerceAtLeast(10))
        } else {
            getString(R.string.home_distance_km, String.format(Locale.US, "%.1f", distanceKm))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun showMessage(message: String) {
        val bottomBar = findViewById<View>(R.id.detail_bottom_action_bar)
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT)
            .apply {
                if (bottomBar.visibility == View.VISIBLE) {
                    setAnchorView(bottomBar)
                }
            }
            .setBackgroundTint(ContextCompat.getColor(requireContext(), R.color.text_primary))
            .setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
            .apply {
                view.elevation = 0f
                view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.typeface =
                    ResourcesCompat.getFont(requireContext(), R.font.inter_regular)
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
