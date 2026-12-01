package io.github.iamth3doctor.ashen

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Draws the portrait and its living layers: one full-screen pass (portrait, parallax, crack glow,
 * eye lids and glint, smoke) and one batch of point sprites (ash, embers). Runs on the GLSurfaceView thread.
 */
class AshenRenderer(private val assets: AssetManager, val scene: Scene) : GLSurfaceView.Renderer {

    private var portraitProg = 0
    private var particleProg = 0
    private var texImage = 0
    private var texMaps = 0
    private var texNoise = 0
    private var texLids = 0
    private var quad = 0
    private var ok = false

    private val points = FloatArray(Particles.MAX_POINTS * Particles.STRIDE)
    private val pointBuf: FloatBuffer = ByteBuffer.allocateDirect(points.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val flowA = FloatArray(4)
    private val flowB = FloatArray(4)
    private var lastFrame = 0L

    // Uniform / attribute locations.
    private var uScale = 0; private var uOffset = 0; private var uPar = 0; private var uAspect = 0
    private var uFlowA = 0; private var uFlowB = 0; private var uPhase = 0; private var uSmoke = 0
    private var uGlow = 0; private var uEyes = 0; private var uEyeR = 0; private var uGlint = 0
    private var uLidR = 0; private var uLidBox = 0; private var uOpen = 0
    private var aQuad = 0; private var aPos = 0; private var aAttr = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Called for every new EGL context, so everything is (re)created here.
        ok = try {
            setup(); true
        } catch (e: Exception) {
            Log.e(TAG, "GL setup failed", e); false
        }
        lastFrame = 0L
    }

    private fun setup() {
        portraitProg = program(shader("portrait.vert"), shader("portrait.frag"))
        particleProg = program(shader("particle.vert"), shader("particle.frag"))

        texImage = texture(decode("portrait.jpg"), repeat = false)
        val maps = decode("maps.png")
        if (scene.particles.crackPoints.isEmpty()) scene.particles.crackPoints = crackPoints(maps)
        texMaps = texture(maps, repeat = false)
        texNoise = texture(decode("noise.png"), repeat = true)
        texLids = texture(decode("lids.png"), repeat = false)

        val ids = IntArray(1)
        glGenBuffers(1, ids, 0)
        quad = ids[0]
        val q = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        glBindBuffer(GL_ARRAY_BUFFER, quad)
        glBufferData(GL_ARRAY_BUFFER, q.size * 4,
            ByteBuffer.allocateDirect(q.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(q).position(0),
            GL_STATIC_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER, 0)

        glUseProgram(portraitProg)
        glUniform1i(glGetUniformLocation(portraitProg, "uImage"), 0)
        glUniform1i(glGetUniformLocation(portraitProg, "uMaps"), 1)
        glUniform1i(glGetUniformLocation(portraitProg, "uNoise"), 2)
        glUniform1i(glGetUniformLocation(portraitProg, "uLids"), 3)
        fun u(n: String) = glGetUniformLocation(portraitProg, n)
        uScale = u("uScale"); uOffset = u("uOffset"); uPar = u("uPar"); uAspect = u("uAspect")
        uFlowA = u("uFlowA"); uFlowB = u("uFlowB"); uPhase = u("uPhase"); uSmoke = u("uSmoke")
        uGlow = u("uGlow"); uEyes = u("uEyes"); uEyeR = u("uEyeR"); uGlint = u("uGlint")
        uLidR = u("uLidR"); uLidBox = u("uLidBox"); uOpen = u("uOpen")
        aQuad = glGetAttribLocation(portraitProg, "aPos")
        aPos = glGetAttribLocation(particleProg, "aPos")
        aAttr = glGetAttribLocation(particleProg, "aAttr")

        glDisable(GL_DEPTH_TEST)
        glDisable(GL_DITHER)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        // Also fires on fold/unfold and rotation: re-measure and re-crop.
        glViewport(0, 0, width, height)
        scene.resize(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else (now - lastFrame) / 1000f
        lastFrame = now
        scene.step(dt)

        if (!ok) {
            glClearColor(0.03f, 0.03f, 0.04f, 1f)
            glClear(GL_COLOR_BUFFER_BIT)
            return
        }
        val c = scene.crop

        // ---- portrait pass ----
        glDisable(GL_BLEND)
        glUseProgram(portraitProg)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, texImage)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, texMaps)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, texNoise)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, texLids)
        glUniform2f(uScale, c.scaleX, c.scaleY)
        glUniform2f(uOffset, c.offsetX, c.offsetY)
        glUniform2f(uPar, scene.parImageX, scene.parImageY)
        glUniform1f(uAspect, Scene.IMAGE_H.toFloat() / Scene.IMAGE_W)
        scene.flowA(flowA); scene.flowB(flowB)
        glUniform4fv(uFlowA, 1, flowA, 0)
        glUniform4fv(uFlowB, 1, flowB, 0)
        glUniform1f(uPhase, scene.phase)
        glUniform1f(uSmoke, scene.smoke)
        glUniform1f(uGlow, scene.glow)
        glUniform4fv(uEyes, 1, Scene.EYES, 0)
        glUniform2fv(uEyeR, 1, Scene.EYE_R, 0)
        glUniform1f(uGlint, scene.glint)
        glUniform4fv(uLidR, 1, Scene.LID_R, 0)
        glUniform2fv(uLidBox, 1, Scene.LID_BOX, 0)
        glUniform1f(uOpen, scene.open)
        glBindBuffer(GL_ARRAY_BUFFER, quad)
        glEnableVertexAttribArray(aQuad)
        glVertexAttribPointer(aQuad, 2, GL_FLOAT, false, 0, 0)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glDisableVertexAttribArray(aQuad)
        glBindBuffer(GL_ARRAY_BUFFER, 0)

        // ---- ash and embers ----
        val n = scene.particles.fill(points, c, scene.shiftX, scene.shiftY, scene.time.toFloat())
        if (n > 0) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)          // premultiplied ash + additive embers
            glUseProgram(particleProg)
            pointBuf.position(0)
            pointBuf.put(points, 0, n * Particles.STRIDE)
            val stride = Particles.STRIDE * 4
            pointBuf.position(0)
            glEnableVertexAttribArray(aPos)
            glVertexAttribPointer(aPos, 2, GL_FLOAT, false, stride, pointBuf)
            pointBuf.position(2)
            glEnableVertexAttribArray(aAttr)
            glVertexAttribPointer(aAttr, 3, GL_FLOAT, false, stride, pointBuf)
            glDrawArrays(GL_POINTS, 0, n)
            glDisableVertexAttribArray(aPos)
            glDisableVertexAttribArray(aAttr)
        }
    }

    // ---- helpers ----

    private fun decode(name: String): Bitmap = assets.open(name).use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        })
    } ?: error("can't decode $name")

    private fun texture(bmp: Bitmap, repeat: Boolean): Int {
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        glBindTexture(GL_TEXTURE_2D, ids[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val wrap = if (repeat) GL_REPEAT else GL_CLAMP_TO_EDGE   // NPOT textures must clamp in ES 2.0
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return ids[0]
    }

    /** Crack pixels (maps R channel), as image-uv pairs: where embers are born. */
    private fun crackPoints(maps: Bitmap): FloatArray {
        val w = maps.width
        val h = maps.height
        val px = IntArray(w * h)
        maps.getPixels(px, 0, w, 0, 0, w, h)
        val out = ArrayList<Float>()
        for (y in 0 until h step 2) for (x in 0 until w step 2) {
            if ((px[y * w + x] shr 16 and 0xFF) > 150) { out.add((x + 0.5f) / w); out.add((y + 0.5f) / h) }
        }
        return out.toFloatArray()
    }

    private fun shader(name: String) = assets.open("shaders/$name").bufferedReader().use { it.readText() }

    private fun compile(type: Int, src: String): Int {
        val s = glCreateShader(type)
        glShaderSource(s, src)
        glCompileShader(s)
        val st = IntArray(1)
        glGetShaderiv(s, GL_COMPILE_STATUS, st, 0)
        if (st[0] == 0) error("shader: " + glGetShaderInfoLog(s))
        return s
    }

    private fun program(vs: String, fs: String): Int {
        val p = glCreateProgram()
        glAttachShader(p, compile(GL_VERTEX_SHADER, vs))
        glAttachShader(p, compile(GL_FRAGMENT_SHADER, fs))
        glLinkProgram(p)
        val st = IntArray(1)
        glGetProgramiv(p, GL_LINK_STATUS, st, 0)
        if (st[0] == 0) error("link: " + glGetProgramInfoLog(p))
        return p
    }

    companion object {
        private const val TAG = "Ashen"
    }
}
