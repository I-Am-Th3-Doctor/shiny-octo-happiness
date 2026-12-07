package io.github.iamth3doctor.searchlight

import android.app.Activity
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.iamth3doctor.searchlight.weather.HourPoint
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherDetail
import io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity
import io.github.iamth3doctor.searchlight.widgets.BuiltInWidget
import io.github.iamth3doctor.searchlight.widgets.GridSpec
import io.github.iamth3doctor.searchlight.widgets.SpongeWeatherWidgetView
import io.github.iamth3doctor.searchlight.widgets.WidgetController
import io.github.iamth3doctor.searchlight.widgets.WidgetGridView
import io.github.iamth3doctor.searchlight.widgets.WidgetPickerActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Sponge Weather as the person uses it: picked from the widget picker beside the other weather
 * widgets, placed at a fixed 2 × 2; just a big sponge picture for the condition (the sun by day,
 * the moon, with a violet cloud when cloudy, by night; drops only when rain is reported) from the same reading as the other weather widgets,
 * centered and floating on the wallpaper: no card, no background, no text. A tap opens the
 * weather screen. The other weather widgets are still offered. Runs folded and unfolded.
 */
@RunWith(AndroidJUnit4::class)
class SpongeWeatherDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val app = instrumentation.targetContext.applicationContext as SearchlightApp
    private val repo get() = app.weather
    private val pkg = app.packageName
    private val prefix = InstrumentationRegistry.getArguments().getString("shotPrefix") ?: "device"
    private val dir = "/sdcard/Download/searchlight-shots"

    private var savedFolded = emptyList<GridSpec>()
    private var savedUnfolded = emptyList<GridSpec>()
    private var savedTypes = emptyMap<Int, String>()
    private var savedWeather: WeatherData? = null

    private fun shell(cmd: String): String =
        automation.executeShellCommand(cmd).use { String(java.io.FileInputStream(it.fileDescriptor).readBytes()) }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun <T> on(home: ActivityScenario<MainActivity>, read: (MainActivity) -> T): T {
        var v: T? = null
        home.onActivity { v = read(it) }
        @Suppress("UNCHECKED_CAST") return v as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return
            Thread.sleep(200)
        }
        throw AssertionError("timed out: $what")
    }

    private fun shot(name: String) {
        instrumentation.waitForIdleSync()
        Thread.sleep(800)
        shell("screencap -p $dir/${prefix}_font1.0_$name.png")
    }

    @Before fun setUp() {
        shell("mkdir -p $dir")
        shell("cmd role add-role-holder --user 0 android.app.role.HOME $pkg")
        repo.holdForTest = true
        main {
            savedFolded = app.prefs.widgetGrid
            savedUnfolded = app.prefs.widgetGridUnfolded
            savedTypes = app.prefs.builtInTypes
            savedWeather = app.prefs.lastWeather
            app.prefs.widgetGrid = emptyList()
            app.prefs.widgetGridUnfolded = emptyList()
            app.prefs.focusMode = false
            repo.showForTest(reading(2), offline = false)
        }
    }

    @After fun restore() {
        runCatching { main { WeatherActivity.current?.finish() } }
        main {
            app.prefs.widgetGrid = savedFolded
            app.prefs.widgetGridUnfolded = savedUnfolded
            app.prefs.builtInTypes = savedTypes
            repo.showForTest(savedWeather, offline = false)
        }
        repo.holdForTest = false
        shell("input keyevent KEYCODE_HOME")
    }

    // ---- helpers ----

    /**
     * Tacoma, 52°F (or [tempC]), with [code] and [rainMm] falling now (a 10% chance this hour). No
     * daily forecast: day and night come from the sun's height there.
     */
    private fun reading(code: Int, rainMm: Double = 0.0, tempC: Double = 11.1, at: Long = System.currentTimeMillis()): WeatherData {
        val hour = at - at % 3_600_000
        val hours = (0..2).map { HourPoint(hour + it * 3_600_000L, tempC, code, false, cloudPct = 95, precipMm = rainMm, precipProb = 10) }
        val detail = WeatherDetail(-28800, tempC, 90, 6.0, 1015.0, 16000.0, 4.0, 180.0, 0.0, hours, emptyList(), null, cloudPct = 95, precipMm = rainMm)
        return WeatherData("Tacoma", 47.25, -122.44, tempC, code, true, 13.0, 4.0, at, detail)
    }

    /** Before sunrise in Tacoma today, whatever the season (3 am PST, 4 am PDT). */
    private val beforeSunrise get() = LocalDate.now(ZoneOffset.UTC).atTime(11, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun utc(hour: Int) = LocalDate.now(ZoneOffset.UTC).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    /** Noon in Tacoma (sun up all year). */
    private val noon get() = utc(20)
    /** Midnight in Tacoma. */
    private val midnight get() = utc(8)

    private fun home(block: (ActivityScenario<MainActivity>) -> Unit) {
        val s = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(1500)
            block(s)
        } finally {
            runCatching { s.close() }
        }
    }

    private fun add(h: ActivityScenario<MainActivity>): SpongeWeatherWidgetView {
        h.onActivity {
            it.widgetController.onActivityResult(WidgetController.REQUEST_PICK, Activity.RESULT_OK,
                Intent().putExtra(WidgetPickerActivity.EXTRA_BUILTIN, BuiltInWidget.SPONGE_WEATHER.key))
        }
        waitFor("Sponge Weather on the grid") { on(h) { it.widgetController.spongeViews().any { v -> v.isAttachedToWindow && v.width > 0 && v.art.width > 0 } } }
        return on(h) { it.widgetController.spongeViews().single() }
    }

    private fun layout(h: ActivityScenario<MainActivity>): List<GridSpec> = on(h) {
        if (it.findViewById<WidgetGridView>(R.id.widgetGrid).unfolded) app.prefs.widgetGridUnfolded else app.prefs.widgetGrid
    }

    private fun show(h: ActivityScenario<MainActivity>, v: SpongeWeatherWidgetView, code: Int, at: Long, rainMm: Double = 0.0, tempC: Double = 11.1) {
        main {
            v.clock = { at }
            repo.showForTest(reading(code, rainMm, tempC, at), offline = false)
            v.render()
        }
        instrumentation.waitForIdleSync()
        Thread.sleep(300)
    }

    private fun box(v: View): Rect {
        val a = IntArray(2)
        main { v.getLocationOnScreen(a) }
        return Rect(a[0], a[1], a[0] + v.width, a[1] + v.height)
    }

    /** Only the picture: no background, no text; the picture big, centered and inside the 2 × 2. */
    private fun assertFloating(h: ActivityScenario<MainActivity>, v: SpongeWeatherWidgetView) {
        val (bg, children) = on(h) { v.background to (0 until v.childCount).map(v::getChildAt) }
        assertNull("no background behind the picture", bg)
        assertEquals("nothing but the picture", listOf<View>(v.art), children)
        assertNull("the picture has no background", on(h) { v.art.background })
        val cell = box(v)
        // Where the picture is actually drawn (FIT_CENTER), on screen.
        val drawn = on(h) {
            val d = v.art.drawable
            val r = android.graphics.RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
            v.art.imageMatrix.mapRect(r)
            val a = IntArray(2).also(v.art::getLocationOnScreen)
            Rect((a[0] + r.left).toInt(), (a[1] + r.top).toInt(), (a[0] + r.right).toInt(), (a[1] + r.bottom).toInt())
        }
        assertTrue("the picture $drawn inside the widget $cell", Rect(cell).apply { inset(-1, -1) }.contains(drawn))
        assertTrue("the picture is centered: $drawn in $cell",
            kotlin.math.abs(drawn.centerX() - cell.centerX()) <= 2 && kotlin.math.abs(drawn.centerY() - cell.centerY()) <= 2)
        assertTrue("the picture is big: $drawn in $cell", drawn.width() >= minOf(cell.width(), cell.height()) * 0.85)
    }

    // ---- tests ----

    @Test fun offeredBesideTheOtherWeatherWidgetsAndPlacedAsAFixedTwoByTwo() {
        val picker = ActivityScenario.launchActivityForResult(WidgetPickerActivity::class.java)
        var row: View? = null
        var others = emptySet<String>()
        waitFor("Sponge Weather in the picker") {
            picker.onActivity { a ->
                fun find(x: View): RecyclerView? = x as? RecyclerView ?: (x as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
                fun texts(x: View): List<String> = if (x is TextView) listOf(x.text.toString()) else (x as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { texts(g.getChildAt(it)) } }.orEmpty()
                val list = find(a.window.decorView)
                val rows = list?.let { l -> (0 until l.childCount).map(l::getChildAt) }.orEmpty()
                others = others + rows.flatMap { texts(it) }
                row = rows.firstOrNull { r -> a.getString(R.string.widget_sponge_weather) in texts(r) }
                if (row == null) list?.let { it.scrollBy(0, it.height / 3) }
            }
            row != null
        }
        assertTrue("the Weather widget is still offered", app.getString(R.string.widget_weather) in others)
        shot("180-sponge-picker")
        picker.onActivity { row!!.performClick() }
        val result = picker.result
        assertEquals(Activity.RESULT_OK, result.resultCode)
        assertEquals(BuiltInWidget.SPONGE_WEATHER.key, result.resultData.getStringExtra(WidgetPickerActivity.EXTRA_BUILTIN))

        home { h ->
            add(h)
            val spec = layout(h).single()
            assertTrue("built-in id: $spec", BuiltInWidget.isBuiltIn(spec.id))
            assertEquals("2 × 2", 2 to 2, spec.colSpan to spec.rowSpan)
            assertEquals("no resize handles", false to false, on(h) { it.widgetController.resizable(spec.id) })
        }
    }

    @Test fun onlyASpongeForEveryConditionDayAndNightFloatingOnTheWallpaper() = home { h ->
        val v = add(h)
        show(h, v, 2, noon)
        assertEquals("partly_day", v.artName)
        assertFloating(h, v)
        val said = on(h) { v.contentDescription.toString() }
        assertTrue("a screen reader still hears the place and temperature: $said", "Tacoma" in said && "52°F" in said)
        shot("181-sponge-partly-day")

        show(h, v, 2, midnight)
        assertEquals("the moon and a violet cloud at night", "partly_night", v.artName)
        assertFloating(h, v)
        shot("182-sponge-partly-night")

        // Right now in Tacoma: cloudy, 46°F, no rain, before sunrise: the moon with the violet
        // cloud, no drops. Not even with a drizzle or rain code while nothing is falling.
        for (code in listOf(3, 51, 61)) {
            show(h, v, code, beforeSunrise, rainMm = 0.0, tempC = 7.8)
            assertEquals("code $code, 46°F, nothing falling, before sunrise", "cloudy_night", v.artName)
        }
        assertFloating(h, v)
        shot("183-sponge-cloudy-before-sunrise")

        // Rain only when rain is reported: the white cloud with drops, day or night.
        show(h, v, 63, midnight, rainMm = 1.2)
        assertEquals("rain", v.artName)
        shot("184-sponge-rain-night")

        val expected = listOf(
            Triple(0, true, "clear_day"), Triple(0, false, "clear_night"),
            Triple(3, true, "cloudy_day"), Triple(3, false, "cloudy_night"),
            Triple(61, true, "cloudy_day"), Triple(61, false, "cloudy_night"),
            Triple(95, true, "thunder"), Triple(95, false, "thunder"),
            Triple(45, true, "fog"), Triple(45, false, "fog"),
        )
        for ((code, day, name) in expected) {
            show(h, v, code, if (day) noon else midnight)
            assertEquals("code $code, day=$day, nothing falling", name, v.artName)
            assertNotNull("a picture shows for $name", on(h) { v.art.drawable })
        }
        for (day in listOf(true, false)) {
            show(h, v, 61, if (day) noon else midnight, rainMm = 0.8)
            assertEquals("rain falling, day=$day", "rain", v.artName)
            show(h, v, 73, if (day) noon else midnight, rainMm = 0.5, tempC = -1.0)
            assertEquals("snow falling, day=$day", "snow", v.artName)
        }
        show(h, v, 0, midnight)
        assertFloating(h, v)
        shot("185-sponge-clear-night")
    }

    @Test fun aTapOpensTheWeatherScreen() = home { h ->
        val v = add(h)
        show(h, v, 2, noon)
        val monitor = instrumentation.addMonitor(WeatherActivity::class.java.name, null, false)
        try {
            main { v.performClick() }
            val opened = monitor.waitForActivityWithTimeout(10_000)
            assertNotNull("the weather screen opened", opened)
            main { opened!!.finish() }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }
}
