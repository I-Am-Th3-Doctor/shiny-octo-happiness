package io.github.iamth3doctor.searchlight.island

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import io.github.iamth3doctor.searchlight.island.IslandModel.Kind

/**
 * The island's live activities that come from notifications, read by the notification
 * listener (the same one the Music tile and the badges use): calls, a ringing alarm, timers
 * and stopwatches, navigation, live updates (scores and the like), and new notifications.
 *
 * Read on the phone only, to show in the island while home is open; nothing is stored or sent
 * anywhere. Only [dismiss] ever clears a notification. Media notifications are skipped (media comes from the Music tile's own session).
 */
object IslandFeed {

    enum class Role { ANSWER, DECLINE, HANG_UP, SNOOZE, DISMISS, REPLY, OTHER }

    class Act(val title: CharSequence, val intent: PendingIntent, val inputs: Array<RemoteInput>?, val role: Role)

    class Live(
        val kind: Kind,
        val key: String,
        val pkg: String,
        val title: CharSequence?,
        val text: CharSequence?,
        val sub: CharSequence?,
        val smallIcon: Icon?,
        val largeIcon: Icon?,
        /** The app's accent for this notification; 0 for none. */
        val color: Int,
        val open: PendingIntent?,
        val autoCancel: Boolean,
        val clearable: Boolean,
        /** Timer: when it ends. Stopwatch or call: when it started (0: unknown). */
        val endsAt: Long = 0,
        val since: Long = 0,
        val actions: List<Act> = emptyList(),
        val postedAt: Long,
    ) {
        val reply: Act? get() = actions.firstOrNull { it.role == Role.REPLY }
        fun action(role: Role): Act? = actions.firstOrNull { it.role == role }
    }

    /** Everything live now (calls, alarms, timers, navigation, live updates). */
    @Volatile var live: List<Live> = emptyList()
        private set

    /**
     * Every notification in the shade the island may show, newest first: the shade is the
     * source of truth, so they're all here from the moment the listener connects (not only new
     * ones), and they stay until they leave the shade or are dismissed in the island.
     */
    @Volatile var notes: List<Live> = emptyList()
        private set

    /** A notification just arrived: shown big for a moment before it shrinks to its app icon. */
    @Volatile var headsUp: String? = null
        private set

    /** Cancels a notification (the listener service sets this while it's connected). */
    @Volatile var canceller: ((String) -> Unit)? = null

    // Diagnostics (Widget Center, Island): so a lost listener or a stray cancel shows itself.
    /** The notification listener is connected now. */
    @Volatile var connected = false
    /** Notifications in the shade at the last update (all of them, any app). */
    @Volatile var activeCount = 0
    /** The island's queue of notifications at its last render (after muted apps). */
    @Volatile var queued = 0
    /** The last time the island cleared a notification: what asked, which app, when. */
    @Volatile var lastCancel: String? = null

    /** Dismissed in the island but can't be cleared: out of the island, still in the shade. */
    private val putAway = HashSet<String>()
    /** Notifications already seen (so a quiet update doesn't bring back the heads-up). */
    private val known = HashSet<String>()
    private var parsedNotes: List<Live> = emptyList()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /**
     * The Dynamic Island is on. Off, the listener reads nothing for it (badges still count) and
     * the feed is empty; back on, the listener reads the whole shade again at once, so the
     * island comes back with what's there now ([refresh]).
     */
    @Volatile var enabled = true
        private set

    /** Asks the listener for a fresh read of the shade (set by it while it's connected). */
    @Volatile var refresh: (() -> Unit)? = null

    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (on) refresh?.invoke() else clear()
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    /**
     * The listener's whole set of notifications, after [posted] arrived (or one was removed, or
     * the listener just connected: null). A newly posted, alerting notification gets the
     * heads-up. Nothing here ever cancels anything.
     */
    fun update(active: List<StatusBarNotification>, posted: StatusBarNotification?, ownPkg: String) {
        val now = System.currentTimeMillis()
        val parsed = active.filter { it.packageName != ownPkg }.mapNotNull { parse(it, now) }
        main.post {
            if (!enabled) return@post // turned off while this was being read
            val keys = active.mapTo(HashSet()) { it.key }
            activeCount = active.size
            known.retainAll(keys)
            putAway.retainAll(keys)
            var heads: String? = null
            if (posted != null && posted.packageName != ownPkg && notifiable(posted)) {
                val alerting = posted.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0 || posted.key !in known
                if (alerting) heads = posted.key
            }
            known += parsed.map { it.key }
            live = parsed.filter { it.kind != Kind.NOTIFICATION }
            parsedNotes = parsed.filter { it.kind == Kind.NOTIFICATION }.sortedByDescending { it.postedAt }
            notes = parsedNotes.filter { it.key !in putAway }
            if (heads != null && notes.any { it.key == heads }) headsUp = heads
            else if (headsUp != null && notes.none { it.key == headsUp }) headsUp = null
            listeners.toList().forEach { it() }
        }
    }

    fun clear() = main.post {
        live = emptyList()
        notes = emptyList()
        parsedNotes = emptyList()
        activeCount = 0
        known.clear()
        headsUp = null
        listeners.toList().forEach { it() }
    }

    /** Seen in the island (opened, answered): no longer the heads-up. It stays in the queue. */
    fun seen(key: String) {
        if (headsUp != key) return
        headsUp = null
        listeners.toList().forEach { it() }
    }

    /** The heads-up moment is over: it shrinks to its app icon (never cancelled). */
    fun headsUpDone() {
        if (headsUp == null) return
        headsUp = null
        listeners.toList().forEach { it() }
    }

    /**
     * The one place the island clears a notification, and only for an explicit dismiss ([why]:
     * the X, a swipe): cleared from the shade when it can be; one that can't is only put away
     * from the island.
     */
    fun dismiss(item: Live, why: String) {
        val cancel = canceller
        if (item.clearable && cancel != null) {
            cancel(item.key)
            lastCancel = "$why · ${item.pkg} · ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM).format(java.util.Date())}"
        } else {
            putAway += item.key
        }
        // Out of the island now; the shade's own update confirms it a moment later.
        notes = notes.filter { it.key != item.key }
        if (headsUp == item.key) headsUp = null
        listeners.toList().forEach { it() }
    }

    // ------------------------------------------------------------------ reading a notification

    private fun parse(sbn: StatusBarNotification, now: Long): Live? {
        val n = sbn.notification
        val x = n.extras
        if (x.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true) return null
        val chrono = x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val countDown = x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        val category = n.category
        val kind = when {
            category == Notification.CATEGORY_CALL -> {
                val type = if (Build.VERSION.SDK_INT >= 31) x.getInt(Notification.EXTRA_CALL_TYPE, 0) else 0
                when (type) {
                    CALL_INCOMING, CALL_ONGOING -> Kind.CALL
                    CALL_SCREENING -> null
                    else -> if (n.fullScreenIntent != null || sbn.isOngoing) Kind.CALL else null
                }
            }
            category == Notification.CATEGORY_ALARM && n.fullScreenIntent != null -> Kind.ALARM
            chrono && countDown && n.`when` > now -> Kind.TIMER
            chrono && !countDown && (category == CATEGORY_STOPWATCH || sbn.packageName.contains("clock")) -> Kind.TIMER
            category == Notification.CATEGORY_NAVIGATION -> Kind.NAVIGATION
            sbn.isOngoing && promoted(n) -> Kind.LIVE
            !sbn.isOngoing && notifiable(sbn) -> Kind.NOTIFICATION
            else -> null
        } ?: return null

        val title = x.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: x.getCharSequence(Notification.EXTRA_TITLE)
            ?: callerName(n)
        val text = lastMessage(n) ?: x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT)
        val sub = x.getCharSequence(Notification.EXTRA_SUB_TEXT) ?: x.getCharSequence(SHORT_CRITICAL_TEXT)
        return Live(
            kind = kind,
            key = sbn.key,
            pkg = sbn.packageName,
            title = if (kind == Kind.CALL) callerName(n) ?: title else title,
            text = text,
            sub = sub,
            smallIcon = n.smallIcon,
            largeIcon = n.getLargeIcon(),
            color = n.color,
            open = n.contentIntent ?: n.fullScreenIntent,
            autoCancel = n.flags and Notification.FLAG_AUTO_CANCEL != 0,
            clearable = sbn.isClearable,
            endsAt = if (kind == Kind.TIMER && countDown) n.`when` else 0,
            since = when {
                kind == Kind.TIMER && !countDown -> n.`when`
                kind == Kind.CALL && (chrono || x.getBoolean(Notification.EXTRA_SHOW_WHEN)) && n.`when` <= now -> n.`when`
                else -> 0
            },
            actions = actions(n),
            postedAt = sbn.postTime,
        )
    }

    /** A notification the island may show: not a summary, not silent housekeeping, with words. */
    private fun notifiable(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return false
        if (n.category != null && n.category in QUIET_CATEGORIES) return false
        if (n.extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true) return false
        val x = n.extras
        return !x.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank() || !x.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank()
    }

    /** Android 16's live updates (promoted ongoing notifications): scores, deliveries, rides. */
    private fun promoted(n: Notification): Boolean =
        n.flags and FLAG_PROMOTED_ONGOING != 0 || n.extras.getBoolean(EXTRA_REQUEST_PROMOTED_ONGOING)

    @Suppress("DEPRECATION")
    private fun pending(x: android.os.Bundle, key: String): PendingIntent? = x.getParcelable(key) as? PendingIntent

    @Suppress("DEPRECATION")
    private fun callerName(n: Notification): CharSequence? {
        if (Build.VERSION.SDK_INT < 31) return null
        return (n.extras.getParcelable<android.os.Parcelable>(Notification.EXTRA_CALL_PERSON) as? android.app.Person)?.name
    }

    /** A messaging notification's latest message, "Name: text". */
    private fun lastMessage(n: Notification): CharSequence? {
        @Suppress("DEPRECATION")
        val msgs = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        val last = msgs.lastOrNull() as? android.os.Bundle ?: return null
        val text = last.getCharSequence("text") ?: return null
        val sender = last.getCharSequence("sender")
        return if (sender.isNullOrBlank()) text else "$sender: $text"
    }

    private fun actions(n: Notification): List<Act> {
        val out = ArrayList<Act>()
        val x = n.extras
        if (Build.VERSION.SDK_INT >= 31 && n.category == Notification.CATEGORY_CALL) {
            pending(x, Notification.EXTRA_ANSWER_INTENT)?.let { out += Act("", it, null, Role.ANSWER) }
            pending(x, Notification.EXTRA_DECLINE_INTENT)?.let { out += Act("", it, null, Role.DECLINE) }
            pending(x, Notification.EXTRA_HANG_UP_INTENT)?.let { out += Act("", it, null, Role.HANG_UP) }
            if (out.isNotEmpty()) return out
        }
        for (a in n.actions.orEmpty()) {
            val intent = a.actionIntent ?: continue
            val title = a.title ?: continue
            val inputs = a.remoteInputs?.filter { it.allowFreeFormInput }?.toTypedArray()?.takeIf { it.isNotEmpty() }
            val lower = title.toString().lowercase()
            val role = when {
                inputs != null || a.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY -> Role.REPLY
                "snooze" in lower -> Role.SNOOZE
                "dismiss" in lower || "stop" in lower -> Role.DISMISS
                "answer" in lower || "accept" in lower -> Role.ANSWER
                "decline" in lower || "reject" in lower -> Role.DECLINE
                "hang up" in lower || "end call" in lower -> Role.HANG_UP
                else -> Role.OTHER
            }
            out += Act(title, intent, inputs, role)
        }
        return out
    }

    private const val CALL_INCOMING = 1 // Notification.CallStyle.CALL_TYPE_INCOMING
    private const val CALL_ONGOING = 2
    private const val CALL_SCREENING = 3
    private const val CATEGORY_STOPWATCH = "stopwatch"
    private const val FLAG_PROMOTED_ONGOING = 0x00040000 // Notification.FLAG_PROMOTED_ONGOING (Android 16)
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val SHORT_CRITICAL_TEXT = "android.shortCriticalText"
    private val QUIET_CATEGORIES = setOf(
        Notification.CATEGORY_SERVICE, Notification.CATEGORY_STATUS, Notification.CATEGORY_SYSTEM,
        Notification.CATEGORY_PROGRESS, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_RECOMMENDATION,
    )
}
