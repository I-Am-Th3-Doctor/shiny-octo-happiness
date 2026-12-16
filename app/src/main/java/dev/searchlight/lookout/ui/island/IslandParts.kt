package dev.searchlight.lookout.ui.island

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import dev.searchlight.lookout.live.BtDevice
import dev.searchlight.lookout.live.ChargeInfo
import dev.searchlight.lookout.live.IslandKind
import dev.searchlight.lookout.live.LiveActivity
import dev.searchlight.lookout.live.MediaInfo
import dev.searchlight.lookout.live.NotifPeek
import dev.searchlight.lookout.live.Weather
import dev.searchlight.lookout.live.WeatherInfo
import dev.searchlight.lookout.ui.accentColor
import kotlinx.coroutines.delay

// ---------------------------------------------------------------- slots & priority queue

/** One thing the island can show. Sorted by [IslandKind.priority], newest first within a kind. */
sealed interface Slot {
    val key: String
    val kind: IslandKind
    val pkg: String?
    val at: Long
}

data class ActSlot(val a: LiveActivity) : Slot {
    override val key get() = a.key
    override val kind get() = a.kind
    override val pkg get() = a.pkg
    override val at get() = a.postedAt
}

data class MediaSlot(val m: MediaInfo) : Slot {
    override val key get() = "media"
    override val kind get() = IslandKind.MEDIA
    override val pkg get() = m.pkg
    override val at get() = 0L
}

data class ChargeSlot(val c: ChargeInfo) : Slot {
    override val key get() = "charge"
    override val kind get() = IslandKind.CHARGING
    override val pkg: String? get() = null
    override val at get() = 0L
}

data class DeviceSlot(val d: BtDevice) : Slot {
    override val key get() = "bt"
    override val kind get() = IslandKind.DEVICE
    override val pkg: String? get() = null
    override val at get() = d.connectedAt
}

data class NotifSlot(val p: NotifPeek) : Slot {
    override val key get() = p.key
    override val kind get() = IslandKind.NOTIFICATION
    override val pkg get() = p.pkg
    override val at get() = p.postedAt
}

data class WeatherSlot(val w: WeatherInfo) : Slot {
    override val key get() = "weather"
    override val kind get() = IslandKind.WEATHER
    override val pkg get() = w.pkg
    override val at get() = w.at
}

/** call > alarm > timer > recording > media > navigation > charging > device > notification > weather */
fun buildSlots(
    activities: Collection<LiveActivity>,
    media: MediaInfo?,
    charge: ChargeInfo?,
    bt: BtDevice?,
    peeks: List<NotifPeek>,
    weather: WeatherInfo,
): List<Slot> {
    val prefs = LookoutApp.prefs
    val out = ArrayList<Slot>()
    activities.forEach { out += ActSlot(it) }
    if (media != null) out += MediaSlot(media)
    if (charge != null && charge.charging && prefs.live(LiveKind.CHARGING)) out += ChargeSlot(charge)
    if (bt != null && bt.level != null && prefs.live(LiveKind.BLUETOOTH)) out += DeviceSlot(bt)
    // Each notification its own stop on the carousel, newest first; filtered apps never show.
    val blocked = prefs.notifBlocked
    peeks.filter { it.pkg !in blocked }.forEach { out += NotifSlot(it) }
    // The weather is a stop of its own only when nothing else is going on.
    val fresh = System.currentTimeMillis() - weather.at < 6 * 3600_000L
    if (out.isEmpty() && fresh && weather.condition != Weather.UNKNOWN && prefs.live(LiveKind.WEATHER)) out += WeatherSlot(weather)
    return out.sortedWith(compareByDescending<Slot> { it.kind.priority }.thenByDescending { it.at })
}

// ---------------------------------------------------------------- colours

/** Per-app colour: your override, else the most vivid colour of the app's icon. */
object AppColors {
    private val cache = HashMap<String, Int>()

    fun of(pkg: String?, fallback: AccentSlot = AccentSlot.NOTIFY): Color {
        if (pkg == null) return accentColor(fallback)
        LookoutApp.prefs.appColors(pkg)?.let { (bg, fg) -> return if (luminance(bg) > 0.45) Color(fg) else Color(bg).takeIf { luminance(bg) > 0.08 } ?: Color(fg) }
        val c = cache.getOrPut(pkg) { fromIcon(pkg) ?: accentColor(fallback).toArgb() }
        return Color(c)
    }

    /** The app's own island background and text colours, when you set them. */
    fun pair(pkg: String?): Pair<Color, Color>? = pkg?.let { LookoutApp.prefs.appColors(it) }?.let { Color(it.first) to Color(it.second) }

    fun luminance(c: Int): Double {
        fun ch(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    /** White or near-black, whichever reads better on [bg]. */
    fun readableOn(bg: Int): Int = if (luminance(bg) > 0.45) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()

    fun auto(pkg: String): Color = Color(cache.getOrPut(pkg) { fromIcon(pkg) ?: accentColor(AccentSlot.NOTIFY).toArgb() })

    private fun fromIcon(pkg: String): Int? = runCatching {
        val bmp = LookoutApp.apps.packageIcon(pkg, 48)?.asAndroidBitmap() ?: return null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var r = 0.0; var g = 0.0; var b = 0.0; var wsum = 0.0
        val hsv = FloatArray(3)
        for (p in px) {
            if ((p ushr 24) < 160) continue
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.25f) continue
            val w = (hsv[1] * hsv[2]).toDouble()
            r += ((p shr 16) and 0xFF) * w; g += ((p shr 8) and 0xFF) * w; b += (p and 0xFF) * w; wsum += w
        }
        if (wsum < 2.0) return null
        val c = android.graphics.Color.rgb((r / wsum).toInt(), (g / wsum).toInt(), (b / wsum).toInt())
        android.graphics.Color.colorToHSV(c, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.55f); hsv[2] = hsv[2].coerceAtLeast(0.85f)
        android.graphics.Color.HSVToColor(hsv)
    }.getOrNull()
}

/** Condition-based theme for the weather card and the island's weather tint. */
fun weatherBrush(c: Weather): Brush = Brush.linearGradient(
    when (c) {
        Weather.CLEAR -> listOf(Color(0xFFFFB347), Color(0xFFFF6F61))
        Weather.CLOUDY -> listOf(Color(0xFF8E9EAB), Color(0xFF3E4C59))
        Weather.RAIN -> listOf(Color(0xFF3A6073), Color(0xFF16222A))
        Weather.COLD -> listOf(Color(0xFF83A4D4), Color(0xFF2E5C8A))
        Weather.UNKNOWN -> listOf(Color(0xFF555555), Color(0xFF222222))
    },
    start = Offset.Zero, end = Offset(900f, 500f),
)

fun weatherTint(c: Weather): Color = when (c) {
    Weather.CLEAR -> Color(0xFFFFB347)
    Weather.CLOUDY -> Color(0xFFB0BEC5)
    Weather.RAIN -> Color(0xFF64B5F6)
    Weather.COLD -> Color(0xFFB3E5FC)
    Weather.UNKNOWN -> Color(0xFFAAAAAA)
}

fun weatherLabel(c: Weather) = when (c) {
    Weather.CLEAR -> "Clear"; Weather.CLOUDY -> "Cloudy"; Weather.RAIN -> "Rain"; Weather.COLD -> "Cold"; Weather.UNKNOWN -> "—"
}

fun kindColor(s: Slot): Color = when (s) {
    is NotifSlot -> AppColors.of(s.pkg)
    is WeatherSlot -> weatherTint(s.w.condition)
    else -> accentColor(s.kind.accent)
}

// ---------------------------------------------------------------- small pieces

@Composable
fun Art(art: ImageBitmap?, size: Dp, corner: Dp = 7.dp) {
    if (art != null) {
        Image(art, null, Modifier.size(size).clip(RoundedCornerShape(corner)), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(size).clip(RoundedCornerShape(corner)).background(accentColor(AccentSlot.MUSIC).copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, tint = accentColor(AccentSlot.MUSIC), modifier = Modifier.size(size * 0.6f))
        }
    }
}

@Composable
fun Waveform(color: Color, playing: Boolean, bars: Int = 5, height: Dp = 18.dp) {
    val inf = rememberInfiniteTransition(label = "wave")
    Row(Modifier.height(height), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
        for (i in 0 until bars) {
            val v by inf.animateFloat(0.25f, 1f, infiniteRepeatable(tween(380 + i * 97), RepeatMode.Reverse), label = "bar$i")
            val frac = if (playing) v else 0.25f
            Box(Modifier.width(3.dp).fillMaxHeight(frac).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

/** A ticking chronometer (call time, timer, stopwatch, recording) or its static text. */
@Composable
fun ChronoText(base: Long?, countDown: Boolean, fallback: String, color: Color, size: TextUnit = 13.sp) {
    if (base == null) {
        Text(fallback, color = color, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1)
        return
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(base) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val ms = if (countDown) base - now else now - base
    Text(formatDuration(ms), color = color, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

fun formatDuration(ms: Long): String {
    val neg = ms < 0
    val t = kotlin.math.abs(ms) / 1000
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    val body = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    return if (neg) "-$body" else body
}

/** Battery ring with an animated sweep while charging. */
@Composable
fun BatteryRing(level: Int, color: Color, track: Color, size: Dp, stroke: Dp, animate: Boolean) {
    val inf = rememberInfiniteTransition(label = "charge")
    val shimmer by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Restart), label = "shimmer")
    Canvas(Modifier.size(size)) {
        val sw = stroke.toPx()
        val inset = sw / 2
        val arc = Size(this.size.width - sw, this.size.height - sw)
        drawArc(track, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
        val sweep = 360f * level.coerceIn(0, 100) / 100f
        drawArc(color, -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
        if (animate && sweep > 8f) {
            val head = -90f + sweep * shimmer
            drawArc(Color.White.copy(alpha = 0.55f * (1f - shimmer)), head - 6f, 12f, false, Offset(inset, inset), arc,
                style = Stroke(sw, cap = StrokeCap.Round))
        }
    }
}

/** Small battery glyph for the compact island. */
@Composable
fun BatteryGlyph(level: Int, color: Color, charging: Boolean) {
    val inf = rememberInfiniteTransition(label = "glyph")
    val pulse by inf.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Canvas(Modifier.size(width = 24.dp, height = 13.dp)) {
        val w = size.width - 3.dp.toPx()
        val h = size.height
        val r = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
        drawRoundRect(color.copy(alpha = 0.35f), size = Size(w, h), cornerRadius = r, style = Stroke(1.4.dp.toPx()))
        drawRoundRect(color.copy(alpha = if (charging) pulse else 1f), topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
            size = Size((w - 4.dp.toPx()) * level.coerceIn(0, 100) / 100f, h - 4.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
        drawRoundRect(color.copy(alpha = 0.5f), topLeft = Offset(w + 0.8.dp.toPx(), h * 0.3f), size = Size(2.dp.toPx(), h * 0.4f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
    }
}

/** Pulsing red recording dot. */
@Composable
fun RecDot(size: Dp = 10.dp) {
    val inf = rememberInfiniteTransition(label = "rec")
    val a by inf.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(size).clip(RoundedCornerShape(50)).background(Color(0xFFFF453A).copy(alpha = a)))
}
