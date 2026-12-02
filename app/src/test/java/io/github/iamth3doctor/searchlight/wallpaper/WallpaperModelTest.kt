package io.github.iamth3doctor.searchlight.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperModelTest {

    @Test fun keys() {
        assertEquals(Bundled.CUMULUS, Bundled.of("bundled:cumulus"))
        assertNull(Bundled.of("bundled:nope"))
        assertEquals("photo_1.jpg", WallpaperKeys.photoFile(WallpaperKeys.photo("photo_1.jpg")))
        assertNull("not a plain file name", WallpaperKeys.photoFile("photo:../prefs.xml"))
        assertNull(WallpaperKeys.photoFile("bundled:cumulus"))
        assertTrue(WallpaperKeys.isKnown("photo:a.jpg"))
    }

    @Test fun dayAndNight() {
        assertEquals("d", DayNight.pick("d", "n", isNight = false))
        assertEquals("n", DayNight.pick("d", "n", isNight = true))
        assertEquals("one alone serves both", "d", DayNight.pick("d", null, isNight = true))
        assertEquals("n", DayNight.pick(null, "n", isNight = false))
        assertNull(DayNight.pick(null, null, isNight = true))
    }

    @Test fun theCropIsTheWidestScreensShape() {
        // Folded 1080 x 2400 and unfolded 2208 x 1840 (landscape by nature): the unfolded one, upright.
        val screens = listOf(1080 to 2400, 2208 to 1840)
        assertEquals(1840f / 2208f, CropMath.cropAspect(screens), 0.0001f)
        assertEquals(1080f / 2400f, CropMath.innerAspect(screens)!!, 0.0001f)
        assertNull("one screen: nothing inside", CropMath.innerAspect(listOf(1080 to 2400)))
        assertEquals(CropMath.FALLBACK_ASPECT, CropMath.cropAspect(emptyList()), 0f)
    }

    @Test fun theFrameFitsAndCovers() {
        val f = CropMath.frame(Box(0f, 0f, 1000f, 1000f), 0.5f)
        assertEquals(Box(250f, 0f, 750f, 1000f), f)
        val wide = CropMath.frame(Box(0f, 0f, 1000f, 400f), 2f)
        assertEquals(Box(100f, -50f, 900f, 350f).width, wide.width, 0.01f)
        assertEquals(400f, CropMath.frame(Box(0f, 0f, 1000f, 400f), 0.5f).height, 0.01f)
        val inner = CropMath.inner(f, 0.25f)
        assertEquals(250f, inner.width, 0.01f)
        assertEquals(f.centerX, inner.centerX, 0.01f)
        // A 4000 x 3000 photo covers a 500 x 1000 frame from 1/3 scale.
        assertEquals(1000f / 3000f, CropMath.coverScale(4000f, 3000f, f), 0.0001f)
    }

    @Test fun theImageNeverLeavesTheFrameUncovered() {
        // 1333 px wide on screen, frame 250..750: its left edge stays between 750 - 1333 and 250.
        assertEquals(250f, CropMath.clampEdge(400f, 1333f, 250f, 750f), 0f)
        assertEquals(-583f, CropMath.clampEdge(-900f, 1333f, 250f, 750f), 0.01f)
        assertEquals(0f, CropMath.clampEdge(0f, 1333f, 250f, 750f), 0f)
    }

    @Test fun theCropInThePhotosPixels() {
        val frame = Box(250f, 0f, 750f, 1000f)
        val c = CropMath.cropInImage(frame, x = -100f, y = 0f, scale = 0.5f, imgW = 4000, imgH = 3000)
        assertEquals(Box(700f, 0f, 1700f, 2000f), c)
        assertEquals(1200 to 2400, CropMath.outputSize(Box(0f, 0f, 1500f, 3000f), 2400))
        assertEquals("never enlarged", 1000 to 2000, CropMath.outputSize(c, 2400))
        assertEquals(4, CropMath.sampleSize(8000, 6000, 1840, 1440))
        assertEquals(1, CropMath.sampleSize(2000, 2400, 1840, 2400))
    }
}
