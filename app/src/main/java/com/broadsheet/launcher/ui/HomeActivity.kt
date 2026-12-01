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
        // Solid paper underneath everything: never let the wallpaper show through, including in
        // the recents / app-switcher card the system captures from this window.
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        applyPageColour(night = false)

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

    /**
     * The window's own background and the recents card colour follow the page: paper by day,
     * the dark page at night. The page draws the same colour on top, so in the foreground
     * nothing changes; it only matters for what the system captures and shows in recents.
     */
    fun applyPageColour(night: Boolean) {
        val colour = if (night) PAGE_NIGHT else PAGE_DAY
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colour))
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            setTaskDescription(android.app.ActivityManager.TaskDescription.Builder().setBackgroundColor(colour).build())
        }
    }

    fun applySystemBars(showStatusBar: Boolean, night: Boolean) {
        applyPageColour(night)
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
        // Wallpaper still ours, and on the right print for the time of day?
        lifecycleScope.launch { com.broadsheet.launcher.data.Wallpapers.syncNight(this@HomeActivity, app.store) }
    }

    companion object {
        const val PAGE_DAY = 0xFFF6F1E6.toInt()    // paper
        const val PAGE_NIGHT = 0xFF000000.toInt()  // the night page (Theme.kt NightBg)
    }

    fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))
}
