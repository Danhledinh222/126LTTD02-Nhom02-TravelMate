package com.example.travelmate.ui.explore

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.ContextThemeWrapper
import com.example.travelmate.ui.common.SignedInActivity
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.travelmate.R
import com.example.travelmate.data.remote.ExploreEditorialExperience
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.common.TabNav
import com.example.travelmate.ui.destination.CatalogDetailFormatter
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.weather.WeatherUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/** Màn hình khám phá danh mục địa điểm công khai từ máy chủ, hỗ trợ lọc theo danh mục, khu vực và phân trang. */
class DiscoveryActivity : SignedInActivity() {
    private val viewModel: DiscoveryViewModel by viewModels()

    private lateinit var root: View
    private lateinit var scroll: NestedScrollView
    private lateinit var search: AppCompatEditText

    private var filterDraft: DiscoveryFilterDialogDraft? = null
    private var filterDialog: AlertDialog? = null
    private var filterDialogContent: View? = null
    private var pendingOpenFiltersRunnable: Runnable? = null

    private var suppressQueryWatcher = false
    private var renderedPlaces: List<CatalogPlace> = emptyList()
    private var expandedSuggestions = false
    private var lastCriteria: DiscoveryCatalogSearch.Criteria? = null
    private var activeRegion: DiscoveryRegion? = null
    private var pendingScrollY: Int? = null

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        TabNav.install(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContentView(R.layout.discovery_activity)

        root = findViewById(R.id.discovery_root)
        scroll = findViewById(R.id.discovery_scroll)
        search = findViewById(R.id.discovery_search)

        configureInsets()
        configureNavigation()
        bindControls()

        filterDraft = DiscoveryFilterDialogDraft.fromBundle(savedInstanceState?.getBundle(KEY_FILTER_DIALOG))

        val initialCategory = if (savedInstanceState != null) {
            DiscoveryCategory.fromCode(savedInstanceState.getString(KEY_CATEGORY_CODE))
        } else {
            resolveLaunchCategory(intent)
        }
        val initialQuery = savedInstanceState?.getString(EXTRA_QUERY)
            ?: intent.getStringExtra(EXTRA_QUERY).orEmpty()
        val hasSavedRegion = savedInstanceState?.getBoolean(KEY_HAS_SAVED_REGION, false) == true
        val savedRegion = if (hasSavedRegion) {
            savedInstanceState?.getString(KEY_REGION_ID)?.takeIf { it.isNotBlank() }?.let { id ->
                DiscoveryRegion(id, savedInstanceState.getString(KEY_REGION_NAME)?.takeIf { it.isNotBlank() })
            }
        } else {
            null
        }

        setSearchTextQuietly(initialQuery)
        search.setSelection(search.text?.length ?: 0)

        viewModel.initializeIfNeeded(
            category = initialCategory,
            query = initialQuery,
            savedRegion = savedRegion,
            useSavedRegion = hasSavedRegion,
            minStars = savedInstanceState?.getInt(KEY_MIN_STARS)?.takeIf { it in 1..5 },
            sort = DiscoverySort.fromCode(savedInstanceState?.getString(KEY_SORT))
        )

        observeState()

        if (filterDraft != null || (savedInstanceState == null && intent.getBooleanExtra(EXTRA_OPEN_FILTERS, false))) {
            scheduleOpenFilters()
        }
        expandedSuggestions = savedInstanceState?.getBoolean(KEY_EXPANDED_SUGGESTIONS) == true
        pendingScrollY = savedInstanceState?.getInt(KEY_SCROLL)?.takeIf { it > 0 }
        root.requestFocus()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                    hideKeyboard()
                } else {
                    returnBack()
                }
            }
        })
    }

    override fun onSignedInResume() {
        val save = findViewById<ImageView>(R.id.discovery_place_save)
        val featuredPlace = viewModel.searchState.value?.places?.firstOrNull()
        if (save != null && featuredPlace != null) {
            updatePlaceSave(save, featuredPlace)
        }
    }

    override fun onSignedInNewIntent(intent: Intent) {
        setIntent(intent)
        clearFilterDialog()
        val category = resolveLaunchCategory(intent)
        val query = intent.getStringExtra(EXTRA_QUERY).orEmpty()
        setSearchTextQuietly(query)
        search.setSelection(search.text?.length ?: 0)
        viewModel.applyLaunch(category, query)
        hideKeyboard()
        scroll.scrollTo(0, 0)
        if (intent.getBooleanExtra(EXTRA_OPEN_FILTERS, false)) {
            scheduleOpenFilters()
        }
    }

    private fun bindControls() {
        var previousQuery = search.text?.toString().orEmpty()
        search.doAfterTextChanged { editable ->
            val currentText = editable?.toString().orEmpty()
            val changed = previousQuery != currentText
            previousQuery = currentText
            findViewById<View>(R.id.discovery_clear_query).isVisible = currentText.isNotEmpty()
            if (!suppressQueryWatcher && changed) {
                viewModel.updateQuery(currentText, debounce = true)
            }
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                viewModel.updateQuery(search.text?.toString().orEmpty(), debounce = false)
                true
            } else {
                false
            }
        }

        findViewById<View>(R.id.discovery_clear_query).setOnClickListener {
            setSearchTextQuietly("")
            viewModel.updateQuery("", debounce = false)
        }
        findViewById<View>(R.id.discovery_filter).setOnClickListener { showFilters() }
        findViewById<View>(R.id.discovery_scope).setOnClickListener { showFilters() }
        findViewById<View>(R.id.discovery_reset_filters).setOnClickListener { viewModel.resetFilters() }
        findViewById<View>(R.id.discovery_reset).setOnClickListener {
            setSearchTextQuietly("")
            viewModel.resetAll()
        }
        findViewById<View>(R.id.discovery_retry).setOnClickListener { viewModel.retry() }
        findViewById<View>(R.id.discovery_see_all).setOnClickListener {
            expandedSuggestions = true
            viewModel.searchState.value?.let(::renderSearchState)
        }
        findViewById<View>(R.id.discovery_load_more_button).setOnClickListener {
            val state = viewModel.searchState.value ?: return@setOnClickListener
            if (state.status == DiscoveryCatalogSearch.Status.ERROR) {
                viewModel.retry()
            } else {
                viewModel.loadNextPage()
            }
        }
        findViewById<View>(R.id.discovery_map).setOnClickListener {
            val state = viewModel.searchState.value ?: return@setOnClickListener
            if (state.places.isNotEmpty()) openMap(state.criteria)
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.searchState.collect { state ->
                        if (state != null) renderSearchState(state)
                    }
                }
                launch { viewModel.experiences.collect(::renderExperiences) }
                launch {
                    viewModel.regionsState.collect { regionsState ->
                        updateScopeDisplay(viewModel.searchState.value?.criteria, regionsState.regions)
                        updateActiveSummary(viewModel.searchState.value?.criteria, regionsState.regions)
                        bindFilterDialogRegions(regionsState)
                    }
                }
            }
        }
    }

    private fun renderExperiences(entries: List<ExploreEditorialExperience>) {
        val row = findViewById<LinearLayout>(R.id.discovery_experience_list)
        row.removeAllViews()
        row.isVisible = entries.isNotEmpty()
        findViewById<View>(R.id.discovery_experiences_heading).isVisible = row.isVisible
        entries.take(3).forEachIndexed { index, entry ->
            val tile = layoutInflater.inflate(R.layout.discovery_item_experience, row, false)
            if (index > 0) tile.updateLayoutParams<LinearLayout.LayoutParams> { marginStart = dp(6) }
            tile.findViewById<TextView>(R.id.discovery_experience_title).text = entry.title
            tile.findViewById<TextView>(R.id.discovery_experience_place).text = entry.place.name
            TripImages.load(tile.findViewById(R.id.discovery_experience_image), entry.place.imageUrl, R.drawable.bg_place_placeholder, 160)
            tile.setOnClickListener { openDetail(entry.place) }
            row.addView(tile)
        }
    }

    private fun renderSearchState(state: DiscoveryCatalogSearch.State) {
        val criteria = state.criteria
        if (lastCriteria != null && lastCriteria != criteria) expandedSuggestions = false
        lastCriteria = criteria
        activeRegion = criteria.region

        bindCategoryHeader(criteria.category)
        renderCategoryChips(criteria.category)

        val regions = viewModel.regionsState.value.regions
        updateScopeDisplay(criteria, regions)
        updateActiveSummary(criteria, regions)

        val queryText = search.text?.toString().orEmpty()
        findViewById<View>(R.id.discovery_clear_query).isVisible = queryText.isNotEmpty()
        findViewById<View>(R.id.discovery_reset_filters).apply {
            val hasFilters = criteria.category != null || criteria.region != null || criteria.hasRatingCriteria
            isEnabled = hasFilters
            isVisible = hasFilters
        }

        val resultCountView = findViewById<TextView>(R.id.discovery_result_count)
        resultCountView.text = when {
            state.places.isEmpty() && state.status == DiscoveryCatalogSearch.Status.LOADING ->
                getString(R.string.discovery_loading_count)
            state.places.isEmpty() && state.status == DiscoveryCatalogSearch.Status.ERROR ->
                getString(R.string.discovery_error_count)
            state.nextPage != null ->
                getString(R.string.discovery_loaded_count_more, state.places.size)
            else ->
                getString(R.string.discovery_loaded_count, state.places.size)
        }

        val loadingView = findViewById<View>(R.id.discovery_loading)
        val errorView = findViewById<View>(R.id.discovery_error)
        val emptyView = findViewById<View>(R.id.discovery_empty)
        val featuredHeading = findViewById<View>(R.id.discovery_featured_heading)
        val featuredContainer = findViewById<FrameLayout>(R.id.discovery_featured_container)
        val recommendationHeading = findViewById<View>(R.id.discovery_recommendation_heading)
        val recommendations = findViewById<LinearLayout>(R.id.discovery_recommendations)
        val paginationFooter = findViewById<View>(R.id.discovery_pagination_footer)

        val places = state.places
        val mapView = findViewById<View>(R.id.discovery_map)
        val hasMappablePlaces = places.any {
            CatalogDetailFormatter.hasValidCoordinates(it.latitude, it.longitude)
        }
        mapView.isEnabled = hasMappablePlaces
        mapView.alpha = if (hasMappablePlaces) 1f else 0.4f

        if (places.isEmpty()) {
            renderPlacesList(places, featuredContainer, recommendations)

            featuredHeading.isVisible = false
            featuredContainer.isVisible = false
            recommendationHeading.isVisible = false
            recommendations.isVisible = false
            paginationFooter.isVisible = false

            loadingView.isVisible = state.status == DiscoveryCatalogSearch.Status.LOADING
            errorView.isVisible = state.status == DiscoveryCatalogSearch.Status.ERROR
            emptyView.isVisible = state.status == DiscoveryCatalogSearch.Status.READY
            return
        }

        loadingView.isVisible = false
        errorView.isVisible = false
        emptyView.isVisible = false
        featuredHeading.isVisible = true
        featuredContainer.isVisible = true

        val showAll = expandedSuggestions || criteria.category == null || criteria.query.isNotBlank() || criteria.hasRatingCriteria
        val displayed = if (showAll) places else places.take(SUGGESTION_PREVIEW_COUNT + 1)
        renderPlacesList(displayed, featuredContainer, recommendations)
        findViewById<View>(R.id.discovery_see_all).isVisible = !showAll && places.size > displayed.size

        val hasRecommendations = displayed.size > 1
        recommendationHeading.isVisible = hasRecommendations
        recommendations.isVisible = hasRecommendations

        if (showAll || places.size <= displayed.size) bindPaginationFooter(state) else paginationFooter.isVisible = false

        pendingScrollY?.let { targetY ->
            pendingScrollY = null
            scroll.post { scroll.scrollTo(0, targetY) }
        }
    }

    private fun renderPlacesList(
        places: List<CatalogPlace>,
        featuredContainer: FrameLayout,
        recommendations: LinearLayout
    ) {
        if (places.isEmpty()) {
            renderedPlaces = emptyList()
            featuredContainer.removeAllViews()
            recommendations.removeAllViews()
            return
        }
        val retained = retainedPlaceCount(renderedPlaces, places)
        if (retained == places.size) return
        if (retained == 0) {
            featuredContainer.removeAllViews()
            recommendations.removeAllViews()
            bindFeaturedCard(places.first(), featuredContainer)
        }
        for (index in maxOf(1, retained) until places.size) {
            recommendations.addView(createRecommendationRow(places[index], recommendations))
        }
        renderedPlaces = places.toList()
    }

    private fun bindFeaturedCard(place: CatalogPlace, container: FrameLayout) {
        val card = layoutInflater.inflate(R.layout.discovery_feature_card, container, false)
        card.clipToOutline = true
        val image = card.findViewById<ImageView>(R.id.discovery_place_image)
        image.contentDescription = place.name
        TripImages.load(image, place.imageUrl, R.drawable.bg_place_placeholder, 900)

        card.findViewById<TextView>(R.id.discovery_match).text = (place.categoryName ?: categoryLabel(place.category))
        card.findViewById<TextView>(R.id.discovery_place_name).text = place.name
        card.findViewById<TextView>(R.id.discovery_place_location).text = place.regionName
        card.findViewById<TextView>(R.id.discovery_place_type).text = place.description

        WeatherUi.bindBadge(card.findViewById(R.id.weather_discovery_featured), place)

        val save = card.findViewById<ImageView>(R.id.discovery_place_save)
        updatePlaceSave(save, place)
        save.setOnClickListener {
            toggleSaved(place)
            updatePlaceSave(save, place)
        }
        card.contentDescription = place.name
        card.setOnClickListener { openDetail(place) }
        container.addView(card)
    }

    private fun createRecommendationRow(place: CatalogPlace, parent: LinearLayout): View {
        val row = layoutInflater.inflate(R.layout.discovery_recommendation_card, parent, false)
        row.clipToOutline = true
        val image = row.findViewById<ImageView>(R.id.recommendation_image)
        image.contentDescription = place.name
        TripImages.load(image, place.imageUrl, R.drawable.bg_place_placeholder, 600)

        row.findViewById<TextView>(R.id.recommendation_name).text = place.name
        row.findViewById<TextView>(R.id.recommendation_location).text = place.regionName
        row.findViewById<TextView>(R.id.recommendation_type).text = place.description
        row.findViewById<TextView>(R.id.recommendation_category).text = (place.categoryName ?: categoryLabel(place.category))
        row.contentDescription = "${place.name}, ${place.regionName}"
        row.setOnClickListener { openDetail(place) }
        return row
    }

    private fun bindPaginationFooter(state: DiscoveryCatalogSearch.State) {
        val footer = findViewById<View>(R.id.discovery_pagination_footer)
        val progress = findViewById<ProgressBar>(R.id.discovery_load_more_progress)
        val statusText = findViewById<TextView>(R.id.discovery_load_more_status)
        val actionButton = findViewById<TextView>(R.id.discovery_load_more_button)

        when {
            state.status == DiscoveryCatalogSearch.Status.LOADING -> {
                footer.isVisible = true
                progress.isVisible = true
                statusText.isVisible = true
                statusText.setText(R.string.discovery_load_more_loading)
                actionButton.isVisible = false
            }
            state.status == DiscoveryCatalogSearch.Status.ERROR -> {
                footer.isVisible = true
                progress.isVisible = false
                statusText.isVisible = true
                statusText.setText(R.string.discovery_load_more_error)
                actionButton.isVisible = true
                actionButton.setText(R.string.discovery_retry)
            }
            state.nextPage != null -> {
                footer.isVisible = true
                progress.isVisible = false
                statusText.isVisible = false
                actionButton.isVisible = true
                actionButton.setText(R.string.discovery_load_more)
            }
            else -> {
                footer.isVisible = false
            }
        }
    }

    private fun bindCategoryHeader(category: DiscoveryCategory?) {
        val titleView = findViewById<TextView>(R.id.discovery_title)
        val descView = findViewById<TextView>(R.id.discovery_description)
        val iconView = findViewById<ImageView>(R.id.discovery_category_icon)
        val tipView = findViewById<TextView>(R.id.discovery_tip)

        when (category) {
            null -> {
                titleView.setText(R.string.discovery_all_title)
                descView.setText(R.string.discovery_all_description)
                iconView.setImageResource(R.drawable.ic_search)
                search.setHint(R.string.discovery_all_search_hint)
                tipView.setText(R.string.discovery_all_tip)
            }
            DiscoveryCategory.BEACH -> {
                titleView.text = getString(R.string.discovery_toolbar_title, getString(R.string.beach))
                descView.setText(R.string.discovery_cat_beach_desc)
                iconView.setImageResource(R.drawable.ic_beach)
                search.setHint(R.string.discovery_cat_beach_hint)
                tipView.setText(R.string.discovery_cat_beach_tip)
            }
            DiscoveryCategory.NATURE -> {
                titleView.text = getString(R.string.discovery_toolbar_title, getString(R.string.nature))
                descView.setText(R.string.discovery_cat_nature_desc)
                iconView.setImageResource(R.drawable.ic_mountain)
                search.setHint(R.string.discovery_cat_nature_hint)
                tipView.setText(R.string.discovery_cat_nature_tip)
            }
            DiscoveryCategory.FOOD -> {
                titleView.text = getString(R.string.discovery_toolbar_title, getString(R.string.food))
                descView.setText(R.string.discovery_cat_food_desc)
                iconView.setImageResource(R.drawable.ic_food)
                search.setHint(R.string.discovery_cat_food_hint)
                tipView.setText(R.string.discovery_cat_food_tip)
            }
            DiscoveryCategory.CULTURE -> {
                titleView.text = getString(R.string.discovery_toolbar_title, getString(R.string.culture))
                descView.setText(R.string.discovery_cat_culture_desc)
                iconView.setImageResource(R.drawable.ic_culture)
                search.setHint(R.string.discovery_cat_culture_hint)
                tipView.setText(R.string.discovery_cat_culture_tip)
            }
        }
    }

    private fun renderCategoryChips(selectedCategory: DiscoveryCategory?) {
        val container = findViewById<LinearLayout>(R.id.discovery_chips)
        container.removeAllViews()
        val options: List<Pair<DiscoveryCategory?, String>> = listOf(
            null to getString(R.string.discovery_all_filters),
            DiscoveryCategory.BEACH to getString(R.string.beach),
            DiscoveryCategory.NATURE to getString(R.string.nature),
            DiscoveryCategory.FOOD to getString(R.string.food),
            DiscoveryCategory.CULTURE to getString(R.string.culture)
        )
        options.forEach { (categoryOption, label) ->
            val chip = layoutInflater.inflate(R.layout.discovery_item_chip, container, false)
            val selected = categoryOption == selectedCategory
            chip.isSelected = selected
            chip.findViewById<ImageView>(R.id.chip_check).isVisible = selected
            chip.findViewById<TextView>(R.id.chip_text).apply {
                text = label
                setTextColor(Color.parseColor(if (selected) "#FFFFFF" else "#547777"))
            }
            chip.contentDescription = getString(
                if (selected) R.string.discovery_selected_filter else R.string.discovery_filter_label,
                label
            )
            ViewCompat.setStateDescription(
                chip,
                if (selected) getString(R.string.discovery_selected_filter, label) else null
            )
            chip.setOnClickListener {
                viewModel.selectCategory(categoryOption)
            }
            container.addView(chip)
        }
    }

    private fun updateScopeDisplay(
        criteria: DiscoveryCatalogSearch.Criteria?,
        regions: List<CatalogRegion>
    ) {
        val regionLabel = resolveRegionDisplayName(criteria?.region, regions)
        findViewById<TextView>(R.id.discovery_scope).text =
            getString(R.string.discovery_scope_value, regionLabel)
    }

    private fun updateActiveSummary(
        criteria: DiscoveryCatalogSearch.Criteria?,
        regions: List<CatalogRegion>
    ) {
        val regionLabel = resolveRegionDisplayName(criteria?.region, regions)
        val categoryLabel = criteria?.category?.let { categoryLabel(it.code) }
            ?: getString(R.string.discovery_scope_all)
        findViewById<TextView>(R.id.discovery_active_summary).text = buildList {
            add(getString(R.string.discovery_summary_format, regionLabel, categoryLabel))
            criteria?.minStars?.let { add(getString(R.string.discovery_min_stars_value, it)) }
            if (criteria?.sort == DiscoverySort.RATING) add(sortLabel(DiscoverySort.RATING))
        }.joinToString(" · ")
    }

    private fun sortLabel(sort: DiscoverySort): String = getString(when (sort) {
        DiscoverySort.NAME -> R.string.discovery_sort_name
        DiscoverySort.RATING -> R.string.discovery_sort_rating
    })

    private fun resolveRegionDisplayName(
        region: DiscoveryRegion?,
        regions: List<CatalogRegion>
    ): String {
        if (region == null) return getString(R.string.discovery_region_nationwide)
        return region.name?.takeIf { it.isNotBlank() }
            ?: regions.firstOrNull { it.id == region.id }?.name?.takeIf { it.isNotBlank() }
            ?: region.id
    }

    private fun categoryLabel(code: String): String = when (DiscoveryCategory.fromCode(code)) {
        DiscoveryCategory.BEACH -> getString(R.string.beach)
        DiscoveryCategory.NATURE -> getString(R.string.nature)
        DiscoveryCategory.FOOD -> getString(R.string.food)
        DiscoveryCategory.CULTURE -> getString(R.string.culture)
        null -> code
    }

    private fun showFilters() {
        if (filterDialog?.isShowing == true || isFinishing || isDestroyed) return
        hideKeyboard()

        val currentCriteria = viewModel.searchState.value?.criteria ?: DiscoveryCatalogSearch.Criteria()
        val draft = filterDraft ?: DiscoveryFilterDialogDraft.fromCriteria(currentCriteria).also {
            filterDraft = it
        }

        val regionsState = viewModel.regionsState.value
        if (regionsState.regions.isEmpty() && !regionsState.loading) {
            viewModel.loadRegions(forceRefresh = true)
        }

        val content = layoutInflater.inflate(R.layout.discovery_filter_dialog, null)
        filterDialogContent = content

        content.findViewById<Spinner>(R.id.filter_min_stars).bindOptions(
            listOf(getString(R.string.discovery_min_stars_any)) +
                (1..5).map { getString(R.string.discovery_min_stars_value, it) },
            draft.minStars ?: 0
        )
        content.findViewById<Spinner>(R.id.filter_sort).bindOptions(
            DiscoverySort.entries.map(::sortLabel), draft.sort.ordinal
        )

        val categoryGroup = content.findViewById<RadioGroup>(R.id.filter_category_group)
        categoryGroup.check(
            when (DiscoveryCategory.fromCode(draft.categoryCode)) {
                DiscoveryCategory.BEACH -> R.id.filter_cat_beach
                DiscoveryCategory.NATURE -> R.id.filter_cat_nature
                DiscoveryCategory.FOOD -> R.id.filter_cat_food
                DiscoveryCategory.CULTURE -> R.id.filter_cat_culture
                null -> R.id.filter_cat_all
            }
        )
        categoryGroup.setOnCheckedChangeListener { _, checkedId ->
            draft.categoryCode = when (checkedId) {
                R.id.filter_cat_beach -> DiscoveryCategory.BEACH.code
                R.id.filter_cat_nature -> DiscoveryCategory.NATURE.code
                R.id.filter_cat_food -> DiscoveryCategory.FOOD.code
                R.id.filter_cat_culture -> DiscoveryCategory.CULTURE.code
                else -> null
            }
        }

        bindFilterDialogRegions(viewModel.regionsState.value)

        filterDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.discovery_filters)
            .setView(content)
            .setNeutralButton(R.string.discovery_reset_filters) { dialog, _ ->
                dialog.dismiss()
                clearFilterDialog()
                viewModel.resetFilters()
            }
            .setPositiveButton(R.string.discovery_apply) { dialog, _ ->
                syncFilterDraftSelections()
                dialog.dismiss()
                clearFilterDialog()
                viewModel.applyFilters(draft)
            }
            .setNegativeButton(R.string.discovery_cancel) { dialog, _ ->
                dialog.dismiss()
                clearFilterDialog()
            }
            .create().also { dialog ->
                dialog.setOnCancelListener { clearFilterDialog() }
                dialog.setOnDismissListener {
                    if (filterDialog === dialog) {
                        filterDialog = null
                        filterDialogContent = null
                    }
                }
                dialog.show()
            }
    }

    private fun Spinner.bindOptions(labels: List<String>, selection: Int) {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        setSelection(selection)
    }

    private fun syncFilterDraftSelections() {
        val content = filterDialogContent ?: return
        val draft = filterDraft ?: return
        draft.minStars = content.findViewById<Spinner>(R.id.filter_min_stars).selectedItemPosition.takeIf { it in 1..5 }
        draft.sort = DiscoverySort.entries.getOrNull(content.findViewById<Spinner>(R.id.filter_sort).selectedItemPosition)
            ?: DiscoverySort.NAME
    }

    private fun bindFilterDialogRegions(regionsState: DiscoveryViewModel.RegionsState) {
        val content = filterDialogContent ?: return
        val draft = filterDraft ?: return

        val statusRow = content.findViewById<View>(R.id.filter_region_status_row)
        val progress = content.findViewById<View>(R.id.filter_region_progress)
        val statusText = content.findViewById<TextView>(R.id.filter_region_status)
        val retryView = content.findViewById<View>(R.id.filter_region_retry)
        val regionGroup = content.findViewById<RadioGroup>(R.id.filter_region_group)

        when {
            regionsState.loading -> {
                statusRow.isVisible = true
                progress.isVisible = true
                statusText.setText(R.string.discovery_filter_regions_loading)
                retryView.isVisible = false
            }
            regionsState.error && regionsState.regions.isEmpty() -> {
                statusRow.isVisible = true
                progress.isVisible = false
                statusText.setText(R.string.discovery_filter_regions_error)
                retryView.isVisible = true
                retryView.setOnClickListener { viewModel.loadRegions(forceRefresh = true) }
            }
            else -> {
                statusRow.isVisible = false
            }
        }

        regionGroup.setOnCheckedChangeListener(null)
        regionGroup.removeAllViews()

        val options = mutableListOf<DiscoveryRegion?>(null)
        regionsState.regions.forEach { options += DiscoveryRegion(it.id, it.name) }
        val draftId = draft.regionId
        if (draftId != null && regionsState.regions.none { it.id == draftId }) {
            options += DiscoveryRegion(draftId, draft.regionName)
        }

        var checkedButtonId = View.NO_ID
        val buttonToRegion = mutableMapOf<Int, DiscoveryRegion?>()
        val radioContext = ContextThemeWrapper(regionGroup.context, R.style.discovery_filter_radio_theme)
        options.forEachIndexed { index, regionOption ->
            val radioId = View.generateViewId()
            val label = resolveRegionDisplayName(regionOption, regionsState.regions)
            val button = MaterialRadioButton(radioContext).apply {
                id = radioId
                text = label
                layoutParams = RadioGroup.LayoutParams(
                    RadioGroup.LayoutParams.MATCH_PARENT,
                    RadioGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = if (index == options.lastIndex) 0 else dp(6)
                }
            }
            buttonToRegion[radioId] = regionOption
            regionGroup.addView(button)
            if (regionOption?.id == draftId) {
                checkedButtonId = radioId
            }
        }
        if (checkedButtonId != View.NO_ID) {
            regionGroup.check(checkedButtonId)
        }
        regionGroup.setOnCheckedChangeListener { _, checkedId ->
            val picked = buttonToRegion[checkedId]
            draft.regionId = picked?.id
            draft.regionName = picked?.name
        }
    }

    private fun scheduleOpenFilters() {
        cancelPendingOpenFilters()
        val runnable = Runnable {
            pendingOpenFiltersRunnable = null
            if (!isFinishing && !isDestroyed) showFilters()
        }
        pendingOpenFiltersRunnable = runnable
        root.post(runnable)
    }

    private fun cancelPendingOpenFilters() {
        pendingOpenFiltersRunnable?.let {
            root.removeCallbacks(it)
            pendingOpenFiltersRunnable = null
        }
    }

    private fun clearFilterDialog() {
        cancelPendingOpenFilters()
        filterDraft = null
        filterDialog?.let { if (it.isShowing) it.dismiss() }
        filterDialog = null
        filterDialogContent = null
    }

    private fun setSearchTextQuietly(value: String) {
        suppressQueryWatcher = true
        search.setText(value)
        suppressQueryWatcher = false
        findViewById<View>(R.id.discovery_clear_query).isVisible = value.isNotEmpty()
    }

    private fun openDetail(place: CatalogPlace) {
        hideKeyboard()
        startActivity(DestinationDetailActivity.catalogIntent(this, place.id))
    }

    private fun openMap(criteria: DiscoveryCatalogSearch.Criteria) {
        hideKeyboard()
        startActivity(InteractiveMapActivity.catalogBrowseIntent(this, criteria.region?.id,
            criteria.category?.code, criteria.query, criteria.minStars, criteria.sort.code))
    }

    private fun toggleSaved(place: CatalogPlace) {
        val saved = viewModel.toggleFavorite(place)
        message(getString(if (saved) R.string.discovery_saved else R.string.discovery_unsaved))
    }

    private fun updatePlaceSave(view: ImageView, place: CatalogPlace) {
        val saved = viewModel.isFavorite(place)
        view.setImageResource(if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        view.isSelected = saved
        view.contentDescription = getString(
            if (saved) R.string.discovery_saved_place else R.string.discovery_save_place,
            place.name
        )
    }

    private fun configureInsets() {
        val toolbar = findViewById<View>(R.id.discovery_toolbar)
        val nav = findViewById<View>(R.id.bottom_navigation)
        val toolbarHeight = dp(60 * resources.configuration.fontScale.coerceAtLeast(1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, 0, safe.right, if (keyboard) ime.bottom else 0)
            toolbar.updateLayoutParams { height = toolbarHeight + safe.top }
            toolbar.setPadding(dp(18), safe.top, dp(18), 0)
            nav.visibility = if (keyboard) View.GONE else View.VISIBLE
            nav.updateLayoutParams { height = dp(68) + safe.bottom }
            nav.setPadding(dp(12), 0, dp(12), safe.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun configureNavigation() {
        findViewById<View>(R.id.discovery_back).setOnClickListener { returnBack() }
        val homeIcon = findViewById<ImageView>(R.id.tab_home_icon)
        homeIcon.background = null
        homeIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.nav_inactive))
        findViewById<TextView>(R.id.tab_home_text).apply {
            setTextColor(ContextCompat.getColor(this@DiscoveryActivity, R.color.nav_inactive))
            typeface = ResourcesCompat.getFont(this@DiscoveryActivity, R.font.inter_regular)
        }
        findViewById<ImageView>(R.id.tab_explore_icon).apply {
            setBackgroundResource(R.drawable.bg_nav_active)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        findViewById<TextView>(R.id.tab_explore_text).apply {
            setTextColor(ContextCompat.getColor(this@DiscoveryActivity, R.color.primary))
            typeface = ResourcesCompat.getFont(this@DiscoveryActivity, R.font.inter_bold)
        }
        findViewById<View>(R.id.tab_home).isSelected = false
        findViewById<View>(R.id.tab_explore).isSelected = true
        findViewById<View>(R.id.tab_home).setOnClickListener { openHome() }
        findViewById<View>(R.id.tab_explore).setOnClickListener {
            startActivity(MainActivity.exploreIntent(this))
            finish()
        }
        findViewById<View>(R.id.tab_trips).setOnClickListener {
            startActivity(MainActivity.tripsIntent(this))
            finish()
        }
        findViewById<View>(R.id.tab_profile).setOnClickListener {
            startActivity(MainActivity.profileIntent(this))
            finish()
        }
    }

    private fun openHome() {
        hideKeyboard()
        TabNav.openTab(this, MainActivity::class.java, finishCurrent = true)
    }

    private fun returnBack() {
        if (isTaskRoot) openHome() else finish()
    }

    private fun hideKeyboard() {
        search.clearFocus()
        root.requestFocus()
        WindowCompat.getInsetsController(window, root).hide(WindowInsetsCompat.Type.ime())
    }

    private fun message(text: String) {
        Snackbar.make(root, text, Snackbar.LENGTH_SHORT)
            .setAnchorView(findViewById<View>(R.id.bottom_navigation).takeIf { it.isVisible })
            .setBackgroundTint(Color.parseColor("#173F43"))
            .setTextColor(Color.WHITE)
            .show()
    }

    override fun onDestroy() {
        cancelPendingOpenFilters()
        // Đóng các cửa sổ của Activity cũ mà không bỏ bản nháp đã lưu nhưng chưa áp dụng.
        filterDialog?.setOnCancelListener(null)
        filterDialog?.setOnDismissListener(null)
        filterDialog?.dismiss()
        filterDialog = null
        filterDialogContent = null
        super.onDestroy()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        syncFilterDraftSelections()
        filterDraft?.let { outState.putBundle(KEY_FILTER_DIALOG, it.toBundle()) }
        val criteria = viewModel.searchState.value?.criteria
        outState.putString(KEY_CATEGORY_CODE, criteria?.category?.code)
        outState.putBoolean(KEY_HAS_SAVED_REGION, true)
        outState.putString(KEY_REGION_ID, criteria?.region?.id)
        outState.putString(KEY_REGION_NAME, criteria?.region?.name)
        outState.putInt(KEY_MIN_STARS, criteria?.minStars ?: 0)
        outState.putString(KEY_SORT, criteria?.sort?.code)
        outState.putString(EXTRA_QUERY, search.text?.toString().orEmpty())
        outState.putInt(KEY_SCROLL, scroll.scrollY)
        outState.putBoolean(KEY_EXPANDED_SUGGESTIONS, expandedSuggestions)
    }

    private fun dp(value: Int) = dp(value.toFloat())
    private fun dp(value: Float) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_CATEGORY = "discovery_category"
        const val EXTRA_QUERY = "discovery_query"
        const val EXTRA_ALL_CATEGORIES = "all_categories"
        const val EXTRA_OPEN_FILTERS = "open_filters"

        private const val EXTRA_CATALOG_CATEGORY = "discovery_catalog_category"
        private const val KEY_CATEGORY_CODE = "discovery_category_code"
        private const val KEY_HAS_SAVED_REGION = "discovery_has_saved_region"
        private const val KEY_MIN_STARS = "discovery_min_stars"
        private const val KEY_SORT = "discovery_sort"
        private const val KEY_REGION_ID = "discovery_region_id"
        private const val KEY_REGION_NAME = "discovery_region_name"
        private const val KEY_FILTER_DIALOG = "discovery_filter_dialog_draft"
        private const val KEY_SCROLL = "discovery_scroll_position"
        private const val KEY_EXPANDED_SUGGESTIONS = "discovery_expanded_suggestions"
        private const val SUGGESTION_PREVIEW_COUNT = 3

        fun intent(context: Context, category: Int, query: String = ""): Intent =
            Intent(context, DiscoveryActivity::class.java)
                .putExtra(EXTRA_CATEGORY, category)
                .putExtra(EXTRA_QUERY, query)

        fun catalogIntent(
            context: Context,
            category: String? = null,
            query: String = "",
            openFilters: Boolean = false
        ): Intent {
            val resolved = DiscoveryCategory.fromCode(category)
            return Intent(context, DiscoveryActivity::class.java).apply {
                putExtra(EXTRA_ALL_CATEGORIES, resolved == null)
                putExtra(EXTRA_QUERY, query)
                putExtra(EXTRA_OPEN_FILTERS, openFilters)
                if (resolved != null) {
                    putExtra(EXTRA_CATALOG_CATEGORY, resolved.code)
                    putExtra(EXTRA_CATEGORY, resolved.ordinal)
                }
            }
        }

        internal fun retainedPlaceCount(rendered: List<CatalogPlace>, next: List<CatalogPlace>): Int =
            if (rendered.isNotEmpty() && next.size >= rendered.size && next.subList(0, rendered.size) == rendered) {
                rendered.size
            } else {
                0
            }

        internal fun resolveLaunchCategory(intent: Intent): DiscoveryCategory? =
            DiscoveryCategory.fromLaunch(
                allCategories = intent.getBooleanExtra(EXTRA_ALL_CATEGORIES, false),
                catalogCode = intent.getStringExtra(EXTRA_CATALOG_CATEGORY),
                legacyIndex = intent.getIntExtra(EXTRA_CATEGORY, 0)
            )
    }
}
