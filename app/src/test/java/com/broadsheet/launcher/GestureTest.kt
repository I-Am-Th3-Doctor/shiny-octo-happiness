package com.broadsheet.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.ui.HomeActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class GestureTest {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()

    @Before fun reset() {
        ApplicationProvider.getApplicationContext<BroadsheetApp>().store.replaceAll(LauncherState())
        rule.waitForIdle()
    }

    private fun swipeUpOpensDrawer() {
        rule.onNodeWithText("Type to search").assertDoesNotExist()
        rule.onRoot().performTouchInput {
            swipeUp(startY = height * 0.7f, endY = height * 0.35f, durationMillis = 250)
        }
        rule.waitForIdle()
        rule.onNodeWithText("Type to search").assertExists()
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun swipeUpOpensDrawer_folded() = swipeUpOpensDrawer()

    /** The larger unfolded display must open the drawer with the same swipe. */
    @Test @Config(qualifiers = "w720dp-h820dp-xhdpi")
    fun swipeUpOpensDrawer_unfolded() = swipeUpOpensDrawer()

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun doubleTapOnEmptySpaceAsksToEnableLock() {
        // The left page margin is empty paper.
        rule.onRoot().performTouchInput { doubleClick(Offset(6f, height * 0.5f)) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText("Double-tap to lock is off", substring = true).assertExists()
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun doubleTapOnATileIsNotAGesture() {
        rule.onRoot().performTouchInput { doubleClick(Offset(width * 0.25f, height * 0.5f)) } // inside the battery tile
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText("Double-tap to lock is off", substring = true).assertDoesNotExist()
    }
}
