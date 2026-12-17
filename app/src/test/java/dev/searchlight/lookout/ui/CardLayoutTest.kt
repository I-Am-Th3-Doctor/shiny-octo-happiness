package dev.searchlight.lookout.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Placement of the compact search / top-six card around the activation point (units: dp). */
class CardLayoutTest {
    private data class Screen(val name: String, val w: Float, val h: Float)
    private val inner = Screen("inner", 840f, 940f)
    private val cover = Screen("cover", 400f, 880f)
    private val m = 12f; private val top = 36f
    private fun bottom(s: Screen, ime: Float = 0f) = s.h - maxOf(ime, 24f) - m
    private val bubble = 56f
    private val gap = 8f

    private fun place(s: Screen, x: Float, y: Float, ch: Float, ime: Float = 0f): Pair<CardPlacement, Float> {
        val cw = CardLayout.cardWidth(s.w, m, 520f)
        return CardLayout.place(s.w, x, y, bubble, bubble, cw, ch, m, top, bottom(s, ime), gap = gap, decideBottom = bottom(s)) to cw
    }

    private fun assertInside(s: Screen, p: CardPlacement, cw: Float, ch: Float, ime: Float = 0f) {
        assertTrue("left ${p.left}", p.left >= m - 0.01f)
        assertTrue("right ${p.left + cw}", p.left + cw <= s.w - m + 0.01f)
        assertTrue("top ${p.top}", p.top >= top - 0.01f)
        assertTrue("bottom ${p.top + ch}", p.top + ch <= bottom(s, ime) + 0.01f)
    }

    @Test fun widthIs85PercentCappedAndSmallerOnCover() {
        assertEquals(520f, CardLayout.cardWidth(inner.w, m, 520f), 0.01f)
        assertEquals(340f, CardLayout.cardWidth(cover.w, m, 520f), 0.01f)
        assertTrue(CardLayout.cardWidth(cover.w, m, 520f) < cover.w)
    }

    @Test fun leftEdgeBubbleOpensThereAndGrowsInward() {
        for (s in listOf(inner, cover)) {
            val (p, cw) = place(s, 0f, 300f, 200f)
            assertEquals(-1, p.edge); assertEquals(m, p.left, 0.01f)
            assertEquals(300f + bubble + gap, p.top, 0.01f); assertFalse(p.growsUp)
            assertInside(s, p, cw, 200f)
        }
    }

    @Test fun rightEdgeBubbleOpensThereAndGrowsInward() {
        for (s in listOf(inner, cover)) {
            val (p, cw) = place(s, s.w - bubble, 300f, 200f)
            assertEquals(1, p.edge); assertEquals(s.w - m - cw, p.left, 0.01f)
            assertEquals(300f + bubble + gap, p.top, 0.01f)
            assertInside(s, p, cw, 200f)
        }
    }

    @Test fun midScreenBubbleIsCentredOnIt() {
        val (p, cw) = place(inner, inner.w / 2 - bubble / 2, 400f, 200f)
        assertEquals(0, p.edge)
        assertEquals(inner.w / 2, p.left + cw / 2, 0.5f)
        assertEquals(400f + bubble + gap, p.top, 0.01f)
    }

    @Test fun bottomBubbleGrowsUpwardFromItsBottom() {
        for (s in listOf(inner, cover)) {
            val y = s.h - 140f
            val (p, cw) = place(s, 0f, y, 260f)
            assertTrue(p.growsUp)
            assertEquals(y - gap - 260f, p.top, 0.01f)
            assertInside(s, p, cw, 260f)
        }
    }

    @Test fun cornersClampInsideTheScreen() {
        for (s in listOf(inner, cover)) for ((x, y) in listOf(0f to 0f, s.w - bubble to 0f, 0f to s.h - bubble, s.w - bubble to s.h - bubble)) {
            val ch = s.h * 0.6f
            val (p, cw) = place(s, x, y, ch)
            assertInside(s, p, cw, ch)
        }
    }

    @Test fun keyboardPushesCardUpOnlyAsFarAsNeeded() {
        val ime = 330f
        val (noKb, _) = place(cover, 0f, 300f, 300f)
        val (kb, cw) = place(cover, 0f, 300f, 300f, ime)
        assertEquals(300f + bubble + gap, noKb.top, 0.01f)
        assertEquals(bottom(cover, ime) - 300f, kb.top, 0.01f) // bottom sits right on the keyboard
        assertInside(cover, kb, cw, 300f, ime)
        // A card that already clears the keyboard doesn't move.
        val (small, _) = place(cover, 0f, 120f, 150f, ime)
        assertEquals(120f + bubble + gap, small.top, 0.01f)
    }

    @Test fun cardNeverCoversTheBubbleWithoutKeyboard() {
        for (s in listOf(inner, cover)) for (fx in listOf(0f, 0.5f, 1f)) for (y in listOf(60f, 300f, s.h / 2, s.h - 200f)) {
            val x = (s.w - bubble) * fx
            val (p, cw) = place(s, x, y, 300f)
            val overlapX = p.left < x + bubble && x < p.left + cw
            val overlapY = p.top < y + bubble && y < p.top + 300f
            assertFalse("${s.name} x=$x y=$y covers the bubble", overlapX && overlapY)
        }
    }

    @Test fun keyboardDoesNotFlipDirection() {
        // Direction is decided against the screen without the keyboard: a card hanging down stays hanging down.
        val (p, _) = place(cover, 0f, 380f, 200f, 330f)
        assertFalse(p.growsUp)
    }
}
