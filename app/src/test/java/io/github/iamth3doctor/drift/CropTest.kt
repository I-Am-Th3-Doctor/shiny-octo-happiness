package io.github.iamth3doctor.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropTest {
    private val vw = 1168
    private val vh = 1728

    /** On-screen pixels per video pixel must be identical on both axes (no stretching). */
    private fun assertUniform(viewW: Int, viewH: Int, c: CropWindow) {
        val sx = viewW / (c.scaleX * vw)
        val sy = viewH / (c.scaleY * vh)
        assertEquals("stretched on $viewW x $viewH", sx, sy, sx * 1e-4f)
    }

    /** The visible window stays inside the video: full-bleed, no bars. */
    private fun assertInside(c: CropWindow) {
        assertTrue(c.offX >= -1e-6f && c.offY >= -1e-6f)
        assertTrue(c.offX + c.scaleX <= 1f + 1e-6f)
        assertTrue(c.offY + c.scaleY <= 1f + 1e-6f)
    }

    private val screens = listOf(
        1080 to 2400, // tall phone / folded cover screen
        1080 to 2640, // Razr inner screen, portrait
        2640 to 1080, // landscape
        2208 to 1840, // book foldable, unfolded
        1840 to 2208,
        vw to vh, // same aspect as the video
        720 to 748, // small square-ish cover screen
    )

    @Test fun coverIsUniformAndFullBleedEverywhere() {
        for ((w, h) in screens) {
            for (shift in listOf(-1f, -0.035f, 0f, 0.02f, 1f)) {
                val c = Crop.cover(w, h, vw, vh, shiftX = shift, shiftY = shift)
                assertUniform(w, h, c)
                assertInside(c)
            }
        }
    }

    @Test fun centredWithoutShift() {
        val c = Crop.cover(1080, 2400, vw, vh)
        assertEquals(0.5f, c.offX + c.scaleX / 2, 1e-5f)
        assertEquals(0.5f, c.offY + c.scaleY / 2, 1e-5f)
    }

    @Test fun overscanLeavesRoomToPanEvenAtMatchingAspect() {
        val c0 = Crop.cover(vw, vh, vw, vh)
        val c1 = Crop.cover(vw, vh, vw, vh, shiftX = 0.03f)
        assertEquals(0.03f, c1.offX - c0.offX, 1e-5f)
    }

    @Test fun degenerateSizesDoNotCrash() {
        assertEquals(CropWindow(1f, 1f, 0f, 0f), Crop.cover(0, 0, vw, vh))
    }

    @Test fun diveTimesMatchBakedClips() {
        // Source dive is ~2.0 s; the crossfade clip trims the first 0.75 s.
        assertEquals(1250L, LoopMode.CROSSFADE.diveMs)
        assertEquals(2000L, LoopMode.PINGPONG.diveMs)
        assertEquals(LoopMode.CROSSFADE, LoopMode.byKey("nonsense"))
    }
}
