package com.example.travelmate.ui.home

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.example.travelmate.R
import com.example.travelmate.ui.common.BaseFragment
import com.example.travelmate.databinding.FragmentHomeBinding
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.data.local.seed.DiscoveryCatalog
import com.example.travelmate.ui.explore.DiscoveryActivity
import androidx.navigation.fragment.findNavController
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.trip.TripCreationSheet
import com.example.travelmate.ui.weather.WeatherUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

/** Giữ nguyên cây view ban đầu của Home để việc tra cứu view ở cấp Activity vẫn hoạt động. */
class HomeFragment : BaseFragment<FragmentHomeBinding>(FragmentHomeBinding::inflate) {
    private val viewModel: HomeViewModel by viewModels()
    private val interestLabels = intArrayOf(R.string.beach, R.string.nature, R.string.food, R.string.culture)
    private val interestViews = intArrayOf(R.id.category_beach, R.id.category_nature, R.id.category_food, R.id.category_culture)
    private val interestIcons = intArrayOf(R.id.category_beach_icon, R.id.category_nature_icon, R.id.category_food_icon, R.id.category_culture_icon)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        configureInsets()
        find<TextView>(R.id.brand_name).text = HtmlCompat.fromHtml(getString(R.string.brand), HtmlCompat.FROM_HTML_MODE_LEGACY)
        viewModel.selectedInterest.observe(viewLifecycleOwner) { updateInterests(it) }
        viewModel.isFavorite.observe(viewLifecycleOwner) { updateFavorite(it) }
        viewModel.accountName.observe(viewLifecycleOwner) { updateAccountUi(it) }
        bindDestinationWeather()
        configureInteractions()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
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

    private fun bindDestinationWeather() {
        listOf(
            R.id.weather_home_da_nang to DestinationCatalog.ID_DA_NANG,
            R.id.weather_home_hoi_an to DestinationCatalog.ID_HOI_AN,
            R.id.weather_home_da_lat to DestinationCatalog.ID_DA_LAT
        ).forEach { (viewId, destinationId) ->
            DestinationCatalog.find(destinationId)?.let { spec ->
                WeatherUi.bindBadge(find(viewId), spec)
            }
        }
    }

    private fun configureInteractions() {
        interestViews.forEachIndexed { index, id ->
            find<View>(id).setOnClickListener { openDiscovery(index) }
        }
        find<View>(R.id.filter_button).setOnClickListener {
            openSearch(find<AppCompatEditText>(R.id.search_input).text.toString(), openFilters = true)
        }
        find<View>(R.id.choose_interests).setOnClickListener { showInterestPicker() }
        find<View>(R.id.favorite_button).setOnClickListener {
            val favorite = viewModel.toggleFavorite()
            showMessage(getString(if (favorite) R.string.saved_destination else R.string.removed_destination))
        }
        find<AppCompatEditText>(R.id.search_input).setOnEditorActionListener { input, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                openSearch(input.text.toString().trim())
                true
            } else false
        }

        mapOf(
            R.id.step_one_item to R.string.save_places,
            R.id.step_two_item to R.string.schedule_days,
            R.id.step_three_item to R.string.track_budget
        ).forEach { (id, label) ->
            find<View>(id).setOnClickListener { showMessage(getString(R.string.demo_action, getString(label))) }
        }
        val openInteractiveMap = View.OnClickListener {
            startActivity(InteractiveMapActivity.areaIntent(requireContext(), "da_nang"))
        }
        find<View>(R.id.map_preview).setOnClickListener(openInteractiveMap)
        find<View>(R.id.expand_map).setOnClickListener(openInteractiveMap)
        find<View>(R.id.btn_create_trip).setOnClickListener { TripCreationSheet.show(requireActivity()) }
        find<View>(R.id.all_trips_button).setOnClickListener { openTripsCollection() }
        find<View>(R.id.tab_trips).setOnClickListener { openTripsCollection() }
        find<View>(R.id.trip_card).apply {
            contentDescription = "Mở danh sách chuyến đi đã lưu"
            setOnClickListener { openTripsCollection() }
        }
        find<TextView>(R.id.btn_trip_itinerary).apply {
            text = "Xem chuyến đi đã lưu"
            setOnClickListener { openTripsCollection() }
        }
        find<View>(R.id.tab_explore).setOnClickListener { openExplore() }
        find<View>(R.id.see_all_featured).setOnClickListener { openExplore() }
        find<View>(R.id.see_more_destinations).setOnClickListener { openExplore() }
        find<View>(R.id.card_hoi_an).setOnClickListener {
            startActivity(DestinationDetailActivity.intent(requireContext(), "hoi_an"))
        }
        find<View>(R.id.card_da_lat).setOnClickListener {
            startActivity(DestinationDetailActivity.intent(requireContext(), DestinationCatalog.ID_DA_LAT))
        }
        find<View>(R.id.profile_button).setOnClickListener { openProfile() }
        find<View>(R.id.tab_profile).setOnClickListener { openProfile() }
        find<View>(R.id.featured_card).setOnClickListener {
            startActivity(DestinationDetailActivity.intent(requireContext(), DestinationCatalog.ID_DA_NANG))
        }
        // Giữ Home trong ngăn xếp quay lại để khi rời màn hình danh mục vẫn trở về đúng vị trí cuộn.
        find<View>(R.id.tab_home).setOnClickListener { binding.homeScroll.smoothScrollTo(0, 0) }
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
            startActivity(com.example.travelmate.ui.MainActivity.tripsIntent(requireContext()))
        }
    }

    private fun openExplore() {
        hideKeyboard()
        if (findNavController().currentDestination?.id == R.id.homeFragment) {
            findNavController().navigate(R.id.action_homeFragment_to_exploreFragment)
        }
    }

    private fun openSearch(query: String = "", openFilters: Boolean = false) {
        val trimmed = query.trim()
        val selectedInterest = viewModel.selectedInterest.value ?: -1
        val category = if (trimmed.isNotBlank()) DiscoveryCatalog.inferCategory(trimmed, selectedInterest.coerceAtLeast(0))
            else selectedInterest.coerceAtLeast(0)
        openDiscovery(category, trimmed, allCategories = true, openFilters = openFilters)
    }

    private fun openDiscovery(category: Int, query: String = "", allCategories: Boolean = false, openFilters: Boolean = false) {
        val categoryIndex = DiscoveryCatalog.category(category).index
        if (!allCategories) viewModel.setInterest(categoryIndex)
        hideKeyboard()
        val intent = DiscoveryActivity.intent(requireContext(), categoryIndex, query).apply {
            if (allCategories) putExtra(DiscoveryActivity.EXTRA_ALL_CATEGORIES, true)
            if (openFilters) putExtra(DiscoveryActivity.EXTRA_OPEN_FILTERS, true)
        }
        startActivity(intent)
    }

    private fun showInterestPicker() {
        val selectedInterest = viewModel.selectedInterest.value ?: -1
        var pendingSelection = selectedInterest
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.filter_title)
            .setSingleChoiceItems(interestLabels.map { getString(it) }.toTypedArray(), selectedInterest) { _, which ->
                pendingSelection = which
            }
            .setPositiveButton(R.string.apply) { _, _ ->
                if (pendingSelection >= 0) openDiscovery(pendingSelection)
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
        find<ImageView>(R.id.favorite_button).apply {
            setImageResource(if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart)
            contentDescription = getString(if (favorite) R.string.cd_unfavorite else R.string.cd_favorite)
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
