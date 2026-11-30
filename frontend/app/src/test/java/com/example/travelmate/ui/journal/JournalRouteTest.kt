package com.example.travelmate.ui.journal

import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.TripStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalRouteTest {
    private fun stop(id: String, visited: Boolean) = TripMapData.Stop(
        TripStop(id, "Same place", "", 0, placeId = "catalog:same"), day = 0, date = "2026-01-01", visited = visited
    )

    private fun entry(id: String, stop: String?, trip: String = "mine", draft: Boolean = false) =
        JournalEntry(id, trip, experienceDate = "2026-01-01", title = "Same place", body = id,
            photos = if (id == "saved") listOf("content://my-album/photo") else emptyList(),
            isDraft = draft, createdAt = 1L, stopId = stop)

    @Test fun onlyConfirmedOccurrencesMakeItIntoTheStopSelectorEvenWhenAllHaveMemories() {
        val rows = listOf(stop("a", true), stop("b", false), stop("c", true), stop("a", true))
        val route = JournalRoute.from("mine", rows, listOf(entry("saved", "a"), entry("written", "b")))
        assertEquals(listOf("a", "c"), route.visits.map { it.stop.id })
        // A confirmed visit without coordinates is still listable, but the reader never creates a point for it.
        assertNull(route.visits.first().point)
        assertTrue(route.forStop("b").isEmpty())
        assertTrue(route.forStop("c").isEmpty())
    }

    @Test fun previewRequiresAnExactTripAndStopAndNeverSuppliesSampleTextOrPhotos() {
        val saved = entry("saved", "a")
        val general = entry("day only", null)
        val otherStop = entry("repeat visit", "b")
        val route = JournalRoute.from("mine", listOf(stop("a", true), stop("b", true)), listOf(
            entry("saved", "a", trip = "not-mine"), general, saved, saved, otherStop, entry("draft", "a", draft = true)
        ))
        assertEquals(listOf(general, saved, otherStop), route.memories)
        assertEquals(listOf(saved), route.forStop("a"))
        assertEquals(listOf("content://my-album/photo"), route.forStop("a").single().photos)
        assertEquals(listOf(otherStop), route.forStop("b"))
        assertTrue(route.forStop("b").single().photos.isEmpty())
        assertTrue(JournalRoute.from("unknown", emptyList(), route.memories).memories.isEmpty())
    }
}
