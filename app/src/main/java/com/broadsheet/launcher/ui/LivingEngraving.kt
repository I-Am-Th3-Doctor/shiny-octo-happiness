package com.broadsheet.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import com.broadsheet.launcher.R
import com.broadsheet.launcher.data.weather.LivingScene
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The picture tile's engraved landscape, alive: the same mountains, trees and lake (the land
 * layer, made by the generator that made the original engraving), with the sky engraved on the
 * phone for the weather and the time of day: the sun where it really is, the moon in its phase
 * with stars, cloud forms, rain, snow, haze. Everything goes through one line screen, so it all
 * reads as one engraving.
 *
 * A print is a grey image, 0 = ink, 255 = paper. [render] with [lightInk] false is the day print
 * (dark lines on paper); true is the night print, whose lines are meant to show light on black,
 * so a dark sky gets few lines and the moon is solid. Rendered only when the scene changes (at
 * most every 15 minutes, or when the weather refreshes): no animation loop.
 */
object LivingEngraving {
    private const val DW = 1200   // design space (the original engraving's)
    private const val DH = 800
    private const val PERIOD = 7.0

    private class Land(val lum: FloatArray, val angle: IntArray, val lake: BooleanArray, val solid: BooleanArray)
    @Volatile private var land: Land? = null

    private fun land(ctx: Context): Land = land ?: synchronized(this) {
        land ?: run {
            val opts = BitmapFactory.Options().apply { inScaled = false; inPremultiplied = false; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val b = BitmapFactory.decodeResource(ctx.resources, R.drawable.engraving_land, opts)
            val src = if (b.width == DW && b.height == DH) b else Bitmap.createScaledBitmap(b, DW, DH, false)
            val px = IntArray(DW * DH).also { src.getPixels(it, 0, DW, 0, 0, DW, DH) }
            val l = Land(FloatArray(px.size), IntArray(px.size), BooleanArray(px.size), BooleanArray(px.size))
            for (i in px.indices) {
                val c = px[i]
                l.solid[i] = (c ushr 24) > 127
                l.lum[i] = (c shr 16 and 0xFF) / 255f
                l.angle[i] = (c shr 8 and 0xFF) - 90
                l.lake[i] = (c and 0xFF) == 1
            }
            land = l
            l
        }
    }

    // ------------------------------------------------------------------ noise (deterministic)

    private val lattice = Random(1907).let { r -> FloatArray(64 * 64) { r.nextFloat() } }
    private fun valueNoise(x: Double, y: Double): Double {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val fx = x - xi; val fy = y - yi
        fun at(i: Int, j: Int) = lattice[Math.floorMod(j, 64) * 64 + Math.floorMod(i, 64)].toDouble()
        val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
        val a = at(xi, yi) + (at(xi + 1, yi) - at(xi, yi)) * sx
        val b = at(xi, yi + 1) + (at(xi + 1, yi + 1) - at(xi, yi + 1)) * sx
        return a + (b - a) * sy
    }
    /** Cloud shapes: two octaves, wider than tall, like heaped cumulus. */
    private fun cloudNoise(u: Double, v: Double) = 0.65 * valueNoise(u / 190, v / 70) + 0.35 * valueNoise(u / 70 + 11, v / 28 + 7)

    private val stars: List<Triple<Double, Double, Double>> = Random(4711).let { r ->
        List(90) { Triple(20 + r.nextDouble() * (DW - 40), 22 + r.nextDouble() * 300, 1.2 + r.nextDouble() * 1.4) }
    }

    private fun smooth(e0: Double, e1: Double, x: Double): Double { val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
    private fun mix(a: Double, b: Double, t: Double) = a + (b - a) * t

    // ------------------------------------------------------------------ render

    /** Prints made so far (tests check nothing re-renders between scene changes). */
    @Volatile var renders = 0
        private set

    /** Prints being made right now (tests wait for none). */
    val inFlight = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * [vTop] and [vSpan]: the horizontal slice of the scene to engrave (fractions of its height),
     * for a tile wider than 3:2; w x h should have the slice's shape (h = w * vSpan * 2 / 3).
     */
    fun render(ctx: Context, s: LivingScene, w: Int, h: Int, lightInk: Boolean, vTop: Double = 0.0, vSpan: Double = 1.0): Bitmap {
        renders++
        inFlight.incrementAndGet()
        try { return draw(ctx, s, w, h, lightInk, vTop, vSpan) } finally { inFlight.decrementAndGet() }
    }

    private fun draw(ctx: Context, s: LivingScene, w: Int, h: Int, lightInk: Boolean, vTop: Double, vSpan: Double): Bitmap {
        val ld = land(ctx)
        val out = IntArray(w * h)
        val dl = s.daylight
        val sunU = s.sunX * DW; val sunV = s.sunY * DH; val sunR = LivingScene.SUN_R * DH * s.discScale
        val moonU = s.moonX * DW; val moonV = s.moonY * DH; val moonR = LivingScene.MOON_R * DH * s.discScale
        val twilight = 1 - abs(dl - 0.5) * 2
        // Cloud threshold: lower = more sky covered. Overcast covers it all.
        val thr = 1.02 - s.cover * 1.1
        val cloudTop = mix(0.15, 0.95 - 0.22 * s.cloudDark, dl)
        val cloudCore = mix(0.08, 0.66 - 0.30 * s.cloudDark, dl)
        val overcast = s.cover >= 0.9
        val starAlpha = if (s.starsVisible) ((0.35 - dl) / 0.35).coerceIn(0.0, 1.0) else 0.0
        val hazeL = mix(0.20, 0.86, dl)
        val sx = DW.toDouble() / w; val sy = DH * vSpan / h
        val v0 = vTop * DH
        val edgeW = 1.3 * sx   // an outline one output pixel and a bit wide, in design units
        // Per-angle line-screen terms, and the hand-cut wobble per column.
        val trig = HashMap<Int, DoubleArray>()
        fun trigOf(a: Int) = trig.getOrPut(a) { doubleArrayOf(sin(a * PI / 180), cos(a * PI / 180)) }

        for (y in 0 until h) {
            val v = v0 + (y + 0.5) * sy
            val vn = v / DH
            val skyBase = mix(0.10 + 0.12 * (vn / 0.42).coerceAtMost(1.0), 0.80 + 0.13 * (vn / 0.42).coerceAtMost(1.0), dl)
            val glowRow = 0.32 * twilight * exp(-((vn - 0.40) / 0.09).let { it * it })
            for (x in 0 until w) {
                val u = (x + 0.5) * sx
                val li = min(DH - 1, v.toInt()) * DW + min(DW - 1, u.toInt())
                var lum: Double
                var angle: Int
                var forceInk = false
                if (ld.solid[li]) {
                    val tex = ld.lum[li].toDouble()
                    lum = tex * (0.28 + 0.72 * dl)
                    angle = ld.angle[li]
                    if (ld.lake[li]) {
                        // The lake mirrors the sky, with a glint under the sun or moon.
                        lum = 0.55 * (skyBase + glowRow) + 0.45 * lum
                        val depth = v - 600
                        if (s.sunVisible && s.cover < 0.6 && abs(u - sunU) < 52 - depth * 0.15 && sin(v / 4) > 0) lum = 1.0
                        if (s.moonVisible && abs(u - moonU) < 22 - depth * 0.06 && sin(v / 4) > 0.3) lum = max(lum, 0.85)
                    }
                } else {
                    angle = 0
                    lum = skyBase + glowRow * (0.55 + 0.45 * exp(-((u / DW - s.sunX) / 0.3).let { it * it }))
                    if (starAlpha > 0) for ((su, sv, sr) in stars) {
                        if (abs(u - su) < sr && abs(v - sv) < sr && hypot(u - su, v - sv) < sr) { lum = mix(lum, 1.0, starAlpha); break }
                    }
                    if (s.sunVisible) {
                        val d = hypot(u - sunU, v - sunV)
                        if (d < sunR) lum = 1.0 else if (d < sunR + 14) lum = max(lum, mix(1.0, lum, (d - sunR) / 14))
                    }
                    if (s.moonVisible) {
                        val dx = (u - moonU) / moonR; val dy = (v - moonV) / moonR
                        if (dx * dx + dy * dy <= 1.0) {
                            lum = if (LivingScene.moonLit(dx, dy, s.moonElongation)) 0.96 else lum + 0.07
                            if (dx * dx + dy * dy > 0.88) forceInk = !lightInk   // a fine rim, as engravers draw it
                        }
                    }
                    if (s.cover > 0) {
                        val bias = (0.42 - vn) * 0.55
                        val c = cloudNoise(u, v) + bias
                        if (c > thr) {
                            // A cloud, engraved: bright tops shading to a darker core, its own hatch
                            // angle, and a fine ruled outline of even width (distance to the edge
                            // measured against the noise's slope, so flat patches never blot).
                            val depth = if (overcast) ((c - 0.25) / 0.75).coerceIn(0.0, 1.0) else ((c - thr) / 0.25).coerceIn(0.0, 1.0)
                            lum = mix(cloudTop, cloudCore, depth).coerceIn(0.03, 0.97)
                            angle = 20
                            val gx = (cloudNoise(u + 2, v) - cloudNoise(u - 2, v)) / 4
                            val gy = (cloudNoise(u, v + 2) - cloudNoise(u, v - 2)) / 4 - 0.55 / DH
                            val slope = max(hypot(gx, gy), 1e-5)
                            if (!overcast && (c - thr) / slope < edgeW) forceInk = !lightInk || dl < 0.5
                            if (overcast) {
                                // Overcast: the lobes of the cloud deck traced by contour rules.
                                val lv = c * 4.5
                                val near = abs(lv - kotlin.math.round(lv)) / 4.5
                                if (near / slope < edgeW * 0.8 && vn < 0.40) forceInk = !lightInk || dl < 0.5
                            }
                        }
                    }
                }
                if (s.fog) {
                    val haze = 0.7 * smooth(0.28, 0.62, vn) * (1 - 0.5 * smooth(0.80, 1.0, vn))
                    lum = mix(lum, hazeL, haze)
                    if (vn in 0.30..0.86 && Math.floorMod(v.toInt(), 17) < 1 && valueNoise(u / 95, v / 17 + 3) > 0.52) forceInk = true
                }
                // The line screen (2 x 2 samples): dark parts of the scene get thicker lines.
                val tone = (if (lightInk) lum else 1 - lum).coerceIn(0.0, 1.0)
                val g = if (forceInk) 0 else {
                    val (sn, cs) = trigOf(angle).let { it[0] to it[1] }
                    var ink = 0
                    for (k in 0 until 4) {
                        val fu = u + ((k and 1) - 0.5) * sx * 0.5
                        val fv = v + ((k shr 1) - 0.5) * sy * 0.5
                        val wob = 1.2 * sin(fu / 41 + angle)
                        val ph = (((-fu * sn + fv * cs + wob) / PERIOD) % 1.0 + 1.0) % 1.0
                        if (abs(ph - 0.5) * 2 > 1 - tone * 1.05) ink++
                    }
                    255 - ink * 255 / 4
                }
                out[y * w + x] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
            }
        }
        // Mutable, so the rain, snow and frame can be drawn on it.
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(out, 0, w, 0, 0, w, h) }
        overlays(Canvas(bmp), s, w, h, lightInk)
        return bmp
    }

    /** Rain, snow and the printed frame: ink strokes over the whole scene. */
    private fun overlays(c: Canvas, s: LivingScene, w: Int, h: Int, lightInk: Boolean) {
        val k = w.toFloat() / DW
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; style = Paint.Style.STROKE }
        // Rain after dusk on the day print falls over dark hatching: rule it in paper so it shows.
        val rainPaint = Paint(ink).apply { if (!lightInk && s.daylight < 0.5) color = android.graphics.Color.WHITE }
        val area = (w.toFloat() * h) / (DW * DH)
        if (s.rain > 0) {
            val n = (intArrayOf(0, 170, 320, 520)[s.rain] * max(0.6f, area)).toInt()
            val r = Random(31 + s.rain)
            rainPaint.strokeWidth = max(1f, 1.1f * k)
            val a = (72 * PI / 180)
            repeat(n) {
                val x = r.nextFloat() * w * 1.1f; val y = r.nextFloat() * h
                val len = (0.05f + r.nextFloat() * 0.04f) * h
                c.drawLine(x, y, (x - len * cos(a)).toFloat(), (y + len * sin(a)).toFloat(), rainPaint)
            }
        }
        if (s.snow > 0) {
            val n = (intArrayOf(0, 120, 220, 340)[s.snow] * max(0.6f, area)).toInt()
            val r = Random(53 + s.snow)
            ink.strokeWidth = max(1f, 1.2f * k)
            val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL }
            repeat(n) {
                val x = r.nextFloat() * w; val y = r.nextFloat() * h
                val rad = (3.6f + r.nextFloat() * 3.0f) * k
                // A flake: paper knocked out of the hatching, ringed in ink.
                c.drawCircle(x, y, rad, paper)
                c.drawCircle(x, y, rad, ink)
            }
        }
        // The frame, as on the original plate.
        val fill = Paint().apply { color = android.graphics.Color.BLACK; style = Paint.Style.FILL }
        val f = max(2f, 6 * k); val i0 = 14 * k; val i1 = max(1f, 2 * k)
        c.drawRect(0f, 0f, w.toFloat(), f, fill); c.drawRect(0f, h - f, w.toFloat(), h.toFloat(), fill)
        c.drawRect(0f, 0f, f, h.toFloat(), fill); c.drawRect(w - f, 0f, w.toFloat(), h.toFloat(), fill)
        c.drawRect(i0, i0, w - i0, i0 + i1, fill); c.drawRect(i0, h - i0 - i1, w - i0, h - i0, fill)
        c.drawRect(i0, i0, i0 + i1, h - i0, fill); c.drawRect(w - i0 - i1, i0, w - i0, h - i0, fill)
    }
}
