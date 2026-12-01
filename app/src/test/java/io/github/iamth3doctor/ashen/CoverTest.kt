package io.github.iamth3doctor.ashen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverTest {
    private val iw = Scene.IMAGE_W
    private val ih = Scene.IMAGE_H

    // Phones, folded cover screens, unfolded inner screens (portrait and landscape), tablets.
    private val screens = listOf(
        1080 to 2400, 1080 to 2340, 1440 to 3120, 1080 to 2092, 904 to 2316,
        2208 to 1840, 1840 to 2208, 2076 to 2152, 2152 to 2076, 2400 to 1080, 1600 to 2560,
    )

    @Test
    fun fillsScreenWithoutStretching() {
        for ((w, h) in screens) for (margin in listOf(0f, 0.03f, 0.06f)) {
            val c = Cover.compute(w, h, iw, ih, Scene.FOCUS_X, Scene.FOCUS_Y, margin)
            // Uniform scale: one screen pixel covers the same image distance on both axes.
            val pxX = c.scaleX * iw / w
            val pxY = c.scaleY * ih / h
            assertEquals("aspect $w x $h", pxX, pxY, pxX * 1e-4f)
            // The crop, plus the parallax margin, stays inside the image: no bars, no edge smear.
            val padX = c.scaleX * margin / 2f - 1e-5f
            val padY = c.scaleY * margin / 2f - 1e-5f
            assertTrue("x $w x $h $c", c.offsetX >= padX && c.offsetX + c.scaleX <= 1f - padX)
            assertTrue("y $w x $h $c", c.offsetY >= padY && c.offsetY + c.scaleY <= 1f - padY)
            // One axis is fully used (cover, not contain) when there's no margin.
            if (margin == 0f) assertTrue(c.scaleX > 0.9999f || c.scaleY > 0.9999f)
        }
    }

    @Test
    fun faceStaysInFrameFoldedAndUnfolded() {
        for ((w, h) in screens) {
            val c = Cover.compute(w, h, iw, ih, Scene.FOCUS_X, Scene.FOCUS_Y, 0.03f)
            // Both eyes and the mouth are on screen.
            val e = Scene.EYES
            assertTrue(c.containsImage(e[0], e[1]) && c.containsImage(e[2], e[3]))
            assertTrue(c.containsImage(552f / iw, 1310f / ih))
        }
    }
}
