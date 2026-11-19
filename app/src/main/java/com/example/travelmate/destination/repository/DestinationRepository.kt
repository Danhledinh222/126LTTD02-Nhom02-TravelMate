package com.example.travelmate.destination.repository
import com.example.travelmate.destination.model.DestinationSpec
import com.example.travelmate.destination.data.destinationSpec

import android.content.Context
import android.content.SharedPreferences
import com.example.travelmate.destination.ui.DestinationDetailActivity

/**
 * Repository tập hợp các truy vấn điểm đến và dữ liệu địa điểm yêu thích/đã ghé thăm.
 */
class DestinationRepository(private val context: Context) {
    private val destPrefs: SharedPreferences by lazy {
        context.getSharedPreferences(DestinationDetailActivity.PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val discoveryPrefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_DISCOVERY, Context.MODE_PRIVATE)
    }

    fun getDestination(id: String): DestinationSpec? = destinationSpec(context, id)

    fun isFavorite(id: String): Boolean {
        return if (id == "da_nang") {
            destPrefs.getBoolean(DestinationDetailActivity.KEY_FAVORITE, false)
        } else {
            discoveryPrefs.getBoolean("place_$id", false)
        }
    }

    fun setFavorite(id: String, favorite: Boolean): Boolean {
        return if (id == "da_nang") {
            destPrefs.edit().putBoolean(DestinationDetailActivity.KEY_FAVORITE, favorite).commit()
        } else {
            discoveryPrefs.edit().putBoolean("place_$id", favorite).commit()
        }
    }

    fun isVisited(id: String): Boolean {
        return destPrefs.getBoolean("visited_$id", false)
    }

    fun setVisited(id: String, visited: Boolean): Boolean {
        return destPrefs.edit().putBoolean("visited_$id", visited).commit()
    }

    companion object {
        const val PREFS_DISCOVERY = "discovery_preferences"
    }
}
