package dev.searchlight.lookout.screen

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.system.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Opt-in on-screen search.
 *
 * Guardrails, all enforced here:
 *  - Nothing is read unless the setting is on; [ScreenReader.begin] is the only place that
 *    touches the screen, and it checks the setting first (diagnostics count reads and skips).
 *  - Excluded apps (your list, plus auto-detected banking/finance/password apps), Lookout itself,
 *    System UI and private/incognito browsing windows are refused before any text is kept.
 *  - Password fields (isPassword) are skipped entirely, with everything under them.
 *  - Only nodes visible to the user. Traversal is capped (nodes, depth, time) and runs on its own
 *    background thread, never on the app's or Lookout's UI thread.
 *  - The index lives only in memory for one search and is discarded when search closes.
 *    Nothing is written to disk, history, suggestions or learned corrections, and Lookout has no
 *    internet permission.
 */

/** Why on-screen search isn't available on the current screen. Only categories, never content. */
enum class Unavailable(val label: String) {
    EXCLUDED_BY_YOU("an app you excluded"),
    FINANCE("banking & finance app (excluded automatically)"),
    PASSWORDS("password manager or authenticator (excluded automatically)"),
    PRIVATE_BROWSING("private / incognito browsing"),
    LOOKOUT("Lookout's own screen"),
    SYSTEM_UI("system UI (notification shade, lock screen)"),
    NO_ACCESS("this screen doesn't share its contents (secure window or no access)"),
}

sealed interface ScreenStatus {
    data object Off : ScreenStatus
    data object Reading : ScreenStatus
    data class Ready(val items: Int, val truncated: Boolean) : ScreenStatus
    data class NotHere(val why: Unavailable) : ScreenStatus
}

enum class ItemKind { TEXT, DESCRIPTION, CONTROL }

/** One piece of visible text. [node] is the element; [target] the nearest clickable element. */
class ScreenItem(
    val id: Int,
    val text: String,
    val kind: ItemKind,
    val bounds: Rect,
    internal var node: AccessibilityNodeInfo?,
    internal var target: AccessibilityNodeInfo?,
)

/** A match, with the text around it and where in [snippet] the match sits. */
data class ScreenHit(val id: Int, val snippet: String, val start: Int, val end: Int, val kind: ItemKind, val score: Int)

object ScreenGuard {
    private val passwordPkgs = setOf(
        "com.x8bit.bitwarden", "com.agilebits.onepassword", "com.lastpass.lpandroid", "com.dashlane",
        "keepass2android.keepass2android", "com.kunzisoft.keepass.free", "com.kunzisoft.keepass.libre",
        "org.keepassdx", "com.google.android.apps.authenticator2", "com.azure.authenticator", "com.authy.authy",
        "com.duosecurity.duomobile", "org.fedorahosted.freeotp", "com.beemdevelopment.aegis", "proton.android.pass",
        "com.enpass.enpass", "com.nordpass.android.app.password.manager", "com.okta.android.auth",
    )
    private val financePkgs = setOf(
        "com.paypal.android.p2pmobile", "com.venmo", "com.squareup.cash", "com.google.android.apps.walletnfcrel",
        "com.google.android.apps.nbu.paisa.user", "com.samsung.android.spay", "com.coinbase.android", "com.robinhood.android",
        "com.chase.sig.android", "com.wf.wellsfargomobile", "com.infonow.bofa", "com.konylabs.capitalone", "com.citi.citimobile",
        "com.usaa.mobile.android.usaa", "com.revolut.revolut", "com.transferwise.android", "com.monzo.android",
        "com.starlingbank.android", "com.binance.dev", "com.zellepay.zelle", "com.discover.mobile", "com.americanexpress.android.acctsvcs.us",
        "com.ally.MobileBanking", "com.schwab.mobile", "com.fidelity.android", "com.etrade.mobilepro.activity", "com.sofi.mobile",
        "com.chime.chmapplication", "com.creditkarma.mobile", "com.mint", "com.ynab.evergreen.app", "com.barclays.android.barclaysmobilebanking",
        "uk.co.hsbc.hsbcukmobilebanking", "com.grppl.android.shell.CMBlloydsTSB73", "com.rbs.mobile.android.natwest", "com.n26.android",
        "de.number26.android", "com.klarna.android", "com.affirm.central", "com.metamask", "io.metamask", "com.wallet.crypto.trustapp",
    )
    private val passwordWords = Regex("password|passwort|1password|bitwarden|lastpass|keepass|dashlane|authenticator|\\bauthy\\b|\\botp\\b|vault")
    private val financeWords = Regex("bank|banking|\\bpay\\b|wallet|finance|financial|credit|invest|trading|broker|crypto|coin|money|loan|mortgage|\\btax\\b|insurance")

    /** Auto-detected sensitive category for [pkg], or null. From package name and app label. */
    fun autoCategory(pkg: String): Unavailable? {
        val label = runCatching { LookoutApp.apps.packageLabel(pkg) }.getOrDefault("").lowercase()
        val p = pkg.lowercase()
        if (pkg in passwordPkgs || passwordWords.containsMatchIn(p) || passwordWords.containsMatchIn(label)) return Unavailable.PASSWORDS
        if (pkg in financePkgs || financeWords.containsMatchIn(p.replace('.', ' ')) || financeWords.containsMatchIn(label)) return Unavailable.FINANCE
        return null
    }

    /** Effective exclusion for [pkg]: your list, then auto-detected unless you allowed it. */
    fun excluded(ctx: Context, pkg: String): Unavailable? {
        if (pkg == ctx.packageName) return Unavailable.LOOKOUT
        if (pkg == "com.android.systemui") return Unavailable.SYSTEM_UI
        val p = LookoutApp.prefs
        if (pkg in p.screenExcluded) return Unavailable.EXCLUDED_BY_YOU
        if (pkg in p.screenAllowed) return null
        return autoCategory(pkg)
    }

    /** Installed launcher apps that are auto-detected as sensitive (to seed and show the list). */
    fun detectedInstalled(): List<String> = LookoutApp.apps.apps.value.map { it.pkg }.distinct().filter { autoCategory(it) != null }

    private val privateIds = Regex("(?i)incognito|private_?brows|privatebrows|secret_?mode|inprivate|private_?tab|private_mode")
    private val privateText = Regex("(?i)\\bincognito\\b|private browsing|private tab|inprivate|secret mode")
    fun isBrowser(ctx: Context, pkg: String) = runCatching { dev.searchlight.lookout.overlay.OverlayProof.isBrowser(ctx, pkg) }.getOrDefault(false)
    internal fun looksPrivateId(id: String?) = id != null && privateIds.containsMatchIn(id)
    internal fun looksPrivateText(t: CharSequence?) = t != null && t.length < 80 && privateText.containsMatchIn(t)
}

/** Live diagnostics: counts and outcomes only — never any screen text. */
data class ScreenDiag(
    val enabled: Boolean = false,
    val reads: Int = 0,
    val skippedWhileOff: Int = 0,
    val lastAt: Long = 0L,
    val lastPkg: String? = null,
    val lastOutcome: String = "nothing read yet",
    val lastNodes: Int = 0,
    val lastItems: Int = 0,
    val lastPasswordsSkipped: Int = 0,
    val lastMs: Long = 0L,
    val heldNow: Int = 0,
    val lastDiscardAt: Long = 0L,
    /** Per app (package): what happened there, for the proof checklist. Counts and actions only. */
    val proof: Map<String, String> = emptyMap(),
)

/** One search's view of the screen. Created when search opens; [discard] when it closes. */
class ScreenSession internal constructor(val pkg: String?, val screenTitle: String?) {
    private val _status = MutableStateFlow<ScreenStatus>(ScreenStatus.Reading)
    val status: StateFlow<ScreenStatus> = _status
    @Volatile private var items: List<ScreenItem> = emptyList()
    @Volatile private var discarded = false

    internal fun publish(list: List<ScreenItem>, truncated: Boolean) {
        if (discarded) { list.forEach { it.node = null; it.target = null }; return }
        items = list
        _status.value = ScreenStatus.Ready(list.size, truncated)
        ScreenReader.held(list.size)
    }

    internal fun unavailable(why: Unavailable) { if (!discarded) _status.value = ScreenStatus.NotHere(why) }

    val isDiscarded get() = discarded

    /** Matches for [raw]; all query words must appear. Best first, at most [limit]. */
    fun search(raw: String, limit: Int = 8): List<ScreenHit> {
        val q = raw.trim().lowercase()
        if (q.length < 2 || discarded) return emptyList()
        val words = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = ArrayList<ScreenHit>()
        for (it in items) {
            val low = it.text.lowercase()
            if (!words.all { w -> low.contains(w) }) continue
            val phrase = low.indexOf(q)
            val at = if (phrase >= 0) phrase else low.indexOf(words.first())
            val len = if (phrase >= 0) q.length else words.first().length
            val wordStart = at == 0 || !low[at - 1].isLetterOrDigit()
            var score = 500
            if (phrase >= 0) score += 200
            if (wordStart) score += 120
            if (low == q) score += 300
            if (it.kind == ItemKind.CONTROL) score += 40
            score -= minOf(150, low.length / 4)
            val from = maxOf(0, at - 40)
            val to = minOf(it.text.length, at + len + 60)
            val pre = if (from > 0) "…" else ""
            val snippet = pre + it.text.substring(from, to).replace('\n', ' ') + if (to < it.text.length) "…" else ""
            val st = pre.length + (at - from)
            out += ScreenHit(it.id, snippet, st, st + len, it.kind, score)
        }
        return out.sortedByDescending { it.score }.distinctBy { it.snippet }.take(limit)
    }

    /** Hand the element for [id] to the caller (for the tap action). */
    internal fun take(id: Int): ScreenItem? = items.firstOrNull { it.id == id }

    /** Drop everything read from the screen. */
    fun discard() {
        if (discarded) return
        discarded = true
        items.forEach { it.node = null; it.target = null }
        items = emptyList()
        _status.value = ScreenStatus.Off
        ScreenReader.discarded()
    }
}

object ScreenReader {
    private val _diag = MutableStateFlow(ScreenDiag())
    val diag: StateFlow<ScreenDiag> = _diag

    private const val MAX_NODES = 2500
    private const val MAX_DEPTH = 60
    private const val BUDGET_MS = 350L
    private const val MAX_ITEMS = 600

    private val worker by lazy { HandlerThread("lookout-screen", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() } }
    private val handler by lazy { Handler(worker.looper) }

    /**
     * Called as search opens, before Lookout's search window takes focus, so the active window is
     * still the app underneath. Returns null (and reads nothing) when the setting is off.
     */
    fun begin(svc: AccessibilityService): ScreenSession? {
        val p = LookoutApp.prefs
        if (!p.screenSearch) {
            _diag.update { it.copy(enabled = false, skippedWhileOff = it.skippedWhileOff + 1) }
            return null
        }
        val root: AccessibilityNodeInfo? = pickRoot(svc)
        val pkg = root?.packageName?.toString()
        val title = runCatching { root?.window?.title?.toString() }.getOrNull()
        val session = ScreenSession(pkg, title)
        _diag.update { it.copy(enabled = true, reads = it.reads + 1, lastAt = System.currentTimeMillis(), lastPkg = pkg) }
        if (root == null || pkg == null) {
            finish(session, null, Unavailable.NO_ACCESS, 0, 0, 0, 0)
            return session
        }
        ScreenGuard.excluded(svc, pkg)?.let { why ->
            finish(session, pkg, why, 0, 0, 0, 0)
            return session
        }
        val browser = ScreenGuard.isBrowser(svc, pkg)
        if (browser && ScreenGuard.looksPrivateText(title)) {
            finish(session, pkg, Unavailable.PRIVATE_BROWSING, 0, 0, 0, 0)
            return session
        }
        handler.post { traverse(session, root, pkg, browser) }
        return session
    }

    /** The app's window: the active window, unless that's Lookout or System UI, then the top app window. */
    private fun pickRoot(svc: AccessibilityService): AccessibilityNodeInfo? {
        val active = runCatching { svc.getRootInActiveWindow(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID) }.getOrNull()
            ?: runCatching { svc.rootInActiveWindow }.getOrNull()
        val ap = active?.packageName?.toString()
        if (active != null && ap != svc.packageName) return active
        // Fall back to the top application window (needs flagRetrieveInteractiveWindows, set while enabled).
        val wins = runCatching { svc.windows }.getOrNull().orEmpty()
        return wins.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .firstNotNullOfOrNull { w -> w.root?.takeIf { it.packageName?.toString() != svc.packageName } }
            ?: active
    }

    private fun traverse(session: ScreenSession, root: AccessibilityNodeInfo, pkg: String, browser: Boolean) {
        val t0 = SystemClock.uptimeMillis()
        val out = ArrayList<ScreenItem>()
        val seen = HashSet<String>()
        var nodes = 0
        var passwords = 0
        var truncated = false
        var private = false
        // iterative DFS: (node, depth, nearest clickable ancestor)
        val stack = ArrayDeque<Triple<AccessibilityNodeInfo, Int, AccessibilityNodeInfo?>>()
        stack.addLast(Triple(root, 0, null))
        try {
            while (stack.isNotEmpty()) {
                if (session.isDiscarded) { out.clear(); break }
                if (nodes >= MAX_NODES || SystemClock.uptimeMillis() - t0 > BUDGET_MS || out.size >= MAX_ITEMS) { truncated = true; break }
                val (n, depth, clickAnc) = stack.removeLast()
                nodes++
                if (ScreenGuard.looksPrivateId(n.viewIdResourceName) ||
                    (browser && (ScreenGuard.looksPrivateText(n.contentDescription) || ScreenGuard.looksPrivateText(n.paneTitle)))) {
                    private = true; break
                }
                if (!n.isVisibleToUser) continue
                if (n.isPassword) { passwords++; continue } // never read a password field or anything inside it
                val clickable = if (n.isClickable || n.isLongClickable) n else clickAnc
                val b = Rect().also { n.getBoundsInScreen(it) }
                fun add(cs: CharSequence?, kind: ItemKind) {
                    val t = cs?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return
                    val k = "$t@${b.flattenToString()}"
                    if (!seen.add(k)) return
                    out += ScreenItem(out.size, t.take(600), kind, Rect(b), n, clickable)
                }
                val isControl = n.isClickable || n.isCheckable || n.isEditable
                add(n.text, if (isControl) ItemKind.CONTROL else ItemKind.TEXT)
                if (n.contentDescription != null && n.contentDescription?.toString() != n.text?.toString())
                    add(n.contentDescription, if (isControl) ItemKind.CONTROL else ItemKind.DESCRIPTION)
                if (depth < MAX_DEPTH) {
                    for (i in n.childCount - 1 downTo 0) {
                        val c = runCatching { n.getChild(i) }.getOrNull() ?: continue
                        stack.addLast(Triple(c, depth + 1, clickable))
                    }
                } else truncated = true
            }
        } catch (t: Throwable) {
            Diag.error("on-screen traversal", t)
        }
        val ms = SystemClock.uptimeMillis() - t0
        if (private) {
            out.clear()
            finish(session, pkg, Unavailable.PRIVATE_BROWSING, nodes, 0, passwords, ms)
            return
        }
        finish(session, pkg, null, nodes, out.size, passwords, ms, truncated)
        session.publish(out, truncated)
    }

    private fun finish(s: ScreenSession, pkg: String?, why: Unavailable?, nodes: Int, items: Int, passwords: Int, ms: Long, truncated: Boolean = false) {
        if (why != null) s.unavailable(why)
        val outcome = when {
            why != null -> "unavailable: ${why.label}"
            else -> "indexed $items text items from $nodes nodes in ${ms} ms" + (if (truncated) " (capped)" else "") +
                (if (passwords > 0) " · $passwords password field(s) skipped" else "")
        }
        _diag.update {
            it.copy(lastOutcome = outcome, lastNodes = nodes, lastItems = items, lastPasswordsSkipped = passwords, lastMs = ms,
                proof = if (pkg != null) it.proof + (pkg to outcome) else it.proof)
        }
        Diag.info("On-screen search: ${pkg ?: "?"} → $outcome")
    }

    internal fun held(n: Int) = _diag.update { it.copy(heldNow = n) }
    internal fun discarded() = _diag.update { it.copy(heldNow = 0, lastDiscardAt = System.currentTimeMillis()) }

    /** Record what a tapped result did, for the proof checklist (no text). */
    fun noteAction(pkg: String?, what: String) {
        if (pkg == null) return
        _diag.update { d -> d.copy(proof = d.proof + (pkg to ((d.proof[pkg]?.substringBefore(" · tapped") ?: "") + " · tapped a result → $what"))) }
    }

    fun setEnabledFlag(on: Boolean) = _diag.update { it.copy(enabled = on) }
}
