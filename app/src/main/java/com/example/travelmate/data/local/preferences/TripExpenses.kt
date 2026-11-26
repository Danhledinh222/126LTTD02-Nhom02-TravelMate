package com.example.travelmate.data.local.preferences
import com.example.travelmate.domain.model.ExpenseItem
import android.content.Context
import com.example.travelmate.data.repository.TripRepository
import org.json.JSONArray

const val MAX_AMOUNT = 999_999_999_999L

object TripExpenses {
    const val PREFS_EXPENSES = "travelmate_trip_expenses"
    const val MAX_AMOUNT = com.example.travelmate.data.local.preferences.MAX_AMOUNT

    fun load(context: Context, tripId: String): List<ExpenseItem> =
        TripRepository.from(context).expenses(tripId)

    internal fun decodeLegacy(json: String): List<ExpenseItem> {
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

    fun forStop(context: Context, tripId: String, stopId: String): ExpenseItem? =
        TripRepository.from(context).expenseForStop(tripId, stopId)

    fun save(context: Context, tripId: String, item: ExpenseItem) =
        TripRepository.from(context).saveExpense(tripId, item)

    fun saveForStop(
        context: Context,
        tripId: String,
        stopId: String,
        title: String,
        amount: Long,
        date: String,
        note: String = ""
    ) = TripRepository.from(context).saveExpenseForStop(tripId, stopId, title, amount, date, note)

    fun removeForStop(context: Context, tripId: String, stopId: String) =
        TripRepository.from(context).removeExpensesForStop(tripId, stopId)

    fun remove(context: Context, tripId: String, itemId: String) =
        TripRepository.from(context).removeExpense(tripId, itemId)

    fun total(context: Context, tripId: String): Long =
        load(context, tripId).sumOf { it.amount }
}
