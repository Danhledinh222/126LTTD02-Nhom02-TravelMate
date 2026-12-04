package com.example.travelmate.ui.journal

import android.os.Bundle
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.example.travelmate.R
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.profile.ProfileUi

/** Uses the shared full Google Map and provides the same selection through an accessible stop list. */
internal class JournalRouteSection(
    private val activity: AppCompatActivity,
    state: Bundle?,
    private val trips: TripRepository,
    private val expand: (String?) -> Unit,
    private val scopeIsCurrent: () -> Boolean,
    private val openEntry: (String) -> Unit
) {
    private val components = JournalUi(activity)
    private val ui = components.ui
    private var trip: ManualTrip? = null
    private var route: JournalRoute? = null
    private var selected = state?.getString(SELECTED)
    private var returnedStop = state?.getString(RETURNED_STOP)
    private var stopScrollX = state?.getInt(STOP_SCROLL) ?: 0
    private var map: InlineGoogleMapView? = null
    private val count = ui.text("", 13f, color = ProfileUi.MUTED).apply {
        id = R.id.journal_route_status
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val mapSlot = ui.column()
    private val expandButton = components.action(activity.getString(R.string.journal_route_expand), primary = false) {
        if (scopeIsCurrent() && route?.visits?.isNotEmpty() == true) expand(selected)
    }.apply { id = R.id.journal_route_expand }
    private val hint = ui.text("Chạm ghim hoặc chọn điểm dừng bên dưới để xem ký ức. Đường nối chỉ minh họa các điểm đã ghé, không phải đường đã đi.", 11.5f, color = ProfileUi.MUTED)
    private val choices = ui.row()
    private val stopStrip = HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled = false
        addView(choices)
    }
    private val details = ui.column().apply { id = R.id.journal_route_details }
    val view = components.card(14).apply {
        id = R.id.journal_route_section
        visibility = View.GONE
        addView(ui.text("Bản đồ hành trình", 18f, true).apply { ViewCompat.setAccessibilityHeading(this, true) })
        ui.addGap(this, 8)
        addView(count)
        addView(mapSlot)
        addView(expandButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        addView(hint.apply { setPadding(0, ui.dp(8), 0, ui.dp(8)) })
        addView(stopStrip)
        addView(details)
    }

    fun bind(trip: ManualTrip?, data: JournalRoute? = null) {
        val oldTrip = this.trip
        val oldRoute = route
        this.trip = trip
        route = data
        view.visibility = if (trip == null || data == null) View.GONE else View.VISIBLE
        if (trip == null || data == null) {
            removeMap()
            choices.removeAllViews()
            details.removeAllViews()
            return
        }
        if (oldTrip?.id != null && oldTrip.id != trip.id) selected = null
        val previousSelection = selected
        returnedStop?.let { selected = it }
        returnedStop = null
        if (data.visits.none { it.stop.id == selected }) selected = null
        val selectionChanged = previousSelection != selected
        val visitsChanged = oldRoute?.visits != data.visits
        count.text = if (data.visits.isEmpty()) "Chưa ghi nhận địa điểm tham quan."
            else "${data.visits.size} địa điểm đã ghi nhận tham quan"
        hint.visibility = if (data.visits.isEmpty()) View.GONE else View.VISIBLE
        expandButton.visibility = hint.visibility
        if (visitsChanged) bindStops(data.visits.map { it.stop })
        if (selectionChanged || oldRoute != data || oldTrip?.id != trip.id) bindSelected()
        if (selectionChanged && selected != null) scrollToSelected()
        if (data.visits.isEmpty()) removeMap()
        else if (map == null || selectionChanged || visitsChanged || oldTrip != trip) bindMap(trip)
    }

    private fun bindMap(trip: ManualTrip) {
        val inline = map ?: InlineGoogleMapView(activity).apply {
            id = R.id.journal_route_map
            contentDescription = "Google Maps · Địa điểm đã tham quan"
            background = ui.rounded(JournalUi.MINT, 14)
            clipToOutline = true
        }
        inline.showInteractiveTripRoute(trip, visitedOnly = true, selectedStopId = selected) { stop ->
            // Ignore a late callback from a route that has since been replaced.
            if (scopeIsCurrent() && this.trip?.id == trip.id && select(stop.id)) {
                choices.findViewWithTag<View>(stopTag(stop.id))?.let { chip -> stopStrip.smoothScrollTo(chip.left, 0) }
            }
        }
        if (map == null) {
            map = inline
            mapSlot.addView(inline, LinearLayout.LayoutParams(-1, ui.dp(240)).apply { topMargin = ui.dp(8) })
        }
    }

    private fun removeMap() {
        mapSlot.removeAllViews()
        map = null
    }

    private fun bindStops(visits: List<TripStop>) {
        val x = if (choices.childCount == 0) stopScrollX else stopStrip.scrollX
        choices.removeAllViews()
        stopStrip.visibility = if (visits.isEmpty()) View.GONE else View.VISIBLE
        for ((index, stop) in visits.withIndex()) {
            choices.addView(components.action("${index + 1}. ${stop.title}", primary = false) {
                if (scopeIsCurrent() && select(stop.id)) trip?.let(::bindMap)
            }.apply {
                tag = stopTag(stop.id)
                contentDescription = "Điểm đã tham quan ${index + 1}: ${stop.title}"
                maxWidth = ui.dp(240)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(8) })
        }
        stopStrip.post {
            val chip = choices.findViewWithTag<View>(stopTag(selected))
            stopStrip.scrollTo(chip?.left ?: x, 0)
        }
    }

    fun returnToStop(id: String) {
        // Results can arrive before the recreated reader's first bind. If the stop was added
        // while away, resolve it from the next refresh rather than substituting another visit.
        if (route?.visits?.any { it.stop.id == id } != true) {
            returnedStop = id
        } else if (select(id)) {
            trip?.let(::bindMap)
            scrollToSelected()
        }
    }

    private fun scrollToSelected() {
        stopStrip.post {
            choices.findViewWithTag<View>(stopTag(selected))?.let { stopStrip.scrollTo(it.left, 0) }
        }
    }

    private fun select(id: String): Boolean {
        if (route?.visits?.any { it.stop.id == id } != true || selected == id) return false
        selected = id
        bindSelected()
        return true
    }

    private fun bindSelected() {
        for (index in 0 until choices.childCount) {
            val chip = choices.getChildAt(index)
            chip.isSelected = chip.tag == stopTag(selected)
            chip.background = ui.rounded(if (chip.isSelected) JournalUi.MINT else android.graphics.Color.WHITE,
                14, JournalUi.BORDER)
        }
        details.removeAllViews()
        val data = route ?: return
        val stop = data.visits.firstOrNull { it.stop.id == selected }?.stop ?: return
        val linked = data.forStop(stop.id)
        ui.addGap(details, 12)
        details.addView(ui.text(stop.title, 14f, true, ProfileUi.TEAL).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        details.addStopMemories(activity, trips, trip ?: return, stop, linked, scopeIsCurrent, openEntry)
    }

    fun save(state: Bundle) {
        state.putString(SELECTED, selected)
        state.putString(RETURNED_STOP, returnedStop)
        state.putInt(STOP_SCROLL, stopStrip.scrollX)
    }

    companion object {
        private const val RETURNED_STOP = "journal_map_returned_stop"
        private const val SELECTED = "journal_map_selected"
        private const val STOP_SCROLL = "journal_map_stop_scroll"
        private fun stopTag(id: String?) = "journal_route_stop:$id"
    }
}
