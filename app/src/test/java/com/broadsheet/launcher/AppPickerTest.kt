package com.broadsheet.launcher

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.ui.AppPickerDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app picker used by Settings › Top six (tap a slot, pick an app). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class AppPickerTest {
    @get:Rule val rule = createComposeRule()

    @Test fun pickingAnAppReturnsItsKey() {
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        TestApps.install(app); app.apps.reload()
        var picked: String? = null
        rule.setContent { AppPickerDialog("Top six, slot 3", {}) { picked = it } }
        rule.onNodeWithText("Notes").performClick()
        assertEquals(app.apps.apps.value.first { it.component == TestApps.NOTES }.key, picked)
    }
}
