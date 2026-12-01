package io.github.iamth3doctor.ashen

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Ash flakes (screen space, drifting down) and embers (image space, rising from the cracks).
 * Plain CPU simulation: at most a couple of hundred points, so it costs next to nothing, and speed
 * changes never make anything jump.
 */
class Particles(private val density: Float, seed: Int = 1) {

    private val rnd = Random(seed)

    /** Spawn points along the cracks, image uv pairs, from the crack map. */
    var crackPoints: FloatArray = FloatArray(0)

    var ashTarget = 0
    var emberTarget = 0

    private class Ash(var x: Float, var y: Float, var vy: Float, var sway: Float, var phase: Float,
                      var size: Float, var alpha: Float)

    private class Ember(var u: Float, var v: Float, var vu: Float, var vv: Float, var age: Float,
                        var life: Float, var size: Float, var phase: Float, val burst: Boolean)

    private val ash = ArrayList<Ash>()
    private val embers = ArrayList<Ember>()

    val ashCount get() = ash.size
    val emberCount get() = embers.size

    private fun f(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    private fun newAsh(anywhere: Boolean) = Ash(
        x = rnd.nextFloat(),
        y = if (anywhere) f(-0.05f, 1.0f) else f(-0.08f, -0.02f),
        vy = f(0.012f, 0.032f),
        sway = f(0.004f, 0.014f),
        phase = f(0f, (2 * PI).toFloat()),
        size = f(1.3f, 3.2f) * density,
        alpha = f(0.14f, 0.42f),
    )

    private fun crackPoint(crop: Crop): Pair<Float, Float>? {
        val n = crackPoints.size / 2
        if (n == 0) return null
        // Prefer cracks that are on screen (folded vs unfolded crops differ a lot).
        repeat(12) {
            val i = rnd.nextInt(n) * 2
            if (crop.containsImage(crackPoints[i], crackPoints[i + 1], -0.02f)) {
                return crackPoints[i] to crackPoints[i + 1]
            }
        }
        return null
    }

    private fun newEmber(crop: Crop, burst: Boolean, ageFrac: Float = 0f): Ember? {
        val (u, v) = crackPoint(crop) ?: return null
        val life = if (burst) f(2.4f, 4.6f) else f(3.5f, 7.5f)
        return Ember(
            u = u + f(-0.004f, 0.004f), v = v,
            vu = f(-0.004f, 0.004f),
            vv = if (burst) -f(0.030f, 0.070f) else -f(0.008f, 0.020f),
            age = life * ageFrac, life = life,
            size = (if (burst) f(2.2f, 4.2f) else f(1.8f, 3.4f)) * density,
            phase = f(0f, (2 * PI).toFloat()),
            burst = burst,
        )
    }

    fun burst(crop: Crop, count: Int = 34) {
        repeat(count) { newEmber(crop, burst = true, ageFrac = f(0f, 0.12f))?.let(embers::add) }
    }

    /** Advances by [dt] seconds of animation time; [t] is the running animation clock. */
    fun update(dt: Float, t: Float, crop: Crop, embersEnabled: Boolean) {
        while (ash.size < ashTarget) ash.add(newAsh(anywhere = true))
        while (ash.size > ashTarget) ash.removeAt(ash.size - 1)
        for (a in ash) {
            a.y += a.vy * dt
            a.x += sin(t * 0.7f + a.phase) * a.sway * dt
            if (a.y > 1.06f || a.x < -0.05f || a.x > 1.05f) {
                val n = newAsh(anywhere = false)
                a.x = n.x; a.y = n.y; a.vy = n.vy; a.sway = n.sway; a.size = n.size; a.alpha = n.alpha
            }
        }

        val it = embers.iterator()
        while (it.hasNext()) {
            val e = it.next()
            e.age += dt
            e.u += (e.vu + sin(t * 1.3f + e.phase) * 0.003f) * dt
            e.v += e.vv * dt
            e.vv *= 1f - 0.08f * dt                         // they slow as they cool
            if (e.age >= e.life) it.remove()
        }
        val ambient = if (embersEnabled) emberTarget else 0
        var live = embers.count { !it.burst }
        // When far below the target (start-up, glow switched back on) new embers start part-way
        // through their life, so they trickle up rather than arriving in one wave.
        while (live < ambient) {
            val catchUp = live < ambient / 2
            val e = newEmber(crop, burst = false, ageFrac = if (catchUp) f(0f, 0.8f) else 0f) ?: break
            embers.add(e); live++
        }
    }

    /**
     * Writes point sprites into [out] (x, y, size, opacity, heat per point; screen uv). [shiftX],
     * [shiftY] are the parallax shift per unit of depth, in screen uv. Returns the point count.
     */
    fun fill(out: FloatArray, crop: Crop, shiftX: Float, shiftY: Float, t: Float): Int {
        var n = 0
        fun put(x: Float, y: Float, size: Float, alpha: Float, heat: Float) {
            if (n * STRIDE + STRIDE > out.size || alpha <= 0.003f) return
            val o = n * STRIDE
            out[o] = x; out[o + 1] = y; out[o + 2] = size; out[o + 3] = alpha; out[o + 4] = heat
            n++
        }
        for (a in ash) put(a.x - shiftX * 0.6f, a.y - shiftY * 0.6f, a.size, a.alpha, 0f)
        for (e in embers) {
            val k = e.age / e.life
            val fadeIn = (k / 0.12f).coerceAtMost(1f)
            val flicker = 0.8f + 0.2f * sin(t * 9f + e.phase * 3f)
            val alpha = fadeIn * (1f - k).pow(1.4f) * flicker * (if (e.burst) 0.95f else 0.75f)
            val heat = (1f - k * 0.85f).coerceIn(0.05f, 1f)
            put(crop.toScreenX(e.u) - shiftX * 0.38f, crop.toScreenY(e.v) - shiftY * 0.38f,
                e.size * (1f - 0.35f * k), alpha, heat)
        }
        return n
    }

    companion object {
        const val STRIDE = 5
        const val MAX_POINTS = 320
    }
}
