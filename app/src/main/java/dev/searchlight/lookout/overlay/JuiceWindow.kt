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
import androidx.compose.ui.platform.ComposeView
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.Attire
import dev.searchlight.lookout.data.WeatherMode
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.Weather
import dev.searchlight.lookout.system.Haptics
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

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; lastX = downX; lastY = downY
                moved = false; lifted = false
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
                if (lifted) onDrop() else if (!moved) { performClick(); onTap() }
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

class JuiceWindow(private val svc: OverlayService) {
    private val owner = OverlayOwner()
    private val compose = ComposeView(svc)
    private val root = DragFrame(svc, onTap = { svc.toggleSearch() }, onLift = ::lift, onDrag = ::dragBy, onDrop = ::drop)
    private val params = overlayParams(focusable = false)
    private val look = MutableStateFlow(JuiceLook())
    private val visible = MutableStateFlow(true)
    private var dragging = false
    private var attached = false
    private var sizePx = 0
    private var snap: ValueAnimator? = null
    private val prefs get() = LookoutApp.prefs

    fun attach() {
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        owner.start(root)
        compose.setContent {
            LookoutTheme {
                val l by look.collectAsState()
                val v by visible.collectAsState()
                val shown by animateFloatAsState(if (v) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 400f), label = "juice")
                Juice(l, Modifier.fillMaxSize().graphicsLayer {
                    alpha = shown.coerceIn(0f, 1f); scaleX = shown; scaleY = shown
                })
            }
        }
        recompute()
        try {
            svc.addOverlayWindow(root, params)
        } catch (t: Throwable) {
            owner.destroy()
            throw t
        }
        attached = true
        listOf(svc.env, prefs.version, LiveStore.media, LiveStore.headphones, LiveStore.weather).forEach { f ->
            svc.scope.launch { f.collect { recompute() } }
        }
        svc.scope.launch { while (true) { delay(60_000); recompute() } }
    }

    private fun recompute() {
        val e = svc.env.value
        val p = prefs
        val fg = e.foregroundPkg
        val show = p.juiceEnabled && !e.paused && !e.locked &&
            !(e.landscape && p.hideJuiceLandscape) &&
            !(p.hideFullscreen && !e.statusBarVisible && !e.searchOpen) &&
            !(p.hideGames && LookoutApp.apps.isGame(fg) && !e.searchOpen) &&
            (fg !in p.hiddenPkgs || e.searchOpen)
        visible.value = show
        params.flags = if (show) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        val hour = LocalTime.now().hour
        val night = hour >= 22 || hour < 6
        val w = LiveStore.weather.value
        val fresh = System.currentTimeMillis() - w.at < 12 * 3600_000L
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
        val right = p.juiceRight(e.screen)
        look.value = look.value.copy(
            glow = e.searchOpen,
            sunglasses = dressed && p.attire(Attire.SUNGLASSES) && cond == Weather.CLEAR && hour in 7..19,
            scarf = dressed && p.attire(Attire.SCARF) && cold,
            umbrella = dressed && p.attire(Attire.UMBRELLA) && cond == Weather.RAIN,
            headphones = dressed && p.attire(Attire.HEADPHONES) && music,
            sleepy = dressed && p.attire(Attire.SLEEPY) && night && !e.searchOpen,
            facingLeft = if (dragging) look.value.facingLeft else right,
        )
        if (!dragging && snap == null) place(e, right)
    }

    private fun place(e: OverlayEnv, right: Boolean) {
        val d = e.density
        sizePx = (prefs.juiceSize * d).roundToInt()
        val margin = (4 * d).roundToInt()
        val b = e.bounds
        params.width = sizePx
        params.height = sizePx
        params.x = if (right) b.width() - sizePx - margin else margin
        params.y = (prefs.juiceY(e.screen) * (b.height() - sizePx)).roundToInt().coerceIn(0, maxOf(0, b.height() - sizePx))
        if (attached) runCatching { svc.wm.updateViewLayout(root, params) }
    }

    private fun lift() {
        dragging = true
        snap?.cancel(); snap = null
        Haptics.tick(svc)
        look.value = look.value.copy(lifted = true)
    }

    private fun dragBy(dx: Float, dy: Float) {
        params.x += dx.roundToInt()
        params.y += dy.roundToInt()
        val b = svc.env.value.bounds
        params.y = params.y.coerceIn(0, maxOf(0, b.height() - sizePx))
        val facingLeft = params.x + sizePx / 2 > b.width() / 2
        if (facingLeft != look.value.facingLeft) look.value = look.value.copy(facingLeft = facingLeft)
        runCatching { svc.wm.updateViewLayout(root, params) }
    }

    private fun drop() {
        val e = svc.env.value
        val b = e.bounds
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
                snap = null
                dragging = false
                val frac = if (b.height() > sizePx) params.y.toFloat() / (b.height() - sizePx) else 0.4f
                prefs.setJuiceRight(e.screen, right)
                prefs.setJuiceY(e.screen, frac.coerceIn(0f, 1f))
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
        snap?.cancel()
        runCatching { svc.wm.removeViewImmediate(root) }
        owner.destroy()
    }
}
