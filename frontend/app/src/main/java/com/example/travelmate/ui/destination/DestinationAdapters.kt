package com.example.travelmate.ui.destination
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec

import com.example.travelmate.R
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.local.seed.DiscoveryCatalog
import com.example.travelmate.domain.model.DiscoveryPlace
import com.example.travelmate.data.local.seed.CoordinateData
import com.example.travelmate.data.local.seed.TripCatalog
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.model.StopCoordinates
import java.util.Locale

/** Chuyển điểm đến hoặc hoạt động trong danh mục thành một điểm dừng cụ thể của lịch trình. */
fun DestinationSpec.toTripStop(): TripStop {
    val point = if (hasExplicitCoordinates) StopCoordinates.from(latitude, longitude) else null
    val parsedCost = parseBudget(budget)
    val cat = category.ifBlank {
        highlights.split("·").firstOrNull()?.trim().orEmpty().ifBlank { "Khám phá" }
    }
    return TripStop(
        title = name,
        category = cat,
        image = image,
        cost = parsedCost,
        day = 0,
        time = if (TripDates.validTime(time)) time else "09:00",
        description = description,
        placeId = id,
        latitude = point?.latitude,
        longitude = point?.longitude
    )
}

private const val MAX_TRIP_STOP_DESCRIPTION_LENGTH = 2000
private const val MAX_TRIP_STOP_PLACE_ID_LENGTH = 120
private const val MAX_TRIP_DESTINATION_ID_LENGTH = 100

internal fun TripStop.catalogTripIdError(): String? =
    if (catalogPlaceId != null && placeId.orEmpty().length > MAX_TRIP_STOP_PLACE_ID_LENGTH) {
        "Mã địa điểm trong danh mục quá dài để lưu vào chuyến đi."
    } else null

internal fun ManualTrip.catalogTripIdError(): String? =
    if (destinationId.startsWith(CatalogPlace.SAVED_STATE_PREFIX) && destinationId.length > MAX_TRIP_DESTINATION_ID_LENGTH) {
        "Mã khu vực trong danh mục quá dài để lưu chuyến đi."
    } else {
        stops.firstNotNullOfOrNull { it.catalogTripIdError() }
    }

/** Small intent payload: the editor can start offline, even after the catalog cache is lost. */
internal data class CatalogTripSeed(
    val placeId: String,
    val name: String,
    val category: String,
    val description: String,
    val imageUrl: String?,
    val regionId: String,
    val regionName: String,
    val latitude: Double? = null,
    val longitude: Double? = null
) : java.io.Serializable {
    fun destination() = TripDestination(
        CatalogPlace.SAVED_STATE_PREFIX + regionId.ifBlank { placeId },
        regionName.ifBlank { name }, R.drawable.bg_place_placeholder, ""
    )

    fun stop(): TripStop {
        val point = StopCoordinates.from(latitude, longitude)
        return TripStop(
            title = name, category = catalogCategoryLabel(category), image = R.drawable.bg_place_placeholder,
            description = description.take(MAX_TRIP_STOP_DESCRIPTION_LENGTH).dropLastWhile { it.isHighSurrogate() },
            placeId = CatalogPlace.SAVED_STATE_PREFIX + placeId, imageUrl = imageUrl,
            latitude = point?.latitude, longitude = point?.longitude
        )
    }
}

internal fun CatalogPlace.toTripSeed(): CatalogTripSeed {
    val point = StopCoordinates.from(latitude, longitude)
    return CatalogTripSeed(id, name, category, description, imageUrl, regionId, regionName, point?.latitude, point?.longitude)
}

fun CatalogPlace.toTripStop(): TripStop = toTripSeed().stop()

internal fun ManualTrip.editorDestination(): TripDestination =
    if (destinationId.startsWith(CatalogPlace.SAVED_STATE_PREFIX)) {
        TripDestination(destinationId, destinationName, R.drawable.bg_place_placeholder, "")
    } else {
        TripCatalog.destination(destinationId) ?: TripDestination(destinationId, destinationName, 0, "")
    }

/** Only a namespaced stop may be reopened through the catalog API. */
internal val TripStop.catalogPlaceId: String?
    get() = placeId?.takeIf { it.startsWith(CatalogPlace.SAVED_STATE_PREFIX) }
        ?.removePrefix(CatalogPlace.SAVED_STATE_PREFIX)?.takeIf { it.isNotBlank() }

internal fun TripStop.matchesStopSelection(other: TripStop): Boolean =
    if (catalogPlaceId != null || other.catalogPlaceId != null) {
        placeId == other.placeId
    } else {
        (placeId != null && placeId == other.placeId) || title.equals(other.title, ignoreCase = true)
    }

fun catalogCategoryLabel(category: String): String = when (category.trim().lowercase(Locale.ROOT)) {
    "beach" -> "Biển"
    "nature" -> "Thiên nhiên"
    "food" -> "Ẩm thực"
    "culture" -> "Văn hóa"
    else -> category.trim().ifBlank { "Khám phá" }
}

/** Đọc số tiền VND từ chuỗi ngân sách trong danh mục, không tự tạo ra số tiền. */
fun parseBudget(budget: String): Long {
    if (budget.isBlank() ||
        budget.contains("Chưa cập nhật", ignoreCase = true) ||
        budget.contains("Theo lịch trình", ignoreCase = true) ||
        budget.contains("Tùy trải nghiệm", ignoreCase = true)
    ) return 0L
    if (budget.contains("Miễn phí", ignoreCase = true)) return 0L

    val kMatch = Regex("(\\d+)\\s*k", RegexOption.IGNORE_CASE).find(budget)
    if (kMatch != null) {
        return (kMatch.groupValues[1].toLongOrNull() ?: 0L) * 1_000L
    }
    val dotMatch = Regex("(\\d[\\d.]*\\d|\\d+)\\s*(?:đ|VND|đồng)?", RegexOption.IGNORE_CASE).find(budget)
    if (dotMatch != null) {
        val digitsOnly = dotMatch.groupValues[1].replace(".", "")
        return digitsOnly.toLongOrNull() ?: 0L
    }
    return 0L
}

object DestinationAdapters {

    fun fromDiscovery(place: DiscoveryPlace, categoryTitle: String): DestinationSpec {
        val duration = when {
            place.type.contains("90 phút") -> "90 phút"
            place.type.contains("2 ngày 1 đêm") -> "2 ngày 1 đêm"
            else -> "Chưa cập nhật"
        }
        val time = when {
            // Thời gian tham khảo gắn với hoạt động, không phải nhãn địa điểm.
            place.id == DestinationCatalog.ID_SUP -> "17:00"
            place.location.contains("17:00") -> "17:00"
            place.location.contains("19:30") -> "19:30"
            else -> "Chưa cập nhật"
        }
        val regionBadge = when {
            place.location.contains("Khánh Hòa") -> "KHÁNH HÒA · VIỆT NAM"
            place.location.contains("Kon Tum") -> "KON TUM · VIỆT NAM"
            place.id == "a_o_show" || place.location.contains("Quảng Nam") || place.location.contains("Hội An") -> "QUẢNG NAM · VIỆT NAM"
            place.location.contains("Lâm Đồng") || place.location.contains("Đà Lạt") -> "LÂM ĐỒNG · VIỆT NAM"
            else -> "ĐÀ NẴNG · VIỆT NAM"
        }
        val mapFeature = when {
            place.type.contains("Biển", true) || place.type.contains("Vịnh", true) -> "BIỂN"
            place.type.contains("Núi", true) -> "NÚI"
            place.type.contains("Rừng", true) || place.type.contains("Cắm trại", true) -> "RỪNG"
            place.type.contains("Chợ", true) -> "CHỢ"
            place.type.contains("Bảo tàng", true) -> "BẢO TÀNG"
            place.type.contains("Làng", true) -> "LÀNG NGHỀ"
            place.type.contains("Di sản", true) -> "PHỐ CỔ"
            place.type.contains("Món", true) || place.type.contains("Hải sản", true) || place.type.contains("Đặc sản", true) -> "ẨM THỰC"
            else -> "ĐIỂM ĐẾN"
        }
        val areaId = when {
            place.location.contains("Khánh Hòa") -> "nha_trang"
            place.location.contains("Kon Tum") -> "mang_den"
            place.id == "a_o_show" || place.location.contains("Quảng Nam") || place.location.contains("Hội An") -> "hoi_an"
            place.location.contains("Lâm Đồng") || place.location.contains("Đà Lạt") -> "da_lat"
            else -> "da_nang"
        }
        return DestinationSpec(
            id = place.id,
            name = place.name,
            regionBadge = regionBadge,
            image = place.image,
            highlights = place.type,
            rating = place.rating,
            match = place.match,
            description = place.description,
            time = time,
            duration = duration,
            budget = place.price,
            locationArea = place.location,
            locationTitle = place.name,
            locationSubtitle = CoordinateData.lookup(place.id)?.note ?: place.location,
            mapArea = place.location.split("·").first().trim(),
            mapFeature = mapFeature,
            latitude = place.latitude,
            longitude = place.longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = categoryTitle,
            areaId = areaId
        )
    }

    fun fromTripStop(stop: TripStop, destinationName: String, destinationId: String): DestinationSpec {
        val canonicalId = stop.placeId
        val pid = canonicalId ?: "trip_${destinationId}_${stop.id}"
        val costStr = if (stop.cost > 0) {
            "Từ ${String.format(Locale.US, "%,d", stop.cost).replace(',', '.')}đ"
        } else {
            "Miễn phí"
        }
        val safeTime = if (stop.time.isNotBlank()) stop.time else "Chưa cập nhật"
        val safeArea = destinationName.ifBlank { "Chưa cập nhật" }
        // Tra cứu theo định danh địa điểm, không dựa vào thành phố, một phần tiêu đề hay vị trí trong lịch trình.
        // Trải nghiệm kết hợp dùng mốc địa danh có tài liệu dẫn chứng, không dùng trung điểm tuyến đường.
        val point = stop.snapshotCoordinates
        val knownCoordinate = canonicalId?.let(CoordinateData::lookup)
        return DestinationSpec(
            id = pid,
            name = stop.title,
            regionBadge = "$safeArea · VIỆT NAM".uppercase(Locale.ROOT),
            image = stop.image,
            highlights = stop.category.ifBlank { "Chưa cập nhật" },
            rating = "Chưa cập nhật",
            match = "Chưa cập nhật",
            description = stop.description.ifBlank { "Chưa cập nhật" },
            time = safeTime,
            duration = "Chưa cập nhật",
            budget = costStr,
            locationArea = safeArea,
            locationTitle = stop.title,
            locationSubtitle = knownCoordinate?.note ?: safeArea,
            mapArea = safeArea,
            mapFeature = stop.category.uppercase(Locale.ROOT).ifBlank { "ĐIỂM ĐẾN" },
            latitude = point?.latitude ?: knownCoordinate?.latitude,
            longitude = point?.longitude ?: knownCoordinate?.longitude,
            hasExplicitCoordinates = point != null,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = stop.category,
            areaId = destinationId
        )
    }

    fun fromTripDestination(destination: TripDestination): DestinationSpec {
        val desc = when (destination.id) {
            "phu_quoc" -> "Đảo ngọc với những bãi cát trắng mịn, rừng nguyên sinh và hoàng hôn rực rỡ."
            "sapa" -> "Thị xã trong sương với ruộng bậc thang kỳ vĩ, đỉnh Fansipan và nét văn hóa bản địa."
            "hue_da_nang" -> "Hành trình kết nối di sản cố đô Huế và thành phố biển Đà Nẵng."
            "quy_nhon" -> "Thành phố biển miền Trung với những eo gió lộng và bãi biển trong xanh."
            else -> destination.name
        }
        val regionBadge = "${destination.name.uppercase(Locale.ROOT)} · VIỆT NAM"
        val knownCoordinate = CoordinateData.lookup(destination.id)
        return DestinationSpec(
            id = destination.id,
            name = destination.name,
            regionBadge = regionBadge,
            image = destination.image,
            highlights = destination.tags.replace(",", " · "),
            rating = "Chưa cập nhật",
            match = "Chưa cập nhật",
            description = desc,
            time = "Chưa cập nhật",
            duration = "Chưa cập nhật",
            budget = "Chưa cập nhật",
            locationArea = destination.name,
            locationTitle = destination.name,
            locationSubtitle = knownCoordinate?.note ?: destination.name,
            mapArea = destination.name,
            mapFeature = "ĐIỂM ĐẾN",
            latitude = knownCoordinate?.latitude,
            longitude = knownCoordinate?.longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = destination.tags.split(",").firstOrNull()?.trim() ?: "Khám phá",
            areaId = destination.id
        )
    }

    val missingNamedSpecs: List<DestinationSpec> = listOf(
        DestinationSpec(
            id = "ngu_hanh_son",
            name = "Ngũ Hành Sơn",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.detail_ngu_hanh_son,
            highlights = "Thiên nhiên · Văn hóa",
            rating = "Chưa cập nhật",
            match = "Chưa cập nhật",
            description = "Quần thể 5 ngọn núi đá vôi với chùa cổ và hang động kỳ vĩ.",
            time = "Chưa cập nhật",
            duration = "Chưa cập nhật",
            budget = "Chưa cập nhật",
            locationArea = "Ngũ Hành Sơn · Đà Nẵng",
            locationTitle = "Danh thắng Ngũ Hành Sơn",
            locationSubtitle = CoordinateData.require("ngu_hanh_son").note,
            mapArea = "Ngũ Hành Sơn",
            mapFeature = "NÚI",
            latitude = CoordinateData.require("ngu_hanh_son").latitude,
            longitude = CoordinateData.require("ngu_hanh_son").longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = "Thiên nhiên",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = "cho_han",
            name = "Chợ Hàn",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.detail_cho_han,
            highlights = "Đặc sản · Mua sắm",
            rating = "Chưa cập nhật",
            match = "Chưa cập nhật",
            description = "Khu chợ sầm uất với vô số đặc sản làm quà lưu niệm.",
            time = "Chưa cập nhật",
            duration = "Chưa cập nhật",
            budget = "Chưa cập nhật",
            locationArea = "Hải Châu · Đà Nẵng",
            locationTitle = "Chợ Hàn Đà Nẵng",
            locationSubtitle = CoordinateData.require("cho_han").note,
            mapArea = "Hải Châu",
            mapFeature = "CHỢ",
            latitude = CoordinateData.require("cho_han").latitude,
            longitude = CoordinateData.require("cho_han").longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = "Mua sắm",
            areaId = "da_nang"
        ),
        DestinationSpec(
            id = "cau_rong",
            name = "Cầu Rồng",
            regionBadge = "ĐÀ NẴNG · VIỆT NAM",
            image = R.drawable.detail_night_market_tour_card_2,
            highlights = "Dạo phố buổi tối",
            rating = "Chưa cập nhật",
            match = "Chưa cập nhật",
            description = "Dạo bên sông Hàn, ngắm Cầu Rồng lên đèn và tận hưởng không khí thành phố về đêm.",
            time = "Chưa cập nhật",
            duration = "Chưa cập nhật",
            budget = "Miễn phí",
            locationArea = "Hải Châu · Đà Nẵng",
            locationTitle = "Cầu Rồng Đà Nẵng",
            locationSubtitle = CoordinateData.require("cau_rong").note,
            mapArea = "Hải Châu",
            mapFeature = "SÔNG",
            latitude = CoordinateData.require("cau_rong").latitude,
            longitude = CoordinateData.require("cau_rong").longitude,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = "Giải trí",
            areaId = "da_nang"
        )
    )

    /** Tạo thông số cho các địa điểm Discovery, điểm đến của chuyến đi và điểm dừng trong danh mục. */
    fun buildGeneratedEntries(existingIds: Set<String>): List<DestinationSpec> {
        val result = mutableListOf<DestinationSpec>()

        // 1. Địa điểm Discovery chưa có trong existingIds
        DiscoveryCatalog.categories.forEach { category ->
            category.places.forEach { place ->
                if (place.id !in existingIds && result.none { it.id == place.id }) {
                    result.add(fromDiscovery(place, category.title))
                }
            }
        }

        // 2. Gợi ý có tên còn thiếu
        missingNamedSpecs.forEach { spec ->
            if (spec.id !in existingIds && result.none { it.id == spec.id }) {
                result.add(spec)
            }
        }

        // 3. Điểm đến của chuyến đi
        TripCatalog.destinations.forEach { dest ->
            if (dest.id !in existingIds && result.none { it.id == dest.id }) {
                result.add(fromTripDestination(dest))
            }
        }

        // 4. Điểm dừng TripCatalog
        TripCatalog.destinations.forEach { dest ->
            TripCatalog.stops(dest.id).forEach { stop ->
                val pid = stop.placeId ?: stop.id
                if (pid !in existingIds && result.none { it.id == pid }) {
                    result.add(fromTripStop(stop, dest.name, dest.id))
                }
            }
        }

        return result
    }
}
