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
 * The Gestalt front page: bold flat yellow, big black type. Top to bottom: the city and the
 * condition (three page dots at the right), the circle with the halftone dot cloud (its density the
 * real cloud cover) inside a tick ring that is a dial (wind, the sun, humidity), the temperature big
 * with the high and low beside it, the hourly strip, and the tabs (Today, Forecast, Dials) with a
 * search circle. An alternative to the living scene, chosen on the Places screen.
 */
class GestaltHeroView(context: Context) : LinearLayout(context) {

    /** What the page shows. */
    data class Model(
        val city: String,
        val condition: String,
        val temp: String,
        val high: String?,
        val low: String?,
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
    var onSearch: (() -> Unit)? = null
    var onDetails: (() -> Unit)? = null
    var onAlert: (() -> Unit)? = null

    /** The tab showing (the page dots follow it). */
    var tab = Tab.TODAY
        set(value) { field = value; styleTabs(); pageDots.invalidate() }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val black = Typeface.create(Typeface.DEFAULT, 900, false)
    private val bold = Typeface.create(Typeface.DEFAULT, 700, false)
    private val medium = Typeface.create(Typeface.DEFAULT, 500, false)

    val city = text(sp(30f), black).apply { tag = "weather_gestalt_city"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
    val condition = text(sp(19f), medium).apply { tag = "weather_gestalt_condition" }
    val alert = text(sp(14f), bold).apply {
        setTextColor(YELLOW)
        letterSpacing = 0.06f
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        background = GradientDrawable().apply { cornerRadius = 999f; setColor(INK) }
        val p = dp(8f).toInt()
        setPadding(p * 2, p, p * 2, p)
        visibility = View.GONE
        tag = "weather_gestalt_alert"
        setOnClickListener { onAlert?.invoke() }
    }
    val dial = DialView(context).apply { tag = "weather_gestalt_dial" }
    val temp = text(sp(112f), black).apply {
        tag = "weather_gestalt_temp"
        includeFontPadding = false
        letterSpacing = -0.03f
        isSingleLine = true
    }
    val high = text(sp(19f), bold).apply { tag = "weather_gestalt_high" }
    val low = text(sp(19f), bold).apply { tag = "weather_gestalt_low" }
    val strip = StripView(context).apply { tag = "weather_gestalt_strip" }
    private val pageDots = PageDots(context)
    private val tabs = Tab.entries.associateWith { t ->
        text(sp(17f), bold).apply {
            gravity = Gravity.CENTER
            val p = dp(14f).toInt()
            setPadding(p, 0, p, 0)
            text = context.getString(when (t) {
                Tab.TODAY -> R.string.weather_gestalt_today
                Tab.FORECAST -> R.string.weather_gestalt_forecast
                Tab.DIALS -> R.string.weather_gestalt_dials
            })
            tag = "weather_gestalt_tab_" + t.name.lowercase()
            setOnClickListener { onTab?.invoke(t) }
        }
    }
    val search = ImageView(context).apply {
        setImageResource(R.drawable.ic_search)
        setColorFilter(INK)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(2.5f).toInt(), INK) }
        val p = dp(12f).toInt()
        setPadding(p, p, p, p)
        contentDescription = context.getString(R.string.weather_gestalt_search_desc)
        tag = "weather_gestalt_search"
        setOnClickListener { onSearch?.invoke() }
    }

    private fun text(size: Float, face: Typeface) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        typeface = face
        setTextColor(INK)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(YELLOW)
        tag = "weather_gestalt"
        val m = dp(24f).toInt()
        setPadding(m, dp(16f).toInt(), m, dp(12f).toInt())
        isClickable = true

        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(city, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(pageDots, LayoutParams(dp(52f).toInt(), dp(16f).toInt()).apply { marginStart = dp(12f).toInt() })
        addView(top, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f).toInt() })
        addView(condition, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(alert, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f).toInt() })

        // Tap the circle: the next dial, as the Dials tab.
        dial.setOnClickListener { onTab?.invoke(Tab.DIALS) }
        addView(dial, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8f).toInt() })

        val tempRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.BOTTOM }
        tempRow.addView(temp, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val hiLo = LinearLayout(context).apply { orientation = VERTICAL }
        hiLo.addView(high)
        hiLo.addView(low)
        tempRow.addView(hiLo, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(18f).toInt(); bottomMargin = dp(14f).toInt()
        })
        tempRow.setOnClickListener { onDetails?.invoke() }
        tempRow.tag = "weather_gestalt_now"
        addView(tempRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        strip.setOnClickListener { onDetails?.invoke() }
        addView(strip, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(112f).toInt()).apply { topMargin = dp(6f).toInt() })

        val bottom = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val h = dp(44f).toInt()
        for (t in Tab.entries) bottom.addView(tabs.getValue(t), LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = dp(4f).toInt() })
        bottom.addView(View(context), LayoutParams(0, 1, 1f))
        val s = dp(52f).toInt()
        bottom.addView(search, LayoutParams(s, s))
        addView(bottom, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f).toInt() })
        styleTabs()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // As big as the width allows, with the high and low beside it.
        temp.setTextSize(TypedValue.COMPLEX_UNIT_PX, min(sp(112f), (w - paddingLeft - paddingRight) * 0.30f))
    }

    private fun styleTabs() {
        for ((t, v) in tabs) {
            val on = t == tab
            v.setTextColor(if (on) YELLOW else INK)
            v.background = if (on) GradientDrawable().apply { cornerRadius = 999f; setColor(INK) } else null
            v.isSelected = on
        }
    }

    fun show(m: Model) {
        city.text = m.city
        condition.text = m.condition
        temp.text = m.temp
        high.text = m.high?.let { context.getString(R.string.weather_gestalt_high, it) } ?: ""
        low.text = m.low?.let { context.getString(R.string.weather_gestalt_low, it) } ?: ""
        alert.text = m.alert ?: ""
        alert.visibility = if (m.alert != null) View.VISIBLE else View.GONE
        dial.show(m.cover, m.dialAngle, m.dialFill, m.dialCaption)
        dial.contentDescription = "${m.condition}. ${m.dialCaption}"
        strip.show(m.bars, m.labels)
        contentDescription = context.getString(R.string.weather_gestalt_desc, m.temp + "F", m.condition, m.city)
    }

    /** Three dots, the tab showing filled. */
    private inner class PageDots(context: Context) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeWidth = dp(1.8f) }
        override fun onDraw(canvas: Canvas) {
            val r = dp(4.5f)
            val gap = (width - 2 * r) / 2
            for (i in 0 until 3) {
                val x = r + i * gap
                val y = height / 2f
                if (i == tab.ordinal) canvas.drawCircle(x, y, r, fill) else canvas.drawCircle(x, y, r - ring.strokeWidth / 2, ring)
            }
        }
    }

    /** The circle: the halftone cloud inside, the tick ring round it, the dial's bold tick and caption. */
    class DialView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private var dots: List<GestaltArt.Dot> = emptyList()
        private var angle: Double? = null
        private var fill: Double? = null
        private var caption = ""
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            typeface = Typeface.create(Typeface.DEFAULT, 700, false)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.1f
        }

        fun show(cover: Double, angle: Double?, fill: Double?, caption: String) {
            dots = GestaltArt.cloudDots(cover)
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
            val circle = ring * 0.80f
            // The circle.
            line.strokeWidth = 2.5f * density
            line.alpha = 255
            canvas.drawCircle(cx, cy, circle, line)
            // The cloud, in dots.
            val s = circle * 0.9f
            for (d in dots) canvas.drawCircle(cx + d.x * s, cy + d.y * s, d.r * s, dotPaint)
            // The tick ring: 60 ticks, longer at the quarters; for humidity, the % filled in.
            for (i in 0 until TICKS) {
                val a = i * 360.0 / TICKS
                val quarter = i % (TICKS / 4) == 0
                val filled = fill?.let { a < it } ?: true
                line.strokeWidth = (if (quarter) 2.6f else 1.8f) * density
                line.alpha = if (filled) 255 else 70
                tick(canvas, cx, cy, a, if (quarter) ring * 0.85f else ring * 0.88f, ring * 0.97f)
            }
            // The dial's bold tick.
            angle?.let {
                line.alpha = 255
                line.strokeWidth = 7f * density
                tick(canvas, cx, cy, it, ring * 0.82f, ring)
            }
            // What the dial is showing, under the cloud.
            label.textSize = (11.5f * density).coerceAtMost(circle * 0.11f)
            canvas.drawText(caption.uppercase(), cx, cy + circle * 0.68f, label)
        }

        private fun tick(canvas: Canvas, cx: Float, cy: Float, deg: Double, from: Float, to: Float) {
            val r = Math.toRadians(deg)
            val dx = sin(r).toFloat()
            val dy = -cos(r).toFloat()
            canvas.drawLine(cx + dx * from, cy + dy * from, cx + dx * to, cy + dy * to, line)
        }
    }

    /** The hourly strip: a bar per hour (its height the temperature), bold for now and the day's high; labels every two hours. */
    class StripView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private var bars: List<GestaltArt.Bar> = emptyList()
        private var labels: List<Pair<String, String>?> = emptyList()
        private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        private val time = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK; typeface = Typeface.create(Typeface.DEFAULT, 500, false); textAlign = Paint.Align.CENTER
        }
        private val deg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK; typeface = Typeface.create(Typeface.DEFAULT, 800, false); textAlign = Paint.Align.CENTER
        }

        fun show(bars: List<GestaltArt.Bar>, labels: List<Pair<String, String>?>) {
            this.bars = bars
            this.labels = labels
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (bars.isEmpty()) return
            time.textSize = 12.5f * density
            deg.textSize = 15f * density
            val labelH = 40 * density
            val baseline = height - labelH
            val top = 6 * density
            val lo = bars.minOf { it.tempC }
            val hi = bars.maxOf { it.tempC }
            val pad = 20 * density
            val n = bars.size
            val step = if (n > 1) (width - 2 * pad) / (n - 1) else 0f
            for ((k, b) in bars.withIndex()) {
                val x = if (n > 1) pad + k * step else width / 2f
                val f = if (hi > lo) ((b.tempC - lo) / (hi - lo)).toFloat() else 0.6f
                val h = (baseline - top) * (0.35f + 0.65f * f)
                val heavy = b.now || b.high
                bar.strokeWidth = (if (heavy) 8f else 3f) * density
                canvas.drawLine(x, baseline, x, baseline - h, bar)
                labels.getOrNull(k)?.let { (t, d) ->
                    val tx = x.coerceIn(pad, width - pad)
                    canvas.drawText(t, tx, baseline + 17 * density, time)
                    canvas.drawText(d, tx, baseline + 36 * density, deg)
                }
            }
        }
    }

    companion object {
        /** The flat yellow and the black. */
        const val YELLOW = 0xFFFFD60A.toInt()
        const val INK = 0xFF111111.toInt()
        private const val TICKS = 60

        /** The labels under the strip: every other bar, from now. */
        fun labelsFor(bars: List<GestaltArt.Bar>, nowLabel: String, hour: (Long) -> String): List<Pair<String, String>?> =
            bars.mapIndexed { k, b ->
                if (k % 2 != 0) null else (if (b.now) nowLabel else hour(b.time)) to "${WeatherText.f(b.tempC)}°"
            }
    }
}
