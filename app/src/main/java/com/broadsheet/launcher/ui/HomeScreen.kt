package com.broadsheet.launcher.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.ActionType
import com.broadsheet.launcher.data.Gesture
import com.broadsheet.launcher.data.Grid
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.data.Page
import com.broadsheet.launcher.data.Tile
import com.broadsheet.launcher.data.TileType
import com.broadsheet.launcher.data.UpcomingEvent
import com.broadsheet.launcher.data.WeatherRepository
import com.broadsheet.launcher.data.target
import com.broadsheet.launcher.service.LockAccessibilityService
import com.broadsheet.launcher.ui.tiles.AppTile
import com.broadsheet.launcher.ui.tiles.BatteryTile
import com.broadsheet.launcher.ui.tiles.CalendarTile
import com.broadsheet.launcher.ui.tiles.ClockTile
import com.broadsheet.launcher.ui.tiles.LocalSettings
import com.broadsheet.launcher.ui.tiles.MusicTile
import com.broadsheet.launcher.ui.tiles.PictureTile
import com.broadsheet.launcher.ui.tiles.QuoteTile
import com.broadsheet.launcher.ui.tiles.SearchTile
import com.broadsheet.launcher.ui.tiles.SignalTile
import com.broadsheet.launcher.ui.tiles.StorageTile
import com.broadsheet.launcher.ui.tiles.WeatherTile
import com.broadsheet.launcher.ui.tiles.rememberNow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val GAP = 6.dp

/** Decides day or night for the whole page. */
fun isNightNow(state: LauncherState, now: Long): Boolean = when (state.settings.nightMode) {
    NightMode.OFF -> false
    NightMode.ALWAYS -> true
    NightMode.AUTO -> WeatherRepository.isNight(state.weather, now) ?: false
}

@Composable
fun HomeRoot(activity: HomeActivity) {
    val ctx = LocalContext.current
    val state by ctx.app.store.state.collectAsState()
    val now by rememberNow()
    val night = isNightNow(state, now)
    LaunchedEffect(state.settings.showStatusBar, night) { activity.applySystemBars(state.settings.showStatusBar, night) }
    // Settings › Wallpaper: keep the system wallpaper on the day or night print with the page.
    LaunchedEffect(night, state.wallpaper.applied) { com.broadsheet.launcher.data.Wallpapers.syncNight(ctx, ctx.app.store, night) }
    BroadsheetTheme(Color(state.settings.accent), night) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSettings provides state.settings) {
            HomeScreen(activity, state)
        }
    }
}

/** Something to show briefly at the foot of the page (instead of a system toast). */
private data class Notice(val text: String, val id: Long = System.nanoTime())

@Composable
fun HomeScreen(activity: HomeActivity, state: LauncherState) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val density = LocalDensity.current
    val store = ctx.app.store
    val settings = state.settings
    val scope = rememberCoroutineScope()

    var drawerOpen by remember { mutableStateOf(false) }
    var drawerFocusSearch by remember { mutableStateOf(false) }
    var topSixAt by remember { mutableStateOf<Offset?>(null) }
    var editMode by remember { mutableStateOf(false) }
    var menuTile by remember { mutableStateOf<Pair<Int, Tile>?>(null) }
    var addTileOpen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var nextUp by remember { mutableStateOf<UpcomingEvent?>(null) }
    var slotPicking by remember { mutableStateOf<Int?>(null) }
    var playerPickerFor by remember { mutableStateOf<Pair<Int, Tile>?>(null) }

    val pagerState = rememberPagerState { state.pages.size }

    // Home pressed while already home: close everything, back to page one.
    val homePresses = activity.homePresses.intValue
    LaunchedEffect(homePresses) {
        if (homePresses == 0) return@LaunchedEffect
        if (!drawerOpen && topSixAt == null && !editMode) pagerState.animateScrollToPage(0)
        drawerOpen = false; topSixAt = null; editMode = false; menuTile = null; addTileOpen = false
    }
    LaunchedEffect(settings.layoutLocked) { if (settings.layoutLocked) editMode = false }
    LaunchedEffect(notice) { if (notice != null) { delay(3500); notice = null } }

    // Next Up: poll the calendar while the home screen is visible.
    var resumed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        // Step 1 of the gesture trace: the assignments as saved, read fresh on every return home.
        val g = store.state.value.settings.gestures
        GestureLog.log("Home shown. Gestures: " + Gesture.entries.mapNotNull { x ->
            g[x]?.takeIf { it.type != ActionType.NONE }?.let { "${x.title} → ${it.type.title}" }
        }.joinToString("; ").ifEmpty { "none assigned" })
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(resumed, state.dismissedEvents) {
        while (resumed) {
            nextUp = ctx.app.calendar.nextUp(state.dismissedEvents)
            delay(30_000)
        }
    }

    fun perform(action: ActionType, appKey: String?, at: Offset) {
        // Read the live settings, never a copy from when the gesture detector was attached.
        val live = store.state.value.settings
        when (action) {
            ActionType.NONE -> Unit
            ActionType.TOP_SIX -> {
                GestureLog.log("Top-six panel requested at (${at.x.roundToInt()}, ${at.y.roundToInt()})")
                topSixAt = at
            }
            ActionType.SEARCH -> { drawerFocusSearch = true; drawerOpen = true }
            ActionType.DRAWER -> { drawerFocusSearch = false; drawerOpen = true }
            ActionType.CALENDAR -> ctx.app.calendar.openCalendar()
            ActionType.APP -> if (appKey == null || !ctx.app.apps.launch(appKey)) notice = Notice("That app isn't installed")
            ActionType.LOCK -> when {
                !live.lockEnabled -> notice = Notice("Double-tap to lock is off. Turn it on in Settings › Gestures.")
                !LockAccessibilityService.isRunning -> notice = Notice("Turn on “Broadsheet: double-tap to lock” in Android’s Accessibility settings.")
                else -> LockAccessibilityService.lock()
            }
        }
    }

    // Gesture -> action, looked up when the gesture happens (so Settings changes apply at once).
    val onGestureLatest by rememberUpdatedState { gesture: Gesture, at: Offset ->
        val a = store.state.value.settings.gestures[gesture] ?: com.broadsheet.launcher.data.GestureAction()
        GestureLog.log("${gesture.title} detected at (${at.x.roundToInt()}, ${at.y.roundToInt()}) → ${a.type.title}")
        perform(a.type, a.appKey, at)
    }

    // ---- Layout measurement (re-done whenever size, density or fold posture changes).
    val foldState = activity.foldState.value
    val layoutDir = LocalLayoutDirection.current
    val statusInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout)
    val safePadding = (if (settings.showStatusBar) statusInsets else WindowInsets.displayCutout)
        .union(WindowInsets.navigationBars).asPaddingValues()
    val sysGestures = WindowInsets.systemGestures
    val tileBounds = remember { mutableStateMapOf<String, TileHit>() }
    val currentPage = pagerState.currentPage
    val tileBoundsNow by rememberUpdatedState(tileBounds.filterKeys { it.startsWith("$currentPage/") }.values.toList())

    val imageWallpaper = state.wallpaper.applied?.takeIf { it != com.broadsheet.launcher.data.WallpaperChoice.PAPER }
    BoxWithConstraints(Modifier.fillMaxSize().background(p.paper)) {
        // The applied Broadsheet wallpaper, drawn by the page itself (the window stays opaque).
        if (imageWallpaper != null) WallpaperBackground(imageWallpaper, Modifier.fillMaxSize())
        androidx.compose.runtime.CompositionLocalProvider(com.broadsheet.launcher.ui.tiles.LocalPaperTiles provides (imageWallpaper != null)) {
        val size = IntSize(constraints.maxWidth, constraints.maxHeight)
        val metrics = remember(size, density, foldState, sysGestures.getLeft(density, layoutDir), sysGestures.getBottom(density)) {
            GestureMetrics(
                size, density.density,
                sysGestures.getLeft(density, layoutDir), sysGestures.getTop(density),
                sysGestures.getRight(density, layoutDir), sysGestures.getBottom(density),
            )
        }
        val g = settings.gestures
        fun assigned(x: Gesture) = (g[x]?.type ?: ActionType.NONE) != ActionType.NONE
        val config = GestureConfig(
            doubleTap = assigned(Gesture.DOUBLE_TAP),
            tripleTap = assigned(Gesture.TRIPLE_TAP),
            longPress = assigned(Gesture.LONG_PRESS),
            enabled = !editMode && !drawerOpen && topSixAt == null,
        )
        // Horizontal swipes flip pages unless the user gave them an action.
        val pagerSwipe = !editMode && state.pages.size > 1 && !assigned(Gesture.SWIPE_LEFT) && !assigned(Gesture.SWIPE_RIGHT)

        Box(
            Modifier.fillMaxSize().homeGestures(
                metrics, config, scope,
                longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
                doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong().coerceAtLeast(250L),
                hitTest = { pt, forLongPress ->
                    tileBoundsNow.firstOrNull { it.rect.contains(pt) && (forLongPress || !it.type.passesTaps) }?.type?.title
                },
                onGesture = { gesture, at -> onGestureLatest(gesture, at) },
                onLog = { GestureLog.log(it) },
            )
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = pagerSwipe,
                modifier = Modifier.fillMaxSize().padding(safePadding).padding(horizontal = 12.dp, vertical = 10.dp)
                    .padding(bottom = if (state.pages.size > 1 || editMode) 22.dp else 0.dp)
                    .padding(bottom = if (editMode) 56.dp else 0.dp),
                key = { it },
            ) { pageIndex ->
                val page = state.pages.getOrNull(pageIndex) ?: Page()
                PageGrid(
                    page = page,
                    cols = settings.columns,
                    rows = settings.rows,
                    editMode = editMode,
                    nextUp = nextUp,
                    onBounds = { id, r, type -> tileBounds["$pageIndex/$id"] = TileHit(r, type) },
                    onPickSlot = { slotPicking = it },
                    onPickPlayer = { t -> playerPickerFor = pageIndex to t },
                    onForget = { id -> tileBounds.remove("$pageIndex/$id") },
                    onTileMenu = { t -> menuTile = pageIndex to t },
                    onMoveOrResize = { updated ->
                        store.update { s ->
                            val pages = s.pages.toMutableList()
                            val pg = pages[pageIndex]
                            if (!Grid.fits(updated, pg.tiles, settings.columns, settings.rows)) return@update s
                            pages[pageIndex] = pg.copy(tiles = pg.tiles.map { if (it.id == updated.id) updated else it })
                            s.copy(pages = pages)
                        }
                    },
                    onRemove = { t ->
                        store.update { s ->
                            val pages = s.pages.toMutableList()
                            pages[pageIndex] = pages[pageIndex].copy(tiles = pages[pageIndex].tiles.filter { it.id != t.id })
                            s.copy(pages = pages)
                        }
                    },
                    onNotice = { notice = Notice(it) },
                )
            }

            // Page numbers, printed small at the foot. Tap to turn the page.
            if (state.pages.size > 1 || editMode) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(safePadding).padding(bottom = if (editMode) 60.dp else 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    state.pages.indices.forEach { i ->
                        BasicText(
                            "${i + 1}",
                            style = labelText(15, if (i == pagerState.currentPage) p.accent else p.inkSoft),
                            modifier = Modifier.tap { scope.launch { pagerState.animateScrollToPage(i) } }.padding(4.dp),
                        )
                    }
                }
            }

            if (editMode) {
                EditBar(
                    Modifier.align(Alignment.BottomCenter).padding(safePadding).padding(8.dp),
                    onAddTile = { addTileOpen = true },
                    onAddPage = {
                        store.update { it.copy(pages = it.pages + Page()) }
                        scope.launch { delay(50); pagerState.animateScrollToPage(state.pages.size) }
                    },
                    onDeletePage = {
                        val idx = pagerState.currentPage
                        if (state.pages.size <= 1) notice = Notice("The first page can't be removed")
                        else if (state.pages[idx].tiles.isNotEmpty()) notice = Notice("Remove this page's tiles first")
                        else store.update { s -> s.copy(pages = s.pages.filterIndexed { i, _ -> i != idx }) }
                    },
                    onLock = {
                        store.updateSettings { it.copy(layoutLocked = true) }
                        editMode = false
                        notice = Notice("Layout locked")
                    },
                    onDone = { editMode = false },
                )
                BackHandler { editMode = false }
            }

            notice?.let { n ->
                BasicText(
                    n.text,
                    style = inkText(15, color = p.paper),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(safePadding).padding(bottom = 72.dp, start = 24.dp, end = 24.dp)
                        .background(p.ink).padding(horizontal = 16.dp, vertical = 10.dp).tap { notice = null },
                )
            }
        }

        // Settings › Gestures › Show gesture log: the trace, printed at the top of the page.
        if (settings.showGestureLog) {
            val lines by GestureLog.lines.collectAsState()
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.TopCenter).padding(safePadding).padding(horizontal = 12.dp, vertical = 4.dp)
                    .fillMaxWidth().background(p.ink.copy(alpha = 0.88f)).padding(8.dp)
            ) {
                BasicText("GESTURE LOG", style = labelText(11, p.accent))
                (lines.ifEmpty { listOf("Nothing yet. Try the gesture on the page.") }).forEach {
                    BasicText(it, style = inkText(12, color = p.paper))
                }
            }
        }

        // ---- Overlays
        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInVertically(tween(260)) { it / 3 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
        ) {
            AppDrawer(
                focusSearch = drawerFocusSearch,
                safePadding = safePadding,
                onClose = { drawerOpen = false },
                onOpenSettings = { drawerOpen = false; activity.openSettings() },
                onAddToHome = { key ->
                    val page = addAppTileAnywhere(store, pagerState.currentPage, settings.columns, settings.rows, key)
                    notice = Notice("Added to page ${page + 1}")
                },
            )
        }

        topSixAt?.let { at ->
            TopSixPanel(
                anchor = at,
                screen = size,
                safePadding = safePadding,
                onDismiss = { topSixAt = null },
            )
        }
    }

    menuTile?.let { (pageIndex, tile) ->
        TileMenu(
            tile = tile,
            pageIndex = pageIndex,
            pageCount = state.pages.size,
            locked = settings.layoutLocked,
            onDismiss = { menuTile = null },
            onEditLayout = { menuTile = null; editMode = true },
            onOpenSettings = { menuTile = null; activity.openSettings() },
            onNotice = { notice = Notice(it) },
        )
    }

    playerPickerFor?.let { pt ->
        MusicPlayerDialog(
            onDismiss = { playerPickerFor = null },
            onTileOptions = { playerPickerFor = null; menuTile = pt },
        )
    }
    slotPicking?.let { i ->
        AppPickerDialog("Top six, slot ${i + 1}", { slotPicking = null }) { key -> setTopSixSlot(store, i, key); slotPicking = null }
    }

    if (addTileOpen) {
        AddTileDialog(
            onDismiss = { addTileOpen = false },
            onAdd = { type, appKey ->
                addTileOpen = false
                val ok = addTile(store, pagerState.currentPage, settings.columns, settings.rows, type, appKey)
                if (!ok) notice = Notice("No room on this page. Add a page or make space.")
            },
        )
    }

    }
    }

fun addTile(store: com.broadsheet.launcher.data.Store, pageIndex: Int, cols: Int, rows: Int, type: TileType, appKey: String?): Boolean {
    var ok = false
    store.update { s ->
        val pages = s.pages.toMutableList()
        val idx = pageIndex.coerceIn(0, pages.lastIndex)
        val pg = pages[idx]
        // Try the tile's natural size first, then smaller.
        val sizes = listOf(type.defaultW to type.defaultH, type.defaultW to 1, 2 to 1, 1 to 1).distinct()
        for ((w, h) in sizes) {
            val ww = w.coerceAtMost(cols)
            val spot = Grid.findSpot(ww, h, pg, cols, rows) ?: continue
            pages[idx] = pg.copy(tiles = pg.tiles + Tile(Grid.newId(), type, spot.first, spot.second, ww, h, appKey))
            ok = true
            return@update s.copy(pages = pages)
        }
        s
    }
    return ok
}

/**
 * Adds an app tile on [preferredPage] if there's room, else the first page with room, else a
 * new page. Returns the page it landed on.
 */
fun addAppTileAnywhere(store: com.broadsheet.launcher.data.Store, preferredPage: Int, cols: Int, rows: Int, appKey: String): Int {
    var landed = 0
    store.update { s ->
        val pages = s.pages.toMutableList()
        val order = listOf(preferredPage.coerceIn(0, pages.lastIndex)) + pages.indices.filter { it != preferredPage }
        val w = TileType.APP.defaultW.coerceAtMost(cols)
        for (i in order) {
            val spot = Grid.findSpot(w, 1, pages[i], cols, rows) ?: continue
            pages[i] = pages[i].copy(tiles = pages[i].tiles + Tile(Grid.newId(), TileType.APP, spot.first, spot.second, w, 1, appKey))
            landed = i
            return@update s.copy(pages = pages)
        }
        pages += Page(listOf(Tile(Grid.newId(), TileType.APP, 0, 0, w, 1, appKey)))
        landed = pages.lastIndex
        s.copy(pages = pages)
    }
    return landed
}

@Composable
internal fun PageGrid(
    page: Page,
    cols: Int,
    rows: Int,
    editMode: Boolean,
    nextUp: UpcomingEvent?,
    onBounds: (String, Rect, TileType) -> Unit,
    onPickSlot: (Int) -> Unit,
    onPickPlayer: (Tile) -> Unit = {},
    onForget: (String) -> Unit,
    onTileMenu: (Tile) -> Unit,
    onMoveOrResize: (Tile) -> Unit,
    onRemove: (Tile) -> Unit,
    onNotice: (String) -> Unit,
) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gapPx = with(density) { GAP.toPx() }
        val cellW = (constraints.maxWidth - gapPx * (cols - 1)) / cols
        val cellH = (constraints.maxHeight - gapPx * (rows - 1)) / rows
        val pitchX = cellW + gapPx
        val pitchY = cellH + gapPx

        if (editMode) {
            // Faint cell guides while editing.
            Box(Modifier.fillMaxSize().drawBehind {
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                for (r in 0 until rows) for (c in 0 until cols) {
                    drawRect(p.ink.copy(alpha = 0.25f), Offset(c * pitchX, r * pitchY), androidx.compose.ui.geometry.Size(cellW, cellH),
                        style = Stroke(1f, pathEffect = dash))
                }
            })
        }

        for (tile in page.tiles) {
            androidx.compose.runtime.key(tile.id) {
                var drag by remember { mutableStateOf(Offset.Zero) }
                var resize by remember { mutableStateOf(Offset.Zero) }
                val w = tile.w * cellW + (tile.w - 1) * gapPx
                val h = tile.h * cellH + (tile.h - 1) * gapPx
                val x = tile.col * pitchX
                val y = tile.row * pitchY
                val shownW = (w + resize.x).coerceAtLeast(cellW * 0.6f)
                val shownH = (h + resize.y).coerceAtLeast(cellH * 0.6f)
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onForget(tile.id) } }

                Box(
                    Modifier
                        .offset { IntOffset((x + drag.x).roundToInt(), (y + drag.y).roundToInt()) }
                        .size(with(density) { shownW.toDp() }, with(density) { shownH.toDp() })
                        .zIndex(if (drag != Offset.Zero || resize != Offset.Zero) 1f else 0f)
                        .onGloballyPositioned { onBounds(tile.id, it.boundsInRoot(), tile.type) }
                ) {
                    TileContent(tile, nextUp, onLongClick = { onTileMenu(tile) }, onNotice = onNotice, onPickSlot = onPickSlot,
                        onPickPlayer = { onPickPlayer(tile) })

                    if (editMode) {
                        // Move: drag the body.
                        Box(
                            Modifier.fillMaxSize()
                                .border(2.dp, p.accent)
                                .background(p.paper.copy(alpha = 0.35f))
                                .pointerInput(tile, pitchX, pitchY) {
                                    detectDragGestures(
                                        onDrag = { c, d -> c.consume(); drag += d },
                                        onDragEnd = {
                                            val nc = (tile.col + (drag.x / pitchX).roundToInt())
                                            val nr = (tile.row + (drag.y / pitchY).roundToInt())
                                            onMoveOrResize(tile.copy(col = nc, row = nr))
                                            drag = Offset.Zero
                                        },
                                        onDragCancel = { drag = Offset.Zero },
                                    )
                                }
                        )
                        // Remove.
                        Box(
                            Modifier.align(Alignment.TopEnd).size(30.dp).background(p.accent).tap { onRemove(tile) },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("×", style = labelText(18, p.paper)) }
                        // Resize / merge cells: drag the corner.
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(30.dp).background(p.ink)
                                .pointerInput(tile, pitchX, pitchY) {
                                    detectDragGestures(
                                        onDrag = { c, d -> c.consume(); resize += d },
                                        onDragEnd = {
                                            val nw = ((w + resize.x + gapPx) / pitchX).roundToInt().coerceAtLeast(1)
                                            val nh = ((h + resize.y + gapPx) / pitchY).roundToInt().coerceAtLeast(1)
                                            onMoveOrResize(tile.copy(w = nw, h = nh))
                                            resize = Offset.Zero
                                        },
                                        onDragCancel = { resize = Offset.Zero },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("⤡", style = labelText(16, p.paper)) }
                    }
                }

                // Where the tile will land.
                if (drag != Offset.Zero || resize != Offset.Zero) {
                    val nc = tile.col + (drag.x / pitchX).roundToInt()
                    val nr = tile.row + (drag.y / pitchY).roundToInt()
                    val nw = if (resize != Offset.Zero) ((w + resize.x + gapPx) / pitchX).roundToInt().coerceAtLeast(1) else tile.w
                    val nh = if (resize != Offset.Zero) ((h + resize.y + gapPx) / pitchY).roundToInt().coerceAtLeast(1) else tile.h
                    val target = tile.copy(col = nc, row = nr, w = nw, h = nh)
                    val ok = Grid.fits(target, page.tiles, cols, rows)
                    Box(
                        Modifier.offset { IntOffset((nc * pitchX).roundToInt(), (nr * pitchY).roundToInt()) }
                            .size(with(density) { (nw * cellW + (nw - 1) * gapPx).toDp() }, with(density) { (nh * cellH + (nh - 1) * gapPx).toDp() })
                            .drawBehind {
                                drawRect(if (ok) p.ink else p.accent, style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
                            }
                    )
                }
            }
        }

    }
}

@Composable
private fun TileContent(tile: Tile, nextUp: UpcomingEvent?, onLongClick: () -> Unit, onNotice: (String) -> Unit, onPickSlot: (Int) -> Unit, onPickPlayer: () -> Unit = {}) {
    val ctx = LocalContext.current
    val apps = ctx.app.apps
    fun start(intent: Intent) = try { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    when (tile.type) {
        TileType.CLOCK -> ClockTile(onClick = { start(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }, onLongClick = onLongClick)
        TileType.CALENDAR -> CalendarTile(
            nextUp = nextUp,
            onOpenCalendar = { ctx.app.calendar.openCalendar() },
            onOpenEvent = { ctx.app.calendar.openEvent(it) },
            onDismissEvent = { e -> ctx.app.store.update { s -> s.copy(dismissedEvents = (s.dismissedEvents + e.instanceKey).toList().takeLast(200).toSet()) } },
            onLongClick = onLongClick,
        )
        TileType.WEATHER -> WeatherTile(onLongClick, onOpen = { start(Intent(ctx, com.broadsheet.launcher.ui.detail.WeatherActivity::class.java)) })
        // Long-press on the music tile: choose its player (the picker leads on to the tile's menu).
        TileType.MUSIC -> MusicTile(onLongClick = onPickPlayer, onNeedAccess = {
            start(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            onNotice("Allow “Broadsheet music controls”. It only sees what's playing.")
        }, onPickPlayer = onPickPlayer)
        TileType.BATTERY -> BatteryTile({ start(Intent(ctx, com.broadsheet.launcher.ui.detail.BatteryActivity::class.java)) }, onLongClick)
        TileType.SIGNAL -> SignalTile({ start(Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS)) }, onLongClick)
        TileType.STORAGE -> StorageTile({ start(Intent(AndroidSettings.ACTION_INTERNAL_STORAGE_SETTINGS)) }, onLongClick)
        TileType.QUOTE -> QuoteTile(onLongClick)
        TileType.PICTURE -> PictureTile(onLongClick)
        TileType.SEARCH -> SearchTile({ openWebSearch(ctx) }, onLongClick)
        TileType.APP -> {
            val st by ctx.app.store.state.collectAsState()
            val key = tile.target(st)?.appKey
            AppTile(tile, onClick = {
                when {
                    // An empty (or uninstalled) top-six slot: tap to choose its app.
                    tile.slot != null && (key == null || apps.entry(key) == null) -> onPickSlot(tile.slot)
                    key == null || !apps.launch(key) -> onNotice("That app isn't installed")
                }
            }, onLongClick = onLongClick)
        }
    }
}

fun openWebSearch(ctx: android.content.Context) {
    val google = Intent(Intent.ACTION_WEB_SEARCH).setPackage("com.google.android.googlequicksearchbox")
    val gsa = Intent("android.search.action.GLOBAL_SEARCH").setPackage("com.google.android.googlequicksearchbox")
    for (i in listOf(gsa, google, Intent(Intent.ACTION_WEB_SEARCH))) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
    }
}

@Composable
private fun EditBar(
    modifier: Modifier,
    onAddTile: () -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit,
    onLock: () -> Unit,
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        modifier.fillMaxWidth().background(p.paper).border(2.dp, p.ink).padding(6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InkButton("Add tile", onClick = onAddTile)
        InkButton("Add page", onClick = onAddPage)
        InkButton("Remove page", onClick = onDeletePage)
        InkButton("Lock", onClick = onLock)
        Spacer(Modifier.width(4.dp))
        InkButton("Done", accent = true, onClick = onDone)
    }
}

/** Where a tile is, for telling empty paper from tiles. */
data class TileHit(val rect: Rect, val type: TileType)

/** Tiles with no tap action of their own: taps on them count as taps on the paper. */
val TileType.passesTaps get() = this == TileType.PICTURE
