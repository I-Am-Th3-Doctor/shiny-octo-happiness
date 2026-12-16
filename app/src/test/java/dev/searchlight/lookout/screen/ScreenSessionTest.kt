package dev.searchlight.lookout.screen

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenSessionTest {
    private fun session(vararg texts: Pair<String, ItemKind>) = ScreenSession("com.example", null).also { s ->
        s.publish(texts.mapIndexed { i, (t, k) -> ScreenItem(i, t, k, Rect(0, i * 10, 100, i * 10 + 9), null, null) }, false)
    }

    @Test fun findsPhraseWithContext() {
        val long = "The lighthouse keeper climbed the stairs every evening to trim the wick and wind the clockwork that turned the great lens."
        val s = session(long to ItemKind.TEXT, "Settings" to ItemKind.CONTROL)
        val hits = s.search("trim the wick")
        assertEquals(1, hits.size)
        val h = hits[0]
        assertEquals("trim the wick", h.snippet.substring(h.start, h.end).lowercase())
        assertTrue(h.snippet.startsWith("…"))
    }

    @Test fun allWordsMustAppearAndExactRanksFirst() {
        val s = session("Battery saver" to ItemKind.CONTROL, "Battery usage since full charge" to ItemKind.TEXT, "Display" to ItemKind.CONTROL)
        assertTrue(s.search("battery display").isEmpty())
        val hits = s.search("battery saver")
        assertEquals(1, hits.size)
        assertEquals(ItemKind.CONTROL, hits[0].kind)
    }

    @Test fun discardDropsEverything() {
        val s = session("Hello world" to ItemKind.TEXT)
        assertEquals(1, s.search("hello").size)
        s.discard()
        assertTrue(s.search("hello").isEmpty())
        assertTrue(s.isDiscarded)
        assertEquals(ScreenStatus.Off, s.status.value)
        assertEquals(0, ScreenReader.diag.value.heldNow)
    }

    @Test fun publishAfterDiscardIsIgnored() {
        val s = ScreenSession("com.example", null)
        s.discard()
        s.publish(listOf(ScreenItem(0, "late text", ItemKind.TEXT, Rect(), null, null)), false)
        assertTrue(s.search("late").isEmpty())
    }

    @Test fun privateBrowsingMarkers() {
        assertTrue(ScreenGuard.looksPrivateId("com.android.chrome:id/incognito_ntp"))
        assertTrue(ScreenGuard.looksPrivateText("You've gone Incognito"))
        assertTrue(ScreenGuard.looksPrivateText("Private browsing"))
        assertFalse(ScreenGuard.looksPrivateText("Privacy policy"))
        assertFalse(ScreenGuard.looksPrivateId("com.android.chrome:id/url_bar"))
    }
}
