package io.github.iamth3doctor.labyrinth.maze

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Smoothed first-person camera riding the maze's path curve, with home-screen parallax. */
class CameraRig {
    val eye = FloatArray(3)
    val target = FloatArray(3)
    private val look = FloatArray(3)
    private val tmp = FloatArray(3)
    private var hasLook = false
    private var parallax = 0f
    private var openness = 0f

    /** [parallaxTarget] is -1..1 from the launcher's page scroll. */
    fun update(maze: Maze, dt: Float, parallaxTarget: Float) {
        maze.curve(maze.s, eye)
        eye[1] += EYE_HEIGHT
        // In open Penrose sections, gaze further round the curve so the loop is in view.
        openness += (maze.openness(maze.s) - openness) * (1f - exp(-2f * dt))
        maze.curve(maze.s + LOOK_AHEAD + LOOP_LOOK_AHEAD * openness, tmp)
        tmp[1] += EYE_HEIGHT - 0.05f
        var dx = tmp[0] - eye[0]; var dy = tmp[1] - eye[1]; var dz = tmp[2] - eye[2]
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        dx /= l; dy /= l; dz /= l
        if (!hasLook) {
            look[0] = dx; look[1] = dy; look[2] = dz
            hasLook = true
        } else {
            // Exponential smoothing hides any sudden change when the corridor ahead is rebuilt.
            val k = 1f - exp(-LOOK_RATE * dt)
            look[0] += (dx - look[0]) * k
            look[1] += (dy - look[1]) * k
            look[2] += (dz - look[2]) * k
        }
        parallax += (parallaxTarget - parallax) * (1f - exp(-8f * dt))

        // Parallax: yaw the view a little and slide sideways a touch.
        val yaw = parallax * PARALLAX_YAW
        val c = cos(yaw); val s = sin(yaw)
        val lx = look[0] * c - look[2] * s
        val lz = look[0] * s + look[2] * c
        val hl = sqrt(lx * lx + lz * lz).coerceAtLeast(1e-4f)
        eye[0] += -lz / hl * parallax * PARALLAX_SHIFT
        eye[2] += lx / hl * parallax * PARALLAX_SHIFT
        target[0] = eye[0] + lx
        target[1] = eye[1] + look[1]
        target[2] = eye[2] + lz
    }

    companion object {
        const val EYE_HEIGHT = 0.5f
        const val LOOK_AHEAD = 1.25
        const val LOOP_LOOK_AHEAD = 1.6
        const val LOOK_RATE = 5f
        const val PARALLAX_YAW = 0.16f
        const val PARALLAX_SHIFT = 0.09f
    }
}
