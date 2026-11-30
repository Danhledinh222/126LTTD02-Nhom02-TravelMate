package com.example.travelmate.data.mapper

import android.annotation.SuppressLint
import android.content.Context
import com.example.travelmate.data.local.entity.JournalEntryEntity
import com.example.travelmate.data.local.entity.LocalPlaceEntity
import com.example.travelmate.data.local.entity.TripEntity
import com.example.travelmate.data.local.entity.TripExpenseEntity
import com.example.travelmate.data.local.entity.TripStopEntity
import com.example.travelmate.data.local.relation.TripWithStops
import com.example.travelmate.domain.model.StopCoordinates
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import org.json.JSONArray

/** Bộ chuyển đổi dữ liệu hai chiều giữa các Entity của Room và Domain Model thuần. */
object RoomMappers {

    fun toDomain(context: Context, relation: TripWithStops): ManualTrip {
        val trip = relation.trip
        val orderedStops = relation.stops
            .sortedBy { it.position }
            .map { toDomain(context, it) }
        return ManualTrip(
            id = trip.id,
            name = trip.name,
            destinationId = trip.destinationId,
            destinationName = trip.destinationName,
            startDate = trip.startDate,
            endDate = trip.endDate,
            budget = trip.budget,
            people = trip.people,
            travelType = trip.travelType,
            interests = decodeStringList(trip.interestsJson),
            pace = trip.pace,
            stops = orderedStops,
            endedOn = trip.endedOn
        )
    }

    fun toDomain(context: Context, stop: TripStopEntity): TripStop {
        val point = StopCoordinates.from(stop.latitude, stop.longitude)
        return TripStop(
            id = stop.id,
            title = stop.title,
            category = stop.category,
            image = resolveDrawableId(context, stop.imageRes, stop.imageName),
            cost = stop.cost,
            day = stop.day,
            time = stop.time,
            description = stop.description,
            placeId = stop.placeId?.takeIf { it.isNotBlank() && it != "null" },
            imageName = stop.imageName?.takeIf { it.isNotBlank() && it != "null" },
            latitude = point?.latitude,
            longitude = point?.longitude
        )
    }

    fun toEntity(
        context: Context,
        trip: ManualTrip,
        sortOrder: Long,
        updatedAt: Long = System.currentTimeMillis()
    ): Pair<TripEntity, List<TripStopEntity>> {
        val tripEntity = TripEntity(
            id = trip.id,
            name = trip.name,
            destinationId = trip.destinationId,
            destinationName = trip.destinationName,
            startDate = trip.startDate,
            endDate = trip.endDate,
            endedOn = trip.endedOn,
            budget = trip.budget,
            people = trip.people,
            travelType = trip.travelType,
            interestsJson = encodeStringList(trip.interests),
            pace = trip.pace,
            sortOrder = sortOrder,
            updatedAt = updatedAt
        )
        val stopEntities = trip.stops.mapIndexed { index, stop ->
            val point = stop.snapshotCoordinates
            TripStopEntity(
                tripId = trip.id,
                id = stop.id,
                position = index,
                title = stop.title,
                category = stop.category,
                imageRes = stop.image,
                imageName = stop.imageName?.takeIf { it.isNotBlank() } ?: drawableEntryName(context, stop.image),
                cost = stop.cost,
                day = stop.day,
                time = stop.time,
                description = stop.description,
                placeId = stop.placeId?.takeIf { it.isNotBlank() && it != "null" },
                latitude = point?.latitude,
                longitude = point?.longitude
            )
        }
        return tripEntity to stopEntities
    }

    fun toDomain(entity: TripExpenseEntity): ExpenseItem = ExpenseItem(
        title = entity.title,
        amount = entity.amount,
        date = entity.date,
        id = entity.id,
        stopId = entity.stopId,
        note = entity.note
    )

    fun toEntity(tripId: String, item: ExpenseItem, position: Int): TripExpenseEntity = TripExpenseEntity(
        tripId = tripId,
        id = item.id,
        position = position,
        title = item.title,
        amount = item.amount,
        date = item.date,
        stopId = item.stopId?.takeIf { it.isNotBlank() },
        note = item.note
    )

    fun toDomain(entity: JournalEntryEntity): JournalEntry = JournalEntry(
        id = entity.id,
        tripId = entity.tripId,
        experienceDate = entity.experienceDate,
        emotion = entity.emotion,
        title = entity.title,
        body = entity.body,
        photos = decodeStringList(entity.photosJson),
        isDraft = entity.isDraft,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
        stopId = entity.stopId
    )

    fun toEntity(entry: JournalEntry): JournalEntryEntity = JournalEntryEntity(
        tripId = entry.tripId,
        id = entry.id,
        experienceDate = entry.experienceDate,
        emotion = entry.emotion,
        title = entry.title,
        body = entry.body,
        photosJson = encodeStringList(entry.photos),
        isDraft = entry.isDraft,
        createdAt = entry.createdAt,
        updatedAt = entry.updatedAt,
        stopId = entry.stopId
    )

    fun toDomain(context: Context, entity: LocalPlaceEntity): DestinationSpec {
        val hasCoordinates = validCoordinates(entity.latitude, entity.longitude)
        return DestinationSpec(
            id = entity.id,
            name = entity.name,
            regionBadge = entity.regionBadge,
            image = resolveDrawableId(context, entity.imageRes, entity.imageName),
            highlights = entity.category,
            rating = "Chưa cập nhật",
            match = "Địa điểm trong lịch trình",
            description = entity.description,
            time = entity.time,
            duration = "Chưa cập nhật",
            budget = entity.budget,
            locationArea = entity.area,
            locationTitle = entity.locationTitle,
            locationSubtitle = entity.locationSubtitle,
            mapArea = entity.area,
            mapFeature = entity.mapFeature,
            latitude = if (hasCoordinates) entity.latitude else null,
            longitude = if (hasCoordinates) entity.longitude else null,
            reviewCount = 0,
            reviews = emptyList(),
            suggestions = emptyList(),
            category = entity.category,
            areaId = entity.areaId,
            hasExplicitCoordinates = hasCoordinates
        )
    }

    fun toEntity(context: Context, spec: DestinationSpec): LocalPlaceEntity {
        val hasCoordinates = validCoordinates(spec.latitude, spec.longitude)
        return LocalPlaceEntity(
            id = spec.id,
            name = spec.name,
            imageRes = spec.image,
            imageName = drawableEntryName(context, spec.image),
            description = spec.description,
            category = spec.category,
            area = spec.locationArea,
            areaId = spec.areaId,
            budget = spec.budget,
            time = spec.time,
            mapFeature = spec.mapFeature,
            regionBadge = spec.regionBadge,
            locationTitle = spec.locationTitle,
            locationSubtitle = spec.locationSubtitle,
            latitude = if (hasCoordinates) spec.latitude else null,
            longitude = if (hasCoordinates) spec.longitude else null
        )
    }

    fun encodeStringList(items: List<String>): String =
        JSONArray().apply { items.forEach(::put) }.toString()

    fun decodeStringList(json: String): List<String> = runCatching {
        val array = JSONArray(json)
        buildList {
            for (index in 0 until array.length()) {
                val value = array.optString(index)
                if (value.isNotEmpty() && value != "null") add(value)
            }
        }
    }.getOrDefault(emptyList())

    fun drawableEntryName(context: Context, resId: Int): String? {
        if (resId == 0) return null
        return runCatching {
            if (context.resources.getResourceTypeName(resId) == "drawable") {
                context.resources.getResourceEntryName(resId)
            } else {
                null
            }
        }.getOrNull()
    }

    @SuppressLint("DiscouragedApi")
    fun resolveDrawableId(context: Context, storedResId: Int, entryName: String?): Int {
        if (storedResId != 0) {
            val valid = runCatching {
                context.resources.getResourceTypeName(storedResId) == "drawable"
            }.getOrDefault(false)
            if (valid) return storedResId
        }
        if (!entryName.isNullOrBlank()) {
            val resolved = context.resources.getIdentifier(entryName, "drawable", context.packageName)
            if (resolved != 0) return resolved
        }
        return storedResId
    }

    private fun validCoordinates(lat: Double?, lng: Double?): Boolean =
        StopCoordinates.from(lat, lng) != null
}
