package io.github.iamth3doctor.labyrinth.maze

import kotlin.math.sqrt
import kotlin.math.tan

/** Minimal column-major 4x4 matrix helpers (same layout as OpenGL / android.opengl.Matrix). */
object Mat4 {
    fun perspective(m: FloatArray, fovYDeg: Float, aspect: Float, near: Float, far: Float) {
        val f = 1f / tan(Math.toRadians(fovYDeg / 2.0)).toFloat()
        m.fill(0f)
        m[0] = f / aspect
        m[5] = f
        m[10] = (far + near) / (near - far)
        m[11] = -1f
        m[14] = 2f * far * near / (near - far)
    }

    fun lookAt(m: FloatArray, ex: Float, ey: Float, ez: Float, cx: Float, cy: Float, cz: Float) {
        var fx = cx - ex; var fy = cy - ey; var fz = cz - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
        fx /= fl; fy /= fl; fz /= fl
        // side = f x up(0,1,0)
        var sx = -fz; val sy = 0f; var sz = fx
        val sl = sqrt(sx * sx + sz * sz).coerceAtLeast(1e-6f)
        sx /= sl; sz /= sl
        // u = s x f
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx
        m[0] = sx; m[1] = ux; m[2] = -fx; m[3] = 0f
        m[4] = sy; m[5] = uy; m[6] = -fy; m[7] = 0f
        m[8] = sz; m[9] = uz; m[10] = -fz; m[11] = 0f
        m[12] = -(sx * ex + sy * ey + sz * ez)
        m[13] = -(ux * ex + uy * ey + uz * ez)
        m[14] = fx * ex + fy * ey + fz * ez
        m[15] = 1f
    }

    fun multiply(out: FloatArray, a: FloatArray, b: FloatArray) {
        for (c in 0 until 4) for (r in 0 until 4) {
            var v = 0f
            for (k in 0 until 4) v += a[k * 4 + r] * b[c * 4 + k]
            out[c * 4 + r] = v
        }
    }

    /** Vertical field of view that keeps at least ~62° horizontally, so a narrow (folded,
     *  portrait) screen still sees both corridor walls, and a wide (unfolded) one isn't fisheyed. */
    fun fovFor(aspect: Float): Float {
        val minHorizontal = Math.toRadians(62.0)
        val v = 2.0 * kotlin.math.atan(tan(minHorizontal / 2) / aspect)
        return Math.toDegrees(v).toFloat().coerceIn(58f, 100f)
    }
}
