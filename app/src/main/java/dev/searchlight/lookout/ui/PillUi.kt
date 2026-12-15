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
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    onOpenSource: (MediaInfo) -> Unit = {},
    onMediaCollapsed: (MediaInfo) -> Unit = {},
    onCardOpen: (Boolean) -> Unit = {},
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

    // ---- media card: 0 = pill, 1 = card. Driven directly by the finger while dragging.
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }        // settled fully open
    var docked by remember { mutableStateOf<String?>(null) } // source pkg the card was collapsed into
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val m = media
    LaunchedEffect(m == null) {
        if (m == null) { settleJob?.cancel(); progress = 0f; open = false; dragging = false; docked = null }
    }
    LaunchedEffect(m?.pkg) { if (m != null && docked != null && m.pkg != docked) docked = null }
    // A docked session that stays paused gives the pill back after a while.
    LaunchedEffect(docked, m?.playing) {
        if (docked != null && m?.playing == false) { delay(15 * 60_000L); docked = null }
    }
    LaunchedEffect(open) { onCardOpen(open) }

    val call = calls.values.maxByOrNull { it.postedAt }?.takeIf { prefs.live(LiveKind.CALL) }
    val timer = timers.values.maxByOrNull { it.postedAt }?.takeIf { prefs.live(LiveKind.TIMER) }
    val music = media?.takeIf { (it.playing || it.pkg == docked) && prefs.live(LiveKind.MUSIC) }
    val charge = charging?.takeIf { it.charging && prefs.live(LiveKind.CHARGING) }

    val mode: PillMode = when {
        event != null -> PillMode.Event(event!!)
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
        else -> (geo.wDp + side * 2) to h
    }
    val cardW = wide
    val cardH = h + CARD_BODY_DP
    val cardActive = m != null && (dragging || progress > 0f || open)
    val (rw, rh) = if (cardActive) cardW to cardH else tw to th
    LaunchedEffect(rw, rh) { onSize(rw, rh) }

    fun settle(target: Float, velocity: Float = 0f) {
        val from = progress
        val wasOpen = open
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(from, target, velocity, spring(dampingRatio = 0.78f, stiffness = 380f)) { v, _ -> progress = v.coerceIn(0f, 1f) }
            progress = target
            open = target >= 1f
            val info = LiveStore.media.value
            if (target <= 0f && info != null && (wasOpen || from > 0f)) {
                docked = info.pkg
                onMediaCollapsed(info)
            }
        }
    }
    // Hidden (search opened, locked, full-screen…): fold the card away without any hand-off.
    LaunchedEffect(visible) { if (!visible && (open || progress > 0f)) { settleJob?.cancel(); progress = 0f; open = false; dragging = false } }

    val w by animateDpAsState(tw.dp, springy, label = "w")
    val hh by animateDpAsState(th.dp, springy, label = "h")
    val expanded = mode is PillMode.Event
    val corner by animateDpAsState(if (expanded) 30.dp else (h / 2).dp, springy, label = "corner")
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "shown")
    val idleHidden = mode == PillMode.Idle && !prefs.pillIdleVisible && !guide && !cardActive
    val bg = if (idleHidden) Color.Transparent else colors.bg
    val p = if (m != null) progress else 0f
    val boxW = lerp(w, cardW.dp, p)
    val boxH = lerp(hh, cardH.dp, p)
    val boxCorner = lerp(corner, 30.dp, p)

    val density = LocalDensity.current
    val travelPx = with(density) { (cardH - h).dp.toPx() }.coerceAtLeast(1f)

    // Pill: tap (search, or the source app when media is docked); long-press then drag down = card.
    val tapOpensSource = mode is PillMode.Music && mode.m.pkg == docked
    val pillGesture = Modifier.pointerInput(tapOpensSource, travelPx) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull GestureEnd.CANCEL
                    if (!c.pressed) { c.consume(); return@withTimeoutOrNull GestureEnd.UP }
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull GestureEnd.CANCEL
                }
                @Suppress("UNREACHABLE_CODE") GestureEnd.CANCEL
            }
            when (outcome) {
                GestureEnd.UP -> {
                    val cur = LiveStore.media.value
                    if (tapOpensSource && cur != null) onOpenSource(cur) else onTap()
                }
                GestureEnd.CANCEL -> Unit
                null -> {
                    if (LiveStore.media.value == null) return@awaitEachGesture
                    onHaptic()
                    settleJob?.cancel()
                    dragging = true
                    val vt = VelocityTracker()
                    var dy = 0f
                    drag(down.id) { c ->
                        dy += c.positionChange().y
                        vt.addPosition(c.uptimeMillis, c.position)
                        progress = (dy / travelPx).coerceIn(0f, 1f)
                        c.consume()
                    }
                    dragging = false
                    val v = vt.calculateVelocity().y
                    val tapSlop = viewConfiguration.touchSlop
                    // A long-press without a drag also opens the card (discoverable fallback).
                    val target = if (dy < tapSlop || progress > 0.3f || v > 900f) 1f else 0f
                    settle(target, v / travelPx)
                }
            }
        }
    }
    // Card: drag it back up into the pill, or swipe up.
    val cardGesture = Modifier.pointerInput(travelPx) {
        val vt = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { settleJob?.cancel(); dragging = true; vt.resetTracking() },
            onVerticalDrag = { c, d ->
                vt.addPosition(c.uptimeMillis, c.position)
                progress = (progress + d / travelPx).coerceIn(0f, 1f)
                c.consume()
            },
            onDragEnd = {
                dragging = false
                val v = vt.calculateVelocity().y
                settle(if (v < -700f || progress < 0.7f) 0f else 1f, v / travelPx)
            },
            onDragCancel = { dragging = false; settle(if (progress < 0.7f) 0f else 1f) },
        )
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .graphicsLayer {
                    alpha = shown
                    scaleX = 0.6f + 0.4f * shown
                    scaleY = 0.6f + 0.4f * shown
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                }
                .width(boxW)
                .height(boxH)
                .clip(RoundedCornerShape(boxCorner))
                .background(bg)
                .then(if (guide) Modifier.border(2.dp, accentColor(AccentSlot.IDLE), RoundedCornerShape(boxCorner)) else Modifier)
                .then(if (open) cardGesture else pillGesture),
        ) {
            if (p < 0.5f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - p * 2f }) {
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
                        }
                    }
                }
            }
            if (m != null && p > 0.25f) {
                Box(
                    Modifier
                        .wrapContentSize(Alignment.TopCenter, unbounded = true)
                        .requiredSize(cardW.dp, cardH.dp)
                        .graphicsLayer { alpha = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f) },
                ) {
                    MediaCard(h, m, live = open || p > 0.9f, onHaptic = onHaptic, onOpenSource = { onOpenSource(m) })
                }
            }
        }
    }
}

private enum class GestureEnd { UP, CANCEL }

/** Height of the media card below the cutout row. */
private const val CARD_BODY_DP = 172f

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
private fun MediaCard(h: Float, m: MediaInfo, live: Boolean, onHaptic: () -> Unit, onOpenSource: () -> Unit) {
    val colors = LocalPillColors.current
    val accent = accentColor(AccentSlot.MUSIC)
    // Same MediaController the listener already holds: controls go straight to the live session.
    val tc = m.controller?.transportControls
    var pos by remember(m.pkg, m.title) { mutableLongStateOf(m.positionMs()) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(m, live) {
        while (live) { if (seeking == null) pos = m.positionMs(); delay(250) }
    }
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 2f).dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .pointerInput(Unit) { detectTapGestures(onTap = { onOpenSource() }) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Art(m.art, 56.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(m.title, color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artist, color = colors.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Waveform(accent, m.playing)
        }
        val dur = m.durationMs
        if (dur > 0) {
            val frac = seeking ?: (pos.toFloat() / dur).coerceIn(0f, 1f)
            Slider(
                value = frac,
                onValueChange = { seeking = it },
                onValueChangeFinished = {
                    val target = ((seeking ?: frac) * dur).toLong()
                    seeking = null
                    if (m.canSeek) { tc?.seekTo(target); pos = target; onHaptic() }
                },
                enabled = m.canSeek,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = colors.sub.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(30.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(((seeking ?: frac) * dur).toLong()), color = colors.sub, fontSize = 11.sp)
                Text(formatDuration(dur), color = colors.sub, fontSize = 11.sp)
            }
        } else {
            Spacer(Modifier.height(44.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onHaptic(); tc?.skipToPrevious() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", tint = colors.fg, modifier = Modifier.size(28.dp)) }
            IconButton({ onHaptic(); if (m.playing) tc?.pause() else tc?.play() }, Modifier.size(56.dp)) {
                Icon(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (m.playing) "Pause" else "Play", tint = colors.fg, modifier = Modifier.size(38.dp))
            }
            IconButton({ onHaptic(); tc?.skipToNext() }) { Icon(Icons.Rounded.SkipNext, "Next", tint = colors.fg, modifier = Modifier.size(28.dp)) }
        }
        // Grab handle: hints that the card goes back up into the pill.
        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.sub.copy(alpha = 0.45f)))
        }
    }
}
