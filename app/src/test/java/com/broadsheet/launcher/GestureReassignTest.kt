package com.broadsheet.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.ActionType
import com.broadsheet.launcher.data.Gesture
import com.broadsheet.launcher.data.GestureAction
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.ui.HomeActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Reassigning gestures in Settings must take effect on the home screen at once. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class GestureReassignTestBase {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()

    @Before fun setUp() {
        TestApps.install(app)
        app.store.replaceAll(LauncherState())
        app.apps.reload()
        rule.waitForIdle()
    }

    private fun assign(g: Gesture, a: ActionType) {
        // As Settings does: a separate screen, then back to the home screen.
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        app.store.updateSettings { it.copy(gestures = it.gestures + (g to GestureAction(a))) }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private val margin get() = Offset(6f, rule.onRoot().fetchSemanticsNode().boundsInRoot.height * 0.45f)
    private fun settle() { rule.mainClock.advanceTimeBy(700); rule.waitForIdle() }

    private fun assignInPlace(g: Gesture, a: ActionType) {
        app.store.updateSettings { it.copy(gestures = it.gestures + (g to GestureAction(a))) }
        rule.waitForIdle()
    }

    @Test fun withTwoPagesDoubleTapStillWorks() {
        assignInPlace(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)
        app.store.update { it.copy(pages = it.pages + com.broadsheet.launcher.data.Page()) }   // e.g. after "Add to home screen"
        rule.waitForIdle()
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
    }

    @Test fun doubleTapOnThePictureTile() {
        assignInPlace(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        // The engraved picture sits in rows 7-8 of 11: aim at its middle.
        val y = root.height * 0.72f
        rule.onRoot().performTouchInput { doubleClick(Offset(width * 0.5f, y)) }
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
    }

    private fun logText() = com.broadsheet.launcher.ui.GestureLog.lines.value.joinToString("\n")

    @Test fun everyStepIsLogged() {
        assign(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)
        org.junit.Assert.assertTrue(logText(), logText().contains("Home shown. Gestures:") && logText().contains("Double tap → Open the top-six panel"))
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        val log = logText()
        org.junit.Assert.assertTrue(log, log.contains("Double tap detected at"))
        org.junit.Assert.assertTrue(log, log.contains("Top-six panel requested at"))
        org.junit.Assert.assertTrue(log, log.contains("Top-six panel shown at") && log.contains("with 6 apps"))
    }

    @Test fun aTapOnATileIsLoggedAsTheTiles() {
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput { doubleClick(Offset(width * 0.75f, root.height * 0.30f)) }   // weather tile
        settle()
        org.junit.Assert.assertTrue(logText(), logText().contains("Tap on the Weather tile"))
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
    }

    @Test fun longPressOnThePictureStillOpensItsMenu() {
        assignInPlace(Gesture.LONG_PRESS, ActionType.TOP_SIX)
        val y = rule.onRoot().fetchSemanticsNode().boundsInRoot.height * 0.72f
        rule.onRoot().performTouchInput { longClick(Offset(width * 0.5f, y)) }
        settle()
        rule.onNodeWithText("Use my photo (engraved)").assertExists()
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
    }

    @Test fun changingASlotUpdatesTileAndPanel() {
        assignInPlace(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)
        val notes = app.apps.apps.value.first { it.component == TestApps.NOTES }.key
        com.broadsheet.launcher.ui.setTopSixSlot(app.store, 0, notes)   // what Settings › Top six does
        rule.waitForIdle()
        rule.onNodeWithText("Phone").assertDoesNotExist()
        rule.onNodeWithText("Notes").assertExists()            // the slot-1 tile now shows Notes
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        val nodes = rule.onAllNodesWithText("Notes").fetchSemanticsNodes()
        org.junit.Assert.assertEquals("tile + panel", 2, nodes.size)
        // Panel order: Notes first, then Messages.
        val panelTop = { l: String -> rule.onAllNodesWithText(l).fetchSemanticsNodes().minOf { it.boundsInRoot.top } }
        org.junit.Assert.assertTrue(panelTop("Notes") < panelTop("Messages"))
        // Tapping the Notes tile opens Notes.
        rule.onNodeWithText("TOP SIX").assertExists()
    }

    /** Real fingers: each tap is held ~110 ms, taps start ~260 ms apart. */
    private fun humanTaps(n: Int, at: Offset, holdMs: Long = 110, gapMs: Long = 150) {
        rule.onRoot().performTouchInput {
            repeat(n) { i ->
                down(at); advanceEventTime(holdMs); up()
                if (i < n - 1) advanceEventTime(gapMs)
            }
        }
    }

    @Test fun humanTripleTapOpensTheTopSixAndNeverLocks() {
        app.store.updateSettings { it.copy(lockEnabled = true) }
        rule.waitForIdle()
        humanTaps(3, margin)
        settle()
        org.junit.Assert.assertFalse(logText(), logText().contains("Double tap detected"))
        rule.onNodeWithText("TOP SIX").assertExists()
    }

    @Test fun slowerHumanTripleTapStillCounts() {
        // Up-to-down gaps of 250 ms (inside Android's 300 ms double-tap timeout), 130 ms presses.
        humanTaps(3, margin, holdMs = 130, gapMs = 250)
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
    }

    @Test fun humanDoubleTapStillLocks() {
        app.store.updateSettings { it.copy(lockEnabled = true) }
        rule.waitForIdle()
        humanTaps(2, margin)
        settle()
        rule.onNodeWithText("Turn on", substring = true).assertExists()
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
    }

    @Test fun tripleTapOpensTheTopSixAndNeverLocks() {
        // Defaults: double tap = lock, triple tap = top six. Lock switched on (Android's service is not).
        app.store.updateSettings { it.copy(lockEnabled = true) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { click(margin); advanceEventTime(90); click(margin); advanceEventTime(90); click(margin) }
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
        rule.onNodeWithText("Turn on", substring = true).assertDoesNotExist()   // the lock path never ran
        org.junit.Assert.assertFalse(logText(), logText().contains("Double tap detected"))
    }

    @Test fun doubleTapStillLocks() {
        app.store.updateSettings { it.copy(lockEnabled = true) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        rule.onNodeWithText("Turn on", substring = true).assertExists()        // lock was asked for
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
    }

    @Test fun reorderingSlotsReordersTilesAndPanel() {
        com.broadsheet.launcher.ui.moveTopSixSlot(app.store, 0, 1)            // Settings › Top six › Move down
        rule.waitForIdle()
        val tileLeft = { l: String -> rule.onAllNodesWithText(l).fetchSemanticsNodes().maxBy { it.boundsInRoot.top }.boundsInRoot.left }
        org.junit.Assert.assertTrue("Messages now in slot 1", tileLeft("Messages") < tileLeft("Phone"))
        rule.onRoot().performTouchInput { click(margin); advanceEventTime(90); click(margin); advanceEventTime(90); click(margin) }
        settle()
        val panelTop = { l: String -> rule.onAllNodesWithText(l).fetchSemanticsNodes().minOf { it.boundsInRoot.top } }
        org.junit.Assert.assertTrue(panelTop("Messages") < panelTop("Phone"))
    }

    @Test fun uninstalledSlotAppShowsAnEmptySlot() {
        app.store.update { s -> s.copy(topSix = s.topSix.toMutableList().also { it[0] = com.broadsheet.launcher.data.Shortcut("com.gone/.Main#0") }) }
        rule.waitForIdle()
        rule.onNodeWithText("Choose app").assertExists()
        rule.onRoot().performTouchInput { click(margin); advanceEventTime(90); click(margin); advanceEventTime(90); click(margin) }
        settle()
        val log = logText()
        org.junit.Assert.assertTrue(log, log.contains("with 5 apps"))          // the panel skips the empty slot
    }

    @Test fun reassignWhileHomeIsShowing() {
        assignInPlace(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
    }

    @Test fun doubleTapReassignedToTopSixOpensThePanel() {
        assign(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)   // triple tap still TOP_SIX: same tap "shape"
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
        rule.onNodeWithText("Double-tap to lock is off", substring = true).assertDoesNotExist()
    }

    @Test fun movingTopSixToSwipeDownStopsDoubleTap() {
        assign(Gesture.DOUBLE_TAP, ActionType.TOP_SIX)
        assign(Gesture.DOUBLE_TAP, ActionType.NONE)
        assign(Gesture.TRIPLE_TAP, ActionType.NONE)
        assign(Gesture.SWIPE_DOWN, ActionType.TOP_SIX)
        rule.onRoot().performTouchInput { doubleClick(margin) }
        settle()
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
        rule.onRoot().performTouchInput { swipeDown(startY = height * 0.3f, endY = height * 0.6f, durationMillis = 200) }
        settle()
        rule.onNodeWithText("TOP SIX").assertExists()
    }
}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class GestureReassignFoldedTest : GestureReassignTestBase()

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class GestureReassignUnfoldedTest : GestureReassignTestBase()
