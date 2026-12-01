package io.github.iamth3doctor.ashen

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import kotlin.math.abs

class AshenWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AshenEngine()

    inner class AshenEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener, SensorEventListener {

        private val ctx = this@AshenWallpaperService
        private val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        private val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        private val sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        private val gravity: Sensor? =
            sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        private val handler = Handler(Looper.getMainLooper())
        private val scene = Scene(resources.displayMetrics.density, seed = SystemClock.uptimeMillis().toInt())
        private var glView: WallpaperGLSurfaceView? = null
        private var visible = false
        private var saver = false
        private var frameMs = FRAME_MS
        private var nextFrameAt = 0L
        private var sensorOn = false
        private var baseX = Float.NaN
        private var baseY = 0f
        private var lastBurst = 0L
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
                // Fixed-rate schedule: ~30 fps, 15 in Battery Saver. Never a busy loop.
                val now = SystemClock.uptimeMillis()
                nextFrameAt = maxOf(nextFrameAt + frameMs, now + 4)
                handler.postAtTime(this, nextFrameAt)
            }
        }

        private val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = applyPowerMode()
        }

        private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean { burst(); return true }
        })

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            glView = WallpaperGLSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                setEGLConfigChooser(8, 8, 8, 0, 0, 0)
                // Keep the GL context across pauses so locking/unlocking never shows a black frame.
                preserveEGLContextOnPause = true
                setRenderer(AshenRenderer(ctx.assets, scene))
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            }
            applySettings()
            applyPowerMode()
            prefs.registerOnSharedPreferenceChangeListener(this)
            ContextCompat.registerReceiver(
                ctx, powerReceiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(tick)
            updateSensor()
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
                applyPowerMode()             // Battery Saver may have flipped while hidden
                nextFrameAt = SystemClock.uptimeMillis()
                tick.run()
            }
            // Hidden: nothing is scheduled and the tilt sensor is off; the GL thread just sleeps.
            updateSensor()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            // Fold/unfold or rotation: the renderer re-measures in its own onSurfaceChanged; draw now.
            glView?.requestRender()
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            // Launchers report 0..1 across their pages (0.5, or a 0 step, when there's one page).
            scene.scrollX = if (xStep <= 0f || xStep >= 1f) 0f else ((xOffset - 0.5f) * 2f).coerceIn(-1f, 1f)
        }

        override fun onTouchEvent(event: MotionEvent) {
            gestures.onTouchEvent(event)
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            // Launchers forward taps on empty home-screen space as commands; some swallow the raw
            // touch stream, so detect the double-tap here too (burst() debounces duplicates).
            if (action == WallpaperManager.COMMAND_TAP) {
                val now = SystemClock.uptimeMillis()
                val near = abs(x - lastTapX) < 120 && abs(y - lastTapY) < 120
                if (now - lastTapAt < 350 && near) {
                    burst()
                    lastTapAt = 0
                } else {
                    lastTapAt = now
                }
                lastTapX = x; lastTapY = y
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        private fun burst() {
            val now = SystemClock.uptimeMillis()
            if (now - lastBurst < 600) return
            lastBurst = now
            scene.requestBurst()
            glView?.requestRender()
        }

        // ---- tilt ----

        private fun updateSensor() {
            val want = visible && scene.parallax > 0f && gravity != null
            if (want == sensorOn) return
            sensorOn = want
            if (want) {
                baseX = Float.NaN
                // ~16 Hz is plenty for a slow, smoothed parallax; ~5 Hz in Battery Saver.
                val rate = if (saver) SensorManager.SENSOR_DELAY_NORMAL else SensorManager.SENSOR_DELAY_UI
                sensors.registerListener(this, gravity, rate, 200_000)
            } else {
                sensors.unregisterListener(this)
                scene.tiltX = 0f; scene.tiltY = 0f
            }
        }

        override fun onSensorChanged(e: SensorEvent) {
            val gx = e.values[0] / SensorManager.GRAVITY_EARTH
            val gy = e.values[1] / SensorManager.GRAVITY_EARTH
            // Tilt is measured against a baseline that slowly follows the phone, so however you hold
            // it becomes "neutral" after a few seconds and only changes in angle move the layers.
            if (baseX.isNaN()) { baseX = gx; baseY = gy }
            baseX += (gx - baseX) * 0.015f
            baseY += (gy - baseY) * 0.015f
            scene.tiltX = ((baseX - gx) * 3f).coerceIn(-1f, 1f)
            scene.tiltY = ((gy - baseY) * 3f).coerceIn(-1f, 1f)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        // ---- settings / power ----

        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            applySettings()
            glView?.requestRender()
        }

        private fun applySettings() {
            scene.motion = Prefs.motion(prefs)
            scene.glowEnabled = Prefs.glow(prefs)
            scene.eyesEnabled = Prefs.eyes(prefs)
            scene.eyeFrequency = Prefs.eyeFrequency(prefs)
            scene.parallax = Prefs.parallax(prefs)
            updateSensor()
        }

        private fun applyPowerMode() {
            val was = saver
            saver = power.isPowerSaveMode
            scene.slowFactor = if (saver) SAVER_SLOW else 1f
            frameMs = if (saver) SAVER_FRAME_MS else FRAME_MS
            if (was != saver && sensorOn) { sensorOn = false; sensors.unregisterListener(this); updateSensor() }
        }
    }

    companion object {
        private const val FRAME_MS = 33L          // ~30 fps
        private const val SAVER_FRAME_MS = 66L    // ~15 fps
        private const val SAVER_SLOW = 0.6f
    }
}
