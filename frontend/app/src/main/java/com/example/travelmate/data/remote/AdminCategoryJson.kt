package com.example.travelmate.data.remote

import org.json.JSONObject
import java.io.IOException

internal val adminCategoryCodePattern = Regex("[a-z0-9][a-z0-9_-]{0,63}")
internal val adminCategoryIcons = listOf("beach", "nature", "food", "culture", "city", "star")
internal val adminCategoryVersionPattern = Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")

internal data class AdminCategory(
    val code: String,
    val name: String,
    val description: String,
    val icon: String,
    val isHidden: Boolean,
    val isBuiltIn: Boolean,
    val placeCount: Int,
    val version: String
)

internal data class AdminCategoryDraft(val code: String, val name: String, val description: String, val icon: String)

internal class AdminCategoryApiException(val status: Int, val problem: String?) : IOException()

internal object AdminCategoryJson {
    fun list(body: String): List<AdminCategory>? {
        val array = AdminPlaceJson.parseArray(body) ?: return null
        val seen = hashSetOf<String>()
        return buildList {
            for (i in 0 until array.length()) {
                val category = array.optJSONObject(i)?.let(::row) ?: return null
                if (!seen.add(category.code)) return null
                add(category)
            }
        }
    }

    fun single(body: String): AdminCategory? = AdminPlaceJson.parse(body)?.let(::row)

    private fun row(value: JSONObject): AdminCategory? {
        val code = (value.opt("code") as? String)?.takeIf(adminCategoryCodePattern::matches) ?: return null
        val name = (value.opt("name") as? String)?.takeIf { it.isNotBlank() && it.length <= 80 } ?: return null
        val description = (value.opt("description") as? String)?.takeIf { it.length <= 500 } ?: return null
        val icon = (value.opt("icon") as? String)?.takeIf { it in adminCategoryIcons } ?: return null
        val hidden = value.opt("isHidden") as? Boolean ?: return null
        val builtIn = value.opt("isBuiltIn") as? Boolean ?: return null
        val count = (value.opt("placeCount") as? Long)?.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt() ?: return null
        val version = (value.opt("version") as? String)?.takeIf(adminCategoryVersionPattern::matches) ?: return null
        return AdminCategory(code, name, description, icon, hidden, builtIn, count, version)
    }
}
