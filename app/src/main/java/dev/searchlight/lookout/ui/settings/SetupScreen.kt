package dev.searchlight.lookout.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.live.LookoutNotificationListener
import dev.searchlight.lookout.overlay.OverlayPhase
import dev.searchlight.lookout.overlay.OverlayService
import dev.searchlight.lookout.system.Diag
import kotlinx.coroutines.delay

private val Green = Color(0xFF4CD964)
private val Red = Color(0xFFFF5252)
private val Amber = Color(0xFFFFB300)
private val Grey = Color(0xFF9E9E9E)

private enum class Mark(val label: String, val color: Color) {
    OK("OK", Green), TODO("To do", Amber), FAIL("Problem", Red), UNKNOWN("Unknown", Grey), OPTIONAL("Optional", Grey)
}

private fun Context.go(i: Intent) = runCatching { startActivity(i) }.onFailure {
    Toast.makeText(this, "Couldn't open that screen", Toast.LENGTH_SHORT).show()
}

private fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Lookout diagnostics", text))
    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
}

/** Lookout's own page in accessibility settings (falls back to the list). */
internal fun Context.openServicePage() {
    val cn = ComponentName(this, OverlayService::class.java).flattenToString()
    val detail = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, cn)
    runCatching { startActivity(detail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

private fun ago(t: Long): String {
    if (t <= 0L) return "never"
    val s = (System.currentTimeMillis() - t) / 1000
    return when { s < 2 -> "just now"; s < 120 -> "${s}s ago"; s < 7200 -> "${s / 60} min ago"; else -> "${s / 3600} h ago" }
}

private fun juiceReport(): String {
    val svc = OverlayService.instance
    val slog = dev.searchlight.lookout.system.ServiceLog.entries.value.takeLast(6).joinToString("; ") { "${dev.searchlight.lookout.system.ServiceLog.fmt(it.at)} ${if (it.on) "ON" else "OFF"} (${it.source})" }
    if (svc == null) return "Service: OFF. Log: ${slog.ifEmpty { "none" }}"
    val st = svc.juiceStatus() ?: return "Service: ON. Bubble: no window — ${svc.bubbleError ?: "no error recorded"}. Log: $slog"
    val rules = st.rules.joinToString("; ") { "${it.name}=${if (it.active) "HIDING" else "ok"} (${it.detail})" }
    val trig = dev.searchlight.lookout.system.Triggers.last.value.values.joinToString("; ") { "${it.trigger.title}: ${it.saw}→${it.result ?: it.did} over ${it.over} ${ago(it.at)}" }
    val zones = svc.zoneStatus().joinToString("; ") { "${it.zone.key}: attached=${it.attached} active=${it.active} ${it.x},${it.y} ${it.w}x${it.h} off=${it.inactiveBecause}" }
    val g = OverlayService.gestures.value
    val sf = OverlayService.surface.value
    val surf = sf?.let { "${it.what} from ${it.from} ${ago(it.requestedAt)}: ${it.outcome} at ${it.anchor} drawn=${if (it.drawnAt > 0) "${it.drawnAt - it.requestedAt}ms" else "no"} closed=${it.closedBy.ifEmpty { "open" }}" } ?: "none"
    return "Service: ON. Log: $slog\nHide rules: $rules\nInsets: ${svc.insetReportsText()}\nStored: ${st.storedSide} ${st.storedY}% (${st.screen})\nTriggers: ${trig.ifEmpty { "none fired yet" }}\nLast surface: $surf\nA11y button: ${OverlayService.button.value} shortcutAssigned=${svc.shortcutAssigned()}\nZones: $zones\nTwo-finger: requested=${g.requested} touchExploration=${g.touchExploration} last=${g.lastGesture} display=${g.lastDisplay} note=${g.note}\n" +
        "Bubble: ${st.character} screen=${st.screen} display=${st.displayId} edge=${if (st.onRight) "right" else "left"} visibleW=${st.visibleW} peek=${st.peekPx} resting=${st.resting} " +
        "attached=${st.attached} type=${st.windowType} shown=${st.shown} forced=${st.forced} " +
        "hidden=${st.hiddenBecause} params=${st.x},${st.y} size=${st.size} screen=${st.screenW}x${st.screenH} (${st.screenSource}) " +
        "laidOut=${st.onScreenX},${st.onScreenY} ${st.laidOutW}x${st.laidOutH} onScreen=${st.visibleOnScreen} " +
        "drawn=${ago(st.lastDrawAt)} touch=${ago(st.lastTouchAt)} tap=${ago(st.lastTapAt)}"
}

@Composable
private fun JuiceDiagnostics(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val svc = OverlayService.instance
    val st = svc?.juiceStatus()
    if (svc == null || st == null) {
        StatusRow(null, "Bubble window", Mark.FAIL,
            if (svc == null) "The service is OFF, so there's no bubble. Re-enable it under “Lookout service” above."
            else "The bubble's window couldn't be added: ${svc.bubbleError ?: "no error recorded"}. Retrying automatically (1 s, 3 s, 10 s, 30 s); Retry overlay below tries again now.", null, null)
        return
    }
    StatusRow(null, "Character", Mark.OK,
        "${st.character} — the only bubble Lookout draws. Switching character redraws this same window; there's no second one." , null, null)
    StatusRow(null, "Window", if (st.attached) Mark.OK else Mark.FAIL,
        if (st.attached) "Attached as ${st.windowType} on display ${st.displayId} (${st.screen}); included in screenshots" else "Not attached to the screen", null, null)
    StatusRow(null, "Touch target", if (st.attached) Mark.OK else Mark.UNKNOWN,
        "Window is ${st.visibleW}×${st.laidOutH}px — exactly the visible bubble" +
            (if (st.peekPx > 0) " (${st.peekPx}px tucked past the ${if (st.onRight) "right" else "left"} edge, not touchable)" else "") +
            ". Every touch outside it goes to the app.", null, null)
    val onScreen = st.visibleOnScreen
    StatusRow(null, "Position", when (onScreen) { true -> Mark.OK; false -> Mark.FAIL; null -> Mark.UNKNOWN },
        "At ${st.onScreenX ?: "?"}, ${st.onScreenY ?: "?"} · ${st.laidOutW}×${st.laidOutH}px on a ${st.screenW}×${st.screenH} screen (${st.screenSource})" +
            if (onScreen == false) " — off-screen. Tap Reset position." else "", null, null)
    StatusRow(null, "Drawing", if (st.lastDrawAt > 0) Mark.OK else Mark.FAIL, "Last frame ${ago(st.lastDrawAt)}", null, null)
    StatusRow(null, "Visible now",
        when { st.forced -> Mark.TODO; st.shown -> Mark.OK; else -> Mark.OPTIONAL },
        when {
            st.forced -> "Forced visible for testing (hide rules ignored" + (if (st.hiddenBecause.isNotEmpty()) "; without forcing it would be hidden: ${st.hiddenBecause.joinToString("; ")}" else "") + ")"
            st.shown -> "Showing"
            else -> "Hidden for ${(System.currentTimeMillis() - st.hiddenSince) / 1000}s by: " + st.hiddenBecause.joinToString("; ") + ". While hidden it can't be tapped."
        }, null, null)
    // Every hide rule, so a stuck one is obvious: name, whether it's hiding the bubble now, the signal.
    st.rules.forEach { r ->
        StatusRow(null, "Rule: ${r.name}", if (r.active) Mark.FAIL else Mark.OK, (if (r.active) "HIDING — " else "not hiding — ") + r.detail +
            (if (r.live && r.active) " (re-checked every 2 s while it hides the bubble)" else ""), null, null)
    }
    StatusRow(null, "Full-screen / keyboard signals", Mark.UNKNOWN, svc.insetReportsText(), null, null)
    StatusRow(null, "Never-invisible checks", if (st.restAlpha >= 0.2f && st.peekPx < st.size && st.visibleOnScreen != false) Mark.OK else Mark.FAIL,
        "Opacity at rest ${(st.restAlpha.coerceIn(0.2f, 1f) * 100).toInt()}% (min 20%) · window alpha ${(st.windowAlpha * 100).toInt()}% (0 only while a rule hides it) · edge peek ${st.peekPx}px of ${st.size}px (max 60%) · on screen: ${st.visibleOnScreen ?: "unknown"}", null, null)
    StatusRow(null, "Stored position (${st.screen})", Mark.OK,
        "${st.storedSide} edge, ${st.storedY}% down — the one position used for normal display, force-show and after re-enabling. Now on the ${if (st.onRight) "right" else "left"}.", null, null)
    if (st.history.isNotEmpty()) Note("Recent show/hide:\n" + st.history.reversed().joinToString("\n") { (t, m) -> "${ago(t)}: $m" })
    StatusRow(null, "Touches", if (st.lastTouchAt > 0) Mark.OK else Mark.UNKNOWN,
        "Last touch ${ago(st.lastTouchAt)} · last tap ${ago(st.lastTapAt)}. Tap the bubble over another app, come back, and check this changed.", null, null)
    val last by dev.searchlight.lookout.system.Triggers.last.collectAsState()
    val tap = last[dev.searchlight.lookout.system.Trigger.BUBBLE]
    val failed = tap?.result?.contains("fail") == true
    StatusRow(null, "Last tap → action", when { tap == null -> Mark.UNKNOWN; failed -> Mark.FAIL; else -> Mark.OK },
        if (tap == null) "No tap on the bubble yet since the service started"
        else "${tap.saw}${tap.over?.let { " over " + dev.searchlight.lookout.LookoutApp.apps.packageLabel(it) } ?: ""}, ${ago(tap.at)} → ${tap.result ?: tap.did + " (no result recorded)"}", null, null)
    val sf by OverlayService.surface.collectAsState()
    val s = sf
    StatusRow(null, "Last search / top six", when { s == null -> Mark.UNKNOWN; s.outcome != "opened" -> Mark.FAIL; s.drawnAt == 0L && System.currentTimeMillis() - s.requestedAt > 2000 -> Mark.FAIL; else -> Mark.OK },
        if (s == null) "Nothing opened yet since the service started"
        else "${s.what} from the ${s.from}, ${ago(s.requestedAt)}: ${s.outcome}" +
            (if (s.anchor.isNotEmpty()) " at ${s.anchor}" else "") +
            (if (s.outcome == "opened") (if (s.drawnAt > 0) " · drew ${s.drawnAt - s.requestedAt} ms later" else " · window never drew") else "") +
            (if (s.closedAt > 0) " · closed by ${s.closedBy}" else " · still open"), null, null)
    Note("This screen is Lookout itself, so the rules here are the in-app ones. To test over another app: tap Force show, switch to that app and tap the bubble, then come back and read Touches.")
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ svc.forceShowJuice(120_000) }) { Text("Force show 2 min") }
        OutlinedButton({ svc.resetJuicePosition() }) { Text("Reset position") }
    }
}

/** Every summon trigger: is it set up, is it working, what it last detected, and why not if not. */
@Composable
private fun TriggerDiagnostics(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val ctx = LocalContext.current
    val svc = OverlayService.instance
    val prefs = dev.searchlight.lookout.LookoutApp.prefs
    val last by dev.searchlight.lookout.system.Triggers.last.collectAsState()
    val g by OverlayService.gestures.collectAsState()
    val btn by OverlayService.button.collectAsState()
    fun seen(t: dev.searchlight.lookout.system.Trigger) = last[t]?.let { " · last: ${it.saw}${it.over?.let { o -> " over " + dev.searchlight.lookout.LookoutApp.apps.packageLabel(o) } ?: ""}, ${ago(it.at)} → ${it.result ?: it.did}" } ?: " · nothing detected yet"

    val bubble = svc?.juiceStatus()
    StatusRow(null, dev.searchlight.lookout.system.Trigger.BUBBLE.title,
        when { svc == null -> Mark.FAIL; bubble == null || !bubble.attached -> Mark.FAIL; last[dev.searchlight.lookout.system.Trigger.BUBBLE]?.result?.contains("fail") == true -> Mark.FAIL; last[dev.searchlight.lookout.system.Trigger.BUBBLE] != null -> Mark.OK; bubble.shown -> Mark.TODO; else -> Mark.OPTIONAL },
        when {
            svc == null -> "Unavailable: the accessibility service isn't running"
            !prefs.juiceEnabled -> "Switched off in Bubble & summon"
            bubble == null || !bubble.attached -> "Unavailable: the window couldn't be added (see Overlay start-up)"
            !bubble.shown -> "Hidden right now: ${bubble.hiddenBecause.joinToString("; ")}"
            else -> "${bubble.character} · active: tap = search, ${prefs.topSixGesture.title.lowercase()} = top six, window ${prefs.tapWindowMs.toInt()} ms"
        } + seen(dev.searchlight.lookout.system.Trigger.BUBBLE), null, null)

    val zs = svc?.zoneStatus().orEmpty()
    dev.searchlight.lookout.data.TapZone.entries.forEach { z ->
        val t = when (z) { dev.searchlight.lookout.data.TapZone.BOTTOM_LEFT -> dev.searchlight.lookout.system.Trigger.ZONE_BL; dev.searchlight.lookout.data.TapZone.BOTTOM_RIGHT -> dev.searchlight.lookout.system.Trigger.ZONE_BR; else -> dev.searchlight.lookout.system.Trigger.ZONE_TOP }
        val st = zs.firstOrNull { it.zone == z }
        val on = prefs.zonesEnabled && prefs.zoneOn(z)
        if (!on) { StatusRow(null, t.title, Mark.OPTIONAL, "Off (optional)" + seen(t), null, null); return@forEach }
        StatusRow(null, t.title,
            when { st == null || !st.attached -> Mark.FAIL; last[t] != null -> Mark.OK; st.active -> Mark.TODO; else -> Mark.OPTIONAL },
            when {
                st == null || !st.attached -> "Unavailable: the zone window couldn't be added"
                System.currentTimeMillis() < st.steppedAsideUntil -> "Stepped aside for a moment (last touch wasn't the pattern)"
                !st.active -> "Paused: ${st.inactiveBecause.joinToString("; ")}"
                else -> "Active: ${prefs.zoneTaps(z).title.lowercase()} → ${prefs.zoneAction(z).title.lowercase()} · ${st.w}×${st.h}px at ${st.x},${st.y}"
            } + seen(t), null, null)
    }

    StatusRow(null, dev.searchlight.lookout.system.Trigger.TWO_FINGER.title,
        when { !g.requested -> Mark.OPTIONAL; g.lastGesture != null -> Mark.OK; !g.touchExploration -> Mark.FAIL; else -> Mark.TODO },
        when {
            svc == null -> "Unavailable: the accessibility service isn't running"
            !g.requested -> "Off (optional) — Bubble & summon › Two-finger gesture › Test for 30 s" +
                (g.lastGesture?.let { " · last delivered: $it on display ${g.lastDisplay}, ${ago(g.lastAt)}" } ?: "")
            g.lastGesture != null -> "Working: the system delivered “${g.lastGesture}” on display ${g.lastDisplay}, ${ago(g.lastAt)}" + (if (g.testing) " (test running)" else "")
            else -> (if (g.testing) "Test running: " else "") + g.note
        } + seen(dev.searchlight.lookout.system.Trigger.TWO_FINGER), null, null)

    StatusRow(null, dev.searchlight.lookout.system.Trigger.A11Y_BUTTON.title,
        when (btn) { OverlayService.ButtonState.OFF -> Mark.OPTIONAL; OverlayService.ButtonState.CLAIMED_AVAILABLE -> Mark.OK; OverlayService.ButtonState.CLAIMED_HIDDEN -> Mark.TODO; else -> Mark.FAIL },
        when (btn) {
            OverlayService.ButtonState.OFF -> "Off (optional) — Lookout doesn't use the system button"
            OverlayService.ButtonState.CLAIMED_AVAILABLE -> "On and shown — tapping it opens search at the bubble"
            OverlayService.ButtonState.CLAIMED_HIDDEN -> "On, but the system isn't showing it"
            else -> "On, but not claimed: the service isn't running"
        } + seen(dev.searchlight.lookout.system.Trigger.A11Y_BUTTON), null, null)
    StatusRow(null, dev.searchlight.lookout.system.Trigger.QS_TILE.title, if (last[dev.searchlight.lookout.system.Trigger.QS_TILE] != null) Mark.OK else Mark.TODO,
        "Add “Search” from the Quick Settings edit panel" + seen(dev.searchlight.lookout.system.Trigger.QS_TILE), null, null)
    val rm = ctx.getSystemService(android.app.role.RoleManager::class.java)
    val isAssistant = runCatching { rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)
    StatusRow(null, dev.searchlight.lookout.system.Trigger.ASSIST.title, if (isAssistant) Mark.OK else Mark.OPTIONAL,
        (if (isAssistant) "Lookout is the default digital assistant" else "Optional: make Lookout the default digital assistant app") + seen(dev.searchlight.lookout.system.Trigger.ASSIST), null, null)
}

/** On-screen search: is it reading, what did it do last, and proof per kind of app. Never shows screen text. */
@Composable
private fun ScreenSearchDiagnostics(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val ctx = LocalContext.current
    val d by dev.searchlight.lookout.screen.ScreenReader.diag.collectAsState()
    val prefs = dev.searchlight.lookout.LookoutApp.prefs
    val on = prefs.screenSearch
    StatusRow(null, "Setting", if (on) Mark.OK else Mark.OPTIONAL,
        if (on) "On — the app underneath is read when you open search" else "Off — nothing on screen is read", null, null)
    StatusRow(null, "Screen reads", if (!on && d.reads == 0) Mark.OK else if (on) Mark.OK else Mark.OPTIONAL,
        "${d.reads} read(s) since the service started · ${d.skippedWhileOff} search open(s) with the setting off, each skipped with zero reading", null, null)
    StatusRow(null, "Held in memory now", if (d.heldNow == 0) Mark.OK else Mark.TODO,
        if (d.heldNow == 0) "Nothing — last discarded ${ago(d.lastDiscardAt)}" else "${d.heldNow} items (search is open; discarded when it closes)", null, null)
    StatusRow(null, "Last read", if (d.lastAt == 0L) Mark.TODO else Mark.OK,
        if (d.lastAt == 0L) "None yet" else "${ago(d.lastAt)} · ${d.lastPkg?.let { dev.searchlight.lookout.LookoutApp.apps.packageLabel(it) } ?: "?"} · ${d.lastOutcome}", null, null)
    val apps = dev.searchlight.lookout.LookoutApp.apps
    val proof = dev.searchlight.lookout.overlay.OverlayProof
    val sms = runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull()
    val messaging = setOfNotNull(sms, "com.whatsapp", "org.telegram.messenger", "com.facebook.orca", "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging", "com.discord", "com.instagram.android", "com.snapchat.android")
    val kinds = listOf<Pair<String, (String) -> Boolean>>(
        "Browser article" to { p -> proof.isBrowser(ctx, p) },
        "Messaging app" to { p -> p in messaging },
        "Settings screen" to { p -> p == "com.android.settings" || p.endsWith(".settings") },
        "Excluded app" to { p -> dev.searchlight.lookout.screen.ScreenGuard.excluded(ctx, p).let { it != null && it != dev.searchlight.lookout.screen.Unavailable.LOOKOUT && it != dev.searchlight.lookout.screen.Unavailable.SYSTEM_UI } },
    )
    Note("Open search over each of these, search a word you can see, tap the match, and come back. Rows show counts and what happened — never the text. Do it on the inner and the cover screen.")
    kinds.forEach { (name, match) ->
        val hits = d.proof.filterKeys(match)
        val done = hits.values.any { "tapped" in it || "unavailable" in it }
        StatusRow(null, name, when { done -> Mark.OK; hits.isNotEmpty() -> Mark.TODO; else -> Mark.TODO },
            if (hits.isEmpty()) "Not tried yet" else hits.entries.joinToString(" · ") { (p, o) -> apps.packageLabel(p) + ": " + o }, null, null)
    }
    StatusRow(null, "Password fields", if (d.lastPasswordsSkipped > 0) Mark.OK else Mark.TODO,
        if (d.lastPasswordsSkipped > 0) "Last read skipped ${d.lastPasswordsSkipped} password field(s) — their content was never read"
        else "Open search over a sign-in screen: this should show the password field was skipped", null, null)
}

/** Proof the bubble's taps were detected over the four app kinds the request names. */
@Composable
private fun BubbleProof(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val ctx = LocalContext.current
    val seen by dev.searchlight.lookout.system.Triggers.seenOver.collectAsState()
    val apps = dev.searchlight.lookout.LookoutApp.apps
    val sms = runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull()
    val messaging = setOfNotNull(sms, "com.whatsapp", "org.telegram.messenger", "com.facebook.orca", "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging", "com.discord", "com.instagram.android", "com.snapchat.android")
    val proof = dev.searchlight.lookout.overlay.OverlayProof
    val kinds = listOf<Pair<String, (String) -> Boolean>>(
        "YouTube" to { p -> p == proof.YOUTUBE },
        "Browser" to { p -> proof.isBrowser(ctx, p) },
        "Messaging app" to { p -> p in messaging },
        "Game" to { p -> apps.isGame(p) },
    )
    Note("Tap the bubble over each of these — once, then with your top-six tap pattern — and come back. Each row lists the tap patterns Lookout detected while that app was in front. (Full-screen video and games hide the bubble by default; exit full screen, or switch that auto-hide off, to test there.)")
    kinds.forEach { (name, match) ->
        val hits = seen.filterKeys(match)
        val pats = hits.values.flatten().toSet()
        val mark = when { pats.contains("single tap") && pats.any { it != "single tap" } -> Mark.OK; pats.isNotEmpty() -> Mark.TODO; else -> Mark.TODO }
        StatusRow(null, name, mark,
            if (hits.isEmpty()) "No taps seen over one yet"
            else hits.entries.joinToString(" · ") { (p, s) -> apps.packageLabel(p) + ": " + s.joinToString(", ") }, null, null)
    }
}

@Composable
private fun ProofSection(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val ctx = LocalContext.current
    val proof = dev.searchlight.lookout.overlay.OverlayProof
    val entries by proof.entries.collectAsState()
    val media by proof.mediaPkgs.collectAsState()
    val fmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()) }
    Note("Each time another app comes to the front, Lookout makes the island draw a frame and records whether it really appeared over that app, above the status bar, on that screen. To prove it: open YouTube, your music app and your browser, on the inner screen and then on the cover screen, and come back here.")
    val musicName = media.firstOrNull { it != proof.YOUTUBE }?.let { dev.searchlight.lookout.LookoutApp.apps.packageLabel(it) } ?: "Music app"
    val targets = listOf(
        Triple("YouTube", { p: String -> p == proof.YOUTUBE }, dev.searchlight.lookout.data.ScreenKind.INNER),
        Triple("YouTube", { p: String -> p == proof.YOUTUBE }, dev.searchlight.lookout.data.ScreenKind.COVER),
        Triple(musicName, { p: String -> p in media && p != proof.YOUTUBE }, dev.searchlight.lookout.data.ScreenKind.INNER),
        Triple(musicName, { p: String -> p in media && p != proof.YOUTUBE }, dev.searchlight.lookout.data.ScreenKind.COVER),
        Triple("Browser", { p: String -> proof.isBrowser(ctx, p) }, dev.searchlight.lookout.data.ScreenKind.INNER),
        Triple("Browser", { p: String -> proof.isBrowser(ctx, p) }, dev.searchlight.lookout.data.ScreenKind.COVER),
    )
    @Suppress("UNUSED_EXPRESSION") entries
    targets.forEach { (name, match, screen) ->
        val e = proof.best(match, screen)
        val mark = when (e?.result) {
            dev.searchlight.lookout.overlay.OverlayProof.Result.PROVEN -> Mark.OK
            dev.searchlight.lookout.overlay.OverlayProof.Result.FAILED -> Mark.FAIL
            dev.searchlight.lookout.overlay.OverlayProof.Result.HIDDEN_BY_RULE -> Mark.OPTIONAL
            null -> Mark.TODO
        }
        val detail = when (e) {
            null -> if (name == "Music app") "Play something in your music app first, then open it" else "Not checked yet — open it on the ${screen.title.lowercase()}"
            else -> "${fmt.format(java.util.Date(e.at))} · display ${e.displayId} ${e.screenW}×${e.screenH} · ${e.detail}"
        }
        StatusRow(null, "$name · ${screen.title}", mark, detail, null, null)
    }
    val ls = dev.searchlight.lookout.live.LiveStore
    Text("Notification queue: ${if (ls.listenerConnected.value) "listener connected" else "listener NOT connected"} · ${ls.peeks.value.size} queued from the shade" +
        (ls.lastCancel?.let { " · last dismiss: $it" } ?: " · nothing dismissed yet"),
        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    if (entries.isNotEmpty()) {
        Text("Recent checks", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
        entries.take(6).forEach { e ->
            Text("${fmt.format(java.util.Date(e.at))}  ${e.result.name.lowercase().replace('_', ' ')} · ${e.app} · ${e.screen.title}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
    Text("Displays: " + proof.displays(ctx), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ ctx.copy(proof.report(ctx)) }) { Text("Copy proof") }
        OutlinedButton({ proof.clear() }) { Text("Clear") }
    }
}

/** Number of required steps not yet done (for the Home badge). */
fun setupIssues(ctx: Context): Int {
    var n = 0
    if (!(SetupProbe.a11yEnabledInSettings(ctx) && OverlayService.instance != null)) n++
    if (!SetupProbe.overlayPermission(ctx)) n++
    if (!Status.listener(ctx)) n++
    return n
}

@Composable
fun SetupScreen() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val phase by OverlayService.phase.collectAsState()
    val button by OverlayService.button.collectAsState()
    val steps by Diag.steps.collectAsState()
    val log by Diag.log.collectAsState()
    @Suppress("UNUSED_EXPRESSION") tick

    val (restricted, restrictedDetail) = SetupProbe.restrictedSettings(ctx)
    val enabled = SetupProbe.a11yEnabledInSettings(ctx)
    val running = OverlayService.instance != null
    val crash = Diag.lastCrash()
    val overlayPerm = SetupProbe.overlayPermission(ctx)
    val listener = Status.listener(ctx)
    val battery = SetupProbe.batteryUnrestricted(ctx)
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    Note("Status refreshes every second. Work top to bottom; the first step that isn't OK is the one that's failing.")

    SectionTitle("Lookout service")
    Card {
        val slog by dev.searchlight.lookout.system.ServiceLog.entries.collectAsState()
        val since = slog.lastOrNull()
        StatusRow(null, if (running) "Service is ON" else "Service is OFF", if (running) Mark.OK else Mark.FAIL,
            when {
                running -> "Running" + (since?.takeIf { it.on }?.let { " since ${dev.searchlight.lookout.system.ServiceLog.fmt(it.at)}" } ?: "") + ". The owl is drawn by this service."
                enabled -> "Switched on in Android's settings but not running (crashed or not bound yet) — the owl can't show. See “Last crash” below."
                else -> "Switched off — the owl can't show while it's off" + (since?.takeIf { !it.on }?.let { ". Turned off ${dev.searchlight.lookout.system.ServiceLog.fmt(it.at)}: ${it.source}" } ?: "")
            }, if (running) null else "Re-enable") { ctx.openServicePage() }
        Note("Android's floating accessibility button (and the volume-key shortcut) switch this service on and off. It isn't a search button: tapping the owl is. If the owl vanished after you pressed the floating button, the service was switched off — re-enable it above.")
        if (slog.isEmpty()) Note("No on/off changes recorded yet.")
        else Note(slog.takeLast(8).reversed().joinToString("\n") { "${dev.searchlight.lookout.system.ServiceLog.fmt(it.at)} — ${if (it.on) "ON" else "OFF"}: ${it.source}" })
    }

    Card {
        StatusRow(1, "Restricted settings",
            when (restricted) { SetupProbe.Tri.YES -> Mark.OK; SetupProbe.Tri.NO -> Mark.FAIL; else -> Mark.UNKNOWN },
            restrictedDetail, "Open App info") { ctx.go(appInfo) }

        val a11yMark = when {
            enabled && running && phase == OverlayPhase.RUNNING -> Mark.OK
            enabled && running -> Mark.TODO
            enabled && !running -> Mark.FAIL
            crash != null -> Mark.FAIL
            else -> Mark.TODO
        }
        val a11yDetail = when {
            enabled && running -> "Enabled and running · overlay: ${phaseText(phase)}"
            enabled && !running -> "Enabled in Settings but the service isn't running — it crashed or Android hasn't bound it yet. Check “Last crash” below."
            crash != null -> "Off. Lookout crashed recently, which makes Android switch the service off — see “Last crash” below, then turn it on again."
            else -> "Off. Settings › Accessibility › Installed apps › Lookout overlay"
        }
        StatusRow(2, "Accessibility service", a11yMark, a11yDetail, "Accessibility settings") {
            ctx.go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        StatusRow(3, "Display over other apps", if (overlayPerm) Mark.OK else Mark.TODO,
            if (overlayPerm) "Granted" else "Needed before Lookout draws the island and the bubble. The overlay waits here until it's granted.",
            "Grant") {
            ctx.go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        }

        StatusRow(4, "Notification access", if (listener) Mark.OK else Mark.TODO,
            if (listener) "Granted" else "For music, calls, timers and notification peeks",
            "Grant") {
            ctx.go(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(ctx, LookoutNotificationListener::class.java).flattenToString()))
        }

        StatusRow(5, "Battery: unrestricted", if (battery) Mark.OK else Mark.OPTIONAL,
            if (battery) "Android won't stop Lookout in the background" else "Recommended on Motorola: App info › App battery usage › Unrestricted",
            "Open App info") { ctx.go(appInfo) }

        val assigned = OverlayService.instance?.shortcutAssigned()
        val (btnMark, btnDetail) = when {
            !running -> Mark.UNKNOWN to "Checked once the service is running."
            button == OverlayService.ButtonState.OFF && assigned == true -> Mark.TODO to "Lookout doesn't use it, but Android still has Lookout assigned to its accessibility shortcut, so it draws a floating button with Lookout's icon (Android leaves it out of screenshots). Open the service page and switch off “Lookout shortcut” to remove it."
            button == OverlayService.ButtonState.OFF -> Mark.OK to "Off — Lookout doesn't use the system accessibility button" + (if (assigned == null) " (couldn't read whether Android still shows a shortcut button for Lookout; if you see one, switch off “Lookout shortcut” on the service page)" else ", and no shortcut button is assigned to Lookout.")
            button == OverlayService.ButtonState.CLAIMED_AVAILABLE -> Mark.OK to "On (Bubble & summon › Other ways to summon). Android reports the button as available; tapping it opens search at the bubble."
            button == OverlayService.ButtonState.CLAIMED_HIDDEN -> Mark.OPTIONAL to "On, but Android reports no accessibility button for Lookout right now."
            else -> Mark.TODO to "On, but not claimed yet — tap Retry overlay below, or turn the service off and on."
        }
        StatusRow(6, "Accessibility button", btnMark, btnDetail, "Open service page") { ctx.openServicePage() }
    }

    SectionTitle("Island over other apps — proof")
    Card { ProofSection(tick) }

    SectionTitle("Summon triggers on this phone")
    Card { TriggerDiagnostics(tick) }
    SectionTitle("Bubble over other apps — proof")
    Card { BubbleProof(tick) }
    SectionTitle("On-screen search")
    Card { ScreenSearchDiagnostics(tick) }
    SectionTitle("Bubble window (live)")
    Card { JuiceDiagnostics(tick) }

    SectionTitle("Overlay start-up")
    Card {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Phase: ${phaseText(phase)}", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val svc = OverlayService.instance
            if (svc != null) FilledTonalButton({ svc.retryOverlays() }) { Text("Retry overlay") }
        }
        if (phase == OverlayPhase.SAFE_MODE) {
            Note("Safe mode: Lookout crashed within seconds of drawing its overlay last time, so it kept the service on without drawing. Read “Last crash”, then tap Retry overlay.")
        }
        if (steps.isEmpty()) Note(if (running) "No steps recorded yet." else "The service hasn't started in this app session.")
        Diag.Step.entries.forEach { s ->
            val st = steps[s] ?: return@forEach
            val mark = when (st.state) {
                Diag.State.OK -> Mark.OK
                Diag.State.FAILED -> Mark.FAIL
                Diag.State.WAITING, Diag.State.PENDING -> Mark.TODO
                Diag.State.SKIPPED -> Mark.UNKNOWN
            }
            StatusRow(null, s.title, mark, st.detail.ifEmpty { st.state.name.lowercase() }, null, null)
        }
    }

    if (crash != null) {
        SectionTitle("Last crash")
        Card {
            Text(crash.lines().drop(1).take(28).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ ctx.copy(crash) }) { Text("Copy") }
                OutlinedButton({ Diag.clearCrash(); tick++ }) { Text("Clear") }
            }
        }
    }

    SectionTitle("Diagnostic log")
    Card {
        Text(log.takeLast(40).joinToString("\n").ifEmpty { "(empty)" }, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ ctx.copy(Diag.report() + "\n\n" + juiceReport() + "\n\n" + dev.searchlight.lookout.overlay.OverlayProof.report(ctx)) }) { Text("Copy full report") }
            OutlinedButton({ Diag.clearLog() }) { Text("Clear log") }
        }
    }
    Note("The report stays on this phone unless you paste it somewhere yourself.")
}

private fun phaseText(p: OverlayPhase) = when (p) {
    OverlayPhase.STARTING -> "starting"
    OverlayPhase.WAITING_FOR_PERMISSION -> "waiting for “Display over other apps”"
    OverlayPhase.RUNNING -> "running"
    OverlayPhase.SAFE_MODE -> "safe mode (not drawing)"
    OverlayPhase.FAILED -> "failed — see steps"
}

@Composable
private fun StatusRow(n: Int?, title: String, mark: Mark, detail: String, action: String?, onAction: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(26.dp).clip(CircleShape).background(mark.color.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Text(n?.toString() ?: "•", color = mark.color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(mark.label, color = mark.color, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(mark.color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp))
            }
            Text(detail, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null && onAction != null && mark != Mark.OK) {
                OutlinedButton(onAction, Modifier.padding(top = 6.dp)) { Text(action) }
            }
        }
    }
}
