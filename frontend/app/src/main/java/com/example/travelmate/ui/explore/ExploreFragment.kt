package com.example.travelmate.ui.explore

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.travelmate.R
import com.example.travelmate.ui.common.BaseFragment
import com.example.travelmate.databinding.FragmentExploreBinding
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.data.local.seed.DiscoveryCatalog
import com.example.travelmate.domain.model.DiscoveryPlace
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.weather.WeatherUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

class ExploreFragment : BaseFragment<FragmentExploreBinding>(FragmentExploreBinding::inflate) {
    private val viewModel: ExploreViewModel by viewModels()

    private fun <T : View> find(id: Int): T = binding.root.findViewById(id)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (savedInstanceState != null) {
            val mood = savedInstanceState.getInt(KEY_MOOD, -1)
            if (mood != -1) viewModel.setSelectedMood(mood)
            val query = savedInstanceState.getString(KEY_QUERY).orEmpty()
            if (query.isNotEmpty()) viewModel.setSearchQuery(query)
            val scrollY = savedInstanceState.getInt(KEY_SCROLL, 0)
            if (scrollY > 0) viewModel.setScrollY(scrollY)
        }

        configureInsets()
        markHeadings(binding.exploreRoot)
        configureNavigation()
        bindMoods()
        bindTrending()
        bindEvents()

        val search = find<androidx.appcompat.widget.AppCompatEditText>(R.id.explore_search)
        val initialQuery = savedInstanceState?.getString(KEY_QUERY) ?: viewModel.searchQuery.value.orEmpty()
        if (initialQuery.isNotEmpty()) {
            search.setText(initialQuery)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                viewModel.setSearchQuery(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                val query = search.text.toString().trim()
                openDiscoverySearch(query)
                true
            } else false
        }

        find<View>(R.id.explore_filter).setOnClickListener {
            openDiscoverySearch(search.text.toString().trim(), openFilters = true)
        }
        binding.exploreMore.setOnClickListener { showCategories() }
        find<View>(R.id.explore_map).apply { clipToOutline = true; setOnClickListener { openMap() } }
        find<View>(R.id.explore_open_map).setOnClickListener { openMap() }
        find<View>(R.id.explore_season).apply { clipToOutline = true; setOnClickListener { showCollection() } }
        find<View>(R.id.explore_collections).setOnClickListener { showCollection() }
        binding.exploreCalendar.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.explore_calendar)
                .setItems(viewModel.events.map { "${getString(it.day)} ${getString(it.month)} · ${getString(it.title)}" }.toTypedArray()) { _, index -> showEvent(viewModel.events[index]) }
                .setNegativeButton(R.string.discovery_close, null).show()
        }

        binding.exploreScroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, _ ->
            viewModel.setScrollY(y)
            val header = find<View>(R.id.explore_header)
            val pastHeader = y >= header.height
            binding.exploreRoot.setBackgroundColor(color(if (pastHeader) R.color.background else R.color.primary))
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, binding.exploreRoot).isAppearanceLightStatusBars = pastHeader
            }
        })

        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, binding.exploreRoot).isAppearanceLightStatusBars = false
        }
        val root = binding.exploreRoot
        root.requestFocus()
        root.post {
            if (isBindingAvailable) activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = false
            }
        }

        val scrollTarget = savedInstanceState?.getInt(KEY_SCROLL) ?: viewModel.getScrollY()
        if (scrollTarget > 0) {
            val scroll = binding.exploreScroll
            scroll.post { if (isBindingAvailable) scroll.scrollTo(0, scrollTarget) }
        }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (ViewCompat.getRootWindowInsets(binding.exploreRoot)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                    hideKeyboard()
                    return
                }
                val navController = findNavController()
                if (!navController.popBackStack()) {
                    if (!navController.popBackStack(R.id.homeFragment, false)) {
                        navController.navigate(R.id.homeFragment)
                    }
                }
            }
        })

        viewModel.savedStates.observe(viewLifecycleOwner) { savedMap ->
            listOf(R.id.explore_save_dalat to "da_lat", R.id.explore_save_anbang to "an_bang").forEach { (viewId, placeId) ->
                binding.root.findViewById<ImageView>(viewId)?.let { heart ->
                    val place = viewModel.places.firstOrNull { it.id == placeId } ?: return@let
                    val saved = savedMap[placeId] ?: viewModel.isSaved(placeId)
                    heart.isSelected = saved
                    heart.setImageResource(if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
                    heart.contentDescription = getString(
                        if (saved) R.string.discovery_saved_place else R.string.discovery_save_place,
                        place.name
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSaves()
    }

    private fun configureInsets() {
        val header = binding.root.findViewById<View>(R.id.explore_header)
        val nav = binding.root.findViewById<View>(R.id.bottom_navigation)
        ViewCompat.setOnApplyWindowInsetsListener(binding.exploreRoot) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, if (keyboard) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0)
            header?.setPadding(0, 0, 0, 0)
            nav.visibility = if (keyboard) View.GONE else View.VISIBLE
            val barHeight = dp(68f * resources.configuration.fontScale.coerceAtLeast(1f))
            nav.updateLayoutParams { height = barHeight + safe.bottom }
            nav.setPadding(dp(12), 0, dp(12), safe.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.exploreRoot)
    }

    private fun markHeadings(view: View) {
        if (view is TextView && view.text.toString() in listOf(
                getString(R.string.explore_title), getString(R.string.explore_mood_title),
                getString(R.string.explore_nearby_title), getString(R.string.explore_season_title),
                getString(R.string.explore_trending_title), getString(R.string.explore_events_title))) {
            ViewCompat.setAccessibilityHeading(view, true)
        }
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) markHeadings(view.getChildAt(i))
        }
    }

    private fun configureNavigation() {
        binding.root.findViewById<ImageView>(R.id.tab_home_icon).apply {
            background = null
            imageTintList = ColorStateList.valueOf(color(R.color.nav_inactive))
        }
        binding.root.findViewById<TextView>(R.id.tab_home_text).apply {
            setTextColor(color(R.color.nav_inactive))
            typeface = ResourcesCompat.getFont(requireContext(), R.font.inter_regular)
        }
        binding.root.findViewById<ImageView>(R.id.tab_explore_icon).apply {
            setBackgroundResource(R.drawable.bg_nav_active)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        binding.root.findViewById<TextView>(R.id.tab_explore_text).apply {
            setTextColor(color(R.color.primary))
            typeface = ResourcesCompat.getFont(requireContext(), R.font.inter_bold)
        }
        binding.root.findViewById<View>(R.id.tab_home).isSelected = false
        binding.root.findViewById<View>(R.id.tab_explore).apply {
            isSelected = true
            setOnClickListener { hideKeyboard(); binding.exploreScroll.smoothScrollTo(0, 0) }
        }
        binding.root.findViewById<View>(R.id.tab_home).setOnClickListener { openHome() }
        binding.root.findViewById<View>(R.id.tab_trips).setOnClickListener {
            hideKeyboard()
            val navController = findNavController()
            if (navController.currentDestination?.id != R.id.tripsFragment) {
                navController.navigate(R.id.tripsFragment)
            }
        }
        binding.root.findViewById<View>(R.id.tab_profile).setOnClickListener {
            hideKeyboard()
            val navController = findNavController()
            if (navController.currentDestination?.id != R.id.profileFragment) {
                navController.navigate(R.id.profileFragment)
            }
        }
    }

    private fun bindMoods() {
        val container = binding.exploreMoods
        container.removeAllViews()
        val currentMood = viewModel.selectedMood.value ?: -1
        viewModel.moods.forEachIndexed { index, mood ->
            val item = layoutInflater.inflate(R.layout.explore_item_mood, container, false)
            item.id = mood.id
            item.layoutParams = android.widget.GridLayout.LayoutParams().apply {
                width = 0
                height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = android.widget.GridLayout.spec(index % 2, 1f)
                rowSpec = android.widget.GridLayout.spec(index / 2)
                setGravity(android.view.Gravity.FILL)
                if (index % 2 == 0) marginEnd = dp(5) else marginStart = dp(5)
                if (index >= 2) topMargin = dp(10)
            }
            item.isSelected = currentMood == index
            item.findViewById<TextView>(R.id.explore_mood_title).setText(mood.title)
            item.findViewById<TextView>(R.id.explore_mood_meta).setText(mood.meta)
            item.findViewById<ImageView>(R.id.explore_mood_icon).apply {
                setImageResource(mood.icon)
                imageTintList = ColorStateList.valueOf(color(R.color.primary))
            }
            item.findViewById<View>(R.id.explore_mood_icon_container).background = GradientDrawable().apply {
                setColor(Color.parseColor(mood.fill)); cornerRadius = dp(13).toFloat()
            }
            item.setOnClickListener {
                viewModel.setSelectedMood(index)
                for (i in 0 until container.childCount) container.getChildAt(i).isSelected = i == index
                openCategory(mood.category)
            }
            container.addView(item)
        }
    }

    private fun bindTrending() {
        val container = binding.exploreTrending
        container.removeAllViews()
        viewModel.trends.forEachIndexed { index, trend ->
            val place = viewModel.places.first { it.id == trend.place }
            val card = layoutInflater.inflate(R.layout.explore_item_trend, container, false)
            card.clipToOutline = true
            card.updateLayoutParams<LinearLayout.LayoutParams> { if (index > 0) marginStart = dp(12) }
            card.findViewById<ImageView>(R.id.explore_trend_image).setImageResource(trend.image)
            card.findViewById<TextView>(R.id.explore_trend_name).setText(trend.title)
            card.findViewById<TextView>(R.id.explore_trend_meta).setText(trend.meta)
            val spec = com.example.travelmate.data.repository.DestinationRepository.from(requireContext())
                .resolveDiscoverySpec(
                    place,
                    DiscoveryCatalog.categories.first { category -> category.places.any { it.id == place.id } }.title
                )
            WeatherUi.bindBadge(card.findViewById<TextView>(R.id.weather_explore_trend), spec)
            card.findViewById<ImageView>(R.id.explore_trend_save).apply {
                id = trend.saveId
                tag = place.id
                setOnClickListener {
                    val saved = viewModel.toggleSave(place.id)
                    message(getString(if (saved) R.string.discovery_saved else R.string.discovery_unsaved))
                }
            }
            card.setOnClickListener { showPlace(place, trend.image) }
            container.addView(card)
        }
    }

    private fun bindEvents() {
        val container = binding.exploreEvents
        container.removeAllViews()
        viewModel.events.forEachIndexed { index, event ->
            val row = layoutInflater.inflate(R.layout.explore_item_event, container, false)
            row.clipToOutline = true
            row.updateLayoutParams<LinearLayout.LayoutParams> { if (index > 0) topMargin = dp(10) }
            row.findViewById<ImageView>(R.id.explore_event_image).setImageResource(event.image)
            row.findViewById<TextView>(R.id.explore_event_day).text = "—"
            row.findViewById<TextView>(R.id.explore_event_month).text = "Tham khảo"
            row.findViewById<TextView>(R.id.explore_event_title).setText(event.title)
            row.findViewById<TextView>(R.id.explore_event_meta).setText(event.meta)
            row.findViewById<TextView>(R.id.explore_event_price).setText(event.price)
            row.setOnClickListener { showEvent(event) }
            container.addView(row)
        }
    }

    private fun showCategories() {
        hideKeyboard()
        MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.discovery_category_picker)
            .setItems(DiscoveryCatalog.categories.map { it.title }.toTypedArray()) { _, index -> openCategory(index) }
            .setNegativeButton(R.string.discovery_close, null).show()
    }

    private fun showCollection() {
        openDetail(DestinationCatalog.ID_MIEN_TRUNG)
    }

    private fun showEvent(event: ExploreEvent) {
        openDetail(event.place)
    }

    private fun openDetail(id: String) {
        hideKeyboard()
        startActivity(DestinationDetailActivity.intent(requireContext(), id))
    }

    private fun showPlace(place: DiscoveryPlace, image: Int = place.image) {
        openDetail(place.id)
    }

    private fun openDiscoverySearch(query: String, openFilters: Boolean = false) {
        hideKeyboard()
        val category = viewModel.inferCategory(query)
        startActivity(DiscoveryActivity.intent(requireContext(), category, query).apply {
            putExtra(DiscoveryActivity.EXTRA_ALL_CATEGORIES, true)
            if (openFilters) putExtra(DiscoveryActivity.EXTRA_OPEN_FILTERS, true)
        })
    }

    private fun openCategory(category: Int, query: String = "") {
        hideKeyboard()
        startActivity(DiscoveryActivity.intent(requireContext(), category, query))
    }

    private fun openMap(place: DiscoveryPlace? = null) {
        hideKeyboard()
        if (place == null) {
            startActivity(InteractiveMapActivity.areaIntent(requireContext(), "da_nang"))
        } else {
            startActivity(InteractiveMapActivity.placeIntent(requireContext(), place.id))
        }
    }

    private fun openHome() {
        hideKeyboard()
        val navController = findNavController()
        if (!navController.popBackStack(R.id.homeFragment, false)) {
            navController.navigate(R.id.homeFragment)
        }
    }

    private fun hideKeyboard() {
        if (isBindingAvailable) {
            find<View>(R.id.explore_search).clearFocus()
            binding.exploreRoot.requestFocus()
            activity?.let {
                WindowCompat.getInsetsController(it.window, binding.exploreRoot).hide(WindowInsetsCompat.Type.ime())
            }
        }
    }

    private fun message(text: String) {
        if (isBindingAvailable) {
            Snackbar.make(binding.exploreRoot, text, Snackbar.LENGTH_SHORT)
                .setAnchorView(binding.root.findViewById<View>(R.id.bottom_navigation).takeIf { it.visibility == View.VISIBLE })
                .setBackgroundTint(color(R.color.text_primary)).setTextColor(Color.WHITE).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_MOOD, viewModel.selectedMood.value ?: -1)
        if (isBindingAvailable) {
            val search = find<androidx.appcompat.widget.AppCompatEditText>(R.id.explore_search)
            outState.putString(KEY_QUERY, search.text.toString())
            outState.putInt(KEY_SCROLL, binding.exploreScroll.scrollY)
        }
    }

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)
    private fun dp(value: Int) = dp(value.toFloat())
    private fun dp(value: Float) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        private const val KEY_MOOD = "explore_mood"
        private const val KEY_QUERY = "explore_query"
        private const val KEY_SCROLL = "explore_scroll"
    }
}
