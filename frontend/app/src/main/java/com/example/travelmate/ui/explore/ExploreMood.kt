package com.example.travelmate.ui.explore

import com.example.travelmate.R

internal enum class ExploreMood(val key: String, val id: Int, val title: Int, val hint: Int, val icon: Int, val fill: Int) {
    RELAX("relax", R.id.explore_mood_relax, R.string.explore_mood_relax, R.string.explore_mood_relax_meta, R.drawable.explore_ic_coffee, 0xFFFFF0E5.toInt()),
    FRIENDS("friends", R.id.explore_mood_friends, R.string.explore_mood_friends, R.string.explore_mood_friends_meta, R.drawable.explore_ic_users, 0xFFE2F2DA.toInt()),
    ESCAPE("escape", R.id.explore_mood_escape, R.string.explore_mood_escape, R.string.explore_mood_escape_meta, R.drawable.explore_ic_route, 0xFFDFF3F0.toInt()),
    FOOD("food", R.id.explore_mood_food, R.string.explore_mood_food, R.string.explore_mood_food_meta, R.drawable.explore_ic_utensils, 0xFFF3EAF9.toInt());
}
