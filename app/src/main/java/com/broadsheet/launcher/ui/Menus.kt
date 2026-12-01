package com.broadsheet.launcher.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.AppMeta
import com.broadsheet.launcher.data.Engrave
import com.broadsheet.launcher.data.SavedLocation
import com.broadsheet.launcher.data.Tile
import com.broadsheet.launcher.data.TileType
import com.broadsheet.launcher.data.WeekStart
import com.broadsheet.launcher.data.target
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Options for one app: from the drawer, or from an app tile. */
@Composable
fun AppMenu(appKey: String, onDismiss: () -> Unit, onAddToHome: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val apps = ctx.app.apps
    val store = ctx.app.store
    val state by store.state.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var pickingIcon by remember { mutableStateOf(false) }
    val meta = state.apps[appKey] ?: AppMeta()

    fun setMeta(m: AppMeta) = store.update { it.copy(apps = it.apps + (appKey to m)) }

    when {
        renaming -> RenameDialog(apps.labelOf(appKey), onDismiss = onDismiss) { name ->
            setMeta(meta.copy(label = name.ifBlank { null })); onDismiss()
        }
        pickingIcon -> IconPickerDialog(appKey, onDismiss = onDismiss)
        else -> PaperDialog(apps.labelOf(appKey), onDismiss) {
            onAddToHome?.let { ChoiceRow("Add to home screen", onClick = it) }
            ChoiceRow("Rename") { renaming = true }
            ChoiceRow("Change icon") { pickingIcon = true }
            ChoiceRow(if (meta.hidden) "Show in app drawer" else "Hide from app drawer") {
                setMeta(meta.copy(hidden = !meta.hidden)); onDismiss()
            }
            ChoiceRow("App info") { apps.openAppInfo(appKey); onDismiss() }
            ChoiceRow("Uninstall") { apps.uninstall(appKey); onDismiss() }
        }
    }
}

@Composable
fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    PaperDialog("Rename", onDismiss) {
        InkTextField(text, { text = it }, "Name", Modifier.fillMaxWidth(), onDone = { onSave(text) })
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton("Reset") { onSave("") }
            InkButton("Save", accent = true) { onSave(text) }
        }
    }
}

/** Pick an icon from the chosen icon pack, use a picture, or go back to the app's own. */
@Composable
fun IconPickerDialog(appKey: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val store = ctx.app.store
    val apps = ctx.app.apps
    val state by store.state.collectAsState()
    val packs = remember { apps.iconPacks.installed() }
    var pack by remember { mutableStateOf(state.settings.iconPack ?: packs.firstOrNull()?.packageName) }
    var filter by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val names by produceState(emptyList<String>(), pack) {
        value = withContext(Dispatchers.IO) { pack?.let { apps.iconPacks.allDrawables(it) } ?: emptyList() }
    }
    fun setIcon(spec: String?) {
        store.update { s -> s.copy(apps = s.apps + (appKey to (s.apps[appKey] ?: AppMeta()).copy(icon = spec))) }
        apps.clearIconCache()
        onDismiss()
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val name = "icon_" + appKey.hashCode().toUInt().toString(16) + "_" + System.currentTimeMillis() + ".png"
            val ok = withContext(Dispatchers.IO) {
                try {
                    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, _, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetSize(192, 192)
                    }
                    val dir = File(ctx.filesDir, "icons").apply { mkdirs() }
                    File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    true
                } catch (_: Exception) { false }
            }
            if (ok) setIcon("file:$name")
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(p.paper).border(2.dp, p.ink).padding(16.dp)) {
            BasicText("CHANGE ICON", style = labelText(16))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InkButton("App's own") { setIcon(null) }
                InkButton("Picture…") { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }
            Spacer(Modifier.height(12.dp))
            if (packs.isEmpty()) {
                BasicText("No icon packs installed. Any pack that supports Nova / ADW launchers will show up here.", style = inkText(15, color = p.inkSoft))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    packs.take(3).forEach { pk ->
                        BasicText(pk.label, style = labelText(13, if (pk.packageName == pack) p.accent else p.ink), modifier = Modifier.tap { pack = pk.packageName }.padding(4.dp))
                    }
                }
                InkTextField(filter, { filter = it }, "Filter icons", Modifier.fillMaxWidth(), size = 16)
                Spacer(Modifier.height(8.dp))
                val shown = names.filter { filter.isBlank() || it.contains(filter.trim().lowercase()) }
                LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.fillMaxWidth().height(360.dp)) {
                    items(shown, key = { it }) { name ->
                        val bmp by produceState<Bitmap?>(null, pack, name) {
                            value = withContext(Dispatchers.IO) { pack?.let { apps.iconPacks.drawableByName(it, name, 128) } }
                        }
                        Box(Modifier.aspectRatio(1f).padding(6.dp).tap { setIcon("pack:$pack:$name") }, contentAlignment = Alignment.Center) {
                            bmp?.let { Image(it.asImageBitmap(), name, Modifier.size(44.dp), colorFilter = p.iconFilter()) }
                        }
                    }
                }
            }
        }
    }
}

/** Long-press menu for any tile on the home screen. */
@Composable
fun TileMenu(
    tile: Tile,
    pageIndex: Int,
    pageCount: Int,
    locked: Boolean,
    onDismiss: () -> Unit,
    onEditLayout: () -> Unit,
    onOpenSettings: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val store = ctx.app.store
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var sub by remember { mutableStateOf<String?>(null) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            onNotice("Engraving your picture…")
            if (Engrave.importPhoto(ctx, uri)) store.update { it.copy(customPicture = true) }
            else onNotice("Couldn't open that picture")
        }
        onDismiss()
    }

    // Only an installed app has app options; an empty slot just offers "Change app".
    val tileApp = tile.target(state)?.appKey?.takeIf { ctx.app.apps.entry(it) != null }
    if (tile.type == TileType.APP && sub == "app" && tileApp != null) {
        AppMenu(tileApp, onDismiss); return
    }
    if (sub == "location") { LocationDialog(onDismiss); return }
    if (sub == "slot" && tile.slot != null) {
        AppPickerDialog("Top six, slot ${tile.slot + 1}", onDismiss) { key -> setTopSixSlot(store, tile.slot, key); onDismiss() }
        return
    }
    if (sub == "weekstart") {
        PaperDialog("Week starts on", onDismiss) {
            WeekStart.entries.forEach { ws ->
                ChoiceRow(ws.title, state.settings.weekStart == ws) { store.updateSettings { it.copy(weekStart = ws) }; onDismiss() }
            }
        }
        return
    }

    val title = if (tile.type == TileType.APP && tileApp != null) ctx.app.apps.labelOf(tileApp, tile.target(state)?.role) else tile.type.title
    PaperDialog(title, onDismiss) {
        when (tile.type) {
            TileType.APP -> {
                if (tileApp != null) ChoiceRow("App options (rename, icon, hide)…") { sub = "app" }
                if (tile.slot != null) ChoiceRow("Change app (top-six slot ${tile.slot + 1})…") { sub = "slot" }
            }
            TileType.PICTURE -> {
                ChoiceRow("Use my photo (engraved)") { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (state.customPicture) ChoiceRow("Use the default engraving") { store.update { it.copy(customPicture = false) }; onDismiss() }
            }
            TileType.WEATHER -> {
                ChoiceRow("Refresh now") { scope.launch { ctx.app.weather.refresh() }; onDismiss() }
                ChoiceRow("Set location…") { sub = "location" }
            }
            TileType.CALENDAR -> ChoiceRow("Week starts on: ${state.settings.weekStart.title}") { sub = "weekstart" }
            TileType.QUOTE -> ChoiceRow("Next quote") {
                val today = java.time.LocalDate.now().toEpochDay()
                store.update { s -> s.copy(quoteOffset = (if (s.quoteOffsetDay == today) s.quoteOffset else 0) + 1, quoteOffsetDay = today) }
                onDismiss()
            }
            else -> Unit
        }
        if (locked) {
            ChoiceRow("Unlock layout") { store.updateSettings { it.copy(layoutLocked = false) }; onNotice("Layout unlocked"); onDismiss() }
        } else {
            ChoiceRow("Edit layout (move, resize, merge)") { onEditLayout() }
            if (pageCount > 1) {
                (0 until pageCount).filter { it != pageIndex }.forEach { target ->
                    ChoiceRow("Move to page ${target + 1}") {
                        val ok = moveTileToPage(store, tile, pageIndex, target)
                        onNotice(if (ok) "Moved to page ${target + 1}" else "No room on page ${target + 1}")
                        onDismiss()
                    }
                }
            }
            ChoiceRow("Remove tile") {
                store.update { s ->
                    val pages = s.pages.toMutableList()
                    pages[pageIndex] = pages[pageIndex].copy(tiles = pages[pageIndex].tiles.filter { it.id != tile.id })
                    s.copy(pages = pages)
                }
                onDismiss()
            }
        }
        ChoiceRow("Settings") { onOpenSettings() }
    }
}

/** Swaps two top-six slots. Tiles bound to the slots, and the panel, follow the new order. */
fun moveTopSixSlot(store: com.broadsheet.launcher.data.Store, from: Int, to: Int) {
    if (to !in 0..5 || from !in 0..5) return
    store.update { s ->
        val slots = (s.topSix + List((6 - s.topSix.size).coerceAtLeast(0)) { null }).take(6).toMutableList()
        val t = slots[from]; slots[from] = slots[to]; slots[to] = t
        s.copy(topSix = slots)
    }
}

/** Puts [appKey] in a top-six slot. The slot's tile and the panel both follow. */
fun setTopSixSlot(store: com.broadsheet.launcher.data.Store, slot: Int, appKey: String?) {
    store.update { s ->
        val slots = (s.topSix + List((6 - s.topSix.size).coerceAtLeast(0)) { null }).toMutableList()
        val keepRole = slots[slot]?.takeIf { it.appKey == appKey }?.role
        slots[slot] = appKey?.let { com.broadsheet.launcher.data.Shortcut(it, keepRole) }
        s.copy(topSix = slots.take(6))
    }
}

private fun moveTileToPage(store: com.broadsheet.launcher.data.Store, tile: Tile, from: Int, to: Int): Boolean {
    var ok = false
    store.update { s ->
        val cols = s.settings.columns; val rows = s.settings.rows
        val pages = s.pages.toMutableList()
        val spot = com.broadsheet.launcher.data.Grid.findSpot(tile.w, tile.h, pages[to], cols, rows) ?: return@update s
        pages[from] = pages[from].copy(tiles = pages[from].tiles.filter { it.id != tile.id })
        pages[to] = pages[to].copy(tiles = pages[to].tiles + tile.copy(col = spot.first, row = spot.second))
        ok = true
        s.copy(pages = pages)
    }
    return ok
}

@Composable
fun AddTileDialog(onDismiss: () -> Unit, onAdd: (TileType, String?) -> Unit) {
    var pickApp by remember { mutableStateOf(false) }
    if (pickApp) {
        AppPickerDialog("Add an app", onDismiss) { key -> onAdd(TileType.APP, key) }
        return
    }
    PaperDialog("Add a tile", onDismiss) {
        TileType.entries.filter { it != TileType.APP }.forEach { t -> ChoiceRow(t.title) { onAdd(t, null) } }
        ChoiceRow("An app…") { pickApp = true }
    }
}

@Composable
fun AppPickerDialog(title: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val all by ctx.app.apps.apps.collectAsState()
    var q by remember { mutableStateOf("") }
    PaperDialog(title, onDismiss) {
        InkTextField(q, { q = it }, "Search apps", Modifier.fillMaxWidth(), size = 17)
        Spacer(Modifier.height(6.dp))
        all.map { it.key to ctx.app.apps.labelOf(it.key) }
            .filter { q.isBlank() || it.second.contains(q.trim(), ignoreCase = true) }
            .sortedBy { it.second.lowercase() }
            .forEach { (key, label) -> ChoiceRow(label) { onPick(key) } }
    }
}

/** Weather location: the phone's own (coarse) location, or a city typed in. */
@Composable
fun LocationDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val store = ctx.app.store
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SavedLocation>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            store.updateSettings { it.copy(manualLocation = null) }
            scope.launch { ctx.app.weather.refresh() }
            onDismiss()
        } else status = "Location permission was declined"
    }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        results = try { ctx.app.weather.searchPlaces(q.trim()) } catch (_: Exception) { status = "Offline"; emptyList() }
    }
    val state by store.state.collectAsState()
    PaperDialog("Weather location", onDismiss) {
        ChoiceRow("Use this phone's location", state.settings.manualLocation == null) {
            askLocation.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        Spacer(Modifier.height(8.dp))
        InkTextField(q, { q = it }, "Or search for a city", Modifier.fillMaxWidth(), size = 17)
        status?.let { BasicText(it, style = inkText(13, color = p.inkSoft)) }
        results.forEach { loc ->
            ChoiceRow(loc.name) {
                store.updateSettings { it.copy(manualLocation = loc) }
                scope.launch { ctx.app.weather.refresh() }
                onDismiss()
            }
        }
    }
}

/**
 * The music tile's player. Picking an app saves it and opens it straight away; after that the
 * idle tile opens it directly. [onTileOptions]: a way on to the tile's usual menu (long-press
 * on the music tile comes here first).
 */
@Composable
fun MusicPlayerDialog(onDismiss: () -> Unit, onTileOptions: (() -> Unit)? = null, onOpened: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val store = ctx.app.store
    val state by store.state.collectAsState()
    val apps = remember { com.broadsheet.launcher.data.MusicApps.installed(ctx) }
    PaperDialog("Music player", onDismiss) {
        BasicText("Opened when you tap the music tile with nothing playing.", style = inkText(14, color = p.inkSoft))
        Spacer(Modifier.height(6.dp))
        if (apps.isEmpty()) BasicText("No music apps found on this phone.", style = inkText(15))
        apps.forEach { a ->
            ChoiceRow(a.label, state.settings.musicPlayer == a.packageName) {
                store.updateSettings { it.copy(musicPlayer = a.packageName) }
                onDismiss()
                if (com.broadsheet.launcher.data.MusicApps.open(ctx, a.packageName)) onOpened(a.label)
            }
        }
        if (state.settings.musicPlayer != null) ChoiceRow("None: ask each time") {
            store.updateSettings { it.copy(musicPlayer = null) }; onDismiss()
        }
        onTileOptions?.let { ChoiceRow("Tile options (move, resize, remove)…", onClick = it) }
    }
}
