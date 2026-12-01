package io.github.iamth3doctor.labyrinth

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager

class LabyrinthWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = MazeEngine()

    inner class MazeEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {

        private val prefs = PreferenceManager.getDefaultSharedPreferences(this@LabyrinthWallpaperService)
        private val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        private val handler = Handler(Looper.getMainLooper())
        private val renderer = MazeRenderer(resources.displayMetrics.density)
        private var glView: WallpaperGLSurfaceView? = null
        private var visible = false
        private var frameMs = FRAME_MS
        private var nextFrameAt = 0L
        private var lastReshuffle = 0L
        private var lastTapAt = 0L
        private var lastTapX = 0
        private var lastTapY = 0

        /** GLSurfaceView that draws into the wallpaper's surface instead of a window's. */
        inner class WallpaperGLSurfaceView(context: Context) : GLSurfaceView(context) {
            override fun getHolder(): SurfaceHolder = surfaceHolder
            fun release() = super.onDetachedFromWindow()
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!visible) return
                glView?.requestRender()
                // Fixed-rate schedule at ~30 fps (15 in Battery Saver); never busy-loops.
                val now = SystemClock.uptimeMillis()
                nextFrameAt = maxOf(nextFrameAt + frameMs, now + 4)
                handler.postAtTime(this, nextFrameAt)
            }
        }

        private val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = applyPowerMode()
        }

        private val gestures = GestureDetector(this@LabyrinthWallpaperService, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean { requestReshuffle(); return true }
        })

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            glView = WallpaperGLSurfaceView(this@LabyrinthWallpaperService).apply {
                setEGLContextClientVersion(2)
                setEGLConfigChooser(8, 8, 8, 0, 16, 0)
                // Keep the GL context across pauses so locking/unlocking never shows a black frame.
                preserveEGLContextOnPause = true
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            }
            applySettings()
            applyPowerMode()
            prefs.registerOnSharedPreferenceChangeListener(this)
            ContextCompat.registerReceiver(
                this@LabyrinthWallpaperService, powerReceiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(tick)
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            runCatching { unregisterReceiver(powerReceiver) }
            glView?.release()
            glView = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(tick)
            if (visible) {
                // Re-read in case Battery Saver flipped while we were hidden.
                applyPowerMode()
                nextFrameAt = SystemClock.uptimeMillis()
                tick.run()
            }
            // When hidden nothing is scheduled at all: the GL thread just sleeps.
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            // Fold/unfold or rotation: the GL view re-measures from its own callback; draw now.
            glView?.requestRender()
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            // Launchers report 0..1 across their pages (0.5 when there's a single page).
            renderer.parallax = ((xOffset - 0.5f) * 2f).coerceIn(-1f, 1f)
        }

        override fun onTouchEvent(event: MotionEvent) {
            gestures.onTouchEvent(event)
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            // Launchers forward taps on empty home-screen space as commands; some swallow the raw
            // touch stream, so detect the double-tap here too.
            if (action == WallpaperManager.COMMAND_TAP) {
                val now = SystemClock.uptimeMillis()
                val near = kotlin.math.abs(x - lastTapX) < 120 && kotlin.math.abs(y - lastTapY) < 120
                if (now - lastTapAt < 350 && near) {
                    requestReshuffle()
                    lastTapAt = 0
                } else {
                    lastTapAt = now
                }
                lastTapX = x; lastTapY = y
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        private fun requestReshuffle() {
            val now = SystemClock.uptimeMillis()
            if (now - lastReshuffle < 600) return
            lastReshuffle = now
            renderer.reshuffle.set(true)
            glView?.requestRender()
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            applySettings()
            glView?.requestRender()
        }

        private fun applySettings() {
            renderer.speed = Prefs.speed(prefs)
            renderer.theme = Prefs.theme(prefs)
            renderer.mazeDensity = Prefs.density(prefs)
        }

        private fun applyPowerMode() {
            val saver = power.isPowerSaveMode
            renderer.slowFactor = if (saver) 0.5 else 1.0
            frameMs = if (saver) SAVER_FRAME_MS else FRAME_MS
        }
    }

    companion object {
        private const val FRAME_MS = 33L
        private const val SAVER_FRAME_MS = 66L
    }
}
