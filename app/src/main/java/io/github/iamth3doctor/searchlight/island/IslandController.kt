package io.github.iamth3doctor.searchlight.island

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.cards.MusicCard
import io.github.iamth3doctor.searchlight.island.IslandModel.Kind
import kotlin.math.hypot

/**
 * Home's island: what it shows ([IslandModel]), from the Music tile's own media session, the
 * notification listener's calls and timers ([IslandAlerts]) and the battery; its taps and
 * swipes; and dragging the playing Music tile into it ([MusicCard.DragHandler]).
 *
 * Docked, the tile leaves the strip and the island carries its artwork, title, a waveform and
 * play/pause, all through the tile's same MediaController (the session is never restarted or
 * rebound). Swipe the island down, or "Back to the strip", and the tile returns.
 *
 * Video: Android only lets an app put itself into picture-in-picture, so a video app that
 * supports it enters PiP on its own when you go home; the island then carries its controls.
 * The island never shows another app's video: tapping it opens that app.
 */
class IslandController(
    private val activity: Activity,
    private val root: FrameLayout,
    /** The Music tile, when it's turned on (in the strip or docked). */
    private val music: () -> MusicCard?,
    /** Whether a Music tile shows in the strip now. */
    private val musicInStrip: () -> Boolean,
    /** Docked or back: the strip is rebuilt without, or with, the Music tile. */
    private val onDockChanged: (docked: Boolean) -> Unit,
) : MusicCard.DragHandler {

    val view = IslandView(activity)
    private val main = Handler(Looper.getMainLooper())
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    /** The Music tile is in the island. */
    var docked = false
        private set
    private var started = false
    private var editing = false
    private var dismissed = false
    private var expanded = false
    private var lastKind: Kind? = null
    private var kind: Kind? = null
    private var charging: IslandModel.Charging? = null

    init {
        root.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, dp(IslandView.COMPACT_DP).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = dp(8f).toInt() }) // in the edit pill's lane, above the widgets
        view.onTap = ::tap
        view.onSwipeUp = {
            dismissed = true
            expanded = false
            render()
        }
        view.onSwipeDown = {
            when {
                kind == Kind.MEDIA && docked -> undock()
                view.mode == IslandView.Mode.MINIMAL -> { dismissed = false; render() }
                else -> { expanded = true; render() }
            }
        }
        view.onPlayPause {
            val c = music()?.mediaController ?: return@onPlayPause
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
        }
        view.prev.setOnClickListener { music()?.mediaController?.transportControls?.skipToPrevious() }
        view.next.setOnClickListener { music()?.mediaController?.transportControls?.skipToNext() }
        view.action.setOnClickListener { action() }
    }

    // ------------------------------------------------------------------ lifecycle

    fun start() {
        if (started) return
        started = true
        ContextCompat.registerReceiver(activity, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.let { readBattery(it) }
        IslandAlerts.addListener(alertsChanged)
        mediaChanged() // the session may have ended while home was away
    }

    fun stop() {
        if (!started) return
        started = false
        try { activity.unregisterReceiver(battery) } catch (e: Exception) { /* not registered */ }
        IslandAlerts.removeListener(alertsChanged)
        main.removeCallbacks(tick)
        expanded = false
    }

    /** Arranging widgets: the island steps aside (the edit pill uses its lane). */
    fun setEditing(on: Boolean) {
        editing = on
        render()
    }

    private val alertsChanged: () -> Unit = { render() }

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readBattery(intent)
            render()
        }
    }

    private fun readBattery(intent: Intent) {
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        charging = if (plugged && level >= 0) IslandModel.Charging(level * 100 / scale) else null
    }

    private val tick = Runnable { render() }

    // ------------------------------------------------------------------ what it shows

    /** Media changed (the tile's session, track or play state). */
    fun mediaChanged() {
        if (!started) return
        // The session ended while docked: the tile goes back to the strip.
        if (docked && music()?.mediaController == null) {
            undock()
            return
        }
        render()
    }

    fun render() {
        if (!started) return
        val now = System.currentTimeMillis()
        val controller = music()?.mediaController
        val inputs = IslandModel.Inputs(
            call = IslandAlerts.call?.call,
            timer = IslandAlerts.timer?.timer?.takeIf { it.endsAt > now },
            media = controller?.let {
                IslandModel.Media(it.playbackState?.state == PlaybackState.STATE_PLAYING, docked, musicInStrip())
            },
            charging = charging,
        )
        val k = if (editing) null else IslandModel.active(inputs)
        if (k != lastKind) {
            // Something new: it shows, compact (even if the last thing was swiped away).
            dismissed = false
            expanded = false
            lastKind = k
        }
        kind = k
        main.removeCallbacks(tick)
        when (k) {
            null -> Unit
            Kind.MEDIA -> showMedia()
            Kind.CALL -> {
                val pkg = inputs.call!!.pkg
                val words = activity.getString(R.string.island_incoming_call)
                view.show(appIcon(pkg), IslandView.Glyph.PHONE, words, words, label(pkg), media = false, playing = false,
                    actionText = activity.getString(R.string.island_open_app, label(pkg)), accent = GREEN)
            }
            Kind.TIMER -> {
                val t = inputs.timer!!
                val left = IslandModel.timeLeft(t.endsAt, now)
                view.show(null, IslandView.Glyph.TIMER, left, left, activity.getString(R.string.island_timer, label(t.pkg)),
                    media = false, playing = false, actionText = activity.getString(R.string.island_open_app, label(t.pkg)), accent = ORANGE)
                main.postDelayed(tick, 1000 - now % 1000 + 10)
            }
            Kind.CHARGING -> {
                val level = inputs.charging!!.level
                val title = activity.getString(if (level >= 100) R.string.island_charged else R.string.island_charging)
                view.show(null, IslandView.Glyph.BOLT, "$level%", title, "$level%", media = false, playing = false,
                    actionText = activity.getString(R.string.island_battery), accent = GREEN)
            }
        }
        view.setMode(when {
            k == null -> IslandView.Mode.HIDDEN
            dismissed -> IslandView.Mode.MINIMAL
            expanded -> IslandView.Mode.EXPANDED
            else -> IslandView.Mode.COMPACT
        })
    }

    private fun showMedia() {
        val c = music()?.mediaController ?: return
        val meta = c.metadata
        val track = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: label(c.packageName)
        val by = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val bmp: Bitmap? = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val picture: Drawable? = bmp?.let { BitmapDrawable(activity.resources, it) } ?: appIcon(c.packageName)
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        val actionText = if (docked) activity.getString(R.string.island_back_to_strip) else activity.getString(R.string.island_open_app, label(c.packageName))
        view.show(picture, IslandView.Glyph.MUSIC, track, track, by, media = true, playing = playing, actionText = actionText, accent = GREEN)
    }

    // ------------------------------------------------------------------ taps

    private fun tap() {
        when (view.mode) {
            IslandView.Mode.MINIMAL -> dismissed = false
            IslandView.Mode.COMPACT -> expanded = true
            IslandView.Mode.EXPANDED -> { open(); return }
            IslandView.Mode.HIDDEN -> return
        }
        render()
    }

    /** The expanded island's button. */
    private fun action() {
        if (kind == Kind.MEDIA && docked) undock() else open()
    }

    /** Opens the thing the island is carrying: the player (its own screen), the call, the clock, the Battery page. */
    private fun open() {
        expanded = false
        render()
        when (kind) {
            Kind.MEDIA -> music()?.openPlayer()
            Kind.CALL -> send(IslandAlerts.call?.open)
            Kind.TIMER -> send(IslandAlerts.timer?.open)
            Kind.CHARGING -> activity.startActivity(Intent(activity, io.github.iamth3doctor.searchlight.battery.BatteryActivity::class.java))
            null -> Unit
        }
    }

    private fun send(pi: PendingIntent?) {
        pi ?: return
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(activity, 0, null, null, null, null, opts.toBundle())
            } else {
                pi.send()
            }
        } catch (e: Exception) { /* cancelled meanwhile */ }
    }

    // ------------------------------------------------------------------ docking

    fun undock() {
        if (!docked) return
        docked = false
        expanded = false
        onDockChanged(false)
        render()
    }

    private fun dock() {
        docked = true
        dismissed = false
        expanded = false
        onDockChanged(true)
        render()
    }

    // ------------------------------------------------------------------ dragging the tile up

    private var ghost: ImageView? = null
    private var dragCard: View? = null
    private var grabX = 0f
    private var grabY = 0f
    private var startX = 0f
    private var startY = 0f
    private var armed = false

    override fun canStart(): Boolean = started && !editing && !docked && ghost == null

    override fun start(card: View, rawX: Float, rawY: Float) {
        val rootLoc = IntArray(2).also { root.getLocationOnScreen(it) }
        val cardLoc = IntArray(2).also { card.getLocationOnScreen(it) }
        val bmp = Bitmap.createBitmap(card.width.coerceAtLeast(1), card.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        card.draw(Canvas(bmp))
        val g = ImageView(activity).apply {
            setImageBitmap(bmp)
            elevation = dp(16f)
            pivotX = rawX - cardLoc[0]
            pivotY = rawY - cardLoc[1]
            tag = "home_island_drag"
        }
        root.addView(g, FrameLayout.LayoutParams(card.width, card.height, Gravity.TOP or Gravity.START))
        startX = (cardLoc[0] - rootLoc[0]).toFloat()
        startY = (cardLoc[1] - rootLoc[1]).toFloat()
        g.translationX = startX
        g.translationY = startY
        grabX = rawX - cardLoc[0]
        grabY = rawY - cardLoc[1]
        ghost = g
        dragCard = card
        card.alpha = 0.3f
        armed = false
        view.dropTarget(true, 0f, false)
    }

    override fun move(rawX: Float, rawY: Float) {
        val g = ghost ?: return
        val rootLoc = IntArray(2).also { root.getLocationOnScreen(it) }
        g.translationX = rawX - grabX - rootLoc[0]
        g.translationY = rawY - grabY - rootLoc[1]
        val (cx, cy) = islandCentre()
        val d = hypot(rawX - cx, rawY - cy)
        val pull = IslandModel.pull(d, dp(ARMED_DP), dp(REACH_DP))
        armed = d < dp(ARMED_DP) || rawY < cy + dp(48f)
        // The tile shrinks toward the island as it nears.
        val s = 1f - 0.45f * pull
        g.scaleX = s
        g.scaleY = s
        view.dropTarget(true, pull, armed)
    }

    override fun end(rawX: Float, rawY: Float, cancelled: Boolean) {
        val g = ghost ?: return
        val card = dragCard
        val land = armed && !cancelled
        if (land) {
            // Into the pill: the tile shrinks to the island's middle and fades into it.
            val rootLoc = IntArray(2).also { root.getLocationOnScreen(it) }
            val (cx, cy) = islandCentre()
            val s = (view.height.coerceAtLeast(1).toFloat() / g.height.coerceAtLeast(1)).coerceAtMost(0.3f)
            g.pivotX = g.width / 2f
            g.pivotY = g.height / 2f
            g.animate()
                .translationX(cx - rootLoc[0] - g.width / 2f)
                .translationY(cy - rootLoc[1] - g.height / 2f)
                .scaleX(s).scaleY(s).alpha(0f)
                .setDuration(240)
                .withEndAction {
                    root.removeView(g)
                    card?.alpha = 1f
                    view.dropTarget(false)
                    dock()
                }
                .start()
        } else {
            // Back where it came from.
            g.animate().translationX(startX).translationY(startY).scaleX(1f).scaleY(1f).setDuration(200)
                .withEndAction {
                    root.removeView(g)
                    card?.alpha = 1f
                }
                .start()
            view.dropTarget(false)
        }
        ghost = null
        dragCard = null
    }

    /** The island's middle, on screen. */
    private fun islandCentre(): Pair<Float, Float> {
        val loc = IntArray(2).also { view.getLocationOnScreen(it) }
        return (loc[0] + view.width / 2f) to (loc[1] + view.height / 2f)
    }

    // ------------------------------------------------------------------ helpers

    private fun label(pkg: String): String = try {
        activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun appIcon(pkg: String): Drawable? = try { activity.packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null }

    private companion object {
        const val GREEN = 0xFF34C759.toInt()
        const val ORANGE = 0xFFFF9F0A.toInt()
        const val ARMED_DP = 96f
        const val REACH_DP = 360f
    }
}
