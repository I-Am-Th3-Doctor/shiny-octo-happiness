package com.broadsheet.launcher.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.weather.ConditionArt
import com.broadsheet.launcher.ui.BroadsheetTheme
import com.broadsheet.launcher.ui.LocalPalette
import com.broadsheet.launcher.ui.NBSP
import com.broadsheet.launcher.ui.isNightNow
import com.broadsheet.launcher.ui.labelText
import com.broadsheet.launcher.ui.rule
import com.broadsheet.launcher.ui.tap
import com.broadsheet.launcher.ui.tiles.LocalSettings
import com.broadsheet.launcher.ui.tiles.rememberNow
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * A detail page in the house style: paper (ink on black at night, by the same rule as the home
 * page), a BACK control at the top, one scrolling column capped at a readable width so it reads
 * the same folded and unfolded.
 */
@Composable
fun DetailPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val ctx = LocalContext.current
    val state by ctx.app.store.state.collectAsState()
    val now by rememberNow()
    BroadsheetTheme(Color(state.settings.accent), isNightNow(state, now)) {
        CompositionLocalProvider(LocalSettings provides state.settings) {
            val p = LocalPalette.current
            Box(Modifier.fillMaxSize().background(p.paper), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth()
                        .padding(WindowInsets.safeDrawing.asPaddingValues())
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText("‹${NBSP}BACK", style = labelText(15, p.accent),
                            modifier = Modifier.semantics { contentDescription = "Back" }.tap(onClick = onBack).padding(vertical = 8.dp, horizontal = 2.dp))
                        Spacer(Modifier.weight(1f))
                        BasicText(title.uppercase(), style = labelText(15))
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(p.ink))
                    content()
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

/** A labelled value with its one-line plain-language explainer. */
@Composable
fun MetricRow(label: String, value: String, explainer: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().rule(p.ink.copy(alpha = 0.25f)).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(label.uppercase(), style = labelText(12, p.inkSoft), modifier = Modifier.weight(1f))
            BasicText(value, style = com.broadsheet.launcher.ui.tightStyle(com.broadsheet.launcher.ui.Fonts.condensed,
                androidx.compose.ui.text.font.FontWeight.Bold, p.ink).copy(fontSize = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp)),
                maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(2.dp))
        BasicText(explainer, style = com.broadsheet.launcher.ui.inkText(14, color = p.inkSoft))
    }
}

/** "9 PM" (or "21:00"), in [zone]; the hour and its AM/PM never split. */
fun hourLabel(ms: Long, use24h: Boolean, zone: ZoneId): String {
    val t = Instant.ofEpochMilli(ms).atZone(zone)
    return if (use24h) t.format(DateTimeFormatter.ofPattern("HH:mm")) else t.format(DateTimeFormatter.ofPattern("h", Locale.US)) + NBSP + t.format(DateTimeFormatter.ofPattern("a", Locale.US))
}

/** "9:41 PM" in [zone], unsplittable. */
fun clockLabel(ms: Long, use24h: Boolean, zone: ZoneId): String {
    val t = Instant.ofEpochMilli(ms).atZone(zone)
    return if (use24h) t.format(DateTimeFormatter.ofPattern("HH:mm")) else t.format(DateTimeFormatter.ofPattern("h:mm", Locale.US)) + NBSP + t.format(DateTimeFormatter.ofPattern("a", Locale.US))
}

fun zoneOf(utcOffsetSec: Int): ZoneId = ZoneOffset.ofTotalSeconds(utcOffsetSec)

// ------------------------------------------------------------------ condition glyphs

/** A condition, drawn as an engraver would: one ink stroke. Moon at night, rain only when wet. */
@Composable
fun ConditionGlyph(art: ConditionArt, size: Dp, color: Color, modifier: Modifier = Modifier) {
    // A fixed square: a canvas has no size of its own, so without one it can be laid out zero wide.
    Canvas(modifier.size(size).semantics { contentDescription = art.name.lowercase().replace('_', ' ') }) {
        val s = this.size.minDimension
        val o = Offset((this.size.width - s) / 2, (this.size.height - s) / 2)
        val sw = s * 0.07f
        val stroke = Stroke(sw, cap = StrokeCap.Round)
        fun p(x: Float, y: Float) = Offset(o.x + x * s, o.y + y * s)
        fun sun(cx: Float, cy: Float, r: Float) {
            drawCircle(color, r * s, p(cx, cy), style = stroke)
            for (i in 0 until 8) {
                val a = i * Math.PI / 4
                drawLine(color, p(cx + (r + 0.07f) * cos(a).toFloat(), cy + (r + 0.07f) * sin(a).toFloat()),
                    p(cx + (r + 0.16f) * cos(a).toFloat(), cy + (r + 0.16f) * sin(a).toFloat()), sw, StrokeCap.Round)
            }
        }
        fun moon(cx: Float, cy: Float, r: Float) {
            val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(p(cx - r, cy - r), Size(2 * r * s, 2 * r * s))) }
            val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(p(cx - r * 0.35f, cy - r * 1.05f), Size(2 * r * s, 2 * r * s))) }
            val crescent = Path().apply { op(outer, bite, androidx.compose.ui.graphics.PathOperation.Difference) }
            drawPath(crescent, color, style = stroke)
        }
        fun cloud(dx: Float = 0f, dy: Float = 0f, sc: Float = 1f) {
            val path = Path().apply {
                moveTo(p(dx + 0.22f * sc, dy + 0.72f * sc).x, p(dx + 0.22f * sc, dy + 0.72f * sc).y)
                lineTo(p(dx + 0.80f * sc, dy + 0.72f * sc).x, p(dx + 0.80f * sc, dy + 0.72f * sc).y)
            }
            drawPath(path, color, style = stroke)
            drawArc(color, 90f, 180f, false, p(dx + 0.10f * sc, dy + 0.48f * sc), Size(0.24f * sc * s, 0.24f * sc * s), style = stroke)
            drawArc(color, 180f, 180f, false, p(dx + 0.22f * sc, dy + 0.30f * sc), Size(0.40f * sc * s, 0.40f * sc * s), style = stroke)
            drawArc(color, 200f, 250f, false, p(dx + 0.56f * sc, dy + 0.44f * sc), Size(0.28f * sc * s, 0.28f * sc * s), style = stroke)
        }
        when (art) {
            ConditionArt.SUN -> sun(0.5f, 0.5f, 0.2f)
            ConditionArt.MOON -> moon(0.5f, 0.5f, 0.3f)
            ConditionArt.PARTLY_SUN -> { sun(0.32f, 0.34f, 0.13f); cloud(0.08f, 0.12f, 0.9f) }
            ConditionArt.PARTLY_MOON -> { moon(0.32f, 0.32f, 0.17f); cloud(0.08f, 0.12f, 0.9f) }
            ConditionArt.CLOUD -> cloud(0f, 0.05f)
            ConditionArt.RAIN -> {
                cloud(0f, -0.1f)
                for (x in listOf(0.32f, 0.5f, 0.68f)) drawLine(color, p(x, 0.72f), p(x - 0.07f, 0.92f), sw, StrokeCap.Round)
            }
            ConditionArt.SNOW -> {
                cloud(0f, -0.1f)
                for (x in listOf(0.32f, 0.5f, 0.68f)) drawCircle(color, sw * 0.9f, p(x, 0.84f))
            }
            ConditionArt.THUNDER -> {
                cloud(0f, -0.12f)
                val bolt = Path().apply {
                    moveTo(p(0.52f, 0.62f).x, p(0.52f, 0.62f).y); lineTo(p(0.42f, 0.80f).x, p(0.42f, 0.80f).y)
                    lineTo(p(0.54f, 0.80f).x, p(0.54f, 0.80f).y); lineTo(p(0.46f, 0.96f).x, p(0.46f, 0.96f).y)
                }
                drawPath(bolt, color, style = stroke)
            }
            ConditionArt.FOG -> for ((i, y) in listOf(0.38f, 0.52f, 0.66f).withIndex()) {
                drawLine(color, p(0.18f + i * 0.05f, y), p(0.82f - (2 - i) * 0.05f, y), sw, StrokeCap.Round)
            }
        }
    }
}

// ------------------------------------------------------------------ graph

/**
 * The house graph, shared by the precipitation and battery pages: bars and/or a line in ink over
 * faint gridlines, optional accent stretches (charging), labels underneath.
 */
@Composable
fun PaperGraph(
    bars: List<Float?>,          // 0..1 per slot (null: none)
    line: List<Float?>,          // 0..1 per slot (null: gap)
    accentSlots: Set<Int> = emptySet(),
    labels: List<Pair<Int, String>> = emptyList(),  // slot index -> label
    height: Dp = 140.dp,
    lineDashed: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val n = maxOf(bars.size, line.size).coerceAtLeast(1)
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val w = size.width; val h = size.height
            val slot = w / n
            // Gridlines at 0, 50, 100.
            for (f in listOf(0f, 0.5f, 1f)) drawLine(p.ink.copy(alpha = 0.18f), Offset(0f, h - f * h), Offset(w, h - f * h), 1f)
            // Accent stretches (e.g. charging): a band along the foot.
            for (i in accentSlots) drawRect(p.accent, Offset(i * slot, h - 6.dp.toPx()), Size(slot + 0.5f, 6.dp.toPx()))
            bars.forEachIndexed { i, v ->
                if (v != null && v > 0f) {
                    val bh = (v.coerceIn(0f, 1f) * h).coerceAtLeast(2f)
                    drawRect(p.ink, Offset(i * slot + slot * 0.18f, h - bh), Size(slot * 0.64f, bh))
                }
            }
            var prev: Offset? = null
            var prevAccent = false
            line.forEachIndexed { i, v ->
                if (v == null) { prev = null; return@forEachIndexed }
                val pt = Offset(i * slot + slot / 2, h - v.coerceIn(0f, 1f) * h)
                val acc = i in accentSlots
                prev?.let { a ->
                    drawLine(if (acc || prevAccent) p.accent else p.ink, a, pt, 2.5.dp.toPx(), StrokeCap.Round,
                        pathEffect = if (lineDashed) PathEffect.dashPathEffect(floatArrayOf(10f, 7f)) else null)
                }
                prev = pt; prevAccent = acc
            }
        }
        // Axis labels, each centred under its slot and kept inside the edges.
        androidx.compose.ui.layout.Layout(
            content = { labels.forEach { (_, text) -> BasicText(text, style = labelText(11, p.inkSoft), maxLines = 1, softWrap = false) } },
            modifier = Modifier.fillMaxWidth().height(18.dp),
        ) { measurables, c ->
            val placeables = measurables.map { it.measure(androidx.compose.ui.unit.Constraints()) }
            layout(c.maxWidth, c.maxHeight) {
                placeables.forEachIndexed { k, pl ->
                    val cx = (labels[k].first + 0.5f) / n * c.maxWidth
                    pl.place((cx - pl.width / 2f).toInt().coerceIn(0, (c.maxWidth - pl.width).coerceAtLeast(0)), 2)
                }
            }
        }
    }
}
