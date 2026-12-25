package io.github.iamth3doctor.searchlight.island

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.VelocityTracker
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * The island: a fully rounded capsule anchored at the top of home, with a soft shadow. Hidden
 * or a small idle pill with nothing going on; compact (an icon or artwork, a few words, for
 * media a waveform and play/pause); expanded on a tap (a full card, built by the controller).
 * Swipe up: collapse. Swipe down: expand (or, for docked media, the tile goes back). Swipe
 * sideways: the next activity (or, with just one, dismiss it). Long-press: the full card (like a tap on the compact pill).
 */
class IslandView(context: Context) : FrameLayout(context) {

    enum class Mode { HIDDEN, MINIMAL, COMPACT, EXPANDED }

    /** What a glyph shows when there's no picture. */
    enum class Glyph { NONE, BOLT, TIMER, PHONE, MUSIC, ALARM, RECORD, NAV, BLUETOOTH, LIVE, BELL }

    /** What the compact pill carries. */
    class Compact(
        val picture: Drawable? = null,
        val glyph: Glyph = Glyph.NONE,
        /** An emoji in place of a picture (the weather). */
        val emoji: String? = null,
        val text: CharSequence = "",
        /** A second, quieter piece of text at the end ("12 min", "80%"). */
        val trailing: CharSequence? = null,
        val media: Boolean = false,
        val playing: Boolean = false,
        /** A dot in the accent colour after the icon: something new from this app. */
        val dot: Boolean = false,
    )

    var onTap: (() -> Unit)? = null
    var onLongPress: (() -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null
    /** Swiped sideways: +1 to the left (next), -1 to the right (previous). */
    var onSwipeSide: ((Int) -> Unit)? = null
    /** The compact play/pause. */
    var onPlayPause: (() -> Unit)? = null
    /**
     * A swipe down on a notification (the pill or its open card): dismiss it.
     */
    var onDismiss: ((why: String) -> Unit)? = null
    /** Something is showing that a dismiss swipe can act on (false while idle). */
    var dismissable = false
    /** This touch began just beside the pill (in its widened touch area): never a dismiss. */
    var touchFromEdge = false

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()

    private val bg = GradientDrawable().apply { setColor(BLACK); cornerRadius = 999f }

    // Compact: [art | glyph | emoji] [dot] [text] [trailing] [waveform] [play/pause]
    private val compact = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8f), 0, dp(12f), 0)
        minimumWidth = dp(MIN_COMPACT_W_DP)
    }
    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = oval()
        clipToOutline = true
    }
    private val glyph = GlyphView(context)
    private val emoji = TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); includeFontPadding = false }
    private val dot = View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GREEN) } }
    private val text = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(170f)
        setTextColor(WHITE)
    }
    private val trailing = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        isSingleLine = true
        maxWidth = dp(90f)
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(0xB3FFFFFF.toInt())
    }
    private val wave = WaveformView(context)
    private val play = ImageButton(context).apply {
        setImageResource(R.drawable.ic_play)
        setColorFilter(WHITE)
        background = null
        scaleType = ImageView.ScaleType.FIT_CENTER
        val p = dp(6f)
        setPadding(p, p, p, p)
        contentDescription = context.getString(R.string.island_play_pause)
        setOnClickListener { onPlayPause?.invoke() }
    }

    // Expanded: a backdrop (blurred artwork, under a scrim) and the controller's card.
    // Both only fill what the card's content measures: they never set the island's height.
    private val backdrop = object : ImageView(context) {
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(fillOnly(w), fillOnly(h))
    }.apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
    private val scrim = object : View(context) {
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(fillOnly(w), fillOnly(h))
    }.apply { setBackgroundColor(0x8C000000.toInt()); visibility = View.GONE }
    /** The expanded card has artwork behind it (media). */
    private var hasBackdrop = false
    private val expandedSlot = FrameLayout(context)

    // Minimal: a short pill with a dot in the active thing's colour (none while idle).
    private val stub = View(context).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GREEN) }
    }

    // Charging: a sweep of light across the capsule as the charger goes in.
    private val sweep = object : View(context) {
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), fillOnly(h))
    }.apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x0034C759, 0x9934C759.toInt(), 0x0034C759))
        visibility = View.GONE
    }

    var mode = Mode.HIDDEN
        private set

    /** While a tile is dragged: the island shows as a drop target, growing as it nears ([pull]). */
    private var dropTarget = false

    /** Minimal: show the accent dot (something's going on) or not (idle). */
    private var stubDotOn = true

    /** Views a sideways drag belongs to (a seek bar, a reply box), not the carousel. */
    val noSwipe = ArrayList<View>()

    /** How many activities are queued, and this one's place: dots, and the peeks while swiping. */
    private var carouselCount = 1
    private val dots = DotsView(context)
    private val peekPrev = PeekView(context)
    private val peekNext = PeekView(context)

    init {
        background = bg
        elevation = 10 * density
        if (Build.VERSION.SDK_INT >= 28) {
            outlineAmbientShadowColor = 0x55000000
            outlineSpotShadowColor = 0x66000000
        }
        clipToOutline = true
        outlineProvider = ViewOutlineProvider.BACKGROUND
        tag = "home_island"
        isClickable = true
        isLongClickable = true
        contentDescription = context.getString(R.string.island_desc)

        addView(backdrop, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(scrim, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(sweep, LayoutParams(dp(80f), ViewGroup.LayoutParams.MATCH_PARENT))

        compact.addView(art, LinearLayout.LayoutParams(dp(24f), dp(24f)))
        compact.addView(glyph, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        compact.addView(emoji, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        compact.addView(dot, LinearLayout.LayoutParams(dp(7f), dp(7f)).apply { marginStart = dp(4f); gravity = Gravity.TOP; topMargin = dp(8f) })
        compact.addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        compact.addView(trailing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        compact.addView(wave, LinearLayout.LayoutParams(dp(24f), dp(16f)).apply { marginStart = dp(10f) })
        compact.addView(play, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginStart = dp(4f) })
        addView(compact, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(COMPACT_DP), Gravity.CENTER))

        addView(expandedSlot, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(stub, LayoutParams(dp(6f), dp(6f), Gravity.CENTER))
        addView(peekPrev, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(12f) })
        addView(peekNext, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(12f) })
        addView(dots, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        visibility = View.GONE
        applyMode(Mode.HIDDEN, animate = false)
    }

    // ------------------------------------------------------------------ content

    /** The capsule's colours: a solid [background] (or a diagonal [gradient]), [textColor], [accentColor]. */
    fun setColors(background: Int, textColor: Int, accentColor: Int, gradient: Pair<Int, Int>? = null) {
        if (gradient != null) {
            bg.orientation = GradientDrawable.Orientation.TL_BR
            bg.colors = intArrayOf(gradient.first, gradient.second)
        } else {
            bg.colors = null
            bg.setColor(background)
        }
        text.setTextColor(textColor)
        trailing.setTextColor((textColor and 0x00FFFFFF) or 0xB3000000.toInt())
        emoji.setTextColor(textColor)
        play.setColorFilter(textColor)
        wave.color = accentColor
        glyph.color = accentColor
        (dot.background as GradientDrawable).setColor(accentColor)
        (stub.background as GradientDrawable).setColor(accentColor)
    }

    fun showCompact(c: Compact) {
        val hasArt = c.picture != null
        art.setImageDrawable(c.picture)
        art.visibility = if (hasArt) View.VISIBLE else View.GONE
        glyph.kind = c.glyph
        glyph.visibility = if (!hasArt && c.emoji == null && c.glyph != Glyph.NONE) View.VISIBLE else View.GONE
        emoji.text = c.emoji
        emoji.visibility = if (!hasArt && c.emoji != null) View.VISIBLE else View.GONE
        dot.visibility = if (c.dot) View.VISIBLE else View.GONE
        text.text = c.text
        text.visibility = if (c.text.isEmpty()) View.GONE else View.VISIBLE
        trailing.text = c.trailing
        trailing.visibility = if (c.trailing.isNullOrEmpty()) View.GONE else View.VISIBLE
        wave.visibility = if (c.media) View.VISIBLE else View.GONE
        wave.playing = c.playing
        play.visibility = if (c.media) View.VISIBLE else View.GONE
        play.setImageResource(if (c.playing) R.drawable.ic_pause else R.drawable.ic_play)
        contentDescription = listOfNotNull(c.text.takeIf { it.isNotEmpty() }, c.trailing).joinToString(", ")
            .ifEmpty { context.getString(R.string.island_desc) }
    }

    /** The expanded card ([content], built by the controller) over an optional blurred [art]. */
    fun setExpanded(content: View?, art: Bitmap?) {
        expandedSlot.removeAllViews()
        if (content != null) expandedSlot.addView(content, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Note: setImageBitmap(null) still leaves a (blank) drawable, so keep our own flag.
        backdrop.setImageBitmap(art)
        hasBackdrop = art != null
        val show = hasBackdrop && mode == Mode.EXPANDED
        backdrop.visibility = if (show) View.VISIBLE else View.GONE
        scrim.visibility = if (show) View.VISIBLE else View.GONE
    }

    /** The charger went in: a sweep of green across the pill. */
    fun sweep() {
        if (mode == Mode.HIDDEN || width == 0) return
        sweep.visibility = View.VISIBLE
        val a = ValueAnimator.ofFloat(-dp(80f).toFloat(), width.toFloat())
        a.duration = 900
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { sweep.translationX = it.animatedValue as Float }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) { sweep.visibility = View.GONE }
        })
        a.start()
    }

    fun setMode(m: Mode, animate: Boolean = true) {
        if (m == mode) return
        applyMode(m, animate)
    }

    private fun applyMode(m: Mode, animate: Boolean) {
        val parent = parent as? ViewGroup
        if (animate && parent != null && isLaidOut) {
            TransitionManager.beginDelayedTransition(parent, ChangeBounds().apply {
                duration = 280
                interpolator = DecelerateInterpolator(1.6f)
                addTarget(this@IslandView)
            })
        }
        mode = m
        val shown = m != Mode.HIDDEN || dropTarget
        visibility = if (shown) View.VISIBLE else View.GONE
        val effective = if (m == Mode.HIDDEN && dropTarget) Mode.MINIMAL else m
        compact.visibility = if (effective == Mode.COMPACT) View.VISIBLE else View.GONE
        expandedSlot.visibility = if (effective == Mode.EXPANDED) View.VISIBLE else View.GONE
        val withArt = effective == Mode.EXPANDED && hasBackdrop
        backdrop.visibility = if (withArt) View.VISIBLE else View.GONE
        scrim.visibility = if (withArt) View.VISIBLE else View.GONE
        stub.visibility = if (effective == Mode.MINIMAL && !dropTarget && stubDotOn) View.VISIBLE else View.GONE
        // Generous corners: a full capsule compact; a deep 32dp round when it opens into a card
        // (or the card surface's own, see [setSurface]).
        bg.cornerRadius = if (effective == Mode.EXPANDED) (surface?.cornerDp ?: 32f) * density else 999f
        val lp = layoutParams as? LayoutParams ?: return
        when (effective) {
            Mode.MINIMAL -> { lp.width = dp(MINIMAL_W_DP); lp.height = dp(MINIMAL_H_DP) }
            Mode.COMPACT -> { lp.width = ViewGroup.LayoutParams.WRAP_CONTENT; lp.height = dp(COMPACT_DP) }
            Mode.EXPANDED -> {
                val pw = parent?.width ?: dp(EXPANDED_MAX_W_DP)
                var w = min(dp(EXPANDED_MAX_W_DP), pw - dp(32f)).coerceAtLeast(dp(260f))
                surface?.let { w = min(w, (pw * it.maxWidthFraction).toInt()) }
                lp.width = w
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            Mode.HIDDEN -> Unit
        }
        layoutParams = lp
        wave.invalidate()
        applyDots()
    }

    /**
     * How the open card's surface is drawn, when it isn't the island's usual one: a Material 3
     * card (the idle status card) has its own corner, a hairline [stroke] instead of a shadow,
     * and a width cap. Null: the usual capsule and card.
     */
    data class Surface(val stroke: Int, val cornerDp: Float, val maxWidthFraction: Float)

    private var surface: Surface? = null

    fun setSurface(s: Surface?) {
        if (s == surface) return
        surface = s
        if (s != null) {
            bg.setStroke(dp(1f), s.stroke)
            elevation = 0f // tonal, not lifted
        } else {
            bg.setStroke(0, 0)
            elevation = 10 * density
        }
        if (mode == Mode.EXPANDED) applyMode(mode, animate = false) // corner and width
    }

    /** Minimal: show the accent dot (something's going on) or not (the idle pill). */
    fun setStubDot(on: Boolean) {
        stubDotOn = on
        stub.visibility = if (mode == Mode.MINIMAL && !dropTarget && on) View.VISIBLE else View.GONE
    }

    /** A tile is being dragged ([on]): show as a drop target; [pull] 0..1 as it nears; [armed]: a drop lands here. */
    fun dropTarget(on: Boolean, pull: Float = 0f, armed: Boolean = false) {
        if (on != dropTarget) {
            dropTarget = on
            applyMode(mode, animate = true)
        }
        val s = if (on) 1f + 0.35f * pull else 1f
        scaleX = s
        scaleY = s
        bg.setStroke(if (on) (2 * density).toInt() else 0, if (armed) GREEN else ((0x66 + (0x99 * pull).toInt()) shl 24) or 0xFFFFFF)
    }

    // ------------------------------------------------------------------ swipes, taps, long-press

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longPressed = false
    /** The touch began on a control of its own (a button, the reply box, the seek bar). */
    private var downOnControl = false
    /** ... and that control drags sideways itself (the seek bar, the reply box). */
    private var downOnSlider = false
    /** The touch began on a body of text that scrolls. */
    private var downOnScroll: View? = null
    private val longPress = Runnable {
        if (!dragging) {
            longPressed = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onLongPress?.invoke()
        }
    }

    /** Where the controller centred the pill (under the cutout), px. */
    private var baseX = 0f
    private var offsetX = 0f

    fun setBaseX(x: Float) {
        baseX = x
        translationX = baseX + offsetX
    }

    private fun down(e: MotionEvent) {
        downX = e.rawX
        downY = e.rawY
        dragging = false
        longPressed = false
        val r = Rect()
        val x = e.rawX.toInt()
        val y = e.rawY.toInt()
        downOnSlider = noSwipe.any { it.isShown && it.getGlobalVisibleRect(r) && r.contains(x, y) }
        downOnControl = downOnSlider || findAt(this, x, y) { it.isClickable || it is android.widget.EditText || it is android.widget.SeekBar } != null
        downOnScroll = if (downOnControl) null else findAt(this, x, y) { it is android.widget.ScrollView }
        removeCallbacks(longPress)
        if (mode != Mode.EXPANDED && !downOnControl) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
    }

    /** The deepest shown view under ([x], [y]) on screen inside [group] that [match]es (never this island itself). */
    private fun findAt(group: ViewGroup, x: Int, y: Int, match: (View) -> Boolean): View? {
        val r = Rect()
        for (i in group.childCount - 1 downTo 0) {
            val c = group.getChildAt(i)
            if (!c.isShown || !c.getGlobalVisibleRect(r) || !r.contains(x, y)) continue
            if (c is ViewGroup) findAt(c, x, y, match)?.let { return it }
            if (match(c)) return c
        }
        return null
    }

    private fun moved(e: MotionEvent) = abs(e.rawY - downY) > slop || abs(e.rawX - downX) > slop

    /**
     * The island takes every touch that isn't on one of its controls, from the first touch: the
     * whole pill and the whole card are one tap target. A sideways drag is always the
     * carousel's (even one that starts on a button); an up/down drag on text that scrolls is
     * the text's, unless it's at its end.
     */
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down(e)
                return !downOnControl && downOnScroll == null
            }
            MotionEvent.ACTION_MOVE -> if (moved(e)) {
                removeCallbacks(longPress)
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                val sideways = abs(dx) > abs(dy)
                val scroll = downOnScroll
                val claim = when {
                    downOnSlider -> false
                    downOnControl -> sideways
                    scroll != null -> sideways || !scroll.canScrollVertically(if (dy < 0) 1 else -1)
                    else -> true
                }
                if (claim) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                // A tap on the text (the text took the touch, to scroll): still a tap on the card.
                if (downOnScroll != null && !dragging && !longPressed && !moved(e)) performClick()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return false
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // a tap is performClick
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down(e)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(e) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                if (moved(e)) {
                    if (!dragging) parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    removeCallbacks(longPress)
                }
                if (!dragging) return true
                // A little give as the finger pulls it; sideways with more to see, the next
                // one peeks in.
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (abs(dy) >= abs(dx)) {
                    translationY = (dy * if (downDismisses()) 0.5f else 0.25f).coerceIn(-dp(12f).toFloat(), dp(if (downDismisses()) 40f else 16f).toFloat())
                    offsetX = 0f
                    slide(0f)
                    // Pulled down to dismiss: it fades as it gets there.
                    alpha = if (downDismisses() && dy > 0) 1f - 0.6f * (dy / dp(DOWN_DISMISS_DP)).coerceIn(0f, 1f) else 1f
                } else {
                    translationY = 0f
                    // Short: the carousel (the neighbour peeks in). Past that, toward a dismiss:
                    // the pill follows the finger further and fades.
                    // Sideways is only ever the carousel (dismiss is a swipe down).
                    if (carouselCount > 1) slide(dx) else slide(0f)
                    offsetX = if (carouselCount > 1) 0f else (dx * 0.3f).coerceIn(-dp(28f).toFloat(), dp(28f).toFloat())
                    alpha = 1f
                }
                translationX = baseX + offsetX
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                velocity?.let { it.addMovement(e); it.computeCurrentVelocity(1000); flickY = it.yVelocity; it.recycle() }
                velocity = null
                translationY = 0f
                offsetX = 0f
                translationX = baseX
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                val wasDragging = dragging
                dragging = false
                alpha = 1f
                val sideways = abs(dx) > abs(dy)
                when {
                    longPressed -> slide(0f)
                    sideways && abs(dx) > dp(SWIPE_DP) && carouselCount > 1 -> {
                        val step = if (dx < 0) +1 else -1
                        slideIn(step)
                        onSwipeSide?.invoke(step)
                    }
                    sideways && abs(dx) > dp(SWIPE_DP) -> slide(0f) // one thing, a short swipe: nothing to turn to
                    dy < -dp(SWIPE_DP) -> { slide(0f); onSwipeUp?.invoke() }
                    // Down, from on the pill or card: a pull past DOWN_DISMISS_DP, or a quick flick.
                    dy > 0 && abs(dx) < dy && downDismisses() &&
                        (dy > dp(DOWN_DISMISS_DP) || (dy > dp(FLICK_DP) && flickY > FLICK_DP_PER_S * density)) ->
                        { slide(0f); onDismiss?.invoke("swipe down") }
                    dy > dp(SWIPE_DP) && downDismisses() -> slide(0f) // not far or fast enough: back it goes
                    dy > dp(SWIPE_DP) -> { slide(0f); onSwipeDown?.invoke() }
                    !wasDragging -> performClick()
                    else -> slide(0f)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                translationY = 0f
                offsetX = 0f
                translationX = baseX
                alpha = 1f
                dragging = false
                slide(0f)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap?.invoke()
        return true
    }

    // ------------------------------------------------------------------ carousel

    /**
     * This is [index] of [count] activities; [prev] and [next] are what a swipe right or left
     * brings (shown peeking in while the finger drags).
     */
    fun setCarousel(index: Int, count: Int, prev: Compact?, next: Compact?) {
        carouselCount = count
        dots.set(index, count)
        peekPrev.show(prev)
        peekNext.show(next)
        applyDots()
    }

    private fun applyDots() {
        val shown = carouselCount > 1 && !dropTarget && (mode == Mode.COMPACT || mode == Mode.EXPANDED)
        dots.visibility = if (shown) View.VISIBLE else View.GONE
        (dots.layoutParams as? LayoutParams)?.let {
            val bottom = dp(if (mode == Mode.EXPANDED) 6f else 2f)
            if (it.bottomMargin != bottom) { it.bottomMargin = bottom; dots.layoutParams = it }
        }
    }

    private fun content(): View = if (mode == Mode.EXPANDED) expandedSlot else compact

    /** Swiping down dismisses (a notification); else it opens the card (or brings the Music tile back). */
    var downDismissesNow = false
    private fun downDismisses() = dismissable && downDismissesNow && !touchFromEdge
    private var velocity: VelocityTracker? = null
    private var flickY = 0f

    /** The finger is [dx] sideways: the content follows it and fades, the neighbour fades in. */
    private fun slide(dx: Float) {
        val c = content()
        if (dx == 0f) {
            c.translationX = 0f
            c.alpha = 1f
            peekPrev.visibility = View.GONE
            peekNext.visibility = View.GONE
            return
        }
        val f = (abs(dx) / (width.coerceAtLeast(1) * 0.5f)).coerceIn(0f, 1f)
        c.translationX = dx * 0.5f
        c.alpha = 1f - 0.8f * f
        val incoming = if (dx < 0) peekNext else peekPrev
        val other = if (dx < 0) peekPrev else peekNext
        other.visibility = View.GONE
        if (incoming.has) {
            incoming.visibility = View.VISIBLE
            incoming.alpha = f
            incoming.translationX = (if (dx < 0) 1 else -1) * dp(28f) * (1f - f)
        }
    }

    /** The open card's notification went: the next one slides in, the card stays where it is. */
    fun slideInNext() = slideIn(+1)

    /** After a swipe: the new one slides in from the side it came from. */
    private fun slideIn(step: Int) {
        slide(0f)
        val c = content()
        c.alpha = 0f
        c.translationX = step * dp(28f).toFloat()
        c.animate().alpha(1f).translationX(0f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
    }

    /** A neighbour peeking in at the pill's edge: its icon and a few words. */
    private inner class PeekView(context: Context) : LinearLayout(context) {
        var has = false
            private set
        private val pic = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; outlineProvider = oval(); clipToOutline = true }
        private val mark = GlyphView(context)
        private val words = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(140f)
        }
        init {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(pic, LinearLayout.LayoutParams(dp(22f), dp(22f)))
            addView(mark, LinearLayout.LayoutParams(dp(20f), dp(20f)))
            addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
            visibility = View.GONE
        }
        fun show(c: Compact?) {
            has = c != null
            if (c == null) return
            pic.setImageDrawable(c.picture)
            pic.visibility = if (c.picture != null) View.VISIBLE else View.GONE
            mark.kind = c.glyph
            mark.color = glyph.color
            mark.visibility = if (c.picture == null && c.glyph != Glyph.NONE) View.VISIBLE else View.GONE
            words.text = listOfNotNull(c.emoji, c.text.toString().takeIf { it.isNotEmpty() }, c.trailing).joinToString(" ")
            words.setTextColor(text.currentTextColor)
        }
    }

    /** The carousel's position: a dot for each activity (up to [MAX]), this one's brighter. */
    private inner class DotsView(context: Context) : View(context) {
        private var index = 0
        private var count = 0
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val size = 4 * density
        private val gap = 4 * density
        fun set(i: Int, n: Int) {
            index = i
            count = n
            requestLayout()
            invalidate()
        }
        private fun shown() = count.coerceAtMost(MAX)
        override fun onMeasure(w: Int, h: Int) =
            setMeasuredDimension((shown() * size + (shown() - 1).coerceAtLeast(0) * gap).toInt().coerceAtLeast(1), size.toInt().coerceAtLeast(1))
        override fun onDraw(canvas: Canvas) {
            val n = shown()
            // Past MAX the last dot stands for the rest.
            val at = index.coerceAtMost(n - 1)
            val ink = text.currentTextColor
            for (i in 0 until n) {
                paint.color = if (i == at) ink else (ink and 0x00FFFFFF) or 0x59000000
                canvas.drawCircle(size / 2 + i * (size + gap), size / 2, size / 2, paint)
            }
        }
    }

    /**
     * Drawing went wrong somewhere inside the island. Caught here so the failure stays in the
     * island (the controller drops it to the plain pill) instead of taking the window's frame,
     * and with it the search bar and tiles, down too.
     */
    var onDrawFailed: ((Throwable) -> Unit)? = null

    override fun dispatchDraw(canvas: Canvas) {
        val saved = canvas.saveCount
        try {
            super.dispatchDraw(canvas)
        } catch (e: Throwable) {
            try { canvas.restoreToCount(saved) } catch (ignored: Throwable) { }
            onDrawFailed?.invoke(e)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        io.github.iamth3doctor.searchlight.diag.UiLog.note("Island attached to the window")
    }

    override fun onDetachedFromWindow() {
        io.github.iamth3doctor.searchlight.diag.UiLog.note("Island detached from the window")
        super.onDetachedFromWindow()
    }

    /** A fill-behind layer's size: the parent's exact size, else nothing (so it never grows the island). */
    private fun fillOnly(spec: Int) = if (MeasureSpec.getMode(spec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(spec) else 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // The island's size comes from its content; then the fill layers take exactly that.
        val h = MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)
        val w = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY)
        for (layer in arrayOf<View>(backdrop, scrim)) if (layer.visibility != View.GONE) layer.measure(w, h)
        if (sweep.visibility != View.GONE) sweep.measure(MeasureSpec.makeMeasureSpec(sweep.layoutParams.width, MeasureSpec.EXACTLY), h)
    }

    private fun oval() = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
    }

    companion object {
        const val COMPACT_DP = 36f
        const val MIN_COMPACT_W_DP = 96f
        const val MINIMAL_W_DP = 64f
        const val MINIMAL_H_DP = 20f
        const val EXPANDED_MAX_W_DP = 380f
        const val SWIPE_DP = 28f
        /** Sideways past this: a dismiss, not the carousel. */
        /** Down past this (on a notification): a dismiss. */
        const val DOWN_DISMISS_DP = 44f
        /** ...or a quick flick down past this, faster than [FLICK_DP_PER_S]. */
        const val FLICK_DP = 20f
        const val FLICK_DP_PER_S = 700f
        /** The most carousel dots shown. */
        const val MAX = 7
        const val BUBBLE_DP = 36f
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREEN = 0xFF34C759.toInt()
    }
}

/**
 * The side bubble: a small circle beside the pill showing the next activity (a second thing
 * going on). Tap: bring it to the front.
 */
class IslandBubble(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val bg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(IslandView.BLACK) }
    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        clipToOutline = true
    }
    private val glyph = GlyphView(context)
    private val emoji = TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); gravity = Gravity.CENTER; includeFontPadding = false }

    init {
        background = bg
        elevation = 10 * density
        if (Build.VERSION.SDK_INT >= 28) {
            outlineAmbientShadowColor = 0x55000000
            outlineSpotShadowColor = 0x66000000
        }
        tag = "home_island_bubble"
        val inset = (6 * density).toInt()
        addView(art, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(inset, inset, inset, inset) })
        addView(glyph, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(inset + 2, inset + 2, inset + 2, inset + 2) })
        addView(emoji, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        visibility = View.GONE
    }

    fun show(picture: Drawable?, kind: IslandView.Glyph, emojiText: String?, background: Int, accent: Int, description: CharSequence) {
        bg.setColor(background)
        art.setImageDrawable(picture)
        art.visibility = if (picture != null) View.VISIBLE else View.GONE
        glyph.kind = kind
        glyph.color = accent
        glyph.visibility = if (picture == null && emojiText == null) View.VISIBLE else View.GONE
        emoji.text = emojiText
        emoji.visibility = if (picture == null && emojiText != null) View.VISIBLE else View.GONE
        contentDescription = description
    }
}

/**
 * Bars that rise and fall while music plays (still while paused). A picture of playing, not a
 * reading of the sound: the app has no access to another app's audio, and asks for none.
 */
class WaveformView(context: Context) : View(context) {
    var playing = false
        set(value) { field = value; invalidate() }
    var color: Int = IslandView.GREEN
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) invalidate() // picks the motion back up
    }

    override fun onDraw(canvas: Canvas) {
        val n = 4
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = w / n
        paint.color = color
        paint.strokeWidth = gap * 0.55f
        val t = if (playing) System.nanoTime() / 1e9 else 0.0
        for (i in 0 until n) {
            val phase = i * 1.7
            val f = if (playing) 0.25 + 0.75 * (0.5 + 0.5 * sin(t * (5.0 + i) + phase)) else 0.25
            val bar = (h * f).toFloat()
            val x = gap * (i + 0.5f)
            canvas.drawLine(x, (h - bar) / 2f, x, (h + bar) / 2f, paint)
        }
        // The next frame only while it can be seen (not with home in the background).
        if (playing && isShown && windowVisibility == View.VISIBLE) postInvalidateOnAnimation()
    }
}

/** A plain glyph in one colour, drawn for each kind of activity. */
class GlyphView(context: Context) : View(context) {
    var kind = IslandView.Glyph.MUSIC
        set(value) { field = value; invalidate() }
    var color: Int = IslandView.WHITE
        set(value) { field = value; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val drawables = HashMap<Int, Drawable?>()

    private fun icon(res: Int): Drawable? = drawables.getOrPut(res) { context.getDrawable(res)?.mutate() }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        fill.color = color
        line.color = color
        line.strokeWidth = s * 0.11f
        when (kind) {
            IslandView.Glyph.NONE -> Unit
            IslandView.Glyph.BOLT -> canvas.drawPath(Path().apply {
                moveTo(cx + s * 0.08f, cy - s * 0.45f)
                lineTo(cx - s * 0.28f, cy + s * 0.06f)
                lineTo(cx - s * 0.02f, cy + s * 0.06f)
                lineTo(cx - s * 0.1f, cy + s * 0.45f)
                lineTo(cx + s * 0.28f, cy - s * 0.08f)
                lineTo(cx + s * 0.02f, cy - s * 0.08f)
                close()
            }, fill)
            IslandView.Glyph.TIMER -> {
                val r = s * 0.34f
                canvas.drawCircle(cx, cy + s * 0.06f, r, line)
                canvas.drawLine(cx, cy + s * 0.06f, cx, cy - s * 0.14f, line)
                canvas.drawLine(cx - s * 0.1f, cy - s * 0.42f, cx + s * 0.1f, cy - s * 0.42f, line)
            }
            IslandView.Glyph.ALARM -> {
                val r = s * 0.3f
                canvas.drawCircle(cx, cy + s * 0.05f, r, line)
                canvas.drawLine(cx, cy + s * 0.05f, cx, cy - s * 0.12f, line)
                canvas.drawLine(cx, cy + s * 0.05f, cx + s * 0.12f, cy + s * 0.12f, line)
                canvas.drawArc(RectF(cx - s * 0.48f, cy - s * 0.48f, cx - s * 0.12f, cy - s * 0.12f), 200f, 70f, false, line)
                canvas.drawArc(RectF(cx + s * 0.12f, cy - s * 0.48f, cx + s * 0.48f, cy - s * 0.12f), 270f, 70f, false, line)
            }
            IslandView.Glyph.RECORD -> {
                fill.color = RED
                canvas.drawCircle(cx, cy, s * 0.28f, fill)
                line.color = RED
                line.strokeWidth = s * 0.07f
                canvas.drawCircle(cx, cy, s * 0.44f, line)
            }
            IslandView.Glyph.NAV -> canvas.drawPath(Path().apply {
                moveTo(cx, cy - s * 0.44f)
                lineTo(cx + s * 0.36f, cy + s * 0.4f)
                lineTo(cx, cy + s * 0.22f)
                lineTo(cx - s * 0.36f, cy + s * 0.4f)
                close()
            }, fill)
            IslandView.Glyph.LIVE -> {
                canvas.drawCircle(cx, cy, s * 0.14f, fill)
                val oval = RectF(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f)
                canvas.drawArc(oval, -50f, 100f, false, line)
                canvas.drawArc(oval, 130f, 100f, false, line)
            }
            IslandView.Glyph.PHONE, IslandView.Glyph.MUSIC, IslandView.Glyph.BLUETOOTH, IslandView.Glyph.BELL -> {
                val res = when (kind) {
                    IslandView.Glyph.PHONE -> R.drawable.ic_call
                    IslandView.Glyph.MUSIC -> R.drawable.ic_music
                    IslandView.Glyph.BLUETOOTH -> R.drawable.ic_bluetooth
                    else -> R.drawable.ic_alert
                }
                icon(res)?.let { d ->
                    d.setTint(color)
                    d.setBounds(0, 0, width, height)
                    d.draw(canvas)
                }
            }
        }
    }

    private companion object {
        const val RED = 0xFFFF3B30.toInt()
    }
}
