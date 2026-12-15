package dev.searchlight.lookout.system

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device diagnostics. Nothing leaves the phone: entries go to logcat, a small file in
 * Lookout's private storage, and the Setup & diagnostics screen (where you can copy them).
 */
object Diag {
    private const val TAG = "Lookout"
    private const val MAX_LINES = 300

    enum class Step(val title: String) {
        SERVICE("Accessibility service connected"),
        A11Y_BUTTON("Accessibility button claimed"),
        METRICS("Screen & cutout metrics"),
        MONITORS("Battery / ringer / headphone monitors"),
        OVERLAY_PERMISSION("Overlay permission"),
        PILL("Pill window"),
        JUICE("Juice window"),
        SEARCH("Search window"),
    }

    enum class State { PENDING, WAITING, OK, FAILED, SKIPPED }

    data class StepStatus(val state: State, val detail: String, val at: Long = System.currentTimeMillis())

    private val _steps = MutableStateFlow<Map<Step, StepStatus>>(emptyMap())
    val steps: StateFlow<Map<Step, StepStatus>> = _steps
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    private lateinit var dir: File
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val logFile get() = File(dir, "diag.log")
    private val crashFile get() = File(dir, "last_crash.txt")
    private val markFile get() = File(dir, "service_marks.txt")

    fun init(ctx: Context) {
        dir = ctx.filesDir
        _log.value = runCatching { logFile.readLines().takeLast(MAX_LINES) }.getOrDefault(emptyList())
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            // Synchronous write: the process is about to die.
            runCatching {
                crashFile.writeText(buildString {
                    append("time=").append(System.currentTimeMillis()).append('\n')
                    append("thread=").append(t.name).append('\n')
                    append(Log.getStackTraceString(e))
                })
            }
            runCatching { append("CRASH on ${t.name}: ${e.javaClass.simpleName}: ${e.message}") }
            previous?.uncaughtException(t, e)
        }
    }

    fun step(s: Step, state: State, detail: String = "") {
        _steps.update { it + (s to StepStatus(state, detail)) }
        val line = "${s.name} → $state${if (detail.isNotEmpty()) ": $detail" else ""}"
        if (state == State.FAILED) Log.e(TAG, line) else Log.i(TAG, line)
        append(line)
    }

    fun error(where: String, t: Throwable) {
        Log.e(TAG, where, t)
        append("ERROR in $where: ${t.javaClass.name}: ${t.message}\n    at " +
            t.stackTrace.take(6).joinToString("\n    at "))
    }

    fun info(msg: String) { Log.i(TAG, msg); append(msg) }

    /** Runs [block]; on failure records the step as FAILED and returns null instead of crashing. */
    inline fun <T> guard(s: Step, okDetail: String = "", block: () -> T): T? = try {
        block().also { step(s, State.OK, okDetail) }
    } catch (t: Throwable) {
        error(s.name, t)
        step(s, State.FAILED, "${t.javaClass.simpleName}: ${t.message}")
        null
    }

    @Synchronized
    private fun append(line: String) {
        if (!::dir.isInitialized) return
        val stamped = "${fmt.format(Date())}  $line"
        _log.update { (it + stamped).takeLast(MAX_LINES) }
        runCatching {
            logFile.appendText(stamped + "\n")
            if (logFile.length() > 128_000) logFile.writeText(_log.value.joinToString("\n") + "\n")
        }
    }

    fun lastCrash(): String? = runCatching { crashFile.takeIf { it.exists() }?.readText() }.getOrNull()
    fun lastCrashTime(): Long = lastCrash()?.lineSequence()?.firstOrNull()?.removePrefix("time=")?.toLongOrNull() ?: 0L
    fun clearCrash() { runCatching { crashFile.delete() } }
    fun clearLog() { _log.value = emptyList(); runCatching { logFile.delete() } }

    /**
     * True when the app crashed shortly after the overlay last started — a crash loop that would
     * otherwise make Android switch the accessibility service off. The service then starts in safe
     * mode (no overlay windows) so it stays on and the error is visible in Setup.
     */
    fun crashLoopDetected(): Boolean {
        val lastStart = runCatching { markFile.readText().trim().toLong() }.getOrDefault(0L)
        val crash = lastCrashTime()
        return lastStart > 0 && crash >= lastStart && crash - lastStart < 30_000
    }

    fun markOverlayStart() { runCatching { markFile.writeText(System.currentTimeMillis().toString()) } }
    fun clearOverlayStart() { runCatching { markFile.delete() } }

    fun report(): String = buildString {
        append("Lookout diagnostics\n")
        steps.value.forEach { (k, v) -> append("${k.title}: ${v.state} ${v.detail}\n") }
        append("\n--- log ---\n")
        log.value.takeLast(80).forEach { append(it).append('\n') }
        lastCrash()?.let { append("\n--- last crash ---\n").append(it.take(4000)) }
    }
}
