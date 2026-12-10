package io.github.iamth3doctor.searchlight.weatherapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.weather.JuiceArt
import io.github.iamth3doctor.searchlight.weather.JuiceArt.Tone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The Juice-1 style's flat colors: each tone's card, and the ink on it. */
object JuiceColors {
    const val YELLOW = 0xFFFFC72C.toInt()
    const val YELLOW_SHADE = 0xFFF0A818.toInt()
    const val YELLOW_DEEP = 0xFFD99200.toInt()
    const val TEAL = 0xFF00CDD4.toInt()
    const val ORANGE = 0xFFFF6A2C.toInt()
    const val HAIRLINE = 0xFFDADADF.toInt()
    const val HAIRLINE_DARK = 0xFFB8B8C0.toInt()
    /** Teal deep enough to read as a line on white. */
    const val TEAL_DEEP = 0xFF009AA1.toInt()
    /** A pale teal card (the conditions page's precipitation). */
    const val TEAL_TINT = 0xFFDDF6F7.toInt()
    const val GOOD = 0xFF2BB673.toInt()
    const val FAIR = 0xFFFFC72C.toInt()
    const val BAD = 0xFFE5484D.toInt()
    const val WORST = 0xFF8E4EC6.toInt()

    fun card(t: Tone): Int = when (t) {
        Tone.SUN -> YELLOW
        Tone.MOON -> 0xFFDCDCF6.toInt()
        Tone.PARTLY -> 0xFFFFDE85.toInt()
        Tone.CLOUD -> 0xFFFFFFFF.toInt()
        Tone.FOG -> 0xFFE2E2E7.toInt()
        Tone.DRIZZLE -> 0xFFC4F2F4.toInt()
        Tone.RAIN -> TEAL
        Tone.SNOW -> 0xFFE2F2FB.toInt()
        Tone.STORM -> 0xFF6C63FF.toInt()
    }

    fun ink(t: Tone): Int = if (t == Tone.STORM) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()

    /** White cards get a hairline so they read on the grey. */
    fun outlined(t: Tone): Boolean = t == Tone.CLOUD
}

/** A condition drawn as a flat line icon: sun, moon, cloud, rain, snow, storm, fog. */
class JuiceIcon(context: Context) : View(context) {
    var tone: Tone = Tone.SUN
        set(value) { field = value; invalidate() }
    var color: Int = 0xFF111111.toInt()
        set(value) { field = value; invalidate() }
    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        p.color = color
        p.strokeWidth = (s * 0.075f).coerceIn(1.4f * density, 2.6f * density)
        p.style = Paint.Style.STROKE
        when (tone) {
            Tone.SUN -> sun(canvas, cx, cy, s * 0.17f, s * 0.42f)
            Tone.MOON -> canvas.drawPath(moon(cx, cy, s * 0.3f), p)
            Tone.PARTLY -> {
                sun(canvas, cx - s * 0.12f, cy - s * 0.12f, s * 0.12f, s * 0.28f)
                cloudFilled(canvas, cx + s * 0.06f, cy + s * 0.08f, s * 0.7f)
            }
            Tone.CLOUD -> canvas.drawPath(cloud(cx, cy, s * 0.82f), p)
            Tone.FOG -> for (k in -1..1) {
                val y = cy + k * s * 0.18f
                val w = s * (if (k == 0) 0.36f else 0.28f)
                canvas.drawLine(cx - w, y, cx + w, y, p)
            }
            Tone.DRIZZLE, Tone.RAIN, Tone.STORM -> {
                val c = cy - s * 0.1f
                canvas.drawPath(cloud(cx, c, s * 0.8f), p)
                when (tone) {
                    Tone.STORM -> {
                        val bolt = Path().apply {
                            moveTo(cx + s * 0.04f, c + s * 0.18f)
                            lineTo(cx - s * 0.06f, c + s * 0.34f)
                            lineTo(cx + s * 0.04f, c + s * 0.34f)
                            lineTo(cx - s * 0.05f, c + s * 0.5f)
                        }
                        canvas.drawPath(bolt, p)
                    }
                    Tone.DRIZZLE -> {
                        p.style = Paint.Style.FILL
                        for (k in -1..1) canvas.drawCircle(cx + k * s * 0.15f, c + s * 0.36f, p.strokeWidth * 0.75f, p)
                    }
                    else -> for (k in -1..1) {
                        val x = cx + k * s * 0.15f
                        canvas.drawLine(x + s * 0.03f, c + s * 0.27f, x - s * 0.03f, c + s * 0.42f, p)
                    }
                }
            }
            Tone.SNOW -> for (k in 0 until 3) {
                val a = Math.toRadians(90.0 + k * 60)
                val dx = (cos(a) * s * 0.32).toFloat()
                val dy = (sin(a) * s * 0.32).toFloat()
                canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, p)
            }
        }
    }

    private fun sun(canvas: Canvas, cx: Float, cy: Float, r: Float, ray: Float) {
        canvas.drawCircle(cx, cy, r, p)
        for (k in 0 until 8) {
            val a = Math.toRadians(k * 45.0)
            val c = cos(a).toFloat()
            val sn = sin(a).toFloat()
            canvas.drawLine(cx + c * (r + ray * 0.25f), cy + sn * (r + ray * 0.25f), cx + c * ray, cy + sn * ray, p)
        }
    }

    /** A cloud filled with its card's color (so the sun behind it hides), then outlined. */
    private fun cloudFilled(canvas: Canvas, cx: Float, cy: Float, w: Float) {
        val path = cloud(cx, cy, w)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = JuiceColors.card(Tone.PARTLY) }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, p)
    }

    companion object {
        /** A cloud's outline: three puffs on a rounded base, [w] wide, centered on (cx, cy). */
        fun cloud(cx: Float, cy: Float, w: Float): Path {
            val out = Path()
            out.addCircle(cx - w * 0.2f, cy + w * 0.04f, w * 0.17f, Path.Direction.CW)
            out.op(Path().apply { addCircle(cx + w * 0.02f, cy - w * 0.06f, w * 0.23f, Path.Direction.CW) }, Path.Op.UNION)
            out.op(Path().apply { addCircle(cx + w * 0.24f, cy + w * 0.06f, w * 0.15f, Path.Direction.CW) }, Path.Op.UNION)
            out.op(Path().apply {
                addRoundRect(RectF(cx - w * 0.37f, cy + w * 0.02f, cx + w * 0.39f, cy + w * 0.21f), w * 0.095f, w * 0.095f, Path.Direction.CW)
            }, Path.Op.UNION)
            return out
        }

        fun moon(cx: Float, cy: Float, r: Float): Path {
            val out = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
            out.op(Path().apply { addCircle(cx + r * 0.55f, cy - r * 0.35f, r * 0.85f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
            return out
        }
    }
}

/**
 * Searchlight's own weather buddy: a round yellow figure with a little searchlight lamp on its
 * head, shaded in flat bands (no gradients) so it reads as solid. It dresses for the sky
 * ([JuiceArt.outfit]): sunglasses in sun, the lamp aglow on a clear night, a scarf in fog or
 * cold, earmuffs and scarf in snow, a hooded raincoat in a storm, the umbrella in rain, and on
 * overcast days a hot drink, a shawl or a furled umbrella, turn about. The lamp
 * is drawn over every prop, and the smile always shows.
 */
class JuiceBuddy(context: Context) : View(context) {
    var outfit = JuiceArt.Outfit()
        set(value) { field = value; invalidate() }
    /** The umbrella alone (as the buddy was): kept for callers that only know the rain rule. */
    var umbrella: Boolean
        get() = outfit.umbrella
        set(value) { outfit = outfit.copy(umbrella = value) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    init { contentDescription = context.getString(R.string.weather_juice_buddy_desc) }

    override fun onDraw(canvas: Canvas) {
        val o = outfit
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        val cx = w / 2f
        val cy = h * 0.58f
        val rx = s * 0.30f
        val ry = s * 0.31f
        val dark = 0xFF2A2A30.toInt()
        val tealDeep = 0xFF00A9AF.toInt()
        // A soft floor shadow.
        fill.color = 0x1F000000
        canvas.drawOval(RectF(cx - rx * 0.9f, h * 0.93f, cx + rx * 0.9f, h * 0.99f), fill)
        // Feet.
        fill.color = JuiceColors.YELLOW_DEEP
        canvas.drawOval(RectF(cx - rx * 0.62f, cy + ry * 0.78f, cx - rx * 0.08f, cy + ry * 1.12f), fill)
        canvas.drawOval(RectF(cx + rx * 0.08f, cy + ry * 0.78f, cx + rx * 0.62f, cy + ry * 1.12f), fill)
        // Arms (out past the coat, so they still show in it).
        fill.color = JuiceColors.YELLOW_SHADE
        canvas.drawOval(RectF(cx - rx * 1.22f, cy + ry * 0.05f, cx - rx * 0.78f, cy + ry * 0.45f), fill)
        canvas.drawOval(RectF(cx + rx * 0.78f, cy + ry * 0.05f, cx + rx * 1.22f, cy + ry * 0.45f), fill)
        // The body: the shade, then the lit body over it, offset up and left: a flat crescent of
        // shade. In the raincoat, the same bands in teal.
        val body = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
        val bodyPath = Path().apply { addOval(body, Path.Direction.CW) }
        fill.color = if (o.raincoat) tealDeep else JuiceColors.YELLOW_SHADE
        canvas.drawOval(body, fill)
        canvas.save()
        canvas.clipPath(bodyPath)
        fill.color = if (o.raincoat) JuiceColors.TEAL else JuiceColors.YELLOW
        canvas.drawOval(RectF(body.left - rx * 0.12f, body.top - ry * 0.12f, body.right - rx * 0.12f, body.bottom - ry * 0.12f), fill)
        if (o.raincoat) {
            // The hood's opening: the yellow face inside a darker teal rim; the coat's seam below.
            val face = RectF(cx - rx * 0.7f, cy - ry * 0.66f, cx + rx * 0.7f, cy + ry * 0.46f)
            fill.color = tealDeep
            canvas.drawOval(RectF(face.left - rx * 0.1f, face.top - ry * 0.1f, face.right + rx * 0.1f, face.bottom + ry * 0.1f), fill)
            fill.color = JuiceColors.YELLOW
            canvas.drawOval(face, fill)
            line.color = tealDeep
            line.strokeWidth = s * 0.018f
            canvas.drawLine(cx, face.bottom + ry * 0.12f, cx, body.bottom, line)
            fill.color = dark
            canvas.drawCircle(cx - rx * 0.1f, cy + ry * 0.72f, rx * 0.045f, fill)
            canvas.drawCircle(cx - rx * 0.1f, cy + ry * 0.88f, rx * 0.045f, fill)
        }
        canvas.restore()
        // Its shine.
        fill.color = 0x8CFFFFFF.toInt()
        canvas.drawOval(RectF(cx - rx * 0.62f, cy - ry * 0.78f, cx - rx * 0.22f, cy - ry * 0.5f), fill)
        // The scarf: a teal band across the neck, its end hanging down one side.
        if (o.scarf) {
            canvas.save()
            canvas.clipPath(bodyPath)
            fill.color = JuiceColors.TEAL
            canvas.drawRect(body.left, cy + ry * 0.34f, body.right, cy + ry * 0.54f, fill)
            fill.color = tealDeep
            canvas.drawRect(body.left, cy + ry * 0.48f, body.right, cy + ry * 0.54f, fill)
            canvas.restore()
            fill.color = JuiceColors.TEAL
            canvas.drawRoundRect(RectF(cx + rx * 0.3f, cy + ry * 0.4f, cx + rx * 0.52f, cy + ry * 0.92f), rx * 0.06f, rx * 0.06f, fill)
            fill.color = tealDeep
            canvas.drawRect(cx + rx * 0.3f, cy + ry * 0.82f, cx + rx * 0.52f, cy + ry * 0.86f, fill)
        }
        // The shawl: soft grey over the shoulders, down to a point in front, below the smile.
        if (o.shawl) {
            canvas.save()
            canvas.clipPath(bodyPath)
            val shawl = Path().apply {
                moveTo(cx - rx * 1.05f, cy - ry * 0.2f)
                quadTo(cx - rx * 0.55f, cy + ry * 0.55f, cx, cy + ry * 0.74f)
                quadTo(cx + rx * 0.55f, cy + ry * 0.55f, cx + rx * 1.05f, cy - ry * 0.2f)
                lineTo(cx + rx * 1.05f, cy + ry * 0.8f)
                quadTo(cx, cy + ry * 1.02f, cx - rx * 1.05f, cy + ry * 0.8f)
                close()
            }
            fill.color = 0xFFA4A4AC.toInt()
            canvas.drawPath(shawl, fill)
            line.color = 0xFF85858E.toInt()
            line.strokeWidth = s * 0.014f
            canvas.drawLine(cx - rx * 0.55f, cy + ry * 0.62f, cx - rx * 0.2f, cy + ry * 0.86f, line)
            canvas.drawLine(cx + rx * 0.55f, cy + ry * 0.62f, cx + rx * 0.2f, cy + ry * 0.86f, line)
            canvas.restore()
        }
        // Earmuffs: one at each side of the head (no band over the top: the lamp is there).
        if (o.earmuffs) {
            for (side in listOf(-1f, 1f)) {
                fill.color = JuiceColors.TEAL
                canvas.drawCircle(cx + side * rx * 0.9f, cy - ry * 0.42f, rx * 0.22f, fill)
                fill.color = tealDeep
                canvas.drawCircle(cx + side * rx * 0.94f, cy - ry * 0.38f, rx * 0.11f, fill)
            }
        }
        // Face: eyes with a glint (or sunglasses over them), cheeks, a small smile.
        if (o.sunglasses) {
            fill.color = dark
            canvas.drawOval(RectF(cx - rx * 0.48f, cy - ry * 0.36f, cx - rx * 0.1f, cy + ry * 0.03f), fill)
            canvas.drawOval(RectF(cx + rx * 0.1f, cy - ry * 0.36f, cx + rx * 0.48f, cy + ry * 0.03f), fill)
            line.color = dark
            line.strokeWidth = s * 0.016f
            canvas.drawLine(cx - rx * 0.12f, cy - ry * 0.24f, cx + rx * 0.12f, cy - ry * 0.24f, line)
        } else {
            fill.color = 0xFF17171A.toInt()
            canvas.drawOval(RectF(cx - rx * 0.4f, cy - ry * 0.32f, cx - rx * 0.18f, cy + ry * 0.0f), fill)
            canvas.drawOval(RectF(cx + rx * 0.18f, cy - ry * 0.32f, cx + rx * 0.4f, cy + ry * 0.0f), fill)
            fill.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(cx - rx * 0.25f, cy - ry * 0.22f, rx * 0.045f, fill)
            canvas.drawCircle(cx + rx * 0.33f, cy - ry * 0.22f, rx * 0.045f, fill)
        }
        fill.color = 0x99FF8A6B.toInt()
        canvas.drawOval(RectF(cx - rx * 0.66f, cy + ry * 0.06f, cx - rx * 0.4f, cy + ry * 0.22f), fill)
        canvas.drawOval(RectF(cx + rx * 0.4f, cy + ry * 0.06f, cx + rx * 0.66f, cy + ry * 0.22f), fill)
        line.color = 0xFF17171A.toInt()
        line.strokeWidth = s * 0.024f
        canvas.drawArc(RectF(cx - rx * 0.16f, cy + ry * 0.02f, cx + rx * 0.16f, cy + ry * 0.26f), 20f, 140f, false, line)
        // Overcast's hand props, in its right hand: a mug with a curl of steam, or the umbrella
        // furled, tip down. The hand is drawn again over the handle so it holds it.
        if (o.mug) {
            val mx = cx + rx * 1.1f
            fill.color = JuiceColors.TEAL
            canvas.drawRoundRect(RectF(mx - rx * 0.2f, cy - ry * 0.14f, mx + rx * 0.2f, cy + ry * 0.3f), rx * 0.06f, rx * 0.06f, fill)
            fill.color = tealDeep
            canvas.drawRect(mx - rx * 0.2f, cy - ry * 0.14f, mx + rx * 0.2f, cy - ry * 0.06f, fill)
            line.color = dark
            line.strokeWidth = s * 0.018f
            canvas.drawArc(RectF(mx + rx * 0.12f, cy - ry * 0.04f, mx + rx * 0.36f, cy + ry * 0.2f), -90f, 180f, false, line)
            line.color = 0xCCFFFFFF.toInt()
            line.strokeWidth = s * 0.016f
            canvas.drawPath(Path().apply {
                moveTo(mx - rx * 0.02f, cy - ry * 0.22f)
                cubicTo(mx - rx * 0.14f, cy - ry * 0.34f, mx + rx * 0.12f, cy - ry * 0.42f, mx, cy - ry * 0.56f)
            }, line)
            fill.color = JuiceColors.YELLOW_SHADE
            canvas.drawOval(RectF(cx + rx * 0.78f, cy + ry * 0.05f, cx + rx * 1.06f, cy + ry * 0.4f), fill)
        }
        if (o.furled) {
            val fx = cx + rx * 1.05f
            line.color = dark
            line.strokeWidth = s * 0.02f
            canvas.drawArc(RectF(fx, cy - ry * 0.2f, fx + rx * 0.22f, cy + ry * 0.04f), 180f, 180f, false, line)
            canvas.drawLine(fx, cy - ry * 0.08f, fx, cy + ry * 0.2f, line)
            fill.color = JuiceColors.TEAL
            canvas.drawPath(Path().apply {
                moveTo(fx - rx * 0.06f, cy + ry * 0.18f)
                lineTo(fx + rx * 0.06f, cy + ry * 0.18f)
                lineTo(fx + rx * 0.11f, cy + ry * 0.42f)
                lineTo(fx, cy + ry * 1.02f)
                lineTo(fx - rx * 0.11f, cy + ry * 0.42f)
                close()
            }, fill)
            fill.color = tealDeep
            canvas.drawRect(fx - rx * 0.1f, cy + ry * 0.5f, fx + rx * 0.1f, cy + ry * 0.57f, fill)
            fill.color = JuiceColors.YELLOW_SHADE
            canvas.drawOval(RectF(cx + rx * 0.78f, cy + ry * 0.05f, cx + rx * 1.22f, cy + ry * 0.45f), fill)
        }
        if (o.umbrella) {
            // An umbrella in its right hand, over its head.
            val ux = cx + rx * 0.72f
            val top = cy - ry * 1.62f
            val ur = rx * 0.95f
            line.color = dark
            line.strokeWidth = s * 0.022f
            canvas.drawLine(ux, top + ur * 0.1f, ux, cy + ry * 0.25f, line)
            fill.color = JuiceColors.TEAL
            canvas.drawArc(RectF(ux - ur, top, ux + ur, top + ur * 1.3f), 180f, 180f, true, fill)
            fill.color = tealDeep
            canvas.drawArc(RectF(ux - ur * 0.35f, top, ux + ur * 0.35f, top + ur * 1.3f), 180f, 180f, true, fill)
        }
        // The lamp on its head: a dark cap and a bright lens, and two short beams; on a clear
        // night it glows, its beams longer and brighter. Drawn last: over every prop (the umbrella too), never covered.
        if (o.glow) {
            fill.color = 0x38FFF4C2
            canvas.drawCircle(cx, cy - ry * 1.05f, rx * 0.34f, fill)
        }
        fill.color = dark
        canvas.drawRoundRect(RectF(cx - rx * 0.34f, cy - ry * 1.22f, cx + rx * 0.34f, cy - ry * 0.88f), rx * 0.12f, rx * 0.12f, fill)
        fill.color = if (o.glow) 0xFFFFFFFF.toInt() else 0xFFFFF4C2.toInt()
        canvas.drawCircle(cx, cy - ry * 1.05f, rx * (if (o.glow) 0.15f else 0.13f), fill)
        line.color = if (o.glow) 0xFFFFF4C2.toInt() else JuiceColors.YELLOW_SHADE
        line.strokeWidth = s * (if (o.glow) 0.028f else 0.022f)
        val reach = if (o.glow) 1.45f else 1f
        canvas.drawLine(cx - rx * 0.42f, cy - ry * 1.34f, cx - rx * (0.42f + 0.2f * reach), cy - ry * (1.34f + 0.21f * reach), line)
        canvas.drawLine(cx + rx * 0.42f, cy - ry * 1.34f, cx + rx * (0.42f + 0.2f * reach), cy - ry * (1.34f + 0.21f * reach), line)
    }
}

/** The four bottom tabs' glyphs, drawn flat. */
class JuiceGlyph(context: Context, private val kind: Int) : View(context) {
    var color: Int = 0xFF111111.toInt()
        set(value) { field = value; invalidate() }
    var badge = false
        set(value) { field = value; invalidate() }
    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = JuiceColors.ORANGE }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        p.color = color
        p.strokeWidth = 2f * density
        when (kind) {
            WEATHER -> {
                canvas.drawCircle(cx, cy, s * 0.14f, p)
                for (k in 0 until 4) {
                    val a = Math.toRadians(k * 90.0)
                    val c = cos(a).toFloat()
                    val sn = sin(a).toFloat()
                    canvas.drawLine(cx + c * s * 0.26f, cy + sn * s * 0.26f, cx + c * s * 0.38f, cy + sn * s * 0.38f, p)
                }
            }
            ALERTS -> {
                val bell = Path().apply {
                    moveTo(cx - s * 0.3f, cy + s * 0.2f)
                    lineTo(cx - s * 0.22f, cy + s * 0.08f)
                    lineTo(cx - s * 0.22f, cy - s * 0.08f)
                    cubicTo(cx - s * 0.22f, cy - s * 0.36f, cx + s * 0.22f, cy - s * 0.36f, cx + s * 0.22f, cy - s * 0.08f)
                    lineTo(cx + s * 0.22f, cy + s * 0.08f)
                    lineTo(cx + s * 0.3f, cy + s * 0.2f)
                    close()
                }
                canvas.drawPath(bell, p)
                canvas.drawLine(cx - s * 0.07f, cy + s * 0.32f, cx + s * 0.07f, cy + s * 0.32f, p)
                if (badge) canvas.drawCircle(cx + s * 0.26f, cy - s * 0.3f, s * 0.11f, dot)
            }
            CITIES -> {
                val pin = Path().apply {
                    moveTo(cx, cy + s * 0.4f)
                    cubicTo(cx - s * 0.1f, cy + s * 0.2f, cx - s * 0.3f, cy + s * 0.05f, cx - s * 0.3f, cy - s * 0.1f)
                    cubicTo(cx - s * 0.3f, cy - s * 0.48f, cx + s * 0.3f, cy - s * 0.48f, cx + s * 0.3f, cy - s * 0.1f)
                    cubicTo(cx + s * 0.3f, cy + s * 0.05f, cx + s * 0.1f, cy + s * 0.2f, cx, cy + s * 0.4f)
                    close()
                }
                canvas.drawPath(pin, p)
                canvas.drawCircle(cx, cy - s * 0.12f, s * 0.1f, p)
            }
            else -> {
                canvas.drawCircle(cx, cy, s * 0.12f, p)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0 + 22.5)
                    val c = cos(a).toFloat()
                    val sn = sin(a).toFloat()
                    canvas.drawLine(cx + c * s * 0.22f, cy + sn * s * 0.22f, cx + c * s * 0.36f, cy + sn * s * 0.36f, p)
                }
                canvas.drawCircle(cx, cy, s * 0.26f, p)
            }
        }
    }

    companion object {
        const val WEATHER = 0
        const val ALERTS = 1
        const val CITIES = 2
        const val STYLE = 3
    }
}

/** The bottom nav: Weather, Alerts (a dot while one's in effect), Cities, Style. */
class JuiceNav(context: Context, private val skin: FlatSkin, val active: Int) : LinearLayout(context) {
    var onTab: ((Int) -> Unit)? = null
    private val glyphs = ArrayList<JuiceGlyph>()
    private val f = FlatType(context, skin)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(skin.paper)
        // Clear of the screen's edges: no label touches them.
        val side = f.dp(16f).toInt()
        setPadding(side, 0, side, 0)
        val labels = listOf(R.string.weather_juice_weather, R.string.weather_juice_alerts, R.string.weather_juice_cities, R.string.weather_juice_style)
        labels.forEachIndexed { i, res ->
            val on = i == active
            val item = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                tag = "weather_juice_nav_$i"
                contentDescription = context.getString(res)
                setOnClickListener { onTab?.invoke(i) }
            }
            val g = JuiceGlyph(context, i).apply { color = if (on) skin.ink else skin.inkDim }
            glyphs += g
            item.addView(g, LayoutParams(f.dp(28f).toInt(), f.dp(28f).toInt()))
            item.addView(f.text(12f, if (on) FlatType.BOLD else FlatType.MEDIUM, dim = !on).apply {
                text = context.getString(res)
                maxLines = 1
                gravity = Gravity.CENTER
            })
            addView(item, LayoutParams(0, f.dp(60f).toInt(), 1f))
        }
    }

    /** The Alerts tab's dot. */
    fun alerting(on: Boolean) { glyphs[JuiceGlyph.ALERTS].badge = on }

    override fun dispatchDraw(canvas: Canvas) {
        // A hairline over the nav.
        val p = Paint().apply { color = JuiceColors.HAIRLINE }
        canvas.drawRect(0f, 0f, width.toFloat(), resources.displayMetrics.density, p)
        super.dispatchDraw(canvas)
    }

    companion object {
        fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
