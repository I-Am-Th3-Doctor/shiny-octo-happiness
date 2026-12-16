package io.github.iamth3doctor.searchlight.cards

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.media.MediaListenerService
import io.github.iamth3doctor.searchlight.media.MusicApps
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.Permissions
import io.github.iamth3doctor.searchlight.ui.color

/**
 * One line: artwork, "track · artist" and controls from a media session.
 *
 * Bound to the default music player chosen in Settings (artwork, controls and tapping all
 * target that app, even before it has a session); with no default, it follows whichever app
 * is playing. [onStartedPlaying] fires when audio starts, so home can bring this card forward.
 */
class MusicCard(activity: Activity) : HomeCard(CardType.MUSIC, activity) {

    var onStartedPlaying: (() -> Unit)? = null

    /** The session, track or play state changed (the island follows the same session). */
    var onMediaChanged: (() -> Unit)? = null

    /**
     * Hold the tile and drag it up while something plays, or tap its "minimize to the island"
     * button: the island takes it ([DragHandler]). The session isn't touched: the island uses
     * this tile's own [mediaController], so playback carries on as it was.
     */
    interface DragHandler {
        fun canStart(): Boolean
        fun start(card: View, rawX: Float, rawY: Float)
        fun move(rawX: Float, rawY: Float)
        fun end(rawX: Float, rawY: Float, cancelled: Boolean)
        /** The button: straight into the island, the same animation as a drop. */
        fun dockNow(card: View)
    }
    var dragHandler: DragHandler? = null
        set(value) { field = value; render() }
    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var holdCard: View? = null

    /** The finger stayed down on the tile: lift it and hand the rest of the touch to the island. */
    private val hold = Runnable {
        val card = holdCard ?: return@Runnable
        val h = dragHandler ?: return@Runnable
        if (controller == null || !h.canStart()) return@Runnable
        dragging = true
        card.parent?.requestDisallowInterceptTouchEvent(true) // the strip mustn't take it as a page swipe
        card.cancelLongPress()
        card.isPressed = false
        card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        h.start(card, lastRawX, lastRawY)
    }

    /** The session this tile follows (the same object the island drives: never a second one). */
    val mediaController: MediaController? get() = controller

    /**
     * The session's track and state as its callbacks last delivered them. Read these, never
     * `controller.metadata` / `controller.playbackState`: each of those is a blocking call into
     * the player's process, and the metadata one copies the whole artwork across every time.
     */
    var metadata: MediaMetadata? = null
        private set
    var playbackState: PlaybackState? = null
        private set
    private var shownArt: Bitmap? = null

    private val main = Handler(Looper.getMainLooper())
    private val sessions = activity.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(activity, MediaListenerService::class.java)
    private val prefs = activity.searchlight.prefs
    private var controller: MediaController? = null
    private var wasPlaying = false

    /** The chosen default player, if one is set and still installed. */
    private fun defaultPackage(): String? =
        prefs.defaultMusicPackage?.takeIf { MusicApps.isInstalled(activity, it) }

    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var prev: ImageButton
    private lateinit var playPause: ImageButton
    private lateinit var next: ImageButton
    private lateinit var toIsland: ImageButton

    override val layout = R.layout.card_music

    private companion object {
        /** How long a finger rests on the tile before it lifts for the drag. */
        const val HOLD_MS = 350L
    }
    override val minRowWidth = R.dimen.size_tile_min_music
    override val rowFlexible = true

    /** Side by side with other tiles (unfolded): play/pause only, so the title has room. */
    private var compact = false

    override fun onRowChanged(inRow: Boolean) {
        compact = inRow
        render()
    }

    val isPlaying: Boolean get() = playbackState?.state == PlaybackState.STATE_PLAYING

    fun hasAccess() = NotificationManagerCompat.getEnabledListenerPackages(activity).contains(activity.packageName)

    @android.annotation.SuppressLint("ClickableViewAccessibility") // taps and long-press still go through
    override fun bind(root: View) {
        art = root.findViewById(R.id.musicArt)
        title = root.findViewById(R.id.musicTitle)
        prev = root.findViewById(R.id.musicPrev)
        playPause = root.findViewById(R.id.musicPlayPause)
        next = root.findViewById(R.id.musicNext)
        art.clipToOutline = true
        prev.setOnClickListener { controller?.transportControls?.skipToPrevious() }
        next.setOnClickListener { controller?.transportControls?.skipToNext() }
        playPause.setOnClickListener {
            val c = controller
            when {
                c != null -> if (isPlaying) c.transportControls.pause() else c.transportControls.play()
                defaultPackage() != null -> startDefaultPlayer(defaultPackage()!!)
            }
        }
        val card = root.findViewById<View>(R.id.card)
        card.setOnClickListener { openPlayer() }
        toIsland = root.findViewById(R.id.musicToIsland)
        toIsland.setOnClickListener { dragHandler?.takeIf { controller != null && it.canStart() }?.dockNow(card) }
        // Hold (our own timer, not the view's long-click, which the strip's scrolling can
        // swallow) while something plays: the tile lifts, and the same finger drags it up to
        // the island. A quick tap is still a tap (opens the player).
        val slop = android.view.ViewConfiguration.get(activity).scaledTouchSlop
        card.isLongClickable = false
        card.setOnTouchListener { v, e ->
            lastRawX = e.rawX
            lastRawY = e.rawY
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    downRawX = e.rawX
                    downRawY = e.rawY
                    holdCard = v
                    main.removeCallbacks(hold)
                    if (controller != null && dragHandler?.canStart() == true) main.postDelayed(hold, HOLD_MS)
                    false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        true // the island has the finger now (routed from the activity)
                    } else {
                        if (kotlin.math.abs(e.rawX - downRawX) > slop || kotlin.math.abs(e.rawY - downRawY) > slop) main.removeCallbacks(hold)
                        false
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    if (dragging) {
                        // The island ends the drag itself: it gets the finger from the activity.
                        dragging = false
                        v.isPressed = false // the lift took the touch: no ripple left behind
                        true
                    } else {
                        false
                    }
                }
                else -> dragging
            }
        }
    }

    override fun onStart() {
        // Re-read the default each time home becomes visible: it may have changed in Settings.
        controller?.unregisterCallback(callback)
        controller = null
        metadata = null
        playbackState = null
        if (hasAccess()) {
            try {
                sessions.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, main)
                pick(sessions.getActiveSessions(listenerComponent))
            } catch (e: SecurityException) {
                pick(emptyList())
            }
        }
        super.onStart()
    }

    override fun onStop() {
        try {
            sessions.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) { /* never registered */ }
        controller?.unregisterCallback(callback)
        controller = null
        metadata = null
        playbackState = null
        onMediaChanged?.invoke()
        super.onStop()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val old = playbackState
            playbackState = state
            // Players (YouTube especially) report the position over and over: only a change
            // that shows (play/pause, the buttons on offer) redraws anything. The island's
            // seek bar works the position out itself, once a second.
            if (old?.state != state?.state || old?.actions != state?.actions ||
                old?.customActions?.map { it.action } != state?.customActions?.map { it.action }) stateChanged()
        }
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            this@MusicCard.metadata = metadata
            render()
            onMediaChanged?.invoke()
        }
        override fun onSessionDestroyed() {
            controller?.unregisterCallback(this)
            controller = null
            metadata = null
            playbackState = null
            render()
            onMediaChanged?.invoke()
        }
    }

    /**
     * With a default player: only its session. Without: prefer the session that's actually
     * playing, otherwise the most recent one.
     */
    private fun pick(list: List<MediaController>) {
        val def = defaultPackage()
        val candidates = if (def != null) list.filter { it.packageName == def } else list
        // Asking each session for its state is a call into its app: only when the list changes.
        val best = candidates.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: candidates.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            // Once, here; after this the callbacks keep them current.
            metadata = best?.metadata
            playbackState = best?.playbackState
            best?.registerCallback(callback, main)
        }
        stateChanged()
    }

    private fun stateChanged() {
        val playing = isPlaying
        if (playing && !wasPlaying) onStartedPlaying?.invoke()
        wasPlaying = playing
        render()
        onMediaChanged?.invoke()
    }

    override fun draw() {
        val c = controller
        val meta = metadata
        val def = defaultPackage()
        if ((c == null || meta == null) && def != null) {
            // Default player chosen but not playing (or no media access yet): still show it,
            // and let play start it.
            shownArt = null
            art.scaleType = ImageView.ScaleType.FIT_CENTER
            art.setImageDrawable(runCatching { activity.packageManager.getApplicationIcon(def) }.getOrNull())
            title.text = line(MusicApps.label(activity, def), activity.getString(if (hasAccess()) R.string.music_default_idle else R.string.music_needs_access))
            prev.visibility = View.GONE
            next.visibility = View.GONE
            toIsland.visibility = View.GONE
            playPause.visibility = View.VISIBLE
            playPause.setImageResource(R.drawable.ic_play)
            return
        }
        if (c == null || meta == null) {
            shownArt = null
            art.setImageResource(R.drawable.ic_music)
            art.scaleType = ImageView.ScaleType.CENTER
            title.text = line(activity.getString(R.string.music_nothing), activity.getString(if (hasAccess()) R.string.music_nothing_hint else R.string.music_needs_access))
            setControlsVisible(false)
            return
        }
        val track = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val by = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        title.text = line(track, by)
        val bmp: Bitmap? = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bmp != null) {
            // The same picture again (most redraws): leave the view alone.
            if (bmp !== shownArt) {
                art.scaleType = ImageView.ScaleType.CENTER_CROP
                art.setImageBitmap(bmp)
                shownArt = bmp
            }
        } else {
            shownArt = null
            art.scaleType = ImageView.ScaleType.FIT_CENTER
            art.setImageDrawable(runCatching { activity.packageManager.getApplicationIcon(c.packageName) }.getOrNull())
        }
        setControlsVisible(true)
        playPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun setControlsVisible(visible: Boolean) {
        // Gone, not invisible: in the one-row tile the text gets the room back.
        val v = if (visible) View.VISIBLE else View.GONE
        prev.visibility = if (compact) View.GONE else v
        playPause.visibility = v
        next.visibility = if (compact) View.GONE else v
        // "Minimize to the island": whenever there's a session the island can take.
        toIsland.visibility = if (visible && dragHandler?.canStart() == true) View.VISIBLE else View.GONE
    }

    /** "main · sub" with the second part dimmed, so one line carries both. */
    private fun line(main: String, sub: String): CharSequence {
        if (sub.isEmpty()) return main
        val s = SpannableString("$main · $sub")
        s.setSpan(ForegroundColorSpan(activity.color(R.color.on_surface_dim)), main.length, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    /** Wake the default player with a PLAY key; if it hasn't started a session shortly after, open it. */
    private fun startDefaultPlayer(pkg: String) {
        MusicApps.sendMediaKey(activity, pkg, KeyEvent.KEYCODE_MEDIA_PLAY)
        main.postDelayed({
            if (started && controller == null) launchApp(pkg)
        }, 2500)
    }

    private fun launchApp(pkg: String) {
        activity.packageManager.getLaunchIntentForPackage(pkg)?.let {
            activity.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Opens the playing app (its own session activity), or the default player. */
    fun openPlayer() {
        val c = controller
        if (c == null) {
            val def = defaultPackage()
            when {
                def != null -> launchApp(def)
                !hasAccess() -> Permissions.openNotificationListenerSettings(activity)
            }
            return
        }
        val pi = c.sessionActivity
        try {
            if (pi != null) {
                if (Build.VERSION.SDK_INT >= 34) {
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    pi.send(activity, 0, null, null, null, null, opts.toBundle())
                } else {
                    pi.send()
                }
                return
            }
        } catch (e: Exception) { /* fall through to launching the app */ }
        launchApp(c.packageName)
    }
}
