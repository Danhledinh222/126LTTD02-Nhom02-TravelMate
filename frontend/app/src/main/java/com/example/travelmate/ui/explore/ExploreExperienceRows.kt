package com.example.travelmate.ui.explore

import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import com.example.travelmate.R
import com.example.travelmate.data.remote.ExploreEditorialExperience
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.ui.trip.TripImages

internal fun LinearLayout.bindExperienceRows(entries: List<ExploreEditorialExperience>, openPlace: (CatalogPlace) -> Unit) {
    removeAllViews()
    val inflater = LayoutInflater.from(context)
    entries.forEachIndexed { index, (title, place) ->
        val row = inflater.inflate(R.layout.explore_item_experience, this, false)
        row.clipToOutline = true
        if (index > 0) row.updateLayoutParams<LinearLayout.LayoutParams> {
            topMargin = (10 * resources.displayMetrics.density + .5f).toInt()
        }
        TripImages.load(row.findViewById(R.id.explore_experience_image), place.imageUrl, R.drawable.bg_place_placeholder, 400)
        row.findViewById<TextView>(R.id.explore_experience_title).text = title
        row.findViewById<TextView>(R.id.explore_experience_meta).text = place.name
        row.findViewById<TextView>(R.id.explore_experience_region).text = place.regionName
        row.setOnClickListener { openPlace(place) }
        addView(row)
    }
}
