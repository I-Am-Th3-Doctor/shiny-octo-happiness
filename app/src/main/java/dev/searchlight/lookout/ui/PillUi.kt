package dev.searchlight.lookout.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import dev.searchlight.lookout.data.observe
import dev.searchlight.lookout.live.Actions
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.MediaInfo
import dev.searchlight.lookout.live.PillEvent
import dev.searchlight.lookout.ui.island.ActSlot
import dev.searchlight.lookout.ui.island.AppColors
import dev.searchlight.lookout.ui.island.BODY_CHARGE
import dev.searchlight.lookout.ui.island.BODY_EVENT
import dev.searchlight.lookout.ui.island.BODY_MEDIA
import dev.searchlight.lookout.ui.island.BODY_QUICK
import dev.searchlight.lookout.ui.island.ChargeCard
import dev.searchlight.lookout.ui.island.CompactContent
import dev.searchlight.lookout.ui.island.EventBody
import dev.searchlight.lookout.ui.island.ExpandedCard
import dev.searchlight.lookout.ui.island.MediaCard
import dev.searchlight.lookout.ui.island.MediaSlot
import dev.searchlight.lookout.ui.island.NotifSlot
import dev.searchlight.lookout.ui.island.QuickPanel
import dev.searchlight.lookout.ui.island.Slot
import dev.searchlight.lookout.ui.island.WeatherSlot
import dev.searchlight.lookout.ui.island.bodyFor
import dev.searchlight.lookout.ui.island.buildSlots
import dev.searchlight.lookout.ui.island.kindColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

@Immutable
data class PillGeo(val wDp: Float, val hDp: Float, val screenWDp: Float)

/** What the island is showing right now. */
enum class IslandView { IDLE, COMPACT, EVENT, EXPANDED, QUICK, MEDIA }

private val springy = spring<Dp>(dampingRatio = 0.74f, stiffness = 420f)
private const val BUBBLE_GAP = 6f

private enum class First { UP, MOVE, CANCEL }

/**
 * The Dynamic Island: a fixed capsule anchored on the camera cutout.
 *
 * - idle minimal → compact (top of the priority queue) → expanded card; a second ongoing activity
 *   rides along as a minimal side bubble, and a notification collapses to a dot after its heads-up.
 * - Priority: call > alarm > timer > recording > media > navigation > charging > device > notification > weather.
 * - Gestures: tap = expand · long-press = quick actions · swipe up = collapse · swipe sideways =
 *   carousel (ongoing) / dismiss (heads-up) · drag down = media card (back up to collapse).
 *
 * Reports the size it wants via [onSize] so the window can grow before the spring starts and
 * shrink after it settles.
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
    onWantsFocus: (Boolean) -> Unit = {},
    onView: (IslandView) -> Unit = {},
    backSignal: Int = 0,
) {
    val prefs = LookoutApp.prefs
    prefs.observe()
    val ctx = LocalContext.current
    val colors = LocalPillColors.current
    val charging by LiveStore.charging.collectAsState()
    val media by LiveStore.media.collectAsState()
    val activities by LiveStore.activities.collectAsState()
    val peeks by LiveStore.peeks.collectAsState()
    val bt by LiveStore.bluetooth.collectAsState()
    val weather by LiveStore.weather.collectAsState()

    // ---- transient events (ringer, headphones, plug-in, Bluetooth)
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
    var mediaOpen by remember { mutableStateOf(false) }
    var docked by remember { mutableStateOf<String?>(null) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val m = media
    LaunchedEffect(m == null) {
        if (m == null) { settleJob?.cancel(); progress = 0f; mediaOpen = false; dragging = false; docked = null }
    }
    LaunchedEffect(m?.pkg) { if (m != null && docked != null && m.pkg != docked) docked = null }
    LaunchedEffect(docked, m?.playing) {
        if (docked != null && m?.playing == false) { delay(15 * 60_000L); docked = null }
    }

    // ---- island state
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    var headsUpKey by remember { mutableStateOf<String?>(null) }
    var minimizedKey by remember { mutableStateOf<String?>(null) }
    var quick by remember { mutableStateOf(false) }
    var replying by remember { mutableStateOf(false) }
    val seenPeeks = remember { HashSet<String>() }

    val mediaForSlot = m?.takeIf { (it.playing || it.pkg == docked) && prefs.live(LiveKind.MUSIC) }
    val peek = peeks.firstOrNull()
    val slots = buildSlots(activities.values, mediaForSlot, charging, bt, peek, weather)
    val sticky = slots.filter { it.kind.sticky }
    val primary: Slot? = slots.firstOrNull { it.key == selectedKey } ?: sticky.firstOrNull()
    val secondary: Slot? = sticky.firstOrNull { it.key != primary?.key }
    val notif = slots.firstOrNull { it is NotifSlot } as NotifSlot?

    // Heads-up: a new notification expands, then collapses to a dot.
    LaunchedEffect(peek?.key) {
        val k = peek?.key ?: return@LaunchedEffect
        if (!seenPeeks.add(k)) return@LaunchedEffect
        headsUpKey = k
        onHaptic()
        delay(prefs.headsUpMs.toLong())
        while (replying && (headsUpKey == k || expandedKey == k)) delay(500)
        if (headsUpKey == k) headsUpKey = null
    }
    // A ringing call or alarm opens itself.
    val ringing = activities.values.firstOrNull { it.ringing }
    LaunchedEffect(ringing?.key) { if (ringing != null) { expandedKey = ringing.key; quick = false } }
    // A newly started ongoing activity clears a stale minimise.
    LaunchedEffect(sticky.firstOrNull()?.key) { minimizedKey = null }

    val expandedSlot: Slot? = (expandedKey ?: headsUpKey)?.let { k -> slots.firstOrNull { it.key == k } }
    LaunchedEffect(expandedKey != null && expandedSlot == null) {
        if (expandedKey != null && expandedSlot == null) { expandedKey = null; replying = false }
    }
    val selectedGone = selectedKey != null && slots.none { it.key == selectedKey }
    LaunchedEffect(selectedGone) { if (selectedGone) selectedKey = null }

    val mediaMorph = m != null && (dragging || progress > 0f || mediaOpen)
    val minimized = primary != null && primary.key == minimizedKey
    val view = when {
        mediaMorph -> IslandView.MEDIA
        quick -> IslandView.QUICK
        expandedSlot != null && expandedSlot !is MediaSlot -> IslandView.EXPANDED
        event != null -> IslandView.EVENT
        primary != null && !minimized -> IslandView.COMPACT
        else -> IslandView.IDLE
    }
    LaunchedEffect(view) { onView(view) }
    LaunchedEffect(quick, replying) { onWantsFocus(quick || replying) }
    LaunchedEffect(mediaOpen) { onCardOpen(mediaOpen) }

    // ---- geometry
    val h = geo.hDp.coerceAtLeast(8f)
    val screenW = if (geo.screenWDp > 100f) geo.screenWDp else 400f
    val wide = maxOf(geo.wDp, minOf(screenW - 16f, 380f))
    val side = maxOf(h + 6f, 46f)
    val compactW = geo.wDp + side * 2
    val (tw, th) = when (view) {
        IslandView.IDLE -> geo.wDp to h
        IslandView.COMPACT, IslandView.MEDIA -> compactW to h
        IslandView.EVENT -> wide to h + if (event?.kind == LiveKind.CHARGING && charging != null) BODY_CHARGE else BODY_EVENT
        IslandView.EXPANDED -> wide to h + bodyFor(expandedSlot!!, replying)
        IslandView.QUICK -> wide to h + BODY_QUICK
    }
    val cardH = h + BODY_MEDIA
    val bubble = h * 0.92f
    val showSecondary = secondary != null && (view == IslandView.COMPACT || view == IslandView.IDLE)
    val showDot = notif != null && headsUpKey == null && expandedKey != notif.key &&
        (view == IslandView.COMPACT || view == IslandView.IDLE)
    val capW = if (mediaMorph) wide else tw
    val capH = if (mediaMorph) cardH else th
    val extra = if (showSecondary || showDot) (BUBBLE_GAP + bubble) * 2 else 0f
    LaunchedEffect(capW, capH, extra) { onSize(capW + extra, capH) }

    // ---- state changes
    fun settle(target: Float, velocity: Float = 0f, handOff: Boolean = true) {
        val from = progress
        val wasOpen = mediaOpen
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(from, target, velocity, spring(dampingRatio = 0.78f, stiffness = 380f)) { v, _ -> progress = v.coerceIn(0f, 1f) }
            progress = target
            mediaOpen = target >= 1f
            val info = LiveStore.media.value
            if (target <= 0f && info != null && (wasOpen || from > 0f)) {
                docked = info.pkg
                if (handOff) onMediaCollapsed(info)
            }
        }
    }
    fun collapseAll(handOff: Boolean) {
        quick = false; replying = false; expandedKey = null; headsUpKey = null; event = null
        if (mediaOpen || progress > 0f) settle(0f, handOff = handOff)
    }
    LaunchedEffect(visible) {
        if (!visible) {
            settleJob?.cancel(); progress = 0f; mediaOpen = false; dragging = false
            quick = false; replying = false; expandedKey = null; headsUpKey = null
        }
    }
    LaunchedEffect(backSignal) { if (backSignal > 0) collapseAll(handOff = false) }

    fun carousel(dir: Int) {
        if (slots.size < 2) return
        val cur = (if (view == IslandView.EXPANDED) expandedSlot else primary) ?: slots.first()
        val i = slots.indexOfFirst { it.key == cur.key }.coerceAtLeast(0)
        val next = slots[(i + dir).mod(slots.size)]
        onHaptic()
        selectedKey = next.key
        minimizedKey = null
        if (view == IslandView.EXPANDED) {
            headsUpKey = null
            if (next is MediaSlot) { expandedKey = null; settle(1f) } else expandedKey = next.key
        }
    }
    fun expand(s: Slot?) {
        if (s == null) return
        onHaptic()
        if (s is MediaSlot) settle(1f) else expandedKey = s.key
    }
    fun openSlotApp(s: Slot?) {
        when (s) {
            is ActSlot -> Actions.send(ctx, s.a.contentIntent)
            is NotifSlot -> { Actions.send(ctx, s.p.contentIntent); LiveStore.dismissPeek(s.key) }
            is MediaSlot -> onOpenSource(s.m)
            is WeatherSlot -> s.w.pkg?.let { pk ->
                ctx.packageManager.getLaunchIntentForPackage(pk)?.let { runCatching { ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            else -> Unit
        }
    }
    fun onCapsuleTap() {
        when (view) {
            IslandView.IDLE -> when {
                minimizedKey != null && primary != null -> { onHaptic(); minimizedKey = null }
                prefs.tapIdleSearch -> onTap()
            }
            IslandView.COMPACT -> expand(primary)
            IslandView.EVENT -> event = null
            IslandView.EXPANDED -> { onHaptic(); openSlotApp(expandedSlot); expandedKey = null; headsUpKey = null }
            IslandView.QUICK, IslandView.MEDIA -> Unit
        }
    }
    fun swipeUp() {
        onHaptic()
        when (view) {
            IslandView.QUICK -> quick = false
            IslandView.EXPANDED -> { replying = false; expandedKey = null; headsUpKey = null } // a notification becomes the dot
            IslandView.EVENT -> event = null
            IslandView.COMPACT -> minimizedKey = primary?.key
            else -> Unit
        }
    }
    fun swipeSide(dir: Int) {
        when (view) {
            IslandView.EVENT -> { onHaptic(); event = null }
            IslandView.QUICK -> { onHaptic(); quick = false }
            IslandView.EXPANDED -> {
                val s = expandedSlot
                if (s is NotifSlot) {
                    onHaptic(); replying = false; LiveStore.dismissPeek(s.key); headsUpKey = null; expandedKey = null
                } else carousel(dir)
            }
            else -> carousel(dir)
        }
    }

    // ---- motion
    val w by animateDpAsState(tw.dp, springy, label = "w")
    val hh by animateDpAsState(th.dp, springy, label = "h")
    val rounded = view == IslandView.IDLE || view == IslandView.COMPACT || view == IslandView.MEDIA
    val corner by animateDpAsState(if (rounded) (h / 2).dp else 32.dp, springy, label = "corner")
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "shown")
    val idleHidden = view == IslandView.IDLE && !prefs.pillIdleVisible && !guide && !showDot && !showSecondary
    val bg = if (idleHidden) Color.Transparent else colors.bg
    val p = if (m != null) progress else 0f
    val boxW = lerp(w, wide.dp, p)
    val boxH = lerp(hh, cardH.dp, p)
    val boxCorner = lerp(corner, 32.dp, p)

    val density = LocalDensity.current
    val travelPx = with(density) { (cardH - h).dp.toPx() }.coerceAtLeast(1f)
    val swipePx = with(density) { 36.dp.toPx() }
    val flickPx = 700f

    val capsuleGesture = Modifier.pointerInput(view, primary?.key, expandedSlot?.key, notif?.key, m != null, travelPx) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val slop = viewConfiguration.touchSlop
            val first = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var r = First.CANCEL
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (c.isConsumed) break
                    if (!c.pressed) { c.consume(); r = First.UP; break }
                    if ((c.position - down.position).getDistance() > slop) { r = First.MOVE; break }
                }
                r
            }
            if (first == First.UP) { onCapsuleTap(); return@awaitEachGesture }
            if (first == First.CANCEL) return@awaitEachGesture
            val long = first == null
            if (long) onHaptic()
            val canFollowMedia = LiveStore.media.value != null &&
                (view == IslandView.COMPACT || view == IslandView.IDLE || view == IslandView.EVENT)
            val vt = VelocityTracker()
            vt.addPosition(down.uptimeMillis, down.position)
            var last = down.position
            var mode = 0 // 0 undecided, 1 media card follows the finger, 2 swipe
            drag(down.id) { c ->
                last = c.position
                vt.addPosition(c.uptimeMillis, c.position)
                val d: Offset = last - down.position
                if (mode == 0 && (abs(d.x) > slop || abs(d.y) > slop)) {
                    mode = if (canFollowMedia && d.y > 0 && abs(d.y) >= abs(d.x)) 1 else 2
                }
                if (mode == 1) {
                    settleJob?.cancel(); dragging = true
                    progress = (d.y / travelPx).coerceIn(0f, 1f)
                }
                c.consume()
            }
            val v = vt.calculateVelocity()
            val total = last - down.position
            when {
                mode == 1 -> { dragging = false; settle(if (progress > 0.3f || v.y > 900f) 1f else 0f, v.y / travelPx) }
                long && mode == 0 -> { quick = true; expandedKey = null; headsUpKey = null; event = null }
                abs(total.x) > abs(total.y) && (abs(total.x) > swipePx || abs(v.x) > flickPx) -> swipeSide(if (total.x < 0) 1 else -1)
                total.y < -swipePx * 0.6f || v.y < -flickPx -> swipeUp()
                total.y > swipePx * 0.6f || v.y > flickPx -> when (view) {
                    IslandView.COMPACT -> expand(primary)
                    IslandView.IDLE -> if (notif != null) expand(notif)
                    else -> Unit
                }
            }
        }
    }
    // Open media card: drag it back up into the pill, or swipe up.
    val mediaCardGesture = Modifier.pointerInput(travelPx) {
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
        // Minimal side bubble: the second ongoing activity.
        if (showSecondary && secondary != null) {
            val sc = kindColor(secondary)
            Box(
                Modifier.align(Alignment.TopCenter)
                    .offset(x = (w.value / 2f + BUBBLE_GAP + bubble / 2f).dp)
                    .graphicsLayer { alpha = shown }
                    .size(bubble.dp)
                    .shadow(6.dp, CircleShape)
                    .clip(CircleShape)
                    .background(colors.bg)
                    .pointerInput(secondary.key) { detectTapGestures(onTap = { expand(secondary) }) },
                contentAlignment = Alignment.Center,
            ) {
                val art = (secondary as? MediaSlot)?.m?.art
                if (art != null) Image(art, null, Modifier.size((bubble - 8f).dp).clip(CircleShape), contentScale = ContentScale.Crop)
                else Box(Modifier.size((bubble * 0.36f).dp).clip(CircleShape).background(sc))
            }
        }
        // Collapse-to-dot after a notification's heads-up, in the app's colour.
        if (showDot && notif != null) {
            val dc = AppColors.of(notif.pkg)
            Box(
                Modifier.align(Alignment.TopCenter)
                    .offset(x = -(w.value / 2f + BUBBLE_GAP + bubble / 2f).dp)
                    .graphicsLayer { alpha = shown }
                    .size(bubble.dp)
                    .pointerInput(notif.key) { detectTapGestures(onTap = { expand(notif) }) },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size((bubble * 0.42f).dp).shadow(4.dp, CircleShape).clip(CircleShape).background(dc))
            }
        }
        // The capsule.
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
                .then(if (idleHidden) Modifier else Modifier.shadow(if (rounded && p == 0f) 8.dp else 16.dp, RoundedCornerShape(boxCorner),
                    ambientColor = Color.Black, spotColor = Color.Black))
                .clip(RoundedCornerShape(boxCorner))
                .background(bg)
                .then(if (guide) Modifier.border(2.dp, accentColor(AccentSlot.IDLE), RoundedCornerShape(boxCorner)) else Modifier)
                .then(if (mediaOpen) mediaCardGesture else capsuleGesture),
        ) {
            if (p < 0.5f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - p * 2f }) {
                    AnimatedContent(
                        targetState = Triple(view, if (view == IslandView.EXPANDED) expandedSlot?.key else primary?.key, event),
                        contentKey = { Triple(it.first, it.second, it.third?.title) },
                        transitionSpec = { (fadeIn(tween(220, 90)) + scaleIn(initialScale = 0.94f)) togetherWith fadeOut(tween(90)) },
                        label = "island",
                    ) { (v, key, ev) ->
                        val s = slots.firstOrNull { it.key == key }
                        when (v) {
                            IslandView.IDLE -> Box(Modifier.fillMaxSize())
                            IslandView.COMPACT, IslandView.MEDIA -> if (s != null) CompactContent(s, h) else Box(Modifier.fillMaxSize())
                            IslandView.EVENT -> {
                                val c = charging
                                if (ev != null && ev.kind == LiveKind.CHARGING && c != null) ChargeCard(c, h)
                                else if (ev != null) EventBody(h, ev)
                            }
                            IslandView.EXPANDED -> if (s != null) ExpandedCard(s, h, replying, { replying = it },
                                onDone = { expandedKey = null; headsUpKey = null }, onHaptic = onHaptic)
                            IslandView.QUICK -> QuickPanel(h, onHaptic)
                        }
                    }
                }
            }
            if (m != null && p > 0.25f) {
                Box(
                    Modifier
                        .wrapContentSize(Alignment.TopCenter, unbounded = true)
                        .requiredSize(wide.dp, cardH.dp)
                        .graphicsLayer { alpha = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f) },
                ) {
                    MediaCard(h, m, live = mediaOpen || p > 0.9f, onHaptic = onHaptic, onOpenSource = { onOpenSource(m) })
                }
            }
        }
    }
}
