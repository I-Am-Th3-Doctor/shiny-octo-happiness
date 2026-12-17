package dev.searchlight.lookout.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.Attire
import dev.searchlight.lookout.data.WeatherMode
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.Weather
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.system.Trigger
import dev.searchlight.lookout.system.Triggers
import dev.searchlight.lookout.ui.Juice
import dev.searchlight.lookout.ui.JuiceLook
import dev.searchlight.lookout.ui.LookoutTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Tap = toggle search. Long-press then drag = move; release snaps to the nearest edge. */
@SuppressLint("ViewConstructor")
class DragFrame(
    ctx: Context,
    private val onDown: () -> Unit = {},
    private val onTap: () -> Unit,
    private val onLift: () -> Unit,
    private val onDrag: (Float, Float) -> Unit,
    private val onDrop: () -> Unit,
) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var lifted = false
    private val longPress = Runnable { lifted = true; onLift() }

    /** For Setup & diagnostics: when the window last drew and last received a touch. */
    var lastDrawAt = 0L
        private set
    var lastTouchAt = 0L
        private set
    var lastTapAt = 0L
        private set

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        lastDrawAt = System.currentTimeMillis()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchAt = System.currentTimeMillis()
                downX = ev.rawX; downY = ev.rawY; lastX = downX; lastY = downY
                moved = false; lifted = false
                onDown()
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (!lifted) {
                    if (hypot(ev.rawX - downX, ev.rawY - downY) > slop) { moved = true; removeCallbacks(longPress) }
                } else {
                    onDrag(ev.rawX - lastX, ev.rawY - lastY)
                    lastX = ev.rawX; lastY = ev.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (lifted) onDrop() else if (!moved) { lastTapAt = System.currentTimeMillis(); performClick(); onTap() }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (lifted) onDrop()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** A snapshot of Juice's window for Setup & diagnostics. */
data class JuiceStatus(
    val attached: Boolean,
    val windowType: String,
    val shown: Boolean,
    val hiddenBecause: List<String>,
    val forced: Boolean,
    val x: Int, val y: Int, val size: Int,
    val screenW: Int, val screenH: Int,
    val screenSource: String,
    val onScreenX: Int?, val onScreenY: Int?,
    val laidOutW: Int, val laidOutH: Int,
    val lastDrawAt: Long, val lastTouchAt: Long, val lastTapAt: Long,
    val character: String = "",
    val visibleW: Int = 0,
    val peekPx: Int = 0,
    val resting: Boolean = false,
    val onRight: Boolean = false,
    val screen: String = "",
    val displayId: Int = 0,
    /** Every hide rule, active or not, with the live signal behind it. */
    val rules: List<HideRule> = emptyList(),
    val hiddenSince: Long = 0L,
    /** Recent show/hide changes, newest last: time and reason. */
    val history: List<Pair<Long, String>> = emptyList(),
    val storedSide: String = "",
    val storedY: Int = 0,
    val restAlpha: Float = 1f,
    val windowAlpha: Float = 1f,
) {
    /** True when the laid-out window overlaps the screen by at least half of Juice. */
    val visibleOnScreen: Boolean? get() {
        val ox = onScreenX ?: return null
        val oy = onScreenY ?: return null
        if (laidOutW <= 0 || laidOutH <= 0) return false
        val ix = minOf(ox + laidOutW, screenW) - maxOf(ox, 0)
        val iy = minOf(oy + laidOutH, screenH) - maxOf(oy, 0)
        return ix > 0 && iy > 0 && ix * iy * 2 >= laidOutW * laidOutH
    }
}

data class HideRule(val name: String, val active: Boolean, val detail: String, val live: Boolean = false)

class JuiceWindow(private val svc: OverlayService) {
    private companion object { const val REST_MS = 1800L }
    private val owner = OverlayOwner()
    private val compose = ComposeView(svc)
    private val root = DragFrame(svc, onDown = ::wake, onTap = ::tapped, onLift = ::lift, onDrag = ::dragBy, onDrop = ::drop)
    /** Bumped on each counted tap: the bubble gives a little hop so you can see the tap was taken. */
    private val hint = MutableStateFlow(0)
    /** True from the first tap until the tap window closes: the lantern (or lamp) is turned up. */
    private val lit = MutableStateFlow(false)
    /** Lantern swing target (degrees) while dragging; springs back to 0 with a little sway. */
    private val swing = MutableStateFlow(0f)
    private val swingSettle = Runnable { swing.value = 0f }
    /** Bumped when the bubble lands on an edge: a small squash. */
    private val squash = MutableStateFlow(0)
    private var dnd = false
    private val dndReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { readDnd(); recompute() }
    }
    /** False once the bubble has been left alone: it fades to the rest opacity and tucks into the edge. */
    private val awake = MutableStateFlow(true)
    private val rest = Runnable { awake.value = false; recompute() }
    private val unlight = Runnable { lit.value = false }
    private var onRight = false
    private var visibleW = 0
    private var taps = 0
    private val resolveTaps = Runnable { resolve() }
    // No FLAG_LAYOUT_NO_LIMITS: if our idea of the screen size is stale (fold/unfold, cover vs.
    // inner screen), the window manager clamps Juice back onto the screen instead of letting him
    // sit off the edge, which looked like "Juice isn't drawing" while the cutout-anchored pill was fine.
    private val params = overlayParams(focusable = false).apply {
        flags = flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv()
    }
    private val jobs = mutableListOf<kotlinx.coroutines.Job>()
    private var hiddenBecause: List<String> = emptyList()
    private var rules: List<HideRule> = emptyList()
    private var hiddenSince = 0L
    private val history = ArrayDeque<Pair<Long, String>>()
    private var forceUntil = 0L
    private var screenSource = "service metrics"
    private var screenW = 0
    private var screenH = 0
    private val look = MutableStateFlow(JuiceLook())
    private val visible = MutableStateFlow(true)
    private var dragging = false
    private var attached = false
    private var sizePx = 0
    private var snap: ValueAnimator? = null
    private val prefs get() = LookoutApp.prefs

    fun attach() {
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.clipChildren = true
        owner.start(root)
        // The pill window reports the keyboard too, but the bubble may be the only window shown.
        root.setOnApplyWindowInsetsListener { _, insets ->
            runCatching { svc.reportInsets("bubble", insets) }
            insets
        }
        compose.setContent {
            LookoutTheme {
                val l by look.collectAsState()
                val v by visible.collectAsState()
                val shown by animateFloatAsState(if (v) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 400f), label = "juice")
                val h by hint.collectAsState()
                val on by lit.collectAsState()
                val wake by awake.collectAsState()
                // Instant on the first tap (60 ms up), slow fade back after the tap window.
                val flash by androidx.compose.animation.core.animateFloatAsState(
                    if (on) 1f else 0f,
                    if (on) androidx.compose.animation.core.tween(60) else androidx.compose.animation.core.tween(380),
                    label = "flash",
                )
                val restAlpha = prefs.bubbleRestAlpha.coerceIn(0.2f, 1f)
                val alpha by androidx.compose.animation.core.animateFloatAsState(
                    if (wake || l.glow) 1f else restAlpha, androidx.compose.animation.core.tween(if (wake) 90 else 600), label = "rest",
                )
                val sw by swing.collectAsState()
                val sq by squash.collectAsState()
                val swingA = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
                androidx.compose.runtime.LaunchedEffect(sw) {
                    // Underdamped: the lantern sways past and settles, like it's hanging.
                    swingA.animateTo(sw, spring(dampingRatio = 0.28f, stiffness = 120f))
                }
                val squashA = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
                androidx.compose.runtime.LaunchedEffect(sq) {
                    if (sq > 0) { squashA.snapTo(1f); squashA.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 600f)) }
                }
                val hop = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
                androidx.compose.runtime.LaunchedEffect(h) {
                    if (h > 0) { hop.snapTo(1f); hop.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 700f)) }
                }
                Juice(l, Modifier.fillMaxSize().graphicsLayer {
                    this.alpha = shown.coerceIn(0f, 1f) * alpha
                    val q = squashA.value
                    // landing on the edge squashes against it: narrower, a touch taller
                    scaleX = shown * (1f + 0.10f * hop.value - 0.12f * q); scaleY = shown * (1f - 0.08f * hop.value + 0.08f * q)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (onRight) 1f else 0f, 0.5f)
                }, flash = flash, swing = swingA.value)
            }
        }
        scheduleRest()
        recompute()
        try {
            svc.addOverlayWindow(root, params)
        } catch (t: Throwable) {
            owner.destroy()
            throw t
        }
        attached = true
        listOf(svc.env, prefs.version, LiveStore.media, LiveStore.headphones, LiveStore.weather).forEach { f ->
            jobs += svc.scope.launch { f.collect { recompute() } }
        }
        jobs += svc.scope.launch { while (true) { delay(60_000); recompute() } }
        readDnd()
        runCatching {
            svc.registerReceiver(dndReceiver, android.content.IntentFilter(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED),
                android.content.Context.RECEIVER_NOT_EXPORTED)
        }.onFailure { Diag.error("DND receiver", it) }
        // Once the window has a real display, re-place against the display's live size.
        root.post { recompute() }
    }

    /**
     * A tap on Juice. With the top-six gesture off: search at once. Otherwise taps are counted
     * within a short window (default 280 ms): one tap opens search when the window closes,
     * the chosen count (double or triple) opens the top six straight away. In triple-tap mode a
     * double tap does nothing. Each counted tap makes Juice hop, so the short wait is visible.
     */
    private fun readDnd() {
        dnd = runCatching {
            svc.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter >
                android.app.NotificationManager.INTERRUPTION_FILTER_ALL
        }.getOrDefault(false)
    }

    /** Search peels open out of the bubble itself. */
    private fun bubbleAnchor(): dev.searchlight.lookout.ui.PillAnchor {
        val d = svc.env.value.density
        val owl = prefs.bubbleCharacter == dev.searchlight.lookout.data.BubbleCharacter.OWL
        return dev.searchlight.lookout.ui.PillAnchor((params.x + visibleW / 2f) / d, params.y / d, visibleW / d, sizePx / d,
            startColor = if (owl) (dev.searchlight.lookout.ui.OwlPalette.of(prefs.owlColorway).body.toArgb().toLong() and 0xFFFFFFFFL) else 0xFFF2A900,
            source = dev.searchlight.lookout.ui.AnchorSource.BUBBLE)
    }

    fun insetsNow(): android.view.WindowInsets? = root.rootWindowInsets

    /** Hidden by a rule whose signal can go stale (full-screen, keyboard, lock): worth re-checking. */
    fun hiddenByLiveRule(): Boolean = rules.any { it.active && it.live }

    /**
     * Which screen's stored position applies: decided from the display the bubble's window is
     * actually on (the same measurement used to place it), so dragging, placing and force-show
     * all read and write one position per screen.
     */
    private fun screenOf(b: android.graphics.Rect, density: Float): dev.searchlight.lookout.data.ScreenKind =
        if (minOf(b.width(), b.height()) / density >= 600f) dev.searchlight.lookout.data.ScreenKind.INNER else dev.searchlight.lookout.data.ScreenKind.COVER
    private fun screenNow() = svc.env.value.let { screenOf(liveBounds(it), it.density) }

    /** The bubble's anchor if it's on screen now, for triggers that have no tap point of their own. */
    fun anchorIfShown(): dev.searchlight.lookout.ui.PillAnchor? = if (attached && visible.value) bubbleAnchor() else null

    private fun tapped() {
        wake()
        val need = prefs.topSixGesture.taps
        if (need == 0) {
            flashBriefly()
            Triggers.fired(Trigger.BUBBLE, "single tap", "search")
            Triggers.result(Trigger.BUBBLE, svc.toggleSearch(bubbleAnchor())); return
        }
        root.removeCallbacks(resolveTaps)
        root.removeCallbacks(unlight)
        taps++
        hint.value++
        lit.value = true // immediate feedback on the very first tap, before the window closes
        if (taps >= need) {
            taps = 0
            root.postDelayed(unlight, 120)
            Triggers.fired(Trigger.BUBBLE, if (need == 2) "double tap" else "triple tap", "top six")
            Triggers.result(Trigger.BUBBLE, svc.toggleTopSix(bubbleAnchor()))
            return
        }
        root.postDelayed(resolveTaps, prefs.tapWindowMs.toLong().coerceIn(150L, 500L))
    }

    private fun resolve() {
        val n = taps
        taps = 0
        lit.value = false
        if (n == 1) { Triggers.fired(Trigger.BUBBLE, "single tap", "search"); Triggers.result(Trigger.BUBBLE, svc.toggleSearch(bubbleAnchor())) }
        else if (n == 2) Triggers.fired(Trigger.BUBBLE, "double tap", "nothing (triple-tap mode)")
    }

    private fun flashBriefly() {
        lit.value = true
        root.removeCallbacks(unlight)
        root.postDelayed(unlight, 160)
    }

    /** A touch: full opacity, slide fully out of the edge, and restart the rest timer. */
    private fun wake() {
        val was = awake.value
        awake.value = true
        scheduleRest()
        if (!was) recompute()
    }

    private fun scheduleRest() {
        root.removeCallbacks(rest)
        root.postDelayed(rest, REST_MS)
    }

    /** Ignore hide rules for a while, so Juice can be tested over other apps from Setup. */
    fun forceShow(ms: Long) {
        forceUntil = System.currentTimeMillis() + ms
        recompute()
        jobs += svc.scope.launch { delay(ms + 50); recompute() }
    }

    fun resetPosition() {
        prefs.resetJuice(screenNow())
        recompute()
    }

    fun status(): JuiceStatus {
        val loc = IntArray(2)
        val laid = root.isAttachedToWindow
        if (laid) root.getLocationOnScreen(loc)
        return JuiceStatus(
            attached = attached && laid,
            windowType = when (params.type) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY -> "accessibility overlay"
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY -> "app overlay"
                else -> params.type.toString()
            },
            shown = visible.value,
            hiddenBecause = hiddenBecause,
            forced = System.currentTimeMillis() < forceUntil,
            x = params.x, y = params.y, size = sizePx,
            screenW = screenW, screenH = screenH, screenSource = screenSource,
            onScreenX = if (laid) loc[0] else null, onScreenY = if (laid) loc[1] else null,
            laidOutW = root.width, laidOutH = root.height,
            lastDrawAt = root.lastDrawAt, lastTouchAt = root.lastTouchAt, lastTapAt = root.lastTapAt,
            character = prefs.bubbleCharacter.title,
            visibleW = visibleW, peekPx = sizePx - visibleW, resting = !awake.value,
            onRight = onRight, screen = screenNow().title,
            displayId = root.display?.displayId ?: svc.env.value.displayId,
            rules = rules, hiddenSince = hiddenSince, history = history.toList(),
            storedSide = if (prefs.juiceRight(screenNow())) "right" else "left",
            storedY = (prefs.juiceY(screenNow()) * 100).roundToInt(),
            restAlpha = prefs.bubbleRestAlpha, windowAlpha = params.alpha,
        )
    }

    private fun recompute() {
        val e = svc.env.value
        val p = prefs
        val fg = e.foregroundPkg
        val fullscreen = p.bubbleHideFullscreen && !e.statusBarVisible && !e.searchOpen
        val game = p.bubbleHideGames && LookoutApp.apps.isGame(fg) && !e.searchOpen
        val keyboard = p.bubbleHideKeyboard && e.imeVisible && !e.searchOpen
        val listed = fg in p.hiddenPkgs && !e.searchOpen
        val app = fg?.let { LookoutApp.apps.packageLabel(it) } ?: "unknown app"
        rules = listOf(
            HideRule("Bubble switched on", !p.juiceEnabled, if (p.juiceEnabled) "on" else "off in Bubble & summon › Show the bubble"),
            HideRule("Lookout paused", e.paused, if (e.paused) "paused (Pause 1 hour)" else "not paused"),
            HideRule("Phone locked", e.locked, if (e.locked) "keyguard reports locked" else "unlocked", live = true),
            HideRule("Landscape", e.landscape && p.hideJuiceLandscape, "screen ${if (e.landscape) "landscape" else "portrait"}, rule ${if (p.hideJuiceLandscape) "on" else "off"}"),
            HideRule("Full-screen app", fullscreen, "status bar ${if (e.statusBarVisible) "shown" else "hidden"} over $app, rule ${if (p.bubbleHideFullscreen) "on" else "off"}", live = true),
            HideRule("Game", game, "$app ${if (LookoutApp.apps.isGame(fg)) "is" else "isn't"} tagged as a game, rule ${if (p.bubbleHideGames) "on" else "off"}"),
            HideRule("Keyboard", keyboard, "keyboard ${if (e.imeVisible) "up" else "down"}, rule ${if (p.bubbleHideKeyboard) "on" else "off"}", live = true),
            HideRule("Hidden over this app", listed, "$app ${if (fg in p.hiddenPkgs) "is" else "isn't"} on your hide list"),
        )
        val labels = mapOf(
            "Bubble switched on" to "the bubble is switched off (Bubble › Show the bubble)",
            "Lookout paused" to "Lookout is paused", "Phone locked" to "phone is locked",
            "Landscape" to "landscape (Bubble & summon › Bubble auto-hide › In landscape)",
            "Full-screen app" to "full-screen app — status bar hidden ($app)", "Game" to "game in front: $app",
            "Keyboard" to "keyboard is up", "Hidden over this app" to "hidden over $app",
        )
        val reasons = rules.filter { it.active }.map { labels[it.name] ?: it.name }
        val forced = System.currentTimeMillis() < forceUntil
        val show = reasons.isEmpty() || forced
        if (reasons != hiddenBecause) {
            val msg = if (reasons.isEmpty()) "shown" else "hidden: ${reasons.joinToString("; ")}"
            Diag.info("Bubble $msg (fg=$fg)")
            history.addLast(System.currentTimeMillis() to msg)
            while (history.size > 12) history.removeFirst()
            hiddenSince = if (reasons.isEmpty()) 0L else if (hiddenBecause.isEmpty()) System.currentTimeMillis() else hiddenSince
        }
        hiddenBecause = reasons
        visible.value = show
        params.flags = if (show) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        // A hidden window must not count as obscuring the app below (Android 12+ blocks touches
        // that pass through an opaque untrusted overlay), so drop its window alpha to zero too.
        params.alpha = if (show) 1f else 0f

        val hour = LocalTime.now().hour
        val night = hour >= 22 || hour < 6
        val w = LiveStore.weather.value
        val age = System.currentTimeMillis() - w.at
        val fresh = age < 12 * 3600_000L
        val cond = when (p.weatherMode) {
            WeatherMode.AUTO -> if (fresh) w.condition else Weather.UNKNOWN
            WeatherMode.CLEAR -> Weather.CLEAR
            WeatherMode.COLD -> Weather.COLD
            WeatherMode.RAIN -> Weather.RAIN
            WeatherMode.OFF -> Weather.UNKNOWN
        }
        val cold = cond == Weather.COLD || (p.weatherMode == WeatherMode.AUTO && fresh && (w.tempC ?: 99) < 8)
        val dressed = p.attireEnabled
        val music = LiveStore.media.value?.playing == true
        val right = p.juiceRight(screenNow())
        look.value = look.value.copy(
            glow = e.searchOpen || e.topSixOpen,
            sunglasses = dressed && p.attire(Attire.SUNGLASSES) && cond == Weather.CLEAR && hour in 7..19,
            scarf = dressed && p.attire(Attire.SCARF) && cold,
            // Rain gear only while rain is falling now: a reading from the last 90 minutes (or set by hand).
            umbrella = dressed && p.attire(Attire.UMBRELLA) && cond == Weather.RAIN &&
                (p.weatherMode == WeatherMode.RAIN || age < 90 * 60_000L),
            headphones = dressed && p.attire(Attire.HEADPHONES) && music,
            sleepy = dressed && p.attire(Attire.SLEEPY) && (night || dnd) && !e.searchOpen && !e.topSixOpen,
            facingLeft = if (dragging) look.value.facingLeft else right,
            owl = p.bubbleCharacter == dev.searchlight.lookout.data.BubbleCharacter.OWL,
            owlColors = p.owlColorway,
            portrait = p.bubbleFraming == dev.searchlight.lookout.data.BubbleFraming.PORTRAIT,
        )
        if (!dragging && snap == null) place(e, right)
    }

    /**
     * The screen Juice actually lives on. The service's cached metrics can lag behind a fold or
     * unfold, so once the window is attached, ask its display directly.
     */
    @Suppress("DEPRECATION")
    private fun liveBounds(e: OverlayEnv): android.graphics.Rect {
        val disp = if (root.isAttachedToWindow) root.display else null
        if (disp != null) {
            val dm = android.util.DisplayMetrics()
            disp.getRealMetrics(dm)
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                screenSource = "Juice's display"
                return android.graphics.Rect(0, 0, dm.widthPixels, dm.heightPixels)
            }
        }
        screenSource = "service metrics"
        return e.bounds
    }

    private fun place(e: OverlayEnv, right: Boolean) {
        val d = e.density
        val b = liveBounds(e)
        screenW = b.width(); screenH = b.height()
        sizePx = (prefs.juiceSize * d).roundToInt().coerceIn(24, maxOf(24, minOf(b.width(), b.height()) / 3))
        val margin = (4 * d).roundToInt()
        onRight = right
        // Edge peek: at rest part of the bubble tucks past the screen edge. The window itself is
        // only the visible part, so the touch target is exactly what you can see.
        val peek = if (!awake.value && !look.value.glow) (prefs.bubblePeek.coerceIn(0f, 0.6f) * sizePx).roundToInt() else 0
        visibleW = sizePx - peek
        val edgeGap = if (peek > 0) 0 else margin
        params.width = visibleW
        params.height = sizePx
        params.x = (if (right) b.width() - visibleW - edgeGap else edgeGap).coerceIn(0, maxOf(0, b.width() - visibleW))
        fitChild(right)
        params.y = (prefs.juiceY(screenOf(b, e.density)) * (b.height() - sizePx)).roundToInt().coerceIn(0, maxOf(0, b.height() - sizePx))
        if (attached) runCatching { svc.wm.updateViewLayout(root, params) }.onFailure { Diag.error("Juice updateViewLayout", it) }
    }

    /** The character keeps its full size; on the left edge it slides left so its hidden part is past the edge. */
    private fun fitChild(right: Boolean) {
        val lp = compose.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width != sizePx || lp.height != sizePx) {
            lp.width = sizePx; lp.height = sizePx
            compose.layoutParams = lp
        }
        compose.translationX = if (right) 0f else (visibleW - sizePx).toFloat()
    }

    private fun lift() {
        dragging = true
        root.removeCallbacks(resolveTaps); taps = 0; lit.value = false
        snap?.cancel(); snap = null
        // Fully out while dragging.
        if (visibleW != sizePx) {
            if (onRight) params.x -= sizePx - visibleW
            visibleW = sizePx; params.width = sizePx; fitChild(onRight)
            runCatching { svc.wm.updateViewLayout(root, params) }
        }
        Haptics.tick(svc)
        look.value = look.value.copy(lifted = true)
    }

    private fun dragBy(dx: Float, dy: Float) {
        // The lantern trails the motion, then sways back once the finger slows.
        swing.value = (-dx * 2.2f).coerceIn(-32f, 32f)
        root.removeCallbacks(swingSettle)
        root.postDelayed(swingSettle, 90)
        params.x += dx.roundToInt()
        params.y += dy.roundToInt()
        val b = liveBounds(svc.env.value)
        params.x = params.x.coerceIn(0, maxOf(0, b.width() - sizePx))
        params.y = params.y.coerceIn(0, maxOf(0, b.height() - sizePx))
        val facingLeft = params.x + sizePx / 2 > b.width() / 2
        if (facingLeft != look.value.facingLeft) look.value = look.value.copy(facingLeft = facingLeft)
        runCatching { svc.wm.updateViewLayout(root, params) }
    }

    private fun drop() {
        val e = svc.env.value
        val b = liveBounds(e)
        val margin = (4 * e.density).roundToInt()
        val right = params.x + sizePx / 2 > b.width() / 2
        val targetX = if (right) b.width() - sizePx - margin else margin
        look.value = look.value.copy(lifted = false, facingLeft = right)
        Haptics.tick(svc)
        val startX = params.x
        snap = ValueAnimator.ofInt(startX, targetX).apply {
            duration = (220 + abs(targetX - startX) / 6).toLong().coerceAtMost(420)
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                params.x = it.animatedValue as Int
                if (attached) runCatching { svc.wm.updateViewLayout(root, params) }
            }
            doOnEnd {
                squash.value++
                snap = null
                dragging = false
                val frac = if (b.height() > sizePx) params.y.toFloat() / (b.height() - sizePx) else 0.4f
                // Stored per screen (Razr Fold cover and inner each keep their own spot).
                val scr = screenOf(b, e.density)
                prefs.setJuiceRight(scr, right)
                prefs.setJuiceY(scr, frac.coerceIn(0f, 1f))
                Diag.info("Bubble dropped on ${scr.title}: ${if (right) "right" else "left"} edge, ${(frac * 100).roundToInt()}% down")
                scheduleRest()
            }
            start()
        }
    }

    private inline fun ValueAnimator.doOnEnd(crossinline f: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = f()
        })
    }

    fun destroy() {
        if (!attached) return
        attached = false
        jobs.forEach { it.cancel() }; jobs.clear()
        snap?.cancel()
        root.removeCallbacks(resolveTaps)
        root.removeCallbacks(rest)
        root.removeCallbacks(unlight)
        root.removeCallbacks(swingSettle)
        runCatching { svc.unregisterReceiver(dndReceiver) }
        runCatching { svc.wm.removeViewImmediate(root) }
        owner.destroy()
    }
}
