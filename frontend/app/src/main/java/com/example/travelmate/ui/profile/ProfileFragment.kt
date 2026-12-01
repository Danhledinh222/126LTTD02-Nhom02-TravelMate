package com.example.travelmate.ui.profile

import com.example.travelmate.ui.MainActivity
import com.example.travelmate.R
import com.example.travelmate.ui.common.TabNav
import com.example.travelmate.data.repository.CatalogRepository
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import com.example.travelmate.ui.trip.TripHistoryActivity
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.trip.ManualTripActivity
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.trip.TripScreenRefresh

/** Bảng điều khiển cá nhân do NavHost của MainActivity chứa. */
class ProfileFragment : Fragment() {
    private val viewModel: ProfileViewModel by viewModels()
    private var profileUi: ProfileUi? = null
    private val ui: ProfileUi get() = checkNotNull(profileUi) { "Profile view is not available" }
    private var content: LinearLayout? = null
    private var scroll: NestedScrollView? = null
    private val tripRefresher = TripScreenRefresh()
    private var profileRefreshGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.restore(savedInstanceState)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val uiInstance = ProfileUi(requireActivity() as AppCompatActivity)
        profileUi = uiInstance
        val root = uiInstance.column().apply {
            layoutParams = ViewGroup.LayoutParams(-1, -1)
            setBackgroundColor(ProfileUi.PALE)
        }
        val scroll = NestedScrollView(requireContext()).apply {
            id = R.id.profile_scroll; isFillViewport = true; isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        this.scroll = scroll
        val body = uiInstance.column().apply { setPadding(uiInstance.dp(24), uiInstance.dp(4), uiInstance.dp(24), uiInstance.dp(28)) }
        content = body
        scroll.addView(body); root.addView(scroll)
        val nav = inflater.inflate(R.layout.home_bottom_nav, root, false)
        nav.layoutParams = LinearLayout.LayoutParams(-1, uiInstance.dp((68 * resources.configuration.fontScale.coerceAtLeast(1f)).toInt()))
        root.addView(nav)
        uiInstance.insets(root, nav)
        configureNavigation(root)
        viewModel.refresh()
        render()
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (requireActivity() is MainActivity) {
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!findNavController().popBackStack()) {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        val scroll = scroll ?: return
        val y = if (scroll.scrollY > 0) scroll.scrollY else viewModel.scrollY
        viewModel.refresh()
        val profileRepo = com.example.travelmate.data.repository.ProfileRepository.from(requireContext())
        if (profileRepo.isFirebaseSessionActive()) {
            val requestGeneration = ++profileRefreshGeneration
            profileRepo.refreshProfileAsync {
                if (!isAdded || view == null || this.scroll == null || profileRefreshGeneration != requestGeneration) {
                    return@refreshProfileAsync
                }
                viewModel.refresh()
                val currentY = this.scroll?.scrollY ?: 0
                render()
                this.scroll?.post { this.scroll?.scrollTo(0, currentY) }
            }
        }
        tripRefresher.refresh(requireContext()) {
            if (!isAdded || view == null || this.scroll == null) return@refresh
            viewModel.refresh()
            val currentY = this.scroll?.scrollY ?: 0
            render()
            this.scroll?.post { this.scroll?.scrollTo(0, currentY) }
        }
        scroll.post {
            if (this.scroll === scroll) {
                scroll.scrollTo(0, y)
                viewModel.setScrollY(0)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        viewModel.setScrollY(scroll?.scrollY ?: viewModel.scrollY)
        viewModel.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        profileRefreshGeneration++
        tripRefresher.invalidate()
        viewModel.setScrollY(scroll?.scrollY ?: viewModel.scrollY)
        scroll = null
        content = null
        profileUi = null
        super.onDestroyView()
    }
    private fun render() {
        val content = content ?: return
        val dashboard = viewModel.dashboard
        content.removeAllViews()
        val heading = ui.row()
        heading.addView(ui.text("Cá nhân", 26f, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        heading.addView(ui.icon(R.drawable.ic_settings).apply {
            id = R.id.profile_settings; layoutParams = LinearLayout.LayoutParams(ui.dp(48), ui.dp(48))
            setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14)); background = ui.rounded(Color.WHITE, 14)
            contentDescription = "Cài đặt"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = true; setOnClickListener { startActivity(Intent(requireContext(), SettingsActivity::class.java)) }
        })
        content.addView(heading); ui.addGap(content, 24)
        val identity = ui.row()
        val avatar = ImageView(requireContext()).apply {
            id = R.id.profile_avatar
            layoutParams = LinearLayout.LayoutParams(ui.dp(80), ui.dp(80)).apply { marginEnd = ui.dp(16) }
            scaleType = ImageView.ScaleType.CENTER_CROP; background = ui.rounded(Color.WHITE, 40); clipToOutline = true
            contentDescription = "Ảnh đại diện"
            TripImages.loadAvatar(this, dashboard.avatarUri, R.drawable.ic_default_avatar, size = 240)
        }
        identity.addView(avatar)
        identity.addView(ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(ui.text(dashboard.name, 20f, true).apply { id = R.id.profile_name })
            if (dashboard.location.isNotBlank()) {
                ui.addGap(this, 6)
                addView(ui.text(dashboard.location, 13f, color = ProfileUi.MUTED))
            }
            ui.addGap(this, 6)
            addView(ui.text("Chỉnh sửa hồ sơ", 12f, true, ProfileUi.TEAL).apply {
                id = R.id.profile_edit; minHeight = ui.dp(40); gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-2, -2)
                setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8)); background = ui.rounded(0xFFDEF2EF.toInt(), 10)
                setOnClickListener { startActivity(Intent(requireContext(), ProfileEditActivity::class.java)) }; isFocusable = true
            })
        })
        content.addView(identity); ui.addGap(content, 24)
        dashboard(); ui.addGap(content, 16)
        content.addView(ui.card().apply {
            background = ui.rounded(0xFFE3F5EB.toInt(), 18)
            addView(ui.row().apply {
                addView(ui.icon(R.drawable.ic_trip, 26, 0xFF147361.toInt()).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = ui.dp(12) })
                addView(ui.column().apply {
                    layoutParams = LinearLayout.LayoutParams(0,-2,1f)
                    addView(ui.text("Nhật ký của tôi",17f,true,0xFF1F574D.toInt()))
                    ui.addGap(this,5); addView(ui.text("Xem và quản lý kỷ niệm của các chuyến đi",11f,color=ProfileUi.MUTED))
                })
                addView(ui.icon(R.drawable.ic_arrow_right,18))
            })
            isFocusable = true; setOnClickListener { startActivity(com.example.travelmate.ui.journal.MyJournalsActivity.intent(requireContext())) }
        })
        if (dashboard.isAdmin) {
            ui.addGap(content, 12)
            // Chỉ hiển thị lối vào trang quản trị khi tài khoản hiện tại có vai trò admin từ máy chủ.
            content.addView(LinearLayout(requireContext()).apply {
                id = R.id.profile_admin_entry
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ui.rounded(0xFFDEF2EF.toInt(), 14)
                setPadding(ui.dp(16), ui.dp(11), ui.dp(16), ui.dp(11))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                addView(ui.icon(R.drawable.ic_admin_shield, 20, 0xFF0A5C6B.toInt()).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = ui.dp(10)
                })
                addView(ui.text("Quản trị TravelMate", 14f, true, 0xFF0D2F35.toInt()).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                addView(ui.text("Admin", 9.5f, true, 0xFF0A5C6B.toInt()).apply {
                    background = ui.rounded(0xFFFFFFFF.toInt(), 6)
                    setPadding(ui.dp(7), ui.dp(3), ui.dp(7), ui.dp(3))
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(10) }
                })
                addView(ui.icon(R.drawable.ic_arrow_right, 16, 0xFF0A5C6B.toInt()))
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    if (com.example.travelmate.data.repository.AuthRepository.from(requireContext()).isAdmin()) {
                        startActivity(Intent(requireContext(), com.example.travelmate.ui.admin.AdminDashboardActivity::class.java))
                    }
                }
            })
        }
        val isSignedIn = TripRepository.from(requireContext()).isFirebaseSessionActive()
        val pastTrips = dashboard.completed
        ui.addGap(content,24)
        val completedHeading = ui.row().apply {
            addView(ui.text("Chuyến đi đã hoàn thành", 18f, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(ui.text("Xem tất cả", 12f, true, ProfileUi.TEAL).apply {
                minHeight = ui.dp(48)
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-2, -2)
                contentDescription = "Xem tất cả chuyến đi đã hoàn thành"
                setOnClickListener { startActivity(TripHistoryActivity.intent(requireContext(), savedOnly = true)) }
                isFocusable = true
            })
        }
        content.addView(completedHeading)
        ui.addGap(content, 8)
        completedTrips(pastTrips)
        ui.addGap(content, 24)
        section("Gu du lịch của bạn", "Chỉnh sửa", R.id.profile_interests) {
            startActivity(ProfilePreferencesActivity.intent(requireContext(),"interests"))
        }
        interests(); ui.addGap(content,24)
        section("Bộ sưu tập đã lưu", "Xem tất cả", R.id.profile_saved) { openList("saved") }
        savedCollection(); ui.addGap(content,24)
        section("Chuyến đi tiếp theo", "Xem tất cả") { openList("trips") }
        val upcomingTrips = dashboard.upcoming
        val nextTrip = upcomingTrips.firstOrNull()
        if (nextTrip != null) {
            content.addView(ui.card(12).apply {
                background = ui.rounded(Color.WHITE, 18, 0xFFDFECEA.toInt())
                val row = ui.row()
                row.addView(ImageView(requireContext()).apply {
                    val fallback = nextTrip.stops.firstOrNull { it.image != 0 }?.image ?: R.drawable.bg_place_placeholder
                    TripImages.load(this, nextTrip.coverImageUrl, fallback, 250)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(ProfileUi.PALE, 14)
                    clipToOutline = true
                }, LinearLayout.LayoutParams(ui.dp(84), ui.dp(84)))
                ui.addGap(row, 12)
                val info = ui.column()
                info.addView(ui.text(nextTrip.destinationName.ifBlank { nextTrip.name }, 16f, true))
                ui.addGap(info, 4)
                val days = com.example.travelmate.core.util.TripDates.days(nextTrip.startDate, nextTrip.endDate)
                info.addView(ui.text(
                    "${com.example.travelmate.core.util.TripDates.label(nextTrip.startDate)} – ${com.example.travelmate.core.util.TripDates.label(nextTrip.endDate)} · $days ngày ${days - 1} đêm",
                    11f, color = ProfileUi.MUTED
                ))
                ui.addGap(info, 6)
                val isPlanning = com.example.travelmate.data.repository.TripData.isPlanning(nextTrip)
                val badge = ui.text(
                    if (isPlanning) "Đang lên kế hoạch" else "Sắp tới",
                    10f,
                    true,
                    if (isPlanning) 0xFFC04B22.toInt() else 0xFFFF6B5B.toInt()
                ).apply {
                    background = ui.rounded(if (isPlanning) 0xFFFFF0E4.toInt() else 0xFFFFF0E5.toInt(), 8)
                    setPadding(ui.dp(8), ui.dp(3), ui.dp(8), ui.dp(3))
                    layoutParams = LinearLayout.LayoutParams(-2, -2)
                }
                info.addView(badge)
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(ui.text("›", 22f, false, ProfileUi.MUTED).apply {
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(4) }
                })
                addView(row)
                isFocusable = true
                setOnClickListener {
                    startActivity(com.example.travelmate.ui.trip.TripDetailActivity.intent(requireContext(), nextTrip.id))
                }
            })
        } else {
            content.addView(ui.card().apply {
                addView(ui.text("Hành trình mới đang chờ bạn", 16f, true))
                ui.addGap(this, 8)
                addView(ui.text("Tự tạo lịch trình, chọn ngày đi và lưu chuyến đi của bạn.", 12f, color = ProfileUi.MUTED))
                isFocusable = true
                setOnClickListener { openList("trips") }
            })
        }
        ui.addGap(content, 12)
        content.addView(ui.action("Tạo chuyến đi mới") { startActivity(ManualTripActivity.intent(requireContext())) })
        if (isSignedIn) {
            if (tripRefresher.error != null || tripRefresher.isLoading) {
                ui.addGap(content, 10)
                tripRefresher.showStatus(ui, content) {
                    tripRefresher.refresh(requireContext()) {
                        if (!isAdded || view == null || scroll == null) return@refresh
                        viewModel.refresh()
                        val currentY = scroll?.scrollY ?: 0
                        render()
                        scroll?.post { scroll?.scrollTo(0, currentY) }
                    }
                }
            }
        } else {
            ui.addGap(content, 16)
            content.addView(ui.text("Dữ liệu hành trình được lưu trên thiết bị này.", 11f, color = ProfileUi.MUTED))
        }
    }

    private fun dashboard() {
        val content = content ?: return
        val dashboard = viewModel.dashboard
        content.addView(ui.card(20).apply {
            background = ui.rounded(ProfileUi.TEAL,20)
            addView(ui.row().apply {
                addView(ui.text("Nhật ký TravelMate",16f,true,Color.WHITE).apply { layoutParams = LinearLayout.LayoutParams(0,-2,1f) })
                addView(ui.text("${dashboard.reviews.size} đánh giá",11f,color=Color.WHITE).apply {
                    id = R.id.profile_review_count; layoutParams = LinearLayout.LayoutParams(-2,-2)
                    minHeight = ui.dp(48); gravity=Gravity.CENTER
                    setPadding(ui.dp(10),ui.dp(8),ui.dp(10),ui.dp(8)); background=ui.rounded(0x3377C9CC,20)
                    setOnClickListener { openList("reviews") }; isFocusable=true
                })
            })
            ui.addGap(this,12)
            addView(ui.row().apply {
                val stats = listOf(
                    Triple(dashboard.tripCount,"Chuyến đi","trips"),
                    Triple(dashboard.visited.size,"Địa điểm đã ghé","visited"),
                    Triple(dashboard.totalSavedCount,"Địa điểm đã lưu","saved")
                )
                stats.forEachIndexed { index, (count,label,page) ->
                    addView(ui.column().apply {
                        layoutParams = LinearLayout.LayoutParams(0,-2,1f)
                        addView(ui.text(count.toString(),26f,true,Color.WHITE).apply {
                            if (index == 0) id = R.id.profile_trip_count
                            if (index == 2) id = R.id.profile_saved_count
                        })
                        ui.addGap(this,6); addView(ui.text(label,10f,color=0xFFD6EEEE.toInt()))
                        minimumHeight=ui.dp(60); setOnClickListener { openList(page) }; isFocusable=true
                    })
                }
            })
        })
    }
    private fun section(title:String, link:String, id:Int=View.NO_ID, onClick:()->Unit) {
        val content = content ?: return
        content.addView(ui.row().apply {
            addView(ui.text(title,18f,true).apply { layoutParams=LinearLayout.LayoutParams(0,-2,1f) })
            addView(ui.text(link,12f,true,ProfileUi.TEAL).apply {
                this.id=id; layoutParams=LinearLayout.LayoutParams(-2,-2).apply { marginStart=ui.dp(8) }
                minHeight=ui.dp(48); gravity=Gravity.CENTER_VERTICAL; setOnClickListener { onClick() }; isFocusable=true
            })
        })
        ui.addGap(content,4)
    }
    private fun completedTrips(pastTrips: List<com.example.travelmate.domain.model.ManualTrip>) {
        val content = content ?: return
        content.addView(ui.row().apply {
            id = R.id.profile_visited
            addView(ui.card(16).apply {
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = ui.dp(12) }
                minimumHeight = ui.dp(152)
                background = ui.rounded(0xFFFCEEE0.toInt(), 22)
                isFocusable = true
                contentDescription = "${pastTrips.size} chuyến đi hoàn thành"
                addView(ui.icon(R.drawable.ic_paper_plane, 22, 0xFFFF6B5B.toInt()))
                ui.addGap(this, 10)
                addView(ui.text(pastTrips.size.toString().padStart(2, '0'), 32f, true, 0xFFFF6B5B.toInt()).apply {
                    id = R.id.profile_completed_count
                })
                ui.addGap(this, 6)
                addView(ui.text("chuyến đi\nhoàn thành", 12f, color = ProfileUi.MUTED))
                setOnClickListener { startActivity(TripHistoryActivity.intent(requireContext(), savedOnly = true)) }
            })
            addView(ui.card(16).apply {
                layoutParams = LinearLayout.LayoutParams(0, -1, 1.8f)
                minimumHeight = ui.dp(152)
                background = ui.rounded(Color.WHITE, 22, 0xFFDFECEA.toInt())
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                setOnClickListener { startActivity(TripHistoryActivity.intent(requireContext(), savedOnly = true)) }

                if (pastTrips.isEmpty()) {
                    addView(ui.text("Chưa có chuyến đi hoàn thành", 14f, true))
                    ui.addGap(this, 8)
                    addView(ui.text("Các chuyến đi đã kết thúc sẽ xuất hiện tại đây.", 12f, color = ProfileUi.MUTED))
                } else {
                    pastTrips.take(4).forEachIndexed { index, trip ->
                        if (index > 0) ui.addGap(this, 10)
                        val tripRow = ui.row().apply {
                            gravity = Gravity.CENTER_VERTICAL
                            isFocusable = true
                            contentDescription = "${trip.name}, xem tổng kết"
                            setOnClickListener {
                                startActivity(com.example.travelmate.ui.trip.TripSummaryActivity.intent(requireContext(), trip.id))
                            }
                        }
                        tripRow.addView(View(requireContext()).apply {
                            background = ui.rounded(ProfileUi.TEAL, 3)
                            layoutParams = LinearLayout.LayoutParams(ui.dp(6), ui.dp(6)).apply {
                                marginEnd = ui.dp(8)
                            }
                        })
                        val tripInfo = ui.column().apply {
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        }
                        tripInfo.addView(ui.text(trip.name, 13.5f, true, ProfileUi.INK).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                        val dateRange = "${com.example.travelmate.core.util.TripDates.label(trip.startDate)} – ${com.example.travelmate.core.util.TripDates.label(trip.endDate)}"
                        tripInfo.addView(ui.text(dateRange, 10.5f, false, ProfileUi.MUTED).apply {
                            maxLines = 1
                        })
                        tripRow.addView(tripInfo)
                        addView(tripRow)
                    }
                }
            })
        })
    }
    private fun interests() {
        val content = content ?: return
        val dashboard = viewModel.dashboard
        val categories = listOf(
            Triple("beach", R.string.settings_beach, R.drawable.ic_beach),
            Triple("nature", R.string.settings_nature, R.drawable.ic_mountain),
            Triple("food", R.string.settings_food, R.drawable.ic_food),
            Triple("culture", R.string.settings_culture, R.drawable.ic_culture)
        )
        if (dashboard.interests.isEmpty()) {
            content.addView(ui.text("Chưa chọn sở thích du lịch.", 13f, color = ProfileUi.MUTED))
            return
        }
        val bgs = listOf(0xFFDEF2EF.toInt(), 0xFFE4F1E5.toInt(), 0xFFFCEEE5.toInt(), 0xFFEFE9F6.toInt())
        val tints = listOf(0xFF0A5C6B.toInt(), 0xFF2B7A3E.toInt(), 0xFFC04B22.toInt(), 0xFF6D3499.toInt())
        content.addView(ui.row().apply {
            categories.forEachIndexed { index, (interestId, title, icon) ->
                if (interestId !in dashboard.interests) return@forEachIndexed
                val gap = if (childCount > 0) ui.dp(8) else 0
                addView(ui.column().apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap }
                    gravity = Gravity.CENTER
                    setPadding(ui.dp(2), ui.dp(10), ui.dp(2), ui.dp(10))
                    background = ui.rounded(bgs[index], 16)
                    addView(ui.icon(icon, 22, tints[index]).apply { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL })
                    ui.addGap(this, 6)
                    addView(ui.text(getString(title), 10.5f, true, tints[index]).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(-1, -2))
                    setOnClickListener { startActivity(ProfilePreferencesActivity.intent(requireContext(), "interests")) }
                    isFocusable = true
                })
            }
        })
    }
    private fun savedCollection() {
        val content = content ?: return
        val dashboard = viewModel.dashboard
        val totalSaved = dashboard.totalSavedCount
        val catalog = CatalogRepository.from(requireContext())
        val previews = dashboard.savedCatalogIds.asSequence().mapNotNull { id -> catalog.cachedPlace(id)?.takeIf { it.id == id } }
            .map { Triple(it.name, it.imageUrl, R.drawable.bg_place_placeholder) }
            .plus(dashboard.saved.asSequence().map { Triple(it.title, null, it.image) })
            .take(3).toList()
        content.addView(ui.card(14).apply {
            if (previews.isNotEmpty()) {
                val gallery = ui.row()
                previews.forEachIndexed { index, (_, url, res) ->
                    gallery.addView(ImageView(requireContext()).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ui.dp(82), 1f).apply { if (index > 0) marginStart = ui.dp(8) }
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = ui.rounded(ProfileUi.PALE, 12)
                        clipToOutline = true
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        TripImages.load(this, url, res.takeIf { it != 0 } ?: R.drawable.bg_place_placeholder, 240)
                    })
                }
                addView(gallery)
                ui.addGap(this, 12)
            }
            addView(ui.text("Những nơi muốn đến",16f,true)); ui.addGap(this,5)
            val summary=when {
                previews.isNotEmpty() -> previews.take(2).joinToString(" · ") { it.first }
                totalSaved > 0 -> "Chạm để xem các địa điểm đã lưu từ danh mục"
                else -> "Lưu các địa điểm bạn yêu thích khi khám phá"
            }
            addView(ui.text(summary,12f,color=ProfileUi.MUTED))
            ui.addGap(this,5); addView(ui.text("$totalSaved địa điểm đã lưu",11f,color=ProfileUi.MUTED))
            setOnClickListener { openList("wishlist") }; isFocusable=true
        })
    }
    private fun openList(page: String) {
        startActivity(ProfileCollectionActivity.intent(requireContext(), page))
    }
    private fun configureNavigation(root: View) {
        listOf(Triple(R.id.tab_home_icon,R.id.tab_home_text,false),Triple(R.id.tab_explore_icon,R.id.tab_explore_text,false),Triple(R.id.tab_trips_icon,R.id.tab_trips_text,false),Triple(R.id.tab_profile_icon,R.id.tab_profile_text,true)).forEach { (iconId,textId,active) ->
            root.findViewById<ImageView>(iconId).apply { if(active) setBackgroundResource(R.drawable.bg_nav_active) else background=null; imageTintList=ColorStateList.valueOf(if(active) Color.WHITE else ProfileUi.MUTED) }
            root.findViewById<TextView>(textId).apply { setTextColor(if(active) ProfileUi.TEAL else ProfileUi.MUTED); typeface=ResourcesCompat.getFont(requireContext(),if(active) R.font.inter_bold else R.font.inter_regular) }
        }
        root.findViewById<View>(R.id.tab_profile).apply { isSelected=true; setOnClickListener { scroll?.smoothScrollTo(0,0) } }
        root.findViewById<View>(R.id.tab_home).setOnClickListener { openTab(R.id.homeFragment, MainActivity::class.java) }
        root.findViewById<View>(R.id.tab_explore).setOnClickListener {
            if (requireActivity() is MainActivity) {
                openTab(R.id.exploreFragment, MainActivity::class.java)
            } else {
                startActivity(MainActivity.exploreIntent(requireContext()))
                requireActivity().finish()
            }
        }
        root.findViewById<View>(R.id.tab_trips).setOnClickListener {
            if (requireActivity() is MainActivity) {
                openTab(R.id.tripsFragment, MainActivity::class.java)
            } else {
                startActivity(MainActivity.tripsIntent(requireContext()))
                requireActivity().finish()
            }
        }
    }

    /** Đi đến các tab ngang cấp trong MainActivity hoặc mở bằng intent trực tiếp. */
    private fun openTab(destination: Int, fallback: Class<*>) {
        if (requireActivity() is MainActivity) {
            val nav = findNavController()
            if (nav.currentDestination?.id == destination) return
            if (destination != R.id.homeFragment || !nav.popBackStack(R.id.homeFragment, false)) {
                nav.navigate(destination)
            }
        } else {
            TabNav.openTab(requireActivity(), fallback)
        }
    }
}
