package io.github.iamth3doctor.ashen

import kotlin.math.PI
import kotlin.math.exp

/**
 * Everything that animates, independent of OpenGL: the animation clock, parallax, the eyes
 * opening (and the glint across them), the double-tap burst, and the particles. The renderer turns this into uniforms and draw calls.
 *
 * Inputs (settings, scroll, tilt, burst requests) are written from the main thread and read on
 * the GL thread, hence @Volatile.
 */
class Scene(density: Float, seed: Int = 1) {

    // ---- inputs ----
    @Volatile var motion = Motion.NORMAL
    @Volatile var glowEnabled = true
    @Volatile var eyesEnabled = true
    @Volatile var eyeFrequency = EyeFrequency.OCCASIONAL
    /** Parallax amplitude as a fraction of the screen; 0 = off. */
    @Volatile var parallax = 0.03f
    /** 1 normally, below 1 in Battery Saver. */
    @Volatile var slowFactor = 1f
    @Volatile var scrollX = 0f      // launcher page position, -1..1
    @Volatile var tiltX = 0f        // device tilt, -1..1
    @Volatile var tiltY = 0f
    @Volatile private var burstRequested = false

    fun requestBurst() { burstRequested = true }

    // ---- state ----
    val particles = Particles(density, seed)
    var crop = Crop(0f, 0f, 1f, 1f); private set
    private var screenW = 1
    private var screenH = 1
    private var cropMargin = -1f

    /** Animation time in seconds (runs slower in Calm and Battery Saver). Wrapped for precision. */
    var time = 0.0; private set
    var parX = 0f; private set
    var parY = 0f; private set
    var burst = 0f; private set
    val eyes = Eyes(seed + 13)
    /** How open the eyes are, 0 (closed stone lids) .. 1 (open), eased. */
    val open get() = eyes.open
    /** Glint sweep position, -1 when no glint is crossing the eyes. */
    val glint get() = eyes.glint

    fun resize(w: Int, h: Int) {
        screenW = w; screenH = h
        cropMargin = -1f
    }

    private fun updateCrop() {
        val m = parallax
        if (m == cropMargin) return
        cropMargin = m
        crop = Cover.compute(screenW, screenH, IMAGE_W, IMAGE_H, FOCUS_X, FOCUS_Y, m)
    }

    /** Advances by [realDt] seconds of wall-clock time. */
    fun step(realDt: Float) {
        updateCrop()
        val m = motion
        val dt = realDt.coerceIn(0f, 0.1f) * m.speed * slowFactor
        time += dt
        if (time > WRAP) time -= WRAP

        // Parallax eases toward its target so tilt jitter and page snaps never look jerky.
        val tx = (scrollX * 0.7f + tiltX * 0.6f).coerceIn(-1f, 1f)
        val ty = (tiltY * 0.6f).coerceIn(-1f, 1f)
        val k = 1f - exp(-realDt.coerceIn(0f, 0.1f) * 4f)
        parX += (tx - parX) * k
        parY += (ty - parY) * k

        // Double-tap: embers burst out of the cracks, the smoke thickens, then both settle.
        if (burstRequested) {
            burstRequested = false
            burst = 1f
            particles.burst(crop)
        }
        burst *= exp(-realDt.coerceIn(0f, 0.1f) / 2.6f)
        if (burst < 0.002f) burst = 0f

        // The eyes keep wall-clock timing (Motion changes their pace separately; Battery Saver
        // slows them along with everything else).
        eyes.step(realDt.coerceIn(0f, 0.1f) * slowFactor, eyesEnabled, eyeFrequency, m)

        particles.ashTarget = m.ash
        particles.emberTarget = m.embers
        particles.update(dt, time.toFloat(), crop, glowEnabled)
    }

    // ---- uniforms ----
    val phase get() = ((time % WRAP) / WRAP * 2 * PI).toFloat()
    val smoke get() = motion.smoke * (1f + 1.6f * burst)
    /** Crack glow; brightens very slightly while the eyes are open. */
    val glow get() = if (glowEnabled) motion.glow * (1f + 0.9f * burst) * (1f + 0.3f * open) else 0f
    /** Parallax in image uv per unit of depth difference. */
    val parImageX get() = parX * parallax * crop.scaleX
    val parImageY get() = parY * parallax * crop.scaleY
    val shiftX get() = parX * parallax
    val shiftY get() = parY * parallax

    /** [turns] whole noise tiles per clock wrap, so scrolling loops seamlessly when the clock wraps. */
    private fun scroll(turns: Int): Float {
        val x = time * turns / WRAP
        return (x - kotlin.math.floor(x)).toFloat()
    }

    /** Noise scroll offsets, already wrapped to 0..1 (the noise tiles). Smoke rises: +y. */
    fun flowA(out: FloatArray) {
        out[0] = scroll(1); out[1] = scroll(11)        // wisp layer 1: ~55 s per tile
        out[2] = scroll(-2); out[3] = scroll(17)       // wisp layer 2, a little faster
    }
    fun flowB(out: FloatArray) {
        out[0] = scroll(2); out[1] = scroll(5)         // smoke presence (fade in/out) and glow wander
        out[2] = scroll(3); out[3] = scroll(7)         // curl warp
    }

    companion object {
        const val IMAGE_W = 1080
        const val IMAGE_H = 2519
        const val FOCUS_X = 552f / IMAGE_W
        const val FOCUS_Y = 1110f / IMAGE_H     // between the eyes and the mouth
        /** Iris centres and eye half-extent, image pixels (also in tools/make_maps.py). */
        val EYES = floatArrayOf(390f / IMAGE_W, 935f / IMAGE_H, 722f / IMAGE_W, 937f / IMAGE_H)
        val EYE_R = floatArrayOf(92f / IMAGE_W, 44f / IMAGE_H)
        /** Closed-lid half-extent per eye, and the crop size of each eye in lids.png (make_maps.py). */
        val LID_R = floatArrayOf(104f / IMAGE_W, 47f / IMAGE_H, 96f / IMAGE_W, 47f / IMAGE_H)
        val LID_BOX = floatArrayOf(280f / IMAGE_W, 160f / IMAGE_H)
        /** The animation clock wraps every 600 s; every periodic thing is built to loop over it. */
        const val WRAP = 600.0
    }
}
