package io.github.iamth3doctor.searchlight.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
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
 * The island: a black pill at the top centre of home. Hidden with nothing going on; a small
 * stub once swiped up; compact (an icon, a few words, for media a waveform and play/pause);
 * expanded on a tap (artwork, title, controls). Swipe up: back to the stub. Swipe down: the
 * owner decides (media: the tile goes back to the strip).
 */
class IslandView(context: Context) : FrameLayout(context) {

    enum class Mode { HIDDEN, MINIMAL, COMPACT, EXPANDED }

    /** What a glyph shows when there's no picture: a bolt, a timer, a phone. */
    enum class Glyph { BOLT, TIMER, PHONE, MUSIC }

    var onTap: (() -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()

    private val bg = GradientDrawable().apply { setColor(0xFF000000.toInt()); cornerRadius = 999f }

    // Compact: [art or glyph] [text] [waveform] [play/pause]
    private val compact = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8f), 0, dp(10f), 0)
    }
    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = round()
        clipToOutline = true
    }
    private val glyph = GlyphView(context)
    private val text = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(170f)
    }
    val wave = WaveformView(context)
    private val play = button(R.drawable.ic_play, R.string.island_play_pause)

    // Expanded: art + title/subtitle, then controls, then an action.
    private val expanded = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16f), dp(14f), dp(16f), dp(12f))
    }
    private val bigArt = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, 12 * density)
        }
        clipToOutline = true
    }
    private val bigGlyph = GlyphView(context)
    private val title = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    private val subtitle = TextView(context).apply {
        setTextColor(0xB3FFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    val bigWave = WaveformView(context)
    private val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
    val prev = button(R.drawable.ic_skip_prev, R.string.island_previous)
    val bigPlay = button(R.drawable.ic_play, R.string.island_play_pause)
    val next = button(R.drawable.ic_skip_next, R.string.island_next)
    /** The expanded island's one action ("Back to the strip", "Open"). */
    val action = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 999f }
        setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
    }

    // Minimal: a short stub with a dot in the active thing's colour.
    private val stub = View(context).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF34C759.toInt()) }
    }

    var mode = Mode.HIDDEN
        private set

    /** While a tile is dragged: the island shows as a drop target, growing as it nears ([pull]). */
    private var dropTarget = false

    init {
        background = bg
        elevation = 12 * density
        clipToOutline = true
        outlineProvider = ViewOutlineProvider.BACKGROUND
        tag = "home_island"
        isClickable = true
        contentDescription = context.getString(R.string.island_desc)

        compact.addView(art, LinearLayout.LayoutParams(dp(24f), dp(24f)))
        compact.addView(glyph, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        compact.addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        compact.addView(wave, LinearLayout.LayoutParams(dp(26f), dp(16f)).apply { marginStart = dp(10f) })
        compact.addView(play, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginStart = dp(4f) })
        addView(compact, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(COMPACT_DP), Gravity.CENTER))

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(bigArt, LinearLayout.LayoutParams(dp(56f), dp(56f)))
        head.addView(bigGlyph, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        words.addView(title)
        words.addView(subtitle)
        head.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f) })
        head.addView(bigWave, LinearLayout.LayoutParams(dp(30f), dp(20f)).apply { marginStart = dp(8f) })
        expanded.addView(head)
        controls.addView(prev, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        controls.addView(bigPlay, LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginStart = dp(20f); marginEnd = dp(20f) })
        controls.addView(next, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        expanded.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        expanded.addView(action, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6f)
        })
        addView(expanded, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        addView(stub, LayoutParams(dp(6f), dp(6f), Gravity.CENTER))
        visibility = View.GONE
        applyMode(Mode.HIDDEN, animate = false)
    }

    /** What the island carries now: [picture] or a [glyphKind], the words, and media's play state. */
    fun show(picture: Drawable?, glyphKind: Glyph, line: CharSequence, title: CharSequence, subtitle: CharSequence,
             media: Boolean, playing: Boolean, actionText: CharSequence?, accent: Int) {
        val hasArt = picture != null
        art.setImageDrawable(picture)
        bigArt.setImageDrawable(picture)
        art.visibility = if (hasArt) View.VISIBLE else View.GONE
        bigArt.visibility = if (hasArt) View.VISIBLE else View.GONE
        glyph.kind = glyphKind
        glyph.color = accent
        bigGlyph.kind = glyphKind
        bigGlyph.color = accent
        glyph.visibility = if (hasArt) View.GONE else View.VISIBLE
        bigGlyph.visibility = if (hasArt) View.GONE else View.VISIBLE
        text.text = line
        text.setTextColor(if (media) 0xFFFFFFFF.toInt() else accent)
        this.title.text = title
        this.subtitle.text = subtitle
        this.subtitle.visibility = if (subtitle.isEmpty()) View.GONE else View.VISIBLE
        for (w in listOf(wave, bigWave)) {
            w.visibility = if (media) View.VISIBLE else View.GONE
            w.playing = playing
        }
        val icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play
        play.setImageResource(icon)
        bigPlay.setImageResource(icon)
        play.visibility = if (media) View.VISIBLE else View.GONE
        controls.visibility = if (media) View.VISIBLE else View.GONE
        action.text = actionText
        action.visibility = if (actionText == null) View.GONE else View.VISIBLE
        (stub.background as GradientDrawable).setColor(accent)
        contentDescription = listOf(title, subtitle).filter { it.isNotEmpty() }.joinToString(", ")
    }

    /** The compact play/pause and the expanded controls' taps. */
    fun onPlayPause(l: () -> Unit) {
        play.setOnClickListener { l() }
        bigPlay.setOnClickListener { l() }
    }

    fun setMode(m: Mode, animate: Boolean = true) {
        if (m == mode) return
        applyMode(m, animate)
    }

    private fun applyMode(m: Mode, animate: Boolean) {
        val parent = parent as? ViewGroup
        if (animate && parent != null && isLaidOut) {
            TransitionManager.beginDelayedTransition(parent, ChangeBounds().apply { duration = 240; addTarget(this@IslandView) })
        }
        mode = m
        val shown = m != Mode.HIDDEN || dropTarget
        visibility = if (shown) View.VISIBLE else View.GONE
        val effective = if (m == Mode.HIDDEN && dropTarget) Mode.MINIMAL else m
        compact.visibility = if (effective == Mode.COMPACT) View.VISIBLE else View.GONE
        expanded.visibility = if (effective == Mode.EXPANDED) View.VISIBLE else View.GONE
        stub.visibility = if (effective == Mode.MINIMAL && !dropTarget) View.VISIBLE else View.GONE
        bg.cornerRadius = if (effective == Mode.EXPANDED) 28 * density else 999f
        val lp = layoutParams as? LayoutParams ?: return
        when (effective) {
            Mode.MINIMAL -> { lp.width = dp(MINIMAL_W_DP); lp.height = dp(MINIMAL_H_DP) }
            Mode.COMPACT -> { lp.width = ViewGroup.LayoutParams.WRAP_CONTENT; lp.height = dp(COMPACT_DP) }
            Mode.EXPANDED -> {
                lp.width = min(dp(380f), (parent?.width ?: dp(380f)) - dp(32f)).coerceAtLeast(dp(240f))
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            Mode.HIDDEN -> Unit
        }
        layoutParams = lp
        for (w in listOf(wave, bigWave)) w.invalidate()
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
        bg.setStroke(if (on) (2 * density).toInt() else 0, if (armed) 0xFF34C759.toInt() else ((0x66 + (0x99 * pull).toInt()) shl 24) or 0xFFFFFF)
    }

    // ------------------------------------------------------------------ swipes and taps

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var swiping = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; swiping = false }
            MotionEvent.ACTION_MOVE -> if (abs(e.rawY - downY) > slop && abs(e.rawY - downY) > abs(e.rawX - downX)) swiping = true
        }
        return swiping
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // a tap is performClick
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; swiping = false; return true }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - downY
                if (abs(dy) > slop) swiping = true
                // A little give as the finger pulls it.
                translationY = (dy * 0.25f).coerceIn(-dp(12f).toFloat(), dp(16f).toFloat())
            }
            MotionEvent.ACTION_UP -> {
                translationY = 0f
                val dy = e.rawY - downY
                when {
                    dy < -dp(SWIPE_DP) -> onSwipeUp?.invoke()
                    dy > dp(SWIPE_DP) -> onSwipeDown?.invoke()
                    !swiping -> performClick()
                }
                swiping = false
            }
            MotionEvent.ACTION_CANCEL -> { translationY = 0f; swiping = false }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap?.invoke()
        return true
    }

    private fun button(icon: Int, desc: Int) = ImageButton(context).apply {
        setImageResource(icon)
        setColorFilter(0xFFFFFFFF.toInt())
        background = null
        scaleType = ImageView.ScaleType.FIT_CENTER
        val p = dp(6f)
        setPadding(p, p, p, p)
        contentDescription = context.getString(desc)
    }

    private fun round() = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
    }

    companion object {
        const val COMPACT_DP = 36f
        const val MINIMAL_W_DP = 72f
        const val MINIMAL_H_DP = 22f
        const val SWIPE_DP = 24f
    }
}

/**
 * Bars that rise and fall while music plays (still while paused). A picture of playing, not a
 * reading of the sound: the app has no access to another app's audio, and asks for none.
 */
class WaveformView(context: Context) : View(context) {
    var playing = false
        set(value) { field = value; invalidate() }
    var color: Int = 0xFF34C759.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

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
        if (playing && isShown) postInvalidateOnAnimation()
    }
}

/** A plain glyph in one colour: a bolt (charging), a stopwatch (timer), a phone, a note. */
class GlyphView(context: Context) : View(context) {
    var kind = IslandView.Glyph.MUSIC
        set(value) { field = value; invalidate() }
    var color: Int = 0xFFFFFFFF.toInt()
        set(value) { field = value; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val phone: Drawable? = context.getDrawable(R.drawable.ic_call)
    private val note: Drawable? = context.getDrawable(R.drawable.ic_music)

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        fill.color = color
        line.color = color
        line.strokeWidth = s * 0.11f
        when (kind) {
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
            IslandView.Glyph.PHONE, IslandView.Glyph.MUSIC -> (if (kind == IslandView.Glyph.PHONE) phone else note)?.let { d ->
                d.setTint(color)
                d.setBounds(0, 0, width, height)
                d.draw(canvas)
            }
        }
    }
}
