package com.example.travelmate.ui.explore

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.doOnNextLayout
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.travelmate.R
import com.example.travelmate.data.remote.ExploreEditorialCollection
import com.example.travelmate.data.remote.ExploreEditorialFeed
import com.example.travelmate.databinding.FragmentExploreBinding
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.ui.common.BaseFragment
import com.example.travelmate.ui.common.TabNav
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.weather.WeatherUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ExploreFragment : BaseFragment<FragmentExploreBinding>(FragmentExploreBinding::inflate) {
    private val viewModel: ExploreViewModel by viewModels()
    private val favoriteButtons = mutableListOf<Pair<ImageView, CatalogPlace>>()
    private var pendingScrollY = 0

    private fun <T : View> find(id: Int): T = binding.root.findViewById(id)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        configureInsets()
        configureNavigation()
        viewModel.selectedMood = savedInstanceState?.getInt(KEY_MOOD, -1) ?: viewModel.selectedMood
        pendingScrollY = savedInstanceState?.getInt(KEY_SCROLL) ?: viewModel.scrollY
        bindMoods()

        val search = find<AppCompatEditText>(R.id.explore_search)
        search.setText(savedInstanceState?.getString(KEY_QUERY).orEmpty())
        search.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            openDiscovery(query = search.text?.toString().orEmpty())
            true
        }
        find<View>(R.id.explore_filter).setOnClickListener {
            openDiscovery(query = search.text?.toString().orEmpty(), openFilters = true)
        }
        binding.exploreMore.setOnClickListener { openDiscovery() }
        find<View>(R.id.explore_retry_catalog).setOnClickListener { viewModel.retryMap() }
        find<View>(R.id.explore_retry_editorial).setOnClickListener { viewModel.retryEditorial() }
        find<View>(R.id.explore_map).setOnClickListener { openMap() }
        find<View>(R.id.explore_open_map).setOnClickListener { openMap() }
        viewModel.state.observe(viewLifecycleOwner, ::renderMap)
        viewModel.editorial.observe(viewLifecycleOwner) { state ->
            find<View>(R.id.explore_editorial_progress).isVisible = state.loading
            find<View>(R.id.explore_editorial_error).isVisible = state.error
            renderEditorial(state.feed)
        }

        binding.exploreScroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, _ ->
            viewModel.scrollY = y
            updateStatusBar(y)
        })
        binding.exploreRoot.requestFocus()
        binding.exploreScroll.post {
            if (isBindingAvailable) updateStatusBar(binding.exploreScroll.scrollY)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        favoriteButtons.forEach { (button, place) -> bindFavorite(button, place) }
    }

    override fun onDestroyView() {
        favoriteButtons.clear()
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (isBindingAvailable) {
            outState.putString(KEY_QUERY, find<AppCompatEditText>(R.id.explore_search).text?.toString())
            outState.putInt(KEY_SCROLL, pendingScrollY.takeIf { it > 0 } ?: binding.exploreScroll.scrollY)
            outState.putInt(KEY_MOOD, viewModel.selectedMood)
        }
    }

    private fun bindMoods() {
        val container = binding.exploreMoods
        container.removeAllViews()
        val cards = mutableListOf<View>()
        ExploreMood.entries.chunked(2).forEachIndexed { rowIndex, rowMoods ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            container.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (rowIndex > 0) topMargin = dp(10)
            })
            rowMoods.forEachIndexed { column, mood ->
                val item = layoutInflater.inflate(R.layout.explore_item_mood, row, false)
                item.id = mood.id
                item.isSelected = viewModel.selectedMood == mood.id
                item.updateLayoutParams<LinearLayout.LayoutParams> {
                    weight = 1f
                    if (column == 0) marginEnd = dp(5) else marginStart = dp(5)
                }
                item.findViewById<TextView>(R.id.explore_mood_title).setText(mood.title)
                item.findViewById<TextView>(R.id.explore_mood_meta).setText(mood.hint)
                item.findViewById<View>(R.id.explore_mood_icon_container).background = GradientDrawable().apply {
                    setColor(mood.fill)
                    cornerRadius = dp(13).toFloat()
                }
                item.findViewById<ImageView>(R.id.explore_mood_icon).setImageResource(mood.icon)
                item.setOnClickListener {
                    viewModel.selectedMood = mood.id
                    cards.forEach { card -> card.isSelected = card.id == mood.id }
                    hideKeyboard()
                    ExploreMoodSheet.open(childFragmentManager, mood)
                }
                cards.add(item)
                row.addView(item)
            }
        }
    }

    private fun renderMap(state: ExploreViewModel.State) {
        val places = state.places
        find<TextView>(R.id.explore_catalog_scope).text = state.scope.regionName?.let {
            getString(R.string.home_scope_region, it)
        } ?: getString(R.string.home_scope_nationwide)
        find<View>(R.id.explore_catalog_progress).isVisible = state.loading
        find<View>(R.id.explore_retry_catalog).isVisible = state.error
        find<View>(R.id.explore_map_status_row).isVisible = places.isEmpty()
        find<TextView>(R.id.explore_catalog_status).setText(when {
            state.loading -> R.string.home_catalog_loading
            state.error -> R.string.home_catalog_error
            else -> R.string.explore_catalog_empty
        })
        val hasPlaces = places.isNotEmpty()
        find<View>(R.id.explore_map).isVisible = hasPlaces
        find<View>(R.id.explore_open_map).isVisible = hasPlaces
        find<View>(R.id.explore_map_hint).isVisible = hasPlaces
        if (hasPlaces) {
            find<InlineGoogleMapView>(R.id.explore_google_map).showCatalogPlaces(places)
            find<TextView>(R.id.explore_map_summary_meta).text = places.take(2).joinToString(" · ") { it.name }
        }
        restoreScroll()
    }

    private fun renderEditorial(feed: ExploreEditorialFeed) {
        bindCollection(feed.collection)
        binding.exploreTrendingSection.isVisible = feed.trending.isNotEmpty()
        val container = binding.exploreTrending
        container.removeAllViews()
        favoriteButtons.clear()
        feed.trending.chunked(2).forEachIndexed { rowIndex, items ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            container.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                if (rowIndex > 0) topMargin = dp(12)
            })
            items.forEachIndexed { column, place -> bindFeaturedCard(row, column, place) }
        }
        binding.exploreExperiencesSection.isVisible = feed.experiences.isNotEmpty()
        binding.exploreExperiences.bindExperienceRows(feed.experiences, ::openPlace)
        restoreScroll()
    }

    private fun bindCollection(collection: ExploreEditorialCollection?) {
        find<View>(R.id.explore_collection_section).isVisible = collection != null
        if (collection == null) return
        val card = find<View>(R.id.explore_season)
        TripImages.load(find(R.id.explore_season_image), collection.imageUrl, R.drawable.bg_place_placeholder, 1000)
        find<TextView>(R.id.explore_season_name).text = collection.title
        find<TextView>(R.id.explore_season_description).text = collection.description
        val regions = collection.places.map { it.regionName }.filter(String::isNotBlank).distinct().joinToString(" · ")
        find<TextView>(R.id.explore_season_meta).apply {
            text = regions
            isVisible = regions.isNotBlank()
        }
        card.contentDescription = listOf(collection.title, collection.description, regions)
            .filter(String::isNotBlank).joinToString(". ")
        card.setOnClickListener { openCollection(collection) }
        find<View>(R.id.explore_collections).setOnClickListener { openCollection(collection) }
    }

    private fun openCollection(collection: ExploreEditorialCollection) {
        hideKeyboard()
        val places = collection.places
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(collection.title)
            .setItems(places.map(CatalogPlace::name).toTypedArray()) { _, index -> openPlace(places[index]) }
            .setNegativeButton(R.string.discovery_close, null)
            .show()
    }

    private fun bindFeaturedCard(row: LinearLayout, column: Int, place: CatalogPlace) {
        val card = layoutInflater.inflate(R.layout.explore_item_trend, row, false)
        card.clipToOutline = true
        card.updateLayoutParams<LinearLayout.LayoutParams> { if (column > 0) marginStart = dp(12) }
        TripImages.load(card.findViewById(R.id.explore_trend_image), place.imageUrl, R.drawable.bg_place_placeholder, 500)
        card.findViewById<TextView>(R.id.explore_trend_name).text = place.name
        card.findViewById<TextView>(R.id.explore_trend_meta).text = place.regionName
        card.findViewById<TextView>(R.id.explore_trend_category).text =
            (place.categoryName ?: com.example.travelmate.ui.map.CatalogMapData.categoryLabel(place.category))
        WeatherUi.bindBadge(card.findViewById(R.id.weather_explore_trend), place)
        card.findViewById<ImageView>(R.id.explore_trend_save).also { save ->
            favoriteButtons.add(save to place)
            bindFavorite(save, place)
            save.setOnClickListener {
                viewModel.toggleSaved(place)
                bindFavorite(save, place)
            }
        }
        card.setOnClickListener { openPlace(place) }
        row.addView(card)
    }

    private fun openPlace(place: CatalogPlace) {
        hideKeyboard()
        startActivity(DestinationDetailActivity.catalogIntent(requireContext(), place.id))
    }

    // Dynamic sections may not yet be measured when Android restores this fragment.
    private fun restoreScroll() {
        if (pendingScrollY <= 0) return
        binding.exploreScroll.doOnNextLayout {
            if (!isBindingAvailable || pendingScrollY <= 0) return@doOnNextLayout
            binding.exploreScroll.scrollTo(0, pendingScrollY)
            val settled = viewModel.state.value?.loading == false && viewModel.editorial.value?.loading == false
            if (settled || binding.exploreScroll.scrollY >= pendingScrollY) pendingScrollY = 0
        }
    }

    private fun updateStatusBar(scrollY: Int) {
        val light = scrollY >= find<View>(R.id.explore_header).height
        binding.exploreRoot.setBackgroundColor(color(if (light) R.color.background else R.color.primary))
        activity?.window?.let {
            WindowCompat.getInsetsController(it, binding.exploreRoot).isAppearanceLightStatusBars = light
        }
    }

    private fun bindFavorite(view: ImageView, place: CatalogPlace) {
        val saved = viewModel.isSaved(place)
        view.isSelected = saved
        view.setImageResource(if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        view.contentDescription = getString(if (saved) R.string.home_cd_unfavorite else R.string.home_cd_favorite, place.name)
    }

    private fun openDiscovery(query: String = "", openFilters: Boolean = false) {
        hideKeyboard()
        startActivity(DiscoveryActivity.catalogIntent(requireContext(), query = query, openFilters = openFilters))
    }

    private fun openMap() {
        val state = viewModel.state.value ?: return
        if (state.places.isEmpty()) return
        hideKeyboard()
        startActivity(InteractiveMapActivity.catalogBrowseIntent(requireContext(), regionId = state.scope.regionId))
    }

    private fun configureInsets() {
        val nav = find<View>(R.id.bottom_navigation)
        ViewCompat.setOnApplyWindowInsetsListener(binding.exploreRoot) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, if (keyboard) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0)
            nav.isVisible = !keyboard
            nav.updateLayoutParams { height = dp(68) + safe.bottom }
            nav.setPadding(dp(12), 0, dp(12), safe.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.exploreRoot)
    }

    private fun configureNavigation() {
        find<ImageView>(R.id.tab_home_icon).apply {
            background = null
            imageTintList = ColorStateList.valueOf(color(R.color.nav_inactive))
        }
        find<TextView>(R.id.tab_home_text).apply {
            setTextColor(color(R.color.nav_inactive))
            typeface = ResourcesCompat.getFont(requireContext(), R.font.inter_regular)
        }
        find<ImageView>(R.id.tab_explore_icon).apply {
            setBackgroundResource(R.drawable.bg_nav_active)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        find<TextView>(R.id.tab_explore_text).apply {
            setTextColor(color(R.color.primary))
            typeface = ResourcesCompat.getFont(requireContext(), R.font.inter_bold)
        }
        find<View>(R.id.tab_explore).apply {
            isSelected = true
            setOnClickListener {
                pendingScrollY = 0
                hideKeyboard()
                binding.exploreScroll.smoothScrollTo(0, 0)
            }
        }
        find<View>(R.id.tab_home).setOnClickListener {
            hideKeyboard()
            TabNav.navigateMainTab(findNavController(), R.id.homeFragment)
        }
        find<View>(R.id.tab_trips).setOnClickListener { navigateTo(R.id.tripsFragment) }
        find<View>(R.id.tab_profile).setOnClickListener { navigateTo(R.id.profileFragment) }
    }

    private fun navigateTo(id: Int) {
        hideKeyboard()
        TabNav.navigateMainTab(findNavController(), id)
    }

    private fun hideKeyboard() {
        find<View>(R.id.explore_search).clearFocus()
        binding.exploreRoot.requestFocus()
        WindowCompat.getInsetsController(requireActivity().window, binding.exploreRoot).hide(WindowInsetsCompat.Type.ime())
    }

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private companion object {
        const val KEY_MOOD = "explore_mood"
        const val KEY_QUERY = "explore_query"
        const val KEY_SCROLL = "explore_scroll"
    }
}
