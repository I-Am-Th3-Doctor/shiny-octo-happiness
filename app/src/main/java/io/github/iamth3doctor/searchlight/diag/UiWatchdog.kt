package io.github.iamth3doctor.searchlight.diag

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small on-disk log of what went wrong with the home screen's UI: main-thread stalls (with
 * the stuck thread's stack, written the moment it's seen, before anyone restarts the app),
 * exceptions caught in the island, and the window coming and going. Kept to [MAX_BYTES]; the
 * Widget Center shows the last entry and shares the whole file.
 */
object UiLog {
    private const val TAG = "SearchlightUI"
    private const val MAX_BYTES = 96 * 1024
    @Volatile private var file: File? = null
    private val lock = Any()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    /** The last thing recorded, one line, for the Widget Center. */
    @Volatile var last: String? = null
        private set

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "ui-log.txt")
        last = try { file?.takeIf { it.exists() }?.readLines()?.lastOrNull { it.startsWith("[") } } catch (e: Exception) { null }
    }

    fun note(what: String) = write(what, null)

    fun error(what: String, e: Throwable) {
        Log.e(TAG, what, e)
        write("$what: $e", Log.getStackTraceString(e))
    }

    fun stall(what: String, trace: String) {
        Log.e(TAG, "$what\n$trace")
        write(what, trace)
    }

    fun text(): String = synchronized(lock) { try { file?.takeIf { it.exists() }?.readText() } catch (e: Exception) { null } }.orEmpty()

    private fun write(head: String, body: String?) {
        val line = "[" + synchronized(stamp) { stamp.format(Date()) } + "] " + head
        last = line
        if (body == null) Log.i(TAG, head)
        val f = file ?: return
        synchronized(lock) {
            try {
                if (f.length() > MAX_BYTES) {
                    // Keep the newer half.
                    val keep = f.readText().takeLast(MAX_BYTES / 2)
                    f.writeText(keep.substring(keep.indexOf("\n[").coerceAtLeast(0)))
                }
                f.appendText(line + "\n" + (body?.let { it.trimEnd() + "\n" } ?: ""))
            } catch (e: Exception) { /* the log is best effort */ }
        }
    }
}

/**
 * The main thread's heartbeat. A background thread posts a beat to the main thread every
 * half second; if a beat hasn't run for [STALL_MS], the main thread is stuck, and its stack is
 * recorded right then (and again at [LONG_STALL_MS] if it's still stuck: the same frames twice
 * means a hang, not a slow frame). Runs while home is in front.
 */
object UiWatchdog {
    private const val BEAT_MS = 500L
    private const val STALL_MS = 2_000L
    private const val LONG_STALL_MS = 10_000L

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var lastBeat = SystemClock.uptimeMillis()
    @Volatile private var pending = false
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false

    /** What's going on, for the record (e.g. "media playing"): read off the main thread, so keep it cheap. */
    @Volatile var context: () -> String = { "" }

    private val beat = Runnable {
        lastBeat = SystemClock.uptimeMillis()
        pending = false
    }

    fun start() {
        if (running) return
        running = true
        lastBeat = SystemClock.uptimeMillis()
        pending = false
        thread = Thread({ loop() }, "ui-watchdog").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        var reported = 0 // 0: fine; 1: reported at STALL_MS; 2: also at LONG_STALL_MS
        while (running) {
            if (!pending) {
                pending = true
                main.post(beat)
            }
            try { Thread.sleep(BEAT_MS) } catch (e: InterruptedException) { return }
            val stuck = SystemClock.uptimeMillis() - lastBeat
            when {
                stuck < STALL_MS -> {
                    if (reported > 0) UiLog.note("Main thread recovered")
                    reported = 0
                }
                reported == 0 -> { record(stuck); reported = 1 }
                reported == 1 && stuck >= LONG_STALL_MS -> { record(stuck); reported = 2 }
            }
        }
    }

    private fun record(stuck: Long) {
        val t = Looper.getMainLooper().thread
        val trace = t.stackTrace.joinToString("\n") { "    at $it" }
        val what = try { context() } catch (e: Exception) { "" }
        UiLog.stall("Main thread stuck ${stuck}ms (${t.state})" + (if (what.isNotEmpty()) " · $what" else ""), trace)
    }
}
