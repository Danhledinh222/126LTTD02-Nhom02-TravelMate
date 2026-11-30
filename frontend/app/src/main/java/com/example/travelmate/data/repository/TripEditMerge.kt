package com.example.travelmate.data.repository

import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop

/** PUT replaces both collections. Apply only the editor's changes to the freshly fetched trip. */
internal object TripEditMerge {
    fun apply(base: ManualTrip, draft: ManualTrip, latest: ManualTrip): ManualTrip? {
        if (base.id != draft.id || base.id != latest.id) return null
        val baseStops = base.stops.associateBy { it.id }
        val draftStops = draft.stops.associateBy { it.id }
        val latestStops = latest.stops.associateBy { it.id }
        val changed = draft.stops.mapNotNull { stop ->
            val original = baseStops[stop.id]
            if (original == null) return@mapNotNull stop
            if (stop == original) return@mapNotNull latestStops[stop.id]
            val current = latestStops[stop.id] ?: return null
            mergeStop(original, stop, current)
        }.associateBy { it.id }
        val removed = baseStops.keys - draftStops.keys
        val orderChanged = draft.stops.map { it.id }.filter { it in baseStops } !=
            base.stops.map { it.id }.filter { it in draftStops }
        val order = if (orderChanged) draft.stops.map { it.id } + latest.stops.map { it.id }
            else latest.stops.map { it.id } + draft.stops.map { it.id }
        val stops = order.distinct().filterNot { it in removed }.mapNotNull { changed[it] ?: latestStops[it] }
        val destinationChanged = draft.destinationId != base.destinationId || draft.destinationName != base.destinationName
        return latest.copy(
            name = field(base.name, draft.name, latest.name),
            destinationId = if (destinationChanged) draft.destinationId else latest.destinationId,
            destinationName = if (destinationChanged) draft.destinationName else latest.destinationName,
            startDate = field(base.startDate, draft.startDate, latest.startDate),
            endDate = field(base.endDate, draft.endDate, latest.endDate),
            budget = field(base.budget, draft.budget, latest.budget),
            people = field(base.people, draft.people, latest.people),
            travelType = field(base.travelType, draft.travelType, latest.travelType),
            interests = field(base.interests, draft.interests, latest.interests),
            pace = field(base.pace, draft.pace, latest.pace),
            coverImageUrl = field(base.coverImageUrl, draft.coverImageUrl, latest.coverImageUrl),
            stops = stops
        )
    }

    fun preserveExpenses(expenses: List<ExpenseItem>, stops: List<TripStop>): List<ExpenseItem> {
        val ids = stops.map { it.id }.toSet()
        return expenses.map { if (it.stopId != null && it.stopId !in ids) it.copy(stopId = null) else it }
    }

    private fun mergeStop(base: TripStop, draft: TripStop, latest: TripStop): TripStop {
        // Keep the place identity and its snapshot together on concurrent edits.
        val source = if (draft.placeId != base.placeId || draft.snapshotCoordinates != base.snapshotCoordinates) draft else latest
        val point = source.snapshotCoordinates
        return latest.copy(
            title = field(base.title, draft.title, latest.title),
            category = field(base.category, draft.category, latest.category),
            image = field(base.image, draft.image, latest.image),
            imageName = field(base.imageName, draft.imageName, latest.imageName),
            imageUrl = field(base.imageUrl, draft.imageUrl, latest.imageUrl),
            cost = field(base.cost, draft.cost, latest.cost),
            day = field(base.day, draft.day, latest.day),
            time = field(base.time, draft.time, latest.time),
            description = field(base.description, draft.description, latest.description),
            placeId = source.placeId,
            latitude = point?.latitude,
            longitude = point?.longitude
        )
    }

    private fun <T> field(base: T, draft: T, latest: T): T = if (draft == base) latest else draft
}
