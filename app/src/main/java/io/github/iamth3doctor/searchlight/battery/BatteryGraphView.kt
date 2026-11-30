package io.github.iamth3doctor.searchlight.battery

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.weatherapp.Moonlight
import io.github.iamth3doctor.searchlight.weatherapp.SceneRenderer
import io.github.iamth3doctor.searchlight.weatherapp.WeatherFormat
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * The last 24 hours of charge, drawn like the weather's precipitation graph: a filled area under a
 * smooth line, the hours along the bottom, a marker for now. Its colour follows the charge (green,
 * amber under 20%, red under 10%); time on a charger is marked in warm sunlight on the curve, with a
 * faint band behind. Tap or drag across it and the charge and time at that point show over it.
 */
class BatteryGraphView(context: Context) : View(context) {

    var night = false
        set(value) { field = value; invalidate() }

    /** The readings drawn (the last 24 hours, and the one before). */
    var points: List<LevelPoint> = emptyList()
        private set
    private var sessions: List<Span> = emptyList()
    var nowMs = 0L
        private set

    /** The reading picked by a tap (null: none). */
    var picked: LevelPoint? = null
        private set
    /** A reading picked or let go. */
    var onPick: ((LevelPoint?) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val lexend = ResourcesCompat.getFont(context, R.font.lexend) ?: Typeface.DEFAULT
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = lexend; textSize = 10 * density }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val fg get() = if (night) Moonlight.INK else 0xFF1C1C21.toInt()
    private val dim get() = if (night) Moonlight.INK_DIM else 0x991C1C21.toInt()
    private val accent get() = if (night) Moonlight.ACCENT else 0xFF2A2A30.toInt()

    init {
        isClickable = true
        contentDescription = context.getString(R.string.battery_graph_desc)
    }

    fun update(all: List<LevelPoint>, now: Long) {
        nowMs = now
        points = BatteryLog.window(all, now)
        sessions = BatteryLog.chargingSessions(points, now)
        picked = picked?.let { p -> points.firstOrNull { it.time == p.time } }
        invalidate()
    }

    private val pad get() = 8 * density
    private val bottom get() = height - 16 * density
    private val top get() = 8 * density

    fun xOf(t: Long): Float = pad + (width - 2 * pad) * ((t - (nowMs - BatteryLog.DAY)).toFloat() / BatteryLog.DAY).coerceIn(0f, 1f)
    fun yOf(level: Double): Float = (bottom - level / 100.0 * (bottom - top)).toFloat()
    private fun timeAt(x: Float): Long = nowMs - BatteryLog.DAY + (((x - pad) / (width - 2 * pad)).coerceIn(0f, 1f) * BatteryLog.DAY).toLong()

    override fun onDraw(canvas: Canvas) {
        // The 50% and 100% guides, then the baseline.
        line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3 * density, 4 * density), 0f)
        line.strokeWidth = 1 * density
        line.color = SceneRenderer.withAlpha(dim, 0.35)
        for (lv in listOf(50.0, 100.0)) canvas.drawLine(pad, yOf(lv), width - pad, yOf(lv), line)
        line.pathEffect = null
        line.color = dim
        canvas.drawLine(pad, bottom, width - pad, bottom, line)
        // Hours every 6.
        text.color = dim
        val zone = ZoneId.systemDefault()
        val fmt = WeatherFormat.hour(context)
        val start = nowMs - BatteryLog.DAY
        var h = Instant.ofEpochMilli(start).atZone(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
        while (h.toInstant().toEpochMilli() < nowMs) {
            if (h.hour % 6 == 0) {
                val t = h.toInstant().toEpochMilli()
                val l = fmt.format(h)
                val tw = text.measureText(l)
                canvas.drawText(l, (xOf(t) - tw / 2).coerceIn(0f, width - tw), height - 3 * density, text)
            }
            h = h.plusHours(1)
        }
        val pts = points
        if (pts.isNotEmpty()) {
            // Time on a charger: a faint warm band behind.
            for (s in sessions) {
                fill.shader = null
                fill.color = SceneRenderer.withAlpha(BatteryMath.CHARGE, if (night) 0.16 else 0.2)
                canvas.drawRect(xOf(s.start), top, xOf(s.end), bottom, fill)
            }
            // The charge: points from the window's edge to now (the last reading held until now).
            val xy = pts.map { xOf(it.time.coerceAtLeast(start)) to yOf(it.level.toDouble()) } + (xOf(nowMs) to yOf(pts.last().level.toDouble()))
            val color = BatteryMath.levelColor(pts.last().level)
            smooth(xy)
            path.lineTo(xy.last().first, bottom)
            path.lineTo(xy.first().first, bottom)
            path.close()
            fill.shader = LinearGradient(0f, top, 0f, bottom, SceneRenderer.withAlpha(color, 0.5), SceneRenderer.withAlpha(color, 0.06), Shader.TileMode.CLAMP)
            canvas.drawPath(path, fill)
            fill.shader = null
            smooth(xy)
            line.color = color
            line.strokeWidth = 2.2f * density
            canvas.drawPath(path, line)
            // Charging stretches traced over it in sunlight.
            line.color = BatteryMath.CHARGE
            line.strokeWidth = 3f * density
            for (s in sessions) {
                val inS = xy.filterIndexed { i, _ -> val t = if (i < pts.size) pts[i].time else nowMs; t >= s.start && t <= s.end }
                if (inS.size >= 2) { smooth(inS); canvas.drawPath(path, line) }
            }
        }
        // Now.
        marker(canvas, xOf(nowMs), accent, 1.5f)
        // The picked point: its marker, and the charge and time over the graph.
        picked?.let { p ->
            val x = xOf(p.time.coerceAtLeast(start))
            marker(canvas, x, fg, 2f)
            fill.color = BatteryMath.levelColor(p.level)
            canvas.drawCircle(x, yOf(p.level.toDouble()), 4.5f * density, fill)
            val label = pickLabel(p)
            text.color = fg
            text.textSize = 12 * density
            val tw = text.measureText(label)
            val lx = (x - tw / 2).coerceIn(pad, width - pad - tw)
            val ly = top + 12 * density
            fill.color = if (night) 0xCC0D1732.toInt() else 0xD9FFFFFF.toInt()
            canvas.drawRoundRect(lx - 6 * density, ly - 13 * density, lx + tw + 6 * density, ly + 5 * density, 8 * density, 8 * density, fill)
            canvas.drawText(label, lx, ly, text)
            text.textSize = 10 * density
        }
    }

    /** "54% · 3:20 PM" (and "charging" when it was). */
    fun pickLabel(p: LevelPoint): String {
        val time = WeatherFormat.time(context).format(Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()))
        return "${p.level}% · $time" + if (p.charging) " · " + context.getString(R.string.battery_graph_charging) else ""
    }

    private fun smooth(points: List<Pair<Float, Float>>) {
        path.reset()
        points.forEachIndexed { i, (x, y) ->
            if (i == 0) path.moveTo(x, y) else {
                val (px, py) = points[i - 1]
                val mx = (px + x) / 2
                path.cubicTo(mx, py, mx, y, x, y)
            }
        }
    }

    private fun marker(canvas: Canvas, x: Float, color: Int, w: Float) {
        line.color = color
        line.strokeWidth = w * density
        canvas.drawLine(x, top, x, bottom, line)
    }

    private var downX = 0f
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; dragging = false; parent?.requestDisallowInterceptTouchEvent(true); return true }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > 6 * density) dragging = true
                if (dragging) touchAt(e.x)
                return true
            }
            MotionEvent.ACTION_UP -> { if (!dragging) { touchAt(e.x); performClick() }; dragging = false; return true }
            MotionEvent.ACTION_CANCEL -> { dragging = false; return true }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()

    /** A touch at [x]: the reading nearest that time is picked. */
    fun touchAt(x: Float) {
        val p = BatteryLog.nearest(points.filter { it.time >= nowMs - BatteryLog.DAY - BatteryLog.HOUR }, timeAt(x))
        picked = p
        onPick?.invoke(p)
        p?.let { announceForAccessibility(pickLabel(it)) }
        invalidate()
    }
}
