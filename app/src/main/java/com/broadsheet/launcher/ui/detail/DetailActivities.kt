package com.broadsheet.launcher.ui.detail

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.broadsheet.launcher.app
import kotlinx.coroutines.launch

/** Tap the weather tile. Back (system or on screen) returns to the home screen. */
class WeatherActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { WeatherPage(onBack = { finish() }) }
        // Opening the page brings a stale forecast up to date (the tile does the same on home).
        if (app.weather.isStale(15 * 60_000L)) lifecycleScope.launch { app.weather.refresh() }
    }
}

/** Tap the battery tile. */
class BatteryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { BatteryPage(onBack = { finish() }) }
    }
}
