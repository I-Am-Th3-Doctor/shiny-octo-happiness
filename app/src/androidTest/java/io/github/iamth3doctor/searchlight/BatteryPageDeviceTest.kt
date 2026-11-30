package io.github.iamth3doctor.searchlight

import android.content.Intent
import android.os.BatteryManager
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager2.widget.ViewPager2
import io.github.iamth3doctor.searchlight.battery.BatteryActivity
import io.github.iamth3doctor.searchlight.battery.BatteryLog
import io.github.iamth3doctor.searchlight.battery.BatteryReading
import io.github.iamth3doctor.searchlight.battery.BatteryUsage
import io.github.iamth3doctor.searchlight.battery.LevelPoint
import io.github.iamth3doctor.searchlight.battery.ScreenEvent
import io.github.iamth3doctor.searchlight.cards.BatteryCard
import io.github.iamth3doctor.searchlight.cards.CardType
import io.github.iamth3doctor.searchlight.weatherapp.Moonlight
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Battery page: opened from the Battery & Signals tile (which stays as it was) and closed by
 * Back; its hero, headline trio and watts while fast charging; the 24-hour graph from the recorded
 * history, a tap on it giving the charge and time there; every card's explainer; Battery Saver
 * switched from the page; the night theme; without usage access, the whole phone instead of the
 * apps. Folded and unfolded (the screenshot run's two passes), and laid out again on a fold change.
 */
@RunWith(AndroidJUnit4::class)
class BatteryPageDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as SearchlightApp
    private val pkg = app.packageName
    private val prefix = InstrumentationRegistry.getArguments().getString("shotPrefix") ?: "device"
    private val dir = "/sdcard/Download/searchlight-shots"
    private var savedPoints = emptyList<LevelPoint>()
    private var savedScreen = emptyList<ScreenEvent>()
    private var savedDisabled: Set<CardType> = emptySet()
    private val now = System.currentTimeMillis()

    private fun shell(cmd: String): String =
        instrumentation.uiAutomation.executeShellCommand(cmd).use { String(java.io.FileInputStream(it.fileDescriptor).readBytes()) }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun <T> onMain(read: () -> T): T {
        var v: T? = null
        main { v = read() }
        @Suppress("UNCHECKED_CAST") return v as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return
            Thread.sleep(150)
        }
        throw AssertionError("timed out: $what")
    }

    private fun shot(name: String) {
        Thread.sleep(1200)
        shell("screencap -p $dir/${prefix}_font1.0_$name.png")
    }

    /** Fast charging on a wired charger: 62%, 14.8 A at 4.4 V (65 W), full in 35 minutes. */
    private val fastCharging = BatteryReading(
        level = 62, status = BatteryManager.BATTERY_STATUS_CHARGING, plugged = BatteryManager.BATTERY_PLUGGED_AC,
        health = BatteryManager.BATTERY_HEALTH_GOOD, tempTenthsC = 367, milliVolts = 4_400, microAmps = 14_800_000,
        technology = "Li-ion", chargeCounterUah = 2_852_000, designMah = 5000.0, cycleCount = 212, chargingPolicy = 1,
        untilFullMs = 35 * 60_000L, untilEmptyMs = null, saverOn = false,
    )

    /** A day and a half recorded: down through the day, a charge in the evening, down overnight. */
    private fun seed(hours: Int = 30) {
        val pts = ArrayList<LevelPoint>()
        val start = now - hours * BatteryLog.HOUR
        var level = 100
        var charging = false
        var t = start
        while (t <= now - 10 * BatteryLog.MINUTE) {
            val hourAgo = (now - t) / BatteryLog.HOUR
            charging = hourAgo in 8..9
            level = if (charging) (level + 12).coerceAtMost(100) else (level - 2).coerceAtLeast(5)
            pts += LevelPoint(t, level, charging)
            t += 30 * BatteryLog.MINUTE
        }
        val screen = (0 until hours).flatMap { h -> listOf(ScreenEvent(start + h * BatteryLog.HOUR, true), ScreenEvent(start + h * BatteryLog.HOUR + 20 * BatteryLog.MINUTE, false)) }
        main { app.battery.replace(pts, screen) }
    }

    @Before fun setUp() {
        shell("mkdir -p $dir")
        shell("cmd role add-role-holder --user 0 android.app.role.HOME $pkg")
        main {
            savedPoints = app.battery.points
            savedScreen = app.battery.screen
            savedDisabled = app.prefs.disabledCards
            app.prefs.disabledCards = savedDisabled - CardType.BATTERY
        }
        BatteryReading.override = fastCharging
        BatteryUsage.accessOverride = null
        seed()
    }

    @After fun tearDown() {
        BatteryReading.override = null
        BatteryUsage.accessOverride = null
        onMain { BatteryActivity.current }?.let { a -> main { a.finish() } }
        main {
            app.battery.replace(savedPoints, savedScreen)
            app.prefs.disabledCards = savedDisabled
        }
        runCatching {
            shell("settings put global low_power 0")
            shell("dumpsys battery reset")
            shell("pm revoke $pkg android.permission.WRITE_SECURE_SETTINGS")
        }
    }

    /** Opens the page on its own (the tile's way in is tested on its own). */
    private fun open(night: Boolean = false): BatteryActivity {
        app.startActivity(Intent(app, BatteryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("the Battery page") { onMain { BatteryActivity.current?.let { it.hasWindowFocus() && it.reading != null } ?: false } }
        val a = onMain { BatteryActivity.current!! }
        main { a.nightOverride = night; a.setNight(night, animate = false) }
        return a
    }

    private fun shownTexts(v: View): List<String> =
        if (!v.isShown) emptyList()
        else (if (v is TextView) listOf(v.text.toString()) else emptyList()) +
            ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { shownTexts(g.getChildAt(it)) } } ?: emptyList())

    @Test fun theTileOpensThePageAndBackReturnsHome() {
        ActivityScenario.launch(MainActivity::class.java).use { home ->
            Thread.sleep(2000)
            // The tile, on screen (folded: its page of the tiles).
            var tilePercent = ""
            home.onActivity { a ->
                val idx = a.homeCards.indexOfFirst { it is BatteryCard }
                assertTrue("the Battery & Signals tile is on", idx >= 0)
                a.findViewById<ViewPager2?>(R.id.cards)?.takeIf { it.isShown }?.setCurrentItem(idx, false)
            }
            Thread.sleep(800)
            fun tile(v: View): View? {
                if (v.id == R.id.card && v.isShown && (v as? ViewGroup)?.findViewById<View>(R.id.batteryPercent) != null) return v
                if (v is ViewGroup) for (i in 0 until v.childCount) tile(v.getChildAt(i))?.let { return it }
                return null
            }
            home.onActivity { a ->
                val t = tile(a.window.decorView)
                assertNotNull("the tile shows", t)
                // Unchanged: its percentage (and folded, its status and signals line).
                tilePercent = t!!.findViewById<TextView>(R.id.batteryPercent).text.toString()
            }
            assertTrue("tile: $tilePercent", Regex("""\d{1,3}%""").matches(tilePercent))
            shot("160-battery-tile")
            home.onActivity { a -> tile(a.window.decorView)!!.performClick() }
            waitFor("the tile opens the Battery page") { onMain { BatteryActivity.current?.hasWindowFocus() == true } }
            val page = onMain { BatteryActivity.current!! }
            main { page.nightOverride = false; page.setNight(false, animate = false) }
            // Back: home again.
            shell("input keyevent KEYCODE_BACK")
            waitFor("back returns home") { onMain { page.isFinishing || page.isDestroyed } }
            waitFor("home in front") { home.state == androidx.lifecycle.Lifecycle.State.RESUMED }
        }
    }

    @Test fun heroTrioAndWattsWhileFastCharging() {
        val a = open()
        main { a.refresh() }
        assertEquals("62%", onMain { a.trioLevel.text.toString() })
        assertEquals("Charging\nwired · 65W", onMain { a.trioState.text.toString() })
        // Nothing in the trio is cut off: every line it needs is shown.
        for (v in listOf(a.trioLevel, a.trioState, a.trioTime)) {
            assertTrue("all of \"${onMain { v.text }}\" shows", onMain { v.layout != null && v.layout.getLineEnd(v.lineCount - 1) == v.text.length })
        }
        assertTrue(onMain { a.trioTime.text.toString() }.startsWith("Full by "))
        assertEquals(62, onMain { a.hero.level })
        assertTrue("the hero's charging", onMain { a.hero.charging })
        val line = onMain { a.heroLine.text.toString() }
        assertTrue("line: $line", line.startsWith("Charging · 65W · Full by "))
        // The charge pours in, and keeps moving (with the system's animations on, as on a phone;
        // the emulator runs with them off, and the hero then holds still).
        val was = shell("settings get global animator_duration_scale").trim()
        shell("settings put global animator_duration_scale 1")
        try {
            waitFor("animations on") { android.animation.ValueAnimator.areAnimatorsEnabled() }
            main { a.refresh() }
            val f0 = onMain { a.hero.frames }
            waitFor("the hero is alive") { onMain { a.hero.frames } > f0 + 5 }
        } finally {
            shell("settings put global animator_duration_scale ${if (was == "null" || was.isEmpty()) "0" else was}")
        }
        // The cards: temperature in °F, health from real numbers, the current, the cycle count.
        assertEquals("98°F", onMain { a.cards.getValue("temp").value.text.toString() })
        assertEquals("Health: 92% of 5,000 mAh", "92%", onMain { a.cards.getValue("health").value.text.toString() })
        assertEquals("+14,800 mA", onMain { a.cards.getValue("power").value.text.toString() })
        assertEquals("212", onMain { a.cards.getValue("cycles").value.text.toString() })
        shot("161-battery-page")

        // On battery: the system's estimate of how long the charge lasts.
        BatteryReading.override = fastCharging.copy(level = 15, status = BatteryManager.BATTERY_STATUS_DISCHARGING, plugged = 0,
            microAmps = -650_000, untilFullMs = null, untilEmptyMs = 3 * BatteryLog.HOUR, cycleCount = null, designMah = null)
        main { a.refresh() }
        assertEquals("On battery", onMain { a.trioState.text.toString() })
        assertTrue(onMain { a.trioTime.text.toString() }.startsWith("Until "))
        // Amber under 20%; health is the system's word when there's no design capacity.
        assertEquals(io.github.iamth3doctor.searchlight.battery.BatteryMath.AMBER, onMain { a.trioLevel.currentTextColor })
        assertEquals("Good", onMain { a.cards.getValue("health").value.text.toString() })
        assertEquals("−650 mA", onMain { a.cards.getValue("power").value.text.toString() })
        // No cycle count reported: no card for it at all (once laid out again).
        main { a.build(); a.refresh() }
        assertFalse("no cycle card", onMain { a.cards.containsKey("cycles") })
        shot("162-battery-low")
    }

    @Test fun theGraphDrawsTheRecordAndATapGivesTheChargeAndTime() {
        val a = open()
        val pts = onMain { a.graph.points }
        assertTrue("a day of readings: ${pts.size}", pts.size >= 47)
        assertTrue("charging marked", pts.any { it.charging })
        // A full day recorded: no "Recording since".
        assertEquals(View.GONE, onMain { a.recordingNote.visibility })
        // Tap a point: its charge and time.
        val p = pts[pts.size / 2]
        main {
            a.scroll.scrollTo(0, a.graph.top)
            a.graph.touchAt(a.graph.xOf(p.time))
        }
        assertEquals(p, onMain { a.graph.picked })
        val label = onMain { a.graph.pickLabel(p) }
        assertTrue("label: $label", label.startsWith("${p.level}% · "))
        shot("163-battery-graph-tap")

        // Under a day recorded: what there is, and since when.
        seed(hours = 5)
        waitFor("the graph follows the record") { onMain { a.graph.points.size } in 8..11 }
        assertEquals(View.VISIBLE, onMain { a.recordingNote.visibility })
        assertTrue(onMain { a.recordingNote.text.toString() }.startsWith("Recording since "))
    }

    @Test fun everyCardOpensItsExplainer() {
        val a = open()
        val keys = onMain { a.cards.keys.toList() }
        assertTrue("the cards: $keys", keys.containsAll(listOf("temp", "health", "screen", "power", "cycles", "apps")))
        for (k in keys) {
            main { a.cards.getValue(k).performClick() }
            waitFor("$k opens") { onMain { a.cards.getValue(k).expander.open } == 1f }
            assertTrue("$k explains itself", onMain { a.cards.getValue(k).note.text.length } > 40)
            if (k == "temp") shot("164-battery-explainer")
            // One open at a time.
            assertEquals(k, onMain { a.expanded })
            Thread.sleep(400)
            assertEquals(listOf(k), onMain { a.cards.filterValues { it.isOpen }.keys.toList() })
        }
        // A fold change lays it out again, the open card still open.
        val open = onMain { a.expanded }!!
        main { a.onConfigurationChanged(a.resources.configuration) }
        assertTrue("still open", onMain { a.cards.getValue(open).isOpen })
        // Folded two cards to a row, unfolded three.
        val wide = onMain { a.wide() }
        assertEquals(wide, app.resources.configuration.screenWidthDp >= BatteryActivity.WIDE_DP)
        val first = onMain { (a.cards.getValue("temp").parent as ViewGroup).childCount }
        assertEquals(if (wide) 3 else 2, first)
    }

    @Test fun batterySaverSwitchesFromThePage() {
        BatteryReading.override = null
        shell("dumpsys battery unplug")
        shell("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
        shell("settings put global low_power 0")
        val a = open()
        assertTrue("allowed to switch it", onMain { a.canSwitchSaver() })
        val pm = app.getSystemService(PowerManager::class.java)
        main { a.saverSwitch.performClick() }
        waitFor("Battery Saver on") { pm.isPowerSaveMode }
        waitFor("the switch shows it") { onMain { a.saverSwitch.isChecked } }
        waitFor("the action says so") { onMain { a.saverAction.text.toString() } == app.getString(R.string.battery_action_saver_off) }
        main { a.saverAction.performClick() }
        waitFor("Battery Saver off") { !pm.isPowerSaveMode }
        waitFor("the switch shows it") { onMain { !a.saverSwitch.isChecked } }
    }

    @Test fun nightThemeInMoonlight() {
        val a = open(night = true)
        assertEquals(1f, onMain { a.nightSky.level })
        assertEquals(Moonlight.INK, onMain { a.trioLevel.currentTextColor })
        assertEquals(Moonlight.INK, onMain { a.cards.getValue("temp").value.currentTextColor })
        assertTrue(onMain { a.graph.night })
        shot("165-battery-night")
        // Back to day, faded.
        main { a.nightOverride = false; a.setNight(false, animate = true) }
        waitFor("day again") { onMain { a.nightSky.level == 0f && !a.night } }
        assertTrue("day print", onMain { a.trioLevel.currentTextColor } != Moonlight.INK)
    }

    @Test fun withoutUsageAccessTheWholePhoneShows() {
        BatteryUsage.accessOverride = false
        val a = open()
        val apps = onMain { a.cards.getValue("apps") }
        assertEquals(app.getString(R.string.battery_apps_system_value), onMain { apps.value.text.toString() })
        assertEquals(app.getString(R.string.battery_apps_needs_access), onMain { apps.sub.text.toString() })
        val rows = onMain { (0 until apps.list!!.childCount).map { apps.list!!.getChildAt(it) }.filter { it.tag == "battery_app_row" } }
        assertEquals(2, rows.size)
        val names = onMain { rows.map { (((it as ViewGroup).getChildAt(0)) as TextView).text.toString() } }
        assertEquals(listOf("Screen on", "Screen off"), names)
        main { a.scroll.scrollTo(0, apps.top) }
        shot("166-battery-no-usage-access")
        // With access: named apps only, never a blank or "unknown" row.
        BatteryUsage.accessOverride = null
        shell("appops set $pkg GET_USAGE_STATS allow")
        main { a.refresh() }
        val texts = onMain { shownTexts(apps.list!!) }
        assertTrue("rows: $texts", texts.none { it.isBlank() || it.contains("unknown", ignoreCase = true) })
        shell("appops set $pkg GET_USAGE_STATS default")
    }
}
