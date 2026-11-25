package com.example.travelmate.ui.trip
import android.os.Bundle
import java.util.UUID

/** Chỉ chứa dữ liệu nhập chưa lưu, không chứa lệnh chờ thực thi sau khi tạo lại màn hình. */
internal data class TripDialogDraft(
    val type: Type,
    var input: String,
    var amount: String = "",
    val expenseId: String? = null,
    val newExpenseId: String = UUID.randomUUID().toString(),
    var focusedInputId: Int = 0
) {
    enum class Type { RENAME, BUDGET, EXPENSE }

    fun toBundle() = Bundle().apply {
        putString("type", type.name)
        putString("input", input)
        putString("amount", amount)
        putString("expense_id", expenseId)
        putString("new_expense_id", newExpenseId)
        putInt("focused_input_id", focusedInputId)
    }

    companion object {
        fun fromBundle(bundle: Bundle?): TripDialogDraft? {
            bundle ?: return null
            val type = Type.values().firstOrNull { it.name == bundle.getString("type") } ?: return null
            return TripDialogDraft(
                type = type,
                input = bundle.getString("input").orEmpty(),
                amount = bundle.getString("amount").orEmpty(),
                expenseId = bundle.getString("expense_id"),
                newExpenseId = bundle.getString("new_expense_id") ?: UUID.randomUUID().toString(),
                focusedInputId = bundle.getInt("focused_input_id")
            )
        }
    }
}
