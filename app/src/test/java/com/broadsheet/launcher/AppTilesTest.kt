package com.broadsheet.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.ActionType
import com.broadsheet.launcher.data.AppKey
import com.broadsheet.launcher.data.AppRole
import com.broadsheet.launcher.data.Gesture
import com.broadsheet.launcher.data.GestureAction
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.TileType
import com.broadsheet.launcher.ui.HomeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** App tiles and the top-six panel. Runs folded and unfolded (subclasses below). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class AppTilesTestBase {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()
    private val labels = listOf("Phone", "Messages", "Browser", "Settings", "Photos", "Camera")
    private val comps = listOf(TestApps.PHONE, TestApps.MESSAGES, TestApps.BROWSER, TestApps.SETTINGS, TestApps.PHOTOS, TestApps.CAMERA)

    @Before fun setUp() {
        TestApps.install(app)
        app.store.replaceAll(LauncherState())   // a first run
        app.apps.reload()                        // app list known -> defaults placed
        rule.waitForIdle()
    }

    private fun bounds(n: SemanticsNodeInteraction): Rect = n.fetchSemanticsNode().boundsInRoot
    /** The home-screen tile with this label (the lowest node, below any open panel). */
    private fun tileNode(label: String): SemanticsNodeInteraction {
        val nodes = rule.onAllNodesWithText(label).fetchSemanticsNodes()
        val i = nodes.indices.maxBy { nodes[it].boundsInRoot.top }
        return rule.onAllNodesWithText(label)[i]
    }
    private fun startedComponent() = shadowOf(app).nextStartedActivity?.component

    private fun tripleTap(at: Offset) {
        rule.onRoot().performTouchInput {
            click(at); advanceEventTime(90); click(at); advanceEventTime(90); click(at)
        }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    @Test fun sixTilesAtTheFootIn3x2() {
        val s = app.store.state.value
        val apps = s.pages[0].tiles.filter { it.type == TileType.APP }
        assertEquals(AppRole.entries, apps.sortedWith(compareBy({ it.row }, { it.col })).map { it.role })
        assertEquals(listOf(0, 2, 4, 0, 2, 4), apps.sortedWith(compareBy({ it.row }, { it.col })).map { it.col })
        assertEquals(listOf(9, 9, 9, 10, 10, 10), apps.sortedWith(compareBy({ it.row }, { it.col })).map { it.row })
        assertTrue(apps.all { it.w == 2 && it.h == 1 })

        // On screen: three across on top, three below, filling the width.
        val r = labels.associateWith { bounds(tileNode(it)) }
        for ((a, b) in listOf("Phone" to "Messages", "Messages" to "Browser", "Settings" to "Photos", "Photos" to "Camera")) {
            assertTrue(abs(r.getValue(a).top - r.getValue(b).top) < 2f); assertTrue(r.getValue(a).left < r.getValue(b).left)
        }
        for ((top, bottom) in listOf("Phone" to "Settings", "Messages" to "Photos", "Browser" to "Camera")) {
            assertTrue(r.getValue(top).bottom < r.getValue(bottom).top); assertTrue(abs(r.getValue(top).center.x - r.getValue(bottom).center.x) < 2f)
        }
    }

    @Test fun tappingEachTileOpensItsApp() {
        labels.zip(comps).forEach { (label, comp) ->
            tileNode(label).performClick()
            rule.waitForIdle()
            assertEquals(label, comp, startedComponent())
        }
    }

    @Test fun tripleTapOpensTopSixWhereTapped() {
        assertEquals(ActionType.TOP_SIX, app.store.state.value.settings.gestures[Gesture.TRIPLE_TAP]!!.type)
        val root = bounds(rule.onRoot())
        val at = Offset(6f, root.height * 0.45f)      // left page margin: empty paper
        tripleTap(at)
        val header = rule.onNodeWithText("TOP SIX").assertExists()
        // Panel entries are the nodes above the tile rows; same six, same order.
        val entries = labels.map { l -> rule.onAllNodesWithText(l).fetchSemanticsNodes().minBy { it.boundsInRoot.top }.boundsInRoot }
        assertTrue("same order", entries.zipWithNext().all { (a, b) -> a.top < b.top })
        val panel = Rect(entries.minOf { it.left }, bounds(header).top, entries.maxOf { it.right }, entries.last().bottom)
        assertTrue("centred on the tap, vertically", abs(panel.center.y - at.y) < root.height * 0.06f)
        assertTrue("clamped to the left edge", panel.left >= 0f && panel.left < root.width * 0.15f)
        // Tap one: it opens, and the panel closes.
        val cameraInPanel = rule.onAllNodesWithText("Camera").fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.top < root.height * 0.8f }
        rule.onAllNodesWithText("Camera")[cameraInPanel].performClick()
        rule.waitForIdle()
        assertEquals(TestApps.CAMERA, startedComponent())
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
    }

    @Test fun panelClampsAtTheBottomRightCorner() {
        val root = bounds(rule.onRoot())
        tripleTap(Offset(root.width - 4f, 40f))        // top-right corner margin
        val entries = labels.map { l -> rule.onAllNodesWithText(l).fetchSemanticsNodes().minBy { it.boundsInRoot.top }.boundsInRoot }
        assertTrue(entries.all { it.right <= root.width && it.top >= 0f })
    }

    @Test fun tripleTapIsReassignable() {
        app.store.updateSettings { it.copy(gestures = it.gestures + (Gesture.TRIPLE_TAP to GestureAction(ActionType.NONE))) }
        rule.waitForIdle()
        tripleTap(Offset(6f, bounds(rule.onRoot()).height * 0.45f))
        rule.onNodeWithText("TOP SIX").assertDoesNotExist()
    }

    @Test fun addFromDrawerRemoveAndRename() {
        // Add: drawer, long-press Notes, "Add to home screen". Page one is full, so it goes to page 2.
        rule.onRoot().performTouchInput { swipeUp(startY = height * 0.6f, endY = height * 0.25f, durationMillis = 250) }
        rule.waitForIdle()
        rule.onNodeWithText("Notes").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("Add to home screen").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Added to page 2").assertExists()
        val notesKey = AppKey.of(TestApps.NOTES, app.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(android.os.Process.myUserHandle()))
        assertTrue(app.store.state.value.pages[1].tiles.any { it.appKey == notesKey })
        rule.activity.homePresses.intValue++   // Home closes the drawer
        rule.waitForIdle()

        // Remove: long-press the Messages tile.
        tileNode("Messages").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("Remove tile").performClick()
        rule.waitForIdle()
        assertTrue(app.store.state.value.pages[0].tiles.none { it.role == AppRole.MESSAGES })

        // Rename: long-press Phone -> App options shows Rename; a saved rename shows on the tile.
        // (Typing in the dialog is covered by RenameDialogTest: over this activity Robolectric
        // never settles once a dialog text field has focus.)
        tileNode("Phone").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("App options", substring = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Rename").assertExists()
        rule.onNodeWithText("Change icon").assertExists()
        rule.activity.homePresses.intValue++
        rule.waitForIdle()
        val phoneKey = app.store.state.value.pages[0].tiles.first { it.role == AppRole.PHONE }.appKey!!
        app.store.update { it.copy(apps = it.apps + (phoneKey to com.broadsheet.launcher.data.AppMeta(label = "Dialer"))) }
        rule.waitForIdle()
        rule.onNodeWithText("Dialer").assertExists()
        rule.onNodeWithText("Phone").assertDoesNotExist()
    }

    @Test fun chosenIconReplacesTheDrawnIcon() {
        val key = app.store.state.value.pages[0].tiles.first { it.role == AppRole.BROWSER }.appKey!!
        assertTrue(!app.apps.hasCustomOrPackIcon(key))
        app.store.update { it.copy(apps = it.apps + (key to com.broadsheet.launcher.data.AppMeta(icon = "file:x.png"))) }
        assertTrue(app.apps.hasCustomOrPackIcon(key))
    }

}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class AppTilesFoldedTest : AppTilesTestBase()

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class AppTilesUnfoldedTest : AppTilesTestBase()
