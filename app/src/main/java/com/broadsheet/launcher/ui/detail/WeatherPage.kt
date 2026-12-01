package com.broadsheet.launcher.ui.detail

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.weather.ConditionArt
import com.broadsheet.launcher.data.weather.Daylight
import com.broadsheet.launcher.data.weather.DayPoint
import com.broadsheet.launcher.data.weather.Forecast
import com.broadsheet.launcher.data.weather.HourPoint
import com.broadsheet.launcher.data.weather.Moon
import com.broadsheet.launcher.data.weather.NwsAlerts
import com.broadsheet.launcher.data.weather.Precip
import com.broadsheet.launcher.data.weather.WeatherCodes
import com.broadsheet.launcher.data.weather.WeatherText
import com.broadsheet.launcher.ui.FitText
import com.broadsheet.launcher.ui.Fonts
import com.broadsheet.launcher.ui.InkButton
import com.broadsheet.launcher.ui.LocalPalette
import com.broadsheet.launcher.ui.NBSP
import com.broadsheet.launcher.ui.PaperDialog
import com.broadsheet.launcher.ui.SectionHeader
import com.broadsheet.launcher.ui.inkText
import com.broadsheet.launcher.ui.labelText
import com.broadsheet.launcher.ui.rule
import com.broadsheet.launcher.ui.tap
import com.broadsheet.launcher.ui.tightStyle
import com.broadsheet.launcher.ui.tiles.LocalSettings
import com.broadsheet.launcher.ui.tiles.rememberNow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private const val HOUR = 3_600_000L

/** Tap the weather tile: now, 48 hours, 7 days, rain, details, alerts. */
@Composable
fun WeatherPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val repo = ctx.app.weather
    val forecast by repo.forecast.collectAsState()
    val busy by repo.busy.collectAsState()
    val failed by repo.lastRefreshFailed.collectAsState()
    val scope = rememberCoroutineScope()
    DetailPage("Weather", onBack) {
        val f = forecast
        if (f == null) {
            Spacer(Modifier.height(24.dp))
            BasicText(if (busy) "Fetching the forecast…" else "No forecast yet.", style = inkText(20))
            Spacer(Modifier.height(12.dp))
            if (failed) BasicText("Couldn't refresh. Check the connection, or set a location in Settings › Weather location.", style = inkText(15, color = LocalPalette.current.inkSoft))
            Spacer(Modifier.height(12.dp))
            InkButton(if (busy) "Refreshing…" else "Refresh") { scope.launch { repo.refresh() } }
            return@DetailPage
        }
        WeatherContent(f, busy, failed) { scope.launch { repo.refresh() } }
    }
}

@Composable
fun WeatherContent(f: Forecast, busy: Boolean, failed: Boolean, onRefresh: () -> Unit) {
    val p = LocalPalette.current
    val s = LocalSettings.current
    val now by rememberNow(60_000L)
    val zone = zoneOf(f.utcOffsetSec)
    val fahr = s.fahrenheit
    val hourOf = { t: Long -> hourLabel(t, s.use24h, zone) }
    var openDay by remember { mutableStateOf<DayPoint?>(null) }

    // 1. Now --------------------------------------------------------------------------------
    val dayNow = Daylight.isDay(f, now)
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        FitText(WeatherText.temp(f.temperatureC, fahr) + if (fahr) "F" else "C",
            tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.weight(1f).height(120.dp), maxSize = 140.sp)
        ConditionGlyph(ConditionArt.of(f.code, dayNow, f.precipMm), 96.dp, p.ink)
    }
    BasicText(f.condition, style = inkText(26).copy(fontStyle = FontStyle.Italic))
    f.feelsLikeC?.let { BasicText("Feels like ${WeatherText.temp(it, fahr)}", style = inkText(17)) }
    BasicText(f.place.uppercase(), style = labelText(14), modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).rule(p.ink, top = true).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(if (busy) "UPDATING…" else "UPDATED${NBSP}" + clockLabel(f.fetchedAt, s.use24h, ZoneId.systemDefault()),
            style = labelText(12, p.inkSoft), maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
        RefreshButton(busy, onRefresh)
    }
    if (failed && !busy) {
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(20.dp).background(p.accent))
            Spacer(Modifier.width(8.dp))
            BasicText("Couldn't refresh — showing last data", style = inkText(15).copy(fontStyle = FontStyle.Italic))
        }
    }

    // 2. Hourly -----------------------------------------------------------------------------
    SectionHeader("Next 48 hours")
    val next48 = Precip.ahead(f, now, 48)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        next48.forEachIndexed { i, h -> HourCell(f, h, if (i == 0) "Now" else hourOf(h.time), fahr) }
    }

    // 3. 7 days -----------------------------------------------------------------------------
    SectionHeader("7 days")
    val todayStart = f.daily.lastOrNull { it.date <= now }?.date
    f.daily.filter { todayStart == null || it.date >= todayStart }.take(7).forEachIndexed { i, d ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).rule(p.ink.copy(alpha = 0.2f)).tap { openDay = d }.padding(vertical = 6.dp)
                .semantics { contentDescription = "Day ${dayName(d.date, zone, i)}" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(dayName(d.date, zone, i), style = labelText(16), modifier = Modifier.width(64.dp), maxLines = 1, softWrap = false)
            ConditionGlyph(ConditionArt.of(d.code, true, null), 28.dp, p.ink)
            Spacer(Modifier.width(10.dp))
            BasicText(WeatherCodes.describe(d.code), style = inkText(15), modifier = Modifier.weight(1f), maxLines = 1)
            BasicText(d.precipPct?.let { "$it%" } ?: "", style = labelText(13, p.inkSoft), modifier = Modifier.width(44.dp), maxLines = 1, softWrap = false)
            BasicText(WeatherText.temp(d.highC, fahr) + "$NBSP/$NBSP" + WeatherText.temp(d.lowC, fahr),
                style = tightStyle(Fonts.condensed, FontWeight.Bold, p.ink).copy(fontSize = 18.sp), maxLines = 1, softWrap = false)
        }
    }

    // 4. Precipitation ----------------------------------------------------------------------
    SectionHeader("Precipitation, next 24 hours")
    val next24 = Precip.ahead(f, now, 24)
    WeatherText.rainLine(f, now, hourOf)?.let {
        BasicText(it, style = inkText(18, FontWeight.SemiBold), modifier = Modifier.padding(vertical = 6.dp))
    }
    val maxMm = maxOf(2.5, next24.maxOfOrNull { it.precipMm ?: 0.0 } ?: 0.0)
    PaperGraph(
        bars = next24.map { h -> (h.precipMm ?: 0.0).takeIf { it > 0 }?.let { (it / maxMm).toFloat() } },
        line = next24.map { h -> h.precipProb?.let { it / 100f } },
        labels = next24.indices.filter { it % 6 == 0 }.map { it to (if (it == 0) "Now" else hourOf(next24[it].time)) },
        modifier = Modifier.padding(top = 6.dp).semantics { contentDescription = "Precipitation graph" },
    )
    val totalMm = next24.sumOf { it.precipMm ?: 0.0 }
    BasicText(
        "Line: chance of rain (0–100%). Bars: expected amount. " +
            if (totalMm > 0) "About ${amount(totalMm, fahr)} in the next 24 hours." else "None expected in the next 24 hours.",
        style = inkText(13, color = p.inkSoft), modifier = Modifier.padding(top = 4.dp),
    )

    // 5. Details ----------------------------------------------------------------------------
    SectionHeader("Details")
    f.humidity?.let { MetricRow("Humidity", "$it%", WeatherText.humidityExplainer(f.dewPointC, fahr)) }
    f.windMph?.let { MetricRow("Wind", WeatherText.wind(it, f.windFromDeg, fahr), WeatherText.windExplainer(it, f.windFromDeg)) }
    f.pressureHpa?.let { hpa ->
        val in3 = f.hourly.firstOrNull { it.time >= now + 3 * HOUR }?.pressureHpa
        MetricRow("Pressure", WeatherText.pressure(hpa, fahr), WeatherText.pressureExplainer(hpa, in3))
    }
    f.visibilityM?.let { MetricRow("Visibility", WeatherText.visibility(it, fahr), WeatherText.visibilityExplainer(it)) }
    f.uvIndex?.let { MetricRow("UV index", "${it.roundToInt()}", WeatherText.uvExplainer(it, dayNow)) }
    val today = f.daily.lastOrNull { it.date <= now } ?: f.daily.firstOrNull()
    if (today?.sunrise != null && today.sunset != null) {
        MetricRow("Sunrise · sunset", clockLabel(today.sunrise, s.use24h, zone) + "  ·  " + clockLabel(today.sunset, s.use24h, zone),
            "${WeatherText.duration(today.sunset - today.sunrise)} of daylight today.")
    }
    MetricRow("Moon", Moon.phase(now).label, WeatherText.moonExplainer(Moon.illumination(now), Moon.phase(now)))

    // 6. Alerts (only when there are some) --------------------------------------------------
    val alerts = NwsAlerts.active(f.alerts, now)
    if (alerts.isNotEmpty()) {
        SectionHeader("Alerts")
        alerts.forEach { a ->
            Column(Modifier.fillMaxWidth().rule(p.ink.copy(alpha = 0.25f)).padding(vertical = 10.dp)) {
                BasicText(a.event.uppercase(), style = labelText(15, p.accent))
                val from = a.effective?.let { "From ${dayClock(it, s.use24h)}" }
                val until = a.expires?.let { "until ${dayClock(it, s.use24h)}" }
                listOfNotNull(from, until).joinToString(" ").takeIf { it.isNotBlank() }?.let {
                    BasicText(it, style = labelText(12, p.inkSoft), modifier = Modifier.padding(vertical = 2.dp))
                }
                if (a.headline.isNotBlank()) BasicText(a.headline, style = inkText(16, FontWeight.SemiBold))
                if (a.description.isNotBlank()) BasicText(plain(a.description), style = inkText(15), modifier = Modifier.padding(top = 4.dp))
                if (a.instruction.isNotBlank()) BasicText(plain(a.instruction), style = inkText(15).copy(fontStyle = FontStyle.Italic), modifier = Modifier.padding(top = 4.dp))
                if (a.sender.isNotBlank()) BasicText(a.sender, style = labelText(11, p.inkSoft), modifier = Modifier.padding(top = 4.dp))
            }
        }
    }

    openDay?.let { d -> DayDetail(f, d, fahr, s.use24h, zone) { openDay = null } }
}

/** One hour in the strip: time, condition, temperature, rain chance. */
@Composable
private fun HourCell(f: Forecast, h: HourPoint, label: String, fahr: Boolean) {
    val p = LocalPalette.current
    Column(Modifier.width(60.dp).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(label, style = labelText(12, p.inkSoft), maxLines = 1, softWrap = false)
        Spacer(Modifier.height(4.dp))
        ConditionGlyph(ConditionArt.of(h.code, Daylight.isDay(f, h.time), h.precipMm), 28.dp, p.ink)
        Spacer(Modifier.height(4.dp))
        BasicText(WeatherText.temp(h.tempC, fahr), style = tightStyle(Fonts.condensed, FontWeight.Bold, p.ink).copy(fontSize = 18.sp), maxLines = 1, softWrap = false)
        BasicText(h.precipProb?.let { "$it%" } ?: "—", style = labelText(12, if (Precip.wet(h)) p.ink else p.inkSoft), maxLines = 1, softWrap = false)
    }
}

/** A day of the 7-day list, hour by hour. */
@Composable
private fun DayDetail(f: Forecast, d: DayPoint, fahr: Boolean, use24h: Boolean, zone: ZoneId, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val title = Instant.ofEpochMilli(d.date).atZone(zone).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()))
    PaperDialog(title, onDismiss) {
        BasicText("${WeatherCodes.describe(d.code)} · ${WeatherText.temp(d.highC, fahr)}$NBSP/$NBSP${WeatherText.temp(d.lowC, fahr)}" +
            (d.precipPct?.let { " · $it% chance" } ?: ""), style = inkText(16))
        Spacer(Modifier.height(8.dp))
        val hours = f.hourly.filter { it.time >= d.date && it.time < d.date + 24 * HOUR }
        if (hours.isEmpty()) BasicText("No hourly forecast for this day yet.", style = inkText(15, color = p.inkSoft))
        hours.forEach { h ->
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).rule(p.ink.copy(alpha = 0.15f)), verticalAlignment = Alignment.CenterVertically) {
                BasicText(hourLabel(h.time, use24h, zone), style = labelText(14), modifier = Modifier.width(64.dp), maxLines = 1, softWrap = false)
                ConditionGlyph(ConditionArt.of(h.code, Daylight.isDay(f, h.time), h.precipMm), 24.dp, p.ink)
                Spacer(Modifier.width(10.dp))
                BasicText(WeatherText.temp(h.tempC, fahr), style = tightStyle(Fonts.condensed, FontWeight.Bold, p.ink).copy(fontSize = 17.sp),
                    modifier = Modifier.width(48.dp), maxLines = 1, softWrap = false)
                BasicText(WeatherCodes.describe(h.code), style = inkText(14), modifier = Modifier.weight(1f), maxLines = 1)
                BasicText(h.precipProb?.let { "$it%" } ?: "—", style = labelText(13, p.inkSoft), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The small refresh button; turns while a refresh runs. */
@Composable
private fun RefreshButton(busy: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val angle = if (busy) {
        val t = rememberInfiniteTransition(label = "spin")
        t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "spin").value
    } else 0f
    Box(Modifier.size(40.dp).semantics { contentDescription = "Refresh" }.tap(enabled = !busy, onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(20.dp).rotate(angle)) {
            val sw = size.minDimension * 0.13f
            drawArc(p.ink, 40f, 290f, false, Offset(sw, sw), Size(size.width - 2 * sw, size.height - 2 * sw), style = Stroke(sw))
            val tip = Offset(size.width - sw, size.height * 0.30f)
            drawPath(Path().apply {
                moveTo(tip.x + sw * 1.4f, tip.y - sw * 1.6f); lineTo(tip.x + sw * 0.8f, tip.y + sw * 1.6f); lineTo(tip.x - sw * 1.8f, tip.y + sw * 0.2f); close()
            }, p.ink)
        }
    }
}

private fun dayName(date: Long, zone: ZoneId, index: Int): String =
    if (index == 0) "Today" else Instant.ofEpochMilli(date).atZone(zone).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

private fun dayClock(ms: Long, use24h: Boolean): String {
    val z = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(ms).atZone(z).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    return d + NBSP + clockLabel(ms, use24h, z)
}

private fun amount(mm: Double, fahr: Boolean): String =
    if (fahr) String.format(Locale.US, "%.2f$NBSP%s", Precip.inches(mm), "in") else String.format(Locale.US, "%.1f${NBSP}mm", mm)

/** NWS text, one paragraph per blank line, line breaks inside a paragraph joined. */
private fun plain(s: String): String =
    s.split(Regex("\\n\\s*\\n")).joinToString("\n\n") { it.replace(Regex("\\s*\\n\\s*"), " ").trim() }.trim()

