package com.example.travelmate.data.remote

import org.json.JSONObject
import java.io.IOException

internal enum class AdminReviewFilter(val wireValue: String) {
    ALL("all"), REPORTED("reported"), VALID("valid"), HIDDEN("hidden")
}

internal enum class AdminReviewDecision(val wireValue: String) {
    KEEP("keep"), HIDE("hide"), REMOVE("remove")
}

internal data class AdminReview(
    val ticket: String,
    val placeName: String,
    val author: String,
    val stars: Int,
    val text: String,
    val updatedAt: String,
    val status: AdminReviewFilter,
    val reportReason: String?
)

internal data class AdminReviewPage(val count: Int, val reportedCount: Int, val page: Int,
                                    val hasMore: Boolean, val items: List<AdminReview>)

internal class AdminReviewApiException(val statusCode: Int) : IOException("Không thể kiểm duyệt đánh giá.")

private val ticketPattern = Regex("[A-Za-z0-9_-]{1,4096}")
private val timestampPattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,7})?Z")
internal const val ADMIN_REVIEW_MAX_PAGE = 1_000_000
internal fun isReviewTicket(value: String) = ticketPattern.matches(value)

internal fun parseAdminReviewPage(raw: String, filter: AdminReviewFilter, page: Int, pageSize: Int): AdminReviewPage? {
    fun JSONObject.count(key: String) = (opt(key) as? Long)?.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()
    fun JSONObject.string(key: String, max: Int) = (opt(key) as? String)?.takeIf { it.isNotBlank() && it.length <= max }
    val root = AdminPlaceJson.parse(raw)?.takeIf { it.length() == 5 && it.count("page") == page } ?: return null
    val count = root.count("count") ?: return null
    val reported = root.count("reportedCount") ?: return null
    if ((filter == AdminReviewFilter.ALL && reported > count) || (filter == AdminReviewFilter.REPORTED && reported != count)) return null
    val hasMore = root.opt("hasMore") as? Boolean ?: return null
    val rows = root.optJSONArray("items") ?: return null
    if (rows.length() > pageSize || (hasMore && rows.length() != pageSize)) return null
    val tickets = hashSetOf<String>()
    val items = buildList {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index)?.takeIf { it.length() == 8 } ?: return null
            val ticket = row.string("ticket", 4096)?.takeIf { isReviewTicket(it) && tickets.add(it) } ?: return null
            val place = row.string("placeName", 200) ?: return null
            val author = row.string("author", 150)?.takeUnless { '@' in it } ?: return null
            val text = row.string("text", 2000) ?: return null
            val stars = row.count("stars")?.takeIf { it in 1..5 } ?: return null
            val updatedAt = row.string("updatedAt", 28)?.takeIf(timestampPattern::matches) ?: return null
            val status = AdminReviewFilter.entries.firstOrNull { it.wireValue == row.opt("status") }
                ?.takeUnless { it == AdminReviewFilter.ALL || (filter != AdminReviewFilter.ALL && it != filter) } ?: return null
            val reason = when (val value = row.opt("reportReason")) {
                JSONObject.NULL -> null
                is String -> value.takeIf { status == AdminReviewFilter.REPORTED && it.length <= 500 } ?: return null
                else -> return null
            }
            add(AdminReview(ticket, place, author, stars, text, updatedAt, status, reason))
        }
    }
    return AdminReviewPage(count, reported, page, hasMore, items)
}
