package com.broadsheet.launcher.ui.detail

import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.battery.AppDrain
import com.broadsheet.launcher.data.battery.BatteryLog
import com.broadsheet.launcher.data.battery.BatteryMath
import com.broadsheet.launcher.data.battery.BatteryReading
import com.broadsheet.launcher.data.battery.BatteryUsage
import com.broadsheet.launcher.data.battery.LevelPoint
import com.broadsheet.launcher.data.battery.ScreenEvent
import com.broadsheet.launcher.data.battery.Span
import com.broadsheet.launcher.ui.FitText
import com.broadsheet.launcher.ui.Fonts
import com.broadsheet.launcher.ui.LocalPalette
import com.broadsheet.launcher.ui.NBSP
import com.broadsheet.launcher.ui.SectionHeader
import com.broadsheet.launcher.ui.SettingRow
import com.broadsheet.launcher.ui.ToggleRow
import com.broadsheet.launcher.ui.inkText
import com.broadsheet.launcher.ui.labelText
import com.broadsheet.launcher.ui.rule
import com.broadsheet.launcher.ui.tap
import com.broadsheet.launcher.ui.tightStyle
import com.broadsheet.launcher.ui.tiles.LocalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.ZoneId
import kotlin.math.roundToInt

/** What the page shows, worked out off the main thread. */
data class BatteryView(
    val reading: BatteryReading?,
    val points: List<LevelPoint>,
    val screenOnMs: Long?,
    val screenSince: Long?,
    val sinceFullCharge: Boolean,
    val hasUsageAccess: Boolean,
    val topApps: List<AppDrain>,
    val screenOnDrain: Double,
    val screenOffDrain: Double,
    val now: Long,
)

/** Tests: the clock the page reads. */
@Volatile var batteryClock: () -> Long = System::currentTimeMillis

/** Tap the battery tile: charge, the last 24 hours, the battery's numbers, actions. */
@Composable
fun BatteryPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose { } }
    val view by produceState<BatteryView?>(null, resumes) {
        while (true) {
            value = withContext(Dispatchers.Default) { computeBattery(ctx) }
            delay(5_000)
        }
    }
    DetailPage("Battery", onBack) {
        val v = view ?: return@DetailPage
        BatteryContent(v)
    }
}

fun computeBattery(ctx: android.content.Context): BatteryView {
    val now = batteryClock()
    val history = ctx.app.battery
    val points = history.points
    val access = BatteryUsage.hasAccess(ctx)
    val full = BatteryLog.lastFullCharge(points)
    val since = full ?: BatteryLog.recordingSince(points)
    val events: List<ScreenEvent> = since?.let { BatteryUsage.screenEvents(ctx, it, now) } ?: history.screen
    val screenOn = since?.let { BatteryLog.total(BatteryLog.screenOnSpans(events, it, now)) }
    val dayFrom = now - BatteryLog.DAY
    val top = if (access) {
        val spans = BatteryLog.foregroundSpans(BatteryUsage.moves(ctx, dayFrom, now), dayFrom, now)
            .filterKeys { it != ctx.packageName }
        BatteryLog.topDrain(points, spans, 5)
    } else emptyList()
    val onSpans = BatteryLog.screenOnSpans(events.ifEmpty { history.screen }, dayFrom, now)
    val offSpans = BatteryLog.complement(onSpans, Span(dayFrom, now))
    return BatteryView(
        reading = BatteryReading.read(ctx), points = points, screenOnMs = screenOn, screenSince = since,
        sinceFullCharge = full != null, hasUsageAccess = access, topApps = top,
        screenOnDrain = BatteryLog.drainDuring(points, onSpans), screenOffDrain = BatteryLog.drainDuring(points, offSpans), now = now,
    )
}

@Composable
fun BatteryContent(v: BatteryView) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val s = LocalSettings.current
    val r = v.reading
    val zone = ZoneId.systemDefault()
    fun start(i: Intent) = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }

    // 1. Fill hero ---------------------------------------------------------------------------
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        FitText("${r?.level ?: "—"}%", tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.weight(1f).height(120.dp), maxSize = 140.sp)
    }
    Box(Modifier.fillMaxWidth().height(26.dp).border(2.dp, p.ink).padding(4.dp).semantics { contentDescription = "Charge ${r?.level ?: 0}%" }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(((r?.level ?: 0) / 100f).coerceIn(0f, 1f)).background(if (r?.charging == true) p.accent else p.ink))
    }
    Spacer(Modifier.height(10.dp))
    if (r != null) {
        val state = when {
            r.full -> "FULL"
            r.held -> "NOT CHARGING · HELD AT ${r.level}%"
            r.charging -> "CHARGING"
            else -> "NOT CHARGING"
        }
        BasicText(state, style = labelText(16, if (r.charging) p.accent else p.ink))
        if (r.onCharger) {
            val type = when (r.plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> "Wall charger"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless charger"
                BatteryManager.BATTERY_PLUGGED_DOCK -> "Dock"
                else -> "Charger"
            }
            BasicText(type + (r.watts?.let { "$NBSP·$NBSP" + BatteryMath.wattsText(it) } ?: ""), style = inkText(18))
        }
        val estimate = when {
            r.charging && r.untilFullMs != null -> "Full in ${BatteryMath.duration(r.untilFullMs)}"
            r.charging -> null
            r.full -> null
            r.untilEmptyMs != null -> "About ${BatteryMath.duration(r.untilEmptyMs)} left"
            else -> BatteryLog.estimateEmptyMs(v.points, v.now)?.let { "About ${BatteryMath.duration(it)} left, at the last few hours' rate" }
        }
        estimate?.let { BasicText(it, style = inkText(18, FontWeight.SemiBold), modifier = Modifier.padding(top = 2.dp)) }
    }

    // 2. 24-hour graph -----------------------------------------------------------------------
    SectionHeader("Last 24 hours")
    val slots = 96
    val from = v.now - BatteryLog.DAY
    val window = BatteryLog.window(v.points, v.now)
    val levels = (0 until slots).map { i -> BatteryLog.levelAt(window, from + ((i + 0.5) * (BatteryLog.DAY / slots)).toLong())?.let { (it / 100).toFloat() } }
    val charging = (0 until slots).filter { i ->
        val t = from + ((i + 0.5) * (BatteryLog.DAY / slots)).toLong()
        BatteryLog.levelAt(window, t) != null && BatteryLog.chargingAt(window, t)
    }.toSet()
    PaperGraph(
        bars = emptyList(), line = levels, accentSlots = charging,
        labels = listOf(0 to "24${NBSP}h ago", 48 to "12${NBSP}h ago", 95 to "Now"),
        modifier = Modifier.padding(top = 6.dp).semantics { contentDescription = "Battery graph" },
    )
    val since = BatteryLog.recordingSince(v.points)
    BasicText(
        "Line: charge (0–100%). Red: on the charger." +
            if (since != null && since > from) " Recording began at ${clockLabel(since, s.use24h, zone)}; the graph fills in over the day." else "",
        style = inkText(13, color = p.inkSoft), modifier = Modifier.padding(top = 4.dp),
    )

    // 3. Metric cards ------------------------------------------------------------------------
    SectionHeader("The battery")
    val none = "Not reported"
    val tempText = r?.tempTenthsC?.let { if (s.fahrenheit) "${BatteryMath.fahrenheit(it)}°F" else "${(it / 10.0).roundToInt()}°C" } ?: none
    val tempF = r?.tempTenthsC?.let { BatteryMath.fahrenheit(it) }
    MetricRow("Temperature", tempText, when {
        tempF == null -> "This phone doesn't report it."
        tempF >= 113 -> "Hot: charging slows down to protect the battery."
        tempF >= 98 -> "Warm, as it gets when charging or working hard."
        tempF < 41 -> "Cold: the charge may drop faster than usual."
        else -> "Normal. Batteries are happiest between about 60 and 95°F."
    })
    val healthPct = r?.healthPercent
    MetricRow("Health", healthPct?.let { "$it%" } ?: r?.let { healthWord(it.health) } ?: none,
        (if (healthPct != null) "How much charge it holds now, compared with new." else "Android's own rating of the battery's condition.") +
            (r?.cycleCount?.let { " $it charge cycles so far." } ?: ""))
    MetricRow("Screen on", v.screenOnMs?.let { BatteryMath.duration(it) } ?: none,
        when {
            v.screenSince == null -> "Recorded from when Broadsheet starts keeping the battery's history."
            v.sinceFullCharge -> "Since the last full charge (${clockLabel(v.screenSince, s.use24h, zone)})."
            else -> "No full charge recorded yet: since ${clockLabel(v.screenSince, s.use24h, zone)}."
        })
    // Top 5 draining apps, or the phone as a whole without usage access.
    Column(Modifier.fillMaxWidth().rule(p.ink.copy(alpha = 0.25f)).padding(vertical = 10.dp)) {
        BasicText("TOP DRAINING APPS · LAST 24 HOURS", style = labelText(12, p.inkSoft))
        if (v.hasUsageAccess) {
            if (v.topApps.isEmpty()) BasicText("No app used for more than a minute yet.", style = inkText(15))
            v.topApps.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(BatteryUsage.label(ctx, a.packageName).ifBlank { a.packageName }, style = inkText(16), modifier = Modifier.weight(1f), maxLines = 1)
                    BasicText(BatteryMath.drainText(a.drained) + "$NBSP·$NBSP" + BatteryMath.duration(a.onScreen),
                        style = labelText(13), maxLines = 1, softWrap = false)
                }
            }
            BasicText("Charge used while each app was on screen.", style = inkText(14, color = p.inkSoft), modifier = Modifier.padding(top = 4.dp))
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                BasicText("Screen on", style = inkText(16), modifier = Modifier.weight(1f))
                BasicText(BatteryMath.drainText(v.screenOnDrain), style = labelText(14))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                BasicText("Screen off", style = inkText(16), modifier = Modifier.weight(1f))
                BasicText(BatteryMath.drainText(v.screenOffDrain), style = labelText(14))
            }
            BasicText("Showing the phone as a whole: per-app figures need Usage access. Tap to allow.",
                style = inkText(14, color = p.inkSoft),
                modifier = Modifier.padding(top = 4.dp).tap { start(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
        }
    }
    MetricRow("Voltage", r?.milliVolts?.let { BatteryMath.voltsText(it) } ?: none, "Rises as the battery fills, falls as it empties.")
    MetricRow("Current", r?.microAmps?.let { BatteryMath.milliAmpsText(it) } ?: none,
        "Into the battery while charging (+), out of it in use (−).")

    // 4. Quick actions -----------------------------------------------------------------------
    SectionHeader("Actions")
    val canSwitchSaver = ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    ToggleRow(
        "Battery Saver", r?.saverOn == true,
        if (canSwitchSaver) "Stretches the charge by holding back background work."
        else "Opens Android's Battery Saver setting (Android only lets apps switch it directly with a permission granted over USB).",
    ) { on ->
        val switched = canSwitchSaver && runCatching { Settings.Global.putInt(ctx.contentResolver, BatteryReading.LOW_POWER, if (on) 1 else 0) }.isSuccess
        if (!switched) start(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) || start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
    }
    SettingRow("Battery protection", r?.let { protectionText(it) } ?: none, "Charge limits and adaptive charging, as this phone reports them.") {
        start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
    }
    SettingRow("Battery settings", "OPEN") {
        start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) || start(Intent(Settings.ACTION_SETTINGS))
    }
}

/** Android's charging policy (Android 14+), or what the charger state shows. */
fun protectionText(r: BatteryReading): String = when {
    r.chargingPolicy == 4 -> "Charge limit on"
    r.chargingPolicy == 2 || r.chargingPolicy == 3 -> "Adaptive charging"
    r.held -> "Holding the charge"
    r.chargingPolicy == 1 -> "Off"
    else -> "Not reported by this phone"
}

private fun healthWord(h: Int): String = when (h) {
    BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
    BatteryManager.BATTERY_HEALTH_DEAD -> "Worn out"
    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
    BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Fault"
    else -> "Not reported"
}
