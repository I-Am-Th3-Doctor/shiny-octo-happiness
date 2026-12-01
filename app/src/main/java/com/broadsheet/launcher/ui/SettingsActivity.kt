package com.broadsheet.launcher.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.ActionType
import com.broadsheet.launcher.data.Backup
import com.broadsheet.launcher.data.Gesture
import com.broadsheet.launcher.data.GestureAction
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.data.Page
import com.broadsheet.launcher.data.Tile
import com.broadsheet.launcher.data.WeekStart
import com.broadsheet.launcher.data.WallpaperChoice
import com.broadsheet.launcher.data.Wallpapers
import com.broadsheet.launcher.data.defaultGestures
import com.broadsheet.launcher.service.LockAccessibilityService
import com.broadsheet.launcher.ui.tiles.rememberNow
import kotlinx.coroutines.launch
import java.time.LocalDate

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val state by app.store.state.collectAsState()
            val now by rememberNow()
            BroadsheetTheme(Color(state.settings.accent), isNightNow(state, now)) {
                SettingsScreen(onClose = { finish() })
            }
        }
    }
}

private val ACCENTS = listOf(
    "Red (default)" to 0xFFB91C1C,
    "Vermilion" to 0xFFD9381E,
    "Oxblood" to 0xFF7F1D1D,
    "Ink blue" to 0xFF1E3A8A,
    "Forest" to 0xFF166534,
    "Ochre" to 0xFFB45309,
)

/** Fits every tile back on the grid after the grid size changes, spilling to new pages if needed. */
fun reflow(s: LauncherState, cols: Int, rows: Int): LauncherState {
    val pages = mutableListOf<MutableList<Tile>>()
    val overflow = mutableListOf<Tile>()
    for (pg in s.pages) {
        val kept = mutableListOf<Tile>()
        for (t0 in pg.tiles) {
            val t = t0.copy(w = t0.w.coerceAtMost(cols), h = t0.h.coerceAtMost(rows))
            val moved = if (t.col + t.w > cols) t.copy(col = cols - t.w) else t
            val moved2 = if (moved.row + moved.h > rows) moved.copy(row = rows - moved.h) else moved
            if (com.broadsheet.launcher.data.Grid.fits(moved2, kept, cols, rows)) kept += moved2 else overflow += moved2
        }
        pages += kept
    }
    for (t in overflow) {
        var placed = false
        for (pg in pages) {
            val spot = com.broadsheet.launcher.data.Grid.findSpot(t.w, t.h, Page(pg), cols, rows) ?: continue
            pg += t.copy(col = spot.first, row = spot.second); placed = true; break
        }
        if (!placed) pages += mutableListOf(t.copy(col = 0, row = 0))
    }
    return s.copy(pages = pages.map { Page(it) }, settings = s.settings.copy(columns = cols, rows = rows))
}

@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val store = ctx.app.store
    val state by store.state.collectAsState()
    val s = state.settings
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var gestureEditing by remember { mutableStateOf<Gesture?>(null) }
    var pickAppFor by remember { mutableStateOf<Gesture?>(null) }
    var topSixSlotEditing by remember { mutableStateOf<Int?>(null) }
    var topSixSlotMenu by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    // Settings › Wallpaper
    var wpPreview by remember { mutableStateOf<WallpaperChoice?>(null) }
    var wpBusy by remember { mutableStateOf(false) }
    var wpAskSave by remember { mutableStateOf<WallpaperChoice?>(null) }
    var wpPhotoVersion by remember { mutableStateOf(0L) }
    val pickWpPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            wpBusy = true
            // The picture tile's newsprint conversion, at wallpaper resolution.
            val ok = com.broadsheet.launcher.data.Engrave.importPhoto(ctx, uri, maxW = 1800, out = Wallpapers.photoFile(ctx))
            wpBusy = false
            if (ok) { wpPhotoVersion = System.currentTimeMillis(); wpPreview = WallpaperChoice.PHOTO }
            else message = "Couldn't open that photo."
        }
    }
    fun setWallpaper(choice: WallpaperChoice, skipSaving: Boolean = false) {
        scope.launch {
            val W = Wallpapers
            if (!skipSaving && W.saveCurrent(ctx, store) == Wallpapers.BackupResult.NEEDS_PERMISSION) { wpAskSave = choice; return@launch }
            wpBusy = true
            val ok = W.apply(ctx, store, choice, W.isNight(store.state.value))
            wpBusy = false
            wpPreview = null
            message = if (ok) "${choice.title} is now the wallpaper on the home and lock screen." else "Android didn't accept the wallpaper."
        }
    }
    val packs = remember { ctx.app.apps.iconPacks.installed() }
    // Re-read system state (permissions, accessibility) when coming back from Android settings.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }

    val lockServiceOn = remember(refresh) { isAccessibilityServiceOn(ctx) }
    val mediaOn = remember(refresh) { ctx.app.media.hasAccess() }
    val calendarOn = remember(refresh) { ctx.app.calendar.hasPermission() }
    val locationOn = remember(refresh) { ctx.app.weather.hasLocationPermission() }
    val isDefaultHome = remember(refresh) {
        ctx.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true
    }

    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val askHome = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = try { Backup.write(ctx, store, uri); "Backed up." } catch (_: Exception) { "Backup failed." }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val err = Backup.restore(ctx, store, uri)
            ctx.app.apps.clearIconCache()
            message = err ?: "Restored. Apps that aren't installed on this phone yet will show up once they are."
        }
    }

    fun start(i: Intent) = try { ctx.startActivity(i) } catch (_: Exception) {}

    Column(
        Modifier.fillMaxSize().background(p.paper)
            .padding(WindowInsets.safeDrawing.asPaddingValues()).imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("Settings", style = inkText(34, androidx.compose.ui.text.font.FontWeight.Bold), modifier = Modifier.weight(1f))
            BasicText("DONE", style = labelText(15, p.accent), modifier = Modifier.tap(onClick = onClose).padding(8.dp))
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(p.ink))
        message?.let {
            Spacer(Modifier.height(10.dp))
            BasicText(it, style = inkText(15, color = p.paper), modifier = Modifier.fillMaxWidth().background(p.ink).tap { message = null }.padding(12.dp))
        }

        // ------------------------------------------------------------------ Home screen
        SectionHeader("Home screen")
        if (!isDefaultHome) SettingRow("Make Broadsheet your home screen", "SET") {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) askHome.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
            else start(Intent(AndroidSettings.ACTION_HOME_SETTINGS))
        }
        ToggleRow("Lock layout", s.layoutLocked, "Tiles can't be moved or removed by accident") { v -> store.updateSettings { it.copy(layoutLocked = v) } }
        SettingRow("Grid size", "${s.columns} × ${s.rows}", "Columns × rows") { dialog = "grid" }
        SettingRow("Icon size", "${s.iconSizeDp} dp") { dialog = "icon" }
        SettingRow("Corner rounding", if (s.cornerDp == 0) "Square" else "${s.cornerDp} dp") { dialog = "corner" }
        ToggleRow("Status bar", s.showStatusBar) { v -> store.updateSettings { it.copy(showStatusBar = v) } }

        // ------------------------------------------------------------------ Look
        SectionHeader("Type & colour")
        SettingRow("Accent colour", ACCENTS.firstOrNull { it.second == s.accent }?.first ?: "Custom") { dialog = "accent" }
        SettingRow("Clock", if (s.use24h) "24-hour" else "12-hour") { store.updateSettings { it.copy(use24h = !it.use24h) } }
        SettingRow("Temperature", if (s.fahrenheit) "°F" else "°C") { store.updateSettings { it.copy(fahrenheit = !it.fahrenheit) } }
        SettingRow("Night page", s.nightMode.title, "Ink on black between sunset and sunrise at the weather location") { dialog = "night" }

        // ------------------------------------------------------------------ Gestures
        SectionHeader("Gestures")
        BasicText("On empty space on the home screen. Tap one to change it.", style = inkText(14, color = p.inkSoft), modifier = Modifier.padding(vertical = 6.dp))
        Gesture.entries.forEach { g ->
            val a = s.gestures[g] ?: GestureAction()
            SettingRow(g.title, actionLabel(a, ctx)) { gestureEditing = g }
        }
        SettingRow("Reset gestures to defaults") { store.updateSettings { it.copy(gestures = defaultGestures()) } }
        ToggleRow(
            "Show gesture log",
            s.showGestureLog,
            "Prints each step at the top of the home screen: gesture seen (or why a touch didn't count), action, panel shown.",
        ) { v -> store.updateSettings { it.copy(showGestureLog = v) } }
        Spacer(Modifier.height(6.dp))
        ToggleRow(
            "Lock screen gesture",
            s.lockEnabled,
            "Off until you turn it on here and in Android’s Accessibility settings. The service only locks the screen: it can't read the screen, what you type, or which apps you use.",
        ) { v -> store.updateSettings { it.copy(lockEnabled = v) } }
        if (s.lockEnabled) {
            SettingRow(
                "Android accessibility setting",
                if (lockServiceOn) "ON" else "OFF — TURN ON",
                "Open Accessibility › Broadsheet: double-tap to lock",
            ) { start(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        // ------------------------------------------------------------------ Top six
        SectionHeader("Top six")
        BasicText("The six apps in the top-six panel, in this order. The six app tiles on the home screen show the same slots.",
            style = inkText(14, color = p.inkSoft), modifier = Modifier.padding(vertical = 6.dp))
        val slots = state.topSix + List((6 - state.topSix.size).coerceAtLeast(0)) { null }
        val installed = ctx.app.apps.apps.collectAsState().value.map { it.key }.toSet()
        slots.take(6).forEachIndexed { i, sc ->
            // An uninstalled app leaves its slot empty, ready to be re-picked.
            val present = sc != null && sc.appKey in installed
            SettingRow(
                "${i + 1}.  " + (if (present) ctx.app.apps.labelOf(sc!!.appKey, sc.role) else "Empty"),
                if (!present) "CHOOSE" else ctx.app.apps.labelOf(sc!!.appKey).takeIf { it != sc.role?.title },
                subtitle = if (sc != null && !present) "The app that was here is no longer installed" else null,
            ) { topSixSlotMenu = i }
        }
        SettingRow("Reset to Phone, Messages, Browser, Settings, Photos, Camera") {
            com.broadsheet.launcher.data.DefaultApps.resetTopSix(ctx, store, ctx.app.apps.apps.value)
        }

        // ------------------------------------------------------------------ Wallpaper
        SectionHeader("Wallpaper")
        BasicText("Sets Android's wallpaper on the home and lock screen to match the page. It switches to the night print after sunset and back after sunrise, with the night page.",
            style = inkText(14, color = p.inkSoft), modifier = Modifier.padding(vertical = 6.dp))
        val wp = state.wallpaper
        WallpaperChoice.entries.forEach { c ->
            SettingRow(
                c.title,
                if (wp.applied == c) "SET" else "PREVIEW",
                subtitle = when (c) {
                    WallpaperChoice.PAPER -> "Bone-white paper, no image"
                    WallpaperChoice.ENGRAVING -> "The picture tile's engraved landscape"
                    WallpaperChoice.PHOTO -> "Your photo printed as newsprint"
                },
            ) {
                if (c == WallpaperChoice.PHOTO && !Wallpapers.photoFile(ctx).exists())
                    pickWpPhoto.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                else wpPreview = c
            }
        }
        val b = wp.backup
        SettingRow(
            "Restore previous wallpaper",
            subtitle = when {
                b == null -> "Nothing saved yet: opens Android's wallpaper picker"
                b.liveComponent != null -> "Your live wallpaper (Android asks you to confirm)"
                b.wasDefault -> "Android's default wallpaper"
                else -> "Saved " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(b.savedAt))
            },
        ) {
            scope.launch {
                val W = Wallpapers
                message = when (W.restore(ctx, store)) {
                    Wallpapers.RestoreResult.RESTORED -> "Your previous wallpaper is back on the home and lock screen."
                    Wallpapers.RestoreResult.OPENED_LIVE_PICKER -> "Tap \"Set wallpaper\" to bring your live wallpaper back."
                    Wallpapers.RestoreResult.OPENED_PICKER -> "No saved wallpaper: pick one in Android's wallpaper picker."
                    Wallpapers.RestoreResult.FAILED -> "Couldn't restore the wallpaper."
                }
            }
        }

        // ------------------------------------------------------------------ Calendar & weather
        SectionHeader("Calendar & weather")
        SettingRow("Week starts on", s.weekStart.title) { dialog = "week" }
        SettingRow("Next Up from Google Calendar", if (calendarOn) "ON" else "ALLOW",
            "Shows an event on the calendar tile when it's under way or starts within the hour. Read-only, primary calendar.") {
            if (!calendarOn) askCalendar.launch(Manifest.permission.READ_CALENDAR)
            else start(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")))
        }
        SettingRow("Weather location", s.manualLocation?.name ?: if (locationOn) "This phone" else "Not set") { dialog = "location" }

        // ------------------------------------------------------------------ Music
        SectionHeader("Music tile")
        SettingRow("Music player", s.musicPlayer?.let { com.broadsheet.launcher.data.MusicApps.label(ctx, it) } ?: "NOT CHOSEN",
            "Opened when you tap the music tile with nothing playing") { dialog = "player" }
        SettingRow("Music controls", if (mediaOn) "ON" else "ALLOW",
            "Android lists this as notification access. Broadsheet ignores every notification and only follows what's playing.") {
            start(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        // ------------------------------------------------------------------ Apps
        SectionHeader("Apps")
        SettingRow("Icon pack", packs.firstOrNull { it.packageName == s.iconPack }?.label ?: "None") { dialog = "pack" }
        val hiddenCount = state.apps.count { it.value.hidden }
        SettingRow("Hidden apps", "$hiddenCount") { dialog = "hidden" }

        // ------------------------------------------------------------------ Backup
        SectionHeader("Backup")
        SettingRow("Back up settings to a file", subtitle = "Layout, settings, gestures, renamed and hidden apps, your picture") {
            backupLauncher.launch("broadsheet-backup-${LocalDate.now()}.json")
        }
        SettingRow("Restore from a file", subtitle = "Replaces everything on this phone") {
            restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }

        // ------------------------------------------------------------------ About
        SectionHeader("About")
        BasicText(
            "Broadsheet has no account, no ads and no tracking. The only network request it makes is for the weather, to Open-Meteo. Nothing on the home screen counts what you haven't done.",
            style = inkText(15, color = p.inkSoft), modifier = Modifier.padding(vertical = 10.dp),
        )
        Spacer(Modifier.height(40.dp))
    }

    // ------------------------------------------------------------------ Dialogs
    when (dialog) {
        "grid" -> GridDialog(s.columns, s.rows, onDismiss = { dialog = null }) { c, r ->
            store.update { reflow(it, c, r) }; dialog = null
        }
        "icon" -> PaperDialog("Icon size", { dialog = null }) {
            listOf(32, 40, 44, 52, 60, 72).forEach { v -> ChoiceRow("$v dp", s.iconSizeDp == v) { store.updateSettings { it.copy(iconSizeDp = v) }; ctx.app.apps.clearIconCache(); dialog = null } }
        }
        "corner" -> PaperDialog("Corner rounding", { dialog = null }) {
            listOf(0, 4, 8, 12, 20).forEach { v -> ChoiceRow(if (v == 0) "Square" else "$v dp", s.cornerDp == v) { store.updateSettings { it.copy(cornerDp = v) }; dialog = null } }
        }
        "accent" -> AccentDialog(s.accent, { dialog = null }) { v -> store.updateSettings { it.copy(accent = v) }; dialog = null }
        "night" -> PaperDialog("Night page", { dialog = null }) {
            NightMode.entries.forEach { m -> ChoiceRow(m.title, s.nightMode == m) { store.updateSettings { it.copy(nightMode = m) }; dialog = null } }
        }
        "week" -> PaperDialog("Week starts on", { dialog = null }) {
            WeekStart.entries.forEach { w -> ChoiceRow(w.title, s.weekStart == w) { store.updateSettings { it.copy(weekStart = w) }; dialog = null } }
        }
        "location" -> LocationDialog { dialog = null }
        "player" -> MusicPlayerDialog(onDismiss = { dialog = null })
        "pack" -> PaperDialog("Icon pack", { dialog = null }) {
            ChoiceRow("None (apps' own icons)", s.iconPack == null) { store.updateSettings { it.copy(iconPack = null) }; ctx.app.apps.clearIconCache(); dialog = null }
            packs.forEach { pk -> ChoiceRow(pk.label, s.iconPack == pk.packageName) { store.updateSettings { it.copy(iconPack = pk.packageName) }; ctx.app.apps.clearIconCache(); dialog = null } }
            if (packs.isEmpty()) BasicText("No icon packs installed.", style = inkText(14, color = p.inkSoft))
        }
        "hidden" -> PaperDialog("Hidden apps", { dialog = null }) {
            val hidden = state.apps.filter { it.value.hidden }.keys
            if (hidden.isEmpty()) BasicText("None. Long-press an app in the drawer to hide it.", style = inkText(15, color = p.inkSoft))
            hidden.forEach { key ->
                ChoiceRow("${ctx.app.apps.labelOf(key)}  —  show") {
                    store.update { st -> st.copy(apps = st.apps + (key to st.apps.getValue(key).copy(hidden = false))) }
                }
            }
        }
    }

    gestureEditing?.let { g ->
        PaperDialog(g.title, { gestureEditing = null }) {
            val cur = s.gestures[g] ?: GestureAction()
            ActionType.entries.forEach { a ->
                ChoiceRow(if (a == ActionType.APP && cur.type == ActionType.APP) "Open ${ctx.app.apps.labelOf(cur.appKey ?: "")}…" else if (a == ActionType.APP) "Open an app…" else a.title, cur.type == a) {
                    if (a == ActionType.APP) { pickAppFor = g; gestureEditing = null }
                    else {
                        store.updateSettings { it.copy(gestures = it.gestures + (g to GestureAction(a))) }
                        gestureEditing = null
                    }
                }
            }
        }
    }
    wpPreview?.let { c ->
        WallpaperPreview(
            choice = c,
            startNight = Wallpapers.isNight(state),
            busy = wpBusy,
            photoVersion = wpPhotoVersion,
            onChoosePhoto = { pickWpPhoto.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onSet = { setWallpaper(c) },
            onDismiss = { wpPreview = null },
        )
    }
    wpAskSave?.let { c ->
        PaperDialog("Save your current wallpaper?", { wpAskSave = null }) {
            BasicText("So \"Restore previous wallpaper\" can put it back later, Broadsheet needs to read your current wallpaper. Android only allows that with All files access, which Broadsheet uses for nothing else.",
                style = inkText(15))
            Spacer(Modifier.height(12.dp))
            if (Wallpapers.canAskForWallpaperAccess) ChoiceRow("Allow access, then tap Set again") {
                wpAskSave = null
                start(Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")))
            }
            ChoiceRow("Set without saving") { wpAskSave = null; setWallpaper(c, skipSaving = true) }
            ChoiceRow("Cancel") { wpAskSave = null }
        }
    }
    topSixSlotMenu?.let { i ->
        PaperDialog("Top six, slot ${i + 1}", { topSixSlotMenu = null }) {
            ChoiceRow("Choose an app…") { topSixSlotMenu = null; topSixSlotEditing = i }
            if (i > 0) ChoiceRow("Move up (swap with slot $i)") { moveTopSixSlot(store, i, i - 1); topSixSlotMenu = null }
            if (i < 5) ChoiceRow("Move down (swap with slot ${i + 2})") { moveTopSixSlot(store, i, i + 1); topSixSlotMenu = null }
            ChoiceRow("Empty this slot") { setTopSixSlot(store, i, null); topSixSlotMenu = null }
        }
    }
    topSixSlotEditing?.let { i ->
        AppPickerDialog("Top six, slot ${i + 1}", { topSixSlotEditing = null }) { key ->
            setTopSixSlot(store, i, key)
            topSixSlotEditing = null
        }
    }
    pickAppFor?.let { g ->
        AppPickerDialog("${g.title}: open…", { pickAppFor = null }) { key ->
            store.updateSettings { it.copy(gestures = it.gestures + (g to GestureAction(ActionType.APP, key))) }
            pickAppFor = null
        }
    }
}

private fun actionLabel(a: GestureAction, ctx: android.content.Context): String = when (a.type) {
    ActionType.NONE -> "None"
    ActionType.TOP_SIX -> "Top six"
    ActionType.SEARCH -> "Search"
    ActionType.LOCK -> "Lock screen"
    ActionType.DRAWER -> "App drawer"
    ActionType.CALENDAR -> "Calendar"
    ActionType.APP -> a.appKey?.let { ctx.app.apps.labelOf(it) } ?: "App"
}

fun isAccessibilityServiceOn(ctx: android.content.Context): Boolean {
    if (LockAccessibilityService.isRunning) return true
    val enabled = AndroidSettings.Secure.getString(ctx.contentResolver, AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(ctx, LockAccessibilityService::class.java)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
}

@Composable
private fun GridDialog(cols: Int, rows: Int, onDismiss: () -> Unit, onSave: (Int, Int) -> Unit) {
    var c by remember { mutableIntStateOf(cols) }
    var r by remember { mutableIntStateOf(rows) }
    PaperDialog("Grid size", onDismiss) {
        Stepper("Columns", c, 2..8) { c = it }
        Stepper("Rows", r, 4..14) { r = it }
        Spacer(Modifier.height(14.dp))
        BasicText("Tiles that no longer fit move to the next free spot, or to a new page.", style = inkText(13, color = LocalPalette.current.inkSoft))
        Spacer(Modifier.height(14.dp))
        InkButton("Apply", accent = true) { onSave(c, r) }
    }
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = inkText(18), modifier = Modifier.weight(1f))
        InkButton("−") { if (value > range.first) onChange(value - 1) }
        BasicText("$value", style = labelText(22), modifier = Modifier.widthIn(min = 52.dp).padding(horizontal = 14.dp))
        InkButton("+") { if (value < range.last) onChange(value + 1) }
    }
}

@Composable
private fun AccentDialog(current: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val p = LocalPalette.current
    var hex by remember { mutableStateOf("") }
    PaperDialog("Accent colour", onDismiss) {
        BasicText("The one colour on the page. Everything else is ink and paper.", style = inkText(13, color = p.inkSoft))
        Spacer(Modifier.height(8.dp))
        ACCENTS.forEach { (name, v) ->
            Row(Modifier.fillMaxWidth().tap { onPick(v) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).background(Color(v)).border(if (v == current) 2.dp else 0.dp, p.ink))
                Spacer(Modifier.size(12.dp))
                BasicText(name, style = inkText(17))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkTextField(hex, { hex = it.take(7) }, "#RRGGBB", Modifier.weight(1f), size = 17)
            InkButton("Use") {
                val v = hex.trim().removePrefix("#")
                if (v.length == 6) v.toLongOrNull(16)?.let { onPick(0xFF000000 or it) }
            }
        }
    }
}
