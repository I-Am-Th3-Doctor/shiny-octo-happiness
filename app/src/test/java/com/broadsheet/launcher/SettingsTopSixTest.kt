package com.broadsheet.launcher

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.ActionType
import com.broadsheet.launcher.data.Gesture
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.ui.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Top six and Settings › Gestures, driven through the Settings screen itself. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class SettingsTopSixTest {
    @get:Rule val rule = createAndroidComposeRule<SettingsActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()

    @Before fun setUp() {
        TestApps.install(app)
        app.store.replaceAll(LauncherState())
        app.apps.reload()
        rule.waitForIdle()
    }

    @Test fun sixSlotsInOrder() {
        listOf("1.  Phone", "2.  Messages", "3.  Browser", "4.  Settings", "5.  Photos", "6.  Camera").forEach {
            rule.onNodeWithText(it).performScrollTo().assertExists()
        }
        // Picking an app for slot 3 (the picker itself is tested in AppPickerTest).
        val notes = app.apps.apps.value.first { it.component == TestApps.NOTES }.key
        com.broadsheet.launcher.ui.setTopSixSlot(app.store, 2, notes)
        rule.waitForIdle()
        assertEquals(notes, app.store.state.value.topSix[2]?.appKey)
        rule.onNodeWithText("3.  Notes").performScrollTo().assertExists()
        // Move slot 3 up: it swaps with slot 2.
        rule.onNodeWithText("3.  Notes").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Move up", substring = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("2.  Notes").performScrollTo().assertExists()
        rule.onNodeWithText("3.  Messages").performScrollTo().assertExists()
        // An app that's no longer installed shows as an empty slot.
        app.store.update { s -> s.copy(topSix = s.topSix.toMutableList().also { it[5] = com.broadsheet.launcher.data.Shortcut("com.gone/.Main#0") }) }
        rule.waitForIdle()
        rule.onNodeWithText("6.  Empty").performScrollTo().assertExists()
        // Reset brings back the six everyday apps.
        rule.onNodeWithText("Reset to Phone", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("3.  Browser").performScrollTo().assertExists()
    }

    @Test fun reassignTopSixToDoubleTapInGestures() {
        rule.onNodeWithText("Double tap").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Open the top-six panel").performClick()
        rule.waitForIdle()
        assertEquals(ActionType.TOP_SIX, app.store.state.value.settings.gestures[Gesture.DOUBLE_TAP]!!.type)
    }
}
