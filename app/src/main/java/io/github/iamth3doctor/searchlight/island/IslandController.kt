package io.github.iamth3doctor.searchlight.island

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.cards.MusicCard
import io.github.iamth3doctor.searchlight.island.IslandModel.Item
import io.github.iamth3doctor.searchlight.island.IslandModel.Kind
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.BoxBlur
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.Temperature
import kotlin.math.hypot

/**
 * Home's island: the live activities ([IslandModel] orders them), from the Music tile's own
 * media session, the notification listener ([IslandFeed]: calls, alarms, timers, navigation,
 * live updates, notifications), the battery, Bluetooth audio devices, screen recording and the
 * weather; its taps, long-press, swipes, carousel and side bubble; where it sits (under the
 * camera); and dragging the playing Music tile into it ([MusicCard.DragHandler]).
 *
 * It only reacts: it shows what's going on and nothing else (no button grid; quick toggles
 * stay in Android's Quick Settings).
 *
 * Docked, the tile leaves the strip and the island carries its artwork, title, a waveform and
 * controls, all through the tile's same MediaController (the session is never restarted or
 * rebound). Swipe the island down, or "Back to the strip", and the tile returns.
 *
 * Video: Android only lets an app put itself into picture-in-picture, so a video app that
 * supports it enters PiP on its own when you go home; the island then carries its controls.
 * The island never shows another app's video: tapping it opens that app.
 *
 * This is home's island only: it shows while Searchlight's home screen is open.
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
    private val bubble = IslandBubble(activity)
    private val prefs get() = activity.searchlight.prefs
    private val main = Handler(Looper.getMainLooper())
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    /** The Music tile is in the island. */
    var docked = false
        private set
    private var started = false
    private var editing = false
    private var statusBarVisible = true

    // What's showing.
    private var entries: List<Entry> = emptyList()
    private var front: Entry? = null
    private var pinned: String? = null
    private var lastKeys: Set<String> = emptySet()
    private val hidden = HashSet<String>()
    private var expanded = false
    private var collapsed = false
    /** The app drawer, search or the keyboard is up: the island keeps out of the way. */
    private var busy = false
    /** ...but its small pill was tapped open anyway (until it's put away again). */
    private var busyOpen = false

    /**
     * How much room the island needs at the top while busy (px below the status bar), for the
     * drawer and the results to keep clear of; 0 when it's hidden.
     */
    var onReserve: ((Int) -> Unit)? = null
    private var reserved = -1

    private fun reserve(px: Int) {
        if (px == reserved) return
        reserved = px
        onReserve?.invoke(px)
    }

    /** The drawer, search or the keyboard came up ([on]) or went away. */
    fun setBusy(on: Boolean) {
        if (busy == on) return
        busy = on
        busyOpen = false
        if (on) {
            expanded = false
            statusOpen = false
        }
        render()
    }

    /** Turning the carousel with the card open: the next one opens too. */
    private var carry = false
    /** Nothing going on and the idle pill was tapped: the status card. */
    private var statusOpen = false

    // Sources kept here.
    private var plugged = false
    private var level = -1
    private var btName: String? = null
    private var btLevel = -1
    private var btUntil = 0L
    private var recording = false

    /** One live activity, with what it came from. */
    private class Entry(val item: Item, val pkg: String?, val live: IslandFeed.Live? = null) {
        val key get() = item.key
        val kind get() = item.kind
    }

    init {
        root.clipToPadding = false // the pill grows as a drop target: let it reach into the status bar
        root.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, dp(IslandView.COMPACT_DP).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = dp(TOP_DP).toInt() })
        val b = dp(IslandView.BUBBLE_DP).toInt()
        root.addView(bubble, FrameLayout.LayoutParams(b, b, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(TOP_DP).toInt() })
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeBubble() }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }

        view.onTap = ::tap
        // Long-press: a small menu: open what's showing in full, or turn the island off.
        view.onLongPress = ::longPress
        view.onSwipeUp = {
            when {
                busy && busyOpen -> busyOpen = false // back to the small pill, out of the way
                statusOpen -> statusOpen = false
                expanded -> expanded = false
                front != null -> collapsed = true
            }
            render()
        }
        view.onSwipeDown = {
            when {
                front?.kind == Kind.MEDIA && docked -> undock()
                collapsed -> { collapsed = false; render() }
                !expanded && front != null -> { expanded = true; render() }
            }
        }
        view.onSwipeSide = ::side
        view.onDismiss = { why -> front?.let { dismiss(it, why) } }
        view.onPlayPause = ::playPause
        // A failure while drawing: deal with it after this frame, not inside it. Twice in a row
        // and the island stays out of the way until its next change of state.
        view.onDrawFailed = { e ->
            main.post {
                if (SystemClock.uptimeMillis() - lastFailure < RETRY_MS) {
                    io.github.iamth3doctor.searchlight.diag.UiLog.error("Island draw failed again: hidden", e)
                    view.visibility = View.GONE
                    bubble.visibility = View.GONE
                } else {
                    failed("draw", e)
                }
            }
        }
        bubble.setOnClickListener {
            val next = bubbleEntry ?: return@setOnClickListener
            pinned = next.key
            expanded = false
            collapsed = false
            render()
        }
    }

    // ------------------------------------------------------------------ lifecycle

    fun start() {
        if (started) return
        started = true
        place()
        IslandFeed.setEnabled(prefs.islandOn) // may have been switched in the Widget Center meanwhile
        if (prefs.islandOn) {
            startSources()
            mediaChanged() // the session may have ended while home was away
        } else {
            if (docked) undock() // the tile goes back to the strip
            render() // hidden
        }
        music()?.render() // its "minimize to the island" button follows canStart()
    }

    fun stop() {
        if (!started) return
        stopSources()
        started = false
        main.removeCallbacks(mediaRender)
        main.removeCallbacks(retry)
        expanded = false
    }

    /** Everything the island watches (battery, headphones, recording, the feed, the weather): only while it's on. */
    private var sourcesOn = false

    private fun startSources() {
        if (sourcesOn) return
        sourcesOn = true
        ContextCompat.registerReceiver(activity, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.let { readBattery(it, first = true) }
        IslandFeed.addListener(changed)
        activity.searchlight.weather.addListener(changed)
        startBluetooth()
        startRecording()
        // Access on but the listener not connected (dropped, or just updated): ask for it again.
        if (!IslandFeed.connected && androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(activity).contains(activity.packageName)) {
            io.github.iamth3doctor.searchlight.media.MediaListenerService.rebind(activity)
        }
    }

    private fun stopSources() {
        if (!sourcesOn) return
        sourcesOn = false
        try { activity.unregisterReceiver(battery) } catch (e: Exception) { /* not registered */ }
        IslandFeed.removeListener(changed)
        activity.searchlight.weather.removeListener(changed)
        stopBluetooth()
        stopRecording()
        main.removeCallbacks(tick)
        main.removeCallbacks(headsUpEnd)
    }

    /**
     * The Dynamic Island on or off, now (the long-press menu; the Widget Center's switch does the
     * same through [start]). Off: gone, watching nothing, touching nothing. On: back at once with
     * what's going on now (the shade is read again, the media session is already known).
     */
    fun setEnabled(on: Boolean) {
        prefs.islandOn = on
        IslandFeed.setEnabled(on)
        if (!started) return
        if (on) {
            startSources()
            render()
        } else {
            if (docked) undock()
            stopSources()
            render()
        }
        music()?.render()
    }

    private fun longPress() {
        val menu = android.widget.PopupMenu(activity, view, Gravity.CENTER_HORIZONTAL)
        if (front != null && view.mode != IslandView.Mode.EXPANDED) menu.menu.add(0, 1, 0, R.string.island_menu_open)
        menu.menu.add(0, 2, 1, R.string.island_menu_off)
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> expandNow()
                2 -> {
                    setEnabled(false)
                    Toast.makeText(activity, R.string.island_turned_off, Toast.LENGTH_LONG).show()
                }
            }
            true
        }
        menu.show()
    }

    /** Arranging widgets: the island steps aside (the edit pill uses its lane). */
    fun setEditing(on: Boolean) {
        editing = on
        render()
        music()?.render()
    }

    /** The window's insets: full screen (no status bar) hides the island; the cutout places it. */
    fun onInsets(insets: WindowInsetsCompat) {
        statusBarVisible = insets.isVisible(WindowInsetsCompat.Type.statusBars())
        place()
        render()
    }

    private val changed: () -> Unit = { render() }
    private val tick = Runnable { render() }
    private val headsUpEnd = Runnable { IslandFeed.headsUpDone() }

    // ------------------------------------------------------------------ battery, Bluetooth, recording

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readBattery(intent, first = false)
            render()
        }
    }

    private fun readBattery(intent: Intent, first: Boolean) {
        val was = plugged
        plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val l = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        level = if (l >= 0) l * 100 / scale else -1
        if (plugged && !was && !first) main.postDelayed({ view.sweep() }, 350) // the charger just went in
        if (!plugged) hidden.remove(KEY_CHARGING)
    }

    private val audio get() = activity.getSystemService(AudioManager::class.java)
    private val knownDevices = HashSet<String>()

    private val audioDevices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            for (d in added) {
                if (!d.isSink || d.type !in BLUETOOTH_TYPES) continue
                val name = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: continue
                if (!knownDevices.add(name)) continue
                btName = name
                btLevel = bluetoothLevel(name)
                btUntil = System.currentTimeMillis() + BLUETOOTH_SHOW_MS
                hidden.remove(KEY_BLUETOOTH)
                main.postDelayed({ render() }, BLUETOOTH_SHOW_MS + 100)
                render()
            }
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            for (d in removed) d.productName?.toString()?.let { knownDevices.remove(it) }
        }
    }

    /** A headset's battery, reported by Android while Bluetooth access is allowed (optional). */
    private val btBattery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val l = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
            if (l < 0) return
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<android.bluetooth.BluetoothDevice>(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)
            val name = try { device?.name } catch (e: SecurityException) { null }
            if (name != null && name == btName) {
                btLevel = l
                btUntil = maxOf(btUntil, System.currentTimeMillis() + BLUETOOTH_SHOW_MS / 2)
                main.postDelayed({ render() }, BLUETOOTH_SHOW_MS / 2 + 100)
                render()
            }
        }
    }
    private var btBatteryRegistered = false

    private fun bluetoothAllowed() = Build.VERSION.SDK_INT < 31 ||
        activity.checkSelfPermission(BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun startBluetooth() {
        val am = audio ?: return
        // Devices already connected aren't news: only ones that connect while home is open.
        knownDevices.clear()
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).forEach { d -> d.productName?.toString()?.let { knownDevices += it } }
        am.registerAudioDeviceCallback(audioDevices, main)
        if (bluetoothAllowed()) {
            ContextCompat.registerReceiver(activity, btBattery, IntentFilter(ACTION_BATTERY_LEVEL_CHANGED), ContextCompat.RECEIVER_EXPORTED)
            btBatteryRegistered = true
        }
    }

    private fun stopBluetooth() {
        audio?.unregisterAudioDeviceCallback(audioDevices)
        if (btBatteryRegistered) try { activity.unregisterReceiver(btBattery) } catch (e: Exception) { /* fine */ }
        btBatteryRegistered = false
    }

    /** The connected headset's battery, when Android will say (Bluetooth access allowed): else -1. */
    @Suppress("MissingPermission")
    private fun bluetoothLevel(name: String): Int {
        if (!bluetoothAllowed()) return -1
        return try {
            val adapter = activity.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return -1
            val device = adapter.bondedDevices.firstOrNull { it.name == name } ?: return -1
            (device.javaClass.getMethod("getBatteryLevel").invoke(device) as? Int)?.takeIf { it in 0..100 } ?: -1
        } catch (e: Exception) { -1 }
    }

    private var recordingCallback: Any? = null

    /** Android 15+: tells an app when its own windows are being recorded, i.e. home is on a recording. */
    private fun startRecording() {
        if (Build.VERSION.SDK_INT < 35) return
        try {
            val cb = java.util.function.Consumer<Int> { state ->
                recording = state == android.view.WindowManager.SCREEN_RECORDING_STATE_VISIBLE
                render()
            }
            val state = activity.windowManager.addScreenRecordingCallback(activity.mainExecutor, cb)
            recording = state == android.view.WindowManager.SCREEN_RECORDING_STATE_VISIBLE
            recordingCallback = cb
        } catch (e: Exception) { recordingCallback = null }
    }

    private fun stopRecording() {
        if (Build.VERSION.SDK_INT < 35) return
        @Suppress("UNCHECKED_CAST")
        val cb = recordingCallback as? java.util.function.Consumer<Int> ?: return
        try { activity.windowManager.removeScreenRecordingCallback(cb) } catch (e: Exception) { /* fine */ }
        recordingCallback = null
        recording = false
    }

    // ------------------------------------------------------------------ where it sits

    /** Under the camera when it's near the middle, else centred. Fixed: it isn't movable. */
    private fun place() {
        if (root.width == 0) return
        val loc = IntArray(2).also { root.getLocationInWindow(it) }
        val naturalCentre = loc[0] + root.paddingLeft + (root.width - root.paddingLeft - root.paddingRight) / 2f
        val cutout = root.rootWindowInsets?.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty }
        val target = IslandModel.centreX(root.rootView.width, cutout?.left, cutout?.right)
        view.setBaseX(target - naturalCentre)
        val top = dp(TOP_DP).toInt()
        for (v in listOf(view, bubble)) {
            val lp = v.layoutParams as FrameLayout.LayoutParams
            if (lp.topMargin != top) { lp.topMargin = top; v.layoutParams = lp }
        }
        placeBubble()
    }

    private fun placeBubble() {
        val gap = dp(6f)
        bubble.translationX = view.translationX + view.width / 2f + gap + bubble.width / 2f
        // Level with the pill's middle.
        bubble.translationY = (view.height - bubble.height) / 2f
    }

    // ------------------------------------------------------------------ what it shows

    /**
     * Media changed (the tile's session, track or play state). Bursts of these (a player
     * reporting several changes at once) make one redraw, on the next turn of the main loop.
     */
    fun mediaChanged() {
        if (!started || !prefs.islandOn) return
        main.removeCallbacks(mediaRender)
        main.post(mediaRender)
    }

    private val mediaRender = Runnable {
        if (started) {
            // The session ended while docked: the tile goes back to the strip.
            if (docked && music()?.mediaController == null) undock() else render()
        }
    }

    private fun collect(now: Long): List<Entry> {
        val out = ArrayList<Entry>()
        for (l in IslandFeed.live) {
            if (l.kind == Kind.TIMER && l.endsAt != 0L && l.endsAt <= now) continue
            out += Entry(Item(l.kind, l.key), l.pkg, l)
        }
        if (recording) out += Entry(Item(Kind.RECORDING, KEY_RECORDING), null)
        val c = music()?.mediaController
        if (c != null && IslandModel.mediaShows(isPlaying(c), docked, musicInStrip())) {
            out += Entry(Item(Kind.MEDIA, "media:" + c.packageName), c.packageName)
        }
        if (plugged && level >= 0) out += Entry(Item(Kind.CHARGING, KEY_CHARGING), null)
        if (btName != null && now < btUntil) out += Entry(Item(Kind.BLUETOOTH, KEY_BLUETOOTH), null)
        if (prefs.islandNotifications) {
            val muted = prefs.islandMutedApps
            // Each one its own stop on the carousel, newest first.
            IslandFeed.notes.filter { it.pkg !in muted }.take(MAX_NOTES)
                .forEach { out += Entry(Item(Kind.NOTIFICATION, it.key), it.pkg, it) }
        }
        if (out.isEmpty() && prefs.islandIdle == IslandModel.Idle.WEATHER && activity.searchlight.weather.state.data != null) {
            out += Entry(Item(Kind.WEATHER, KEY_WEATHER), null)
        }
        return out
    }

    private var bubbleEntry: Entry? = null
    private var headsUpTimed: String? = null
    private var shownKey: String? = null
    private var shownStamp: String? = null
    private var mediaCard: IslandCards.Media? = null

    /**
     * Redraws the island. It can't take home down with it: anything that goes wrong in here is
     * recorded ([UiLog]) and the island drops to the plain small pill, leaving the search bar,
     * tiles and widgets alone.
     */
    fun render() {
        try {
            statusShown = false
            renderNow()
            if (!statusShown) view.setSurface(null) // the usual capsule and card
            summary = "island ${view.mode.name.lowercase()}, showing ${front?.kind?.name?.lowercase() ?: "nothing"}" +
                (if (music()?.isPlaying == true) ", media playing" else "") + (if (docked) ", tile in the island" else "")
        } catch (e: Throwable) {
            failed("render", e)
        }
    }

    private var lastFailure = 0L

    /** What the island is doing, one line, for the UI watchdog's records (read off the main thread). */
    @Volatile var summary = ""
        private set

    private fun failed(where: String, e: Throwable) {
        io.github.iamth3doctor.searchlight.diag.UiLog.error("Island $where failed", e)
        lastFailure = SystemClock.uptimeMillis()
        try {
            main.removeCallbacks(tick)
            view.setSurface(null)
            shownKey = null
            mediaCard = null
            bubble.visibility = View.GONE
            view.setCarousel(0, 0, null, null)
            view.setStubDot(false)
            view.setMode(IslandView.Mode.MINIMAL, animate = false)
        } catch (again: Throwable) {
            // Not even the pill: out of the way entirely.
            try { view.visibility = View.GONE } catch (ignored: Throwable) { }
        }
        // Try again in a while (a passing state, like a session going away mid-read).
        main.removeCallbacks(retry)
        main.postDelayed(retry, RETRY_MS)
    }

    private val retry = Runnable { render() }

    private fun renderNow() {
        if (!started) return
        if (!prefs.islandOn) {
            // Off: as if there were no island. Nothing shown, nothing ticking, no room kept.
            main.removeCallbacks(tick)
            main.removeCallbacks(headsUpEnd)
            expanded = false
            statusOpen = false
            busyOpen = false
            shownKey = null
            mediaCard = null
            bubble.visibility = View.GONE
            view.setMode(IslandView.Mode.HIDDEN, animate = false)
            reserve(0)
            return
        }
        val now = System.currentTimeMillis()
        val all = collect(now)
        val byKey = all.associateBy { it.key }
        val keys = byKey.keys
        val arrived = keys - lastKeys
        lastKeys = keys
        hidden.retainAll(keys)
        // The open card's carousel holds still (new ones join at the end of their kind); closed, by priority.
        val open = expanded
        val before = entries.map { it.item }
        val ordered = IslandModel.order(all.filter { it.key !in hidden }.map { it.item })
        entries = (if (open) IslandModel.stable(ordered, before.map { it.key }) else ordered).mapNotNull { byKey[it.key] }
        if (arrived.any { it !in hidden }) collapsed = false
        IslandFeed.queued = entries.count { it.kind == Kind.NOTIFICATION }

        // The notification being read went (dismissed, or cleared by an action or its app): the
        // card stays open on the next one, wrapping round; it only closes with none left.
        var advanced = false
        val was = front
        if (open && was != null && was.kind == Kind.NOTIFICATION && entries.none { it.key == was.key }) {
            val next = IslandModel.nextAfterRemoval(before, entries.map { it.item }, was.key)
            if (next != null) {
                pinned = next
                carry = true
                advanced = true
            }
        }
        // While a card is open, a notification arriving joins the carousel without taking the front
        // (a call or the like still does, as before).
        val stealing = if (open) arrived.filterTo(HashSet()) { byKey[it]?.kind != Kind.NOTIFICATION } else arrived
        val i = IslandModel.front(entries.map { it.item }, pinned, stealing)
        val f = entries.getOrNull(i)
        if (f?.key != front?.key && !carry) expanded = false
        carry = false
        front = f
        pinned = f?.key
        if (f != null) statusOpen = false

        main.removeCallbacks(tick)
        val off = editing || !prefs.islandOn || IslandModel.autoHidden(
            statusBarVisible,
            activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            activity.resources.configuration.smallestScreenWidthDp,
        )
        view.dismissable = f != null
        view.downDismissesNow = f?.kind == Kind.NOTIFICATION
        if (off) reserve(0)
        if (!off && busy && !busyOpen) {
            // Drawer, search or keyboard: they come first. The small pill (a dot when something's
            // going on), or nothing at all when set to, unless music plays or a call is on.
            bubble.visibility = View.GONE
            shownKey = null
            mediaCard = null
            view.setCarousel(0, 0, null, null)
            val c = music()?.mediaController
            val needs = entries.any { it.kind == Kind.CALL || (it.kind == Kind.MEDIA && c != null && isPlaying(c)) }
            if (IslandModel.hiddenWhileBusy(prefs.islandWhileBusy, needs) || (f == null && prefs.islandIdle == IslandModel.Idle.HIDDEN)) {
                view.setMode(IslandView.Mode.HIDDEN)
                reserve(0)
            } else {
                if (f != null) colorsFor(f).let { view.setColors(it.bg, it.fg, it.accent, it.gradient) }
                else view.setColors(IslandView.BLACK, IslandView.WHITE, IslandView.GREEN)
                view.setStubDot(f != null)
                view.setMode(IslandView.Mode.MINIMAL)
                reserve(dp(TOP_DP + IslandView.MINIMAL_H_DP + RESERVE_GAP_DP).toInt())
            }
            return
        }
        if (!off && !busy) reserve(0)
        if (off) {
            view.setMode(IslandView.Mode.HIDDEN)
            bubble.visibility = View.GONE
            return
        }
        if (f == null) {
            if (statusOpen && prefs.islandIdle != IslandModel.Idle.HIDDEN) status(now) else idle()
            return
        }
        val colors = colorsFor(f)
        view.setColors(colors.bg, colors.fg, colors.accent, colors.gradient)
        view.showCompact(compactFor(f, now))
        // The carousel: where this one is, and who's either side of it.
        val n = entries.size
        view.setCarousel(i, n,
            if (n > 1) peekOf(entries[IslandModel.turn(i, n, -1)], now) else null,
            if (n > 1) peekOf(entries[IslandModel.turn(i, n, 1)], now) else null)
        view.setStubDot(true)
        val mode = when {
            collapsed -> IslandView.Mode.MINIMAL
            expanded -> IslandView.Mode.EXPANDED
            else -> IslandView.Mode.COMPACT
        }
        if (mode == IslandView.Mode.EXPANDED && f.kind == Kind.WEATHER) {
            // The weather pill opened is the same status card: the same Material surface.
            val m3 = statusColors()
            view.setColors(m3.surfaceContainerHigh, m3.onSurface, m3.primary)
            view.setSurface(IslandView.Surface(m3.outlineVariant, cornerDp = 28f, maxWidthFraction = 0.85f))
            statusShown = true
        }
        if (mode == IslandView.Mode.EXPANDED) expandedFor(f, colors, now) else { shownKey = null; mediaCard = null }
        view.setMode(mode)
        if (advanced && mode == IslandView.Mode.EXPANDED) view.slideInNext() // the next one comes in, the card stays put

        // A second thing going on: the side bubble (not while expanded or collapsed).
        val next = if (entries.size > 1 && mode == IslandView.Mode.COMPACT) entries[IslandModel.turn(i, entries.size, 1)] else null
        bubbleEntry = next
        if (next != null) {
            val nc = colorsFor(next)
            val c = compactFor(next, now)
            bubble.show(c.picture, c.glyph, c.emoji, nc.bg, nc.accent, c.text)
            bubble.visibility = View.VISIBLE
            placeBubble()
        } else {
            bubble.visibility = View.GONE
        }

        // Live numbers tick: timers, stopwatches, a call's length, the track's position.
        val ticking = entries.any { it.kind == Kind.TIMER || (it.kind == Kind.CALL && (it.live?.since ?: 0L) > 0L) } ||
            (mode == IslandView.Mode.EXPANDED && (f.kind == Kind.MEDIA || f.kind == Kind.WEATHER)) || (btName != null && now < btUntil)
        // At most once a second, on the second (the media card's seek bar included).
        if (ticking) main.postDelayed(tick, 1000L - now % 1000 + 10)

        // A new notification shows big for a moment, then shrinks to its app icon.
        val heads = IslandFeed.headsUp
        if (heads != headsUpTimed) {
            headsUpTimed = heads
            main.removeCallbacks(headsUpEnd)
            if (heads != null) main.postDelayed(headsUpEnd, HEADS_UP_MS)
        }
    }

    /** Nothing going on: hidden, or the small idle pill (tinted with the weather). */
    private fun idle() {
        statusOpen = false
        view.setCarousel(0, 0, null, null)
        bubble.visibility = View.GONE
        shownKey = null
        mediaCard = null
        expanded = false
        when (prefs.islandIdle) {
            IslandModel.Idle.HIDDEN -> view.setMode(IslandView.Mode.HIDDEN)
            else -> {
                val look = weatherLook()
                if (look != null) view.setColors(IslandView.BLACK, IslandView.WHITE, look.accent, look.top to look.bottom)
                else view.setColors(IslandView.BLACK, IslandView.WHITE, IslandView.GREEN)
                view.setStubDot(false)
                view.setMode(IslandView.Mode.MINIMAL)
            }
        }
    }

    // ------------------------------------------------------------------ colours

    private class Colors(val bg: Int, val fg: Int, val accent: Int, val gradient: Pair<Int, Int>? = null)

    private fun colorsFor(e: Entry): Colors {
        if (e.kind == Kind.WEATHER) {
            val look = weatherLook() ?: IslandModel.WeatherLook.CLOUD
            val ink = if (look == IslandModel.WeatherLook.SNOW) 0xFF111111.toInt() else IslandView.WHITE
            return Colors(look.top, ink, look.accent, look.top to look.bottom)
        }
        val dynamic = prefs.islandDynamicColor
        var accent = when (e.kind) {
            Kind.CALL, Kind.CHARGING -> GREEN
            Kind.ALARM, Kind.TIMER -> ORANGE
            Kind.RECORDING -> RED
            Kind.NAVIGATION, Kind.BLUETOOTH -> BLUE
            Kind.MEDIA -> (if (dynamic) artColor() else null) ?: GREEN
            Kind.LIVE, Kind.NOTIFICATION -> e.live?.color?.takeIf { dynamic && it != 0 }?.let { IslandModel.lift(it) } ?: IslandView.WHITE
            Kind.WEATHER -> IslandView.WHITE
        }
        if (e.kind == Kind.CHARGING && level in 0..15) accent = ORANGE
        val app = e.pkg?.let { appColors()[it] }
        return if (app != null) Colors(app.background, app.text, if (IslandModel.luminance(app.background) > 0.45) app.text else accent)
        else Colors(IslandView.BLACK, IslandView.WHITE, accent)
    }

    private var appColorsSource: Set<String>? = null
    private var appColorsMap: Map<String, IslandModel.AppColors> = emptyMap()
    private fun appColors(): Map<String, IslandModel.AppColors> {
        val s = prefs.islandAppColors
        if (s != appColorsSource) { appColorsSource = s; appColorsMap = IslandModel.parseAppColors(s) }
        return appColorsMap
    }

    private fun weatherLook(): IslandModel.WeatherLook? {
        val d = activity.searchlight.weather.state.data ?: return null
        val falling = SceneModel.isWet(d.weatherCode) || SceneModel.isSnow(d.weatherCode)
        return IslandModel.weatherLook(d.weatherCode, d.isDay, falling)
    }

    // ------------------------------------------------------------------ compact

    private fun compactFor(e: Entry, now: Long): IslandView.Compact {
        val l = e.live
        return when (e.kind) {
            Kind.CALL -> {
                val talking = l != null && l.since > 0
                IslandView.Compact(
                    picture = l?.largeIcon?.loadDrawable(activity),
                    glyph = IslandView.Glyph.PHONE,
                    text = l?.title?.takeIf { it.isNotBlank() } ?: str(R.string.island_incoming_call),
                    trailing = if (talking) IslandModel.elapsed(l!!.since, now) else null,
                )
            }
            Kind.ALARM -> IslandView.Compact(glyph = IslandView.Glyph.ALARM, text = l?.title?.takeIf { it.isNotBlank() } ?: str(R.string.island_alarm))
            Kind.TIMER -> IslandView.Compact(
                glyph = IslandView.Glyph.TIMER,
                text = if (l != null && l.endsAt > 0) IslandModel.timeLeft(l.endsAt, now) else IslandModel.elapsed(l?.since ?: now, now),
            )
            Kind.RECORDING -> IslandView.Compact(glyph = IslandView.Glyph.RECORD, text = str(R.string.island_recording))
            Kind.MEDIA -> {
                val c = music()?.mediaController
                IslandView.Compact(
                    picture = artDrawable(card = false) ?: c?.packageName?.let { appIcon(it) },
                    glyph = IslandView.Glyph.MUSIC,
                    text = c?.let { trackTitle(it) } ?: "",
                    media = true,
                    playing = c != null && isPlaying(c),
                )
            }
            Kind.NAVIGATION -> IslandView.Compact(
                picture = l?.largeIcon?.loadDrawable(activity),
                glyph = IslandView.Glyph.NAV,
                text = l?.title ?: label(e.pkg),
                trailing = l?.sub ?: l?.text,
            )
            Kind.LIVE -> IslandView.Compact(
                picture = e.pkg?.let { appIcon(it) },
                glyph = IslandView.Glyph.LIVE,
                text = l?.title ?: label(e.pkg),
                trailing = l?.sub,
            )
            Kind.CHARGING -> IslandView.Compact(glyph = IslandView.Glyph.BOLT, text = "$level%")
            Kind.BLUETOOTH -> IslandView.Compact(
                glyph = IslandView.Glyph.BLUETOOTH,
                text = btName ?: "",
                trailing = if (btLevel >= 0) "$btLevel%" else str(R.string.island_bluetooth_connected),
            )
            Kind.NOTIFICATION -> {
                val heads = IslandFeed.headsUp == e.key
                IslandView.Compact(
                    picture = e.pkg?.let { appIcon(it) },
                    glyph = IslandView.Glyph.BELL,
                    // Heads-up: who and what; after, just the app's icon and a dot.
                    text = if (heads) listOfNotNull(l?.title, l?.text).joinToString(": ") else "",
                    dot = !heads,
                )
            }
            Kind.WEATHER -> {
                val d = activity.searchlight.weather.state.data
                IslandView.Compact(
                    emoji = d?.emoji,
                    text = d?.let { temp(it.temperatureC) } ?: "",
                    trailing = d?.condition,
                )
            }
        }
    }

    // ------------------------------------------------------------------ expanded

    private fun expandedFor(e: Entry, colors: Colors, now: Long) {
        val stamp = stampOf(e)
        if (e.key == shownKey && stamp == shownStamp) {
            // Same card: update it in place (a reply being typed, a seek bar held, keep their state).
            mediaCard?.let { updateMedia(it) }
            val l = e.live
            if (e.kind == Kind.TIMER && l != null) {
                view.findViewWithTag<android.widget.TextView>(TAG_CLOCK)?.text =
                    if (l.endsAt > 0) IslandModel.timeLeft(l.endsAt, now) else IslandModel.elapsed(l.since, now)
            }
            return
        }
        val freshCard = e.key != shownKey // just opened (not a minute's refresh)
        shownKey = e.key
        shownStamp = stamp
        mediaCard = null
        val cards = IslandCards(activity, colors.fg, colors.accent)
        view.noSwipe.clear()
        var backdrop: Bitmap? = null
        val l = e.live
        val content: View = when (e.kind) {
            Kind.MEDIA -> {
                val c = music()?.mediaController
                backdrop = artBlur()
                val custom = c?.let { customActions(it) }.orEmpty()
                val footer = if (docked) IslandCards.Button(str(R.string.island_back_to_strip)) { undock() }
                else IslandCards.Button(activity.getString(R.string.island_open_app, label(c?.packageName))) { open(e) }
                val m = cards.media(
                    art = artDrawable(card = true) ?: c?.packageName?.let { appIcon(it) },
                    title = c?.let { trackTitle(it) } ?: "",
                    artist = c?.let { artist(it) } ?: "",
                    playing = c != null && isPlaying(c),
                    custom = custom,
                    onPrev = { music()?.mediaController?.transportControls?.skipToPrevious() },
                    onPlay = ::playPause,
                    onNext = { music()?.mediaController?.transportControls?.skipToNext() },
                    onSeek = { music()?.mediaController?.transportControls?.seekTo(it) },
                    footer = footer,
                )
                mediaCard = m
                view.noSwipe += m.seek
                updateMedia(m)
                m.view
            }
            Kind.CALL -> {
                val col = cards.column()
                val talking = l != null && l.since > 0
                cards.run {
                    col.add(header(l?.largeIcon?.loadDrawable(activity), IslandView.Glyph.PHONE, null,
                        l?.title?.takeIf { it.isNotBlank() } ?: str(R.string.island_incoming_call),
                        if (talking) activity.getString(R.string.island_on_call, IslandModel.elapsed(l!!.since, now)) else label(e.pkg)))
                    val row = android.widget.LinearLayout(activity).apply { gravity = Gravity.CENTER }
                    val answer = l?.action(IslandFeed.Role.ANSWER)
                    val decline = l?.action(IslandFeed.Role.DECLINE) ?: l?.action(IslandFeed.Role.HANG_UP)
                    if (decline != null) row.addView(round(R.drawable.ic_call, if (talking) R.string.island_hang_up else R.string.island_decline,
                        IslandCards.RED, IslandCards.WHITE, 60f, rotate = 135f) { send(decline.intent) }.apply {
                        (layoutParams as android.widget.LinearLayout.LayoutParams).marginEnd = (48 * activity.resources.displayMetrics.density).toInt()
                    })
                    if (answer != null && !talking) row.addView(round(R.drawable.ic_call, R.string.island_answer, IslandCards.GREEN, IslandCards.WHITE, 60f) { send(answer.intent) })
                    if (row.childCount > 0) col.add(row, 14f)
                    col.add(buttons(listOf(IslandCards.Button(activity.getString(R.string.island_open_app, label(e.pkg))) { open(e) })), 12f)
                }
                col
            }
            Kind.ALARM -> feedCard(cards, e, IslandView.Glyph.ALARM, l?.title ?: str(R.string.island_alarm), l?.text, now,
                listOfNotNull(
                    l?.action(IslandFeed.Role.SNOOZE)?.let { a -> IslandCards.Button(a.title) { send(a.intent); collapseAfterAction() } },
                    l?.action(IslandFeed.Role.DISMISS)?.let { a -> IslandCards.Button(a.title, IslandCards.Tone.ACCENT) { send(a.intent); collapseAfterAction() } },
                ))
            Kind.TIMER -> {
                val col = cards.column()
                val time = if (l != null && l.endsAt > 0) IslandModel.timeLeft(l.endsAt, now) else IslandModel.elapsed(l?.since ?: now, now)
                cards.run {
                    col.add(header(null, IslandView.Glyph.TIMER, null, l?.title?.takeIf { it.isNotBlank() } ?: label(e.pkg), label(e.pkg)))
                    col.add(text(time, 44f, bold = true).apply { gravity = Gravity.CENTER; tag = TAG_CLOCK }, 6f)
                    col.add(buttons(actionButtons(l) + IslandCards.Button(str(R.string.island_open)) { open(e) }), 10f)
                }
                col
            }
            Kind.RECORDING -> feedCard(cards, e, IslandView.Glyph.RECORD, str(R.string.island_recording), str(R.string.island_recording_detail), now, emptyList(), withOpen = false)
            Kind.NAVIGATION -> feedCard(cards, e, IslandView.Glyph.NAV, l?.title ?: label(e.pkg), l?.text, now, actionButtons(l), third = l?.sub, picture = l?.largeIcon?.loadDrawable(activity))
            Kind.LIVE -> feedCard(cards, e, IslandView.Glyph.LIVE, l?.title ?: label(e.pkg), l?.text, now, actionButtons(l), third = l?.sub, picture = e.pkg?.let { appIcon(it) })
            Kind.CHARGING -> {
                val col = cards.column()
                val left = activity.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1L
                cards.run {
                    col.add(header(null, IslandView.Glyph.BOLT, null, "$level%",
                        if (left > 0) activity.getString(R.string.island_full_in, duration(left)) else str(if (level >= 100) R.string.island_charged else R.string.island_charging)))
                    col.add(batteryBar(level, true), 12f)
                    col.add(buttons(listOf(IslandCards.Button(str(R.string.island_battery)) { open(e) })), 14f)
                }
                col
            }
            Kind.BLUETOOTH -> {
                val col = cards.column()
                cards.run {
                    col.add(header(null, IslandView.Glyph.BLUETOOTH, null, btName ?: "",
                        if (btLevel >= 0) activity.getString(R.string.island_bluetooth_battery, btLevel) else str(R.string.island_bluetooth_connected)))
                    if (btLevel >= 0) col.add(batteryBar(btLevel, false), 12f)
                    col.add(buttons(listOf(IslandCards.Button(str(R.string.island_bluetooth_settings)) { open(e) })), 14f)
                }
                col
            }
            Kind.NOTIFICATION -> {
                val col = cards.column()
                cards.run {
                    // Dismiss: the corner, clear of the buttons and the reply box.
                    val close = icon(activity.getDrawable(R.drawable.ic_close), str(R.string.island_dismiss), 36f) { dismiss(e, "X button") }.apply {
                        (layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                            gravity = Gravity.TOP
                            marginStart = (8 * activity.resources.displayMetrics.density).toInt()
                        }
                    }
                    col.add(header(l?.largeIcon?.loadDrawable(activity) ?: e.pkg?.let { appIcon(it) }, IslandView.Glyph.BELL, null,
                        l?.title ?: label(e.pkg), label(e.pkg), trailing = close))
                    // The body wraps; past what fits in ~40% of the screen it scrolls in place.
                    l?.text?.takeIf { it.isNotBlank() }?.let { t ->
                        val m = activity.resources.displayMetrics
                        val rest = (if (l?.reply != null) 200f else 150f) * m.density
                        val b = body(t, (m.heightPixels * 0.4f - rest).toInt().coerceAtLeast((60 * m.density).toInt()))
                        col.add(b, 8f)
                    }
                    val replyAct = l?.reply
                    if (replyAct != null && replyAct.inputs != null) {
                        val (row, box) = reply(str(R.string.island_reply_hint)) { t -> sendReply(e, replyAct, t) }
                        view.noSwipe += box
                        col.add(row, 12f)
                    }
                    val others = l?.actions.orEmpty().filter { it.role != IslandFeed.Role.REPLY }.take(2)
                        .map { a -> IslandCards.Button(a.title) { send(a.intent); IslandFeed.seen(e.key) } }
                    col.add(buttons(others + IslandCards.Button(str(R.string.island_open), IslandCards.Tone.ACCENT) { open(e) }), 10f)
                }
                col
            }
            Kind.WEATHER -> statusCard(statusColors(), animateIn = freshCard)
        }
        view.setExpanded(content, backdrop)
    }

    /** What makes an expanded card stale: a new track, a new message, play/pause flips. */
    private fun stampOf(e: Entry): String = when (e.kind) {
        Kind.MEDIA -> music()?.mediaController?.let { "${trackTitle(it)}|${artist(it)}|${docked}|${music()?.playbackState?.customActions?.size}|${artDone}" } ?: ""
        Kind.TIMER -> "timer|${e.live?.actions?.map { it.title }}" // the clock ticks in place
        Kind.CALL -> e.live?.let { "${it.title}|${it.since}|${if (it.since > 0) (System.currentTimeMillis() - it.since) / 1000 else 0}" } ?: ""
        Kind.CHARGING -> "$level"
        Kind.BLUETOOTH -> "$btName|$btLevel"
        Kind.WEATHER -> statusStamp()
        else -> e.live?.let { "${it.postedAt}|${it.title}|${it.text}|${it.sub}|${it.since > 0}" } ?: ""
    }

    /** A card for a notification-driven activity: header, its buttons, and Open. */
    private fun feedCard(
        cards: IslandCards, e: Entry, glyph: IslandView.Glyph, title: CharSequence, text: CharSequence?, now: Long,
        extra: List<IslandCards.Button>, third: CharSequence? = null, picture: Drawable? = null, withOpen: Boolean = true,
    ): View {
        val col = cards.column()
        cards.run {
            col.add(header(picture, glyph, null, title, text, third))
            val all = extra + if (withOpen) listOf(IslandCards.Button(str(R.string.island_open)) { open(e) }) else emptyList()
            if (all.isNotEmpty()) col.add(buttons(all), 12f)
        }
        return col
    }

    private fun actionButtons(l: IslandFeed.Live?): List<IslandCards.Button> =
        l?.actions.orEmpty().filter { it.role == IslandFeed.Role.OTHER || it.role == IslandFeed.Role.DISMISS }.take(2)
            .map { a -> IslandCards.Button(a.title) { send(a.intent) } }

    private fun collapseAfterAction() {
        expanded = false
        render()
    }

    private fun updateMedia(m: IslandCards.Media) {
        val card = music() ?: return
        val s = card.playbackState
        val playing = s?.state == PlaybackState.STATE_PLAYING
        m.play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        m.wave.playing = playing
        val duration = card.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var position = s?.position ?: 0L
        if (playing && s != null && s.lastPositionUpdateTime > 0) {
            position += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        }
        IslandCards(activity, 0, 0).setProgress(m, position.coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE), duration)
    }

    // ------------------------------------------------------------------ gestures

    /** Long-press: the full card for the front activity, from the minimal or compact pill. */
    private fun expandNow() {
        if (front == null || view.mode == IslandView.Mode.EXPANDED) return
        if (busy) busyOpen = true
        collapsed = false
        expanded = true
        render()
    }

    private fun tap() {
        if (busy && !busyOpen) {
            // The small pill while the drawer or search is up: open it up anyway, on request.
            busyOpen = true
            if (front != null) { collapsed = false; expanded = true } else statusOpen = true
            render()
            return
        }
        val f = front
        when {
            f == null -> statusOpen = !statusOpen // the idle pill: the status card, and back
            view.mode == IslandView.Mode.MINIMAL -> collapsed = false
            view.mode == IslandView.Mode.COMPACT -> expanded = true
            // The weather's card is the status card: read-only, a tap puts it away.
            view.mode == IslandView.Mode.EXPANDED && f.kind == Kind.WEATHER -> expanded = false
            view.mode == IslandView.Mode.EXPANDED -> { open(f); return }
        }
        render()
    }

    /** Sideways: the next activity. Never a dismiss (that's its own, longer swipe). */
    private fun side(step: Int) {
        val f = front ?: return
        if (entries.size < 2) return
        val i = entries.indexOfFirst { it.key == f.key }.coerceAtLeast(0)
        pinned = entries[IslandModel.turn(i, entries.size, step)].key
        carry = expanded // open stays open: the next one's full card
        render()
    }

    /**
     * Dismissed (the X, a long sideways swipe, or a swipe down on a notification). A notification
     * that can be cleared is cleared for real, from the shade too, straight away.
     * One that can't stays in the shade and just leaves the island. Calls, media, timers, alarms,
     * directions and live updates are never cancelled: the island only tucks them away.
     */
    private fun dismiss(e: Entry, why: String) {
        val l = e.live
        when {
            // Cleared from the shade (or, if it can't be, it only leaves the island).
            e.kind == Kind.NOTIFICATION && l != null -> {
                hidden += e.key
                IslandFeed.dismiss(l, why)
            }
            e.kind == Kind.NOTIFICATION -> hidden += e.key
            e.kind == Kind.CHARGING || e.kind == Kind.WEATHER -> hidden += e.key
            e.kind == Kind.BLUETOOTH -> btUntil = 0
            else -> collapsed = true // still going: the small pill
        }
        // A notification gone from an open card: render moves on to the next one, staying open
        // (and closes when it was the last). Anything else closes, as before.
        if (e.kind != Kind.NOTIFICATION) expanded = false
        render()
    }

    private fun playPause() {
        val c = music()?.mediaController ?: return
        if (isPlaying(c)) c.transportControls.pause() else c.transportControls.play()
    }

    /** Opens what the island is carrying: the player, the call, the clock, the map, the Battery page... */
    private fun open(e: Entry) {
        expanded = false
        when (e.kind) {
            Kind.MEDIA -> music()?.openPlayer()
            Kind.CHARGING -> start(Intent(activity, io.github.iamth3doctor.searchlight.battery.BatteryActivity::class.java))
            Kind.BLUETOOTH -> start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            Kind.WEATHER -> start(Intent(activity, io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity::class.java))
            Kind.RECORDING -> Unit
            else -> {
                val l = e.live
                if (l != null) {
                    send(l.open)
                    // Opening never clears it: only an explicit dismiss does (the app may clear
                    // it itself once read).
                    if (e.kind == Kind.NOTIFICATION) IslandFeed.seen(l.key)
                }
            }
        }
        render()
    }

    private fun start(intent: Intent) {
        try { activity.startActivity(intent) } catch (e: Exception) { /* nothing handles it */ }
    }

    private fun send(pi: PendingIntent?, fill: Intent? = null) {
        pi ?: return
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(activity, 0, fill, null, null, null, opts.toBundle())
            } else {
                pi.send(activity, 0, fill)
            }
        } catch (e: Exception) { /* cancelled meanwhile */ }
    }

    /** An inline reply, the way the shade sends one: the text as the action's remote input. */
    private fun sendReply(e: Entry, a: IslandFeed.Act, text: String) {
        val inputs = a.inputs ?: return
        val fill = Intent()
        val results = Bundle()
        for (ri in inputs) results.putCharSequence(ri.resultKey, text)
        RemoteInput.addResultsToIntent(inputs, fill, results)
        send(a.intent, fill)
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
        Toast.makeText(activity, R.string.island_sent, Toast.LENGTH_SHORT).show()
        IslandFeed.seen(e.key)
        // The card stays on it (the app may add the reply to it); if the app clears it, render
        // moves on to the next one.
        render()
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
        collapsed = false
        expanded = false
        val c = music()?.mediaController
        if (c != null) pinned = "media:" + c.packageName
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

    override fun canStart(): Boolean = started && !editing && !docked && ghost == null && prefs.islandOn

    override fun start(card: View, rawX: Float, rawY: Float) {
        lift(card, rawX, rawY)
        // The tile lifts off the strip: a touch bigger, a deeper shadow.
        ghost?.animate()?.scaleX(LIFT)?.scaleY(LIFT)?.setDuration(120)?.start()
        view.dropTarget(true, 0f, false)
    }

    /** The "minimize to the island" button: lift a copy of the tile and fly it straight in. */
    override fun dockNow(card: View) {
        if (!canStart()) return
        val loc = IntArray(2).also { card.getLocationOnScreen(it) }
        lift(card, loc[0] + card.width / 2f, loc[1] + card.height / 2f)
        view.dropTarget(true, 1f, true)
        land()
    }

    /** A picture of the tile over it, on the root, for the drag; the tile itself dims. */
    private fun lift(card: View, rawX: Float, rawY: Float) {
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
        // The root's padding offsets its children: place the ghost exactly over the card.
        startX = (cardLoc[0] - rootLoc[0] - root.paddingLeft).toFloat()
        startY = (cardLoc[1] - rootLoc[1] - root.paddingTop).toFloat()
        g.translationX = startX
        g.translationY = startY
        grabX = rawX - cardLoc[0]
        grabY = rawY - cardLoc[1]
        ghost = g
        dragCard = card
        dragRouted = false
        card.alpha = 0.3f
        armed = false
    }

    override fun move(rawX: Float, rawY: Float) {
        val g = ghost ?: return
        val rootLoc = IntArray(2).also { root.getLocationOnScreen(it) }
        g.translationX = rawX - grabX - rootLoc[0] - root.paddingLeft
        g.translationY = rawY - grabY - rootLoc[1] - root.paddingTop
        val (cx, cy) = islandCentre()
        val d = hypot(rawX - cx, rawY - cy)
        val pull = IslandModel.pull(d, dp(ARMED_DP), dp(REACH_DP))
        armed = d < dp(ARMED_DP) || rawY < cy + dp(48f)
        // The tile shrinks toward the island as it nears.
        val s = LIFT - (LIFT - 0.55f) * pull
        g.scaleX = s
        g.scaleY = s
        view.dropTarget(true, pull, armed)
    }

    override fun end(rawX: Float, rawY: Float, cancelled: Boolean) {
        val g = ghost ?: return
        val card = dragCard
        if (armed && !cancelled) {
            land()
        } else {
            // Back where it came from.
            g.animate().translationX(startX).translationY(startY).scaleX(1f).scaleY(1f).setDuration(200)
                .withEndAction {
                    root.removeView(g)
                    card?.alpha = 1f
                }
                .start()
            view.dropTarget(false)
            ghost = null
            dragCard = null
        }
    }

    /**
     * Into the pill: the tile shrinks to the island's middle and fades into it, then the island
     * takes the session. Nothing is sent to the player: it keeps playing as it was.
     */
    private fun land() {
        val g = ghost ?: return
        val card = dragCard
        run {
            // From the layout params: the button's ghost hasn't been laid out yet.
            val w = g.layoutParams.width.toFloat().coerceAtLeast(1f)
            val h = g.layoutParams.height.toFloat().coerceAtLeast(1f)
            val rootLoc = IntArray(2).also { root.getLocationOnScreen(it) }
            val (cx, cy) = islandCentre()
            val s = (view.height.coerceAtLeast(1).toFloat() / h).coerceAtMost(0.3f)
            g.pivotX = w / 2f
            g.pivotY = h / 2f
            g.animate()
                .translationX(cx - rootLoc[0] - root.paddingLeft - w / 2f)
                .translationY(cy - rootLoc[1] - root.paddingTop - h / 2f)
                .scaleX(s).scaleY(s).alpha(0f)
                .setDuration(260)
                .withEndAction {
                    root.removeView(g)
                    card?.alpha = 1f
                    view.dropTarget(false)
                    dock()
                }
                .start()
        }
        ghost = null
        dragCard = null
    }

    /** The island's middle, on screen. */
    private fun islandCentre(): Pair<Float, Float> {
        val loc = IntArray(2).also { view.getLocationOnScreen(it) }
        return (loc[0] + view.width / 2f) to (loc[1] + view.height / 2f)
    }

    // ------------------------------------------------------------------ status (nothing going on)

    /** The status card's Material 3 colours: the wallpaper's with "Colors from artwork and apps" on. */
    private fun statusColors() = M3Colors.of(activity, prefs.islandDynamicColor)

    /** This render showed the status card (so the card keeps its Material surface). */
    private var statusShown = false

    /** The idle pill opened: battery, time and date, weather, headphones, network. Read-only. */
    private fun status(now: Long) {
        statusShown = true
        bubble.visibility = View.GONE
        mediaCard = null
        view.setCarousel(0, 0, null, null)
        // Material 3: a tonal surfaceContainerHigh card, 28dp round, a hairline outlineVariant
        // edge and no shadow; the wallpaper's colours when "Colors from artwork and apps" is on.
        val m3 = statusColors()
        view.setColors(m3.surfaceContainerHigh, m3.onSurface, m3.primary)
        view.setSurface(IslandView.Surface(m3.outlineVariant, cornerDp = 28f, maxWidthFraction = 0.85f))
        view.setStubDot(false)
        val stamp = statusStamp()
        if (shownKey != KEY_STATUS || shownStamp != stamp) {
            val fresh = shownKey != KEY_STATUS // just opened: the rows come in; a refresh doesn't
            shownKey = KEY_STATUS
            shownStamp = stamp
            view.noSwipe.clear()
            view.setExpanded(statusCard(m3, animateIn = fresh), null)
        }
        view.setMode(IslandView.Mode.EXPANDED)
        main.postDelayed(tick, 60_000L - now % 60_000 + 50) // the clock
    }

    /** What makes the status card stale: the minute, the battery, the weather, devices, network. */
    private fun statusStamp(): String {
        val minute = System.currentTimeMillis() / 60_000
        return "$minute|$level|$plugged|${activity.searchlight.weather.state.data?.fetchedAt}|${headsets()}|${networkName()}|" +
            "${activity.resources.configuration.uiMode}|${prefs.islandDynamicColor}"
    }

    private fun statusCard(m3: M3Colors, animateIn: Boolean): View {
        val now = java.util.Date()
        val time = android.text.format.DateFormat.getTimeFormat(activity).format(now)
        val date = android.text.format.DateFormat.format(
            android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEMMMMd"), now)
        val d = activity.searchlight.weather.state.data
        val rows = ArrayList<StatusCard.Row>()
        var tone = 0 // primary, secondary, tertiary containers in turn
        if (level >= 0) {
            val left = if (plugged) activity.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1L else -1L
            val state = when {
                !plugged -> null
                level >= 100 -> str(R.string.island_charged)
                left > 0 -> str(R.string.island_charging) + " · " + activity.getString(R.string.island_full_in, duration(left))
                else -> str(R.string.island_charging)
            }
            rows += StatusCard.Row(if (plugged) R.drawable.ic_status_bolt else R.drawable.ic_status_battery,
                str(R.string.island_status_battery), "$level%", tone++, support = state, progress = level)
        }
        if (d != null) rows += StatusCard.Row(weatherIcon(), str(R.string.island_status_weather), "${temp(d.temperatureC)} · ${d.condition}", tone++)
        val phones = headsets()
        if (phones.isEmpty()) rows += StatusCard.Row(R.drawable.ic_bluetooth, str(R.string.island_status_bluetooth), str(R.string.island_status_none), tone)
        else phones.forEach { (name, battery) ->
            rows += StatusCard.Row(R.drawable.ic_bluetooth, str(R.string.island_status_bluetooth), if (battery >= 0) "$name · $battery%" else name, tone)
        }
        tone++
        rows += StatusCard.Row(networkIcon(), str(R.string.island_status_network), networkName(), tone)
        return StatusCard(activity, m3).build(time, date, rows, animateIn)
    }

    /** The weather row's icon, from the same look the island's weather colours use. */
    private fun weatherIcon(): Int = when (weatherLook()) {
        IslandModel.WeatherLook.CLEAR_DAY -> R.drawable.ic_status_sun
        IslandModel.WeatherLook.CLEAR_NIGHT -> R.drawable.ic_status_night
        IslandModel.WeatherLook.RAIN -> R.drawable.ic_status_rain
        IslandModel.WeatherLook.SNOW -> R.drawable.ic_status_snow
        IslandModel.WeatherLook.STORM -> R.drawable.ic_status_bolt
        else -> R.drawable.ic_status_cloud
    }

    /** The network row's icon: Wi-Fi, mobile bars, or none. */
    private fun networkIcon(): Int {
        val cm = activity.getSystemService(android.net.ConnectivityManager::class.java) ?: return R.drawable.ic_cloud_off
        val caps = try { cm.getNetworkCapabilities(cm.activeNetwork) } catch (e: Exception) { null } ?: return R.drawable.ic_cloud_off
        return if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) R.drawable.ic_status_cellular else R.drawable.ic_wifi
    }

    /** Bluetooth audio connected now, with each one's battery when Android will say (else -1). */
    private fun headsets(): List<Pair<String, Int>> =
        audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
            .filter { it.type in BLUETOOTH_TYPES }
            .mapNotNull { it.productName?.toString()?.takeIf { n -> n.isNotBlank() } }
            .distinct()
            .map { it to bluetoothLevel(it) }

    private fun networkName(): String {
        val cm = activity.getSystemService(android.net.ConnectivityManager::class.java) ?: return str(R.string.island_status_offline)
        val caps = try { cm.getNetworkCapabilities(cm.activeNetwork) } catch (e: Exception) { null } ?: return str(R.string.island_status_offline)
        val kind = when {
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> str(R.string.island_status_wifi)
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> str(R.string.island_status_mobile)
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> str(R.string.island_status_ethernet)
            else -> str(R.string.island_status_online)
        }
        return if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) activity.getString(R.string.island_status_vpn, kind) else kind
    }

    /** A neighbour on the carousel, as it peeks in: with words even when its pill has none. */
    private fun peekOf(e: Entry, now: Long): IslandView.Compact {
        val c = compactFor(e, now)
        if (c.text.isNotEmpty() || c.emoji != null) return c
        return IslandView.Compact(picture = c.picture, glyph = c.glyph, text = e.live?.title?.takeIf { it.isNotBlank() } ?: label(e.pkg))
    }

    // ------------------------------------------------------------------ touches

    /** What [routeTouch] did with a touch. */
    enum class Route {
        /** Not the island's: home handles it as usual. */
        PASS,
        /** The island's. */
        TAKE,
        /** The island's from here on: home should get a cancel for what it started. */
        TAKE_OVER,
    }

    private var routing = false
    private var routeDx = 0f
    private var routeDy = 0f
    private var dragRouted = false

    /**
     * Called by the activity before anything else on home sees a touch. A touch that starts on
     * the island (exactly its drawn bounds) is the island's, whole: no pager, widget or
     * home gesture underneath gets it. And once the Music tile has lifted for its drag, the
     * finger belongs to the drag wherever it goes, whatever happens to the tile's own view.
     */
    fun routeTouch(ev: android.view.MotionEvent): Route {
        if (ghost != null && dragCard != null) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                end(ev.rawX, ev.rawY, cancelled = true) // a drag that never ended: a new touch ends it
            } else {
                val first = !dragRouted
                dragRouted = true
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_MOVE -> move(ev.rawX, ev.rawY)
                    android.view.MotionEvent.ACTION_UP -> end(ev.rawX, ev.rawY, cancelled = false)
                    android.view.MotionEvent.ACTION_CANCEL -> end(ev.rawX, ev.rawY, cancelled = true)
                }
                return if (first) Route.TAKE_OVER else Route.TAKE
            }
        }
        val loc = IntArray(2).also { view.getLocationOnScreen(it) }
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            routing = hits(ev.rawX, ev.rawY, loc)
            if (routing) {
                // On the pill (hits() is exact); the clamp only guards its last pixel row.
                val x = ev.rawX - loc[0]
                val y = ev.rawY - loc[1]
                routeDx = x.coerceIn(1f, (view.width - 1).toFloat()) - x
                routeDy = y.coerceIn(1f, (view.height - 1).toFloat()) - y
                // Begun beside the pill, not on it: a tap or a turn, never a dismiss.
                view.touchFromEdge = routeDx != 0f || routeDy != 0f
            }
        }
        if (!routing) return Route.PASS
        val local = android.view.MotionEvent.obtain(ev)
        local.setLocation(ev.rawX - loc[0] + routeDx, ev.rawY - loc[1] + routeDy)
        view.dispatchTouchEvent(local)
        local.recycle()
        val a = ev.actionMasked
        if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) routing = false
        return Route.TAKE
    }

    /** On the island exactly (not on the side bubble). */
    private fun hits(x: Float, y: Float, loc: IntArray): Boolean {
        if (!view.isShown || view.mode == IslandView.Mode.HIDDEN || view.width == 0 || editing) return false
        val r = android.graphics.Rect()
        if (bubble.isShown && bubble.getGlobalVisibleRect(r) && r.contains(x.toInt(), y.toInt())) return false
        // Exactly the pill as drawn: a touch beside it goes to whatever's underneath.
        return x >= loc[0] && x < loc[0] + view.width && y >= loc[1] && y < loc[1] + view.height
    }

    // ------------------------------------------------------------------ media helpers

    // All from the tile's snapshot of the session ([MusicCard.metadata], [MusicCard.playbackState]):
    // no call into the player's process from here, however often the island redraws.
    @Suppress("UNUSED_PARAMETER")
    private fun isPlaying(c: MediaController) = music()?.isPlaying == true

    private fun trackTitle(c: MediaController): CharSequence {
        val m = music()?.metadata
        return m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: label(c.packageName)
    }

    @Suppress("UNUSED_PARAMETER")
    private fun artist(c: MediaController): CharSequence {
        val m = music()?.metadata
        return m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
    }

    /** The session's artwork, full size (as the player sent it), from the tile's snapshot. */
    private fun artBitmap(): Bitmap? {
        val m = music()?.metadata ?: return null
        return m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    // The artwork, worked out once per picture on a background thread: a small copy to show
    // (the player's can be a full-size video frame), its vivid colour and a blurred backdrop.
    // Until it's done the island shows the app's icon and its usual colour.
    private val artWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "island-art").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private var artFor: Bitmap? = null
    private var artDone = false
    private var artSmall: Bitmap? = null
    // One drawable per place it shows (a drawable can't be in two views at once), each kept
    // for the track so a redraw hands the view the same one.
    private var artPill: Drawable? = null
    private var artCard: Drawable? = null
    private var artColorOf: Int? = null
    private var artBlurOf: Bitmap? = null

    /** Starts the work for a new picture; true once this picture's results are in. */
    private fun artReady(): Boolean {
        val big = artBitmap()
        if (big !== artFor) {
            artFor = big
            artDone = false
            artSmall = null
            artPill = null
            artCard = null
            artColorOf = null
            artBlurOf = null
            if (big == null) return false
            try {
                artWorker.execute {
                    val small = try { scaledArt(big, ART_PX) } catch (e: Throwable) { null }
                    val color = try {
                        val px = IntArray(16 * 16)
                        Bitmap.createScaledBitmap(big, 16, 16, true).getPixels(px, 0, 16, 0, 0, 16, 16)
                        IslandModel.vivid(px)
                    } catch (e: Throwable) { null }
                    val blur = try {
                        val w = 48
                        val h = 48
                        val b = Bitmap.createScaledBitmap(big, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
                        val px = IntArray(w * h)
                        b.getPixels(px, 0, w, 0, 0, w, h)
                        BoxBlur.blur(px, w, h, 4)
                        b.setPixels(px, 0, w, 0, 0, w, h)
                        b
                    } catch (e: Throwable) { null }
                    main.post {
                        if (artFor !== big) return@post // the track moved on meanwhile
                        artSmall = small
                        artColorOf = color
                        artBlurOf = blur
                        artDone = true
                        render()
                    }
                }
            } catch (e: Exception) { /* shutting down */ }
        }
        return artDone
    }

    private fun scaledArt(big: Bitmap, max: Int): Bitmap {
        val w = big.width
        val h = big.height
        if (w <= max && h <= max) return big
        val k = max.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(big, (w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), true)
    }

    /** The artwork to show in the pill or the open card (small), or null until it's ready. */
    private fun artDrawable(card: Boolean): Drawable? {
        if (!artReady()) return null
        val bmp = artSmall ?: return null
        return if (card) artCard ?: BitmapDrawable(activity.resources, bmp).also { artCard = it }
        else artPill ?: BitmapDrawable(activity.resources, bmp).also { artPill = it }
    }

    /** The artwork's vivid colour, once worked out. */
    private fun artColor(): Int? = if (artReady()) artColorOf else null

    /** The artwork, small and blurred: the expanded card's backdrop, once worked out. */
    private fun artBlur(): Bitmap? = if (artReady()) artBlurOf else null

    /** The player's own extra buttons (like, favourite, shuffle), up to two, with its own icons. */
    private fun customActions(c: MediaController): List<Pair<Drawable?, Pair<CharSequence, () -> Unit>>> {
        val actions = music()?.playbackState?.customActions.orEmpty().take(2)
        if (actions.isEmpty()) return emptyList()
        val res = try { activity.packageManager.getResourcesForApplication(c.packageName) } catch (e: Exception) { null }
        return actions.map { a ->
            val icon = try { res?.getDrawable(a.icon, null) } catch (e: Exception) { null }
            icon to (a.name to { c.transportControls.sendCustomAction(a, null) })
        }
    }

    // ------------------------------------------------------------------ small helpers

    private fun str(id: Int) = activity.getString(id)

    private fun temp(c: Double): String {
        val unit = prefs.tempUnit
        return Temperature.format(c, unit) + unit.symbol.removePrefix("°")
    }

    private fun duration(ms: Long): String {
        val min = ((ms + 59_999) / 60_000).toInt()
        return if (min >= 60) activity.getString(R.string.island_hours_minutes, min / 60, min % 60) else activity.getString(R.string.island_minutes, min)
    }

    private val labels = HashMap<String, String>()
    private fun label(pkg: String?): String {
        pkg ?: return ""
        return labels.getOrPut(pkg) {
            try {
                activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) { pkg }
        }
    }

    private val icons = HashMap<String, Drawable?>()
    private fun appIcon(pkg: String): Drawable? = icons.getOrPut(pkg) {
        try { activity.packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null }
    }

    private companion object {
        const val GREEN = 0xFF34C759.toInt()
        const val ORANGE = 0xFFFF9F0A.toInt()
        const val RED = 0xFFFF3B30.toInt()
        const val BLUE = 0xFF0A84FF.toInt()
        const val TOP_DP = 8f
        const val ARMED_DP = 96f
        /** How much the tile grows when it lifts for the drag. */
        const val LIFT = 1.04f
        const val REACH_DP = 360f
        const val HEADS_UP_MS = 4000L
        const val BLUETOOTH_SHOW_MS = 6000L
        const val KEY_CHARGING = "charging"
        const val KEY_BLUETOOTH = "bluetooth"
        const val KEY_RECORDING = "recording"
        const val KEY_WEATHER = "weather"
        const val KEY_STATUS = "status"
        /** After the island failed to draw, how long before it tries again. */
        const val RETRY_MS = 5_000L
        /** The largest side of the artwork the island keeps (px). */
        const val ART_PX = 256
        /** The most notifications on the carousel at once (the newest). */
        const val MAX_NOTES = 8
        /** Room kept below the small pill, while busy, before the drawer's or results' content. */
        const val RESERVE_GAP_DP = 8f
        const val TAG_CLOCK = "island_clock"
        const val BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
            26 /* TYPE_BLE_HEADSET */, 27 /* TYPE_BLE_SPEAKER */,
        )
    }
}
