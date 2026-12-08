package io.github.iamth3doctor.searchlight.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.PowerManager
import android.view.Choreographer
import android.view.View
import androidx.core.content.ContextCompat
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.widgets.FloatingCondition.Kind
import io.github.iamth3doctor.searchlight.weather.ScenePhysics
import io.github.iamth3doctor.searchlight.weatherapp.WeatherSceneView
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Which one visual the 2x2 shows for the weather now: the weather screen's rules ([SpongeArt.name]). */
object FloatingCondition {
    enum class Kind { SUN, MOON, PARTLY_SUN, PARTLY_MOON, CLOUD, CLOUDY_MOON, OVERCAST, RAIN, SNOW, STORM, FOG }

    /** Overcast (code 3) from this cloud cover up: the heavier deck instead of the one cloud. */
    const val OVERCAST_COVER = 0.9

    fun of(c: SceneConditions): Kind = when (val name = SpongeArt.name(c.code, c.sky, c.thunder, c.day)) {
        "thunder" -> Kind.STORM
        "snow" -> Kind.SNOW
        "rain" -> Kind.RAIN
        "fog" -> Kind.FOG
        "clear_day" -> Kind.SUN
        "clear_night" -> Kind.MOON
        "partly_day" -> Kind.PARTLY_SUN
        "partly_night" -> Kind.PARTLY_MOON
        "cloudy_day", "cloudy_night" -> when {
            // Code 3 with the sky (nearly) all cloud: the deck, day or night (it hides the moon).
            c.code == 3 && c.cloudCover >= OVERCAST_COVER -> Kind.OVERCAST
            // Cloudy at night: the same big cloud, with the moon beside it (as the Sponge widget).
            name == "cloudy_night" -> Kind.CLOUDY_MOON
            else -> Kind.CLOUD
        }
        else -> Kind.CLOUD
    }
}

/**
 * The Weather widget's 2 × 2: just the condition, one big visual floating on the wallpaper, in
 * clay (claymorphism): matte, puffy shapes that look molded, lit softly from the upper left, with
 * a soft shadow under each and almost no fine detail. The cloud is smooth merged spheres on a
 * rounded base in matte black; the sun a flat, bold disc in yellow (red low at sunrise and
 * sunset); the moon the same clay in pale white, by its real phase; rain short, thick blue
 * streaks; snow small white clay balls; a chunky yellow bolt; pale clay fog bars. It moves the way
 * the weather screen moves: the cloud drifting, rain and snow falling, a bolt now and then, and
 * everything floating gently. No sky, no hills, no text: everything else is transparent.
 *
 * Which visual: the same rules as the weather screen ([SpongeArt.name]) — drops only when rain is
 * really falling, the moon by the real sunrise and sunset. It animates only while it can be seen,
 * and holds still in battery saver, like the scene ([WeatherSceneView.powerSave]).
 */
class FloatingConditionView(context: Context) : View(context) {

    var conditions: SceneConditions? = null
        set(value) {
            field = value
            kind = value?.let { FloatingCondition.of(it) }
            updateRunning()
            invalidate()
        }

    /** What's drawn (tests). */
    var kind: Kind? = null
        private set

    /** Held still (tests, previews). */
    var paused = false
        set(value) { field = value; updateRunning() }

    var animating = false
        private set
    var frames = 0L
        private set
    /** Rain streaks falling now (tests). */
    val dropCount: Int get() = if (kind == Kind.RAIN || kind == Kind.STORM) drops else 0
    /** Where the visual is drawn, in this view (tests). */
    val visualBounds = RectF()

    private val rnd = Random(System.nanoTime())
    private var time = 0.0
    private var lastNs = 0L
    private val choreographer = Choreographer.getInstance()

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!animating) return
            val dt = if (lastNs == 0L) 0.0 else ((now - lastNs) / 1e9).coerceIn(0.0, 0.1)
            lastNs = now
            step(dt)
            invalidate()
            val spent = (System.nanoTime() - now) / 1_000_000
            choreographer.postFrameCallbackDelayed(this, (FRAME_MS - spent - 8).coerceAtLeast(12L))
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = updateRunning()
    }
    private var receiverOn = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun updateRunning() {
        val should = isAttachedToWindow && windowVisibility == VISIBLE && isShown && conditions != null &&
            width > 0 && !paused && !powerSave()
        if (should == animating) return
        animating = should
        if (should) {
            lastNs = 0L
            choreographer.postFrameCallback(frame)
        } else {
            choreographer.removeFrameCallback(frame)
        }
    }

    private fun powerSave(): Boolean = WeatherSceneView.powerSaveOverride
        ?: (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!receiverOn) {
            ContextCompat.registerReceiver(context, powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverOn = true
        }
        updateRunning()
    }

    override fun onDetachedFromWindow() {
        if (receiverOn) {
            runCatching { context.unregisterReceiver(powerReceiver) }
            receiverOn = false
        }
        animating = false
        choreographer.removeFrameCallback(frame)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateRunning()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateRunning()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        drops = 0
        flakes = 0
        updateRunning()
    }

    // ------------------------------------------------------------------ the square it draws in

    private val side get() = min(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
    private val ox get() = paddingLeft + (width - paddingLeft - paddingRight - side) / 2
    private val oy get() = paddingTop + (height - paddingTop - paddingBottom - side) / 2

    /** The cloud's centre and width (fractions of the square), by what's drawn. */
    private fun cloudBox(k: Kind): Triple<Float, Float, Float> = when (k) {
        Kind.CLOUD, Kind.CLOUDY_MOON -> Triple(0.5f, 0.56f, 0.92f)
        Kind.PARTLY_SUN, Kind.PARTLY_MOON -> Triple(0.58f, 0.66f, 0.76f)
        Kind.FOG -> Triple(0.5f, 0.40f, 0.84f)
        Kind.OVERCAST -> Triple(0.5f, 0.62f, 0.98f) // the deck: wider and lower
        else -> Triple(0.5f, 0.40f, 0.92f) // rain, snow, storm: room underneath for what falls
    }

    // ------------------------------------------------------------------ stepping

    private val wind get() = conditions?.windEastMph ?: 0.0
    private var gust = 1.0

    private fun step(dt: Double) {
        val c = conditions ?: return
        frames++
        time += dt
        val amount = (abs(wind) / 35).coerceIn(0.0, 0.5)
        gust = 1 + amount * (0.6 * sin(time * 0.9) + 0.4 * sin(time * 0.37 + 1.7))
        when (kind) {
            Kind.RAIN, Kind.STORM -> stepRain(dt, c)
            Kind.SNOW -> stepSnow(dt, c)
            else -> {}
        }
        if (kind == Kind.STORM) stepLightning(dt)
    }

    // Rain: streaks from the cloud's underside down to the bottom, slanted by the wind.
    private val rx = FloatArray(DROP_CAP)
    private val ry = FloatArray(DROP_CAP)
    private val rs = FloatArray(DROP_CAP)
    private var drops = 0
    private val lines = FloatArray(DROP_CAP * 4)

    private fun rainVelocity(c: SceneConditions): Pair<Float, Float> {
        val d = resources.displayMetrics.density
        val vy = (ScenePhysics.fallSpeed(c.rain) * d * 0.55).toFloat()
        val vx = (ScenePhysics.drift(wind) * gust * d * 0.55).toFloat()
        return vx to vy
    }

    private fun rainTop(): Float { val (_, cy, cw) = cloudBox(kind ?: Kind.RAIN); return oy + side * (cy + cw * 0.14f) }

    private fun dropX(): Float { val (cx, _, cw) = cloudBox(kind ?: Kind.RAIN); return ox + side * (cx + (rnd.nextFloat() - 0.5f) * cw * 0.78f) }

    private fun stepRain(dt: Double, c: SceneConditions) {
        val want = (18 + 34 * c.rain.coerceIn(0.0, 1.0)).toInt().coerceAtMost(DROP_CAP)
        val top = rainTop()
        val bottom = oy + side
        while (drops < want) {
            rx[drops] = dropX(); ry[drops] = top + rnd.nextFloat() * (bottom - top); rs[drops] = 0.8f + rnd.nextFloat() * 0.45f
            drops++
        }
        if (drops > want) drops = want
        val (vx, vy) = rainVelocity(c)
        for (i in 0 until drops) {
            ry[i] += vy * rs[i] * dt.toFloat()
            rx[i] += vx * rs[i] * dt.toFloat()
            if (ry[i] > bottom) { ry[i] = top; rx[i] = dropX() }
        }
    }

    // Snow: soft flakes falling from the cloud, swaying.
    private val sx = FloatArray(FLAKE_CAP)
    private val sy = FloatArray(FLAKE_CAP)
    private val sp = FloatArray(FLAKE_CAP)
    private var flakes = 0

    private fun stepSnow(dt: Double, c: SceneConditions) {
        val want = (12 + 20 * c.snow.coerceIn(0.0, 1.0)).toInt().coerceAtMost(FLAKE_CAP)
        val top = rainTop()
        val bottom = oy + side
        while (flakes < want) {
            sx[flakes] = dropX(); sy[flakes] = top + rnd.nextFloat() * (bottom - top); sp[flakes] = rnd.nextFloat() * 6.28f
            flakes++
        }
        if (flakes > want) flakes = want
        val d = resources.displayMetrics.density
        val fall = (30 + 30 * c.snow) * d
        val drift = ScenePhysics.drift(wind) * 0.25 * d
        for (i in 0 until flakes) {
            val f = 0.6f + (i % 5) * 0.12f
            sy[i] += (fall * f * dt).toFloat()
            sx[i] += ((drift + sin(time * 1.3 + sp[i]) * 10 * d) * dt).toFloat()
            if (sy[i] > bottom) { sy[i] = top; sx[i] = dropX() }
        }
    }

    // Lightning: now and then a bolt from the cloud.
    private var nextStrike = 1.5
    private var boltLife = 0.0
    private var boltX = 0f

    private fun stepLightning(dt: Double) {
        boltLife = (boltLife - dt / 0.7).coerceAtLeast(0.0)
        nextStrike -= dt
        if (nextStrike > 0) return
        nextStrike = 4.0 + rnd.nextDouble() * 5
        boltLife = 1.0
        val (cx, _, cw) = cloudBox(Kind.STORM)
        boltX = ox + side * (cx + (rnd.nextFloat() - 0.5f) * cw * 0.4f)
    }

    // ------------------------------------------------------------------ drawing (clay)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val moonPath = Path()
    private val oval = RectF()

    /** A gentle float, as clay icons drift: a few pixels up and down, slowly. */
    private fun bob(phase: Double = 0.0) = (sin(time * 0.9 + phase) * side * 0.012).toFloat()

    override fun onDraw(canvas: Canvas) {
        val c = conditions ?: return
        val k = kind ?: return
        val s = side
        if (s <= 0f) return
        if (!animating && frames == 0L) step(0.0)
        visualBounds.setEmpty()
        when (k) {
            Kind.SUN -> drawSun(canvas, c, ox + s * 0.5f, oy + s * 0.5f + bob(), s * 0.30f)
            Kind.MOON -> drawMoon(canvas, c, ox + s * 0.5f, oy + s * 0.5f + bob(), s * 0.31f)
            Kind.PARTLY_SUN -> { drawSun(canvas, c, ox + s * 0.36f, oy + s * 0.34f + bob(1.3), s * 0.21f); drawCloud(canvas, k) }
            Kind.PARTLY_MOON -> { drawMoon(canvas, c, ox + s * 0.36f, oy + s * 0.32f + bob(1.3), s * 0.22f); drawCloud(canvas, k) }
            Kind.CLOUD -> drawCloud(canvas, k)
            Kind.OVERCAST -> drawDeck(canvas)
            Kind.CLOUDY_MOON -> { drawMoon(canvas, c, ox + s * 0.36f, oy + s * 0.32f + bob(1.3), s * 0.22f); drawCloud(canvas, k) }
            Kind.RAIN -> { drawRain(canvas, c); drawCloud(canvas, k) }
            Kind.STORM -> { drawRain(canvas, c); drawBolt(canvas); drawCloud(canvas, k) }
            Kind.SNOW -> { drawSnow(canvas); drawCloud(canvas, k) }
            Kind.FOG -> { drawCloud(canvas, k); drawFog(canvas) }
        }
    }

    /** A soft clay shadow under a shape: the shape, blurred, a little lower. */
    private fun dropShadow(canvas: Canvas, path: Path, r: Float, alpha: Int = 90) {
        shadowPaint.alpha = alpha
        shadowPaint.maskFilter = BlurMaskFilter((r * 0.10f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        canvas.save()
        canvas.translate(0f, r * 0.09f)
        canvas.drawPath(path, shadowPaint)
        canvas.restore()
        shadowPaint.maskFilter = null
    }

    /** Matte clay: lit softly from the upper left, rounding off into shade underneath. */
    private fun clayShader(x: Float, y: Float, r: Float, light: Int, base: Int, dark: Int): Shader =
        RadialGradient(x - r * 0.38f, y - r * 0.42f, r * 1.55f, intArrayOf(light, base, dark), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)

    private val discPath = Path()

    /** The sun: a flat, bold clay disc — yellow, or red low at sunrise and sunset. */
    private fun drawSun(canvas: Canvas, c: SceneConditions, x: Float, y: Float, r: Float) {
        val low = c.sunAltDeg < 6
        val (light, base, dark) = if (low) SUN_RED else SUN_YELLOW
        discPath.reset()
        discPath.addCircle(x, y, r, Path.Direction.CW)
        dropShadow(canvas, discPath, r * 2)
        paint.style = Paint.Style.FILL
        paint.shader = clayShader(x, y, r, light, base, dark)
        canvas.drawPath(discPath, paint)
        paint.shader = null
        visualBounds.union(x - r, y - r, x + r, y + r)
    }

    /** The moon: the same clay in pale white, its lit part by the real phase (never thinner than a fat crescent). */
    private fun drawMoon(canvas: Canvas, c: SceneConditions, x: Float, y: Float, r: Float) {
        val waxing = c.moonAge < 0.5
        // 1 new, 0 quarter, -1 full; held to a plump crescent at the thin end so it always reads.
        val k = cos(2 * PI * c.moonAge).toFloat().coerceAtMost(0.55f)
        moonPath.reset()
        rect.set(x - r, y - r, x + r, y + r)
        moonPath.arcTo(rect, -90f, 180f)
        val rx = abs(k) * r
        oval.set(x - rx, y - r, x + rx, y + r)
        if (k > 0) moonPath.arcTo(oval, 90f, -180f) else moonPath.arcTo(oval, 90f, 180f)
        moonPath.close()
        canvas.save()
        if (!waxing) canvas.scale(-1f, 1f, x, y) // waning: lit on the left
        dropShadow(canvas, moonPath, r * 2)
        paint.style = Paint.Style.FILL
        val (light, base, dark) = MOON
        paint.shader = clayShader(x, y, r, light, base, dark)
        canvas.drawPath(moonPath, paint)
        paint.shader = null
        canvas.restore()
        visualBounds.union(x - r, y - r, x + r, y + r)
    }

    // The cloud: smooth merged spheres on a flat, rounded base, in matte black. Built once per size, at the origin.
    private val cloudPath = Path()
    private val spherePath = Path()
    private var cloudFor = -1f
    private var cloudShade: Shader? = null
    private var sphereShades: List<Shader> = emptyList()

    private fun buildCloud(hw: Float) {
        if (cloudFor == hw) return
        cloudFor = hw
        cloudPath.reset()
        rect.set(-0.92f * hw, -0.05f * hw, 0.92f * hw, 0.40f * hw)
        cloudPath.addRoundRect(rect, 0.225f * hw, 0.225f * hw, Path.Direction.CW)
        for (i in SPHERES.indices step 3) {
            spherePath.reset()
            spherePath.addCircle(SPHERES[i] * hw, SPHERES[i + 1] * hw, SPHERES[i + 2] * hw, Path.Direction.CW)
            cloudPath.op(spherePath, Path.Op.UNION)
        }
        val (light, base, dark) = CLOUD_BLACK
        // The whole cloud: lighter on top, deep underneath.
        cloudShade = LinearGradient(0f, -0.74f * hw, 0f, 0.40f * hw, intArrayOf(base, base, dark), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        // Each sphere its own soft highlight, so the merged forms read as round.
        sphereShades = SPHERES.indices.step(3).map { i ->
            val x = SPHERES[i] * hw
            val y = SPHERES[i + 1] * hw
            val r = SPHERES[i + 2] * hw
            RadialGradient(x - r * 0.35f, y - r * 0.42f, r * 1.05f, intArrayOf(light, light and 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        }
    }

    private fun drawCloud(canvas: Canvas, k: Kind) {
        val (fx, fy, fw) = cloudBox(k)
        val s = side
        val hw = s * fw / 2
        buildCloud(hw)
        // It drifts a little with the wind and back, as the scene's clouds drift, and floats.
        val sway = (sin(time * 0.22) * 0.025 + sin(time * 0.53 + 1.1) * 0.01).toFloat() * s * (if (wind < -3) -1f else 1f)
        val cx = ox + s * fx + sway
        val cy = oy + s * fy + bob(2.1)
        canvas.save()
        canvas.translate(cx, cy)
        dropShadow(canvas, cloudPath, hw * 1.4f, 110)
        paint.style = Paint.Style.FILL
        paint.shader = cloudShade
        canvas.drawPath(cloudPath, paint)
        canvas.clipPath(cloudPath)
        for (sh in sphereShades) {
            paint.shader = sh
            canvas.drawPath(cloudPath, paint)
        }
        paint.shader = null
        canvas.restore()
        visualBounds.union(cx - 0.92f * hw, cy - 0.74f * hw, cx + 0.92f * hw, cy + 0.40f * hw)
    }

    /** One layer of the overcast deck: its outline and shading, made once per size. */
    private class Layer {
        val path = Path()
        var forHw = -1f
        var shade: Shader? = null
        var highlights: List<Shader> = emptyList()
    }

    private val deckBack = Layer()
    private val deckFront = Layer()

    /** A flat-topped clay layer: [spheres] (dx, dy, r, in half-widths) over a base [bottom] deep. */
    private fun buildLayer(l: Layer, hw: Float, spheres: FloatArray, bottom: Float, colours: Triple<Int, Int, Int>) {
        if (l.forHw == hw) return
        l.forHw = hw
        l.path.reset()
        rect.set(-0.98f * hw, -0.03f * hw, 0.98f * hw, bottom * hw)
        l.path.addRoundRect(rect, 0.2f * hw, 0.2f * hw, Path.Direction.CW)
        var top = 0f
        for (i in spheres.indices step 3) {
            spherePath.reset()
            spherePath.addCircle(spheres[i] * hw, spheres[i + 1] * hw, spheres[i + 2] * hw, Path.Direction.CW)
            l.path.op(spherePath, Path.Op.UNION)
            top = minOf(top, spheres[i + 1] - spheres[i + 2])
        }
        val (light, base, dark) = colours
        // Body most of the way down, then a deep, near-black underside.
        l.shade = LinearGradient(0f, top * hw, 0f, bottom * hw, intArrayOf(base, base, dark), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        l.highlights = spheres.indices.step(3).map { i ->
            val x = spheres[i] * hw
            val y = spheres[i + 1] * hw
            val r = spheres[i + 2] * hw
            RadialGradient(x - r * 0.3f, y - r * 0.45f, r * 0.95f, intArrayOf(light, light and 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        }
    }

    private fun drawLayer(canvas: Canvas, l: Layer, cx: Float, cy: Float, hw: Float, shadowAlpha: Int) {
        canvas.save()
        canvas.translate(cx, cy)
        dropShadow(canvas, l.path, hw * 1.4f, shadowAlpha)
        paint.style = Paint.Style.FILL
        paint.shader = l.shade
        canvas.drawPath(l.path, paint)
        canvas.clipPath(l.path)
        for (sh in l.highlights) {
            paint.shader = sh
            canvas.drawPath(l.path, paint)
        }
        paint.shader = null
        canvas.restore()
    }

    /**
     * Overcast: a heavy deck, not one puff. A wide, low, flat-topped front layer like a ceiling,
     * darker underneath and barely lit on top, over a flatter, slightly paler layer behind it that
     * drifts at its own pace, so the square reads as a sky full of cloud.
     */
    private fun drawDeck(canvas: Canvas) {
        val s = side
        val (fx, fy, fw) = cloudBox(Kind.OVERCAST)
        val dir = if (wind < -3) -1f else 1f
        // Behind: well above the front and clearly narrower, so most of it shows over the deck and
        // its ends stand clear of the front's outline; drifting slower and out of step.
        val bhw = s * 0.72f / 2
        buildLayer(deckBack, bhw, DECK_BACK, 0.30f, DECK_BACK_CLAY)
        val bSway = (sin(time * 0.16 + 2.0) * 0.03 + sin(time * 0.41) * 0.008).toFloat() * s * dir
        val bx = ox + s * 0.5f + bSway
        val by = oy + s * 0.34f + bob(3.0)
        drawLayer(canvas, deckBack, bx, by, bhw, 70)
        // In front: the ceiling, drifting and floating as the cloud does.
        val hw = s * fw / 2
        buildLayer(deckFront, hw, DECK_FRONT, 0.44f, DECK_CLAY)
        val sway = (sin(time * 0.22) * 0.025 + sin(time * 0.53 + 1.1) * 0.01).toFloat() * s * dir
        val cx = ox + s * fx + sway
        val cy = oy + s * fy + bob(2.1)
        drawLayer(canvas, deckFront, cx, cy, hw, 120)
        visualBounds.union(bx - 0.98f * bhw, by - 0.40f * bhw, bx + 0.98f * bhw, by + 0.30f * bhw)
        visualBounds.union(cx - 0.98f * hw, cy - 0.48f * hw, cx + 0.98f * hw, cy + 0.44f * hw)
    }

    /** Rain: short, thick, rounded clay streaks in blue, a lighter edge on each. */
    private fun drawRain(canvas: Canvas, c: SceneConditions) {
        if (drops == 0) return
        val (vx, vy) = rainVelocity(c)
        val len = 0.045f
        for (i in 0 until drops) {
            val j = i * 4
            lines[j] = rx[i]; lines[j + 1] = ry[i]
            lines[j + 2] = rx[i] - vx * rs[i] * len; lines[j + 3] = ry[i] - vy * rs[i] * len
        }
        val d = resources.displayMetrics.density
        canvas.save()
        canvas.clipRect(ox, rainTop(), ox + side, oy + side)
        streakPaint.strokeWidth = 4.2f * d
        streakPaint.color = RAIN_DARK
        canvas.drawLines(lines, 0, drops * 4, streakPaint)
        canvas.translate(-0.8f * d, -0.8f * d)
        streakPaint.strokeWidth = 2.4f * d
        streakPaint.color = RAIN_LIGHT
        canvas.drawLines(lines, 0, drops * 4, streakPaint)
        canvas.restore()
        visualBounds.union(ox + side * 0.1f, rainTop(), ox + side * 0.9f, oy + side)
    }

    /** One small white clay ball, drawn for every flake. */
    private val flakeBall: Bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val (light, base, dark) = SNOW
        p.shader = RadialGradient(24f - 8f, 24f - 9f, 34f, intArrayOf(light, base, dark), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawCircle(24f, 24f, 22f, p)
    }

    private fun drawSnow(canvas: Canvas) {
        if (flakes == 0) return
        val r = 4.2f * resources.displayMetrics.density
        for (i in 0 until flakes) {
            val rr = r * (0.8f + (i % 3) * 0.15f)
            rect.set(sx[i] - rr, sy[i] - rr, sx[i] + rr, sy[i] + rr)
            canvas.drawBitmap(flakeBall, null, rect, bmpPaint)
        }
        visualBounds.union(ox + side * 0.1f, rainTop(), ox + side * 0.9f, oy + side)
    }

    /** Lightning: a chunky clay bolt in yellow, flashing in now and then. */
    private fun drawBolt(canvas: Canvas) {
        if (boltLife <= 0) return
        val s = side
        val x0 = boltX
        val y0 = rainTop()
        discPath.reset()
        for ((i, p) in BOLT.withIndex()) {
            val px = x0 + p.first * s
            val py = y0 + p.second * s
            if (i == 0) discPath.moveTo(px, py) else discPath.lineTo(px, py)
        }
        discPath.close()
        paint.style = Paint.Style.FILL
        val (light, base, dark) = SUN_YELLOW
        paint.shader = clayShader(x0, y0 + s * 0.2f, s * 0.2f, light, base, dark)
        paint.alpha = (255 * boltLife.coerceIn(0.0, 1.0)).toInt()
        canvas.drawPath(discPath, paint)
        paint.alpha = 255
        paint.shader = null
    }

    /** Fog: rounded clay bars in pale gray, drifting slowly under the cloud. */
    private fun drawFog(canvas: Canvas) {
        val s = side
        paint.style = Paint.Style.FILL
        val (light, base, dark) = FOG
        for (b in 0 until 3) {
            val y = oy + s * (0.66f + b * 0.11f) + (sin(time * 0.15 + b * 2.1) * s * 0.01).toFloat()
            val half = s * 0.032f
            val shift = (sin(time * 0.2 + b) * s * 0.04).toFloat()
            val x0 = ox + s * (0.14f + (b % 2) * 0.08f) + shift
            val x1 = ox + s * (0.86f - ((b + 1) % 2) * 0.08f) + shift
            paint.shader = LinearGradient(0f, y - half, 0f, y + half, intArrayOf(light, base, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            rect.set(x0, y - half, x1, y + half)
            canvas.drawRoundRect(rect, half, half, paint)
        }
        paint.shader = null
        visualBounds.union(ox + s * 0.14f, oy + s * 0.6f, ox + s * 0.86f, oy + s * 0.85f)
    }

    companion object {
        private const val FRAME_MS = 1000L / 24
        private const val DROP_CAP = 64
        private const val FLAKE_CAP = 40

        // Clay colours: (lit, body, shade).
        private val SUN_YELLOW = Triple(0xFFFFE58A.toInt(), 0xFFFFC531.toInt(), 0xFFE08A10.toInt())
        private val SUN_RED = Triple(0xFFFF9A84.toInt(), 0xFFF0533F.toInt(), 0xFFB02A24.toInt())
        private val MOON = Triple(0xFFFFFFFF.toInt(), 0xFFEDEDF2.toInt(), 0xFFB4B7C4.toInt())
        /** The matte black cloud: its highlight (soft, see-through), body, and deep underside. */
        private val CLOUD_BLACK = Triple(0x5A8A8C96, 0xFF2A2B30.toInt(), 0xFF0E0E11.toInt())
        private val SNOW = Triple(0xFFFFFFFF.toInt(), 0xFFF1F3F8.toInt(), 0xFFB9BFCC.toInt())
        private val FOG = Triple(0xFFF2F3F6.toInt(), 0xFFD6D8DE.toInt(), 0xFFA9ADB8.toInt())
        private const val RAIN_DARK = 0xFF3C7FD6.toInt()
        private const val RAIN_LIGHT = 0xFF8EC2FF.toInt()

        /** The cloud's spheres: (dx, dy, r) as fractions of its half-width, over a rounded base. */
        private val SPHERES = floatArrayOf(
            -0.48f, 0.00f, 0.40f,
            0.00f, -0.22f, 0.52f,
            0.46f, -0.02f, 0.42f,
        )

        /** The overcast deck in front: deeper near-black underneath, a fainter highlight on top. */
        private val DECK_CLAY = Triple(0x2E8A8C96, 0xFF232428.toInt(), 0xFF060608.toInt())
        /** The layer behind it: a clear step paler (slate grey), so the two read as two layers. */
        private val DECK_BACK_CLAY = Triple(0x4AB4B7C0, 0xFF5C5E66.toInt(), 0xFF3A3C43.toInt())
        /** The deck's front: low, broad spheres, a flat top (half-widths, as [SPHERES]). */
        private val DECK_FRONT = floatArrayOf(
            -0.64f, 0.02f, 0.30f,
            -0.22f, -0.08f, 0.38f,
            0.22f, -0.10f, 0.38f,
            0.64f, 0.00f, 0.32f,
        )
        /** The layer behind: flatter still. */
        private val DECK_BACK = floatArrayOf(
            -0.56f, 0.02f, 0.26f,
            -0.10f, -0.06f, 0.32f,
            0.40f, -0.02f, 0.30f,
        )

        /** The bolt: a chunky zigzag, (x, y) as fractions of the square, from under the cloud. */
        private val BOLT = listOf(0.03f to 0f, -0.07f to 0.17f, -0.005f to 0.17f, -0.06f to 0.34f, 0.08f to 0.12f, 0.015f to 0.12f, 0.07f to 0f)
    }
}
