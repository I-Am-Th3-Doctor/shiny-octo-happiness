package com.broadsheet.launcher.ui

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.broadsheet.launcher.app
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity() {
    /** Bumped when the Home button is pressed while we're already home. */
    val homePresses = mutableIntStateOf(0)
    /** Describes the fold posture; part of the key that re-measures grid and gestures. */
    val foldState = mutableStateOf("flat")

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        lifecycleScope.launch { app.weather.refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false

        // Fold / unfold (e.g. Razr Fold): track the posture so layout and gesture zones re-measure.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@HomeActivity).windowLayoutInfo(this@HomeActivity).collect { info ->
                    val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                    foldState.value = if (f == null) "flat" else "${f.state}:${f.orientation}:${f.bounds}"
                }
            }
        }

        val prefs = getSharedPreferences("first_run", MODE_PRIVATE)
        if (!prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            permissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_CALENDAR))
        }

        // At the top level of a home screen, Back does nothing. Compose BackHandlers
        // (drawer, panels, edit mode) are registered later and take precedence.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })

        setContent { HomeRoot(this) }
    }

    fun applySystemBars(showStatusBar: Boolean, night: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (showStatusBar) c.show(WindowInsetsCompat.Type.statusBars()) else c.hide(WindowInsetsCompat.Type.statusBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.isAppearanceLightStatusBars = !night
        c.isAppearanceLightNavigationBars = !night
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) homePresses.intValue++
    }

    override fun onResume() {
        super.onResume()
        app.apps.reload()
        // Re-check music access every time the home screen comes back (e.g. from Settings).
        app.media.refreshAccess()
        app.media.requestRebindIfGranted()
        if (app.weather.isStale()) lifecycleScope.launch { app.weather.refresh() }
    }

    fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))
}
