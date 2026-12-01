package com.example.travelmate.ui.home

import android.Manifest
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.databinding.FragmentHomeBinding
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.common.BaseFragment
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.weather.WeatherUi
import com.example.travelmate.ui.trip.TripCreationSheet
import com.example.travelmate.ui.trip.TripDetailActivity
import com.example.travelmate.ui.trip.TripImages
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

/** Màn hình Home sử dụng dữ liệu danh mục thật từ backend và vị trí foreground khi người dùng chọn. */
class HomeFragment : BaseFragment<FragmentHomeBinding>(FragmentHomeBinding::inflate) {
    private val viewModel: HomeViewModel by viewModels()
    private val interestLabels = intArrayOf(R.string.beach, R.string.nature, R.string.food, R.string.culture)
    private val interestViews = intArrayOf(R.id.category_beach, R.id.category_nature, R.id.category_food, R.id.category_culture)
    private val interestIcons = intArrayOf(R.id.category_beach_icon, R.id.category_nature_icon, R.id.category_food_icon, R.id.category_culture_icon)
    private var regionDialog: AlertDialog? = null
    private var interestDialog: AlertDialog? = null
    private var loadingRegions = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.startNearby()
        } else {
            viewModel.loadCatalog(useLocation = false, hint = R.string.home_location_denied)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        configureInsets()
        find<TextView>(R.id.brand_name).text = HtmlCompat.fromHtml(getString(R.string.brand), HtmlCompat.FROM_HTML_MODE_LEGACY)
        viewModel.selectedInterest.observe(viewLifecycleOwner) { updateInterests(it) }
        viewModel.isFavorite.observe(viewLifecycleOwner) { updateFavorite(it) }
        viewModel.accountName.observe(viewLifecycleOwner) { updateAccountUi(it) }
        viewModel.catalogState.observe(viewLifecycleOwner) { renderCatalogState(it) }
        viewModel.upcomingTrip.observe(viewLifecycleOwner) { renderUpcomingTrip(it) }
        configureInteractions()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    override fun onStop() {
        viewModel.stopNearbyRequest()
        super.onStop()
    }

    override fun onDestroyView() {
        regionDialog?.dismiss()
        regionDialog = null
        interestDialog?.dismiss()
        interestDialog = null
        super.onDestroyView()
    }

    private fun <T : View> find(id: Int): T = binding.root.findViewById(id)

    private fun configureInsets() {
        val bottomNavigation = find<View>(R.id.bottom_navigation)
        val baseNavHeight = bottomNavigation.layoutParams.height
        val toolbar = find<View>(R.id.home_toolbar)
        val baseToolbarHeight = toolbar.layoutParams.height

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())

            view.setPadding(navBars.left, 0, navBars.right, if (keyboardVisible) ime.bottom else 0)
            toolbar.updateLayoutParams { height = baseToolbarHeight + statusBars.top }
            toolbar.setPadding(toolbar.paddingLeft, statusBars.top, toolbar.paddingRight, 0)
            bottomNavigation.visibility = if (keyboardVisible) View.GONE else View.VISIBLE
            bottomNavigation.updateLayoutParams { height = baseNavHeight + navBars.bottom }
            bottomNavigation.setPadding(bottomNavigation.paddingLeft, 0, bottomNavigation.paddingRight, navBars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
        find<View>(R.id.tab_home).isSelected = true
    }

    private fun configureInteractions() {
        find<View>(R.id.btn_use_my_location).setOnClickListener { requestNearbyPlaces() }
        find<View>(R.id.btn_choose_region).setOnClickListener { showRegionPicker() }

        interestViews.forEachIndexed { index, id ->
            find<View>(id).setOnClickListener {
                hideKeyboard()
                val text = find<AppCompatEditText>(R.id.search_input).text?.toString().orEmpty()
                viewModel.toggleInterest(index, text)
            }
        }
        find<View>(R.id.filter_button).setOnClickListener { showInterestPicker() }
        find<View>(R.id.choose_interests).setOnClickListener { showInterestPicker() }

        find<View>(R.id.favorite_button).setOnClickListener {
            val toggled = viewModel.toggleFavorite() ?: return@setOnClickListener
            val (name, saved) = toggled
            showMessage(getString(if (saved) R.string.home_saved_place else R.string.home_removed_place, name))
        }

        find<AppCompatEditText>(R.id.search_input).setOnEditorActionListener { input, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                viewModel.search(input.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }

        find<View>(R.id.step_one_item).setOnClickListener { openExplore() }
        find<View>(R.id.step_two_item).setOnClickListener { TripCreationSheet.show(requireActivity()) }
        find<View>(R.id.step_three_item).setOnClickListener { openTripsCollection() }

        find<View>(R.id.btn_create_trip).setOnClickListener { TripCreationSheet.show(requireActivity()) }
        find<View>(R.id.all_trips_button).setOnClickListener { openTripsCollection() }
        find<View>(R.id.tab_trips).setOnClickListener { openTripsCollection() }
        find<View>(R.id.tab_explore).setOnClickListener { openExplore() }
        find<View>(R.id.see_all_featured).setOnClickListener { openExplore() }
        find<View>(R.id.see_more_destinations).setOnClickListener { openExplore() }
        find<View>(R.id.profile_button).setOnClickListener { openProfile() }
        find<View>(R.id.tab_profile).setOnClickListener { openProfile() }
        find<View>(R.id.tab_home).setOnClickListener { binding.homeScroll.smoothScrollTo(0, 0) }
    }

    private fun requestNearbyPlaces() {
        hideKeyboard()
        if (viewModel.hasLocationPermission()) {
            viewModel.startNearby()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun showRegionPicker() {
        if (loadingRegions) return
        hideKeyboard()
        loadingRegions = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val regions = viewModel.regions()
                if (!isBindingAvailable) return@launch
                if (regions.isEmpty()) {
                    showMessage(getString(R.string.home_region_empty))
                    return@launch
                }
                val scope = viewModel.catalogState.value?.scope
                val options = mutableListOf<String>()
                options.add(getString(R.string.home_nationwide_option))
                options.addAll(regions.map(CatalogRegion::name))

                val checkedIndex = if (scope?.mode == CatalogRepository.LocationPreferenceMode.MANUAL_REGION) {
                    val idx = regions.indexOfFirst { it.id.equals(scope.regionId, ignoreCase = true) }
                    if (idx >= 0) idx + 1 else 0
                } else {
                    0
                }
                var pendingIndex = checkedIndex
                regionDialog?.dismiss()
                regionDialog = MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.home_region_picker_title)
                    .setSingleChoiceItems(options.toTypedArray(), checkedIndex) { _, which ->
                        pendingIndex = which
                    }
                    .setPositiveButton(R.string.apply) { _, _ ->
                        val selected = if (pendingIndex <= 0) null else regions.getOrNull(pendingIndex - 1)
                        viewModel.selectRegion(selected)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            } catch (_: IOException) {
                if (isBindingAvailable) showMessage(getString(R.string.home_catalog_error))
            } finally {
                loadingRegions = false
            }
        }
    }

    private fun renderCatalogState(state: HomeViewModel.CatalogState) {
        val statusView = find<TextView>(R.id.home_location_status)
        statusView.text = when {
            state.locating -> getString(R.string.home_location_loading)
            state.nearby -> getString(R.string.home_scope_nearby)
            state.scope.mode == CatalogRepository.LocationPreferenceMode.MANUAL_REGION &&
                !state.scope.regionName.isNullOrBlank() -> getString(R.string.home_scope_region, state.scope.regionName)
            else -> getString(R.string.home_scope_nationwide)
        }

        val hintView = find<TextView>(R.id.home_location_hint)
        if (state.hint != null) {
            hintView.setText(state.hint)
            hintView.visibility = View.VISIBLE
        } else {
            hintView.visibility = View.GONE
        }

        val stateCard = find<View>(R.id.home_featured_state_card)
        val progress = find<ProgressBar>(R.id.home_featured_progress)
        val stateText = find<TextView>(R.id.home_featured_state_text)
        val retryBtn = find<TextView>(R.id.home_featured_retry_btn)
        val featuredCard = find<View>(R.id.featured_card)
        val secondarySection = find<View>(R.id.home_destinations_section)
        val mapSection = find<View>(R.id.home_map_section)

        if (state.locating || state.loading) {
            stateCard.visibility = View.VISIBLE
            progress.visibility = View.VISIBLE
            stateText.setText(if (state.locating) R.string.home_location_loading else R.string.home_catalog_loading)
            retryBtn.visibility = View.GONE
            featuredCard.visibility = View.GONE
            secondarySection.visibility = View.GONE
            mapSection.visibility = View.GONE
            return
        }

        if (state.error) {
            stateCard.visibility = View.VISIBLE
            progress.visibility = View.GONE
            stateText.setText(R.string.home_catalog_error)
            retryBtn.setText(R.string.home_catalog_retry)
            retryBtn.visibility = View.VISIBLE
            retryBtn.setOnClickListener { viewModel.retry() }
            featuredCard.visibility = View.GONE
            secondarySection.visibility = View.GONE
            mapSection.visibility = View.GONE
            return
        }

        val places = state.places
        if (places.isEmpty()) {
            stateCard.visibility = View.VISIBLE
            progress.visibility = View.GONE
            stateText.setText(
                when {
                    state.hasActiveFilters -> R.string.home_catalog_empty_filtered
                    state.nearby -> R.string.home_catalog_empty_nearby
                    state.scope.regionId != null -> R.string.home_catalog_empty_region
                    else -> R.string.home_catalog_error
                }
            )
            if (state.hasActiveFilters) {
                retryBtn.setText(R.string.home_catalog_clear_filters)
                retryBtn.visibility = View.VISIBLE
                retryBtn.setOnClickListener {
                    find<AppCompatEditText>(R.id.search_input).setText("")
                    viewModel.clearFilters()
                }
            } else {
                retryBtn.setText(R.string.home_catalog_retry)
                retryBtn.visibility = View.VISIBLE
                retryBtn.setOnClickListener { viewModel.retry() }
            }
            featuredCard.visibility = View.GONE
            secondarySection.visibility = View.GONE
            mapSection.visibility = View.GONE
            return
        }

        stateCard.visibility = View.GONE
        bindFeaturedPlace(places[0])
        bindSecondaryPlaces(places.drop(1))
        bindHomeMap(places, state.scope.regionId)
    }

    private fun bindFeaturedPlace(place: CatalogPlace) {
        val featuredCard = find<View>(R.id.featured_card)
        featuredCard.visibility = View.VISIBLE
        featuredCard.contentDescription = place.name
        featuredCard.setOnClickListener {
            startActivity(DestinationDetailActivity.catalogIntent(requireContext(), place.id))
        }

        val imageView = find<ImageView>(R.id.featured_image)
        imageView.contentDescription = place.name
        TripImages.load(imageView, place.imageUrl, R.drawable.bg_place_placeholder, 900)

        find<TextView>(R.id.featured_badge).text = categoryLabel(place.category)
        find<TextView>(R.id.featured_title).text = place.name
        find<TextView>(R.id.featured_description).text = place.description
        find<TextView>(R.id.weather_home_featured).apply {
            visibility = View.VISIBLE
            WeatherUi.bindBadge(this, place)
        }
        find<TextView>(R.id.featured_meta).text = formatPlaceMeta(place)
        updateFavorite(viewModel.isFavorite.value == true)
    }

    private fun bindHomeMap(places: List<CatalogPlace>, regionId: String?) {
        val mapSection = find<View>(R.id.home_map_section)
        if (places.isEmpty()) {
            mapSection.visibility = View.GONE
            return
        }
        mapSection.visibility = View.VISIBLE
        find<InlineGoogleMapView>(R.id.home_inline_map).showCatalogPlaces(places)
        val first = places.first()
        find<TextView>(R.id.home_map_summary_title).text =
            getString(R.string.home_map_summary_title_format, first.name, places.size)
        find<TextView>(R.id.home_map_summary_meta).text = formatPlaceMeta(first)
        val openMap = View.OnClickListener {
            hideKeyboard()
            startActivity(
                InteractiveMapActivity.catalogIntent(
                    requireContext(),
                    places.map(CatalogPlace::id),
                    regionId
                )
            )
        }
        find<View>(R.id.expand_map).setOnClickListener(openMap)
        find<View>(R.id.map_preview).setOnClickListener(openMap)
    }

    private fun bindSecondaryPlaces(places: List<CatalogPlace>) {
        val section = find<View>(R.id.home_destinations_section)
        if (places.isEmpty()) {
            section.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        bindSecondaryCard(
            place = places.getOrNull(0),
            cardId = R.id.home_secondary_card_1,
            imageId = R.id.home_secondary_image_1,
            titleId = R.id.home_secondary_title_1,
            descId = R.id.home_secondary_desc_1,
            metaId = R.id.home_secondary_meta_1,
            badgeId = R.id.home_secondary_badge_1,
            hideMode = View.GONE
        )
        bindSecondaryCard(
            place = places.getOrNull(1),
            cardId = R.id.home_secondary_card_2,
            imageId = R.id.home_secondary_image_2,
            titleId = R.id.home_secondary_title_2,
            descId = R.id.home_secondary_desc_2,
            metaId = R.id.home_secondary_meta_2,
            badgeId = R.id.home_secondary_badge_2,
            hideMode = View.INVISIBLE
        )
    }

    private fun bindSecondaryCard(
        place: CatalogPlace?,
        cardId: Int,
        imageId: Int,
        titleId: Int,
        descId: Int,
        metaId: Int,
        badgeId: Int,
        hideMode: Int
    ) {
        val card = find<View>(cardId)
        if (place == null) {
            card.visibility = hideMode
            card.isClickable = false
            card.setOnClickListener(null)
            return
        }
        card.visibility = View.VISIBLE
        card.isClickable = true
        card.contentDescription = place.name
        card.setOnClickListener {
            startActivity(DestinationDetailActivity.catalogIntent(requireContext(), place.id))
        }
        TripImages.load(find(imageId), place.imageUrl, R.drawable.bg_place_placeholder, 600)
        find<TextView>(titleId).text = place.name
        find<TextView>(descId).text = place.description
        find<TextView>(metaId).text = place.regionName
        find<TextView>(badgeId).text = formatDistance(place.distanceKm) ?: categoryLabel(place.category)
    }

    private fun renderUpcomingTrip(summary: HomeViewModel.UpcomingTripSummary?) {
        val dateBadge = find<TextView>(R.id.home_trip_date_badge)
        val title = find<TextView>(R.id.home_trip_title)
        val dates = find<TextView>(R.id.home_trip_dates)
        val progress = find<ProgressBar>(R.id.trip_budget_progress)
        val budgetRow = find<View>(R.id.home_trip_budget_row)
        val budgetText = find<TextView>(R.id.home_trip_budget)
        val remainingText = find<TextView>(R.id.home_trip_remaining)
        val ctaButton = find<TextView>(R.id.btn_trip_itinerary)
        val tripCard = find<View>(R.id.trip_card)

        if (summary == null) {
            dateBadge.setText(R.string.home_trip_empty_badge)
            title.setText(R.string.home_trip_empty_title)
            dates.setText(R.string.home_trip_empty_dates)
            progress.visibility = View.GONE
            budgetRow.visibility = View.GONE
            ctaButton.setText(R.string.home_trip_empty_cta)
            tripCard.contentDescription = getString(R.string.home_trip_empty_title)
            val createTripClick = View.OnClickListener { TripCreationSheet.show(requireActivity()) }
            tripCard.setOnClickListener(createTripClick)
            ctaButton.setOnClickListener(createTripClick)
            return
        }

        val trip = summary.trip
        val days = TripDates.days(trip.startDate, trip.endDate).coerceAtLeast(1)
        val startLabel = TripDates.label(trip.startDate)
        val endLabel = TripDates.label(trip.endDate)
        dateBadge.text = getString(R.string.home_trip_days_badge, startLabel, days)
        title.text = trip.name
        dates.text = getString(R.string.home_trip_dates_meta, trip.destinationName, startLabel, endLabel)

        if (trip.budget > 0L) {
            val pct = ((summary.spent * 100L) / trip.budget).toInt().coerceIn(0, 100)
            progress.progress = pct
            progress.visibility = View.VISIBLE
            budgetRow.visibility = View.VISIBLE
            budgetText.text = getString(
                R.string.home_trip_budget_spent,
                TripDates.money(summary.spent),
                TripDates.money(trip.budget)
            )
            val diff = trip.budget - summary.spent
            remainingText.text = if (diff >= 0L) {
                getString(R.string.home_trip_budget_remaining, TripDates.money(diff))
            } else {
                getString(R.string.home_trip_budget_over, TripDates.money(-diff))
            }
        } else {
            progress.visibility = View.GONE
            budgetRow.visibility = View.GONE
        }

        ctaButton.setText(R.string.home_trip_view_itinerary)
        tripCard.contentDescription = trip.name
        val openTripClick = View.OnClickListener {
            startActivity(TripDetailActivity.intent(requireContext(), trip.id))
        }
        tripCard.setOnClickListener(openTripClick)
        ctaButton.setOnClickListener(openTripClick)
    }

    private fun categoryLabel(category: String): String = when (category.trim().lowercase(Locale.ROOT)) {
        "beach" -> getString(R.string.beach)
        "nature" -> getString(R.string.nature)
        "food" -> getString(R.string.food)
        "culture" -> getString(R.string.culture)
        else -> category
    }

    private fun formatPlaceMeta(place: CatalogPlace): String {
        val distance = formatDistance(place.distanceKm)
        return if (distance != null) "${place.regionName} · $distance" else place.regionName
    }

    private fun formatDistance(distanceKm: Double?): String? {
        if (distanceKm == null || !distanceKm.isFinite() || distanceKm < 0.0) return null
        return if (distanceKm < 1.0) {
            getString(R.string.home_distance_m, (distanceKm * 1000.0).toInt().coerceAtLeast(10))
        } else {
            getString(R.string.home_distance_km, String.format(Locale.US, "%.1f", distanceKm))
        }
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(requireActivity().window, binding.root).hide(WindowInsetsCompat.Type.ime())
        requireActivity().currentFocus?.clearFocus()
    }

    private fun openTripsCollection() {
        hideKeyboard()
        val navController = try { findNavController() } catch (_: Exception) { null }
        if (navController != null) {
            if (navController.currentDestination?.id == R.id.homeFragment) {
                navController.navigate(R.id.action_homeFragment_to_tripsFragment)
            } else if (navController.currentDestination?.id != R.id.tripsFragment) {
                navController.navigate(R.id.tripsFragment)
            }
        } else {
            startActivity(MainActivity.tripsIntent(requireContext()))
        }
    }

    private fun openExplore() {
        hideKeyboard()
        if (findNavController().currentDestination?.id == R.id.homeFragment) {
            findNavController().navigate(R.id.action_homeFragment_to_exploreFragment)
        }
    }

    private fun showInterestPicker() {
        hideKeyboard()
        val selectedInterest = viewModel.selectedInterest.value ?: -1
        val options = mutableListOf(getString(R.string.home_filter_all))
        options.addAll(interestLabels.map { getString(it) })
        val checkedIndex = if (selectedInterest in interestLabels.indices) selectedInterest + 1 else 0
        var pendingIndex = checkedIndex
        interestDialog?.dismiss()
        interestDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.filter_title)
            .setSingleChoiceItems(options.toTypedArray(), checkedIndex) { _, which ->
                pendingIndex = which
            }
            .setPositiveButton(R.string.apply) { _, _ ->
                val text = find<AppCompatEditText>(R.id.search_input).text?.toString().orEmpty()
                viewModel.search(text, pendingIndex - 1)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun updateInterests(selectedInterest: Int) {
        interestViews.forEachIndexed { index, id ->
            find<View>(id).isSelected = index == selectedInterest
            find<View>(interestIcons[index]).isSelected = index == selectedInterest
        }
    }

    private fun updateFavorite(favorite: Boolean) {
        val placeName = viewModel.catalogState.value?.places?.firstOrNull()?.name.orEmpty()
        find<ImageView>(R.id.favorite_button).apply {
            setImageResource(if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart)
            contentDescription = if (placeName.isNotBlank()) {
                getString(if (favorite) R.string.home_cd_unfavorite else R.string.home_cd_favorite, placeName)
            } else {
                getString(if (favorite) R.string.cd_unfavorite else R.string.cd_favorite)
            }
        }
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT)
            .setAnchorView(find<View>(R.id.bottom_navigation).takeIf { it.visibility == View.VISIBLE })
            .setBackgroundTint(ContextCompat.getColor(requireContext(), R.color.text_primary))
            .setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
            .show()
    }

    private fun openProfile() {
        hideKeyboard()
        if (findNavController().currentDestination?.id == R.id.homeFragment) {
            findNavController().navigate(R.id.action_homeFragment_to_profileFragment)
        }
    }

    private fun updateAccountUi(name: String?) {
        find<TextView>(R.id.home_greeting).text = if (name != null) {
            getString(R.string.account_greeting, name)
        } else {
            getString(R.string.account_guest_greeting)
        }
        find<TextView>(R.id.avatar_text).text = if (name != null) {
            name.firstOrNull()?.uppercaseChar()?.toString() ?: "M"
        } else {
            getString(R.string.account_guest_avatar)
        }
    }
}
