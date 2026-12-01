package com.broadsheet.launcher

import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.ui.HomeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the recents card is made from: an opaque window that never shows the wallpaper. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class RecentsOpaqueTestBase {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()

    @Before fun reset() { app.store.replaceAll(LauncherState()); rule.waitForIdle() }

    private fun windowColour() = (rule.activity.window.decorView.background as ColorDrawable).color
    /** The colour recents paints the card with (Activity keeps it in a hidden field). */
    private fun taskColour(): Int? {
        val f = android.app.Activity::class.java.getDeclaredField("mTaskDescription").apply { isAccessible = true }
        return (f.get(rule.activity) as android.app.ActivityManager.TaskDescription?)?.backgroundColor
    }

    @Test fun dayIsSolidPaper() {
        app.store.updateSettings { it.copy(nightMode = NightMode.OFF) }; rule.waitForIdle()
        assertEquals(0xFFF6F1E6.toInt(), windowColour())
        assertEquals(255, windowColour() ushr 24)
        assertEquals(0xFFF6F1E6.toInt(), taskColour())
        val flags = rule.activity.window.attributes.flags
        assertTrue("no wallpaper behind the window", flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER == 0)
        assertTrue(rule.activity.window.decorView.background.opacity == android.graphics.PixelFormat.OPAQUE)
    }

    @Test fun nightIsSolidDarkPage() {
        app.store.updateSettings { it.copy(nightMode = NightMode.ALWAYS) }; rule.waitForIdle()
        assertEquals(0xFF000000.toInt(), windowColour())
        assertEquals(0xFF000000.toInt(), taskColour())
        // And back to day.
        app.store.updateSettings { it.copy(nightMode = NightMode.OFF) }; rule.waitForIdle()
        assertEquals(0xFFF6F1E6.toInt(), windowColour())
    }
}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class RecentsOpaqueFoldedTest : RecentsOpaqueTestBase()

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class RecentsOpaqueUnfoldedTest : RecentsOpaqueTestBase()
