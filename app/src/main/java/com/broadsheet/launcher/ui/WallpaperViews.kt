package com.broadsheet.launcher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.Engrave
import com.broadsheet.launcher.data.Page
import com.broadsheet.launcher.data.WallpaperChoice
import com.broadsheet.launcher.data.Wallpapers
import com.broadsheet.launcher.ui.tiles.LocalPaperTiles
import com.broadsheet.launcher.ui.tiles.LocalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * A Broadsheet wallpaper drawn in the current palette: the day print fades into the night
 * print with the page, like the picture tile. Plain paper draws nothing (the page is paper).
 */
@Composable
fun WallpaperBackground(choice: WallpaperChoice, modifier: Modifier = Modifier, photoVersion: Long = 0L) {
    if (choice == WallpaperChoice.PAPER) return
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val conf = LocalConfiguration.current
    val longSide = max(conf.screenWidthDp, conf.screenHeightDp) * ctx.resources.displayMetrics.density
    val images by produceState<Pair<Bitmap, Bitmap>?>(null, choice, photoVersion, longSide) {
        value = withContext(Dispatchers.Default) {
            val gray = Wallpapers.loadGray(ctx, choice, sampleTo = (longSide * 1.2f).toInt()) ?: return@withContext null
            // Night print dithered at half size, like the system wallpaper's.
            val half = Bitmap.createScaledBitmap(gray, (gray.width / 2).coerceAtLeast(1), (gray.height / 2).coerceAtLeast(1), true)
            gray to Engrave.nightDither(half)
        }
    }
    val pair = images ?: return
    val day = remember(pair) { pair.first.asImageBitmap() }
    val night = remember(pair) { pair.second.asImageBitmap() }
    Box(modifier) {
        if (p.night < 1f) Image(day, null, Modifier.fillMaxSize().alpha(1f - p.night), contentScale = ContentScale.Crop,
            colorFilter = p.imageFilter(), filterQuality = FilterQuality.High)
        if (p.night > 0f) Image(night, null, Modifier.fillMaxSize().alpha(p.night), contentScale = ContentScale.Crop,
            colorFilter = twoToneFilter(p.paper, p.ink), filterQuality = FilterQuality.None)
    }
}

/**
 * Full-screen preview before applying: the chosen wallpaper in its day or night print, with
 * the real home page on top (or the wallpaper alone, as the lock screen will show it).
 */
@Composable
fun WallpaperPreview(
    choice: WallpaperChoice,
    startNight: Boolean,
    busy: Boolean,
    photoVersion: Long,
    onChoosePhoto: () -> Unit,
    onSet: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by ctx.app.store.state.collectAsState()
    var night by remember { mutableStateOf(startNight) }
    var showHome by remember { mutableStateOf(true) }
    val needsPhoto = choice == WallpaperChoice.PHOTO && !Wallpapers.photoFile(ctx).exists()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BroadsheetTheme(Color(state.settings.accent), night) {
            val p = LocalPalette.current
            Box(Modifier.fillMaxSize().background(p.paper)) {
                WallpaperBackground(choice, Modifier.fillMaxSize(), photoVersion)
                if (showHome) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalSettings provides state.settings,
                        LocalPaperTiles provides (choice != WallpaperChoice.PAPER),
                    ) {
                        Box(
                            Modifier.fillMaxSize().padding(WindowInsets.safeDrawing.asPaddingValues())
                                .padding(horizontal = 12.dp, vertical = 10.dp).padding(bottom = 150.dp)
                                // A preview: tiles are shown, not used.
                                .pointerInput(Unit) { awaitEachGesture { while (true) { awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } } }
                        ) {
                            PageGrid(
                                page = state.pages.firstOrNull() ?: Page(), cols = state.settings.columns, rows = state.settings.rows,
                                editMode = false, nextUp = null, onBounds = { _, _, _ -> }, onPickSlot = {}, onForget = {},
                                onTileMenu = {}, onMoveOrResize = {}, onRemove = {}, onNotice = {},
                            )
                        }
                    }
                }
                // Controls, printed on a paper slip at the foot.
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(WindowInsets.safeDrawing.asPaddingValues()).padding(10.dp)
                        .fillMaxWidth().background(p.paper).border(2.dp, p.ink).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BasicText(choice.title.uppercase(), style = labelText(15, p.accent))
                    if (needsPhoto) BasicText("Choose a photo to print as newsprint.", style = inkText(14, color = p.inkSoft))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InkButton("Day", accent = !night) { night = false }
                        InkButton("Night", accent = night) { night = true }
                        InkButton(if (showHome) "Wallpaper only" else "With home") { showHome = !showHome }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (choice == WallpaperChoice.PHOTO) InkButton(if (needsPhoto) "Choose photo…" else "Other photo…", onClick = onChoosePhoto)
                        if (!needsPhoto) InkButton(if (busy) "Setting…" else "Set as wallpaper", accent = true) { if (!busy) onSet() }
                        InkButton("Cancel", onClick = onDismiss)
                    }
                }
            }
        }
    }
}
