package com.example.travelmate.data.remote

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Unlike Android's JSONTokener, this reader does not coerce non-JSON input (comments, bare keys, etc.). */
internal object AdminPlaceJson {
    fun parse(raw: String): JSONObject? = parseDocument(raw) as? JSONObject

    fun parseArray(raw: String): JSONArray? = parseDocument(raw) as? JSONArray

    private fun parseDocument(raw: String): Any? = try {
        JsonReader(raw.reader()).use { reader ->
            reader.strictness = Strictness.STRICT
            val result = reader.value(0)
            result.takeIf { reader.peek() == JsonToken.END_DOCUMENT }
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    private fun JsonReader.value(depth: Int): Any {
        if (depth > 16) throw IOException()
        return when (peek()) {
            JsonToken.BEGIN_OBJECT -> JSONObject().also { obj ->
                beginObject()
                while (hasNext()) {
                    val key = nextName()
                    if (obj.has(key)) throw IOException()
                    obj.put(key, value(depth + 1))
                }
                endObject()
            }
            JsonToken.BEGIN_ARRAY -> JSONArray().also { array ->
                beginArray()
                while (hasNext()) array.put(value(depth + 1))
                endArray()
            }
            JsonToken.STRING -> nextString()
            JsonToken.NUMBER -> {
                val number = nextString()
                number.toLongOrNull() ?: number.toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw IOException()
            }
            JsonToken.BOOLEAN -> nextBoolean()
            JsonToken.NULL -> { nextNull(); JSONObject.NULL }
            else -> throw IOException()
        }
    }
}
