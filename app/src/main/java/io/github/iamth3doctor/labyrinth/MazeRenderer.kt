package io.github.iamth3doctor.labyrinth

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import io.github.iamth3doctor.labyrinth.maze.CameraRig
import io.github.iamth3doctor.labyrinth.maze.Density
import io.github.iamth3doctor.labyrinth.maze.GeometryBuilder
import io.github.iamth3doctor.labyrinth.maze.Mat4
import io.github.iamth3doctor.labyrinth.maze.Maze
import io.github.iamth3doctor.labyrinth.maze.Theme
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Draws the maze. Runs on GLSurfaceView's GL thread; the wallpaper engine only flips the
 * volatile settings below and asks for frames, so the maze itself is single-threaded.
 */
class MazeRenderer(private val density: Float) : GLSurfaceView.Renderer {

    @Volatile var speed = 0.85
    @Volatile var theme: Theme = Theme.NEON
    @Volatile var mazeDensity = Density.NORMAL
    @Volatile var slowFactor = 1.0
    /** -1..1 from the launcher's page scroll. */
    @Volatile var parallax = 0f
    val reshuffle = AtomicBoolean(false)

    private val maze = Maze(System.nanoTime())
    private val camera = CameraRig()
    private val geometry = GeometryBuilder()

    private var program = 0
    private var aPos = 0
    private var aCol = 0
    private var uMvp = 0
    private var uCam = 0
    private var uFog = 0
    private var uFogRange = 0
    private val vbo = IntArray(2)
    private var triBuf: FloatBuffer = alloc(32 * 1024)
    private var lineBuf: FloatBuffer = alloc(32 * 1024)

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)
    private var lastNanos = 0L
    private var width = 1
    private var height = 1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = buildProgram()
        aPos = GLES20.glGetAttribLocation(program, "a_pos")
        aCol = GLES20.glGetAttribLocation(program, "a_col")
        uMvp = GLES20.glGetUniformLocation(program, "u_mvp")
        uCam = GLES20.glGetUniformLocation(program, "u_cam")
        uFog = GLES20.glGetUniformLocation(program, "u_fog")
        uFogRange = GLES20.glGetUniformLocation(program, "u_fogRange")
        GLES20.glGenBuffers(2, vbo, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        lastNanos = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        // Called on first creation and on every resize, including fold/unfold.
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / height
        Mat4.perspective(proj, Mat4.fovFor(aspect), aspect, 0.04f, 40f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        // Clamp so coming back from the lock screen or an invisible spell doesn't jump ahead.
        val dt = if (lastNanos == 0L) 1.0 / 30 else ((now - lastNanos) / 1e9).coerceIn(0.0, 0.1)
        lastNanos = now

        val th = theme
        maze.density = mazeDensity
        if (reshuffle.getAndSet(false)) maze.reshuffle()
        maze.update(dt, speed * slowFactor)
        camera.update(maze, dt.toFloat(), parallax)
        geometry.build(maze, th)

        val e = camera.eye
        val t = camera.target
        Mat4.lookAt(view, e[0], e[1], e[2], t[0], t[1], t[2])
        Mat4.multiply(mvp, proj, view)

        GLES20.glClearColor(th.fog[0], th.fog[1], th.fog[2], 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniform3f(uCam, e[0], e[1], e[2])
        GLES20.glUniform3f(uFog, th.fog[0], th.fog[1], th.fog[2])
        GLES20.glUniform2f(uFogRange, th.fogStart, th.fogEnd)

        // Faces pushed back a touch so the edge lines always sit cleanly on top.
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(1f, 1f)
        triBuf = upload(vbo[0], triBuf, geometry.tris, geometry.triFloats)
        draw(GLES20.GL_TRIANGLES, geometry.triFloats / 6)
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)

        GLES20.glLineWidth((density * 1.1f).coerceIn(1f, 4f))
        lineBuf = upload(vbo[1], lineBuf, geometry.lines, geometry.lineFloats)
        draw(GLES20.GL_LINES, geometry.lineFloats / 6)
    }

    private fun upload(id: Int, buf: FloatBuffer, data: FloatArray, n: Int): FloatBuffer {
        val b = if (buf.capacity() < n) alloc(data.size) else buf
        b.clear()
        b.put(data, 0, n)
        b.flip()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, n * 4, b, GLES20.GL_STREAM_DRAW)
        return b
    }

    private fun draw(mode: Int, count: Int) {
        if (count == 0) return
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aCol)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, 0)
        GLES20.glVertexAttribPointer(aCol, 3, GLES20.GL_FLOAT, false, 24, 12)
        GLES20.glDrawArrays(mode, 0, count)
    }

    private fun buildProgram(): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "link: " + GLES20.glGetProgramInfoLog(p))
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "compile: " + GLES20.glGetShaderInfoLog(s))
        return s
    }

    companion object {
        private const val TAG = "Labyrinth"

        private fun alloc(floats: Int): FloatBuffer =
            ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        private const val VERTEX = """
            uniform mat4 u_mvp;
            uniform vec3 u_cam;
            attribute vec3 a_pos;
            attribute vec3 a_col;
            varying vec3 v_col;
            varying float v_dist;
            void main() {
                v_col = a_col;
                v_dist = distance(a_pos, u_cam);
                gl_Position = u_mvp * vec4(a_pos, 1.0);
            }
        """

        private const val FRAGMENT = """
            precision mediump float;
            uniform vec3 u_fog;
            uniform vec2 u_fogRange;
            varying vec3 v_col;
            varying float v_dist;
            void main() {
                float f = smoothstep(u_fogRange.x, u_fogRange.y, v_dist);
                gl_FragColor = vec4(mix(v_col, u_fog, f), 1.0);
            }
        """
    }
}
