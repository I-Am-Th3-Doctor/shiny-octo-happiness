package io.github.iamth3doctor.searchlight.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSchemeTest {

    @Test fun tonesReadEvenlyLightToDark() {
        assertEquals(100f, SettingsScheme.lstar(0xFFFFFFFF.toInt()), 0.01f)
        assertEquals(0f, SettingsScheme.lstar(0xFF000000.toInt()), 0.01f)
        // Every seed hue, at every tone the schemes use: L* lands on the tone, darker to lighter.
        for (hue in listOf(15f, 210f, 120f, 260f, 330f, 45f)) {
            var last = -1f
            for (t in listOf(6, 10, 12, 17, 20, 22, 30, 40, 50, 60, 80, 90, 92, 94, 96, 98)) {
                val l = SettingsScheme.lstar(SettingsScheme.toneOf(hue, 0.6f, t))
                assertEquals("hue $hue tone $t", t.toFloat(), l, 1.5f)
                assertTrue(l > last)
                last = l
            }
        }
    }

    @Test fun searchFoldsCaseAccentsAndPunctuation() {
        assertEquals("wi fi", SettingsPage.fold("Wi-Fi"))
        assertEquals("gestures input", SettingsPage.fold("Gestures & input"))
        assertEquals("cafe", SettingsPage.fold("Café"))
        assertEquals("dynamic island", SettingsPage.fold("  DYNAMIC   island "))
    }
}
