package com.example.travelmate.ui.explore

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.GridLayout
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
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.travelmate.R
import com.example.travelmate.databinding.FragmentExploreBinding
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.ui.common.BaseFragment
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.weather.WeatherUi

class ExploreFragment : BaseFragment<FragmentExploreBinding>(FragmentExploreBinding::inflate) {
    private val viewModel: ExploreViewModel by viewModels()

    private fun <T : View> find(id: Int): T = binding.root.findViewById(id)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        configureInsets()
        configureNavigation()
        bindCategories()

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
        find<View>(R.id.explore_retry_catalog).setOnClickListener { viewModel.refresh(force = true) }
        find<View>(R.id.explore_map).setOnClickListener { openMap() }
        find<View>(R.id.explore_open_map).setOnClickListener { openMap() }
        viewModel.state.observe(viewLifecycleOwner, ::render)

        val scrollTarget = savedInstanceState?.getInt(KEY_SCROLL) ?: viewModel.scrollY
        binding.exploreScroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, _ ->
            viewModel.scrollY = y
            val light = y >= find<View>(R.id.explore_header).height
            binding.exploreRoot.setBackgroundColor(color(if (light) R.color.background else R.color.primary))
            activity?.window?.let {
                WindowCompat.getInsetsController(it, binding.exploreRoot).isAppearanceLightStatusBars = light
            }
        })
        binding.exploreRoot.requestFocus()
        binding.exploreScroll.post {
            if (!isBindingAvailable) return@post
            if (scrollTarget > 0) binding.exploreScroll.scrollTo(0, scrollTarget)
            WindowCompat.getInsetsController(requireActivity().window, binding.exploreRoot).isAppearanceLightStatusBars =
                binding.exploreScroll.scrollY >= find<View>(R.id.explore_header).height
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        viewModel.state.value?.places?.take(2)?.forEachIndexed { index, place ->
            binding.exploreTrending.getChildAt(index)?.findViewById<ImageView>(R.id.explore_trend_save)?.let {
                bindFavorite(it, place)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (isBindingAvailable) {
            outState.putString(KEY_QUERY, find<AppCompatEditText>(R.id.explore_search).text?.toString())
            outState.putInt(KEY_SCROLL, binding.exploreScroll.scrollY)
        }
    }

    private fun bindCategories() {
        val grid = binding.exploreMoods
        val categories = listOf(
            Triple("beach", R.string.beach, R.drawable.explore_ic_coffee),
            Triple("nature", R.string.nature, R.drawable.explore_ic_route),
            Triple("food", R.string.food, R.drawable.explore_ic_utensils),
            Triple("culture", R.string.culture, R.drawable.explore_ic_users)
        )
        categories.forEachIndexed { index, (code, title, icon) ->
            val item = layoutInflater.inflate(R.layout.explore_item_mood, grid, false)
            item.layoutParams = GridLayout.LayoutParams().apply {
                width = 0
                height = GridLayout.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(index % 2, 1f)
                rowSpec = GridLayout.spec(index / 2)
                setGravity(android.view.Gravity.FILL)
                if (index % 2 == 0) marginEnd = dp(5) else marginStart = dp(5)
                if (index >= 2) topMargin = dp(10)
            }
            item.findViewById<TextView>(R.id.explore_mood_title).setText(title)
            item.findViewById<TextView>(R.id.explore_mood_meta).isVisible = false
            item.findViewById<ImageView>(R.id.explore_mood_icon).setImageResource(icon)
            item.setOnClickListener { openDiscovery(category = code) }
            grid.addView(item)
        }
    }

    private fun render(state: ExploreViewModel.State) {
        val places = state.places
        find<TextView>(R.id.explore_catalog_scope).text = state.scope.regionName?.let {
            getString(R.string.home_scope_region, it)
        } ?: getString(R.string.home_scope_nationwide)
        find<View>(R.id.explore_catalog_progress).isVisible = state.loading
        find<View>(R.id.explore_retry_catalog).isVisible = state.error
        find<TextView>(R.id.explore_catalog_status).apply {
            isVisible = places.isEmpty()
            setText(when {
                state.loading -> R.string.home_catalog_loading
                state.error -> R.string.home_catalog_error
                else -> R.string.explore_catalog_empty
            })
        }
        find<View>(R.id.explore_map_section).isVisible = places.isNotEmpty()
        if (places.isNotEmpty()) find<InlineGoogleMapView>(R.id.explore_google_map).showCatalogPlaces(places)
        val container = binding.exploreTrending
        container.removeAllViews()
        places.take(2).forEachIndexed { index, place ->
            val card = layoutInflater.inflate(R.layout.explore_item_trend, container, false)
            card.clipToOutline = true
            card.updateLayoutParams<LinearLayout.LayoutParams> { if (index > 0) marginStart = dp(12) }
            TripImages.load(card.findViewById(R.id.explore_trend_image), place.imageUrl, R.drawable.bg_place_placeholder, 600)
            card.findViewById<TextView>(R.id.explore_trend_name).text = place.name
            card.findViewById<TextView>(R.id.explore_trend_meta).text = place.regionName
            card.findViewById<TextView>(R.id.explore_trend_category).text =
                com.example.travelmate.ui.map.CatalogMapData.categoryLabel(place.category)
            WeatherUi.bindBadge(card.findViewById(R.id.weather_explore_trend), place)
            card.findViewById<ImageView>(R.id.explore_trend_save).also { save ->
                bindFavorite(save, place)
                save.setOnClickListener {
                    viewModel.toggleSaved(place)
                    bindFavorite(save, place)
                }
            }
            card.setOnClickListener { startActivity(DestinationDetailActivity.catalogIntent(requireContext(), place.id)) }
            container.addView(card)
        }
    }

    private fun bindFavorite(view: ImageView, place: CatalogPlace) {
        val saved = viewModel.isSaved(place)
        view.isSelected = saved
        view.setImageResource(if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        view.contentDescription = getString(if (saved) R.string.home_cd_unfavorite else R.string.home_cd_favorite, place.name)
    }

    private fun openDiscovery(category: String? = null, query: String = "", openFilters: Boolean = false) {
        hideKeyboard()
        startActivity(DiscoveryActivity.catalogIntent(requireContext(), category, query, openFilters))
    }

    private fun openMap() {
        val state = viewModel.state.value ?: return
        if (state.places.isEmpty()) return
        hideKeyboard()
        startActivity(InteractiveMapActivity.catalogIntent(requireContext(), state.places.map { it.id }, state.scope.regionId))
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
            setOnClickListener { hideKeyboard(); binding.exploreScroll.smoothScrollTo(0, 0) }
        }
        find<View>(R.id.tab_home).setOnClickListener {
            hideKeyboard()
            if (!findNavController().popBackStack(R.id.homeFragment, false)) findNavController().navigate(R.id.homeFragment)
        }
        find<View>(R.id.tab_trips).setOnClickListener { navigateTo(R.id.tripsFragment) }
        find<View>(R.id.tab_profile).setOnClickListener { navigateTo(R.id.profileFragment) }
    }

    private fun navigateTo(id: Int) {
        hideKeyboard()
        if (findNavController().currentDestination?.id == R.id.exploreFragment) findNavController().navigate(id)
    }

    private fun hideKeyboard() {
        find<View>(R.id.explore_search).clearFocus()
        binding.exploreRoot.requestFocus()
        WindowCompat.getInsetsController(requireActivity().window, binding.exploreRoot).hide(WindowInsetsCompat.Type.ime())
    }

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private companion object {
        const val KEY_QUERY = "explore_query"
        const val KEY_SCROLL = "explore_scroll"
    }
}
