package io.github.iamth3doctor.searchlight.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.PowerManager
import android.view.Choreographer
import android.view.View
import androidx.core.content.ContextCompat
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.widgets.FloatingCondition.Kind
import io.github.iamth3doctor.searchlight.weather.ScenePalette
import io.github.iamth3doctor.searchlight.weather.ScenePhysics
import io.github.iamth3doctor.searchlight.weatherapp.SceneRenderer.Companion.mix
import io.github.iamth3doctor.searchlight.weatherapp.SceneRenderer.Companion.withAlpha
import io.github.iamth3doctor.searchlight.weatherapp.Skins
import io.github.iamth3doctor.searchlight.weatherapp.WeatherSceneView
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The Weather widget's 2 × 2: just the condition, one big visual floating on the wallpaper, drawn
 * the way the living scene draws it — the sun's soft glow and disc, the moon in its real phase
 * with its craters, soft puff clouds with a shaded underside, rain as slanted streaks, snow,
 * lightning, fog — and moving the way it moves there (the cloud drifting, the rain and snow
 * falling, the bolt now and then). No sky, no hills, no text: everything else is transparent.
 *
 * Which visual: the same rules as the weather screen ([SpongeArt.name]) — drops only when rain is
 * really falling, the moon by the real sunrise and sunset. It animates only while it can be seen,
 * and holds still in battery saver, like the scene ([WeatherSceneView.powerSave]).
 */
/** Which one visual the 2x2 shows for the weather now: the weather screen's rules ([SpongeArt.name]). */
object FloatingCondition {
    enum class Kind { SUN, MOON, PARTLY_SUN, PARTLY_MOON, CLOUD, RAIN, SNOW, STORM, FOG }

    fun of(c: SceneConditions): Kind = when (SpongeArt.name(c.code, c.sky, c.thunder, c.day)) {
        "thunder" -> Kind.STORM
        "snow" -> Kind.SNOW
        "rain" -> Kind.RAIN
        "fog" -> Kind.FOG
        "clear_day" -> Kind.SUN
        "clear_night" -> Kind.MOON
        "partly_day" -> Kind.PARTLY_SUN
        "partly_night" -> Kind.PARTLY_MOON
        else -> Kind.CLOUD
    }
}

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

    private var palette: ScenePalette = Skins.current.scene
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
    private val skinListener: () -> Unit = { palette = Skins.current.scene; invalidate() }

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
        Skins.addListener(skinListener)
        palette = Skins.current.scene
        if (!receiverOn) {
            ContextCompat.registerReceiver(context, powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverOn = true
        }
        updateRunning()
    }

    override fun onDetachedFromWindow() {
        Skins.removeListener(skinListener)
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
        Kind.CLOUD -> Triple(0.5f, 0.56f, 0.92f)
        Kind.PARTLY_SUN, Kind.PARTLY_MOON -> Triple(0.58f, 0.66f, 0.76f)
        Kind.FOG -> Triple(0.5f, 0.40f, 0.84f)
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
    private val bolt = Path()

    private fun stepLightning(dt: Double) {
        boltLife = (boltLife - dt / 0.3).coerceAtLeast(0.0)
        nextStrike -= dt
        if (nextStrike > 0) return
        nextStrike = 4.0 + rnd.nextDouble() * 5
        boltLife = 1.0
        val (cx, _, cw) = cloudBox(Kind.STORM)
        var x = ox + side * (cx + (rnd.nextFloat() - 0.5f) * cw * 0.4f)
        var y = rainTop()
        bolt.reset()
        bolt.moveTo(x, y)
        val bottom = oy + side * 0.94f
        while (y < bottom) {
            y += side * (0.06f + rnd.nextFloat() * 0.06f)
            x += side * (rnd.nextFloat() - 0.5f) * 0.12f
            bolt.lineTo(x, y.coerceAtMost(bottom))
        }
    }

    // ------------------------------------------------------------------ drawing

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()
    private val moonPath = Path()
    private val oval = RectF()

    override fun onDraw(canvas: Canvas) {
        val c = conditions ?: return
        val k = kind ?: return
        val s = side
        if (s <= 0f) return
        if (!animating && frames == 0L) step(0.0)
        visualBounds.setEmpty()
        when (k) {
            Kind.SUN -> drawSun(canvas, c, ox + s * 0.5f, oy + s * 0.5f, s * 0.24f)
            Kind.MOON -> drawMoon(canvas, c, ox + s * 0.5f, oy + s * 0.5f, s * 0.30f)
            Kind.PARTLY_SUN -> { drawSun(canvas, c, ox + s * 0.36f, oy + s * 0.36f, s * 0.19f); drawCloud(canvas, c, k) }
            Kind.PARTLY_MOON -> { drawMoon(canvas, c, ox + s * 0.36f, oy + s * 0.34f, s * 0.22f); drawCloud(canvas, c, k) }
            Kind.CLOUD -> drawCloud(canvas, c, k)
            Kind.RAIN -> { drawRain(canvas, c); drawCloud(canvas, c, k) }
            Kind.STORM -> { drawRain(canvas, c); drawBolt(canvas); drawCloud(canvas, c, k) }
            Kind.SNOW -> { drawSnow(canvas); drawCloud(canvas, c, k) }
            Kind.FOG -> { drawCloud(canvas, c, k); drawFog(canvas, c) }
        }
    }

    private fun darkness(c: SceneConditions) = c.darkness

    /** The sun as the scene draws it: a warm glow, then the disc. */
    private fun drawSun(canvas: Canvas, c: SceneConditions, x: Float, y: Float, r: Float) {
        val low = ((8 - c.sunAltDeg) / 10).coerceIn(0.0, 1.0)
        bmpPaint.colorFilter = PorterDuffColorFilter(mix(palette.sunGlow.first, palette.sunGlow.second, low), PorterDuff.Mode.SRC_IN)
        bmpPaint.alpha = 255
        val g = r * 2.05f
        rect.set(x - g, y - g, x + g, y + g)
        canvas.drawBitmap(glow, null, rect, bmpPaint)
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = mix(palette.sunCore.first, palette.sunCore.second, low)
        canvas.drawCircle(x, y, r, paint)
        visualBounds.union(x - r, y - r, x + r, y + r)
    }

    /** The moon as the scene draws it: its glow, the dark side faintly, the lit part in its real phase, craters. */
    private fun drawMoon(canvas: Canvas, c: SceneConditions, x: Float, y: Float, r: Float) {
        bmpPaint.colorFilter = PorterDuffColorFilter(palette.moonGlow, PorterDuff.Mode.SRC_IN)
        bmpPaint.alpha = 150
        val g = r * 1.6f
        rect.set(x - g, y - g, x + g, y + g)
        canvas.drawBitmap(glow, null, rect, bmpPaint)
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = withAlpha(palette.moonDark, 0.55)
        canvas.drawCircle(x, y, r, paint)
        val waxing = c.moonAge < 0.5
        val k = cos(2 * PI * c.moonAge).toFloat()
        moonPath.reset()
        rect.set(x - r, y - r, x + r, y + r)
        moonPath.arcTo(rect, -90f, 180f)
        val rx = abs(k) * r
        oval.set(x - rx, y - r, x + rx, y + r)
        if (k > 0) moonPath.arcTo(oval, 90f, -180f) else moonPath.arcTo(oval, 90f, 180f)
        moonPath.close()
        canvas.save()
        if (!waxing) canvas.scale(-1f, 1f, x, y)
        paint.color = palette.moon
        canvas.drawPath(moonPath, paint)
        canvas.clipPath(moonPath)
        paint.color = withAlpha(mix(palette.moon, palette.moonDark, 0.28), 0.75)
        for ((dx, dy, cr) in CRATERS) canvas.drawCircle(x + dx * r, y + dy * r, cr * r, paint)
        canvas.restore()
        visualBounds.union(x - r, y - r, x + r, y + r)
    }

    /** The cloud's colour as the scene picks it: white, graying under rain and storm, darker at night. */
    private fun cloudColor(c: SceneConditions, k: Kind): Int {
        val wet = when (k) { Kind.STORM -> 0.75; Kind.RAIN -> 0.35 + 0.4 * c.rain.coerceIn(0.0, 1.0); Kind.SNOW -> 0.15; else -> 0.0 }
        var col = mix(palette.cloudClear, palette.cloudRain, wet.coerceIn(0.0, 0.85))
        // Toward the scene's night cloud, a little less far: with no night sky behind it, the wallpaper is its sky.
        col = mix(col, palette.cloudNight, darkness(c) * 0.6)
        val dusk = (1 - abs(c.sunAltDeg - 1) / 9).coerceIn(0.0, 1.0)
        return mix(col, palette.cloudDusk, dusk * 0.28)
    }

    /** One big soft cloud, built from the scene's puffs: the shaded underside a little lower, then the cloud. */
    private fun drawCloud(canvas: Canvas, c: SceneConditions, k: Kind) {
        val (fx, fy, fw) = cloudBox(k)
        val s = side
        val width = s * fw
        // It drifts a little with the wind and back, as the scene's clouds drift.
        val sway = (sin(time * 0.22) * 0.025 + sin(time * 0.53 + 1.1) * 0.01).toFloat() * s * (if (wind < -3) -1f else 1f)
        val cx = ox + s * fx + sway
        val cy = oy + s * fy
        val base = cloudColor(c, k)
        val shade = mix(base, Color.BLACK, 0.22)
        for (pass in 0..1) {
            bmpPaint.colorFilter = PorterDuffColorFilter(if (pass == 0) shade else base, PorterDuff.Mode.SRC_IN)
            bmpPaint.alpha = if (pass == 0) 204 else 255
            val dy = if (pass == 0) width * 0.035f else 0f
            var i = 0
            while (i < PUFFS.size) {
                val r = PUFFS[i + 2] * width * 0.5f
                val px = cx + PUFFS[i] * width * 0.5f
                val py = cy + PUFFS[i + 1] * width * 0.5f + dy
                rect.set(px - r, py - r, px + r, py + r)
                canvas.drawBitmap(puff, null, rect, bmpPaint)
                i += 3
            }
        }
        visualBounds.union(cx - width / 2, cy - width * 0.36f, cx + width / 2, cy + width * 0.2f)
    }

    private fun drawRain(canvas: Canvas, c: SceneConditions) {
        if (drops == 0) return
        val (vx, vy) = rainVelocity(c)
        val len = 0.05f
        for (i in 0 until drops) {
            val j = i * 4
            lines[j] = rx[i]; lines[j + 1] = ry[i]
            lines[j + 2] = rx[i] - vx * rs[i] * len; lines[j + 3] = ry[i] - vy * rs[i] * len
        }
        rainPaint.strokeWidth = 1.8f * resources.displayMetrics.density
        rainPaint.color = withAlpha(palette.rain, 0.85 - darkness(c) * 0.12)
        canvas.save()
        canvas.clipRect(ox, rainTop(), ox + side, oy + side)
        canvas.drawLines(lines, 0, drops * 4, rainPaint)
        canvas.restore()
        visualBounds.union(ox + side * 0.1f, rainTop(), ox + side * 0.9f, oy + side)
    }

    private fun drawSnow(canvas: Canvas) {
        if (flakes == 0) return
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = withAlpha(palette.snow, 0.92)
        val r = 2.6f * resources.displayMetrics.density
        for (i in 0 until flakes) canvas.drawCircle(sx[i], sy[i], r * (0.8f + (i % 3) * 0.15f), paint)
        visualBounds.union(ox + side * 0.1f, rainTop(), ox + side * 0.9f, oy + side)
    }

    private fun drawBolt(canvas: Canvas) {
        if (boltLife <= 0) return
        strokePaint.color = Color.argb((255 * boltLife).toInt(), 255, 250, 225)
        strokePaint.strokeWidth = 2.6f * resources.displayMetrics.density
        canvas.drawPath(bolt, strokePaint)
    }

    /** Fog: soft bands under the cloud, drifting slowly, fading at their ends (no sky behind them). */
    private fun drawFog(canvas: Canvas, c: SceneConditions) {
        val col = mix(palette.fog.first, palette.fog.second, darkness(c))
        val s = side
        paint.style = Paint.Style.FILL
        for (b in 0 until 3) {
            val y = oy + s * (0.66f + b * 0.11f) + (sin(time * 0.15 + b * 2.1) * s * 0.01).toFloat()
            val half = s * 0.035f
            val shift = (sin(time * 0.2 + b) * s * 0.04).toFloat()
            val x0 = ox + s * (0.1f + (b % 2) * 0.08f) + shift
            val x1 = ox + s * (0.9f - ((b + 1) % 2) * 0.08f) + shift
            paint.shader = LinearGradient(x0, 0f, x1, 0f, intArrayOf(col and 0x00FFFFFF, withAlpha(col, 0.85), withAlpha(col, 0.85), col and 0x00FFFFFF),
                floatArrayOf(0f, 0.2f, 0.8f, 1f), Shader.TileMode.CLAMP)
            rect.set(x0, y - half, x1, y + half)
            canvas.drawRoundRect(rect, half, half, paint)
        }
        paint.shader = null
        visualBounds.union(ox + s * 0.1f, oy + s * 0.6f, ox + s * 0.9f, oy + s * 0.85f)
    }

    /** The scene's soft round puff (white, falling off to the edge). */
    private val puff: Bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(48f, 48f, 48f, intArrayOf(Color.WHITE, Color.argb(235, 255, 255, 255), Color.argb(120, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 0.78f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawCircle(48f, 48f, 48f, p)
    }

    /** The scene's glow (tinted when drawn). */
    private val glow: Bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.argb(200, 255, 255, 255), Color.argb(60, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawCircle(64f, 64f, 64f, p)
    }

    companion object {
        private const val FRAME_MS = 1000L / 24
        private const val DROP_CAP = 64
        private const val FLAKE_CAP = 40

        /** The scene's craters: (x, y, radius) as fractions of the moon's radius. */
        private val CRATERS = listOf(Triple(0.3f, -0.25f, 0.2f), Triple(-0.35f, 0.3f, 0.16f), Triple(0.15f, 0.45f, 0.11f), Triple(-0.1f, -0.5f, 0.1f))

        /**
         * The big cloud's puffs: (dx, dy, r) as fractions of its half-width. A cumulus: a tall
         * puff in the middle, smaller ones each side, a flat base.
         */
        private val PUFFS = floatArrayOf(
            -0.72f, 0.12f, 0.34f,
            -0.42f, -0.06f, 0.46f,
            -0.08f, -0.24f, 0.56f,
            0.30f, -0.12f, 0.50f,
            0.66f, 0.08f, 0.38f,
            -0.40f, 0.20f, 0.36f,
            0.06f, 0.16f, 0.42f,
            0.44f, 0.20f, 0.34f,
        )
    }
}
