package com.example.travelmate.explore.ui

import com.example.travelmate.MainActivity
import com.example.travelmate.R
import com.example.travelmate.auth.data.AuthStore
import com.example.travelmate.auth.ui.AuthActivity
import com.example.travelmate.common.ui.TabNav
import com.example.travelmate.destination.data.DestinationCatalog
import com.example.travelmate.destination.ui.DestinationAdapters
import com.example.travelmate.destination.ui.DestinationDetailActivity
import com.example.travelmate.explore.data.DiscoveryCatalog
import com.example.travelmate.explore.model.DiscoveryExperience
import com.example.travelmate.explore.model.DiscoveryFilters
import com.example.travelmate.explore.model.DiscoveryPlace
import com.example.travelmate.explore.model.DiscoverySort
import com.example.travelmate.map.ui.InteractiveMapActivity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import com.example.travelmate.weather.ui.WeatherUi
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

/** Một mẫu khám phá cho mọi sở thích; các địa điểm luôn lấy từ danh mục đã chọn. */
class DiscoveryActivity : AppCompatActivity() {
    private lateinit var root: View
    private lateinit var scroll: NestedScrollView
    private lateinit var search: AppCompatEditText
    private var categoryIndex = 0
    private var filters = DiscoveryFilters()
    private var filterDraft: DiscoveryFilterDialogDraft? = null
    private var filterDialog: androidx.appcompat.app.AlertDialog? = null
    private var categoryDialog: androidx.appcompat.app.AlertDialog? = null
    private var pendingOpenFiltersRunnable: Runnable? = null
    private var allCategories = false
    private var showAll = false
    private var changingCategory = false
    private var matches = emptyList<DiscoveryPlace>()
    private val category get() = DiscoveryCatalog.category(categoryIndex)
    private val preferences by lazy { getSharedPreferences("discovery_preferences", Context.MODE_PRIVATE) }
    private val authStore by lazy { AuthStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TabNav.install(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContentView(R.layout.discovery_activity)
        root = findViewById(R.id.discovery_root)
        scroll = findViewById(R.id.discovery_scroll)
        search = findViewById(R.id.discovery_search)
        findViewById<View>(R.id.discovery_experience_panel).clipToOutline = true
        categoryIndex = normalizedCategory(savedInstanceState?.getInt(EXTRA_CATEGORY)
            ?: intent.getIntExtra(EXTRA_CATEGORY, 0))
        allCategories = savedInstanceState?.getBoolean(EXTRA_ALL_CATEGORIES)
            ?: intent.getBooleanExtra(EXTRA_ALL_CATEGORIES, false)
        filters = DiscoveryFilters(
            tags = savedInstanceState?.getIntArray(KEY_FILTER)?.toSet().orEmpty(),
            sort = DiscoverySort.entries.getOrElse(savedInstanceState?.getInt(KEY_SORT) ?: 0) { DiscoverySort.RECOMMENDED },
            maxCostVnd = savedInstanceState?.getLong(KEY_COST, -1L)?.takeIf { it >= 0 },
            freeOnly = savedInstanceState?.getBoolean(KEY_FREE) ?: false,
            minRating = savedInstanceState?.getDouble(KEY_RATING, -1.0)?.takeIf { it >= 0 }
        )
        showAll = savedInstanceState?.getBoolean(KEY_ALL) ?: false
        filterDraft = DiscoveryFilterDialogDraft.fromBundle(savedInstanceState?.getBundle(KEY_FILTER_DIALOG))
        configureInsets()
        configureNavigation()
        bindCategory()
        search.setText(savedInstanceState?.getString(EXTRA_QUERY) ?: intent.getStringExtra(EXTRA_QUERY).orEmpty())
        search.setSelection(search.text?.length ?: 0)
        var previousQuery = search.text.toString()
        search.doAfterTextChanged {
            val queryChanged = previousQuery != it.toString()
            previousQuery = it.toString()
            if (!changingCategory && queryChanged) {
                showAll = false
                renderResults()
            }
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                renderResults()
                true
            } else false
        }
        findViewById<View>(R.id.discovery_filter).setOnClickListener { showFilters() }
        findViewById<View>(R.id.discovery_map).setOnClickListener { matches.firstOrNull()?.let(::openMap) }
        findViewById<View>(R.id.discovery_see_all).setOnClickListener {
            showAll = true
            hideKeyboard()
            renderResults()
            scroll.post { scroll.smoothScrollTo(0, findViewById<View>(R.id.discovery_recommendation_heading).top + dp(20)) }
        }
        findViewById<View>(R.id.discovery_clear_query).setOnClickListener { search.setText("") }
        findViewById<View>(R.id.discovery_scope).setOnClickListener { showCategories() }
        findViewById<View>(R.id.discovery_reset_filters).setOnClickListener { resetFilters() }
        findViewById<View>(R.id.discovery_reset).setOnClickListener { resetResults() }
        renderResults()
        root.requestFocus()
        if (filterDraft != null || (savedInstanceState == null && intent.getBooleanExtra(EXTRA_OPEN_FILTERS, false))) {
            scheduleOpenFilters()
        }
        savedInstanceState?.let { state -> scroll.post { scroll.scrollTo(0, state.getInt(KEY_SCROLL)) } }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true) hideKeyboard()
                else returnBack()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        // Trang chi tiết dùng chung khóa lưu địa điểm; cập nhật biểu tượng tim mà không xóa bố cục và mất vị trí cuộn.
        val save = findViewById<ImageView>(R.id.discovery_place_save)
        val featuredPlace = matches.firstOrNull()
        if (save != null && featuredPlace != null) {
            updatePlaceSave(save, featuredPlace)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val openAll = intent.getBooleanExtra(EXTRA_ALL_CATEGORIES, false)
        switchCategory(intent.getIntExtra(EXTRA_CATEGORY, 0), intent.getStringExtra(EXTRA_QUERY).orEmpty(), openAll)
        if (intent.getBooleanExtra(EXTRA_OPEN_FILTERS, false)) scheduleOpenFilters()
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

    private fun normalizedCategory(index: Int) = index.coerceIn(0, (DiscoveryCatalog.categories.size - 1).coerceAtLeast(0))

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

    private fun bindCategory() {
        val data = category
        if (allCategories) {
            findViewById<TextView>(R.id.discovery_title).text = getString(R.string.discovery_all_title)
            findViewById<TextView>(R.id.discovery_description).text = getString(R.string.discovery_all_description)
            findViewById<ImageView>(R.id.discovery_category_icon).setImageResource(R.drawable.ic_search)
            search.hint = getString(R.string.discovery_all_search_hint)
            findViewById<TextView>(R.id.discovery_tip).text = getString(R.string.discovery_all_tip)
            filters = filters.copy(tags = emptySet())
        } else {
            preferences.edit().putInt("last_category", categoryIndex).apply()
            findViewById<TextView>(R.id.discovery_title).text = getString(R.string.discovery_toolbar_title, data.title)
            findViewById<TextView>(R.id.discovery_description).text = data.description
            findViewById<ImageView>(R.id.discovery_category_icon).setImageResource(data.icon)
            search.hint = data.searchHint
            findViewById<TextView>(R.id.discovery_tip).text = data.tip
            filters = filters.copy(tags = filters.tags.filter { it in data.filters.indices }.toSet())
        }
        findViewById<TextView>(R.id.discovery_scope).text = getString(
            R.string.discovery_scope_value,
            if (allCategories) getString(R.string.discovery_scope_all) else data.title
        )
        findViewById<View>(R.id.discovery_chips_scroll).visibility = if (allCategories) View.GONE else View.VISIBLE
        renderChips()
        val experiences = findViewById<LinearLayout>(R.id.discovery_experience_list)
        experiences.removeAllViews()
        data.experiences.forEachIndexed { index, experience ->
            val item = layoutInflater.inflate(R.layout.discovery_item_experience, experiences, false)
            item.updateLayoutParams<LinearLayout.LayoutParams> { if (index > 0) marginStart = dp(8) }
            item.findViewById<ImageView>(R.id.experience_icon).apply {
                setImageResource(experience.icon)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }
            item.findViewById<TextView>(R.id.experience_title).text = experience.title
            item.findViewById<TextView>(R.id.experience_subtitle).text = experience.subtitle
            item.setOnClickListener { showExperience(experience) }
            experiences.addView(item)
        }
    }

    private fun renderChips() {
        val container = findViewById<LinearLayout>(R.id.discovery_chips)
        container.removeAllViews()
        if (allCategories) return
        category.filters.forEachIndexed { index, label ->
            val chip = layoutInflater.inflate(R.layout.discovery_item_chip, container, false)
            val selected = index in filters.tags
            chip.isSelected = selected
            chip.findViewById<ImageView>(R.id.chip_check).visibility = if (selected) View.VISIBLE else View.GONE
            chip.findViewById<TextView>(R.id.chip_text).apply {
                text = label
                setTextColor(Color.parseColor(if (selected) "#FFFFFF" else "#547777"))
            }
            chip.contentDescription = getString(if (selected) R.string.discovery_selected_filter else R.string.discovery_filter_label, label)
            ViewCompat.setStateDescription(chip, if (selected) getString(R.string.discovery_selected_filter, label) else null)
            chip.setOnClickListener {
                val updated = if (index in filters.tags) filters.tags - index else filters.tags + index
                filters = filters.copy(tags = updated)
                showAll = false
                renderChips()
                renderResults()
            }
            container.addView(chip)
        }
    }

    private fun renderResults() {
        matches = DiscoveryCatalog.search(if (allCategories) null else category, search.text.toString(), filters)
        findViewById<TextView>(R.id.discovery_result_count).text = getString(R.string.discovery_result_count, matches.size)
        findViewById<TextView>(R.id.discovery_active_summary).text = activeSummary()
        findViewById<View>(R.id.discovery_clear_query).visibility = if (search.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val hasActiveFilters = filters != DiscoveryFilters()
        findViewById<View>(R.id.discovery_reset_filters).apply {
            isEnabled = hasActiveFilters
            visibility = if (hasActiveFilters) View.VISIBLE else View.GONE
        }
        findViewById<View>(R.id.discovery_map).apply {
            isEnabled = matches.firstOrNull()?.let { it.latitude != null && it.longitude != null } == true
            alpha = if (isEnabled) 1f else 0.4f
        }
        findViewById<View>(R.id.discovery_experiences_heading).visibility = if (allCategories) View.GONE else View.VISIBLE
        findViewById<View>(R.id.discovery_experience_panel).visibility = if (allCategories) View.GONE else View.VISIBLE
        val featured = findViewById<LinearLayout>(R.id.discovery_featured_heading)
        val container = findViewById<android.widget.FrameLayout>(R.id.discovery_featured_container)
        val recommendations = findViewById<LinearLayout>(R.id.discovery_recommendations)
        val heading = findViewById<View>(R.id.discovery_recommendation_heading)
        container.removeAllViews()
        recommendations.removeAllViews()
        val empty = matches.isEmpty()
        findViewById<View>(R.id.discovery_empty).visibility = if (empty) View.VISIBLE else View.GONE
        featured.visibility = if (empty) View.GONE else View.VISIBLE
        container.visibility = if (empty) View.GONE else View.VISIBLE
        heading.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty) return
        val place = matches.first()
        val card = layoutInflater.inflate(R.layout.discovery_feature_card, container, false)
        card.clipToOutline = true
        card.findViewById<ImageView>(R.id.discovery_place_image).setImageResource(place.image)
        card.findViewById<TextView>(R.id.discovery_match).text = place.match
        card.findViewById<TextView>(R.id.discovery_place_name).text = place.name
        card.findViewById<TextView>(R.id.discovery_place_price).text = place.price
        card.findViewById<TextView>(R.id.discovery_place_location).text = place.location
        card.findViewById<TextView>(R.id.discovery_place_type).text = place.type
        card.findViewById<TextView>(R.id.discovery_place_rating).text = getString(R.string.discovery_rating, place.rating)
        WeatherUi.bindBadge(
            card.findViewById<TextView>(R.id.weather_discovery_featured),
            DestinationCatalog.find(place.id) ?: DestinationAdapters.fromDiscovery(place, category.title)
        )
        val save = card.findViewById<ImageView>(R.id.discovery_place_save)
        updatePlaceSave(save, place)
        save.setOnClickListener {
            toggleSaved(placeKey(place))
            updatePlaceSave(save, place)
        }
        card.setOnClickListener { showPreview(place) }
        container.addView(card)
        val suggested = matches.drop(1).let { if (showAll) it else it.take(3) }
        heading.visibility = if (suggested.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.discovery_see_all).visibility = if (!showAll) View.VISIBLE else View.GONE
        suggested.forEach { destination ->
            val row = layoutInflater.inflate(R.layout.discovery_recommendation_card, recommendations, false)
            row.clipToOutline = true
            row.findViewById<ImageView>(R.id.recommendation_image).setImageResource(destination.image)
            row.findViewById<TextView>(R.id.recommendation_name).text = destination.name
            row.findViewById<TextView>(R.id.recommendation_rating).text = getString(R.string.discovery_rating, destination.rating)
            row.findViewById<TextView>(R.id.recommendation_location).text = destination.location
            row.findViewById<TextView>(R.id.recommendation_type).text = destination.type
            row.findViewById<TextView>(R.id.recommendation_price).text = destination.price
            WeatherUi.bindBadge(
                row.findViewById<TextView>(R.id.weather_discovery_recommendation),
                DestinationCatalog.find(destination.id) ?: DestinationAdapters.fromDiscovery(destination, category.title)
            )
            row.setOnClickListener { showPreview(destination) }
            recommendations.addView(row)
        }
    }

    private fun activeSummary(): String {
        val parts = mutableListOf<String>()
        if (!allCategories) parts += filters.tags.sorted().mapNotNull { category.filters.getOrNull(it) }
        if (filters.freeOnly) parts += getString(R.string.discovery_filter_free)
        else filters.maxCostVnd?.let { parts += getString(R.string.discovery_filter_under_amount, it / 1_000) }
        filters.minRating?.let { parts += getString(R.string.discovery_filter_min_rating_value, it) }
        if (filters.sort != DiscoverySort.RECOMMENDED) parts += sortLabel(filters.sort)
        return if (parts.isEmpty()) getString(R.string.discovery_summary_default) else parts.joinToString(" · ")
    }

    private fun sortLabel(sort: DiscoverySort) = when (sort) {
        DiscoverySort.RECOMMENDED -> getString(R.string.discovery_sort_recommended)
        DiscoverySort.RATING -> getString(R.string.discovery_sort_rating)
        DiscoverySort.COST_ASCENDING -> getString(R.string.discovery_sort_cost)
    }

    private fun resetFilters() {
        clearFilterDialog()
        filters = DiscoveryFilters()
        showAll = false
        renderChips()
        renderResults()
    }

    private fun resetResults(all: Boolean = false) {
        clearFilterDialog()
        changingCategory = true
        search.setText("")
        changingCategory = false
        filters = DiscoveryFilters()
        showAll = all
        hideKeyboard()
        renderChips()
        renderResults()
    }

    private fun switchCategory(index: Int, query: String = "", allScope: Boolean = false) {
        clearFilterDialog()
        allCategories = allScope
        categoryIndex = normalizedCategory(index)
        filters = DiscoveryFilters()
        showAll = false
        changingCategory = true
        search.setText(query)
        changingCategory = false
        bindCategory()
        renderResults()
        hideKeyboard()
        scroll.scrollTo(0, 0)
    }

    private fun showCategories() {
        hideKeyboard()
        val items = listOf(getString(R.string.discovery_scope_all)) + DiscoveryCatalog.categories.map { it.title }
        if (categoryDialog?.isShowing == true) return
        val checked = if (allCategories) 0 else categoryIndex + 1
        categoryDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.discovery_category_picker)
            .setSingleChoiceItems(items.toTypedArray(), checked) { dialog, choice ->
                val keepQuery = search.text.toString()
                val commonFilters = filters.copy(tags = emptySet())
                if (choice == 0) switchCategory(categoryIndex, keepQuery, allScope = true)
                else switchCategory(choice - 1, keepQuery, allScope = false)
                filters = commonFilters
                renderResults()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.discovery_close, null)
            .create().also { dialog ->
                dialog.setOnDismissListener { if (categoryDialog === dialog) categoryDialog = null }
                dialog.show()
            }
    }

    private fun showFilters() {
        if (filterDialog?.isShowing == true || isFinishing || isDestroyed) return
        hideKeyboard()
        val draft = filterDraft ?: DiscoveryFilterDialogDraft.fromFilters(filters).also { filterDraft = it }
        val content = layoutInflater.inflate(R.layout.discovery_filter_dialog, null)
        val sortGroup = content.findViewById<android.widget.RadioGroup>(R.id.filter_sort_group)
        val costGroup = content.findViewById<android.widget.RadioGroup>(R.id.filter_cost_group)
        val ratingGroup = content.findViewById<android.widget.RadioGroup>(R.id.filter_rating_group)
        val tagsLabel = content.findViewById<View>(R.id.filter_tags_label)
        val tagsContainer = content.findViewById<LinearLayout>(R.id.filter_tags_container)

        sortGroup.check(draft.sortId)
        costGroup.check(draft.costId)
        ratingGroup.check(draft.ratingId)
        sortGroup.setOnCheckedChangeListener { _, id -> draft.sortId = id }
        costGroup.setOnCheckedChangeListener { _, id -> draft.costId = id }
        ratingGroup.setOnCheckedChangeListener { _, id -> draft.ratingId = id }

        val selectedTags = draft.tags
        if (allCategories) {
            tagsLabel.visibility = View.GONE
            tagsContainer.visibility = View.GONE
        } else {
            tagsLabel.visibility = View.VISIBLE
            tagsContainer.visibility = View.VISIBLE
            category.filters.forEachIndexed { index, label ->
                val check = android.widget.CheckBox(this).apply {
                    text = label
                    minHeight = dp(48)
                    isChecked = index in selectedTags
                    setOnCheckedChangeListener { _, isChecked ->
                        if (isChecked) selectedTags.add(index) else selectedTags.remove(index)
                    }
                }
                tagsContainer.addView(check)
            }
        }

        filterDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.discovery_filters)
            .setView(content)
            .setNeutralButton(R.string.discovery_reset_filters) { dialog, _ ->
                dialog.dismiss()
                resetFilters()
            }
            .setPositiveButton(R.string.discovery_apply) { dialog, _ ->
                filters = draft.appliedFilters(allCategories)
                dialog.dismiss()
                clearFilterDialog()
                showAll = false
                renderChips()
                renderResults()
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
                    }
                }
                dialog.show()
            }
    }

    private fun clearFilterDialog() {
        cancelPendingOpenFilters()
        filterDraft = null
        filterDialog?.let {
            if (it.isShowing) it.dismiss()
        }
        filterDialog = null
    }

    private fun showExperience(experience: DiscoveryExperience) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(experience.title)
            .setMessage(getString(R.string.discovery_experience_demo, experience.description))
            .setNegativeButton(R.string.discovery_close, null)
        if (experience.filter in category.filters.indices || experience.query.isNotBlank()) {
            dialog.setPositiveButton(R.string.discovery_try_filter) { _, _ ->
                changingCategory = true
                search.setText(experience.query)
                changingCategory = false
                allCategories = false
                filters = DiscoveryFilters(tags = if (experience.filter >= 0) setOf(experience.filter) else emptySet())
                showAll = true
                bindCategory()
                renderResults()
                scroll.smoothScrollTo(0, 0)
            }
        }
        dialog.show()
    }

    private fun showPreview(place: DiscoveryPlace) {
        hideKeyboard()
        startActivity(DestinationDetailActivity.intent(this, place.id))
    }

    private fun openMap(place: DiscoveryPlace) {
        hideKeyboard()
        startActivity(InteractiveMapActivity.placeIntent(this, place.id))
    }

    private fun placeKey(place: DiscoveryPlace) = "place_${place.id}"
    private fun isSaved(key: String) = preferences.getBoolean(key, false)
    private fun toggleSaved(key: String) {
        val saved = !isSaved(key)
        preferences.edit().putBoolean(key, saved).apply()
        message(getString(if (saved) R.string.discovery_saved else R.string.discovery_unsaved))
    }

    private fun updatePlaceSave(view: ImageView, place: DiscoveryPlace) {
        val saved = isSaved(placeKey(place))
        view.setImageResource(if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        view.isSelected = saved
        view.contentDescription = getString(if (saved) R.string.discovery_saved_place else R.string.discovery_save_place, place.name)
    }

    private fun showAccount() {
        val name = authStore.currentName()
        val dialog = MaterialAlertDialogBuilder(this)
        if (name != null) {
            dialog.setTitle(name)
                .setMessage(getString(R.string.account_signed_body, authStore.currentEmail().orEmpty()))
                .setPositiveButton(R.string.account_logout) { _, _ ->
                    authStore.logout()
                    openAuth()
                }
        } else {
            dialog.setTitle(R.string.account_guest_title)
                .setMessage(R.string.account_guest_body)
                .setPositiveButton(R.string.account_signin) { _, _ -> openAuth() }
        }
        dialog.setNegativeButton(R.string.account_close, null).show()
    }

    private fun openAuth() {
        startActivity(Intent(this, AuthActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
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
            .setAnchorView(findViewById<View>(R.id.bottom_navigation).takeIf { it.visibility == View.VISIBLE })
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
        categoryDialog?.setOnDismissListener(null)
        categoryDialog?.dismiss()
        categoryDialog = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        filterDraft?.let { outState.putBundle(KEY_FILTER_DIALOG, it.toBundle()) }
        outState.putInt(EXTRA_CATEGORY, categoryIndex)
        outState.putBoolean(EXTRA_ALL_CATEGORIES, allCategories)
        outState.putString(EXTRA_QUERY, search.text.toString())
        outState.putIntArray(KEY_FILTER, filters.tags.toIntArray())
        outState.putInt(KEY_SORT, filters.sort.ordinal)
        outState.putLong(KEY_COST, filters.maxCostVnd ?: -1L)
        outState.putBoolean(KEY_FREE, filters.freeOnly)
        outState.putDouble(KEY_RATING, filters.minRating ?: -1.0)
        outState.putBoolean(KEY_ALL, showAll)
        outState.putInt(KEY_SCROLL, scroll.scrollY)
        super.onSaveInstanceState(outState)
    }

    private fun dp(value: Int) = dp(value.toFloat())
    private fun dp(value: Float) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_CATEGORY = "discovery_category"
        const val EXTRA_QUERY = "discovery_query"
        const val EXTRA_ALL_CATEGORIES = "all_categories"
        const val EXTRA_OPEN_FILTERS = "open_filters"
        private const val KEY_FILTER = "discovery_filter"
        private const val KEY_FILTER_DIALOG = "discovery_filter_dialog_draft"
        private const val KEY_SORT = "discovery_sort"
        private const val KEY_COST = "discovery_cost"
        private const val KEY_FREE = "discovery_free"
        private const val KEY_RATING = "discovery_rating"
        private const val KEY_ALL = "discovery_show_all"
        private const val KEY_SCROLL = "discovery_scroll_position"

        fun intent(context: Context, category: Int, query: String = "") =
            Intent(context, DiscoveryActivity::class.java)
                .putExtra(EXTRA_CATEGORY, category)
                .putExtra(EXTRA_QUERY, query)
    }
}
