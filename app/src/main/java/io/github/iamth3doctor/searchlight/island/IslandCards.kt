package io.github.iamth3doctor.searchlight.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R

/**
 * The expanded island's cards, one shape for each kind of activity, in the island's text
 * colour ([fg]) and accent. Plain views; the controller wires what they do.
 */
class IslandCards(private val context: Context, private val fg: Int, private val accent: Int) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()
    private val dim = (fg and 0x00FFFFFF) or 0xB3000000.toInt()

    /** A button in the card: its label and what it does. */
    class Button(val label: CharSequence, val tone: Tone = Tone.PLAIN, val onClick: () -> Unit)
    enum class Tone { PLAIN, ACCENT, GREEN, RED }

    // ------------------------------------------------------------------ building blocks

    fun column(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18f), dp(16f), dp(18f), dp(14f))
    }

    /** [picture] (or a [glyph]) beside a title, a subtitle and an optional third line. */
    fun header(picture: Drawable?, glyph: IslandView.Glyph, emoji: String?, title: CharSequence?, subtitle: CharSequence?, third: CharSequence? = null, trailing: View? = null, big: Boolean = false): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val size = dp(if (big) 64f else 48f)
        when {
            picture != null -> row.addView(ImageView(context).apply {
                setImageDrawable(picture)
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = rounded(12f)
                clipToOutline = true
            }, LinearLayout.LayoutParams(size, size))
            emoji != null -> row.addView(TextView(context).apply {
                text = emoji
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (big) 40f else 30f)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }, LinearLayout.LayoutParams(size, size))
            glyph != IslandView.Glyph.NONE -> row.addView(GlyphView(context).apply { kind = glyph; color = accent }, LinearLayout.LayoutParams(dp(36f), dp(36f)))
        }
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        title?.let { words.addView(text(it, 17f, bold = true, lines = 2)) }
        subtitle?.takeIf { it.isNotEmpty() }?.let { words.addView(text(it, 14f, color = dim, lines = 2)) }
        third?.takeIf { it.isNotEmpty() }?.let { words.addView(text(it, 13f, color = dim, lines = 1)) }
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f) })
        trailing?.let { row.addView(it) }
        return row
    }

    fun text(s: CharSequence, sp: Float, bold: Boolean = false, color: Int = fg, lines: Int = 1): TextView = TextView(context).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    /** A row of pill buttons, centred. */
    fun buttons(list: List<Button>): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        list.forEachIndexed { i, b ->
            row.addView(TextView(context).apply {
                text = b.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                val (fill, ink) = when (b.tone) {
                    Tone.PLAIN -> ((fg and 0x00FFFFFF) or 0x26000000) to fg
                    Tone.ACCENT -> accent to IslandModel.readableOn(accent)
                    Tone.GREEN -> GREEN to WHITE
                    Tone.RED -> RED to WHITE
                }
                setTextColor(ink)
                background = GradientDrawable().apply { setColor(fill); cornerRadius = 999f }
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                setOnClickListener { b.onClick() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(8f)
            })
        }
        return row
    }

    /** A round icon button: answer, decline, play. */
    fun round(icon: Int, desc: Int, fill: Int, ink: Int, sizeDp: Float, rotate: Float = 0f, onClick: () -> Unit): ImageButton = ImageButton(context).apply {
        setImageResource(icon)
        setColorFilter(ink)
        rotation = rotate
        contentDescription = context.getString(desc)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = dp(sizeDp * 0.22f)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        setOnClickListener { onClick() }
    }

    fun icon(icon: Drawable?, desc: CharSequence, sizeDp: Float, onClick: () -> Unit): ImageButton = ImageButton(context).apply {
        setImageDrawable(icon)
        setColorFilter(fg)
        contentDescription = desc
        background = null
        scaleType = ImageView.ScaleType.FIT_CENTER
        val p = dp(sizeDp * 0.2f)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        setOnClickListener { onClick() }
    }

    /**
     * Longer text (a notification's body) that wraps and, past [maxHeightPx], scrolls inside
     * the card instead of making it taller.
     */
    fun body(s: CharSequence, maxHeightPx: Int): android.widget.ScrollView {
        val scroll = object : android.widget.ScrollView(context) {
            override fun onMeasure(w: Int, h: Int) {
                val mode = MeasureSpec.getMode(h)
                val size = MeasureSpec.getSize(h)
                val cap = if (mode == MeasureSpec.UNSPECIFIED) maxHeightPx else minOf(size, maxHeightPx)
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            }
        }
        scroll.isVerticalScrollBarEnabled = true
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(TextView(context).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(fg)
        })
        return scroll
    }

    /** A line of the status card: a quiet [label] at the start, its [value] at the end. */
    fun info(label: CharSequence, value: CharSequence): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(text(label, 14f, color = dim), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(text(value, 14f, bold = true).apply { gravity = Gravity.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f) })
        return row
    }

    fun space(heightDp: Float): View = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(heightDp)) }

    fun LinearLayout.add(v: View, topDp: Float = 0f) {
        val lp = v.layoutParams as? LinearLayout.LayoutParams
            ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(topDp)
        addView(v, lp)
    }

    // ------------------------------------------------------------------ media

    /** The media card's live parts, for the controller to tick and wire. */
    class Media(
        val view: View,
        val seek: SeekBar,
        val position: TextView,
        val duration: TextView,
        val play: ImageButton,
        val wave: WaveformView,
    ) {
        var durationMs = 0L
    }

    fun media(
        art: Drawable?, title: CharSequence, artist: CharSequence, playing: Boolean,
        custom: List<Pair<Drawable?, Pair<CharSequence, () -> Unit>>>,
        onPrev: () -> Unit, onPlay: () -> Unit, onNext: () -> Unit, onSeek: (Long) -> Unit,
        footer: Button,
    ): Media {
        val col = column()
        val wave = WaveformView(context).apply { color = accent; this.playing = playing; layoutParams = LinearLayout.LayoutParams(dp(28f), dp(20f)) }
        col.add(header(art, IslandView.Glyph.MUSIC, null, title, artist, trailing = wave, big = true))
        val position = text("0:00", 12f, color = dim)
        val duration = text("0:00", 12f, color = dim)
        val seek = SeekBar(context).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(fg)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(dim)
            contentDescription = context.getString(R.string.island_seek)
        }
        lateinit var holder: Media
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                val d = holder.durationMs
                if (fromUser && d > 0) position.text = IslandModel.trackTime(d * value / 1000)
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) {
                val d = holder.durationMs
                if (d > 0) onSeek(d * bar.progress / 1000)
            }
        })
        val seekRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        seekRow.addView(position)
        seekRow.addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        seekRow.addView(duration)
        col.add(seekRow, 10f)

        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        custom.getOrNull(0)?.let { (d, l) -> controls.addView(icon(d, l.first, 40f, l.second)) }
        controls.addView(icon(context.getDrawable(R.drawable.ic_skip_prev), context.getString(R.string.island_previous), 48f, onPrev))
        val play = round(if (playing) R.drawable.ic_pause else R.drawable.ic_play, R.string.island_play_pause, fg, IslandModel.readableOn(fg), 56f, onClick = onPlay)
        controls.addView(play, LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginStart = dp(16f); marginEnd = dp(16f) })
        controls.addView(icon(context.getDrawable(R.drawable.ic_skip_next), context.getString(R.string.island_next), 48f, onNext))
        custom.getOrNull(1)?.let { (d, l) -> controls.addView(icon(d, l.first, 40f, l.second)) }
        col.add(controls, 6f)
        col.add(buttons(listOf(footer)), 8f)
        holder = Media(col, seek, position, duration, play, wave)
        return holder
    }

    /** The media card's position: [positionMs] of [durationMs] (0: unknown, no bar). */
    fun setProgress(m: Media, positionMs: Long, durationMs: Long) {
        m.durationMs = durationMs
        val known = durationMs > 0
        m.seek.isEnabled = known
        m.seek.alpha = if (known) 1f else 0.4f
        if (!m.seek.isPressed) m.seek.progress = if (known) (positionMs * 1000 / durationMs).toInt().coerceIn(0, 1000) else 0
        m.position.text = IslandModel.trackTime(positionMs)
        m.duration.text = if (known) IslandModel.trackTime(durationMs) else "--:--"
    }

    // ------------------------------------------------------------------ charging

    /** A battery bar filled to [level] %. */
    fun batteryBar(level: Int, charging: Boolean): View = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            paint.color = (fg and 0x00FFFFFF) or 0x33000000
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, paint)
            paint.color = if (level <= 15 && !charging) RED else GREEN
            canvas.drawRoundRect(RectF(0f, 0f, width * level.coerceIn(0, 100) / 100f, height.toFloat()), r, r, paint)
        }
    }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10f)) }

    // ------------------------------------------------------------------ reply

    /** A reply box with a send button; [onSend] gets the text. */
    fun reply(hint: CharSequence, onSend: (String) -> Unit): Pair<View, EditText> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor((fg and 0x00FFFFFF) or 0x1F000000); cornerRadius = 999f }
            setPadding(dp(14f), 0, dp(4f), 0)
        }
        val box = EditText(context).apply {
            this.hint = hint
            setHintTextColor(dim)
            setTextColor(fg)
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            imeOptions = EditorInfo.IME_ACTION_SEND
            maxLines = 3
        }
        fun send() {
            val t = box.text.toString().trim()
            if (t.isNotEmpty()) onSend(t)
        }
        box.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { send(); true } else false }
        row.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(round(R.drawable.ic_arrow_up, R.string.island_send, accent, IslandModel.readableOn(accent), 36f) { send() })
        return row to box
    }

    private fun rounded(r: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r * density)
    }

    companion object {
        const val GREEN = 0xFF34C759.toInt()
        const val RED = 0xFFFF3B30.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
