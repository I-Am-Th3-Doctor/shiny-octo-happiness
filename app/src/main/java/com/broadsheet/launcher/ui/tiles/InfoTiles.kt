package com.broadsheet.launcher.ui.tiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.Engrave
import com.broadsheet.launcher.data.target
import com.broadsheet.launcher.data.Quotes
import com.broadsheet.launcher.data.WeatherRepository
import com.broadsheet.launcher.ui.FitText
import com.broadsheet.launcher.ui.Fonts
import com.broadsheet.launcher.ui.LocalPalette
import com.broadsheet.launcher.ui.NBSP
import com.broadsheet.launcher.ui.tap
import com.broadsheet.launcher.ui.tightStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun SmallLabel(text: String, color: Color? = null, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    BasicText(
        text, modifier,
        style = tightStyle(Fonts.condensed, FontWeight.SemiBold, color ?: p.inkSoft, letterSpacing = 0.1.em).copy(fontSize = 11.sp),
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
    )
}

// ---------------------------------------------------------------- Weather

@Composable
fun WeatherTile(onLongClick: () -> Unit, onOpen: () -> Unit = {}) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val s = LocalSettings.current
    val repo = ctx.app.weather
    val state by ctx.app.store.state.collectAsState()
    val busy by repo.busy.collectAsState()
    val error by repo.error.collectAsState()
    val scope = rememberCoroutineScope()
    val w = state.weather
    val refresh: () -> Unit = { scope.launch { repo.refresh() } }
    // Tap the tile: the weather page. Its small refresh button still re-fetches in place.
    TileFrame(onClick = onOpen, onLongClick = onLongClick, padding = 10.dp) {
        Column(Modifier.fillMaxSize()) {
            val temp = w?.let {
                val v = if (s.fahrenheit) it.tempC * 9 / 5 + 32 else it.tempC
                "${v.roundToInt()}°${if (s.fahrenheit) "F" else "C"}"
            } ?: "—°"
            FitText(temp, tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.fillMaxWidth().weight(1.4f))
            FitText(
                w?.let { WeatherRepository.words(it.code) } ?: if (!repo.hasLocationPermission() && s.manualLocation == null) "Set a location" else "No data yet",
                tightStyle(Fonts.serif, FontWeight.Normal, p.ink, FontStyle.Italic),
                Modifier.fillMaxWidth().weight(0.5f), maxSize = 26.sp,
            )
            FitText((w?.place ?: s.manualLocation?.name ?: "").uppercase().ifBlank { " " },
                tightStyle(Fonts.condensed, FontWeight.Medium, p.ink, letterSpacing = 0.06.em),
                Modifier.fillMaxWidth().weight(0.35f), maxSize = 18.sp)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.ink))
            Row(Modifier.fillMaxWidth().weight(0.35f), verticalAlignment = Alignment.CenterVertically) {
                val updated = when {
                    busy -> "UPDATING…"
                    error != null && w == null -> error!!.uppercase()
                    w != null -> "UPDATED$NBSP" + timeString(w.fetchedAt, s.use24h) + (if (error != null) "$NBSP·${NBSP}${error!!.uppercase()}" else "")
                    else -> ""
                }
                FitText(updated, tightStyle(Fonts.condensed, FontWeight.Medium, p.inkSoft, letterSpacing = 0.05.em), Modifier.weight(1f).fillMaxHeight(), maxSize = 13.sp)
                // The small refresh button: re-fetches on tap.
                Box(Modifier.size(28.dp).tap(onClick = refresh), contentAlignment = Alignment.CenterEnd) {
                    RefreshGlyph(Modifier.size(16.dp), p.ink)
                }
            }
        }
    }
}

@Composable
private fun RefreshGlyph(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val sw = size.minDimension * 0.14f
        val inset = sw
        drawArc(color, 40f, 290f, false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(sw))
        val tip = Offset(size.width - inset, size.height * 0.30f)
        val path = Path().apply {
            moveTo(tip.x + sw * 1.4f, tip.y - sw * 1.6f)
            lineTo(tip.x + sw * 0.8f, tip.y + sw * 1.6f)
            lineTo(tip.x - sw * 1.8f, tip.y + sw * 0.2f)
            close()
        }
        drawPath(path, color)
    }
}

// ---------------------------------------------------------------- Music

@Composable
fun MusicTile(onLongClick: () -> Unit, onNeedAccess: () -> Unit, onPickPlayer: () -> Unit = {}) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val media = ctx.app.media
    val np by media.nowPlaying.collectAsState()
    val hasAccess by media.access.collectAsState()
    val settings = LocalSettings.current
    // The chosen player, if it's still installed.
    val player = settings.musicPlayer?.takeIf { com.broadsheet.launcher.data.MusicApps.isInstalled(ctx, it) }
    val playerName = remember(player) { player?.let { com.broadsheet.launcher.data.MusicApps.label(ctx, it) } }
    // A media session to drive: the playing state (track + controls), exactly as before.
    val session = np?.controller != null
    fun openChosenOrPick() {
        if (player != null && com.broadsheet.launcher.data.MusicApps.open(ctx, player)) return
        onPickPlayer()
    }
    TileFrame(onClick = {
        // Branch on the state right now, not on what was drawn: granted never opens Settings.
        when {
            !media.refreshAccess() -> onNeedAccess()
            media.nowPlaying.value?.controller != null -> media.openPlayer()
            else -> openChosenOrPick()
        }
    }, onLongClick = onLongClick, padding = 10.dp) {
        if (!hasAccess) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                SmallLabel("MUSIC")
                Spacer(Modifier.height(4.dp))
                FitParagraph("Tap to allow music controls", tightStyle(Fonts.serif, FontWeight.Normal, p.ink, FontStyle.Italic), Modifier.fillMaxWidth().weight(1f), maxSp = 20f, maxLines = 2)
            }
            return@TileFrame
        }
        if (!session) {
            // Idle: say what a tap opens, and offer that instead of transport buttons with nothing to drive.
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    FitText("NOTHING PLAYING", tightStyle(Fonts.condensed, FontWeight.SemiBold, p.inkSoft, letterSpacing = 0.1.em),
                        Modifier.fillMaxWidth().height(13.dp), maxSize = 11.sp)
                    Spacer(Modifier.height(2.dp))
                    MarqueeLine(playerName ?: "Choose a player", tightStyle(Fonts.serif, FontWeight.SemiBold, p.ink).copy(fontSize = 17.sp))
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.border(1.5.dp, p.ink).semantics { contentDescription = if (player != null) "Open $playerName" else "Choose a music player" }
                        .tap(onClick = { openChosenOrPick() }).padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(if (player != null) "OPEN" else "CHOOSE", style = tightStyle(Fonts.condensed, FontWeight.SemiBold, p.ink, letterSpacing = 0.08.em).copy(fontSize = 13.sp),
                        maxLines = 1, softWrap = false)
                }
            }
            return@TileFrame
        }
        val playing = np?.playing == true
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                // Same small label, shrinking a touch rather than being cut on a narrow tile.
                FitText(if (playing) "NOW PLAYING" else "MUSIC",
                    tightStyle(Fonts.condensed, FontWeight.SemiBold, if (playing) p.accent else p.inkSoft, letterSpacing = 0.1.em),
                    Modifier.fillMaxWidth().height(13.dp), maxSize = 11.sp)
                Spacer(Modifier.height(2.dp))
                // One line each, scrolling when too long, so a title is never cut off mid-word.
                MarqueeLine(np?.title ?: "Nothing playing", tightStyle(Fonts.serif, FontWeight.SemiBold, p.ink).copy(fontSize = 17.sp))
                np?.artist?.let {
                    Spacer(Modifier.height(2.dp))
                    MarqueeLine(it.uppercase(), tightStyle(Fonts.condensed, FontWeight.SemiBold, p.inkSoft, letterSpacing = 0.1.em).copy(fontSize = 11.sp))
                }
            }
            Spacer(Modifier.width(4.dp))
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                MediaButton("Previous", { media.previous() }) { drawPrev(it) }
                MediaButton(if (playing) "Pause" else "Play", { media.playPause() }) { if (playing) drawPause(it) else drawPlay(it) }
                MediaButton("Next", { media.next() }) { drawNext(it) }
            }
        }
    }
}

/** Test hook: Compose tests can't go idle while a marquee scrolls forever. */
object MusicTileFlags { @Volatile var marquee = true }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MarqueeLine(text: String, style: androidx.compose.ui.text.TextStyle) {
    BasicText(
        text, style = style, maxLines = 1, softWrap = false,
        modifier = Modifier.fillMaxWidth().let {
            if (MusicTileFlags.marquee) it.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1_500, initialDelayMillis = 1_500) else it
        },
    )
}

@Composable
private fun MediaButton(label: String, onClick: () -> Unit, glyph: androidx.compose.ui.graphics.drawscope.DrawScope.(Color) -> Unit) {
    val p = LocalPalette.current
    Box(
        // Narrow but full tile height: leaves room for the title and keeps a tall touch target.
        Modifier.width(32.dp).fillMaxHeight()
            .semantics { contentDescription = label; role = androidx.compose.ui.semantics.Role.Button }
            .tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) { glyph(p.ink) }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlay(c: Color) {
    drawPath(Path().apply { moveTo(size.width * 0.15f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * 0.15f, size.height); close() }, c)
}
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPause(c: Color) {
    drawRect(c, Offset(size.width * 0.12f, 0f), Size(size.width * 0.28f, size.height))
    drawRect(c, Offset(size.width * 0.6f, 0f), Size(size.width * 0.28f, size.height))
}
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNext(c: Color) {
    drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width * 0.75f, size.height / 2); lineTo(0f, size.height); close() }, c)
    drawRect(c, Offset(size.width * 0.78f, 0f), Size(size.width * 0.18f, size.height))
}
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPrev(c: Color) {
    drawPath(Path().apply { moveTo(size.width, 0f); lineTo(size.width * 0.25f, size.height / 2); lineTo(size.width, size.height); close() }, c)
    drawRect(c, Offset(size.width * 0.04f, 0f), Size(size.width * 0.18f, size.height))
}

// ---------------------------------------------------------------- Battery

@Composable
fun BatteryTile(onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val b by remember { ctx.app.device.battery() }.collectAsState(initial = null)
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 10.dp) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            FitText("${b?.percent ?: "—"}%", tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.weight(1f).fillMaxHeight())
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1.1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                // Fill bar: an ink outline filled to the charge level.
                Box(Modifier.fillMaxWidth().height(14.dp).border(1.5.dp, p.ink).padding(2.5.dp)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(((b?.percent ?: 0) / 100f).coerceIn(0f, 1f)).background(if ((b?.percent ?: 100) <= 15 && b?.charging != true) p.accent else p.ink))
                }
                Spacer(Modifier.height(6.dp))
                SmallLabel(if (b?.charging == true) "CHARGING" else "NOT CHARGING", if (b?.charging == true) p.accent else null)
            }
        }
    }
}

// ---------------------------------------------------------------- Signal

@Composable
fun SignalTile(onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val sig by remember { ctx.app.device.signal() }.collectAsState(initial = null)
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 10.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            val s = sig
            SignalLine("WI-FI", if (s?.wifiConnected == true) s.wifiBars else -1, if (s?.wifiConnected == true) "ON" else "OFF", Modifier.weight(1f))
            val mobileLabel = when {
                s == null -> "—"
                s.airplane -> "AIRPLANE"
                s.mobileBars < 0 -> "NO SERVICE"
                s.mobileConnected -> "DATA"
                else -> "SIGNAL"
            }
            SignalLine((s?.carrier ?: "MOBILE").uppercase(), if (s != null && !s.airplane) s.mobileBars else -1, mobileLabel, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SignalLine(name: String, bars: Int, state: String, modifier: Modifier) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp, 16.dp)) {
            val bw = size.width / 5f
            for (i in 0 until 4) {
                val h = size.height * (i + 1) / 4f
                val x = i * bw * 1.3f
                if (i < bars) drawRect(p.ink, Offset(x, size.height - h), Size(bw, h))
                else drawRect(p.ink, Offset(x, size.height - h), Size(bw, h), style = Stroke(1.dp.toPx()))
            }
        }
        Spacer(Modifier.width(8.dp))
        FitText(name, tightStyle(Fonts.condensed, FontWeight.SemiBold, p.ink, letterSpacing = 0.05.em), Modifier.weight(1f).fillMaxHeight(), maxSize = 20.sp)
        Spacer(Modifier.width(6.dp))
        SmallLabel(state)
    }
}

// ---------------------------------------------------------------- Storage & RAM

fun bytes(b: Long): String {
    val gb = b / 1_000_000_000.0
    return if (gb >= 10) "${gb.roundToInt()}${NBSP}GB" else String.format(Locale.getDefault(), "%.1f${NBSP}GB", gb)
}

@Composable
fun StorageTile(onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val m by remember { ctx.app.device.memory() }.collectAsState(initial = null)
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 10.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            MemLine("STORAGE", m?.let { bytes(it.storageFree) } ?: "—", m?.let { it.storageFree.toFloat() / it.storageTotal } ?: 0f, Modifier.weight(1f))
            MemLine("RAM", m?.let { bytes(it.ramFree) } ?: "—", m?.let { it.ramFree.toFloat() / it.ramTotal } ?: 0f, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MemLine(name: String, free: String, freeFrac: Float, modifier: Modifier) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SmallLabel(name, modifier = Modifier.width(58.dp))
        FitText("$free${NBSP}FREE", tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.weight(1f).fillMaxHeight().padding(vertical = 2.dp), maxSize = 26.sp)
        Spacer(Modifier.width(6.dp))
        // Thin "used" bar.
        Box(Modifier.width(28.dp).height(6.dp).border(1.dp, p.ink)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((1f - freeFrac).coerceIn(0f, 1f)).background(p.ink))
        }
    }
}

// ---------------------------------------------------------------- Quote

@Composable
fun QuoteTile(onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val state by ctx.app.store.state.collectAsState()
    val now by rememberNow()
    val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    // A tapped-forward quote resets to the day's own quote the next day.
    val offset = if (state.quoteOffsetDay == today.toEpochDay()) state.quoteOffset else 0
    val quote = Quotes.forToday(offset, today)
    TileFrame(onClick = {
        ctx.app.store.update { it.copy(quoteOffset = offset + 1, quoteOffsetDay = today.toEpochDay()) }
    }, onLongClick = onLongClick, padding = 12.dp) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(p.accent))
            Spacer(Modifier.width(12.dp))
            FitParagraph(quote, tightStyle(Fonts.serif, FontWeight.Normal, p.ink, FontStyle.Italic), Modifier.weight(1f).fillMaxHeight(), maxSp = 34f, maxLines = 3)
        }
    }
}

// ---------------------------------------------------------------- Picture

@Composable
fun PictureTile(onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val state by ctx.app.store.state.collectAsState()
    // The bundled engraving lives (weather + time of day); a user's own photo stays a still print.
    if (!state.customPicture && state.weather != null) LivingPicture(state.weather!!, onLongClick) else StaticPicture(onLongClick)
}

/** The picture tile as a still print: the user's photo (or the engraving before any weather is known). */
@Composable
private fun StaticPicture(onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val state by ctx.app.store.state.collectAsState()
    val version = state.customPicture to Engrave.pictureFile(ctx).lastModified()
    val images by produceState<Pair<android.graphics.Bitmap, android.graphics.Bitmap>?>(null, version) {
        value = withContext(Dispatchers.Default) {
            val day = Engrave.loadDay(ctx, state.customPicture)
            day to Engrave.nightDither(day)
        }
    }
    // No tap action of its own, so taps pass through: double/triple tap gestures work on the picture.
    TileFrame(onLongClick = onLongClick, padding = 0.dp, passTaps = true) {
        val pair = images ?: return@TileFrame
        val dayBmp = remember(pair) { pair.first.asImageBitmap() }
        val nightBmp = remember(pair) { pair.second.asImageBitmap() }
        val filter = p.imageFilter()
        if (p.night < 1f) Image(dayBmp, null, Modifier.fillMaxSize().alpha(1f - p.night), contentScale = ContentScale.Crop, colorFilter = filter, filterQuality = FilterQuality.High)
        // Night print: already inverted + dithered, so map it onto night ink/paper directly.
        if (p.night > 0f) Image(nightBmp, null, Modifier.fillMaxSize().alpha(p.night), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High,
            colorFilter = com.broadsheet.launcher.ui.twoToneFilter(p.paper, p.ink))
    }
}

/**
 * The living engraving: the landscape re-engraved for the weather tile's weather and the time of
 * day there. Redrawn only when the scene changes (weather refresh, the 15-minute sun/moon step,
 * the tile's size on fold) and crossfaded in; nothing animates in between.
 */
@Composable
private fun LivingPicture(w: com.broadsheet.launcher.data.WeatherCache, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val now by rememberNow(15 * 60_000L)
    TileFrame(onLongClick = onLongClick, padding = 0.dp, passTaps = true) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()
            .semantics { contentDescription = "Living engraving" }) {
            // The slice of the scene this tile shows; sun and moon are placed and sized to stay in it.
            val view = com.broadsheet.launcher.data.weather.LivingScene.window(constraints.maxWidth, constraints.maxHeight)
            val scene = remember(now, w, view) {
                com.broadsheet.launcher.data.weather.LivingScene.of(w.code, w.lat, w.lon, now, w.sunrises, w.sunsets, view)
            }
            // Engraved at the tile's own shape: the slice of the scene this tile shows (capped for memory).
            val (vTop, vSpan) = view
            val rw = constraints.maxWidth.coerceIn(300, 1400)
            val rh = (rw * vSpan * 2 / 3).toInt().coerceAtLeast(60)
            val key = with(com.broadsheet.launcher.data.weather.LivingScene) { scene.key() } + "@$rw:${(vTop * 1000).toInt()}"
            val prints by produceState<Pair<androidx.compose.ui.graphics.ImageBitmap, androidx.compose.ui.graphics.ImageBitmap>?>(null, key) {
                value = withContext(Dispatchers.Default) {
                    val day = com.broadsheet.launcher.ui.LivingEngraving.render(ctx, scene, rw, rh, lightInk = false, vTop = vTop, vSpan = vSpan)
                    val night = com.broadsheet.launcher.ui.LivingEngraving.render(ctx, scene, rw, rh, lightInk = true, vTop = vTop, vSpan = vSpan)
                    day.asImageBitmap() to night.asImageBitmap()
                }
            }
            val filter = p.imageFilter()
            androidx.compose.animation.Crossfade(targetState = prints, animationSpec = androidx.compose.animation.core.tween(1500), label = "living") { pr ->
                if (pr == null) {
                    // Until the first print is ready: the original engraving.
                    Image(androidx.compose.ui.res.painterResource(com.broadsheet.launcher.R.drawable.engraving_default), null,
                        Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filter)
                } else {
                    // Day print under the day page, night print (light lines on black) under the night page.
                    if (p.night < 1f) Image(pr.first, null, Modifier.fillMaxSize().alpha(1f - p.night), contentScale = ContentScale.Crop, colorFilter = filter, filterQuality = FilterQuality.High)
                    if (p.night > 0f) Image(pr.second, null, Modifier.fillMaxSize().alpha(p.night), contentScale = ContentScale.Crop, colorFilter = filter, filterQuality = FilterQuality.High)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Search bar

@Composable
fun SearchTile(onClick: () -> Unit, onLongClick: () -> Unit) {
    val p = LocalPalette.current
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 10.dp) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(20.dp)) {
                val r = size.minDimension * 0.33f
                val sw = 2.2.dp.toPx()
                drawCircle(p.ink, r, Offset(r + sw, r + sw), style = Stroke(sw))
                drawLine(p.ink, Offset(r * 1.7f + sw, r * 1.7f + sw), Offset(size.width, size.height), sw)
            }
            Spacer(Modifier.width(12.dp))
            FitText("Search Google", tightStyle(Fonts.serif, FontWeight.Normal, p.inkSoft, FontStyle.Italic), Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp), maxSize = 22.sp)
        }
    }
}

// ---------------------------------------------------------------- App

@Composable
fun AppTile(tile: com.broadsheet.launcher.data.Tile, onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val s = LocalSettings.current
    val state by ctx.app.store.state.collectAsState()
    // A slot tile shows whatever app is in its top-six slot (Settings › Top six).
    val target = tile.target(state)
    val appKey = target?.appKey ?: ""
    val role = target?.role
    val apps by ctx.app.apps.apps.collectAsState()
    val meta = state.apps[appKey]
    val label = remember(meta, apps, appKey, role) { ctx.app.apps.labelOf(appKey, role) }
    val density = LocalDensity.current
    val iconPx = with(density) { s.iconSizeDp.dp.roundToPx() }
    // The six default tiles use Broadsheet's drawn icons unless the user picked an icon or an icon pack covers the app.
    val glyph = remember(role, meta?.icon, s.iconPack, apps) {
        if (role != null && !ctx.app.apps.hasCustomOrPackIcon(appKey)) roleGlyph(role) else null
    }
    val icon by produceState<android.graphics.Bitmap?>(null, appKey, iconPx, meta?.icon, s.iconPack, apps, glyph) {
        value = if (glyph != null) null else withContext(Dispatchers.IO) { ctx.app.apps.icon(appKey, iconPx) }
    }
    // Browser and Camera print in the accent; everything else in ink.
    val iconColor = if (role?.accentIcon == true) p.accent else p.ink
    // A top-six slot with no app (never chosen, or its app was uninstalled): "+ Choose app".
    val emptySlot = tile.slot != null && (target == null || apps.none { it.key == appKey })
    if (emptySlot) {
        TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 6.dp) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                BasicText("+", style = tightStyle(Fonts.condensed, FontWeight.Medium, p.inkSoft).copy(fontSize = 26.sp))
                BasicText("Choose app", style = tightStyle(Fonts.condensed, FontWeight.Medium, p.inkSoft).copy(fontSize = 13.sp))
            }
        }
        return
    }
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 6.dp) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val iconSize = minOf(s.iconSizeDp.dp, maxHeight * 0.56f, maxWidth * 0.6f)
            val labelH = minOf(18.dp, maxHeight * 0.3f)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (glyph != null) {
                    Image(androidx.compose.ui.res.painterResource(glyph), label, Modifier.size(iconSize),
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(iconColor))
                } else {
                    icon?.let { Image(it.asImageBitmap(), label, Modifier.size(iconSize), colorFilter = com.broadsheet.launcher.ui.twoToneFilter(iconColor, p.paper)) }
                }
                Spacer(Modifier.height(4.dp))
                FitText(
                    androidx.compose.ui.text.AnnotatedString(label),
                    tightStyle(Fonts.condensed, FontWeight.Medium, p.ink, letterSpacing = 0.02.em),
                    Modifier.fillMaxWidth().height(labelH),
                    maxSize = 16.sp, align = Alignment.Center,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

private fun roleGlyph(role: com.broadsheet.launcher.data.AppRole): Int = when (role) {
    com.broadsheet.launcher.data.AppRole.PHONE -> com.broadsheet.launcher.R.drawable.ic_role_phone
    com.broadsheet.launcher.data.AppRole.MESSAGES -> com.broadsheet.launcher.R.drawable.ic_role_messages
    com.broadsheet.launcher.data.AppRole.BROWSER -> com.broadsheet.launcher.R.drawable.ic_role_browser
    com.broadsheet.launcher.data.AppRole.SETTINGS -> com.broadsheet.launcher.R.drawable.ic_role_settings
    com.broadsheet.launcher.data.AppRole.PHOTOS -> com.broadsheet.launcher.R.drawable.ic_role_photos
    com.broadsheet.launcher.data.AppRole.CAMERA -> com.broadsheet.launcher.R.drawable.ic_role_camera
}
