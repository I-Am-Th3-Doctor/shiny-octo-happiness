package com.broadsheet.launcher

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.broadsheet.launcher.ui.RenameDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RenameDialogTest {
    @get:Rule val rule = createComposeRule()

    @Test fun typeAndSave() {
        var saved: String? = null
        rule.setContent { RenameDialog("Phone", {}) { saved = it } }
        rule.onNode(hasSetTextAction()).performTextReplacement("Dialer")
        rule.onNodeWithText("SAVE").performClick()
        assertEquals("Dialer", saved)
    }

    @Test fun resetClearsTheName() {
        var saved: String? = null
        rule.setContent { RenameDialog("Phone", {}) { saved = it } }
        rule.onNodeWithText("RESET").performClick()
        assertEquals("", saved)
    }
}
