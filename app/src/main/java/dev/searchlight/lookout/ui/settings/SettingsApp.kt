package dev.searchlight.lookout.ui.settings

import androidx.compose.foundation.background
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.searchlight.lookout.BuildConfig
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.SummonActivity
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.Attire
import dev.searchlight.lookout.data.LiveKind
import dev.searchlight.lookout.data.ScreenKind
import dev.searchlight.lookout.data.TapGesture
import dev.searchlight.lookout.data.SourceKind
import dev.searchlight.lookout.data.ThemeMode
import dev.searchlight.lookout.data.WeatherMode
import dev.searchlight.lookout.data.observe
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.LookoutNotificationListener
import dev.searchlight.lookout.live.PillEvent
import dev.searchlight.lookout.overlay.UiFlags
import dev.searchlight.lookout.system.PauseTileService
import dev.searchlight.lookout.ui.Juice
import dev.searchlight.lookout.ui.JuiceLook
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

private enum class Screen(val title: String) {
    HOME("Lookout"), SETUP("Setup & diagnostics"), SOURCES("Search sources"), PILL("Pill"), JUICE("Juice"), PRIVACY("Privacy receipt"), BACKUP("Backup & restore")
}

@Composable
fun SettingsApp() {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    BackHandler(screen != Screen.HOME) { screen = Screen.HOME }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(screen.title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (screen != Screen.HOME) IconButton({ screen = Screen.HOME }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen",
            modifier = Modifier.padding(pad)) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                when (s) {
                    Screen.HOME -> Home(tick) { screen = it }
                    Screen.SETUP -> SetupScreen()
                    Screen.SOURCES -> Sources(tick)
                    Screen.PILL -> PillSettings()
                    Screen.JUICE -> JuiceSettings()
                    Screen.PRIVACY -> Privacy(tick)
                    Screen.BACKUP -> Backup()
                }
            }
        }
    }
}

private fun Context.open(i: Intent) = runCatching { startActivity(i) }.onFailure {
    Toast.makeText(this, "Couldn't open that screen", Toast.LENGTH_SHORT).show()
}

private fun Context.appInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
private fun Context.a11ySettings() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
private fun Context.listenerSettings() = open(
    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, LookoutNotificationListener::class.java).flattenToString())
)
private fun Context.assistantSettings() = open(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))

@Composable
private fun Home(tick: Int, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val prefs = LookoutApp.prefs
    prefs.observe()
    @Suppress("UNUSED_EXPRESSION") tick
    val overlay = Status.overlay(ctx)
    val listener = Status.listener(ctx)
    val assistant = Status.assistant(ctx)

    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Juice(JuiceLook(glow = true, facingLeft = false), Modifier.size(120.dp))
        Text(
            when {
                !overlay -> "Almost ready — finish setup below"
                prefs.isPaused -> "Paused until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(prefs.pausedUntil))
                else -> "Watching out for you"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
        )
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ SummonActivity.summon(ctx) }) {
                Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(8.dp)); Text("Try search")
            }
            FilledTonalButton({
                if (prefs.isPaused) prefs.resume() else prefs.pauseOneHour()
                PauseTileService.refresh(ctx)
            }) {
                Icon(if (prefs.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null)
                Spacer(Modifier.width(8.dp))
                Text(if (prefs.isPaused) "Resume" else "Pause 1 hour")
            }
        }
    }

    val issues = setupIssues(ctx)
    val crashed = dev.searchlight.lookout.system.Diag.lastCrash() != null
    SectionTitle("Setup")
    Card {
        NavRow("Setup & diagnostics",
            when {
                crashed -> "A crash was recorded — tap to see what failed"
                issues > 0 -> "Live status of each step: restricted settings, accessibility, overlay, notifications"
                else -> "Everything's on. Status and logs live here."
            },
            Icons.Rounded.Accessibility,
            trailing = when { crashed -> "Crash"; issues > 0 -> "$issues to do"; else -> "All good" }) { go(Screen.SETUP) }
        if (!assistant) SetupRow(Icons.Rounded.Mic, "Default assistant (optional)", "Hold power to open Lookout", false) { ctx.assistantSettings() }
    }

    SectionTitle("Settings")
    Card {
        NavRow("Search sources", "Apps, contacts, calendar, settings, switches…", Icons.Rounded.Search) { go(Screen.SOURCES) }
        NavRow("Pill", "Camera alignment, themes, live activities", Icons.Rounded.SmartButton) { go(Screen.PILL) }
        NavRow("Juice", "Edge, size, attire, hide rules", Icons.Rounded.Face) { go(Screen.JUICE) }
        NavRow("Privacy receipt", "Every permission, why, and its state", Icons.Rounded.Shield) { go(Screen.PRIVACY) }
        NavRow("Backup & restore", "Settings and learned corrections, to a local file", Icons.Rounded.Backup) { go(Screen.BACKUP) }
    }
    Card {
        ToggleRow("Haptics", "Taps on open, close and launch", prefs.haptics, icon = Icons.Rounded.Vibration) { prefs.haptics = it }
    }
    Note("Quick Settings: add the “Lookout search” and “Pause Lookout” tiles from the tile editor.")
    Note("Lookout ${BuildConfig.VERSION_NAME} · no internet permission · nothing leaves this phone")
}

@Composable
private fun SetupRow(icon: ImageVector, title: String, subtitle: String, done: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(title, fontSize = 15.sp)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (done) Text("On", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        else FilledTonalButton(onClick, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Enable") }
    }
}

// ---------------------------------------------------------------- Sources

@Composable
private fun Sources(tick: Int) {
    val ctx = LocalContext.current
    val prefs = LookoutApp.prefs
    prefs.observe()
    @Suppress("UNUSED_EXPRESSION") tick
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Card {
        SourceKind.entries.forEach { s ->
            val perm = when (s) {
                SourceKind.CONTACTS -> Manifest.permission.READ_CONTACTS
                SourceKind.CALENDAR -> Manifest.permission.READ_CALENDAR
                else -> null
            }
            val sub = if (perm != null && !Status.granted(ctx, perm)) "${s.subtitle}\nAccess is asked the first time you search it" else s.subtitle
            ToggleRow(s.title, sub, prefs.source(s)) { prefs.setSource(s, it) }
            if (perm != null && prefs.source(s) && !Status.granted(ctx, perm)) {
                Row(Modifier.padding(start = 20.dp, bottom = 8.dp)) { TextButton({ ask.launch(perm) }) { Text("Grant now") } }
            }
        }
    }
    SectionTitle("Contacts")
    Card {
        val call = Status.granted(ctx, Manifest.permission.CALL_PHONE)
        NavRow("Call button", if (call) "Calls immediately when you tap the call button" else "Not granted: the call button opens the dialer with the number filled in",
            Icons.Rounded.Call, if (call) "Granted" else "Grant") {
            if (!call) ask.launch(Manifest.permission.CALL_PHONE) else ctx.appInfo()
        }
    }
    SectionTitle("Learning")
    Card {
        val n = prefs.corrections.size
        Note("When a typo needs fixing (“instgram”) and you tap the right app, Lookout remembers it so that query goes straight to that app next time. $n learned so far.")
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            OutlinedButton({ prefs.clearCorrections(); Toast.makeText(ctx, "Forgot learned corrections", Toast.LENGTH_SHORT).show() }, enabled = n > 0) {
                Text("Forget learned corrections")
            }
        }
    }
    SectionTitle("Commands")
    Note("/c — all apps in swipeable category tabs\n/r — recently installed apps, newest first\nCategory words like “music”, “pay”, “maps” list matching apps.")
}

// ---------------------------------------------------------------- Pill

@Composable
private fun PillSettings() {
    val ctx = LocalContext.current
    val prefs = LookoutApp.prefs
    prefs.observe()
    DisposableEffect(Unit) {
        UiFlags.alignGuide.value = true
        onDispose { UiFlags.alignGuide.value = false }
    }
    val current = ScreenKind.of(LocalConfiguration.current)
    var target by remember { mutableStateOf(current) }

    SectionTitle("Alignment")
    Card {
        Note("The pill is outlined while you're on this screen. Line it up around the camera. Each screen keeps its own alignment — you're on the ${current.title.lowercase()} now.")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            ScreenKind.entries.forEachIndexed { i, s ->
                SegmentedButton(target == s, { target = s }, SegmentedButtonDefaults.itemShape(i, ScreenKind.entries.size)) {
                    Text(s.title + if (s == current) " •" else "")
                }
            }
        }
        if (target != current) Note("Editing the ${target.title.lowercase()} — changes show when you switch to it.")
        val cut = prefs.detectedCutout(target)
        Note(if (cut != null) "Camera measured on the ${target.title.lowercase()}: ${cut.replace("@", " on a ").replace("x", "×")} px. The island centres on it; the offsets below fine-tune from there."
            else "The camera on the ${target.title.lowercase()} hasn't been measured yet — open this screen on it once (or just use it); the island measures each display's cutout itself.")
        SliderRow("Horizontal offset", prefs.pillX(target), -220f..220f) { prefs.setPillX(target, it) }
        SliderRow("Vertical offset", prefs.pillY(target), -30f..80f) { prefs.setPillY(target, it) }
        SliderRow("Width", prefs.pillW(target), 40f..260f) { prefs.setPillW(target, it) }
        SliderRow("Height", prefs.pillH(target), 18f..64f) { prefs.setPillH(target, it) }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ prefs.resetPill(target) }) { Text("Snap to camera") }
            OutlinedButton({
                LiveStore.emit(PillEvent(LiveKind.CHARGING, AccentSlot.CHARGING, "Preview", "This is how an expansion looks",
                    Icons.Rounded.SmartButton))
            }) { Text("Preview expand") }
        }
    }
    Card {
        ToggleRow("Show the pill", null, prefs.pillEnabled) { prefs.pillEnabled = it }
        ToggleRow("Show when idle", "Off = only appears for live activities (still tappable)", prefs.pillIdleVisible) { prefs.pillIdleVisible = it }
        ToggleRow("Hide in landscape", null, prefs.hidePillLandscape) { prefs.hidePillLandscape = it }
        ToggleRow("Hide while the keyboard is up", "Another app's keyboard — your own reply field keeps the island", prefs.hideKeyboard) { prefs.hideKeyboard = it }
        ToggleRow("Full-screen apps hide the island", null, prefs.hideFullscreen) { prefs.hideFullscreen = it }
        SliderRow("Notification heads-up", prefs.headsUpMs / 1000f, 2f..10f, unit = "s") { prefs.headsUpMs = it * 1000f }
    }

    SectionTitle("Gestures")
    Card {
        Note("Tap: expand (the idle island opens a status card: battery, time, weather, Bluetooth, network) · Tap a card: open its app · Long-press: the card · Swipe up: collapse · Swipe sideways: next / previous activity (dots show where you are) · Dismiss: ✕ on the card, swipe down on a notification, or a long sideways swipe. A dismissed notification is cleared from the shade too, after a 1-second undo; calls, media and timers only shrink. Drag down on media: the media card; drag it back up (or swipe up) to close. Search stays on Juice, the tile and the assistant.")
    }

    SectionTitle("Theme")
    Card {
        ThemeMode.entries.forEach { t ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(prefs.theme == t, { prefs.theme = t })
                Text(t.title, fontSize = 15.sp)
            }
        }
        AccentSlot.entries.forEach { slot ->
            AccentPicker(slot.title, prefs.accent(slot)) { prefs.setAccent(slot, it) }
        }
    }

    SectionTitle("Live activities")
    Card {
        if (!Status.listener(ctx)) Note("Needs notification access (except charging and ringer changes).")
        Note("Priority: call › alarm › timer › screen recording › media › navigation › charging › Bluetooth › notification › weather. The top one fills the island; the next ongoing one sits beside it as a bubble.")
        LiveKind.entries.forEach { k ->
            ToggleRow(k.title, if (k == LiveKind.BLUETOOTH) "Needs “Nearby devices” — asked when you turn this on" else null, prefs.live(k)) { on ->
                prefs.setLive(k, on)
                if (k == LiveKind.BLUETOOTH && on &&
                    ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    ctx.startActivity(android.content.Intent(ctx, dev.searchlight.lookout.PermissionActivity::class.java)
                        .putExtra(dev.searchlight.lookout.PermissionActivity.EXTRA_PERMISSION, android.Manifest.permission.BLUETOOTH_CONNECT))
                }
            }
        }
        Note("Media card: while something is playing, long-press the pill and drag down to open a card with artwork, seek bar and play/pause/next/previous. To close it, drag the card back up into the pill, or swipe up. Playback continues the whole time.")
    }
    IslandNotificationSettings()
    SectionTitle("Media hand-off")
    Card {
        ToggleRow("Picture-in-picture on collapse",
            "If you close the card while a video app that supports PiP is in front (YouTube, Netflix, VLC…), Lookout goes Home so the app moves its video into its own PiP window. Lookout never draws the video itself.",
            prefs.pipOnCollapse) { prefs.pipOnCollapse = it }
        Note("After you close the card, the pill keeps the media (artwork and waveform), and tapping it returns to the source app. If PiP doesn't appear, check that it's allowed for that app: Settings › Apps › the app › Picture-in-picture. YouTube only offers PiP with Premium or in some regions.")
    }
}

/** Island backgrounds and text: the dark ones a capsule wants, plus the accents and white. */
private val islandSwatches = listOf(
    0xFF000000, 0xFF1C1C1E, 0xFF0B1433, 0xFF1B2E1F, 0xFF3A0D16, 0xFF2B1747,
).map { it.toInt() } + dev.searchlight.lookout.ui.accentSwatches + listOf(0xFF111111.toInt())

@Composable
private fun IslandNotificationSettings() {
    val prefs = LookoutApp.prefs
    var pickBlocked by remember { mutableStateOf(false) }
    var pickColor by remember { mutableStateOf(false) }
    var colorFor by remember { mutableStateOf<String?>(null) }
    SectionTitle("Notifications on the island")
    Card {
        Note("Every notification in the shade is queued on the island, newest first. A new one shows for a few seconds (tap it for its buttons and inline reply), then shrinks to its app icon and an accent dot. Opening it, letting it shrink or swiping past it never clears it — only a dismiss does.")
        NavRow("Never show these apps", "Filter apps out of the island", trailing = "${prefs.notifBlocked.size}") { pickBlocked = true }
        NavRow("App colours", "Pick an app to give its island its own background and text colour", trailing = "${prefs.appColorPkgs().size}") { pickColor = true }
        prefs.appColorPkgs().forEach { pkg ->
            val c = prefs.appColors(pkg)
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 34.dp, height = 18.dp).background(shape = androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
                    color = androidx.compose.ui.graphics.Color(c?.first ?: 0)), contentAlignment = Alignment.Center) {
                    Text("Aa", fontSize = 10.sp, color = androidx.compose.ui.graphics.Color(c?.second ?: -1))
                }
                Text(LookoutApp.apps.packageLabel(pkg), Modifier.weight(1f).padding(start = 10.dp), fontSize = 14.sp)
                TextButton({ colorFor = pkg }) { Text("Change") }
                TextButton({ prefs.setAppColors(pkg, null) }) { Text("Auto") }
            }
        }
    }
    if (pickBlocked) AppPicker("Keep off the island", prefs.notifBlocked, true, { pickBlocked = false }) { prefs.notifBlocked = it; pickBlocked = false }
    if (pickColor) AppPicker("App colour for…", emptySet(), false, { pickColor = false }) { pickColor = false; colorFor = it.firstOrNull() }
    colorFor?.let { pkg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { colorFor = null },
            confirmButton = { TextButton({ colorFor = null }) { Text("Done") } },
            title = { Text(LookoutApp.apps.packageLabel(pkg)) },
            text = {
                val cur = prefs.appColors(pkg) ?: (0xFF000000.toInt() to 0xFFFFFFFF.toInt())
                Column {
                    AccentPicker("Background", cur.first, islandSwatches) { bg ->
                        // Text follows to whichever of white / near-black reads, until you pick it.
                        val fg = if (prefs.appColors(pkg) == null) dev.searchlight.lookout.ui.island.AppColors.readableOn(bg) else cur.second
                        prefs.setAppColors(pkg, bg to fg)
                    }
                    AccentPicker("Text", cur.second, islandSwatches) { fg -> prefs.setAppColors(pkg, cur.first to fg) }
                }
            },
        )
    }
}

// ---------------------------------------------------------------- Juice

/** Top six: which tap count on Juice opens it, how long he waits, and which apps. */
@Composable
private fun TopSixSettings() {
    val prefs = LookoutApp.prefs
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(false) }
    SectionTitle("Top six apps")
    Card {
        Note("Opens on Juice: single tap = search, ${prefs.topSixGesture.let { if (it == TapGesture.OFF) "the top six is off" else it.title.lowercase() + " = your top six apps" }}. " +
            "Pick triple-tap if a double tap clashes with the phone's own double-tap-to-lock: then a double tap on Juice does nothing. " +
            "To tell a single tap from a double, Juice waits a moment after the first tap (he hops to show he got it); turn the gesture off for search with no wait at all.")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Gesture", Modifier.weight(1f), fontSize = 15.sp)
            SingleChoiceSegmentedButtonRow {
                TapGesture.entries.forEachIndexed { i, g ->
                    SegmentedButton(prefs.topSixGesture == g, { prefs.topSixGesture = g }, SegmentedButtonDefaults.itemShape(i, TapGesture.entries.size)) {
                        Text(g.title.removeSuffix("-tap"), fontSize = 13.sp)
                    }
                }
            }
        }
        if (prefs.topSixGesture != TapGesture.OFF) {
            SliderRow("Tap window", prefs.tapWindowMs, 180f..450f, unit = "ms") { prefs.tapWindowMs = it }
        }
        val apps = remember(prefs.topSix, prefs.launchCounts.size) { dev.searchlight.lookout.ui.TopSix.apps(ctx) }
        NavRow("Apps", if (prefs.topSix.isEmpty()) "Most used: " + apps.joinToString(", ") { it.label } else apps.joinToString(", ") { it.label },
            trailing = if (prefs.topSix.isEmpty()) "Auto" else "${prefs.topSix.size}/6") { pick = true }
        if (prefs.topSix.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp)) {
            TextButton({ prefs.topSix = emptyList() }) { Text("Back to most used") }
        }
    }
    if (pick) AppPicker("Top six (pick up to 6)", prefs.topSix.toSet(), true, { pick = false }) { sel ->
        // Keep the order you had; new ones go at the end.
        val kept = prefs.topSix.filter { it in sel }
        prefs.topSix = (kept + sel.filter { it !in kept }).take(6)
        pick = false
    }
}

@Composable
private fun JuiceSettings() {
    val prefs = LookoutApp.prefs
    prefs.observe()
    var pickHidden by remember { mutableStateOf(false) }
    var pickWeather by remember { mutableStateOf(false) }
    val current = ScreenKind.of(LocalConfiguration.current)

    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf(
            "Search" to JuiceLook(glow = true),
            "Sunny" to JuiceLook(sunglasses = true),
            "Cold" to JuiceLook(scarf = true),
            "Rain" to JuiceLook(umbrella = true),
            "Music" to JuiceLook(headphones = true),
            "Night" to JuiceLook(sleepy = true),
        ).forEach { (label, look) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Juice(look, Modifier.size(52.dp))
                Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Card {
        ToggleRow("Show Juice", "Tap him to search. ${prefs.topSixGesture.let { g -> if (g == TapGesture.OFF) "" else g.title + " him for your top six apps. " }}Long-press to drag; he snaps to the nearest edge. He starts on the left so he stays clear of the system accessibility button.", prefs.juiceEnabled) { prefs.juiceEnabled = it }
        SliderRow("Size", prefs.juiceSize, 40f..96f) { prefs.juiceSize = it }
    }
    TopSixSettings()
    SectionTitle("Edge")
    Card {
        ScreenKind.entries.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.title + if (s == current) " •" else "", Modifier.weight(1f), fontSize = 15.sp)
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(!prefs.juiceRight(s), { prefs.setJuiceRight(s, false) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Left") }
                    SegmentedButton(prefs.juiceRight(s), { prefs.setJuiceRight(s, true) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Right") }
                }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            OutlinedButton({ ScreenKind.entries.forEach { prefs.resetJuice(it) } }) { Text("Reset positions") }
        }
    }
    SectionTitle("Attire")
    Card {
        ToggleRow("Dress for the moment", "Juice changes outfit and expression with context", prefs.attireEnabled) { prefs.attireEnabled = it }
        Attire.entries.forEach { a -> ToggleRow(a.title, null, prefs.attire(a), enabled = prefs.attireEnabled) { prefs.setAttire(a, it) } }
    }
    SectionTitle("Weather")
    Card {
        Note("Lookout has no internet, so it can't fetch a forecast. Instead it reads the ongoing notification of a weather app you already use (many show the current temperature). Or set it by hand.")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WeatherMode.entries.forEach { m -> FilterChip(prefs.weatherMode == m, { prefs.weatherMode = m }, { Text(m.title, fontSize = 12.sp) }) }
        }
        val w = LiveStore.weather.value
        NavRow("Weather app", prefs.weatherPkg?.let { LookoutApp.apps.packageLabel(it) } ?: "Auto-detect common weather apps",
            trailing = if (w.at > 0) "${w.condition.name.lowercase()}${w.tempC?.let { " · $it°C" } ?: ""}" else null) { pickWeather = true }
    }
    SectionTitle("Hide rules")
    Card {
        ToggleRow("Hide over full-screen apps", "Video, reading modes — anything that hides the status bar (pill too)", prefs.hideFullscreen) { prefs.hideFullscreen = it }
        ToggleRow("Hide over games", "Apps Android tags as games (pill too)", prefs.hideGames) { prefs.hideGames = it }
        ToggleRow("Hide in landscape", null, prefs.hideJuiceLandscape) { prefs.hideJuiceLandscape = it }
        NavRow("Hide over these apps", "Pill and Juice stay out of the way", trailing = "${prefs.hiddenPkgs.size}") { pickHidden = true }
    }
    if (pickHidden) AppPicker("Hide over…", prefs.hiddenPkgs, true, { pickHidden = false }) { prefs.hiddenPkgs = it; pickHidden = false }
    if (pickWeather) AppPicker("Weather app", setOfNotNull(prefs.weatherPkg), false, { pickWeather = false }) {
        prefs.weatherPkg = it.firstOrNull(); pickWeather = false
    }
}

// ---------------------------------------------------------------- Privacy receipt

private data class Receipt(val icon: ImageVector, val name: String, val why: String, val state: String, val ok: Boolean, val action: (() -> Unit)?)

@Composable
private fun Privacy(tick: Int) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") tick
    val declared = Status.declaredPermissions(ctx)
    val internet = Status.hasInternet(ctx)
    fun g(p: String) = Status.granted(ctx, p)
    val items = listOf(
        Receipt(Icons.Rounded.CloudOff, "Internet", "Not declared. Lookout cannot open a network connection — this is read from its own installed manifest just now.",
            if (internet) "DECLARED (unexpected!)" else "Not declared", !internet, null),
        Receipt(Icons.Rounded.Accessibility, "Accessibility service", "Draws the pill, Juice and search over other apps, and reads only the foreground app's package name to apply hide rules and spot “already open”. Cannot read screen content; never taps.",
            if (Status.overlay(ctx)) "On" else "Off", true) { ctx.a11ySettings() },
        Receipt(Icons.Rounded.Layers, "Display over other apps", "Lookout waits for this before drawing the pill and Juice, and uses it as a fallback window type if Android refuses the accessibility overlay.",
            if (android.provider.Settings.canDrawOverlays(ctx)) "Granted" else "Not granted", true) {
            ctx.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        },
        Receipt(Icons.Rounded.Notifications, "Notification access", "Island activities (calls, alarms, timers, recording, media, navigation, live scores), the island's notification queue with buttons and inline reply, and dismiss — the only thing that clears a notification, and only when you dismiss it on the island; and the weather app's notification for Juice's outfit. Nothing is stored.",
            if (Status.listener(ctx)) "On" else "Off", true) { ctx.listenerSettings() },
        Receipt(Icons.Rounded.Contacts, "Contacts", "Name search with call/text buttons. Asked the first time you search contacts.",
            if (g(Manifest.permission.READ_CONTACTS)) "Granted" else "Not granted", true) { ctx.appInfo() },
        Receipt(Icons.Rounded.CalendarMonth, "Calendar", "Shows a day's events when you type “today”, a weekday or a date. Asked on first use.",
            if (g(Manifest.permission.READ_CALENDAR)) "Granted" else "Not granted", true) { ctx.appInfo() },
        Receipt(Icons.Rounded.Bluetooth, "Nearby devices (Bluetooth)", "Only for the island's Bluetooth activity: a connected device's name and battery %. Asked when you turn that activity on. Cannot scan, pair or see other devices' data.",
            if (g(Manifest.permission.BLUETOOTH_CONNECT)) "Granted" else "Not granted", true) { ctx.appInfo() },
        Receipt(Icons.Rounded.Call, "Phone calls", "Only used when you tap a contact's call button. Without it, the dialer opens instead.",
            if (g(Manifest.permission.CALL_PHONE)) "Granted" else "Not granted", true) { ctx.appInfo() },
        Receipt(Icons.Rounded.Apps, "See all apps", "Lists installed apps for app search. Install-time permission.",
            if ("android.permission.QUERY_ALL_PACKAGES" in declared) "Granted at install" else "—", true, null),
        Receipt(Icons.Rounded.Wifi, "Wi-Fi state", "Shows whether Wi-Fi is on in the Wi-Fi switch. Cannot see networks or traffic.",
            "Granted at install", true, null),
        Receipt(Icons.Rounded.Vibration, "Vibrate", "Haptics on open, close and launch (toggle on the home screen).", "Granted at install", true, null),
        Receipt(Icons.Rounded.Mic, "Default assistant", "Optional. Lets a power-button hold open Lookout. No voice processing; the screen context Android offers assistants is ignored.",
            if (Status.assistant(ctx)) "Lookout is the assistant" else "Not the assistant", true) { ctx.assistantSettings() },
    )
    Note("No accounts, ads, analytics or tracking. Search, learning and settings stay in Lookout's private storage on this phone. Backups go only where you save them.")
    Card {
        items.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Icon(r.icon, null, tint = if (r.ok) MaterialTheme.colorScheme.primary else Color(0xFFFF5252))
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(r.state, fontSize = 12.sp, color = if (r.ok) MaterialTheme.colorScheme.primary else Color(0xFFFF5252))
                    }
                    Text(r.why, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (r.action != null) TextButton(r.action, contentPadding = PaddingValues(0.dp)) { Text("Manage") }
                }
            }
        }
    }
    SectionTitle("Declared in the manifest")
    Note(declared.joinToString("\n") { it.removePrefix("android.permission.") }.ifEmpty { "—" })
}

// ---------------------------------------------------------------- Backup

@Composable
private fun Backup() {
    val ctx = LocalContext.current
    val prefs = LookoutApp.prefs
    var status by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(prefs.exportJson().toByteArray()) }
            "Saved ${prefs.sp.all.size} settings, including ${prefs.corrections.size} learned corrections."
        }.getOrElse { "Couldn't save: ${it.message}" }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val n = prefs.importJson(text)
            if (n < 0) "That file isn't a Lookout backup." else "Restored $n settings."
        }.getOrElse { "Couldn't read: ${it.message}" }
    }
    Note("Backups contain every setting, alignment, hidden-app list and learned correction. They're written to a file you choose through Android's file picker — Lookout never uploads anything. Android's cloud backup is switched off for Lookout.")
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ export.launch("lookout-backup-${LocalDate.now()}.json") }, Modifier.fillMaxWidth()) { Text("Back up to a file") }
            OutlinedButton({ import.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, Modifier.fillMaxWidth()) { Text("Restore from a file") }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp) }
        }
    }
    Box(Modifier.height(8.dp))
}
