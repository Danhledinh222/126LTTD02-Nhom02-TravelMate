package com.example.travelmate.destination.data

import android.content.Context
import com.example.travelmate.destination.model.DestinationSpec
import org.json.JSONObject

/** Siêu dữ liệu cho các điểm dừng do người dùng tự tạo trong lịch trình. Không thay bằng địa điểm khác trong danh mục. */
class DestinationLocalData(context: Context) {
    private val prefs = context.getSharedPreferences("travelmate_local_places", Context.MODE_PRIVATE)

    fun save(spec: DestinationSpec) {
        if (DestinationCatalog.supports(spec.id)) return
        val json = JSONObject().apply {
            put("id", spec.id); put("name", spec.name); put("image", spec.image)
            put("description", spec.description); put("category", spec.category)
            put("area", spec.locationArea); put("areaId", spec.areaId)
            put("budget", spec.budget)
            put("time", spec.time)
            put("mapFeature", spec.mapFeature)
            put("regionBadge", spec.regionBadge)
            put("locationTitle", spec.locationTitle)
            put("locationSubtitle", spec.locationSubtitle)
            if (validCoordinates(spec.latitude, spec.longitude)) {
                put("latitude", spec.latitude)
                put("longitude", spec.longitude)
            }
        }
        prefs.edit().putString(spec.id, json.toString()).apply()
    }

    fun find(id: String): DestinationSpec? = runCatching {
        val obj = JSONObject(prefs.getString(id, null) ?: return null)
        val area = obj.getString("area")
        val time = obj.optString("time").takeIf { it.isNotBlank() && it != "null" } ?: "Chưa cập nhật"
        val mapFeature = obj.optString("mapFeature").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val regionBadge = obj.optString("regionBadge").takeIf { it.isNotBlank() && it != "null" } ?: area
        val lat = obj.optDouble("latitude").takeIf { it.isFinite() }
        val lng = obj.optDouble("longitude").takeIf { it.isFinite() }
        val hasCoordinates = validCoordinates(lat, lng)
        DestinationSpec(
            id = id, name = obj.getString("name"), regionBadge = regionBadge,
            image = obj.getInt("image"), highlights = obj.getString("category"),
            rating = "Chưa cập nhật", match = "Địa điểm trong lịch trình",
            description = obj.getString("description"), time = time,
            duration = "Chưa cập nhật", budget = obj.getString("budget"),
            locationArea = area, locationTitle = obj.optString("locationTitle").takeIf { it.isNotBlank() && it != "null" } ?: obj.getString("name"),
            locationSubtitle = obj.optString("locationSubtitle").takeIf { it.isNotBlank() && it != "null" } ?: if (hasCoordinates) area else "Chưa cập nhật vị trí chính xác", mapArea = area,
            mapFeature = mapFeature, latitude = if (hasCoordinates) lat else null, longitude = if (hasCoordinates) lng else null, reviewCount = 0,
            reviews = emptyList(), suggestions = emptyList(), category = obj.getString("category"),
            areaId = obj.optString("areaId").takeIf { it.isNotBlank() && it != "null" }
        )
    }.getOrNull()

    fun all(): List<DestinationSpec> = prefs.all.keys.mapNotNull(::find)

    private fun validCoordinates(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0
}

fun destinationSpec(context: Context, id: String): DestinationSpec? =
    DestinationCatalog.find(id) ?: DestinationLocalData(context).find(id)
