package com.example.travelmate.data.remote

import org.json.JSONObject

/** Optional SQL catalog fields shared by the public reader and admin editor. */
internal enum class PlaceVisitText(val wireName: String, private val maxLength: Int) {
    TIME("suggestedVisitTime", 120),
    DURATION("suggestedDuration", 80);

    // Check the raw text so trim cannot hide control characters or a line break.
    fun isValidDraft(value: String?): Boolean = value == null || (
        value.none { it.isISOControl() || it == '\u2028' || it == '\u2029' } && value.trim().length <= maxLength
    )

    fun read(obj: JSONObject): String? = (obj.opt(wireName) as? String)
        ?.takeIf { isValidDraft(it) }?.trim()?.takeIf { it.isNotEmpty() }

    fun putDraft(obj: JSONObject, normalized: String?) {
        // Omission preserves the value on PUT; explicit JSON null clears it.
        if (normalized != null) {
            obj.put(wireName, normalized.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
        }
    }
}
