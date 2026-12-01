package io.github.iamth3doctor.drift

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.preference.PreferenceManager

class DriftWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = DriftEngine()

    inner class DriftEngine : Engine(), GlRenderer.Listener,
        SharedPreferences.OnSharedPreferenceChangeListener, SensorEventListener {

        private val ctx: Context = this@DriftWallpaperService
        private val main = Handler(Looper.getMainLooper())
        private val prefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(ctx)
        private val power = ctx.getSystemService(PowerManager::class.java)
        private val sensors = ctx.getSystemService(SensorManager::class.java)
        private val accel: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        private lateinit var renderer: GlRenderer
        private var videoSurface: Surface? = null
        private var player: ExoPlayer? = null
        private var playerMode: LoopMode? = null
        private var resumeMode: LoopMode? = null
        private var resumeAtMs = 0L
        private var visible = false
        private var saver = false
        private var sensorOn = false
        private var surfaceW = 0
        private var surfaceH = 0
        private var lastDiveAt = 0L

        // Tilt: gravity low-passed, minus a slowly adapting rest pose, so holding the phone at
        // any angle settles back to centre and only the movement gives depth.
        private val gravity = FloatArray(3)
        private val rest = FloatArray(3)
        private var haveGravity = false

        /** A hidden wallpaper keeps its decoder only briefly (quick app switches), then frees it. */
        private val releaseIdle = Runnable { releasePlayer() }

        private val saverReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                saver = power?.isPowerSaveMode == true
                updatePlayback()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            // Taps arrive as WallpaperManager.COMMAND_TAP from the launcher, only for taps on empty
            // home-screen space. Raw touch events stay off, so the wallpaper never sees, consumes or
            // competes with launcher gestures such as double-tap to lock.
            setTouchEventsEnabled(false)
            renderer = GlRenderer(ctx.applicationContext, this)
            prefs.registerOnSharedPreferenceChangeListener(this)
            ContextCompat.registerReceiver(
                ctx, saverReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            saver = power?.isPowerSaveMode == true
            renderer.setStill(saver)
        }

        override fun onDestroy() {
            main.removeCallbacksAndMessages(null)
            releasePlayer()
            setSensor(false)
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            try {
                ctx.unregisterReceiver(saverReceiver)
            } catch (_: Exception) {
            }
            renderer.release()
            super.onDestroy()
        }

        override fun onVideoSurfaceReady(surface: Surface) {
            videoSurface = surface
            updatePlayback()
        }

        // ------------------------------------------------------------ surface

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            renderer.surfaceCreated(holder.surface)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            // Also fires on fold / unfold: the crop is recomputed from the new size every frame.
            surfaceW = width
            surfaceH = height
            renderer.surfaceChanged(width, height)
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            renderer.redrawNow()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            renderer.surfaceDestroyed()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            updatePlayback()
        }

        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float,
            xPixelOffset: Int, yPixelOffset: Int,
        ) {
            // Only launchers with more than one page report a step between 0 and 1.
            val pan = if (xOffsetStep > 0f && xOffsetStep < 1f) (xOffset - 0.5f) * 2f else 0f
            renderer.setScroll(pan.coerceIn(-1f, 1f))
        }

        // ------------------------------------------------------------ taps

        override fun onCommand(
            action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean,
        ): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) onTap(x, y)
            return null
        }

        /** One single tap: a ripple ring at the touch point, and (if enabled) the bear dives again. */
        private fun onTap(x: Int, y: Int) {
            if (Prefs.ripples(prefs) && surfaceW > 0 && surfaceH > 0) {
                renderer.addRipple(x.toFloat() / surfaceW, y.toFloat() / surfaceH)
            }
            if (Prefs.tapDive(prefs)) dive()
        }

        private fun dive() {
            val p = player ?: return
            val mode = playerMode ?: return
            if (saver || !visible) return
            // Launchers send a tap for each half of a double-tap; restarting twice in a row
            // would only stutter, so a second tap right after a dive just ripples.
            val now = SystemClock.uptimeMillis()
            if (now - lastDiveAt < DIVE_DEBOUNCE_MS) return
            lastDiveAt = now
            renderer.beginDissolve()
            p.seekTo(mode.diveMs)
            p.playWhenReady = true
        }

        // ------------------------------------------------------------ playback

        private fun updatePlayback() {
            renderer.setVisible(visible)
            renderer.setStill(saver)
            val shouldPlay = visible && !saver && videoSurface != null
            if (shouldPlay) {
                main.removeCallbacks(releaseIdle)
                ensurePlayer().playWhenReady = true
            } else if (player != null) {
                player?.playWhenReady = false
                main.removeCallbacks(releaseIdle)
                main.postDelayed(releaseIdle, if (saver) 0L else IDLE_RELEASE_MS)
            }
            setSensor(visible && !saver)
        }

        private fun ensurePlayer(): ExoPlayer {
            val mode = Prefs.loopMode(prefs)
            val existing = player
            if (existing != null && playerMode == mode) return existing

            val p = existing ?: ExoPlayer.Builder(ctx).setLooper(Looper.getMainLooper()).build().also {
                it.setVideoSurface(videoSurface)
                it.repeatMode = Player.REPEAT_MODE_ONE // gapless: the next pass is buffered ahead
                it.volume = 0f
                it.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                it.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "playback error, retrying", error)
                        releasePlayer()
                        main.postDelayed({ updatePlayback() }, 2000L)
                    }
                })
                player = it
            }
            if (existing != null) renderer.beginDissolve() // loop mode switched while running
            val start = if (resumeMode == mode) resumeAtMs else 0L
            p.setMediaItem(MediaItem.fromUri(mode.uri), start)
            p.setPlaybackParameters(PlaybackParameters(Prefs.speed(prefs)))
            p.prepare()
            playerMode = mode
            return p
        }

        private fun releasePlayer() {
            main.removeCallbacks(releaseIdle)
            val p = player ?: return
            resumeAtMs = p.currentPosition
            resumeMode = playerMode
            p.release()
            player = null
            playerMode = null
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
            when (key) {
                Prefs.SPEED -> player?.setPlaybackParameters(PlaybackParameters(Prefs.speed(p)))
                Prefs.LOOP_MODE -> if (player != null) {
                    resumeMode = null
                    ensurePlayer().playWhenReady = visible && !saver
                }
            }
        }

        // ------------------------------------------------------------ tilt

        private fun setSensor(on: Boolean) {
            if (on == sensorOn || accel == null || sensors == null) return
            sensorOn = on
            if (on) {
                haveGravity = false
                sensors.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
            } else {
                sensors.unregisterListener(this)
                renderer.setTilt(0f, 0f)
            }
        }

        override fun onSensorChanged(event: SensorEvent) {
            val v = event.values
            if (!haveGravity) {
                for (i in 0..2) {
                    gravity[i] = v[i]; rest[i] = v[i]
                }
                haveGravity = true
                return
            }
            for (i in 0..2) {
                gravity[i] += (v[i] - gravity[i]) * 0.2f
                rest[i] += (gravity[i] - rest[i]) * 0.01f
            }
            val tx = ((gravity[0] - rest[0]) / 3f).coerceIn(-1f, 1f)
            val ty = ((gravity[1] - rest[1]) / 3f).coerceIn(-1f, 1f)
            renderer.setTilt(tx, -ty)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        // ------------------------------------------------------------ system theming

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors(): WallpaperColors? {
            val bmp = BitmapFactory.decodeResource(ctx.resources, R.drawable.thumbnail) ?: return null
            return WallpaperColors.fromBitmap(bmp).also { bmp.recycle() }
        }
    }

    private companion object {
        const val TAG = "Drift"
        const val IDLE_RELEASE_MS = 15_000L
        const val DIVE_DEBOUNCE_MS = 600L
    }
}
