package dev.searchlight.lookout.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.search.AppEntry
import kotlin.math.abs

object TopSix {
    /**
     * The six apps: the ones you picked, else the ones you open most from Lookout (its own
     * launch counts — no usage-access permission), topped up with the phone, messages, camera,
     * browser, maps and settings.
     */
    fun apps(ctx: Context): List<AppEntry> {
        val idx = LookoutApp.apps
        val all = idx.apps.value
        val picked = LookoutApp.prefs.topSix.mapNotNull { p -> all.firstOrNull { it.pkg == p } }
        if (picked.isNotEmpty()) return picked.take(6)
        val counts = LookoutApp.prefs.launchCounts
        val frequent = counts.entries.sortedByDescending { it.value }.mapNotNull { e -> all.firstOrNull { it.pkg == e.key } }
        val defaults = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")),
            Intent(android.provider.Settings.ACTION_SETTINGS),
        ).mapNotNull { i ->
            val pkg = runCatching { ctx.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName }.getOrNull()
            all.firstOrNull { it.pkg == pkg }
        }
        return (frequent + defaults + all).distinctBy { it.pkg }.take(6)
    }
}

/**
 * The top-six panel: a compact grid card that opens at the bubble (or zone) with the same rules
 * as search — inward from an edge, clamped to the screen, flipping upward near the bottom — and
 * collapses back into it. Tap an app: it opens and the panel closes. Tap outside, swipe the card
 * toward the bubble, or Back: it closes.
 */
@Composable
fun TopSixPanel(anchor: PillAnchor, closing: Boolean, onRequestClose: () -> Unit, onClosed: () -> Unit, onLaunch: (AppEntry) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val p = remember { Animatable(0f) }
    LaunchedEffect(closing) {
        if (!closing) p.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 360f))
        else { p.animateTo(0f, spring(dampingRatio = 1f, stiffness = 650f)); onClosed() }
    }
    val apps = remember { TopSix.apps(ctx) }
    val scheme = MaterialTheme.colorScheme
    AnchoredCard(anchor, p.value, maxWidth = 340.dp, maxHeight = { h -> h * 0.6f }, onRequestClose = onRequestClose) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("Top six", color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            apps.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().height(92.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { a -> AppCell(a, Modifier.weight(1f).fillMaxHeight()) { onLaunch(a) } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun AppCell(a: AppEntry, modifier: Modifier, onTap: () -> Unit) {
    val icon by produceState<ImageBitmap?>(LookoutApp.apps.cachedIcon(a.key), a.key) { value = LookoutApp.apps.icon(a) }
    var pressed by remember { mutableStateOf(false) }
    Column(
        modifier.pointerInput(a.key) {
            detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { onTap() })
        }.graphicsLayer { scaleX = if (pressed) 0.92f else 1f; scaleY = if (pressed) 0.92f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val ic = icon
        if (ic != null) Image(ic, a.label, Modifier.size(54.dp))
        else Box(Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
        Spacer(Modifier.height(6.dp))
        Text(a.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(84.dp))
    }
}
