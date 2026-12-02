package io.github.iamth3doctor.searchlight

import android.app.AlertDialog
import android.app.Instrumentation
import android.app.WallpaperManager
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.iamth3doctor.searchlight.wallpaper.Bundled
import io.github.iamth3doctor.searchlight.wallpaper.CropMath
import io.github.iamth3doctor.searchlight.wallpaper.Screens
import io.github.iamth3doctor.searchlight.wallpaper.WallpaperActivity
import io.github.iamth3doctor.searchlight.wallpaper.WallpaperCropActivity
import io.github.iamth3doctor.searchlight.wallpaper.WallpaperKeys
import io.github.iamth3doctor.searchlight.wallpaper.WallpaperPreviewActivity
import io.github.iamth3doctor.searchlight.widgets.WidgetGridView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Wallpapers: "Wallpapers" in the long-press edit bar and in Settings, both opening the picker;
 * the current one marked; Searchlight's own previewed full screen and set on the home screen
 * only, the lock screen only, and both; a photo cropped (the widest screen's shape, never
 * uncovered) and set; the live-wallpaper and photo pickers opened; a day and a night wallpaper
 * swapping with the theme; the default restored. Folded and unfolded (the screenshot run's passes).
 */
@RunWith(AndroidJUnit4::class)
class WallpaperDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as SearchlightApp
    private val pkg = app.packageName
    private val store get() = app.wallpapers
    private val wm = WallpaperManager.getInstance(app)
    private val prefix = InstrumentationRegistry.getArguments().getString("shotPrefix") ?: "device"
    private val dir = "/sdcard/Download/searchlight-shots"

    private fun shell(cmd: String): String =
        instrumentation.uiAutomation.executeShellCommand(cmd).use { String(java.io.FileInputStream(it.fileDescriptor).readBytes()) }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun <T> onMain(read: () -> T): T {
        var v: T? = null
        main { v = read() }
        @Suppress("UNCHECKED_CAST") return v as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return
            Thread.sleep(150)
        }
        throw AssertionError("timed out: $what")
    }

    /** Waits until the wallpaper thread has finished what's queued on it. */
    private fun settled() {
        val done = java.util.concurrent.CountDownLatch(1)
        store.afterQueued { done.countDown() }
        assertTrue("the wallpaper thread finished", done.await(20, java.util.concurrent.TimeUnit.SECONDS))
        instrumentation.waitForIdleSync()
    }

    private fun shot(name: String) {
        Thread.sleep(1200)
        shell("screencap -p $dir/${prefix}_font1.0_$name.png")
    }

    private fun homeId() = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
    private fun lockId() = wm.getWallpaperId(WallpaperManager.FLAG_LOCK)

    @Before fun setUp() {
        shell("mkdir -p $dir")
        shell("cmd role add-role-holder --user 0 android.app.role.HOME $pkg")
        shell("cmd uimode night no")
        restore()
    }

    @After fun tearDown() {
        listOf(WallpaperPreviewActivity.current, WallpaperCropActivity.current, WallpaperActivity.current).forEach { a -> a?.let { main { it.finish() } } }
        shell("cmd uimode night no")
        restore()
    }

    /** The phone's default on both screens, nothing remembered. */
    private fun restore() {
        var ok = false
        main { store.restoreDefault { ok = it } }
        settled()
        waitFor("restored") { ok }
    }

    private fun openPicker(): WallpaperActivity {
        WallpaperActivity.open(app)
        waitFor("the picker") { onMain { WallpaperActivity.current?.hasWindowFocus() == true } }
        return onMain { WallpaperActivity.current!! }
    }

    private fun preview(key: String): WallpaperPreviewActivity {
        WallpaperPreviewActivity.open(app, key)
        waitFor("the preview of $key") { onMain { WallpaperPreviewActivity.current?.let { it.key == key && it.loaded && it.hasWindowFocus() } == true } }
        return onMain { WallpaperPreviewActivity.current!! }
    }

    /** Taps item [i] of a list dialog. */
    private fun pick(d: AlertDialog, i: Int) = main { d.listView.performItemClick(d.listView.adapter.getView(i, null, d.listView), i, i.toLong()) }

    private fun chipIn(v: View): Boolean = v.findViewWithTag<View>("wallpaper_current_chip") != null

    @Test fun theEditBarAndSettingsBothOpenThePicker() {
        ActivityScenario.launch(MainActivity::class.java).use { home ->
            Thread.sleep(1500)
            // A long press on empty home space: the edit bar, with "Wallpapers".
            var spot = 0 to 0
            home.onActivity { a ->
                val grid = a.findViewById<WidgetGridView>(R.id.widgetGrid)
                val loc = IntArray(2)
                grid.getLocationOnScreen(loc)
                val taken = (0 until grid.childCount).map { i -> grid.getChildAt(i).let { c -> Rect(loc[0] + c.left - 40, loc[1] + c.top - 40, loc[0] + c.right + 40, loc[1] + c.bottom + 40) } }
                val xs = listOf(0.5f, 0.3f, 0.7f).map { (loc[0] + grid.width * it).toInt() }
                val ys = listOf(0.3f, 0.2f, 0.45f, 0.6f).map { (loc[1] + grid.height * it).toInt() }
                spot = xs.flatMap { x -> ys.map { y -> x to y } }.first { (x, y) -> taken.none { it.contains(x, y) } }
            }
            shell("input swipe ${spot.first} ${spot.second} ${spot.first} ${spot.second} 1200")
            Thread.sleep(800)
            var shown = false
            home.onActivity { a -> shown = a.findViewById<View>(R.id.editWallpapers).isShown }
            assertTrue("Wallpapers in the edit bar", shown)
            shot("170-wallpaper-edit-bar")
            home.onActivity { a -> a.findViewById<View>(R.id.editWallpapers).performClick() }
            waitFor("the picker from the edit bar") { onMain { WallpaperActivity.current?.hasWindowFocus() == true } }
            var editing = true
            home.onActivity { a -> editing = a.findViewById<WidgetGridView>(R.id.widgetGrid).editMode }
            assertTrue("edit mode left behind", !editing)
            main { WallpaperActivity.current!!.finish() }
            waitFor("closed") { onMain { WallpaperActivity.current == null } }
        }
        // Settings > Wallpapers: the same picker.
        ActivityScenario.launch(SettingsActivity::class.java).use { s ->
            Thread.sleep(800)
            s.onActivity { a -> a.findViewById<View>(R.id.wallpapersRow).performClick() }
            waitFor("the picker from Settings") { onMain { WallpaperActivity.current?.hasWindowFocus() == true } }
        }
    }

    @Test fun searchlightsOwnOnHomeOnlyLockOnlyAndBoth() {
        val cumulus = Bundled.CUMULUS.key
        // The default on now: marked current, and not one of ours.
        val picker = openPicker()
        val current = onMain { picker.window.decorView.findViewWithTag<View>("wallpaper_current_home") }
        assertNotNull(current)
        assertTrue("the current one is marked", onMain { chipIn(current) })
        assertTrue("no tile of ours is current", onMain { Bundled.entries.none { chipIn(picker.window.decorView.findViewWithTag("wallpaper_bundled_${it.id}")) } })

        // Tap a tile: its full-screen preview, the picture covering the screen and cropped, not stretched.
        main { picker.window.decorView.findViewWithTag<View>("wallpaper_bundled_cumulus").performClick() }
        waitFor("the preview") { onMain { WallpaperPreviewActivity.current?.let { it.loaded && it.hasWindowFocus() } == true } }
        val p = onMain { WallpaperPreviewActivity.current!! }
        assertEquals(cumulus, p.key)
        assertFullBleed(p.image)
        shot("172-wallpaper-preview")
        val d = onMain { p.showSet() }
        assertEquals(3, onMain { d.listView.adapter.count })
        assertEquals(listOf("Home screen", "Lock screen", "Both"), onMain { (0 until 3).map { d.listView.adapter.getItem(it).toString() } })
        shot("173-wallpaper-set-dialog")

        // Home only: the home screen changes, the lock screen keeps what it had.
        val home0 = homeId()
        pick(d, 0)
        settled()
        waitFor("the preview closes") { onMain { WallpaperPreviewActivity.current == null } }
        assertNotEquals("home changed", home0, homeId())
        assertEquals(cumulus, store.currentKey(home = true))
        assertTrue("the lock screen has its own (the old one)", store.lockSeparate())
        assertNotEquals("lock unchanged", cumulus, store.currentKey(home = false))

        // Lock only: the lock screen changes, home stays.
        val home1 = homeId()
        val lock1 = lockId()
        val again = preview(cumulus)
        pick(onMain { again.showSet() }, 1)
        settled()
        assertEquals("home unchanged", home1, homeId())
        assertNotEquals("lock changed", lock1, lockId())
        assertEquals(cumulus, store.currentKey(home = false))

        // Both, with another one: both change.
        val ridge = Bundled.RIDGELINE.key
        val ridgePreview = preview(ridge)
        pick(onMain { ridgePreview.showSet() }, 2)
        settled()
        assertNotEquals(home1, homeId())
        assertEquals(ridge, store.currentKey(home = true))
        assertEquals(ridge, store.currentKey(home = false))

        // Back on the picker: it's marked current, at the top and on its tile.
        waitFor("the picker again") { onMain { WallpaperActivity.current?.hasWindowFocus() == true } }
        main { WallpaperActivity.current!!.render() }
        val root = onMain { WallpaperActivity.current!!.window.decorView }
        assertTrue(onMain { chipIn(root.findViewWithTag("wallpaper_bundled_ridgeline")) })
        assertTrue(onMain { !chipIn(root.findViewWithTag("wallpaper_bundled_cumulus")) })
        assertTrue(onMain { "Ridgeline" in textsIn(root.findViewWithTag("wallpaper_current_home")).joinToString() })
        shot("171-wallpaper-picker")
    }

    @Test fun aPhotoIsCroppedToTheScreenAndSet() {
        // A landscape photo: stripes, so a stretch would show.
        val src = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888)
        Canvas(src).apply {
            drawColor(Color.rgb(70, 110, 150))
            val paint = Paint().apply { color = Color.rgb(230, 220, 200) }
            for (x in 0 until 3000 step 200) drawRect(x.toFloat(), 0f, x + 100f, 2000f, paint)
        }
        val file = File(app.cacheDir, "test_photo.png").apply { outputStream().use { src.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        WallpaperCropActivity.open(app, Uri.fromFile(file))
        waitFor("the crop") { onMain { WallpaperCropActivity.current?.crop?.bitmap != null && WallpaperCropActivity.current?.hasWindowFocus() == true } }
        val c = onMain { WallpaperCropActivity.current!! }
        val view = onMain { c.crop }
        val screens = store.screens()
        assertEquals("the frame is the widest screen's shape", CropMath.cropAspect(screens), onMain { view.frame.width / view.frame.height }, 0.01f)
        fun covers() = onMain {
            val b = view.bitmap!!
            view.imageX <= view.frame.left + 0.5f && view.imageY <= view.frame.top + 0.5f &&
                view.imageX + b.width * view.scale >= view.frame.right - 0.5f && view.imageY + b.height * view.scale >= view.frame.bottom - 0.5f
        }
        assertTrue("the photo covers the frame", covers())
        main { view.moveBy(-5000f, -5000f) }
        assertTrue("dragged too far, it still covers it", covers())
        main { view.moveBy(2000f, 0f) }
        shot("174-wallpaper-crop")
        main { c.useCrop() }
        waitFor("the preview of the crop") { onMain { WallpaperPreviewActivity.current?.loaded == true } }
        val key = WallpaperCropActivity.lastSaved!!
        assertEquals(key, onMain { WallpaperPreviewActivity.current!!.key })
        // Saved in the crop's shape, never stretched.
        val saved = File(store.photoDir, WallpaperKeys.photoFile(key)!!)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(saved.path, o)
        assertEquals(CropMath.cropAspect(screens), o.outWidth.toFloat() / o.outHeight, 0.01f)
        assertFullBleed(onMain { WallpaperPreviewActivity.current!!.image })
        pick(onMain { WallpaperPreviewActivity.current!!.showSet() }, 2)
        settled()
        assertEquals(key, store.currentKey(home = true))
        assertEquals(key, store.currentKey(home = false))
    }

    @Test fun thePhotoAndLiveWallpaperPickersOpen() {
        val photoAccess = app.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)
        val picker = openPicker()
        val live = Instrumentation.ActivityMonitor(IntentFilter(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER), null, true)
        val photos = Instrumentation.ActivityMonitor(IntentFilter(MediaStore.ACTION_PICK_IMAGES).apply { addDataType("image/*") }, null, true)
        instrumentation.addMonitor(live)
        instrumentation.addMonitor(photos)
        try {
            main { picker.window.decorView.findViewWithTag<View>("wallpaper_live").performClick() }
            waitFor("the live wallpaper picker") { live.hits == 1 }
            main { picker.window.decorView.findViewWithTag<View>("wallpaper_photos").performClick() }
            waitFor("the photo picker") { photos.hits == 1 }
        } finally {
            instrumentation.removeMonitor(live)
            instrumentation.removeMonitor(photos)
        }
        // The photo picker needs no permission: photo access is as it was, never asked for.
        assertEquals(photoAccess, app.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES))
    }

    @Test fun dayAndNightSwapWithTheTheme() {
        val day = Bundled.CIRRUS.key
        val night = Bundled.NIGHT_RIDGE.key
        preview(day)
        main { WallpaperPreviewActivity.current!!.choose(forNight = false) }
        settled()
        assertEquals("by day, the day one", day, store.currentKey(home = true))
        preview(night)
        main { WallpaperPreviewActivity.current!!.choose(forNight = true) }
        settled()
        assertEquals("still day", day, store.currentKey(home = true))
        // Night: the night one, on both screens.
        shell("cmd uimode night yes")
        waitFor("the night wallpaper") { store.currentKey(home = true) == night }
        settled()
        assertEquals(night, store.currentKey(home = false))
        val picker = openPicker()
        main { picker.render() }
        assertEquals("High cirrus", onMain { (picker.window.decorView.findViewWithTag<android.widget.TextView>("wallpaper_day_value")).text.toString() })
        assertEquals("Night ridge", onMain { (picker.window.decorView.findViewWithTag<android.widget.TextView>("wallpaper_night_value")).text.toString() })
        main { picker.window.decorView.findViewWithTag<android.widget.ScrollView>("wallpaper_scroll").let { it.scrollTo(0, picker.window.decorView.findViewWithTag<View>("wallpaper_day").top) } }
        shot("175-wallpaper-day-night")
        // Day again.
        shell("cmd uimode night no")
        waitFor("the day wallpaper") { store.currentKey(home = true) == day }
        // Only one chosen: it serves both.
        main { store.choose(null, forNight = true) }
        settled()
        shell("cmd uimode night yes")
        Thread.sleep(2000)
        settled()
        assertEquals("one alone serves the night too", day, store.currentKey(home = true))
    }

    @Test fun restoreDefaultBringsTheDefaultBackOnBothScreens() {
        main { store.set(Bundled.STILL_LAKE.key, Screens.HOME) }
        settled()
        main { store.set(Bundled.DAWN_HAZE.key, Screens.LOCK) }
        settled()
        assertTrue(store.lockSeparate())
        val picker = openPicker()
        main { picker.confirmRestore() }
        val d = onMain { picker.lastDialog!! }
        main { d.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
        settled()
        assertNull(store.currentKey(home = true))
        assertTrue("the lock screen follows home again", !store.lockSeparate())
        assertNull(store.day)
        main { picker.render() }
        assertTrue(onMain { Bundled.entries.none { chipIn(picker.window.decorView.findViewWithTag("wallpaper_bundled_${it.id}")) } })
    }

    /** The picture fills [v] edge to edge, cropped not stretched (centre crop, one scale). */
    private fun assertFullBleed(v: ImageView) = onMain {
        assertEquals(ImageView.ScaleType.CENTER_CROP, v.scaleType)
        val d = v.drawable!!
        val s = maxOf(v.width.toFloat() / d.intrinsicWidth, v.height.toFloat() / d.intrinsicHeight)
        assertTrue("covers the width", d.intrinsicWidth * s >= v.width - 1)
        assertTrue("covers the height", d.intrinsicHeight * s >= v.height - 1)
        val vals = FloatArray(9).also { v.imageMatrix.getValues(it) }
        assertEquals("one scale both ways", vals[0], vals[4], 0.0001f)
        assertTrue("the view fills the screen", v.width >= v.rootView.width - 1 && v.height >= v.rootView.height - 1)
    }

    private fun textsIn(v: View): List<String> = when (v) {
        is android.widget.TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textsIn(v.getChildAt(it)) }
        else -> emptyList()
    }
}
