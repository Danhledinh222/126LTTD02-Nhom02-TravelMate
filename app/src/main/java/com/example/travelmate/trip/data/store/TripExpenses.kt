package com.example.travelmate.trip.data.store
import com.example.travelmate.trip.model.ExpenseItem
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

const val MAX_AMOUNT = 999_999_999_999L

object TripExpenses {
    const val PREFS_EXPENSES = "travelmate_trip_expenses"
    const val MAX_AMOUNT = com.example.travelmate.trip.data.store.MAX_AMOUNT

    @Synchronized
    fun load(context: Context, tripId: String): List<ExpenseItem> {
        val prefs = context.getSharedPreferences(PREFS_EXPENSES, Context.MODE_PRIVATE)
        val json = prefs.getString("exp_$tripId", null) ?: return emptyList()
        return try {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = if (obj.has("id") && !obj.isNull("id")) {
                        obj.optString("id").takeIf { it.isNotBlank() } ?: "legacy_$i"
                    } else {
                        "legacy_$i"
                    }
                    val title = if (obj.has("title") && !obj.isNull("title")) obj.optString("title", "") else ""
                    val amount = obj.optLong("amount", 0L)
                    val date = if (obj.has("date") && !obj.isNull("date")) obj.optString("date", "") else ""
                    val stopId = if (obj.has("stopId") && !obj.isNull("stopId")) {
                        obj.optString("stopId").takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    val note = if (obj.has("note") && !obj.isNull("note")) obj.optString("note", "") else ""
                    add(ExpenseItem(title = title, amount = amount, date = date, id = id, stopId = stopId, note = note))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun forStop(context: Context, tripId: String, stopId: String): ExpenseItem? {
        if (stopId.isBlank()) return null
        return load(context, tripId).firstOrNull { it.stopId == stopId }
    }

    @Synchronized
    fun save(context: Context, tripId: String, item: ExpenseItem) {
        require(item.amount in 0L..MAX_AMOUNT) { "Expense amount must be between 0 and $MAX_AMOUNT: ${item.amount}" }
        require(item.stopId == null || item.stopId.isNotBlank()) { "stopId cannot be blank" }

        val current = load(context, tripId).toMutableList()
        val index = if (!item.stopId.isNullOrBlank()) {
            val byStop = current.indexOfFirst { it.stopId == item.stopId }
            if (byStop >= 0) byStop else current.indexOfFirst { it.id == item.id }
        } else {
            current.indexOfFirst { it.id == item.id }
        }

        if (index >= 0) {
            val existing = current[index]
            current[index] = item.copy(
                id = existing.id,
                date = item.date.ifBlank { existing.date }
            )
        } else {
            current.add(item)
        }
        writeAll(context, tripId, current)
    }

    @Synchronized
    fun saveForStop(
        context: Context,
        tripId: String,
        stopId: String,
        title: String,
        amount: Long,
        date: String,
        note: String = ""
    ) {
        require(stopId.isNotBlank()) { "stopId cannot be blank" }
        require(amount in 0L..MAX_AMOUNT) { "Expense amount must be between 0 and $MAX_AMOUNT: $amount" }

        val current = load(context, tripId).toMutableList()
        val index = current.indexOfFirst { it.stopId == stopId }
        if (index >= 0) {
            val existing = current[index]
            current[index] = existing.copy(
                title = title.ifBlank { existing.title },
                amount = amount,
                date = date.ifBlank { existing.date },
                note = note
            )
        } else {
            current.add(
                ExpenseItem(
                    title = title,
                    amount = amount,
                    date = date,
                    stopId = stopId,
                    note = note
                )
            )
        }
        writeAll(context, tripId, current)
    }

    @Synchronized
    fun removeForStop(context: Context, tripId: String, stopId: String) {
        if (stopId.isBlank()) return
        val current = load(context, tripId).filterNot { it.stopId == stopId }
        writeAll(context, tripId, current)
    }

    @Synchronized
    fun remove(context: Context, tripId: String, itemId: String) {
        if (itemId.isBlank()) return
        val current = load(context, tripId).filterNot { it.id == itemId }
        writeAll(context, tripId, current)
    }

    @Synchronized
    private fun writeAll(context: Context, tripId: String, items: List<ExpenseItem>) {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().apply {
                put("id", it.id)
                put("title", it.title)
                put("amount", it.amount)
                put("date", it.date)
                if (!it.stopId.isNullOrBlank()) {
                    put("stopId", it.stopId)
                }
                if (it.note.isNotBlank()) {
                    put("note", it.note)
                }
            })
        }
        context.getSharedPreferences(PREFS_EXPENSES, Context.MODE_PRIVATE).edit()
            .putString("exp_$tripId", array.toString()).commit()
    }

    @Synchronized
    fun total(context: Context, tripId: String): Long = load(context, tripId).sumOf { it.amount }
}
