package io.github.iamth3doctor.drift

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the wallpaper on its own GL thread.
 *
 * ExoPlayer decodes into [SurfaceTexture] (hardware decode, zero-copy); each frame is composited
 * here: cover-crop (never stretched), parallax pan, tap ripples, and short dissolves that hide
 * every discontinuity (dive seek, loop-mode switch, still <-> video). The texture keeps the last
 * decoded frame, so pausing, seeking or re-creating the window surface never shows black.
 *
 * Frames are only drawn when something changed: a new video frame (24 fps), a scroll step, or
 * while a ripple / dissolve is animating. Nothing runs while the wallpaper is hidden.
 *
 * Public methods are called from the main thread.
 */
class GlRenderer(private val context: Context, private val listener: Listener) {

    fun interface Listener {
        /** Main thread: the surface ExoPlayer should render into. */
        fun onVideoSurfaceReady(surface: Surface)
    }

    private val thread = HandlerThread("drift-gl").apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    // --- EGL (GL thread only) ---
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE

    // --- GL objects ---
    private var program = 0
    private var oesTex = 0
    private var stillTex = 0
    private var snapTex = 0
    private var snapFbo = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private val texMatrix = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
    private lateinit var quad: FloatBuffer
    private val loc = HashMap<String, Int>()

    // --- State (GL thread only) ---
    private var width = 0
    private var height = 0
    private var videoW = 1168
    private var videoH = 1728
    private var visible = false
    private var wantStill = false
    private var haveVideoFrame = false
    private var frameWaiting = false
    private var scroll = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private val ripples = ArrayList<Ripple>()
    private var snapStart = 0L
    private var snapActive = false
    private var framePending = false
    private var released = false
    private lateinit var choreographer: Choreographer
    private val rippleData = FloatArray(MAX_RIPPLES * 4)

    private class Ripple(val x: Float, val y: Float, val start: Long)

    private val frameCallback = Choreographer.FrameCallback {
        framePending = false
        draw(System.nanoTime())
    }

    init {
        gl.post {
            choreographer = Choreographer.getInstance()
            initEgl()
            initGl()
        }
    }

    // ---------------------------------------------------------------- public API (main thread)

    fun surfaceCreated(surface: Surface) = blocking {
        destroyWindow()
        try {
            window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        } catch (e: Exception) {
            Log.w(TAG, "eglCreateWindowSurface failed", e)
            window = EGL14.EGL_NO_SURFACE
        }
        makeCurrent()
    }

    fun surfaceChanged(w: Int, h: Int) = gl.post {
        width = w
        height = h
        requestFrame()
    }

    /** Draws synchronously, so the system never shows an empty surface (unlock, fold, picker). */
    fun redrawNow() = blocking {
        if (frameWaiting) latchFrame()
        draw(System.nanoTime())
    }

    fun surfaceDestroyed() = blocking {
        destroyWindow()
        makeCurrent()
    }

    fun setVisible(v: Boolean) = gl.post {
        visible = v
        if (v) requestFrame()
    }

    /** Battery Saver: show the still first frame instead of video. */
    fun setStill(still: Boolean) = gl.post {
        if (still == wantStill) return@post
        if (haveVideoFrame) snapshot() // dissolve between still and video
        wantStill = still
        requestFrame()
    }

    /** Home-screen page scroll, -1 (first page) .. 1 (last page). */
    fun setScroll(pan: Float) = gl.post {
        if (pan == scroll) return@post
        scroll = pan
        requestFrame()
    }

    /** Phone tilt, roughly -1..1 per axis. Picked up by the next video frame. */
    fun setTilt(x: Float, y: Float) = gl.post {
        tiltX = x
        tiltY = y
        if (wantStill || !haveVideoFrame) requestFrame()
    }

    /** A ripple ring at screen position (0..1, y down). */
    fun addRipple(x: Float, y: Float) = gl.post {
        if (ripples.size >= MAX_RIPPLES) ripples.removeAt(0)
        ripples.add(Ripple(x, y, System.nanoTime()))
        requestFrame()
    }

    /** Freeze the current picture and dissolve from it into whatever comes next (call before a seek / clip switch). */
    fun beginDissolve() = gl.post {
        snapshot()
        requestFrame()
    }

    fun release() = gl.post {
        released = true
        choreographer.removeFrameCallback(frameCallback)
        destroyWindow()
        val textures = intArrayOf(oesTex, stillTex, snapTex).filter { it != 0 }.toIntArray()
        if (textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size, textures, 0)
        if (snapFbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(snapFbo), 0)
        if (program != 0) GLES20.glDeleteProgram(program)
        surfaceTexture?.release()
        videoSurface?.release()
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
            EGL14.eglDestroyContext(display, eglContext)
            EGL14.eglReleaseThread()
        }
        thread.quitSafely()
    }

    // ---------------------------------------------------------------- GL thread

    private fun blocking(block: () -> Unit) {
        if (Looper.myLooper() == thread.looper) {
            block(); return
        }
        val done = CountDownLatch(1)
        if (!gl.post { try { if (!released) block() } finally { done.countDown() } }) return
        // Bounded, so a wedged GPU driver can never ANR the wallpaper's main thread.
        done.await(2, TimeUnit.SECONDS)
    }

    private fun initEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(display, version, 0, version, 1)
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0)
        config = configs[0]
        eglContext = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        // A 1x1 offscreen surface keeps the context current (and the video texture alive)
        // while there is no window, e.g. between lock and unlock.
        pbuffer = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        makeCurrent()
    }

    private fun makeCurrent() {
        val s = if (window != EGL14.EGL_NO_SURFACE) window else pbuffer
        EGL14.eglMakeCurrent(display, s, s, eglContext)
    }

    private fun destroyWindow() {
        if (window != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(display, pbuffer, pbuffer, eglContext)
            EGL14.eglDestroySurface(display, window)
            window = EGL14.EGL_NO_SURFACE
        }
    }

    private fun initGl() {
        program = buildProgram(VERTEX, FRAGMENT)
        for (name in listOf(
            "aPos", "uVideo", "uStill", "uSnap", "uTexMatrix", "uCrop", "uUseStill",
            "uSnapMix", "uAspect", "uRippleCount", "uRipples",
        )) {
            loc[name] = if (name.startsWith("a")) GLES20.glGetAttribLocation(program, name)
            else GLES20.glGetUniformLocation(program, name)
        }
        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { it.position(0) }

        // Video texture.
        oesTex = genTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        val st = SurfaceTexture(oesTex)
        st.setOnFrameAvailableListener({ onFrameAvailable() }, gl)
        surfaceTexture = st
        val surface = Surface(st)
        videoSurface = surface
        main.post { listener.onVideoSurfaceReady(surface) }

        // Still first frame: shown in Battery Saver and until the first video frame arrives.
        stillTex = genTexture(GLES20.GL_TEXTURE_2D)
        try {
            context.assets.open("still.jpg").use { input ->
                val bmp = BitmapFactory.decodeStream(input)
                if (bmp != null) {
                    videoW = bmp.width
                    videoH = bmp.height
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                    bmp.recycle()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "still frame failed to load", e)
        }

        // Half-resolution snapshot target for dissolves.
        snapTex = genTexture(GLES20.GL_TEXTURE_2D)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, videoW / 2, videoH / 2, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        val fbo = IntArray(1)
        GLES20.glGenFramebuffers(1, fbo, 0)
        snapFbo = fbo[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, snapFbo)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, snapTex, 0,
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun genTexture(target: Int): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(target, t[0])
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun onFrameAvailable() {
        if (released) return
        frameWaiting = true
        // Nothing to draw into: latch now anyway so the decoder never stalls on a full queue.
        if (window == EGL14.EGL_NO_SURFACE || !visible) latchFrame() else requestFrame()
    }

    private fun latchFrame() {
        val st = surfaceTexture ?: return
        frameWaiting = false
        if (!haveVideoFrame && !wantStill) snapshot() // dissolve from the still into the first frame
        try {
            st.updateTexImage()
            st.getTransformMatrix(texMatrix)
            haveVideoFrame = true
        } catch (e: Exception) {
            Log.w(TAG, "updateTexImage failed", e)
        }
    }

    private fun requestFrame() {
        if (framePending || released || !visible) return
        framePending = true
        choreographer.postFrameCallback(frameCallback)
    }

    private fun showStill() = wantStill || !haveVideoFrame

    /** Copies the current (un-rippled) picture into the snapshot texture and starts a dissolve from it. */
    private fun snapshot() {
        if (program == 0 || snapFbo == 0) return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, snapFbo)
        GLES20.glViewport(0, 0, videoW / 2, videoH / 2)
        render(CropWindow(1f, 1f, 0f, 0f), aspect = 1f, snapMix = 0f, rippleCount = 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        snapStart = System.nanoTime()
        snapActive = true
    }

    private fun draw(now: Long) {
        if (released || window == EGL14.EGL_NO_SURFACE || width <= 0 || height <= 0) return
        if (frameWaiting) latchFrame()

        val crop = Crop.cover(
            width, height, videoW, videoH,
            shiftX = scroll * SCROLL_SHIFT + tiltX * TILT_SHIFT,
            shiftY = tiltY * TILT_SHIFT,
        )

        var snapMix = 0f
        if (snapActive) {
            val t = (now - snapStart) / 1e9f / DISSOLVE_S
            if (t >= 1f) snapActive = false else snapMix = 1f - t * t * (3f - 2f * t)
        }

        ripples.removeAll { (now - it.start) / 1e9f > RIPPLE_LIFE_S }
        var n = 0
        for (r in ripples) {
            val age = (now - r.start) / 1e9f
            val life = 1f - age / RIPPLE_LIFE_S
            val fadeIn = min(1f, age / 0.06f)
            rippleData[n * 4] = r.x
            rippleData[n * 4 + 1] = r.y
            rippleData[n * 4 + 2] = 0.012f + age * RIPPLE_SPEED
            rippleData[n * 4 + 3] = life * life * fadeIn
            n++
        }

        GLES20.glViewport(0, 0, width, height)
        render(crop, aspect = width.toFloat() / height, snapMix = snapMix, rippleCount = n)
        if (!EGL14.eglSwapBuffers(display, window)) {
            Log.w(TAG, "eglSwapBuffers failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
        }

        if (snapActive || ripples.isNotEmpty()) requestFrame()
    }

    private fun render(crop: CropWindow, aspect: Float, snapMix: Float, rippleCount: Int) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTex)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (snapMix > 0f) snapTex else stillTex)
        GLES20.glUniform1i(loc.getValue("uVideo"), 0)
        GLES20.glUniform1i(loc.getValue("uStill"), 1)
        GLES20.glUniform1i(loc.getValue("uSnap"), 2)
        GLES20.glUniformMatrix4fv(loc.getValue("uTexMatrix"), 1, false, texMatrix, 0)
        GLES20.glUniform4f(loc.getValue("uCrop"), crop.scaleX, crop.scaleY, crop.offX, crop.offY)
        GLES20.glUniform1f(loc.getValue("uUseStill"), if (showStill()) 1f else 0f)
        GLES20.glUniform1f(loc.getValue("uSnapMix"), snapMix)
        GLES20.glUniform1f(loc.getValue("uAspect"), max(aspect, 0.01f))
        GLES20.glUniform1i(loc.getValue("uRippleCount"), rippleCount)
        GLES20.glUniform4fv(loc.getValue("uRipples"), MAX_RIPPLES, rippleData, 0)

        val aPos = loc.getValue("aPos")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
    }

    private fun buildProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.e(TAG, "shader: " + GLES20.glGetShaderInfoLog(s))
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "program: " + GLES20.glGetProgramInfoLog(p))
        return p
    }

    companion object {
        private const val TAG = "DriftGl"
        const val MAX_RIPPLES = 6
        private const val RIPPLE_LIFE_S = 1.8f
        /** Ring growth in screen heights per second. */
        private const val RIPPLE_SPEED = 0.30f
        private const val DISSOLVE_S = 0.35f
        /** Max pan from home-screen scrolling, in video-width units. */
        private const val SCROLL_SHIFT = 0.035f
        /** Max pan from tilting the phone. */
        private const val TILT_SHIFT = 0.015f

        private const val VERTEX = """
attribute vec2 aPos;
varying vec2 vScreen;
void main() {
    vScreen = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

        // Screen and video coordinates are 0..1 with y pointing down. The snapshot texture is
        // rendered with the same vertex shader, so it is stored bottom-up: sample it at 1 - y.
        private const val FRAGMENT = """
#extension GL_OES_EGL_image_external : require
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vScreen;
uniform samplerExternalOES uVideo;
uniform sampler2D uStill;
uniform sampler2D uSnap;
uniform mat4 uTexMatrix;
uniform vec4 uCrop;
uniform float uUseStill;
uniform float uSnapMix;
uniform float uAspect;
uniform int uRippleCount;
uniform vec4 uRipples[6];

vec3 picture(vec2 v) {
    vec3 c;
    if (uUseStill > 0.5) {
        c = texture2D(uStill, v).rgb;
    } else {
        c = texture2D(uVideo, (uTexMatrix * vec4(v.x, 1.0 - v.y, 0.0, 1.0)).xy).rgb;
    }
    if (uSnapMix > 0.0) c = mix(c, texture2D(uSnap, vec2(v.x, 1.0 - v.y)).rgb, uSnapMix);
    return c;
}

void main() {
    vec2 s = vScreen;
    vec2 disp = vec2(0.0);
    float glint = 0.0;
    for (int i = 0; i < 6; i++) {
        if (i >= uRippleCount) break;
        vec4 r = uRipples[i];
        vec2 d = vec2((s.x - r.x) * uAspect, s.y - r.y);
        float dist = length(d);
        float x = (dist - r.z) / 0.03;
        float env = exp(-0.5 * x * x);
        float wave = sin(x * 2.2) * env * r.w;
        // Older, wider rings are gentler.
        float soften = 1.0 / (1.0 + r.z * 1.5);
        if (dist > 0.0001) disp += (d / dist) * wave * 0.022 * soften;
        // A bright crest on the leading edge, a faint shadow in the trough behind it.
        float crest = exp(-0.5 * (x - 0.6) * (x - 0.6) * 4.0) * r.w * soften;
        glint += crest - max(-wave, 0.0) * 0.25 * soften;
    }
    disp.x /= uAspect;
    vec2 v = uCrop.zw + (s + disp) * uCrop.xy;
    vec3 c = picture(v);
    c += glint * 0.42 * mix(vec3(1.0, 0.95, 0.98), c, 0.25);
    gl_FragColor = vec4(c, 1.0);
}
"""
    }
}
