package dev.searchlight.lookout.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.search.AppEntry
import dev.searchlight.lookout.search.AppRow
import dev.searchlight.lookout.search.CalcRow
import dev.searchlight.lookout.search.ScreenHitRow
import dev.searchlight.lookout.search.ScreenStatusRow
import dev.searchlight.lookout.search.ContactRow
import dev.searchlight.lookout.search.ConvRow
import dev.searchlight.lookout.search.DayRow
import dev.searchlight.lookout.search.DidYouMeanRow
import dev.searchlight.lookout.search.EventRow
import dev.searchlight.lookout.search.HandoffRow
import dev.searchlight.lookout.search.HeaderRow
import dev.searchlight.lookout.search.HintRow
import dev.searchlight.lookout.search.PermissionRow
import dev.searchlight.lookout.search.Row as ResultRow
import dev.searchlight.lookout.search.SearchController
import dev.searchlight.lookout.search.SettingRow
import dev.searchlight.lookout.search.SwitchRow
import dev.searchlight.lookout.search.TabsRow
import dev.searchlight.lookout.system.SwitchKind
import dev.searchlight.lookout.system.Switches
import dev.searchlight.lookout.system.Torch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** Where the pill sits on screen (dp, in the search window's coordinates). The card grows from here. */
@Immutable
data class PillAnchor(
    val centerX: Float, val top: Float, val w: Float, val h: Float,
    /** Where the card's top ends up; differs from [top] when search peels out of the bubble. */
    val settleTop: Float = top,
    /** The colour the card starts as (the bubble's body); null = the island's. */
    val startColor: Long? = null,
)

/**
 * The pill "peels" open downward into the search card. [closing] runs the reverse spring,
 * then [onClosed] fires so the host can remove the window.
 */
@Composable
fun SearchScreen(
    anchor: PillAnchor,
    controller: SearchController,
    closing: Boolean,
    onRequestClose: () -> Unit,
    onClosed: () -> Unit,
) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(closing) {
        if (!closing) p.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 360f))
        else {
            p.animateTo(0f, spring(dampingRatio = 1f, stiffness = 650f))
            onClosed()
        }
    }
    val pv = p.value
    val pc = pv.coerceIn(0f, 1f)
    val scheme = MaterialTheme.colorScheme
    val pillColors = LocalPillColors.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxW = maxWidth
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f * pc))
                .pointerInput(Unit) { detectTapGestures { onRequestClose() } }
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = {
                        if (total < -40.dp.toPx()) onRequestClose()
                    }) { _, d -> total += d }
                },
        )
        Box(Modifier.fillMaxSize().imePadding()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val avail = maxHeight
                val cardW = min(maxW - 24.dp, 560.dp)
                val width = lerp(anchor.w.dp, cardW, pv)
                val targetCx = anchor.centerX.dp.coerceIn(cardW / 2 + 12.dp, maxW - cardW / 2 - 12.dp)
                val cx = lerp(anchor.centerX.dp, targetCx, pv)
                val top = lerp(anchor.top.dp, anchor.settleTop.dp, pv)
                val maxCardH = (avail - anchor.settleTop.dp - 12.dp).coerceAtLeast(anchor.h.dp + 60.dp)
                val corner = lerp((minOf(anchor.w, anchor.h) / 2).dp, 28.dp, pc)
                val shape = RoundedCornerShape(corner)
                val bg = lerpColor(anchor.startColor?.let { Color(it) } ?: pillColors.bg, scheme.surfaceContainer, pc)
                Box(
                    Modifier
                        .offset(x = cx - width / 2, y = top)
                        .width(width)
                        .clip(shape)
                        .background(bg)
                        // Swallow taps on blank card areas so they don't reach the dismiss scrim.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .layout { measurable, constraints ->
                            val pl = measurable.measure(constraints.copy(minHeight = 0))
                            val hPx = (anchor.h.dp.toPx() + (pl.height - anchor.h.dp.toPx()) * pv).roundToInt().coerceAtLeast(1)
                            layout(pl.width, hPx) { pl.place(0, 0) }
                        },
                ) {
                    Column(
                        Modifier
                            .heightIn(max = maxCardH)
                            .graphicsLayer { alpha = ((pv - 0.28f) / 0.72f).coerceIn(0f, 1f) },
                    ) {
                        SearchHeader(anchor, controller, onRequestClose)
                        Results(controller, Modifier.weight(1f, fill = false))
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHeader(anchor: PillAnchor, controller: SearchController, onRequestClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val q by controller.query.collectAsState()
    val result by controller.result.collectAsState()
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { fr.requestFocus() }
        keyboard?.show()
    }
    val torchOn by Torch.on.collectAsState()
    Column(
        Modifier.pointerInput(Unit) {
            var total = 0f
            detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = {
                if (total < -36.dp.toPx()) onRequestClose()
            }) { _, d -> total += d }
        },
    ) {
        // The strip the camera cutout sits in.
        Spacer(Modifier.height((anchor.h + 2f).dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, bottom = 6.dp).height(52.dp)
                .clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHighest),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = scheme.primary, modifier = Modifier.padding(start = 14.dp, end = 10.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text("Search apps, people, settings…", color = scheme.onSurfaceVariant, fontSize = 16.sp, maxLines = 1)
                BasicTextField(
                    value = q,
                    onValueChange = { controller.query.value = it },
                    singleLine = true,
                    textStyle = TextStyle(color = scheme.onSurface, fontSize = 16.sp),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { controller.submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(fr),
                )
            }
            val sw = result.switch
            when {
                sw != null -> {
                    val on = if (sw == SwitchKind.TORCH) torchOn else remember(result) { Switches.isOn(ctx, sw) }
                    IconButton(onClick = { controller.toggle(sw) }) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(if (on) scheme.primary else scheme.surfaceVariant),
                            contentAlignment = Alignment.Center) {
                            Icon(switchIcon(sw), sw.title, tint = if (on) scheme.onPrimary else scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                q.isNotEmpty() -> IconButton(onClick = { controller.query.value = "" }) {
                    Icon(Icons.Rounded.Close, "Clear", tint = scheme.onSurfaceVariant)
                }
                else -> IconButton(onClick = { controller.openLookoutSettings() }) {
                    Icon(Icons.Rounded.Tune, "Lookout settings", tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

fun switchIcon(k: SwitchKind): ImageVector = when (k) {
    SwitchKind.TORCH -> Icons.Rounded.FlashlightOn
    SwitchKind.WIFI -> Icons.Rounded.Wifi
    SwitchKind.BLUETOOTH -> Icons.Rounded.Bluetooth
    SwitchKind.DND -> Icons.Rounded.DoNotDisturbOn
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Results(controller: SearchController, modifier: Modifier) {
    val result by controller.result.collectAsState()
    if (result.rows.isEmpty()) {
        Spacer(Modifier.height(6.dp))
        return
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    LazyColumn(modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
        items(result.rows, key = { it.key }) { row ->
            Box(Modifier.animateItem()) { RowView(row, controller) }
        }
    }
}

/** An "On this screen" match: the surrounding text with the match picked out. */
@Composable
private fun ScreenHitView(hit: dev.searchlight.lookout.screen.ScreenHit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val control = hit.kind == dev.searchlight.lookout.screen.ItemKind.CONTROL
    val text = androidx.compose.ui.text.buildAnnotatedString {
        append(hit.snippet.substring(0, hit.start))
        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = scheme.onSurface,
            background = Color(0x66FFC24D)))
        append(hit.snippet.substring(hit.start, hit.end))
        pop()
        append(hit.snippet.substring(hit.end))
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(if (control) Icons.Rounded.TouchApp else Icons.Rounded.TextFields, scheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(text, fontSize = 15.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = scheme.onSurfaceVariant)
            Text(if (control) "On this screen · tap to press it" else "On this screen · tap to show it",
                fontSize = 12.sp, color = scheme.primary)
        }
    }
}

@Composable
private fun RowView(row: ResultRow, c: SearchController) {
    val scheme = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    when (row) {
        is HeaderRow -> Text(row.title.uppercase(), color = scheme.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
        is HintRow -> Text(row.text, color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        is AppRow -> Item(
            leading = { AppIcon(row.app, 38.dp) },
            title = row.app.label,
            subtitle = when {
                row.alreadyOpen -> "Already open"
                row.learned -> "Learned from your taps"
                else -> row.subtitle
            },
            onClick = { c.launchApp(row.app, row) },
        )
        is DidYouMeanRow -> Item(
            leading = { AppIcon(row.app, 38.dp) },
            title = "Did you mean ${row.app.label}?",
            subtitle = "Tap to open — Lookout will remember",
            onClick = { c.launchApp(row.app, row) },
        )
        is ContactRow -> Item(
            leading = { Initials(row.c.name) },
            title = row.c.name,
            subtitle = listOfNotNull(row.c.label, row.c.number).joinToString(" · "),
            onClick = { c.openContact(row.c) },
            trailing = {
                IconButton({ c.text(row.c) }) { Icon(Icons.AutoMirrored.Rounded.Message, "Text", tint = scheme.primary) }
                IconButton({ c.call(row.c) }) { Icon(Icons.Rounded.Call, "Call", tint = accentColor(dev.searchlight.lookout.data.AccentSlot.CALL)) }
            },
        )
        is DayRow -> Item(
            leading = { RoundIcon(Icons.Rounded.CalendarMonth, scheme.primary) },
            title = row.date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
            subtitle = when (row.count) { 0 -> "No events"; 1 -> "1 event"; else -> "${row.count} events" },
            onClick = { c.openDay(row.date) },
        )
        is EventRow -> {
            val e = row.e
            val fmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            val z = ZoneId.systemDefault()
            val time = if (e.allDay) "All day" else
                "${Instant.ofEpochMilli(e.begin).atZone(z).format(fmt)} – ${Instant.ofEpochMilli(e.end).atZone(z).format(fmt)}"
            Item(
                leading = { Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(5.dp).height(34.dp).clip(RoundedCornerShape(3.dp)).background(Color(e.color or 0xFF000000.toInt())))
                } },
                title = e.title,
                subtitle = listOfNotNull(time, e.location?.takeIf { e.joinUrl == null || !it.startsWith("http") }).joinToString(" · "),
                onClick = { c.openEvent(e) },
                trailing = {
                    if (e.joinUrl != null) FilledTonalButton({ c.join(e.joinUrl) }, Modifier.padding(end = 8.dp)) {
                        Icon(Icons.Rounded.Videocam, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Join")
                    }
                },
            )
        }
        is ScreenHitRow -> ScreenHitView(row.hit) { c.openScreenHit(row.hit) }
        is ScreenStatusRow -> Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (row.unavailable) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Text(row.text, color = scheme.onSurfaceVariant, fontSize = 13.sp)
        }
        is SettingRow -> Item(
            leading = { RoundIcon(Icons.Rounded.Settings, scheme.onSurfaceVariant) },
            title = row.s.title,
            subtitle = "Open in Settings",
            onClick = { c.openSetting(row.s) },
        )
        is SwitchRow -> {
            val torchOn by Torch.on.collectAsState()
            val result by c.result.collectAsState()
            val on = if (row.kind == SwitchKind.TORCH) torchOn else remember(result) { Switches.isOn(ctx, row.kind) }
            val direct = Switches.isDirect(row.kind)
            Item(
                leading = { RoundIcon(switchIcon(row.kind), if (on) scheme.primary else scheme.onSurfaceVariant) },
                title = "${row.kind.title} is ${if (on) "on" else "off"}",
                subtitle = when {
                    row.desired != null && direct -> "Press enter to turn ${if (row.desired) "on" else "off"}"
                    direct -> "Tap the switch, or type “${row.kind.aliases.first()} on” + enter"
                    else -> "Opens the system ${row.kind.title} controls (Android blocks apps from flipping this)"
                },
                onClick = { c.toggle(row.kind) },
                trailing = { Switch(on, { c.toggle(row.kind, it) }, Modifier.padding(end = 12.dp)) },
            )
        }
        is CalcRow -> Item(
            leading = { RoundIcon(Icons.Rounded.Calculate, scheme.primary) },
            title = "= ${row.result}",
            subtitle = "${row.expr} · tap to copy",
            onClick = { c.copy(row.result) },
            big = true,
        )
        is ConvRow -> Item(
            leading = { RoundIcon(Icons.Rounded.SwapHoriz, scheme.primary) },
            title = row.to,
            subtitle = "${row.from} · tap to copy",
            onClick = { c.copy(row.to) },
            big = true,
        )
        is PermissionRow -> Item(
            leading = { RoundIcon(Icons.Rounded.Lock, scheme.primary) },
            title = "Search your ${row.source.title.lowercase()}?",
            subtitle = "Tap to allow access. Turn this source off in Lookout settings to stop asking.",
            onClick = { c.requestPermission(row.permission) },
        )
        is HandoffRow -> Column(Modifier.padding(top = 4.dp)) {
            Item(
                leading = { RoundIcon(Icons.Rounded.Public, scheme.onSurfaceVariant) },
                title = "Search the web for “${row.query}”",
                subtitle = "Opens your browser — Lookout itself never goes online",
                onClick = { c.handoff(row.targets.first(), row.query) },
            )
            val others = row.targets.drop(1)
            if (others.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    others.forEach { h ->
                        AssistChip(onClick = { c.handoff(h, row.query) }, label = { Text("Search ${h.title}") },
                            leadingIcon = {
                                val bmp = remember(h) { h.pkg?.let { LookoutApp.apps.packageIcon(it) } }
                                if (bmp != null) Image(bmp, null, Modifier.size(18.dp))
                            })
                    }
                }
            }
        }
        is TabsRow -> CategoryTabs(row, c)
    }
}

@Composable
private fun Item(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    big: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(title, color = scheme.onSurface, fontSize = if (big) 20.sp else 15.sp,
                fontWeight = if (big) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, color = scheme.onSurfaceVariant, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically) { trailing() }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, tint: Color) {
    Box(Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Initials(name: String) {
    val scheme = MaterialTheme.colorScheme
    val txt = name.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }
    Box(Modifier.size(38.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
        Text(txt, color = scheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
fun AppIcon(app: AppEntry, size: Dp) {
    val bmp by produceState(LookoutApp.apps.cachedIcon(app.key), app.key) {
        if (value == null) value = LookoutApp.apps.icon(app)
    }
    val b = bmp
    if (b != null) Image(b, app.label, Modifier.size(size))
    else Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryTabs(row: TabsRow, c: SearchController) {
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { row.tabs.size }
    val scheme = MaterialTheme.colorScheme
    Column {
        ScrollableTabRow(
            selectedTabIndex = pager.currentPage,
            edgePadding = 12.dp,
            containerColor = Color.Transparent,
            contentColor = scheme.primary,
            divider = {},
        ) {
            row.tabs.forEachIndexed { i, t ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } },
                    text = { Text(t.first, maxLines = 1) },
                    selectedContentColor = scheme.primary, unselectedContentColor = scheme.onSurfaceVariant)
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().height(360.dp)) { page ->
            LazyVerticalGrid(GridCells.Adaptive(78.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                gridItems(row.tabs[page].second, key = { it.key }) { app ->
                    Column(
                        Modifier.clip(RoundedCornerShape(14.dp)).clickable { c.launchApp(app, null) }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppIcon(app, 46.dp)
                        Text(app.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            color = scheme.onSurface, modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp))
                    }
                }
            }
        }
    }
}

