package com.broadsheet.launcher

import android.app.WallpaperManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.data.WallpaperChoice
import com.broadsheet.launcher.data.WeatherCache
import com.broadsheet.launcher.data.Wallpapers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WallpaperTest {
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()
    private val wm get() = WallpaperManager.getInstance(app)

    @Before fun setUp() { app.store.replaceAll(LauncherState()); Wallpapers.canReadWallpaper = { false } }
    @After fun tearDown() { Wallpapers.canReadWallpaper = { false } }

    private fun Bitmap.pixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    private fun lum(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
    private fun meanLum(b: Bitmap) = b.pixels().map { lum(it) }.average()

    @Test fun plainPaperDayAndNight() {
        val day = Wallpapers.render(app, WallpaperChoice.PAPER, false, 300, 500)
        assertTrue(day.pixels().all { it == Wallpapers.PAPER })
        val night = Wallpapers.render(app, WallpaperChoice.PAPER, true, 300, 500)
        assertTrue(night.pixels().all { it == Wallpapers.NIGHT })
    }

    @Test fun engravingIsInkOnPaperByDayAndPaperOnBlackByNight() {
        val day = Wallpapers.render(app, WallpaperChoice.ENGRAVING, false, 600, 900)
        assertEquals(600, day.width); assertEquals(900, day.height)
        val dp = day.pixels()
        // Only the two-tone palette: every pixel lies between ink and paper.
        assertTrue(dp.all { Color.red(it) in 0x19..0xF6 && Color.blue(it) in 0x19..0xE6 })
        assertTrue("has ink", dp.any { lum(it) < 60 }); assertTrue("has paper", dp.any { lum(it) > 230 })
        val night = Wallpapers.render(app, WallpaperChoice.ENGRAVING, true, 600, 900)
        val np = night.pixels()
        assertTrue("dithered: only black and paper", np.all { it == Wallpapers.NIGHT || it == Wallpapers.PAPER })
        assertTrue("night print is mostly dark", meanLum(night) < meanLum(day))
    }

    @Test fun bitmapCoversTheScreenAndIsSquareOnAFoldable() {
        val (w, h) = Wallpapers.targetSize(app)
        val dm = app.resources.displayMetrics
        assertTrue(w >= dm.widthPixels && h >= dm.heightPixels)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE, true)
        val (fw, fh) = Wallpapers.targetSize(app)
        assertEquals(fw, fh)
        assertTrue(fw >= maxOf(dm.widthPixels, dm.heightPixels))
    }

    @Test fun setOnHomeAndLockThenSwitchesToNight() = runBlocking {
        assertTrue(Wallpapers.apply(app, app.store, WallpaperChoice.ENGRAVING, night = false))
        val home = shadowOf(wm).getBitmap(WallpaperManager.FLAG_SYSTEM)
        val lock = shadowOf(wm).getBitmap(WallpaperManager.FLAG_LOCK)
        assertNotNull(home); assertNotNull(lock)
        val (w, h) = Wallpapers.targetSize(app)
        assertEquals(w, home!!.width); assertEquals(h, home.height)
        assertEquals(WallpaperChoice.ENGRAVING, app.store.state.value.wallpaper.applied)
        val dayLum = meanLum(Bitmap.createScaledBitmap(home, 200, 200, true))

        // Night falls (the page's night rule): the system wallpaper switches to the night print.
        Wallpapers.syncNight(app, app.store, night = true)
        val nightHome = shadowOf(wm).getBitmap(WallpaperManager.FLAG_SYSTEM)!!
        assertTrue(app.store.state.value.wallpaper.appliedNight)
        assertTrue(meanLum(Bitmap.createScaledBitmap(nightHome, 200, 200, true)) < dayLum)
        assertTrue(shadowOf(wm).getBitmap(WallpaperManager.FLAG_LOCK) === nightHome || shadowOf(wm).getBitmap(WallpaperManager.FLAG_LOCK) != null)
    }

    @Test fun savesThePreviousWallpaperAndRestoresIt() = runBlocking {
        // The user's own wallpaper, before Broadsheet.
        val theirs = Bitmap.createBitmap(40, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(20, 120, 200)) }
        wm.setBitmap(theirs, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)

        // Without All files access Android won't hand it over: Broadsheet asks first.
        assertEquals(Wallpapers.BackupResult.NEEDS_PERMISSION, Wallpapers.saveCurrent(app, app.store))
        Wallpapers.canReadWallpaper = { true }
        assertEquals(Wallpapers.BackupResult.SAVED, Wallpapers.saveCurrent(app, app.store))
        Wallpapers.apply(app, app.store, WallpaperChoice.PAPER, night = false)
        assertEquals(Wallpapers.PAPER, shadowOf(wm).getBitmap(WallpaperManager.FLAG_SYSTEM)!!.getPixel(5, 5))
        // Applying again must not overwrite the saved wallpaper with Broadsheet's own.
        assertEquals(Wallpapers.BackupResult.ALREADY_SAVED, Wallpapers.saveCurrent(app, app.store))

        assertEquals(Wallpapers.RestoreResult.RESTORED, Wallpapers.restore(app, app.store))
        val back = shadowOf(wm).getBitmap(WallpaperManager.FLAG_SYSTEM)!!
        assertEquals(Color.rgb(20, 120, 200), back.getPixel(5, 5))
        assertNotNull(shadowOf(wm).getBitmap(WallpaperManager.FLAG_LOCK))
        assertNull("no longer managed", app.store.state.value.wallpaper.applied)
    }

    @Test fun changedElsewhereStopsTheDayNightSwitching() = runBlocking {
        Wallpapers.apply(app, app.store, WallpaperChoice.ENGRAVING, night = false)
        Wallpapers.onSystemWallpaperChanged(app, app.store)            // our own change: ignored
        assertEquals(WallpaperChoice.ENGRAVING, app.store.state.value.wallpaper.applied)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(30))
        Wallpapers.onSystemWallpaperChanged(app, app.store)            // someone else's
        assertNull(app.store.state.value.wallpaper.applied)
    }

    @Test fun nextSwitchIsTheNextSunsetOrSunrise() {
        val now = 1_000_000L
        val s = LauncherState().copy(weather = WeatherCache(10.0, 0, "X", 0.0, 0.0, now,
            sunrises = listOf(now - 5000, now + 90_000), sunsets = listOf(now + 40_000)))
        assertEquals(now + 40_000, Wallpapers.nextSwitchAt(s, now))
        assertNull(Wallpapers.nextSwitchAt(s.copy(settings = s.settings.copy(nightMode = NightMode.OFF)), now))
    }
}
