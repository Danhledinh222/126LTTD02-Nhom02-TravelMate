package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.DestinationSpec
import org.json.JSONObject

/**
 * Bộ chuyển đổi tương thích cho địa điểm tùy chỉnh của người dùng.
 * Dữ liệu hiện tại được lưu qua [DestinationRepository] (Room); SharedPreferences cũ chỉ dùng để nhập một lần.
 */
class DestinationLocalData(context: Context) {
    private val appContext = context.applicationContext

    fun save(spec: DestinationSpec) {
        DestinationRepository.from(appContext).saveLocalPlace(spec)
    }

    fun find(id: String): DestinationSpec? =
        DestinationRepository.from(appContext).findLocalPlace(id)

    fun all(): List<DestinationSpec> =
        DestinationRepository.from(appContext).localPlaces()

    companion object {
        internal const val PREFS_NAME = "travelmate_local_places"

        internal fun legacyAll(context: Context): List<DestinationSpec> {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.all.entries.mapNotNull { (id, value) ->
                decodeLegacy(id, value as? String)
            }
        }

        internal fun decodeLegacy(id: String, rawJson: String?): DestinationSpec? = runCatching {
            val obj = JSONObject(rawJson ?: return null)
            if (id.isBlank()) return null
            val area = obj.getString("area")
            val time = obj.optString("time").takeIf { it.isNotBlank() && it != "null" } ?: "Chưa cập nhật"
            val mapFeature = obj.optString("mapFeature").takeIf { it.isNotBlank() && it != "null" } ?: ""
            val regionBadge = obj.optString("regionBadge").takeIf { it.isNotBlank() && it != "null" } ?: area
            val lat = obj.optDouble("latitude").takeIf { it.isFinite() }
            val lng = obj.optDouble("longitude").takeIf { it.isFinite() }
            val hasCoordinates = validCoordinates(lat, lng)
            DestinationSpec(
                id = id,
                name = obj.getString("name"),
                regionBadge = regionBadge,
                image = obj.getInt("image"),
                highlights = obj.getString("category"),
                rating = "Chưa cập nhật",
                match = "Địa điểm trong lịch trình",
                description = obj.getString("description"),
                time = time,
                duration = "Chưa cập nhật",
                budget = obj.getString("budget"),
                locationArea = area,
                locationTitle = obj.optString("locationTitle").takeIf { it.isNotBlank() && it != "null" } ?: obj.getString("name"),
                locationSubtitle = obj.optString("locationSubtitle").takeIf { it.isNotBlank() && it != "null" }
                    ?: if (hasCoordinates) area else "Chưa cập nhật vị trí chính xác",
                mapArea = area,
                mapFeature = mapFeature,
                latitude = if (hasCoordinates) lat else null,
                longitude = if (hasCoordinates) lng else null,
                reviewCount = 0,
                reviews = emptyList(),
                suggestions = emptyList(),
                category = obj.getString("category"),
                areaId = obj.optString("areaId").takeIf { it.isNotBlank() && it != "null" }
            )
        }.getOrNull()

        private fun validCoordinates(lat: Double?, lng: Double?): Boolean =
            lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
                lat in -90.0..90.0 && lng in -180.0..180.0
    }
}

fun destinationSpec(context: Context, id: String): DestinationSpec? =
    DestinationCatalog.find(id) ?: DestinationRepository.from(context).findLocalPlace(id)
