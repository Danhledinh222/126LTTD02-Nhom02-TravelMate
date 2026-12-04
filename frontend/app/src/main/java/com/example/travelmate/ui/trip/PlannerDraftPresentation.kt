package com.example.travelmate.ui.trip

import android.content.Intent
import com.example.travelmate.data.remote.PlannerOrigin

/** A generic incoming editor draft (e.g. a copied trip) need not have a planner origin. */
internal object PlannerDraftPresentation {
    private const val EXTRA_SOURCE = "planner_draft_source"

    private const val EXTRA_OPEN_DAYS = "planner_initial_open_days"

    fun attach(intent: Intent, origin: PlannerOrigin, openDays: List<Int>): Intent =
        intent.putExtra(EXTRA_SOURCE, origin.code).putExtra(EXTRA_OPEN_DAYS, openDays.toIntArray())

    fun heading(intent: Intent): String = when (intent.getStringExtra(EXTRA_SOURCE)) {
        PlannerOrigin.CATALOG.code -> "Bản nháp từ danh mục"
        PlannerOrigin.GEMINI.code -> "Lịch trình AI đề xuất"
        else -> "Bản nháp lịch trình"
    }

    fun description(intent: Intent): String = when (intent.getStringExtra(EXTRA_SOURCE)) {
        PlannerOrigin.CATALOG.code -> "TravelMate xếp các địa điểm đã xác minh theo nhịp độ và sở thích của bạn, không dùng đề xuất AI. Bạn có thể chỉnh sửa trước khi lưu."
        PlannerOrigin.GEMINI.code -> "AI đề xuất thứ tự và thời gian cho các địa điểm đã xác minh. Bạn có thể chỉnh sửa trước khi lưu."
        else -> "Bạn có thể chỉnh sửa các điểm dừng và thời gian trước khi lưu."
    } + intent.getIntArrayExtra(EXTRA_OPEN_DAYS)?.takeIf { it.isNotEmpty() }?.let { days ->
        " Ngày để trống trong bản nháp ban đầu: ${days.joinToString(", ") { (it + 1).toString() }}."
    }.orEmpty()
}
