package io.github.iamth3doctor.searchlight.weatherapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The Juice-1 conditions page's small drawings: a line icon per reading, the sun's path, a fill
 * bar, a wind compass. Flat, one color each, drawn on a 24-unit grid.
 */
class MetricGlyph(context: Context, private val kind: Int) : View(context) {
    var color: Int = JuiceColors.TEAL_DEEP
        set(value) { field = value; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    /** For the moon: its age through the cycle (0 new, 0.5 full); drawn lit and dark as it is tonight. */
    var moonAge: Double? = null
        set(value) { field = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height) / 24f
        canvas.save()
        canvas.translate((width - 24 * s) / 2f, (height - 24 * s) / 2f)
        canvas.scale(s, s)
        p.color = color
        p.strokeWidth = 2f
        p.style = Paint.Style.STROKE
        path.reset()
        when (kind) {
            DROP -> {
                path.moveTo(12f, 3.5f)
                path.cubicTo(12f, 3.5f, 18.5f, 10.5f, 18.5f, 15f)
                path.cubicTo(18.5f, 18.6f, 15.6f, 21f, 12f, 21f)
                path.cubicTo(8.4f, 21f, 5.5f, 18.6f, 5.5f, 15f)
                path.cubicTo(5.5f, 10.5f, 12f, 3.5f, 12f, 3.5f)
                path.close()
                canvas.drawPath(path, p)
            }
            WIND -> {
                path.moveTo(3f, 9f); path.lineTo(15f, 9f); path.cubicTo(18.5f, 9f, 18.5f, 4f, 15f, 4f)
                path.moveTo(3f, 13f); path.lineTo(19f, 13f)
                path.moveTo(3f, 17f); path.lineTo(13f, 17f); path.cubicTo(16.5f, 17f, 16.5f, 22f, 13f, 22f)
                canvas.drawPath(path, p)
            }
            GAUGE -> {
                canvas.drawArc(RectF(3.5f, 6.5f, 20.5f, 23.5f), 180f, 180f, false, p)
                canvas.drawLine(12f, 15f, 16.5f, 10f, p)
                p.style = Paint.Style.FILL
                canvas.drawCircle(12f, 15f, 1.8f, p)
            }
            CLOUD -> {
                path.moveTo(7f, 18.5f); path.lineTo(17f, 18.5f)
                path.cubicTo(19.5f, 18.5f, 21f, 16.8f, 21f, 14.8f)
                path.cubicTo(21f, 12.8f, 19.4f, 11.2f, 17.4f, 11.2f)
                path.cubicTo(16.8f, 8.3f, 14.4f, 6.3f, 11.6f, 6.3f)
                path.cubicTo(8.6f, 6.3f, 6.2f, 8.6f, 6f, 11.5f)
                path.cubicTo(4.2f, 12f, 3f, 13.6f, 3f, 15.4f)
                path.cubicTo(3f, 17.1f, 4.4f, 18.5f, 6.2f, 18.5f)
                path.close()
                canvas.drawPath(path, p)
            }
            SUN -> {
                canvas.drawCircle(12f, 12f, 4.2f, p)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    canvas.drawLine(12f + 7f * cos(a).toFloat(), 12f + 7f * sin(a).toFloat(),
                        12f + 9.5f * cos(a).toFloat(), 12f + 9.5f * sin(a).toFloat(), p)
                }
            }
            MOON -> moonAge?.let { age -> drawPhase(canvas, age) } ?: run {
                val disc = Path().apply { addCircle(12f, 12f, 8.5f, Path.Direction.CW) }
                val bite = Path().apply { addCircle(17f, 8.5f, 7.5f, Path.Direction.CW) }
                disc.op(bite, Path.Op.DIFFERENCE)
                canvas.drawPath(disc, p)
            }
            EYE -> {
                path.moveTo(2.5f, 12f); path.quadTo(12f, 2.5f, 21.5f, 12f); path.quadTo(12f, 21.5f, 2.5f, 12f); path.close()
                canvas.drawPath(path, p)
                canvas.drawCircle(12f, 12f, 3f, p)
            }
            LEAF -> {
                path.moveTo(5f, 19f)
                path.cubicTo(5f, 10f, 11f, 4.5f, 20f, 4f)
                path.cubicTo(20f, 13f, 14.5f, 19f, 5f, 19f)
                path.close()
                canvas.drawPath(path, p)
                canvas.drawLine(4f, 20f, 13.5f, 10.5f, p)
            }
            THERMO -> {
                path.moveTo(9.8f, 14.2f); path.lineTo(9.8f, 5.2f)
                path.cubicTo(9.8f, 2.3f, 14.2f, 2.3f, 14.2f, 5.2f)
                path.lineTo(14.2f, 14.2f)
                path.addCircle(12f, 17.5f, 3.6f, Path.Direction.CW)
                canvas.drawPath(path, p)
                canvas.drawLine(12f, 9f, 12f, 16f, p)
            }
        }
        canvas.restore()
    }

    /**
     * The moon as it looks: a dark disc, the lit part filled on the side the sun is (right while
     * waxing, left while waning), its terminator an ellipse; the rim in the icon color.
     */
    private fun drawPhase(canvas: Canvas, age: Double) {
        val r = 8.5f
        val disc = RectF(12f - r, 12f - r, 12f + r, 12f + r)
        p.style = Paint.Style.FILL
        p.color = MOON_DARK
        canvas.drawOval(disc, p)
        val theta = 2 * Math.PI * (((age % 1.0) + 1.0) % 1.0)
        val lit = (1 - cos(theta)) / 2
        if (lit > 0.02) {
            val waxing = theta < Math.PI
            val crescent = lit < 0.5
            val rx = (r * kotlin.math.abs(cos(theta))).toFloat()
            path.reset()
            path.arcTo(disc, -90f, if (waxing) 180f else -180f, true)
            val term = RectF(12f - rx, 12f - r, 12f + rx, 12f + r)
            val sweep = when {
                waxing && crescent -> -180f
                waxing -> 180f
                crescent -> 180f
                else -> -180f
            }
            if (rx > 0.05f) path.arcTo(term, 90f, sweep, false) else path.lineTo(12f, 12f - r)
            path.close()
            p.color = MOON_LIT
            canvas.drawPath(path, p)
        }
        p.style = Paint.Style.STROKE
        p.color = color
        p.strokeWidth = 1.6f
        canvas.drawOval(disc, p)
    }

    companion object {
        const val MOON_DARK = 0xFF34343C.toInt()
        const val MOON_LIT = 0xFFFFEDB8.toInt()
        const val DROP = 0
        const val WIND = 1
        const val GAUGE = 2
        const val CLOUD = 3
        const val SUN = 4
        const val MOON = 5
        const val EYE = 6
        const val LEAF = 7
        const val THERMO = 8
    }
}

/** The sun's arc from sunrise (left) to sunset (right), the sun where it is now (dim below the horizon). */
class SunArcView(context: Context, private val fraction: Float, private val up: Boolean, private val ink: Int) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    override fun onDraw(canvas: Canvas) {
        val pad = 7 * d
        val w = width - 2 * pad
        val base = height - 4 * d
        val r = min(w / 2f, base - pad)
        val cx = width / 2f
        val oval = RectF(cx - w / 2f, base - r, cx + w / 2f, base + r)
        // The day's path, dashed, and the horizon.
        p.color = JuiceColors.HAIRLINE_DARK
        p.strokeWidth = 1.6f * d
        p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 3 * d), 0f)
        p.style = Paint.Style.STROKE
        canvas.drawArc(oval, 180f, 180f, false, p)
        p.pathEffect = null
        // The part of the day already gone, solid.
        p.color = JuiceColors.YELLOW_DEEP
        p.strokeWidth = 2.2f * d
        canvas.drawArc(oval, 180f, 180f * fraction, false, p)
        p.color = JuiceColors.HAIRLINE_DARK
        p.strokeWidth = 1.2f * d
        canvas.drawLine(0f, base, width.toFloat(), base, p)
        // The sun.
        val a = Math.toRadians(180.0 + 180.0 * fraction)
        val sx = cx + (w / 2f) * cos(a).toFloat()
        val sy = base + r * sin(a).toFloat()
        p.style = Paint.Style.FILL
        p.color = if (up) JuiceColors.YELLOW else JuiceColors.HAIRLINE_DARK
        canvas.drawCircle(sx, sy, 6 * d, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.4f * d
        p.color = if (up) JuiceColors.YELLOW_DEEP else ink
        canvas.drawCircle(sx, sy, 6 * d, p)
    }
}

/** A flat bar filled to a share (0..1) in teal. */
class FillBarView(context: Context, private val fraction: Float) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        p.color = JuiceColors.HAIRLINE
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, p)
        p.color = JuiceColors.TEAL
        val w = (width * fraction.coerceIn(0f, 1f)).coerceAtLeast(h)
        canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
    }
}

/** A small compass: N at the top, a teal arrow pointing the way the wind blows (from [fromDeg]). */
class WindCompassView(context: Context, private val fromDeg: Double, private val ink: Int, private val dim: Int) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 2 * d
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.4f * d
        p.color = JuiceColors.HAIRLINE_DARK
        canvas.drawCircle(cx, cy, r, p)
        // N.
        p.style = Paint.Style.FILL
        p.color = dim
        p.textSize = 9 * d
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        canvas.drawText("N", cx, cy - r + 10 * d, p)
        // The arrow, toward where the wind is going.
        canvas.save()
        canvas.rotate(((fromDeg + 180.0) % 360.0).toFloat(), cx, cy)
        p.color = JuiceColors.TEAL_DEEP
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.4f * d
        canvas.drawLine(cx, cy + r * 0.5f, cx, cy - r * 0.42f, p)
        path.reset()
        path.moveTo(cx, cy - r * 0.62f)
        path.lineTo(cx - r * 0.24f, cy - r * 0.26f)
        path.lineTo(cx + r * 0.24f, cy - r * 0.26f)
        path.close()
        p.style = Paint.Style.FILL
        canvas.drawPath(path, p)
        canvas.restore()
        p.color = ink
        canvas.drawCircle(cx, cy, 2 * d, p)
    }
}
