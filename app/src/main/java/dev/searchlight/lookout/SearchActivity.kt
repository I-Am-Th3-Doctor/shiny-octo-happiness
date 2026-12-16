package dev.searchlight.lookout

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.lifecycleScope
import dev.searchlight.lookout.search.SearchController
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.ui.LookoutTheme
import dev.searchlight.lookout.ui.PillAnchor
import dev.searchlight.lookout.ui.SearchScreen

/**
 * Fallback search when the accessibility overlay is off (e.g. before setup, or if Android
 * revoked it). Same card, hosted in a translucent activity.
 */
class SearchActivity : ComponentActivity() {
    private var closing by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Haptics.open(this)
        val controller = SearchController(this, lifecycleScope, { null }, { closing = true })
        setContent {
            LookoutTheme {
                BackHandler { close() }
                val cfg = LocalConfiguration.current
                val top = remember {
                    val r = window.decorView.rootWindowInsets?.displayCutout?.boundingRectTop
                    if (r != null && !r.isEmpty) r.top / resources.displayMetrics.density else 6f
                }
                val anchor = PillAnchor(cfg.screenWidthDp / 2f, top, 112f, 34f)
                @Suppress("UNUSED_VARIABLE") val d = LocalDensity.current
                SearchScreen(anchor, controller, closing, onRequestClose = { close() }, onClosed = {
                    finish()
                    overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
                })
            }
        }
    }

    private fun close() {
        if (!closing) Haptics.close(this)
        closing = true
    }

    override fun onPause() {
        super.onPause()
        if (!isFinishing) close()
    }
}
