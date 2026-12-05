package com.example.travelmate.ui.journal

import android.text.TextUtils
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.ui.trip.StopJournalActions

/** The same native controls work in the reader and on the expanded map, even without a pin. */
internal fun LinearLayout.addStopMemories(
    activity: AppCompatActivity, trips: TripRepository, trip: ManualTrip, stop: TripStop,
    entries: List<JournalEntry>, scopeIsCurrent: () -> Boolean, openEntry: (String) -> Unit
) {
    val components = JournalUi(activity)
    val ui = components.ui
    ui.addGap(this, 8)
    addView(components.action(activity.getString(R.string.journal_route_write_stop), icon = R.drawable.ic_journal_pencil) {
        if (!scopeIsCurrent()) return@action
        activity.startActivity(JournalEditActivity.intent(
            activity, trip.id, stopId = stop.id, initialTitle = stop.title,
            initialDate = StopJournalActions.date(trips, trip, stop),
            requireVisitedStop = true, scopeKey = trips.storageScopeKey
        ))
    }.apply { id = R.id.journal_route_write_stop })
    val published = entries.filter { it.tripId == trip.id && it.stopId == stop.id && !it.isDraft }
    if (published.isEmpty()) {
        ui.addGap(this, 4)
        addView(ui.text(activity.getString(R.string.journal_route_no_memories), 12f, color = ProfileUi.MUTED))
    }
    for (entry in published) {
        ui.addGap(this, 8)
        addView(journalMemoryPreview(activity, entry, scopeIsCurrent, openEntry))
    }
}

/** A preview reads only this entry's saved content; itinerary artwork is never a journal photo. */
internal fun journalMemoryPreview(
    activity: AppCompatActivity,
    entry: JournalEntry,
    scopeIsCurrent: () -> Boolean,
    openEntry: (String) -> Unit
): View {
    val components = JournalUi(activity)
    val ui = components.ui
    return components.card(12).apply {
        tag = "journal_memory_preview:${entry.id}"
        addView(ui.text(JournalUi.entryTitle(entry), 15f, true))
        if (entry.body.isNotBlank()) {
            ui.addGap(this, 6)
            addView(ui.text(entry.body, 13f, color = ProfileUi.MUTED).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        entry.photos.firstOrNull { it.isNotBlank() }?.let { reference ->
            ui.addGap(this, 8)
            val image = ImageView(activity).apply {
                id = R.id.journal_route_memory_photo
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "Ảnh đã lưu · ${JournalUi.entryTitle(entry)}"
                visibility = View.INVISIBLE
                isFocusable = true
                setOnClickListener { if (scopeIsCurrent()) JournalImages.show(activity, reference) }
            }
            val unavailable = ui.text("Không thể tải ảnh đã lưu.", 12f, color = ProfileUi.MUTED).apply { visibility = View.GONE }
            addView(image, LinearLayout.LayoutParams(-1, ui.dp(130)))
            addView(unavailable)
            JournalImages.load(image, reference) { success ->
                if (scopeIsCurrent()) {
                    image.visibility = if (success) View.VISIBLE else View.GONE
                    unavailable.visibility = if (success) View.GONE else View.VISIBLE
                }
            }
        }
        ui.addGap(this, 8)
        addView(components.action("Đọc trang nhật ký", primary = false) {
            if (scopeIsCurrent()) openEntry(entry.id)
        }.apply { tag = "journal_read_memory:${entry.id}" })
    }
}
