package dev.searchlight.lookout.overlay

import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.ScreenKind
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.system.Diag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device evidence that the island really draws over other apps.
 *
 * Each time another app comes to the front, Lookout waits for it to settle, forces the island
 * window to redraw, and records — for that app and that screen — whether the window is attached,
 * is the accessibility-overlay type (layered above the status bar), sits on screen, and actually
 * produced a frame while that app was in front. Nothing about the other app's content is read:
 * only its package name, which the service already gets from window-state events.
 */
object OverlayProof {
    enum class Result { PROVEN, HIDDEN_BY_RULE, FAILED }

    data class Entry(
        val at: Long,
        val pkg: String,
        val app: String,
        val screen: ScreenKind,
        val displayId: Int,
        val screenW: Int, val screenH: Int,
        val result: Result,
        val detail: String,
    )

    const val YOUTUBE = "com.google.android.youtube"

    private var browsers: Set<String>? = null
    /** Apps that open web links: "your browser" for the checklist. */
    fun isBrowser(ctx: android.content.Context, pkg: String): Boolean {
        val b = browsers ?: runCatching {
            ctx.packageManager.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))
                    .addCategory(android.content.Intent.CATEGORY_BROWSABLE),
                android.content.pm.PackageManager.MATCH_ALL,
            ).map { it.activityInfo.packageName }.filter { it != YOUTUBE }.toSet()
        }.getOrDefault(emptySet()).also { browsers = it }
        return pkg in b
    }

    val entries = MutableStateFlow<List<Entry>>(emptyList())
    /** Packages seen owning a media session: "your music app" for the checklist. */
    val mediaPkgs = MutableStateFlow<Set<String>>(emptySet())

    private var seq = 0

    fun noteMedia(pkg: String?) {
        if (pkg != null && pkg !in mediaPkgs.value) mediaPkgs.update { it + pkg }
    }

    fun onForeground(svc: OverlayService, pkg: String) {
        val mine = ++seq
        svc.scope.launch {
            delay(1500)                  // let the app's window settle (and go full-screen if it does)
            if (mine != seq) return@launch // the user already moved on
            check(svc, pkg)
        }
    }

    /** Re-check whatever is in front now (after a fold/unfold or from Setup). */
    fun recheck(svc: OverlayService) {
        val pkg = svc.env.value.foregroundPkg ?: return
        onForeground(svc, pkg)
    }

    private suspend fun check(svc: OverlayService, pkg: String) {
        noteMedia(LiveStore.media.value?.pkg)
        val e = svc.env.value
        val before = System.currentTimeMillis()
        svc.pokeIsland()
        delay(400)
        val st = svc.islandStatus()
        val reason: Pair<Result, String> = when {
            st == null -> Result.FAILED to "island window not created (see Overlay start-up)"
            !st.attached -> Result.FAILED to "island window not attached to the screen"
            !st.aboveStatusBar -> Result.FAILED to "window type ${typeName(st.windowType)} — that sits BELOW the status bar (accessibility overlay was refused)"
            !st.shown -> Result.HIDDEN_BY_RULE to "attached and above the status bar, hidden by a rule: ${hideReason(svc)}"
            st.onScreenY == null || st.onScreenY < -st.h || st.onScreenY > e.bounds.height() ||
                (st.onScreenX ?: 0) > e.bounds.width() || (st.onScreenX ?: 0) + st.w < 0 ->
                Result.FAILED to "window is off-screen at ${st.onScreenX},${st.onScreenY}"
            st.lastDrawAt < before -> Result.FAILED to "window attached but produced no frame"
            else -> Result.PROVEN to "drew a frame at y=${st.onScreenY} as ${typeName(st.windowType)} (above status bar), view=${st.view.name.lowercase()}, touch area ${st.w}×${st.h} px (the island only)"
        }
        val entry = Entry(System.currentTimeMillis(), pkg, LookoutApp.apps.packageLabel(pkg), e.screen, e.displayId,
            e.bounds.width(), e.bounds.height(), reason.first, reason.second)
        entries.update { (listOf(entry) + it).take(60) }
        Diag.info("Proof ${entry.result}: ${entry.app} on ${entry.screen.title} (display ${entry.displayId}, ${entry.screenW}×${entry.screenH}) — ${entry.detail}")
    }

    private fun hideReason(svc: OverlayService): String {
        val e = svc.env.value
        val p = LookoutApp.prefs
        return buildList {
            if (!p.pillEnabled) add("island switched off")
            if (e.paused) add("paused")
            if (e.locked) add("locked")
            if (e.searchOpen) add("search open")
            if (e.landscape && p.hidePillLandscape) add("landscape")
            if (p.hideFullscreen && !e.statusBarVisible) add("full-screen")
            if (p.hideKeyboard && e.imeVisible) add("keyboard up")
            if (p.hideGames && LookoutApp.apps.isGame(e.foregroundPkg)) add("game")
            if (e.foregroundPkg in p.hiddenPkgs) add("hidden over this app")
        }.joinToString(", ").ifEmpty { "unknown" }
    }

    fun typeName(t: Int) = when (t) {
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY -> "accessibility overlay"
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY -> "app overlay"
        else -> t.toString()
    }

    /** Best result per (app, screen). */
    fun best(pkgMatch: (String) -> Boolean, screen: ScreenKind): Entry? =
        entries.value.filter { pkgMatch(it.pkg) && it.screen == screen }
            .minByOrNull { it.result.ordinal }

    fun displays(ctx: android.content.Context): String = runCatching {
        ctx.getSystemService(DisplayManager::class.java).displays.joinToString("; ") { d ->
            @Suppress("DEPRECATION") val dm = android.util.DisplayMetrics().also { d.getRealMetrics(it) }
            val state = when (d.state) { Display.STATE_ON -> "on"; Display.STATE_OFF -> "off"; else -> "state ${d.state}" }
            "#${d.displayId} ${d.name} ${dm.widthPixels}×${dm.heightPixels} $state"
        }
    }.getOrDefault("?")

    fun report(ctx: android.content.Context): String {
        val f = SimpleDateFormat("HH:mm:ss", Locale.US)
        return buildString {
            appendLine("Lookout over-other-apps proof")
            appendLine("Displays: ${displays(ctx)}")
            entries.value.forEach { e ->
                appendLine("${f.format(Date(e.at))} ${e.result} ${e.app} (${e.pkg}) · ${e.screen.title} · display ${e.displayId} ${e.screenW}×${e.screenH} · ${e.detail}")
            }
        }
    }

    fun clear() { entries.value = emptyList() }
}
