package com.example.travelmate.ui.profile

import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class SavedCatalogCollectionTest {
    private fun place(id: String) = CatalogPlace(
        id, "Địa điểm $id", "", "", "", "", "VN", 0.0, 0.0, "", ""
    )

    @Test fun emptyCollectionDoesNotLoadOrOfferRetryEvenWhenOffline() = runBlocking {
        val state = SavedCatalogCollection.start(emptyList(), { error("No saved IDs") }, offline = true)
        assertFalse(state.canRetry)
        assertFalse(state.isLoading)
        assertEquals(state, state.resolve({ error("No request expected") }, { true }))
    }

    @Test fun offlineShowsOnlyCachedSavedPlacesAndKeepsTheUnresolvedCount() = runBlocking {
        val cache = listOf("one", "unrelated").associateWith(::place)
        val state = SavedCatalogCollection.start(listOf("two", "one"), cache::get, offline = true)
        assertEquals(listOf("one"), state.places.map { it.id })
        assertEquals(1, state.unresolved)
        assertFalse(state.isLoading)
        assertTrue(state.canRetry)
        assertEquals(state, state.resolve({ error("No offline request") }, { true }))
    }

    @Test fun fullyCachedOfflineCollectionDoesNotOfferRetry() = runBlocking {
        val state = SavedCatalogCollection.start(listOf("one"), ::place, offline = true)
        assertTrue(state.offline)
        assertEquals(listOf("one"), state.places.map { it.id })
        assertEquals(0, state.unresolved)
        assertFalse(state.canRetry)
        assertFalse(state.isLoading)
        assertEquals(state, state.resolve({ error("No offline request") }, { true }))
    }

    @Test fun distinguishesMissingFromFailedAndRetriesOnlyUnresolvedIds() = runBlocking {
        val cache = mapOf("one" to place("one"))
        val ids = listOf("missing", "one", "error", "two")
        val start = SavedCatalogCollection.start(ids, cache::get, offline = false)
        assertTrue(start.isLoading)
        val partial = start.resolve({ id ->
            when (id) {
                "missing" -> throw FileNotFoundException()
                "error" -> throw IOException()
                "two" -> place(id)
                else -> error("Unexpected request: $id")
            }
        }, { false })
        assertEquals(ids, partial.ids)
        assertEquals(listOf("one", "two"), partial.places.map { it.id })
        assertEquals(1, partial.missing)
        assertEquals(1, partial.failed)
        assertTrue(partial.canRetry)
        assertFalse(partial.isLoading)

        val retried = mutableListOf<String>()
        val success = partial.retry({ null }, offline = false).resolve({ id ->
            retried += id
            place(id)
        }, { false })
        assertEquals(ids, success.ids)
        assertEquals(listOf("missing", "error"), retried)
        assertEquals(ids, success.places.map { it.id })
        assertFalse(success.canRetry)
        assertFalse(success.isLoading)
    }

    @Test fun retryPreservesMissingAndOfflineIdsAcrossRepeatedAttempts() = runBlocking {
        val ids = listOf("one", "missing", "offline_item")
        val initial = SavedCatalogCollection.start(ids, { null }, offline = false).resolve({ id ->
            when (id) {
                "one" -> place(id)
                "missing" -> throw FileNotFoundException()
                else -> throw IOException()
            }
        }, { false })
        assertEquals(ids, initial.ids)
        assertEquals(1, initial.missing)
        assertEquals(1, initial.failed)

        val offlineRetry = initial.retry({ null }, offline = true)
        assertEquals(ids, offlineRetry.ids)
        assertEquals(listOf("one"), offlineRetry.places.map { it.id })
        assertEquals(1, offlineRetry.missing)
        assertEquals(1, offlineRetry.failed)
        assertTrue(offlineRetry.offline)
        assertTrue(offlineRetry.canRetry)

        val onlineRetry = offlineRetry.retry({ null }, offline = false).resolve({ id ->
            if (id == "missing") throw FileNotFoundException() else place(id)
        }, { false })
        assertEquals(ids, onlineRetry.ids)
        assertEquals(listOf("one", "offline_item"), onlineRetry.places.map { it.id })
        assertEquals(1, onlineRetry.missing)
        assertEquals(0, onlineRetry.failed)
        assertTrue(onlineRetry.canRetry)
    }

    @Test fun disconnectedMidLoadRetainsSuccessAndStopsFurtherRequests() = runBlocking {
        var offline = false
        val start = SavedCatalogCollection.start(listOf("one", "two", "three"), { null }, offline = false)
        val state = start.resolve({ id ->
            when (id) {
                "one" -> place(id)
                "two" -> { offline = true; throw IOException() }
                else -> error("Should stop when disconnected")
            }
        }, { offline })
        assertEquals(listOf("one"), state.places.map { it.id })
        assertEquals(2, state.unresolved)
        assertTrue(state.offline)
        assertTrue(state.canRetry)
        assertFalse(state.isLoading)
    }

    @Test fun unexpectedResponseNeverSubstitutesAnUnrelatedPlace() = runBlocking {
        val start = SavedCatalogCollection.start(listOf("saved"), { place("unrelated") }, offline = false)
        val state = start.resolve({ place("unrelated") }, { false })
        assertTrue(state.places.isEmpty())
        assertEquals(1, state.failed)
        assertTrue(state.canRetry)
    }

    @Test(expected = CancellationException::class)
    fun cancellationDoesNotBecomeAUserVisibleLoadFailure() {
        runBlocking {
            SavedCatalogCollection.start(listOf("one"), { null }, offline = false)
                .resolve({ throw CancellationException() }, { false })
        }
    }
}
