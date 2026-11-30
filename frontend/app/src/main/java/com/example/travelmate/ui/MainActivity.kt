package com.example.travelmate.ui

import com.example.travelmate.R

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.fragment.NavHostFragment
import com.example.travelmate.ui.common.TabNav
import com.example.travelmate.databinding.ActivityMainBinding

/** Chứa bốn tab chính, bao gồm lối vào trực tiếp Explore, Trips và Profile. */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_TravelMate)
        super.onCreate(savedInstanceState)
        TabNav.install(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.getInsetsController(window, binding.root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            show(WindowInsetsCompat.Type.statusBars())
        }
        handleNavDestination(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavDestination(intent)
    }

    private fun handleNavDestination(intent: Intent?) {
        val destination = when (intent?.getStringExtra(TabNav.EXTRA_NAV_DESTINATION)) {
            TabNav.DESTINATION_HOME -> R.id.homeFragment
            TabNav.DESTINATION_EXPLORE -> R.id.exploreFragment
            TabNav.DESTINATION_TRIPS -> R.id.tripsFragment
            TabNav.DESTINATION_PROFILE -> R.id.profileFragment
            else -> return
        }
        val navHostFragment = supportFragmentManager.findFragmentById(R.id.main) as? NavHostFragment
        val navController = navHostFragment?.navController
        if (navController != null && navController.currentDestination?.id != destination) {
            if (destination != R.id.homeFragment || !navController.popBackStack(destination, false)) {
                navController.navigate(destination)
            }
        }
        intent?.removeExtra(TabNav.EXTRA_NAV_DESTINATION)
    }

    companion object {
        fun exploreIntent(context: android.content.Context) = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(TabNav.EXTRA_NAV_DESTINATION, TabNav.DESTINATION_EXPLORE)
        }
        fun tripsIntent(context: android.content.Context) = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(TabNav.EXTRA_NAV_DESTINATION, TabNav.DESTINATION_TRIPS)
        }
        fun profileIntent(context: android.content.Context) = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(TabNav.EXTRA_NAV_DESTINATION, TabNav.DESTINATION_PROFILE)
        }
    }
}

