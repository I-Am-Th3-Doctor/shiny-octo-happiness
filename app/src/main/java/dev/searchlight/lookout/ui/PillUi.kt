package dev.searchlight.lookout.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import dev.searchlight.lookout.data.observe
import dev.searchlight.lookout.live.Actions
import dev.searchlight.lookout.live.IslandKind
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.MediaInfo
import dev.searchlight.lookout.live.NotifPeek
import dev.searchlight.lookout.live.PillEvent
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.ui.island.ActSlot
import dev.searchlight.lookout.ui.island.AppColors
import dev.searchlight.lookout.ui.island.Art
import dev.searchlight.lookout.ui.island.BODY_MEDIA
import dev.searchlight.lookout.ui.island.ChargeSlot
import dev.searchlight.lookout.ui.island.CompactContent
import dev.searchlight.lookout.ui.island.DeviceSlot
import dev.searchlight.lookout.ui.island.EventCompact
import dev.searchlight.lookout.ui.island.ExpandedCard
import dev.searchlight.lookout.ui.island.MediaCard
import dev.searchlight.lookout.ui.island.MediaSlot
import dev.searchlight.lookout.ui.island.NotifSlot
import dev.searchlight.lookout.ui.island.Slot
import dev.searchlight.lookout.ui.island.StatusCard
import dev.searchlight.lookout.ui.island.WeatherSlot
import dev.searchlight.lookout.ui.island.bodyFor
import dev.searchlight.lookout.ui.island.buildSlots
import dev.searchlight.lookout.ui.island.kindColor
import dev.searchlight.lookout.ui.island.kindIcon
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

@Immutable
data class PillGeo(val wDp: Float, val hDp: Float, val screenWDp: Float, val screenHDp: Float = 800f)

/** What the island is showing right now. */
enum class IslandView { IDLE, MINIMAL, COMPACT, EVENT, EXPANDED, STATUS, MEDIA, UNDO }

private val springy = spring<Dp>(dampingRatio = 0.74f, stiffness = 420f)
private const val BUBBLE_GAP = 6f
/** A dismissed notification can be brought back for this long before it's cleared from the shade. */
private const val UNDO_MS = 1000L
/** The most carousel dots; past it, "3/12". */
private const val MAX_DOTS = 7

private enum class First { UP, MOVE, CANCEL }

/**
 * The Dynamic Island (ported from Searchlight's, drawn over other apps): a fixed Now Bar-style
 * capsule anchored on the camera cutout. Reactive only: it shows what's going on, never a grid
 * of buttons.
 *
 * - States: idle minimal → compact (the front of the queue) → expanded card (wraps its content,
 *   at most ~40% of the screen); a second activity rides beside it as a minimal side bubble.
 * - Queue: call > alarm > timer > recording > media > navigation > live > charging > Bluetooth >
 *   notification (each its own stop) > weather. Swipe sideways to turn the carousel (the next
 *   one peeks in; dots show where you are).
 * - Tap: idle → status card; compact → card; card → open the app. Long-press: the card.
 *   Swipe up: collapse. Swipe down on a compact notification, a long sideways swipe, or the
 *   card's ✕: dismiss (a notification is cleared from the shade for real, after a 1 s undo;
 *   ongoing things only shrink to the minimal pill). Drag down on media: the media card.
 *
 * Reports the size it wants via [onSize] so the window can grow before the spring starts and
 * shrink after it settles; the window hugs it so every other tap reaches the app below.
 */
@Composable
fun PillHost(
    geo: PillGeo,
    visible: Boolean,
    guide: Boolean,
    @Suppress("UNUSED_PARAMETER") onTap: () -> Unit,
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
    val base = LocalPillColors.current
    val charging by LiveStore.charging.collectAsState()
    val media by LiveStore.media.collectAsState()
    val activities by LiveStore.activities.collectAsState()
    val peeks by LiveStore.peeks.collectAsState()
    val headsUp by LiveStore.headsUp.collectAsState()
    val bt by LiveStore.bluetooth.collectAsState()
    val weather by LiveStore.weather.collectAsState()

    // ---- transient events (ringer, headphones, plug-in, a new track): at the pill's height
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
    /** The carousel's choice: in front while it's there and nothing more important has arrived. */
    var pinnedKey by remember { mutableStateOf<String?>(null) }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    var statusOpen by remember { mutableStateOf(false) }
    /** Swiped up (or ✕ on something ongoing): the minimal pill until something new arrives. */
    var collapsed by remember { mutableStateOf(false) }
    var replying by remember { mutableStateOf(false) }
    /** Put away in the island only (charging, weather, a Bluetooth device): never in the shade. */
    var hiddenKeys by remember { mutableStateOf(emptySet<String>()) }
    var undoing by remember { mutableStateOf<NotifPeek?>(null) }
    var undoJob by remember { mutableStateOf<Job?>(null) }
    var lastKeys by remember { mutableStateOf(emptySet<String>()) }

    val mediaForSlot = m?.takeIf { (it.playing || it.pkg == docked) && prefs.live(LiveKind.MUSIC) }
    val all = buildSlots(activities.values, mediaForSlot, charging, bt, peeks, weather)
    val slots = all.filter { it.key !in hiddenKeys && it.key != undoing?.key }
    val keys = slots.map { it.key }.toSet()
    // Something new arrived: the island comes back up from minimal; anything more important than
    // the carousel's choice takes the front.
    val arrived = keys - lastKeys
    val pinnedIdx = slots.indexOfFirst { it.key == pinnedKey }
    val overtaken = pinnedIdx > 0 && slots.subList(0, pinnedIdx).any { it.key in arrived }
    val frontIdx = if (pinnedIdx < 0 || overtaken) 0 else pinnedIdx
    LaunchedEffect(keys) {
        if (arrived.isNotEmpty()) collapsed = false
        if (overtaken) pinnedKey = null
        hiddenKeys = hiddenKeys.filter { k -> all.any { it.key == k } }.toSet()
        lastKeys = keys
    }
    val heads: Slot? = headsUp?.let { k -> slots.firstOrNull { it.key == k } }
    // The heads-up takes the front for its moment, whatever else is going on.
    val front: Slot? = heads ?: slots.getOrNull(frontIdx)
    val idx = front?.let { f -> slots.indexOfFirst { it.key == f.key } } ?: 0

    // Heads-up: shown for a few seconds, then it shrinks to its app icon and dot. Never cleared.
    LaunchedEffect(headsUp) {
        val k = headsUp ?: return@LaunchedEffect
        if (slots.none { it.key == k }) return@LaunchedEffect
        onHaptic()
        collapsed = false
        delay(prefs.headsUpMs.toLong())
        while (replying && expandedKey == k) delay(500)
        LiveStore.headsUpDone(k)
    }
    // A ringing call or alarm opens its card by itself.
    val ringing = activities.values.firstOrNull { it.ringing }
    LaunchedEffect(ringing?.key) { if (ringing != null) { expandedKey = ringing.key; statusOpen = false; collapsed = false } }

    val expandedSlot: Slot? = expandedKey?.let { k -> slots.firstOrNull { it.key == k } }
    LaunchedEffect(expandedKey != null && expandedSlot == null) {
        if (expandedKey != null && expandedSlot == null) { expandedKey = null; replying = false }
    }
    LaunchedEffect(front != null) { if (front != null) statusOpen = false }

    val mediaMorph = m != null && (dragging || progress > 0f || mediaOpen)
    val view = when {
        mediaMorph -> IslandView.MEDIA
        undoing != null -> IslandView.UNDO
        expandedSlot != null && expandedSlot !is MediaSlot -> IslandView.EXPANDED
        statusOpen && front == null -> IslandView.STATUS
        event != null && heads == null -> IslandView.EVENT
        front != null && collapsed -> IslandView.MINIMAL
        front != null -> IslandView.COMPACT
        else -> IslandView.IDLE
    }
    LaunchedEffect(view) { onView(view) }
    LaunchedEffect(replying) { onWantsFocus(replying) }
    LaunchedEffect(mediaOpen) { onCardOpen(mediaOpen) }

    // ---- geometry
    val density = LocalDensity.current
    val h = geo.hDp.coerceAtLeast(8f)
    val screenW = if (geo.screenWDp > 100f) geo.screenWDp else 400f
    val wide = maxOf(geo.wDp, minOf(screenW - 16f, 380f))
    val side = maxOf(h + 6f, 46f)
    val compactW = geo.wDp + side * 2
    /** Where words can start on the far side of the camera, inside a wide pill. */
    val gapDp = (geo.wDp + 8f)
    val cap = (geo.screenHDp * 0.40f).coerceAtLeast(h + 120f)
    // The expanded card wraps its content: measured, then capped (scrolls past the cap).
    var naturalKey by remember { mutableStateOf<String?>(null) }
    var naturalDp by remember { mutableFloatStateOf(0f) }
    val cardKey = when (view) { IslandView.EXPANDED -> expandedSlot?.key; IslandView.STATUS -> "status"; else -> null }
    val estimate = when (view) {
        IslandView.EXPANDED -> h + bodyFor(expandedSlot!!, replying)
        else -> h + 230f
    }
    val wrapH = if (naturalKey == cardKey && naturalDp > 0f) naturalDp else estimate
    val headsWide = view == IslandView.COMPACT && front is NotifSlot && front.key == headsUp
    val (tw, th) = when (view) {
        IslandView.IDLE, IslandView.MINIMAL -> geo.wDp to h
        IslandView.COMPACT -> (if (headsWide) wide else compactW) to h
        IslandView.MEDIA -> compactW to h
        IslandView.EVENT, IslandView.UNDO -> minOf(wide, compactW + 110f) to h
        IslandView.EXPANDED, IslandView.STATUS -> wide to wrapH.coerceIn(h + 48f, cap)
    }
    val overflow = (view == IslandView.EXPANDED || view == IslandView.STATUS) && wrapH > cap
    val cardH = h + BODY_MEDIA
    val bubble = h * 0.92f
    val secondary: Slot? = if (view == IslandView.COMPACT && slots.size > 1 && !headsWide) slots[(idx + 1).mod(slots.size)] else null
    val capW = if (mediaMorph) wide else tw
    val capH = if (mediaMorph) cardH else th
    val extra = if (secondary != null) (BUBBLE_GAP + bubble) * 2 else 0f
    LaunchedEffect(capW, capH, extra) { onSize(capW + extra, capH) }

    // ---- colours: an app's own background and text, else black and white
    val shownSlot = when (view) { IslandView.EXPANDED -> expandedSlot; IslandView.COMPACT, IslandView.MINIMAL -> front; else -> null }
    val appPair = AppColors.pair(shownSlot?.pkg)
    val colors = if (appPair != null) PillColors(appPair.first, appPair.second, appPair.second.copy(alpha = 0.72f)) else base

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
    fun commitUndo() {
        val u = undoing ?: return
        undoJob?.cancel()
        undoing = null
        LiveStore.dismiss(u, "island")
    }
    fun collapseAll(handOff: Boolean) {
        replying = false; expandedKey = null; statusOpen = false; event = null
        LiveStore.headsUpDone()
        if (mediaOpen || progress > 0f) settle(0f, handOff = handOff)
    }
    LaunchedEffect(visible) {
        if (!visible) {
            settleJob?.cancel(); progress = 0f; mediaOpen = false; dragging = false
            replying = false; expandedKey = null; statusOpen = false
            commitUndo()
        }
    }
    LaunchedEffect(backSignal) { if (backSignal > 0) collapseAll(handOff = false) }

    // Carousel: content follows the finger, the neighbour peeks in; on release the new one
    // slides in from the side it came from.
    var slideDx by remember { mutableFloatStateOf(0f) }
    val slideIn = remember { Animatable(0f) }
    var slideStep by remember { mutableIntStateOf(0) }

    fun turn(step: Int) {
        if (slots.size < 2) return
        val next = slots[(idx + step).mod(slots.size)]
        onHaptic()
        if (heads != null) LiveStore.headsUpDone()
        pinnedKey = next.key
        collapsed = false
        if (view == IslandView.EXPANDED) {
            replying = false
            // Open stays open: the next one's full card (media: its own card).
            if (next is MediaSlot) { expandedKey = null; settle(1f) } else expandedKey = next.key
        }
        slideStep = step
        scope.launch { slideIn.snapTo(1f); slideIn.animateTo(0f, tween(200)) }
    }
    fun expand(s: Slot?) {
        if (s == null) return
        onHaptic()
        collapsed = false
        pinnedKey = s.key
        if (s.key == headsUp) LiveStore.headsUpDone()
        if (s is MediaSlot) settle(1f) else expandedKey = s.key
    }
    /**
     * Dismissed (✕, a swipe down on a notification, a long sideways swipe). A notification is
     * cleared from the shade for real once the undo moment passes; one that can't be cleared only
     * leaves the island. Calls, media, timers, alarms, directions and live updates are never
     * cancelled: the island shrinks to the minimal pill. Then the next thing (or idle).
     */
    fun dismiss(s: Slot?, why: String) {
        s ?: return
        onHaptic()
        replying = false
        expandedKey = null
        when (s) {
            is NotifSlot -> {
                commitUndo()
                if (!s.p.clearable) { LiveStore.dismiss(s.p, why); return }
                undoing = s.p
                Diag.info("Island dismiss ($why): ${s.p.pkg}, clearing after the undo moment")
                undoJob = scope.launch { delay(UNDO_MS); commitUndo() }
            }
            is ChargeSlot, is WeatherSlot, is DeviceSlot -> hiddenKeys = hiddenKeys + s.key
            else -> collapsed = true // still going: the minimal pill
        }
        if (pinnedKey == s.key) pinnedKey = null
    }
    fun undo() {
        val u = undoing ?: return
        onHaptic()
        undoJob?.cancel()
        undoing = null
        pinnedKey = u.key
        Diag.info("Island dismiss undone: ${u.pkg}")
    }
    fun openSlotApp(s: Slot?) {
        when (s) {
            is ActSlot -> Actions.send(ctx, s.a.contentIntent)
            // Opening never clears it: only an explicit dismiss does (the app may clear it once read).
            is NotifSlot -> { Actions.send(ctx, s.p.contentIntent); LiveStore.headsUpDone(s.key) }
            is MediaSlot -> onOpenSource(s.m)
            is WeatherSlot -> s.w.pkg?.let { pk ->
                ctx.packageManager.getLaunchIntentForPackage(pk)?.let { runCatching { ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            is ChargeSlot -> runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            is DeviceSlot -> runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            else -> Unit
        }
    }
    fun onCapsuleTap() {
        when (view) {
            IslandView.UNDO -> undo()
            IslandView.IDLE -> { onHaptic(); statusOpen = true }
            IslandView.STATUS -> { onHaptic(); statusOpen = false }
            IslandView.MINIMAL -> { onHaptic(); collapsed = false }
            IslandView.COMPACT -> expand(front)
            IslandView.EVENT -> event = null
            IslandView.EXPANDED -> {
                onHaptic()
                val s = expandedSlot
                // The weather card is read-only: a tap puts it away.
                if (s !is WeatherSlot) openSlotApp(s)
                expandedKey = null; replying = false
            }
            IslandView.MEDIA -> Unit
        }
    }
    fun onLongPress() {
        when (view) {
            IslandView.IDLE -> statusOpen = true
            IslandView.MINIMAL, IslandView.COMPACT -> expand(front)
            IslandView.EVENT -> { event = null; if (front != null) expand(front) else statusOpen = true }
            else -> Unit
        }
    }
    fun swipeUp() {
        onHaptic()
        when (view) {
            IslandView.EXPANDED -> { replying = false; expandedKey = null } // a notification becomes its icon and dot
            IslandView.STATUS -> statusOpen = false
            IslandView.EVENT -> event = null
            IslandView.COMPACT -> if (heads != null) LiveStore.headsUpDone() else collapsed = true
            IslandView.UNDO -> commitUndo()
            else -> Unit
        }
    }

    // ---- motion
    val w by animateDpAsState(tw.dp, springy, label = "w")
    val hh by animateDpAsState(th.dp, springy, label = "h")
    val rounded = view != IslandView.EXPANDED && view != IslandView.STATUS
    val corner by animateDpAsState(if (rounded) (h / 2).dp else 30.dp, springy, label = "corner")
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "shown")
    val idleHidden = view == IslandView.IDLE && !prefs.pillIdleVisible && !guide
    val bg = if (idleHidden) Color.Transparent else colors.bg
    val p = if (m != null) progress else 0f
    val boxW = lerp(w, wide.dp, p)
    val boxH = lerp(hh, cardH.dp, p)
    val boxCorner = lerp(corner, 30.dp, p)

    val travelPx = with(density) { (cardH - h).dp.toPx() }.coerceAtLeast(1f)
    val swipePx = with(density) { 28.dp.toPx() }
    val longSwipePx = with(density) { maxOf(140f, tw * 0.55f).dp.toPx() }
    val downDismissPx = with(density) { 44.dp.toPx() }
    val flickDownPx = with(density) { 20.dp.toPx() }
    val flickV = with(density) { 700.dp.toPx() }

    val capsuleGesture = Modifier.pointerInput(view, front?.key, expandedSlot?.key, slots.size, m != null, travelPx, tw) {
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
            val notifFront = view == IslandView.COMPACT && front is NotifSlot
            val canFollowMedia = LiveStore.media.value != null && !notifFront &&
                (view == IslandView.COMPACT || view == IslandView.IDLE || view == IslandView.MINIMAL || view == IslandView.EVENT)
            val vt = VelocityTracker()
            vt.addPosition(down.uptimeMillis, down.position)
            var last = down.position
            var mode = 0 // 0 undecided, 1 media card follows the finger, 2 sideways, 3 vertical
            drag(down.id) { c ->
                last = c.position
                vt.addPosition(c.uptimeMillis, c.position)
                val d: Offset = last - down.position
                if (mode == 0 && (abs(d.x) > slop || abs(d.y) > slop)) {
                    mode = when {
                        abs(d.x) > abs(d.y) -> 2
                        canFollowMedia && d.y > 0 -> 1
                        else -> 3
                    }
                }
                when (mode) {
                    1 -> { settleJob?.cancel(); dragging = true; progress = (d.y / travelPx).coerceIn(0f, 1f) }
                    2 -> slideDx = d.x
                }
                c.consume()
            }
            val v = vt.calculateVelocity()
            val total = last - down.position
            slideDx = 0f
            when {
                mode == 1 -> { dragging = false; settle(if (progress > 0.3f || v.y > 900f) 1f else 0f, v.y / travelPx) }
                long && mode == 0 -> onLongPress()
                mode == 2 && abs(total.x) > longSwipePx && (view == IslandView.COMPACT || view == IslandView.EXPANDED || view == IslandView.MINIMAL) ->
                    dismiss(if (view == IslandView.EXPANDED) expandedSlot else front, "long swipe")
                mode == 2 && (abs(total.x) > swipePx || abs(v.x) > flickV) -> when (view) {
                    IslandView.EVENT -> { onHaptic(); event = null }
                    IslandView.UNDO -> Unit
                    else -> turn(if (total.x < 0) 1 else -1)
                }
                mode == 3 && (total.y < -swipePx || v.y < -flickV) -> swipeUp()
                mode == 3 && total.y > 0 && notifFront &&
                    (total.y > downDismissPx || (total.y > flickDownPx && v.y > flickV)) -> dismiss(front, "swipe down")
                mode == 3 && total.y > swipePx && !notifFront -> when (view) {
                    IslandView.COMPACT, IslandView.MINIMAL -> expand(front)
                    IslandView.IDLE -> statusOpen = true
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
                val vy = vt.calculateVelocity().y
                settle(if (vy < -700f || progress < 0.7f) 0f else 1f, vy / travelPx)
            },
            onDragCancel = { dragging = false; settle(if (progress < 0.7f) 0f else 1f) },
        )
    }

    val slideFrac = with(density) { (abs(slideDx) / (tw.dp.toPx() * 0.5f)).coerceIn(0f, 1f) }
    val peekSlot: Slot? = if (slideDx != 0f && slots.size > 1) slots[(idx + if (slideDx < 0) 1 else -1).mod(slots.size)] else null
    val stepPx = with(density) { 28.dp.toPx() }

    CompositionLocalProvider(LocalPillColors provides colors) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            // Minimal side bubble: the next activity. Tap: bring it to the front.
            if (secondary != null) {
                val sc = kindColor(secondary)
                Box(
                    Modifier.align(Alignment.TopCenter)
                        .offset(x = (w.value / 2f + BUBBLE_GAP + bubble / 2f).dp)
                        .graphicsLayer { alpha = shown }
                        .size(bubble.dp)
                        .shadow(5.dp, CircleShape)
                        .clip(CircleShape)
                        .background(base.bg)
                        .pointerInput(secondary.key) { detectTapGestures(onTap = { onHaptic(); pinnedKey = secondary.key; collapsed = false }) },
                    contentAlignment = Alignment.Center,
                ) {
                    SlotGlyph(secondary, (bubble - 10f).dp, sc)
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
                    .then(if (idleHidden) Modifier else Modifier.shadow(if (rounded && p == 0f) 4.dp else 10.dp, RoundedCornerShape(boxCorner),
                        ambientColor = Color.Black, spotColor = Color.Black))
                    .clip(RoundedCornerShape(boxCorner))
                    .background(bg)
                    .then(if (guide) Modifier.border(2.dp, accentColor(AccentSlot.IDLE), RoundedCornerShape(boxCorner)) else Modifier)
                    .then(if (mediaOpen) mediaCardGesture else capsuleGesture),
            ) {
                if (p < 0.5f) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        alpha = (1f - p * 2f) * (1f - 0.8f * slideFrac) * (1f - slideIn.value)
                        translationX = slideDx * 0.5f + slideStep * stepPx * slideIn.value
                    }) {
                        AnimatedContent(
                            targetState = Triple(view, if (view == IslandView.EXPANDED) expandedSlot?.key else front?.key, event),
                            contentKey = { Triple(it.first, it.second, it.third?.title) },
                            transitionSpec = { (fadeIn(tween(220, 90)) + scaleIn(initialScale = 0.94f)) togetherWith fadeOut(tween(90)) },
                            label = "island",
                        ) { (v, key, ev) ->
                            val s = slots.firstOrNull { it.key == key }
                            when (v) {
                                IslandView.IDLE -> Box(Modifier.fillMaxSize())
                                IslandView.MINIMAL -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                                    // Something's still going on: a dot in its colour.
                                    if (s != null) Box(Modifier.padding(end = 10.dp).size(6.dp).clip(CircleShape).background(kindColor(s)))
                                }
                                IslandView.COMPACT, IslandView.MEDIA ->
                                    if (s != null) CompactContent(s, h, headsUp = s.key == headsUp, gapDp = gapDp) else Box(Modifier.fillMaxSize())
                                IslandView.EVENT -> if (ev != null) EventCompact(h, ev, gapDp, charging)
                                IslandView.UNDO -> UndoContent(undoing, h, gapDp)
                                IslandView.EXPANDED, IslandView.STATUS -> {
                                    val scroll = rememberScrollState()
                                    Box(Modifier.fillMaxSize().verticalScroll(scroll, enabled = overflow)) {
                                        Box(Modifier.fillMaxWidth().onSizeChanged { sz ->
                                            naturalKey = if (v == IslandView.STATUS) "status" else key
                                            naturalDp = sz.height / density.density
                                        }) {
                                            if (v == IslandView.STATUS) StatusCard(h)
                                            else if (s != null) ExpandedCard(s, h, replying, { replying = it },
                                                onDone = { expandedKey = null; replying = false }, onHaptic = onHaptic)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // The neighbour peeking in at the edge while the finger drags sideways.
                    if (peekSlot != null) {
                        Box(
                            Modifier.align(if (slideDx < 0) Alignment.CenterEnd else Alignment.CenterStart)
                                .padding(horizontal = 10.dp)
                                .graphicsLayer {
                                    alpha = slideFrac
                                    translationX = (if (slideDx < 0) 1 else -1) * stepPx * (1f - slideFrac)
                                },
                        ) { PeekLabel(peekSlot, h) }
                    }
                    // ✕ on the expanded card: dismiss for real (ongoing things: shrink to minimal).
                    if (view == IslandView.EXPANDED && expandedSlot != null) {
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(top = ((h - 28f) / 2f).coerceAtLeast(4f).dp, end = 10.dp)
                                .size(28.dp).clip(CircleShape).background(colors.sub.copy(alpha = 0.22f))
                                .pointerInput(expandedSlot.key) { detectTapGestures(onTap = { dismiss(expandedSlot, "✕") }) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, "Dismiss", tint = colors.fg, modifier = Modifier.size(16.dp)) }
                    }
                    // Carousel position: dots (or "3/12").
                    if (slots.size > 1 && (view == IslandView.COMPACT || view == IslandView.EXPANDED)) {
                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (view == IslandView.EXPANDED) 5.dp else 1.5.dp)) {
                            Dots(idx, slots.size, colors.fg)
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
                        // ✕: media keeps playing (never stopped or cancelled); the island shrinks to minimal.
                        if (mediaOpen) Box(
                            Modifier.align(Alignment.TopEnd).padding(top = ((h - 28f) / 2f).coerceAtLeast(4f).dp, end = 10.dp)
                                .size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
                                .pointerInput(Unit) { detectTapGestures(onTap = { onHaptic(); collapsed = true; settle(0f, handOff = false) }) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, "Dismiss", tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Dots(index: Int, count: Int, ink: Color) {
    if (count > MAX_DOTS) {
        Text("${index + 1}/$count", color = ink.copy(alpha = 0.7f), fontSize = 8.sp, fontWeight = FontWeight.SemiBold)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in 0 until count) {
            Box(Modifier.size(3.5.dp).clip(CircleShape).background(if (i == index) ink else ink.copy(alpha = 0.35f)))
        }
    }
}

/** A slot's picture: artwork, a caller photo, the app's icon, or the kind's glyph. */
@Composable
private fun SlotGlyph(s: Slot, size: Dp, tint: Color) {
    when {
        s is MediaSlot -> Art(s.m.art, size, size / 2)
        s is NotifSlot -> {
            val icon = remember(s.pkg) { LookoutApp.apps.packageIcon(s.p.pkg) }
            if (icon != null) Image(icon, null, Modifier.size(size).clip(CircleShape)) else Box(Modifier.size(size * 0.5f).clip(CircleShape).background(tint))
        }
        s is ActSlot && s.a.image != null && (s.kind == IslandKind.CALL) ->
            Image(s.a.image, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
        else -> Icon(kindIcon(s.kind), null, tint = tint, modifier = Modifier.size(size * 0.8f))
    }
}

/** A neighbour on the carousel, as it peeks in: its picture and a few words. */
@Composable
private fun PeekLabel(s: Slot, h: Float) {
    val colors = LocalPillColors.current
    val words = when (s) {
        is MediaSlot -> s.m.title
        is NotifSlot -> s.p.title
        is ActSlot -> s.a.title
        is ChargeSlot -> "${s.c.level}%"
        is DeviceSlot -> s.d.name
        is WeatherSlot -> s.w.tempC?.let { "$it°" } ?: "Weather"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SlotGlyph(s, (h - 14f).coerceIn(14f, 22f).dp, kindColor(s))
        Spacer(Modifier.width(6.dp))
        Text(words, color = colors.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(120.dp))
    }
}

/** "Dismissed · Undo", for a moment after a notification is dismissed. Tap: undo. */
@Composable
private fun UndoContent(p: NotifPeek?, h: Float, gapDp: Float) {
    val colors = LocalPillColors.current
    val icon = remember(p?.pkg) { p?.pkg?.let { LookoutApp.apps.packageIcon(it) } }
    Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val sz = (h - 12f).coerceIn(14f, 22f).dp
        if (icon != null) Image(icon, null, Modifier.size(sz).clip(CircleShape))
        Spacer(Modifier.width(gapDp.dp))
        Text("Dismissed", color = colors.sub, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Text("Undo", color = accentColor(AccentSlot.NOTIFY), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
