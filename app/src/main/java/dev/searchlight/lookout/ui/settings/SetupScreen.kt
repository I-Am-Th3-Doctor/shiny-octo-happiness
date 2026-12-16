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
private fun Context.openServicePage() {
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
    val st = OverlayService.instance?.juiceStatus() ?: return "Juice: no window"
    return "Juice: attached=${st.attached} type=${st.windowType} shown=${st.shown} forced=${st.forced} " +
        "hidden=${st.hiddenBecause} params=${st.x},${st.y} size=${st.size} screen=${st.screenW}x${st.screenH} (${st.screenSource}) " +
        "laidOut=${st.onScreenX},${st.onScreenY} ${st.laidOutW}x${st.laidOutH} onScreen=${st.visibleOnScreen} " +
        "drawn=${ago(st.lastDrawAt)} touch=${ago(st.lastTouchAt)} tap=${ago(st.lastTapAt)}"
}

@Composable
private fun JuiceDiagnostics(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val svc = OverlayService.instance
    val st = svc?.juiceStatus()
    if (svc == null || st == null) {
        StatusRow(null, "Juice window", Mark.FAIL,
            if (svc == null) "The service isn't running." else "Juice's window wasn't created — see “Overlay start-up” below.", null, null)
        return
    }
    StatusRow(null, "Window", if (st.attached) Mark.OK else Mark.FAIL,
        if (st.attached) "Attached as ${st.windowType}" else "Not attached to the screen", null, null)
    val onScreen = st.visibleOnScreen
    StatusRow(null, "Position", when (onScreen) { true -> Mark.OK; false -> Mark.FAIL; null -> Mark.UNKNOWN },
        "At ${st.onScreenX ?: "?"}, ${st.onScreenY ?: "?"} · ${st.laidOutW}×${st.laidOutH}px on a ${st.screenW}×${st.screenH} screen (${st.screenSource})" +
            if (onScreen == false) " — off-screen. Tap Reset position." else "", null, null)
    StatusRow(null, "Drawing", if (st.lastDrawAt > 0) Mark.OK else Mark.FAIL, "Last frame ${ago(st.lastDrawAt)}", null, null)
    StatusRow(null, "Visible now",
        when { st.forced -> Mark.TODO; st.shown -> Mark.OK; else -> Mark.OPTIONAL },
        when {
            st.forced -> "Forced visible for testing (hide rules ignored)"
            st.shown -> "Showing"
            else -> "Hidden by a rule: " + st.hiddenBecause.joinToString("; ") + ". While hidden he can't be tapped."
        }, null, null)
    StatusRow(null, "Touches", if (st.lastTouchAt > 0) Mark.OK else Mark.UNKNOWN,
        "Last touch ${ago(st.lastTouchAt)} · last tap ${ago(st.lastTapAt)}. Tap Juice over another app, come back, and check this changed.", null, null)
    Note("This screen is Lookout itself, so the rules here are the in-app ones. To test over another app: tap Force show, switch to that app and tap Juice, then come back and read Touches.")
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ svc.forceShowJuice(120_000) }) { Text("Force show 2 min") }
        OutlinedButton({ svc.resetJuicePosition() }) { Text("Reset position") }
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
            if (overlayPerm) "Granted" else "Needed before Lookout draws the pill and Juice. The overlay waits here until it's granted.",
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

        val (btnMark, btnDetail) = when {
            !running -> Mark.UNKNOWN to "Claimed once the service is running."
            button == OverlayService.ButtonState.CLAIMED_AVAILABLE -> Mark.OK to "Claimed. Android reports the accessibility button as available, so tapping it should open search."
            button == OverlayService.ButtonState.CLAIMED_HIDDEN -> Mark.OPTIONAL to "Claimed, but Android reports no accessibility button for Lookout right now. Optional — Juice and the pill open search anyway."
            else -> Mark.TODO to "Not claimed yet — tap Retry overlay below, or turn the service off and on."
        }
        StatusRow(6, "Accessibility button", btnMark, btnDetail, "Open service page") { ctx.openServicePage() }
    }

    SectionTitle("System button vs. service switch")
    Card {
        Note("• System accessibility button = opens search once Lookout has claimed it (row 6). This is the navigation-area button. Android's floating shortcut may still just switch the service on and off, depending on how the shortcut is set up. Lookout can't change that.\n" +
            "• Turning the service on or off lives in Settings › Accessibility › Installed apps › Lookout overlay.\n" +
            "• Juice is the main way to open search over other apps. He's a separate tap target and starts on the left edge, clear of the floating button on the right.")
    }

    SectionTitle("Island over other apps — proof")
    Card { ProofSection(tick) }

    SectionTitle("Juice (live)")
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
