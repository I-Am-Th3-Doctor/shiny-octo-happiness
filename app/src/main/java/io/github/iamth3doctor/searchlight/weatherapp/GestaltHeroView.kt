package io.github.iamth3doctor.searchlight.weatherapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.weather.GestaltArt
import io.github.iamth3doctor.searchlight.weather.GestaltArt.Dial
import io.github.iamth3doctor.searchlight.weather.WeatherText
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The flat skins' front page (Gestalt: bold flat yellow, big black type). Top to bottom: the city
 * and the condition (three page dots at the right), an alert banner when one is in effect, the
 * circle with the halftone dot cloud (its density the real cloud cover) inside a tick ring that is a
 * dial (wind, the sun, humidity), the temperature big with the high and low beside it and the
 * feels-like and pressure under it, when rain is coming, the hourly strip (temperature bars, the
 * hour's rain in dots), and the tabs (Today, Forecast, Dials) with a search circle.
 */
class GestaltHeroView(context: Context, private val skin: FlatSkin) : LinearLayout(context) {

    /** What the page shows. */
    data class Model(
        val city: String,
        val condition: String,
        val temp: String,
        val high: String?,
        val low: String?,
        /** "Feels 44° · 30.02 inHg" */
        val details: String?,
        /** "Rain around 3 PM", when rain is coming or falling; null when dry. */
        val rain: String?,
        /** 0..1 */
        val cover: Double,
        val dial: Dial,
        /** Where the dial's bold tick sits (degrees clockwise from the top); null: none. */
        val dialAngle: Double?,
        /** For humidity: the ring filled this far (0..360). */
        val dialFill: Double?,
        val dialCaption: String,
        val bars: List<GestaltArt.Bar>,
        /** Each bar's label (time, temperature), or null for none. */
        val labels: List<Pair<String, String>?>,
        val alert: String?,
    )

    enum class Tab { TODAY, FORECAST, DIALS }

    var onTab: ((Tab) -> Unit)? = null
        set(value) { field = value; tabs.onTab = value }
    var onSearch: (() -> Unit)? = null
        set(value) { field = value; tabs.onSearch = value }
    var onDetails: (() -> Unit)? = null
    var onAlert: (() -> Unit)? = null

    /** The tab showing (the page dots follow it). */
    var tab = Tab.TODAY
        set(value) { field = value; tabs.active = value; pageDots.active = value.ordinal }

    private val f = FlatType(context, skin)

    val city = f.text(30f, FlatType.BLACK).apply { tag = "weather_gestalt_city"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
    val condition = f.text(19f, FlatType.MEDIUM).apply { tag = "weather_gestalt_condition" }
    val alert = f.banner().apply {
        visibility = View.GONE
        tag = "weather_gestalt_alert"
        setOnClickListener { onAlert?.invoke() }
    }
    val dial = DialView(context, skin).apply { tag = "weather_gestalt_dial" }
    val temp = f.text(112f, FlatType.BLACK).apply {
        tag = "weather_gestalt_temp"
        includeFontPadding = false
        letterSpacing = -0.03f
        isSingleLine = true
    }
    val high = f.text(19f, FlatType.BOLD).apply { tag = "weather_gestalt_high" }
    val low = f.text(19f, FlatType.BOLD).apply { tag = "weather_gestalt_low" }
    val details = f.text(14f, FlatType.MEDIUM).apply { tag = "weather_gestalt_details" }
    val rain = f.text(14f, FlatType.BOLD).apply { tag = "weather_gestalt_rain"; visibility = View.GONE }
    val strip = StripView(context, skin).apply { tag = "weather_gestalt_strip" }
    private val pageDots = PageDots(context, skin)
    var onRefresh: (() -> Unit)? = null
    val refresh = FlatRefreshButton(context, fill = skin.paper, ring = skin.ink, ink = skin.ink).apply {
        tag = "weather_gestalt_hero_refresh"
        setOnClickListener { onRefresh?.invoke() }
    }
    /** A tapped refresh failed: a short note in the banner's style, gone after a few seconds. */
    val refreshNote = f.banner().apply {
        tag = "weather_gestalt_hero_refresh_note"
        text = context.getString(R.string.weather_refresh_failed)
        visibility = View.GONE
    }
    private val hideNote = Runnable { refreshNote.visibility = View.GONE }
    fun showRefreshFailed() {
        removeCallbacks(hideNote)
        refreshNote.visibility = View.VISIBLE
        postDelayed(hideNote, 4_000L)
    }
    private val tabs = FlatTabBar(context, skin)

    init {
        orientation = VERTICAL
        setBackgroundColor(skin.paper)
        tag = "weather_gestalt"
        val m = f.dp(24f).toInt()
        setPadding(m, f.dp(16f).toInt(), m, f.dp(12f).toInt())
        isClickable = true

        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(city, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(pageDots, LayoutParams(f.dp(52f).toInt(), f.dp(16f).toInt()).apply { marginStart = f.dp(12f).toInt() })
        // Refresh, at the row's end: the yellow circle ringed in black, a bold black arrow.
        val r = f.dp(40f).toInt()
        top.addView(refresh, LayoutParams(r, r).apply { marginStart = f.dp(12f).toInt() })
        addView(top, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = f.dp(8f).toInt() })
        addView(refreshNote, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = f.dp(6f).toInt() })
        addView(condition, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(alert, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = f.dp(10f).toInt() })

        // Tap the circle: the next dial, as the Dials tab.
        dial.setOnClickListener { onTab?.invoke(Tab.DIALS) }
        addView(dial, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = f.dp(8f).toInt() })

        val now = LinearLayout(context).apply { orientation = VERTICAL; tag = "weather_gestalt_now" }
        val tempRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.BOTTOM }
        tempRow.addView(temp, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val hiLo = LinearLayout(context).apply { orientation = VERTICAL }
        hiLo.addView(high)
        hiLo.addView(low)
        tempRow.addView(hiLo, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = f.dp(18f).toInt(); bottomMargin = f.dp(14f).toInt()
        })
        now.addView(tempRow)
        now.addView(details)
        now.addView(rain)
        now.setOnClickListener { onDetails?.invoke() }
        addView(now, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        strip.setOnClickListener { onDetails?.invoke() }
        addView(strip, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, f.dp(112f).toInt()).apply { topMargin = f.dp(6f).toInt() })

        addView(tabs, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = f.dp(14f).toInt() })
        tab = Tab.TODAY
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // As big as the width allows, with the high and low beside it.
        temp.setTextSize(TypedValue.COMPLEX_UNIT_PX, min(f.sp(112f), (w - paddingLeft - paddingRight) * 0.30f))
    }

    fun show(m: Model) {
        city.text = m.city
        condition.text = m.condition
        temp.text = m.temp
        high.text = m.high?.let { context.getString(R.string.weather_gestalt_high, it) } ?: ""
        low.text = m.low?.let { context.getString(R.string.weather_gestalt_low, it) } ?: ""
        details.text = m.details ?: ""
        details.visibility = if (m.details != null) View.VISIBLE else View.GONE
        rain.text = m.rain ?: ""
        rain.visibility = if (m.rain != null) View.VISIBLE else View.GONE
        alert.text = m.alert ?: ""
        alert.visibility = if (m.alert != null) View.VISIBLE else View.GONE
        dial.show(m.cover, m.dialAngle, m.dialFill, m.dialCaption)
        dial.contentDescription = "${m.condition}. ${m.dialCaption}"
        strip.show(m.bars, m.labels)
        contentDescription = context.getString(R.string.weather_gestalt_desc, m.temp + "F", m.condition, m.city)
    }

    companion object {
        /** The labels under the strip: every [every]th bar, from now. */
        fun labelsFor(bars: List<GestaltArt.Bar>, nowLabel: String, every: Int = 2, hour: (Long) -> String): List<Pair<String, String>?> =
            bars.mapIndexed { k, b ->
                if (k % every != 0) null else (if (b.now) nowLabel else hour(b.time)) to "${WeatherText.f(b.tempC)}°"
            }
    }
}

/** The flat skins' type: the system sans in heavy weights, all in the skin's ink. */
class FlatType(private val context: Context, private val skin: FlatSkin) {
    private val metrics = context.resources.displayMetrics
    fun dp(v: Float) = v * metrics.density
    fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, metrics)

    fun text(size: Float, weight: Int, dim: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(size))
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        setTextColor(if (dim) skin.inkDim else skin.ink)
    }

    /** A small label in capitals. */
    fun label(text: String) = text(12f, BOLD).apply { this.text = text.uppercase(); letterSpacing = 0.1f }

    /** An ink pill in paper type: the alert banner. */
    fun banner() = text(14f, BOLD).apply {
        setTextColor(skin.paper)
        letterSpacing = 0.06f
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        background = GradientDrawable().apply { cornerRadius = 999f; setColor(skin.ink) }
        val p = dp(8f).toInt()
        setPadding(p * 2, p, p * 2, p)
    }

    /** A flat ink rule. */
    fun rule() = View(context).apply { setBackgroundColor(skin.ink) }

    companion object {
        const val BLACK = 900
        const val HEAVY = 800
        const val BOLD = 700
        const val MEDIUM = 500
    }
}

/**
 * A flat round refresh button for a themed front page: the refresh arrow, and a spinner in its
 * place while a refresh runs (whichever button started it). [fill] the circle (null: none),
 * [ring] its outline (null: none), [ink] the arrow and spinner.
 */
class FlatRefreshButton(context: Context, fill: Int?, ring: Int?, ink: Int, ringDp: Float = 2.5f, arrowPadDp: Float = 9f) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val icon = ImageView(context).apply {
        setImageResource(R.drawable.ic_refresh)
        setColorFilter(ink)
        val p = (arrowPadDp * density).toInt()
        setPadding(p, p, p, p)
    }
    private val spinner = SpinnerView(context).apply { color = ink; visibility = View.GONE }

    /** A refresh is running: the spinner instead of the arrow. */
    var running = false
        set(value) {
            field = value
            icon.visibility = if (value) View.GONE else View.VISIBLE
            spinner.visibility = if (value) View.VISIBLE else View.GONE
            contentDescription = context.getString(if (value) R.string.weather_refreshing else R.string.weather_refresh)
        }

    init {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (fill != null) setColor(fill)
            if (ring != null) setStroke((ringDp * density).toInt(), ring)
        }
        contentDescription = context.getString(R.string.weather_refresh)
        isClickable = true
        addView(icon, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val inner = (18 * density).toInt()
        addView(spinner, LayoutParams(inner, inner, Gravity.CENTER))
    }
}

/** Three dots, the page showing filled. */
class PageDots(context: Context, skin: FlatSkin) : View(context) {
    var active = 0
        set(value) { field = value; invalidate() }
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.ink }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.ink; style = Paint.Style.STROKE; strokeWidth = 1.8f * density }
    override fun onDraw(canvas: Canvas) {
        val r = 4.5f * density
        val gap = (width - 2 * r) / 2
        for (i in 0 until 3) {
            val x = r + i * gap
            val y = height / 2f
            if (i == active) canvas.drawCircle(x, y, r, fill) else canvas.drawCircle(x, y, r - ring.strokeWidth / 2, ring)
        }
    }
}

/** The tabs (Today, Forecast, Dials), the one showing an ink pill, and the search circle. */
class FlatTabBar(context: Context, private val skin: FlatSkin) : LinearLayout(context) {
    var onTab: ((GestaltHeroView.Tab) -> Unit)? = null
    var onSearch: (() -> Unit)? = null
    var active = GestaltHeroView.Tab.TODAY
        set(value) { field = value; style() }
    private val f = FlatType(context, skin)
    private val tabs = GestaltHeroView.Tab.entries.associateWith { t ->
        f.text(17f, FlatType.BOLD).apply {
            gravity = Gravity.CENTER
            val p = f.dp(14f).toInt()
            setPadding(p, 0, p, 0)
            text = context.getString(when (t) {
                GestaltHeroView.Tab.TODAY -> R.string.weather_gestalt_today
                GestaltHeroView.Tab.FORECAST -> R.string.weather_gestalt_forecast
                GestaltHeroView.Tab.DIALS -> R.string.weather_gestalt_dials
            })
            tag = "weather_gestalt_tab_" + t.name.lowercase()
            setOnClickListener { onTab?.invoke(t) }
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val h = f.dp(44f).toInt()
        for (t in GestaltHeroView.Tab.entries) addView(tabs.getValue(t), LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = f.dp(4f).toInt() })
        addView(View(context), LayoutParams(0, 1, 1f))
        val s = f.dp(52f).toInt()
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(skin.ink)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(f.dp(2.5f).toInt(), skin.ink) }
            val p = f.dp(12f).toInt()
            setPadding(p, p, p, p)
            contentDescription = context.getString(R.string.weather_gestalt_search_desc)
            tag = "weather_gestalt_search"
            setOnClickListener { onSearch?.invoke() }
        }, LayoutParams(s, s))
        style()
    }

    private fun style() {
        for ((t, v) in tabs) {
            val on = t == active
            v.setTextColor(if (on) skin.paper else skin.ink)
            v.background = if (on) GradientDrawable().apply { cornerRadius = 999f; setColor(skin.ink) } else null
            v.isSelected = on
        }
    }
}

/**
 * The circle: the halftone cloud inside (unless [cloud] is off), the tick ring round it, the dial's
 * bold tick and caption. Small, without the cloud, it's a row's dial on the conditions screen.
 */
class DialView(context: Context, skin: FlatSkin, private val cloud: Boolean = true) : View(context) {
    private val density = resources.displayMetrics.density
    private var dots: List<GestaltArt.Dot> = emptyList()
    private var angle: Double? = null
    private var fill: Double? = null
    private var caption = ""
    private val ink = skin.ink
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.1f
    }

    fun show(cover: Double, angle: Double?, fill: Double?, caption: String) {
        dots = if (cloud) GestaltArt.cloudDots(cover) else emptyList()
        this.angle = angle
        this.fill = fill
        this.caption = caption
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val ring = min(width, height) / 2f - 4 * density
        if (ring <= 0) return
        val small = ring < 48 * density
        val circle = ring * 0.80f
        // The circle.
        line.strokeWidth = (if (small) 1.6f else 2.5f) * density
        line.alpha = 255
        canvas.drawCircle(cx, cy, circle, line)
        // The cloud, in dots.
        val s = circle * 0.9f
        for (d in dots) canvas.drawCircle(cx + d.x * s, cy + d.y * s, d.r * s, dotPaint)
        // The tick ring, longer at the quarters; filled in up to [fill] when there is one.
        val ticks = if (small) 36 else 60
        for (i in 0 until ticks) {
            val a = i * 360.0 / ticks
            val quarter = i % (ticks / 4) == 0
            val filled = fill?.let { a < it } ?: true
            line.strokeWidth = (if (quarter) 2.6f else 1.8f) * density * (if (small) 0.7f else 1f)
            line.alpha = if (filled) 255 else 70
            tick(canvas, cx, cy, a, if (quarter) ring * 0.85f else ring * 0.88f, ring * 0.97f)
        }
        // The dial's bold tick.
        angle?.let {
            line.alpha = 255
            line.strokeWidth = (if (small) 4f else 7f) * density
            tick(canvas, cx, cy, it, ring * 0.82f, ring)
        }
        // What the dial is showing, under the cloud.
        if (caption.isNotEmpty()) {
            label.textSize = (11.5f * density).coerceAtMost(circle * 0.11f)
            canvas.drawText(caption.uppercase(), cx, cy + circle * 0.68f, label)
        }
    }

    private fun tick(canvas: Canvas, cx: Float, cy: Float, deg: Double, from: Float, to: Float) {
        val r = Math.toRadians(deg)
        val dx = sin(r).toFloat()
        val dy = -cos(r).toFloat()
        canvas.drawLine(cx + dx * from, cy + dy * from, cx + dx * to, cy + dy * to, line)
    }
}

/**
 * The hourly curve: a bar per hour (its height the temperature), bold for now and the day's high,
 * the hour's precipitation as a column of dots beside it (its height the amount), and labels under
 * the bars given one.
 */
class StripView(context: Context, skin: FlatSkin) : View(context) {
    private val density = resources.displayMetrics.density
    private var bars: List<GestaltArt.Bar> = emptyList()
    private var labels: List<Pair<String, String>?> = emptyList()
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.ink; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val drop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.ink }
    private val time = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = skin.ink; typeface = Typeface.create(Typeface.DEFAULT, 500, false); textAlign = Paint.Align.CENTER
    }
    private val deg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = skin.ink; typeface = Typeface.create(Typeface.DEFAULT, 800, false); textAlign = Paint.Align.CENTER
    }

    /** The precipitation drawn (tests). */
    val rainBars: Int get() = bars.count { it.precipMm > 0.0 }

    fun show(bars: List<GestaltArt.Bar>, labels: List<Pair<String, String>?>) {
        this.bars = bars
        this.labels = labels
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (bars.isEmpty()) return
        time.textSize = 12.5f * density
        deg.textSize = 15f * density
        val labelH = if (labels.any { it != null }) 40 * density else 4 * density
        val baseline = height - labelH
        val top = 6 * density
        val lo = bars.minOf { it.tempC }
        val hi = bars.maxOf { it.tempC }
        // Rain: a full column at 2.5 mm/h (a heavy hour) or the most there is.
        val wettest = maxOf(2.5, bars.maxOf { it.precipMm })
        val pad = 20 * density
        val n = bars.size
        val step = if (n > 1) (width - 2 * pad) / (n - 1) else 0f
        val thin = if (step < 18 * density) 2f else 3f
        val heavyW = if (step < 18 * density) 5f else 8f
        val dotR = (minOf(step * 0.18f, 2.2f * density)).coerceAtLeast(1.2f * density)
        for ((k, b) in bars.withIndex()) {
            val x = if (n > 1) pad + k * step else width / 2f
            val f = if (hi > lo) ((b.tempC - lo) / (hi - lo)).toFloat() else 0.6f
            val h = (baseline - top) * (0.35f + 0.65f * f)
            val heavy = b.now || b.high
            bar.strokeWidth = (if (heavy) heavyW else thin) * density
            canvas.drawLine(x, baseline, x, baseline - h, bar)
            if (b.precipMm > 0.0) {
                // The hour's rain: dots stacked up from the baseline, beside its bar.
                val rx = x + bar.strokeWidth / 2 + dotR * 1.8f
                val column = (baseline - top) * (b.precipMm / wettest).toFloat().coerceIn(0.08f, 1f)
                var y = baseline - dotR
                while (y > baseline - column) {
                    canvas.drawCircle(rx, y, dotR, drop)
                    y -= dotR * 3f
                }
            }
            labels.getOrNull(k)?.let { (t, d) ->
                val tx = x.coerceIn(pad, width - pad)
                canvas.drawText(t, tx, baseline + 17 * density, time)
                canvas.drawText(d, tx, baseline + 36 * density, deg)
            }
        }
    }
}
