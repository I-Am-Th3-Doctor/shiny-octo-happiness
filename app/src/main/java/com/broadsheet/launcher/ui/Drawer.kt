package com.broadsheet.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.AppEntry
import kotlin.math.roundToInt

/**
 * Swipe-up drawer: every app, alphabetical, one line each. Type to filter; Enter opens the
 * first match. Long-press a name for its options.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDrawer(
    focusSearch: Boolean,
    safePadding: PaddingValues,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddToHome: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val appsRepo = ctx.app.apps
    val all by appsRepo.apps.collectAsState()
    val state by ctx.app.store.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    val visible = remember(all, state.apps, query) {
        val list = all.filter { state.apps[it.key]?.hidden != true }
            .map { it to appsRepo.labelOf(it.key) }
            .sortedBy { it.second.lowercase() }
        if (query.isBlank()) list.map { it.first }
        else {
            val q = query.trim().lowercase()
            val starts = list.filter { it.second.lowercase().startsWith(q) }
            val words = list.filter { (_, l) -> l.lowercase().split(' ', '-', '.').any { w -> w.startsWith(q) } } - starts.toSet()
            val contains = list.filter { it.second.lowercase().contains(q) } - starts.toSet() - words.toSet()
            (starts + words + contains).map { it.first }
        }
    }

    fun launch(e: AppEntry) {
        if (appsRepo.launch(e.key)) { keyboard?.hide(); onClose() }
    }

    LaunchedEffect(focusSearch) {
        if (focusSearch) { focus.requestFocus(); keyboard?.show() }
    }
    BackHandler { if (menuFor != null) menuFor = null else { keyboard?.hide(); onClose() } }

    // Pull down from the top of the list to close.
    val listState = rememberLazyListState()
    var pull by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val closeAt = with(density) { 96.dp.toPx() }
    val nested = remember(listState) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    pull += available.y
                    if (pull > closeAt) { pull = 0f; keyboard?.hide(); onClose() }
                    return available
                }
                if (available.y < 0 || consumed.y != 0f) pull = 0f
                return Offset.Zero
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(p.paper)
            .padding(safePadding).imePadding()
            .padding(horizontal = 20.dp)
            .offset { IntOffset(0, (pull * 0.4f).roundToInt()) }
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            InkTextField(
                value = query,
                onChange = { query = it },
                placeholder = "Type to search",
                size = 24,
                modifier = Modifier.weight(1f).focusRequester(focus).onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyUp && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                        visible.firstOrNull()?.let { launch(it) }; true
                    } else false
                },
                onDone = { visible.firstOrNull()?.let { launch(it) } },
            )
            if (query.isNotEmpty()) {
                Spacer(Modifier.width(10.dp))
                BasicText("×", style = labelText(24), modifier = Modifier.tap { query = "" }.padding(6.dp))
            }
        }
        Spacer(Modifier.heightIn(min = 6.dp))
        LazyColumn(Modifier.fillMaxSize().nestedScroll(nested), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(visible, key = { it.key }) { e ->
                val label = appsRepo.labelOf(e.key)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                            onClick = { launch(e) },
                            onLongClick = { keyboard?.hide(); menuFor = e },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val first = visible.firstOrNull() == e && query.isNotBlank()
                    if (first) {
                        Box(Modifier.width(4.dp).heightIn(min = 26.dp).background(p.accent))
                        Spacer(Modifier.width(10.dp))
                    }
                    BasicText(
                        label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = inkText(24, if (first) FontWeight.SemiBold else FontWeight.Normal),
                    )
                    if (e.isWork) {
                        Spacer(Modifier.width(8.dp))
                        BasicText("WORK", style = labelText(11, p.inkSoft))
                    }
                }
            }
            item(key = "__settings") {
                Box(Modifier.fillMaxWidth().padding(top = 18.dp).rule(p.ink, top = true).padding(top = 14.dp)) {
                    BasicText("Broadsheet settings", style = inkText(18, color = p.inkSoft), modifier = Modifier.tap(onClick = onOpenSettings).padding(vertical = 8.dp))
                }
            }
        }
    }

    menuFor?.let { e ->
        AppMenu(
            appKey = e.key,
            onDismiss = { menuFor = null },
            onAddToHome = { onAddToHome(e.key); menuFor = null },
        )
    }
}

/**
 * Six most-used apps in a small panel centred on the spot the user touched, clamped so it
 * never runs under the screen edges, status bar or navigation bar.
 */
@Composable
fun TopSixPanel(anchor: Offset, screen: IntSize, safePadding: PaddingValues, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val density = LocalDensity.current
    val apps = remember { ctx.app.apps.topSix() }
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    BackHandler(onBack = onDismiss)

    val layoutDir = androidx.compose.ui.platform.LocalLayoutDirection.current
    fun Dp.px() = with(density) { this@px.roundToPx() }
    val margin = 8.dp.px()
    val minX = safePadding.calculateLeftPadding(layoutDir).px() + margin
    val maxX = screen.width - safePadding.calculateRightPadding(layoutDir).px() - margin
    val minY = safePadding.calculateTopPadding().px() + margin
    val maxY = screen.height - safePadding.calculateBottomPadding().px() - margin
    val x = (anchor.x.roundToInt() - panelSize.width / 2).coerceIn(minX, (maxX - panelSize.width).coerceAtLeast(minX))
    val y = (anchor.y.roundToInt() - panelSize.height / 2).coerceIn(minY, (maxY - panelSize.height).coerceAtLeast(minY))

    Box(Modifier.fillMaxSize().tap(onClick = onDismiss)) {
        Column(
            Modifier
                .offset { IntOffset(x, y) }
                .widthIn(min = 200.dp, max = 260.dp)
                .onSizeChanged {
                    if (panelSize == IntSize.Zero && it != IntSize.Zero) GestureLog.log(
                        "Top-six panel shown at (${anchor.x.roundToInt()}, ${anchor.y.roundToInt()}) with ${apps.size} apps" +
                            if (apps.isEmpty()) " (no top-six apps found; set them in Settings › Top six)" else ""
                    )
                    panelSize = it
                }
                .background(p.paper).border(2.dp, p.ink)
                .tap { }  // taps inside the panel don't dismiss it
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            BasicText("TOP SIX", style = labelText(12, p.accent))
            Spacer(Modifier.heightIn(min = 4.dp))
            if (apps.isEmpty()) BasicText("Nothing yet", style = inkText(18, color = p.inkSoft), modifier = Modifier.padding(vertical = 10.dp))
            apps.forEach { e ->
                BasicText(
                    ctx.app.apps.labelOf(e.appKey, e.role),
                    style = inkText(20),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().tap {
                        ctx.app.apps.launch(e.appKey); onDismiss()
                    }.padding(vertical = 9.dp),
                )
            }
        }
    }
}
