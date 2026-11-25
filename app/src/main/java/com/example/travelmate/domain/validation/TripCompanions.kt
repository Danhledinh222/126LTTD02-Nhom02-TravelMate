package com.example.travelmate.domain.validation
/** Quy tắc chung cho người đồng hành: không suy ra mối quan hệ chỉ từ số người. */
object TripCompanions {
    const val SOLO = "Một mình"
    const val COUPLE = "Cặp đôi"
    const val GROUP = "Đi theo nhóm"
    const val FRIENDS = "Bạn bè"
    const val FAMILY = "Gia đình"

    data class Selection(val people: Int, val type: String)

    fun withCount(count: Int, currentType: String): Selection {
        val people = count.coerceIn(1, 20)
        val type = when {
            people == 1 -> SOLO
            currentType == COUPLE && people == 2 -> COUPLE
            currentType == FRIENDS || currentType == FAMILY -> currentType
            else -> GROUP
        }
        return Selection(people, type)
    }

    fun withType(type: String, currentPeople: Int): Selection = when (type) {
        SOLO -> Selection(1, SOLO)
        COUPLE -> Selection(2, COUPLE)
        else -> withCount(currentPeople.coerceIn(2, 20), type)
    }
}
