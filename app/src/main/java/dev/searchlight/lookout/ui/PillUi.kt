package dev.searchlight.lookout.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateDpAsState
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import dev.searchlight.lookout.data.observe
import dev.searchlight.lookout.live.Chrono
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.MediaInfo
import dev.searchlight.lookout.live.PillEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Immutable
data class PillGeo(val wDp: Float, val hDp: Float, val screenWDp: Float)

private sealed interface PillMode {
    data object Idle : PillMode
    data class Call(val c: Chrono) : PillMode
    data class Timer(val c: Chrono) : PillMode
    data class Music(val m: MediaInfo) : PillMode
    data class Charging(val level: Int, val full: Boolean) : PillMode
    data class Event(val e: PillEvent) : PillMode
    data class Controls(val m: MediaInfo) : PillMode
}

private val springy = spring<Dp>(dampingRatio = 0.72f, stiffness = 420f)

/**
 * The island. Reports the size it wants via [onSize] so the overlay window can grow before
 * the spring starts and shrink after it settles (keeps the shade pull-down area free).
 */
@Composable
fun PillHost(
    geo: PillGeo,
    visible: Boolean,
    guide: Boolean,
    onTap: () -> Unit,
    onSize: (Float, Float) -> Unit,
    onHaptic: () -> Unit,
) {
    val prefs = LookoutApp.prefs
    prefs.observe()
    val colors = LocalPillColors.current
    val charging by LiveStore.charging.collectAsState()
    val media by LiveStore.media.collectAsState()
    val timers by LiveStore.timers.collectAsState()
    val calls by LiveStore.calls.collectAsState()

    var event by remember { mutableStateOf<PillEvent?>(null) }
    LaunchedEffect(Unit) {
        LiveStore.events.collectLatest { e ->
            if (!prefs.live(e.kind)) return@collectLatest
            event = e
            delay(e.durationMs)
            event = null
        }
    }
    var controls by remember { mutableStateOf(false) }
    LaunchedEffect(controls) { if (controls) { delay(6000); controls = false } }

    val call = calls.values.maxByOrNull { it.postedAt }?.takeIf { prefs.live(LiveKind.CALL) }
    val timer = timers.values.maxByOrNull { it.postedAt }?.takeIf { prefs.live(LiveKind.TIMER) }
    val music = media?.takeIf { it.playing && prefs.live(LiveKind.MUSIC) }
    val charge = charging?.takeIf { it.charging && prefs.live(LiveKind.CHARGING) }
    val m = media

    val mode: PillMode = when {
        event != null -> PillMode.Event(event!!)
        controls && m != null -> PillMode.Controls(m)
        call != null -> PillMode.Call(call)
        timer != null -> PillMode.Timer(timer)
        music != null -> PillMode.Music(music)
        charge != null -> PillMode.Charging(charge.level, charge.full)
        else -> PillMode.Idle
    }

    val h = geo.hDp.coerceAtLeast(8f)
    // Never let a bad/zero screen width produce a negative size (that throws in layout).
    val screenW = if (geo.screenWDp > 100f) geo.screenWDp else 400f
    val wide = maxOf(geo.wDp, minOf(screenW - 16f, 380f))
    val side = maxOf(h + 6f, 46f)
    val (tw, th) = when (mode) {
        PillMode.Idle -> geo.wDp to h
        is PillMode.Event -> wide to h + 58f
        is PillMode.Controls -> wide to h + 104f
        else -> (geo.wDp + side * 2) to h
    }
    LaunchedEffect(tw, th) { onSize(tw, th) }

    val w by animateDpAsState(tw.dp, springy, label = "w")
    val hh by animateDpAsState(th.dp, springy, label = "h")
    val expanded = mode is PillMode.Event || mode is PillMode.Controls
    val corner by animateDpAsState(if (expanded) 30.dp else (h / 2).dp, springy, label = "corner")
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "shown")
    val idleHidden = mode == PillMode.Idle && !prefs.pillIdleVisible && !guide
    val bg = if (idleHidden) Color.Transparent else colors.bg

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .graphicsLayer {
                    alpha = shown
                    scaleX = 0.6f + 0.4f * shown
                    scaleY = 0.6f + 0.4f * shown
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                }
                .width(w)
                .height(hh)
                .clip(RoundedCornerShape(corner))
                .background(bg)
                .then(if (guide) Modifier.border(2.dp, accentColor(AccentSlot.IDLE), RoundedCornerShape(corner)) else Modifier)
                .pointerInput(m != null) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onLongPress = { if (m != null) { onHaptic(); controls = !controls } },
                    )
                },
        ) {
            AnimatedContent(
                targetState = mode,
                contentKey = { it::class },
                transitionSpec = { (fadeIn(tween(220, 90)) + scaleIn(initialScale = 0.92f)) togetherWith fadeOut(tween(90)) },
                label = "pill",
            ) { md ->
                when (md) {
                    PillMode.Idle -> Box(Modifier.fillMaxSize())
                    is PillMode.Call -> Compact(h,
                        left = { IconDot(Icons.Rounded.Call, accentColor(AccentSlot.CALL)) },
                        right = { ChronoOrText(md.c, accentColor(AccentSlot.CALL)) })
                    is PillMode.Timer -> Compact(h,
                        left = { IconDot(Icons.Rounded.Timer, accentColor(AccentSlot.TIMER)) },
                        right = { ChronoOrText(md.c, accentColor(AccentSlot.TIMER)) })
                    is PillMode.Music -> Compact(h,
                        left = { Art(md.m.art, (h - 10f).dp) },
                        right = { Waveform(accentColor(AccentSlot.MUSIC), md.m.playing) })
                    is PillMode.Charging -> Compact(h,
                        left = { IconDot(Icons.Rounded.BatteryChargingFull, accentColor(AccentSlot.CHARGING)) },
                        right = { Text(if (md.full) "Full" else "${md.level}%", color = accentColor(AccentSlot.CHARGING), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) })
                    is PillMode.Event -> EventBody(h, md.e)
                    is PillMode.Controls -> ControlsBody(h, md.m, onHaptic)
                }
            }
        }
    }
}

@Composable
private fun Compact(h: Float, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.height((h - 8f).dp), contentAlignment = Alignment.Center) { left() }
        Box(Modifier.height((h - 8f).dp), contentAlignment = Alignment.Center) { right() }
    }
}

@Composable
private fun IconDot(icon: ImageVector, tint: Color) {
    Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
}

@Composable
private fun Art(art: ImageBitmap?, size: Dp) {
    if (art != null) {
        Image(art, null, Modifier.size(size).clip(RoundedCornerShape(7.dp)), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(size).clip(RoundedCornerShape(7.dp)).background(accentColor(AccentSlot.MUSIC).copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, tint = accentColor(AccentSlot.MUSIC), modifier = Modifier.size(size * 0.6f))
        }
    }
}

@Composable
fun Waveform(color: Color, playing: Boolean, bars: Int = 5) {
    val inf = rememberInfiniteTransition(label = "wave")
    Row(Modifier.height(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
        for (i in 0 until bars) {
            val v by inf.animateFloat(0.25f, 1f, infiniteRepeatable(tween(380 + i * 97), RepeatMode.Reverse), label = "bar$i")
            val frac = if (playing) v else 0.25f
            Box(Modifier.width(3.dp).fillMaxHeight(frac).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

@Composable
fun ChronoOrText(c: Chrono, color: Color) {
    if (c.base == null) {
        Text(c.staticText ?: c.label, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        return
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c.base) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val ms = if (c.countDown) c.base - now else now - c.base
    Text(formatDuration(ms), color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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

@Composable
private fun EventBody(h: Float, e: PillEvent) {
    val colors = LocalPillColors.current
    val accent = accentColor(e.accent)
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 4f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                e.image != null -> Image(e.image, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                e.icon != null -> Box(Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(e.icon, null, tint = accent, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(e.title, color = colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!e.subtitle.isNullOrEmpty()) Text(e.subtitle, color = colors.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (e.kind == LiveKind.MUSIC) Waveform(accent, true)
        }
    }
}

@Composable
private fun ControlsBody(h: Float, m: MediaInfo, onHaptic: () -> Unit) {
    val colors = LocalPillColors.current
    val accent = accentColor(AccentSlot.MUSIC)
    val tc = m.controller?.transportControls
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 4f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(m.art, 44.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(m.title, color = colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artist, color = colors.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Waveform(accent, m.playing)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onHaptic(); tc?.skipToPrevious() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", tint = colors.fg) }
            IconButton({ onHaptic(); if (m.playing) tc?.pause() else tc?.play() }) {
                Icon(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", tint = colors.fg, modifier = Modifier.size(32.dp))
            }
            IconButton({ onHaptic(); tc?.skipToNext() }) { Icon(Icons.Rounded.SkipNext, "Next", tint = colors.fg) }
        }
    }
}
