package io.github.iamth3doctor.searchlight.battery

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import androidx.core.content.res.ResourcesCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.weatherapp.SceneRenderer
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The page's hero: a glass battery, lit from above, filled to the charge with a liquid of the
 * charge's colour (green, amber under 20%, red under 10%), its edge gently moving; while charging,
 * light rises through it. The percentage sits big inside. On opening the charge pours in. Still
 * (the settled picture) with animations off or in Battery Saver.
 */
class BatteryHeroView(context: Context) : View(context) {

    var level = 0
        set(value) { field = value.coerceIn(0, 100); contentDescription = "$field%"; invalidate() }
    var charging = false
        set(value) { field = value; update() }
    /** Print: the percentage and the shell's outline. */
    var ink = 0xFF1C1C21.toInt()
        set(value) { field = value; invalidate() }
    /** A soft dark edge under the print (night), or 0. */
    var inkShadow = 0
        set(value) { field = value; invalidate() }

    /** Frames drawn (tests). */
    var frames = 0L
        private set

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(ResourcesCompat.getFont(context, R.font.lexend) ?: Typeface.DEFAULT, 700, false)
        textAlign = Paint.Align.CENTER
    }
    private val shell = RectF()
    private val inner = RectF()
    private val path = Path()
    private var opened = 0L
    private var running = false

    private fun still(): Boolean =
        !android.animation.ValueAnimator.areAnimatorsEnabled() ||
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true

    /** Seconds since it opened. */
    private fun seconds(): Double = (SystemClock.uptimeMillis() - opened) / 1000.0

    /** The pour on opening: 0 to 1 over a second. */
    private fun pour(t: Double): Double {
        if (still()) return 1.0
        val x = (t / 1.1).coerceIn(0.0, 1.0)
        return 1 - (1 - x) * (1 - x) * (1 - x)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        opened = SystemClock.uptimeMillis()
        update()
    }

    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); update() }

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            invalidate()
            postOnAnimation(this)
        }
    }

    /** Start or stop the motion: animations or Battery Saver may have changed since it opened. */
    fun update() {
        val go = isAttachedToWindow && windowVisibility == VISIBLE && !still()
        if (go && !running) { running = true; postOnAnimation(frame) }
        if (!go) running = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        frames++
        val t = seconds()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        // The shell: a rounded glass case, its terminal at the end.
        val nubW = 9 * d
        val bodyH = min(h - 4 * d, (w - nubW) * 0.46f)
        val bodyW = min(w - nubW - 4 * d, bodyH / 0.46f)
        val left = (w - bodyW - nubW) / 2
        val top = (h - bodyH) / 2
        shell.set(left, top, left + bodyW, top + bodyH)
        val r = bodyH * 0.2f
        val wall = 4 * d
        // Its shadow on the panel.
        paint.shader = null
        paint.color = 0x22000000
        canvas.drawRoundRect(shell.left + 2 * d, shell.top + 5 * d, shell.right + 2 * d, shell.bottom + 6 * d, r, r, paint)
        // Gradients take the paint's alpha too: draw them opaque, their colours carry the transparency.
        paint.color = 0xFF000000.toInt()
        // The glass, faintly tinted.
        paint.shader = LinearGradient(0f, shell.top, 0f, shell.bottom, 0x40FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(shell, r, r, paint)
        // The terminal.
        val nubH = bodyH * 0.36f
        paint.shader = LinearGradient(0f, top + (bodyH - nubH) / 2, 0f, top + (bodyH + nubH) / 2,
            SceneRenderer.withAlpha(ink, 0.55), SceneRenderer.withAlpha(ink, 0.8), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(shell.right + d, top + (bodyH - nubH) / 2, shell.right + nubW, top + (bodyH + nubH) / 2, 3 * d, 3 * d, paint)
        paint.shader = null

        // The liquid: up to the charge, poured in on opening, its edge moving like a liquid's.
        inner.set(shell.left + wall + 2 * d, shell.top + wall + 2 * d, shell.right - wall - 2 * d, shell.bottom - wall - 2 * d)
        val ir = r - wall
        val color = BatteryMath.levelColor(level)
        val f = level / 100.0 * pour(t)
        val edge = inner.left + (inner.width() * f).toFloat()
        if (f > 0.002) {
            canvas.save()
            path.reset()
            path.addRoundRect(inner, ir, ir, Path.Direction.CW)
            canvas.clipPath(path)
            path.reset()
            path.moveTo(inner.left, inner.top)
            val steps = 24
            val amp = if (f >= 0.995) 0f else 3 * d
            for (k in 0..steps) {
                val y = inner.top + inner.height() * k / steps
                val wave = amp * sin(k / steps.toFloat() * 2 * PI.toFloat() + (t * 2.2).toFloat()) +
                    amp * 0.5f * sin(k / steps.toFloat() * 5 * PI.toFloat() - (t * 3.1).toFloat())
                path.lineTo(edge + wave, y)
            }
            path.lineTo(inner.left, inner.bottom)
            path.close()
            // Lit from above: lighter at the top, deeper at the bottom.
            paint.shader = LinearGradient(0f, inner.top, 0f, inner.bottom,
                SceneRenderer.mix(color, 0xFFFFFFFF.toInt(), 0.28), SceneRenderer.mix(color, 0xFF000000.toInt(), 0.22), Shader.TileMode.CLAMP)
            canvas.drawPath(path, paint)
            paint.shader = null
            // Charging: light rising through it, small bright motes drifting toward the edge.
            if (charging) {
                for (k in 0 until 9) {
                    val phase = ((t * (0.18 + k * 0.023) + k * 0.37) % 1.0).toFloat()
                    val x = inner.left + (edge - inner.left) * phase
                    val y = inner.top + inner.height() * (((k * 37) % 89) / 89f * 0.8f + 0.1f) + 2 * d * sin((t * 2 + k).toFloat())
                    paint.color = SceneRenderer.withAlpha(0xFFFFFFFF.toInt(), 0.55 * sin(PI * phase))
                    canvas.drawCircle(x, y, (1.6f + (k % 3) * 0.7f) * d, paint)
                }
            }
            canvas.restore()
        }
        // The glass's highlight along the top, and its outline.
        paint.color = 0xFF000000.toInt()
        paint.shader = LinearGradient(0f, shell.top, 0f, shell.top + bodyH * 0.45f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(shell.left + wall, shell.top + wall * 0.6f, shell.right - wall, shell.top + bodyH * 0.45f, ir, ir, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3 * d
        paint.color = SceneRenderer.withAlpha(ink, 0.7)
        canvas.drawRoundRect(shell.left + 1.5f * d, shell.top + 1.5f * d, shell.right - 1.5f * d, shell.bottom - 1.5f * d, r, r, paint)
        paint.style = Paint.Style.FILL

        // The percentage, big inside (a bolt before it while charging).
        text.textSize = bodyH * 0.42f
        text.color = ink
        if (inkShadow != 0) text.setShadowLayer(4 * d, 0f, 1f, inkShadow) else text.clearShadowLayer()
        val label = "$level%"
        val cy = shell.centerY() - (text.descent() + text.ascent()) / 2
        if (charging) {
            val tw = text.measureText(label)
            val bh = text.textSize * 0.62f
            val bx = shell.centerX() - tw / 2 - bh * 0.42f
            text.textAlign = Paint.Align.LEFT
            canvas.drawText(label, bx + bh * 0.42f + 2 * d, cy, text)
            text.textAlign = Paint.Align.CENTER
            bolt(canvas, bx - bh * 0.1f, shell.centerY(), bh)
        } else {
            canvas.drawText(label, shell.centerX(), cy, text)
        }
    }

    /** A lightning bolt centred at [cx], [cy], [size] tall. */
    private fun bolt(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val s = size / 2
        path.reset()
        path.moveTo(cx + 0.15f * s, cy - s)
        path.lineTo(cx - 0.45f * s, cy + 0.12f * s)
        path.lineTo(cx - 0.02f * s, cy + 0.12f * s)
        path.lineTo(cx - 0.15f * s, cy + s)
        path.lineTo(cx + 0.45f * s, cy - 0.15f * s)
        path.lineTo(cx + 0.02f * s, cy - 0.15f * s)
        path.close()
        paint.color = ink
        if (inkShadow != 0) paint.setShadowLayer(3 * d, 0f, 1f, inkShadow)
        canvas.drawPath(path, paint)
        paint.clearShadowLayer()
    }
}
