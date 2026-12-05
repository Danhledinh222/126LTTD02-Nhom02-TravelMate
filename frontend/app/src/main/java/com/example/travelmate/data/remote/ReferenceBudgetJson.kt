package com.example.travelmate.data.remote

import com.example.travelmate.domain.model.PlaceReferenceBudget
import org.json.JSONObject

/** Keep is distinct from explicit JSON null: older callers editing unrelated fields must not erase a budget. */
sealed interface ReferenceBudgetChange {
    data object Keep : ReferenceBudgetChange
    data object Withdraw : ReferenceBudgetChange
    data class Set(val value: PlaceReferenceBudget) : ReferenceBudgetChange
}

internal object ReferenceBudgetJson {
    private const val MAX_VND = 100_000_000
    private const val MAX_SCOPE = 360

    private fun checked(min: Int?, max: Int?, includes: String?): PlaceReferenceBudget? {
        val scope = includes?.trim() ?: return null
        if (min == null || max == null || min !in 0..max || max > MAX_VND ||
            scope.isEmpty() || scope.length > MAX_SCOPE || scope.any { it.isISOControl() }) return null
        return PlaceReferenceBudget(min, max, scope)
    }

    fun parse(obj: JSONObject): PlaceReferenceBudget? {
        fun integer(key: String): Int? = when (val value = obj.opt(key)) {
            is Int -> value
            is Long -> value.takeIf { it in 0L..MAX_VND.toLong() }?.toInt()
            else -> null
        }
        return checked(integer("minVndPerPerson"), integer("maxVndPerPerson"), obj.opt("includes") as? String)
    }

    /** Blank is never free: clearing all three previously populated inputs explicitly withdraws the estimate. */
    fun fromInputs(min: String, max: String, includes: String, original: PlaceReferenceBudget?): ReferenceBudgetChange? {
        if (min.isBlank() && max.isBlank() && includes.isBlank())
            return if (original == null) ReferenceBudgetChange.Keep else ReferenceBudgetChange.Withdraw
        fun amount(s: String): Int? = s.trim().takeIf { it.all { ch -> ch in '0'..'9' } }?.toIntOrNull()
        val result = checked(amount(min), amount(max), includes) ?: return null
        return if (result == original) ReferenceBudgetChange.Keep else ReferenceBudgetChange.Set(result)
    }

    fun putChange(obj: JSONObject, change: ReferenceBudgetChange) {
        when (change) {
            ReferenceBudgetChange.Keep -> Unit
            ReferenceBudgetChange.Withdraw -> obj.put("referenceBudget", JSONObject.NULL)
            is ReferenceBudgetChange.Set -> {
                val (min, max, includes) = change.value
                val checked = checked(min, max, includes) ?: throw AdminPlaceApiException(400, AdminPlaceErrorReason.VALIDATION)
                obj.put("referenceBudget", JSONObject().put("minVndPerPerson", min).put("maxVndPerPerson", max).put("includes", checked.includes))
            }
        }
    }
}
