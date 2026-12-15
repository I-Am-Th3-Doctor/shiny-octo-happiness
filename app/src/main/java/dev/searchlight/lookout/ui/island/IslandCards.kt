package dev.searchlight.lookout.ui.island

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.live.Actions
import dev.searchlight.lookout.live.BtDevice
import dev.searchlight.lookout.live.ChargeInfo
import dev.searchlight.lookout.live.IslandKind
import dev.searchlight.lookout.live.LiveActivity
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.MediaInfo
import dev.searchlight.lookout.live.NotifAction
import dev.searchlight.lookout.live.NotifPeek
import dev.searchlight.lookout.live.PillEvent
import dev.searchlight.lookout.live.WeatherInfo
import dev.searchlight.lookout.search.Calc
import dev.searchlight.lookout.search.Units
import dev.searchlight.lookout.system.SwitchKind
import dev.searchlight.lookout.system.Switches
import dev.searchlight.lookout.system.Torch
import dev.searchlight.lookout.ui.LocalPillColors
import dev.searchlight.lookout.ui.accentColor
import kotlinx.coroutines.delay

// Heights of each card's body below the cutout row (dp).
const val BODY_ACTIVITY = 132f
const val BODY_MEDIA = 218f
const val BODY_CHARGE = 108f
const val BODY_DEVICE = 96f
const val BODY_NOTIF = 136f
const val BODY_REPLY_EXTRA = 62f
const val BODY_WEATHER = 106f
const val BODY_QUICK = 258f
const val BODY_EVENT = 58f

fun bodyFor(s: Slot, replying: Boolean): Float = when (s) {
    is ActSlot -> BODY_ACTIVITY + if (s.a.progress != null) 10f else 0f
    is MediaSlot -> BODY_MEDIA
    is ChargeSlot -> BODY_CHARGE
    is DeviceSlot -> BODY_DEVICE
    is NotifSlot -> BODY_NOTIF + if (replying) BODY_REPLY_EXTRA else 0f
    is WeatherSlot -> BODY_WEATHER
}

private fun kindIcon(k: IslandKind): ImageVector = when (k) {
    IslandKind.CALL -> Icons.Rounded.Call
    IslandKind.ALARM -> Icons.Rounded.Alarm
    IslandKind.TIMER -> Icons.Rounded.Timer
    IslandKind.NAV -> Icons.Rounded.Navigation
    IslandKind.CHARGING -> Icons.Rounded.BatteryChargingFull
    IslandKind.DEVICE -> Icons.Rounded.Headphones
    IslandKind.WEATHER -> Icons.Rounded.WbSunny
    else -> Icons.Rounded.Timer
}

// ---------------------------------------------------------------- compact (inside the capsule)

@Composable
fun CompactContent(s: Slot, h: Float) {
    val colors = LocalPillColors.current
    val c = kindColor(s)
    Row(
        Modifier.fillMaxSize().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val glyph = (h - 12f).coerceAtLeast(14f).dp
        Box(Modifier.height((h - 8f).dp), contentAlignment = Alignment.Center) {
            when (s) {
                is MediaSlot -> Art(s.m.art, (h - 10f).dp)
                is ActSlot -> when {
                    s.kind == IslandKind.RECORDING -> RecDot()
                    s.a.image != null && (s.kind == IslandKind.CALL || s.kind == IslandKind.NAV) ->
                        Image(s.a.image, null, Modifier.size(glyph).clip(CircleShape), contentScale = ContentScale.Crop)
                    else -> Icon(kindIcon(s.kind), null, tint = c, modifier = Modifier.size(18.dp))
                }
                is ChargeSlot -> Icon(Icons.Rounded.BatteryChargingFull, null, tint = c, modifier = Modifier.size(18.dp))
                is DeviceSlot -> Icon(Icons.Rounded.Headphones, null, tint = c, modifier = Modifier.size(18.dp))
                is NotifSlot -> if (s.p.image != null) Image(s.p.image, null, Modifier.size(glyph).clip(CircleShape), contentScale = ContentScale.Crop)
                    else Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                is WeatherSlot -> Icon(Icons.Rounded.WbSunny, null, tint = c, modifier = Modifier.size(18.dp))
            }
        }
        Box(Modifier.height((h - 8f).dp), contentAlignment = Alignment.Center) {
            when (s) {
                is MediaSlot -> Waveform(c, s.m.playing)
                is ActSlot -> when (s.kind) {
                    IslandKind.CALL -> ChronoText(s.a.chronoBase, false, if (s.a.ringing) "Incoming" else "Call", c)
                    IslandKind.NAV -> Text(s.a.title, color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(64.dp))
                    IslandKind.ALARM -> Text(if (s.a.ringing) "Alarm" else "Snoozed", color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    IslandKind.RECORDING -> ChronoText(s.a.chronoBase, false, "REC", Color(0xFFFF453A))
                    else -> ChronoText(s.a.chronoBase, s.a.countDown, s.a.text ?: s.a.title, c)
                }
                is ChargeSlot -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${s.c.level}%", color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(5.dp))
                    BatteryGlyph(s.c.level, c, true)
                }
                is DeviceSlot -> Text("${s.d.level}%", color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                is NotifSlot -> Box(Modifier.size(8.dp).clip(CircleShape).background(c))
                is WeatherSlot -> Text(s.w.tempC?.let { "$it°" } ?: weatherLabel(s.w.condition), color = colors.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- expanded cards

@Composable
fun ExpandedCard(
    s: Slot, h: Float, replying: Boolean,
    onReplying: (Boolean) -> Unit, onDone: () -> Unit, onHaptic: () -> Unit,
) {
    when (s) {
        is ActSlot -> ActivityCard(s.a, h, onHaptic, onDone)
        is MediaSlot -> MediaCard(h, s.m, true, onHaptic) { }
        is ChargeSlot -> ChargeCard(s.c, h)
        is DeviceSlot -> DeviceCard(s.d, h)
        is NotifSlot -> NotifCard(s.p, h, replying, onReplying, onDone, onHaptic)
        is WeatherSlot -> WeatherCard(s.w, h)
    }
}

@Composable
private fun ActionRow(actions: List<NotifAction>, accent: Color, onHaptic: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val shown = actions.filter { it.reply == null }.take(3)
    if (shown.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { a ->
            val t = a.title.lowercase()
            val tint = when {
                listOf("decline", "hang up", "end", "dismiss", "stop", "reject").any { t.contains(it) } -> Color(0xFFFF453A)
                listOf("answer", "accept").any { t.contains(it) } -> Color(0xFF34C759)
                else -> accent
            }
            FilledTonalButton(
                { onHaptic(); Actions.run(ctx, a); onDone() },
                Modifier.weight(1f).height(38.dp),
                contentPadding = PaddingValues(horizontal = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = tint.copy(alpha = 0.22f), contentColor = tint),
            ) { Text(a.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun ActivityCard(a: LiveActivity, h: Float, onHaptic: () -> Unit, onDone: () -> Unit) {
    val colors = LocalPillColors.current
    val accent = if (a.kind == IslandKind.RECORDING) Color(0xFFFF453A) else accentColor(a.kind.accent)
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 2f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                a.image != null -> Image(a.image, null, Modifier.size(46.dp).clip(if (a.kind == IslandKind.CALL) CircleShape else RoundedCornerShape(10.dp)),
                    contentScale = if (a.kind == IslandKind.NAV) ContentScale.Fit else ContentScale.Crop)
                a.kind == IslandKind.RECORDING -> Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { RecDot(16.dp) }
                else -> Box(Modifier.size(46.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(kindIcon(a.kind), null, tint = accent, modifier = Modifier.size(24.dp))
                }
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(a.title, color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.kind == IslandKind.NAV) {
                    Text(a.text.orEmpty(), color = colors.sub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else {
                    Text(a.text.orEmpty().ifEmpty { LookoutApp.apps.packageLabel(a.pkg) }, color = colors.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (a.chronoBase != null) ChronoText(a.chronoBase, a.countDown, "", accent, 22.sp)
        }
        if (a.progress != null) {
            LinearProgressIndicator(
                progress = { a.progress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = accent, trackColor = colors.sub.copy(alpha = 0.25f),
            )
        } else Spacer(Modifier.height(12.dp))
        Spacer(Modifier.height(6.dp))
        ActionRow(a.actions, accent, onHaptic, onDone)
    }
}

@Composable
fun MediaCard(h: Float, m: MediaInfo, live: Boolean, onHaptic: () -> Unit, onOpenSource: () -> Unit) {
    val colors = LocalPillColors.current
    val accent = accentColor(AccentSlot.MUSIC)
    // Same MediaController the listener already holds: controls go straight to the live session.
    val tc = m.controller?.transportControls
    var pos by remember(m.pkg, m.title) { mutableLongStateOf(m.positionMs()) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(m, live) {
        while (live) { if (seeking == null) pos = m.positionMs(); delay(250) }
    }
    Box(Modifier.fillMaxSize()) {
        // Blurred album art behind everything, darkened so the controls stay readable.
        val bg = m.artLarge ?: m.art
        if (bg != null) {
            Image(bg, null, Modifier.fillMaxSize().blur(36.dp), contentScale = ContentScale.Crop, alpha = 0.75f)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.78f)))))
        }
        val fg = if (bg != null) Color.White else colors.fg
        val sub = if (bg != null) Color.White.copy(alpha = 0.72f) else colors.sub
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height((h - 2f).dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .pointerInput(Unit) { detectTapGestures(onTap = { onOpenSource() }) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Art(m.art, 56.dp, 10.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(m.title, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.artist, color = sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Waveform(accent, m.playing)
            }
            val dur = m.durationMs
            if (dur > 0) {
                val frac = seeking ?: (pos.toFloat() / dur).coerceIn(0f, 1f)
                Slider(
                    value = frac,
                    onValueChange = { seeking = it },
                    onValueChangeFinished = {
                        val target = ((seeking ?: frac) * dur).toLong()
                        seeking = null
                        if (m.canSeek) { tc?.seekTo(target); pos = target; onHaptic() }
                    },
                    enabled = m.canSeek,
                    colors = SliderDefaults.colors(thumbColor = fg, activeTrackColor = fg, inactiveTrackColor = sub.copy(alpha = 0.3f),
                        disabledActiveTrackColor = sub, disabledThumbColor = sub),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(28.dp),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatDuration(((seeking ?: frac) * dur).toLong()), color = sub, fontSize = 11.sp)
                    Text("-" + formatDuration(dur - ((seeking ?: frac) * dur).toLong()), color = sub, fontSize = 11.sp)
                }
            } else Spacer(Modifier.height(42.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton({ onHaptic(); tc?.skipToPrevious() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", tint = fg, modifier = Modifier.size(28.dp)) }
                IconButton({ onHaptic(); if (m.playing) tc?.pause() else tc?.play() }, Modifier.size(56.dp)) {
                    Icon(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (m.playing) "Pause" else "Play", tint = fg, modifier = Modifier.size(38.dp))
                }
                IconButton({ onHaptic(); tc?.skipToNext() }) { Icon(Icons.Rounded.SkipNext, "Next", tint = fg, modifier = Modifier.size(28.dp)) }
            }
            // The app's own extra buttons (like, shuffle, ±10 s…), sent to the same session.
            if (m.custom.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    m.custom.forEach { ca ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).clickable { onHaptic(); tc?.sendCustomAction(ca.action, null) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (ca.icon != null) Icon(ca.icon, ca.name, tint = sub, modifier = Modifier.size(20.dp))
                            else Text(ca.name.take(3), color = sub, fontSize = 11.sp)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 3.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(sub.copy(alpha = 0.5f)))
            }
        }
    }
}

@Composable
fun ChargeCard(c: ChargeInfo, h: Float) {
    val colors = LocalPillColors.current
    val accent = accentColor(AccentSlot.CHARGING)
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 2f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                BatteryRing(c.level, accent, colors.sub.copy(alpha = 0.22f), 64.dp, 6.dp, animate = c.charging)
                Icon(Icons.Rounded.BatteryChargingFull, null, tint = accent, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text("${c.level}%", color = colors.fg, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                val line = listOfNotNull(
                    if (c.full) "Fully charged" else c.plug.ifEmpty { "Charging" },
                    c.minutesToFull?.let { m -> if (m >= 60) "full in ${m / 60} h ${m % 60} min" else "full in $m min" },
                ).joinToString(" · ")
                Text(line, color = colors.sub, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun DeviceCard(d: BtDevice, h: Float) {
    val colors = LocalPillColors.current
    val accent = accentColor(AccentSlot.DEVICE)
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 2f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                BatteryRing(d.level ?: 0, accent, colors.sub.copy(alpha = 0.22f), 56.dp, 5.dp, animate = false)
                Icon(Icons.Rounded.Bluetooth, null, tint = accent, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(d.name, color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(d.level?.let { "Battery $it%" } ?: "Connected", color = colors.sub, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun NotifCard(
    p: NotifPeek, h: Float, replying: Boolean,
    onReplying: (Boolean) -> Unit, onDone: () -> Unit, onHaptic: () -> Unit,
) {
    val colors = LocalPillColors.current
    val ctx = LocalContext.current
    val appColor = AppColors.of(p.pkg)
    val reply = p.actions.firstOrNull { it.reply != null }
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 2f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p.image != null) Image(p.image, null, Modifier.size(42.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            else Box(Modifier.size(42.dp).clip(CircleShape).background(appColor.copy(alpha = 0.25f)))
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(appColor))
                    Spacer(Modifier.width(5.dp))
                    Text(p.app, color = appColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Text(p.title, color = colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!p.text.isNullOrEmpty()) Text(p.text, color = colors.sub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (replying && reply != null) {
            var text by remember { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            val kb = LocalSoftwareKeyboardController.current
            LaunchedEffect(Unit) { delay(180); runCatching { focus.requestFocus() }; kb?.show() }
            fun send() {
                if (text.isBlank()) return
                onHaptic()
                Actions.reply(ctx, reply, text.trim())
                kb?.hide(); onReplying(false); LiveStore.dismissPeek(p.key); onDone()
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    text, { text = it },
                    Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text("Reply…", fontSize = 14.sp) },
                    singleLine = true, shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = colors.fg, unfocusedTextColor = colors.fg,
                        focusedBorderColor = appColor, cursorColor = appColor),
                )
                IconButton({ send() }) { Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = appColor) }
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (reply != null && !replying) {
                FilledTonalButton({ onHaptic(); onReplying(true) }, Modifier.weight(1f).height(38.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = appColor.copy(alpha = 0.22f), contentColor = appColor)) {
                    Text("Reply", fontSize = 13.sp)
                }
            }
            p.actions.filter { it.reply == null }.take(if (reply != null) 2 else 3).forEach { a ->
                FilledTonalButton({ onHaptic(); Actions.run(ctx, a); LiveStore.dismissPeek(p.key); onDone() }, Modifier.weight(1f).height(38.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.sub.copy(alpha = 0.18f), contentColor = colors.fg)) {
                    Text(a.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun WeatherCard(w: WeatherInfo, h: Float) {
    Box(Modifier.fillMaxSize().background(weatherBrush(w.condition))) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height((h - 2f).dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(w.tempC?.let { "$it°" } ?: "—", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.padding(start = 16.dp).weight(1f)) {
                    Text(weatherLabel(w.condition), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(w.pkg?.let { "from " + LookoutApp.apps.packageLabel(it) } ?: "", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Transient expansions: ringer, headphones, plug-in, Bluetooth connect. */
@Composable
fun EventBody(h: Float, e: PillEvent) {
    val colors = LocalPillColors.current
    val accent = accentColor(e.accent)
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h - 4f).dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                e.image != null -> Image(e.image, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                e.icon != null -> Box(Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(e.icon, null, tint = accent, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(e.title, color = colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!e.subtitle.isNullOrEmpty()) Text(e.subtitle, color = colors.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------------------------------------------------------------- long-press quick actions

private enum class QuickTab(val title: String, val icon: ImageVector) {
    CALC("Calculator", Icons.Rounded.Calculate), CLIP("Clipboard", Icons.Rounded.ContentPaste), NOTES("Notes", Icons.Rounded.StickyNote2)
}

@Composable
fun QuickPanel(h: Float, onHaptic: () -> Unit) {
    val colors = LocalPillColors.current
    val ctx = LocalContext.current
    val accent = accentColor(AccentSlot.IDLE)
    var tab by remember { mutableIntStateOf(0) }
    val torch by Torch.on.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height((h + 2f).dp))
        // Toggles
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Suppress("UNUSED_EXPRESSION") tick
            QuickToggle(Icons.Rounded.FlashlightOn, "Torch", torch, accent) { onHaptic(); Torch.set(!torch) }
            QuickToggle(Icons.Rounded.Wifi, "Wi-Fi", Switches.isOn(ctx, SwitchKind.WIFI), accent) {
                onHaptic(); ctx.start(Intent(Settings.Panel.ACTION_WIFI))
            }
            QuickToggle(Icons.Rounded.Bluetooth, "Bluetooth", Switches.isOn(ctx, SwitchKind.BLUETOOTH), accent) {
                onHaptic(); ctx.start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
            QuickToggle(Icons.Rounded.DoNotDisturbOn, "DND", Switches.isOn(ctx, SwitchKind.DND), accent) {
                onHaptic()
                val on = Switches.isOn(ctx, SwitchKind.DND)
                Switches.set(ctx, SwitchKind.DND, !on)?.let { ctx.start(it) }
                tick++
            }
            QuickToggle(Icons.Rounded.SignalCellularAlt, "Internet", false, accent) {
                onHaptic(); ctx.start(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickTab.entries.forEachIndexed { i, t ->
                val sel = i == tab
                Row(
                    Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (sel) accent.copy(alpha = 0.22f) else colors.sub.copy(alpha = 0.12f))
                        .clickable { tab = i },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(t.icon, null, tint = if (sel) accent else colors.sub, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t.title, color = if (sel) accent else colors.sub, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)) {
            when (QuickTab.entries[tab]) {
                QuickTab.CALC -> CalcTab(accent)
                QuickTab.CLIP -> ClipTab(accent, onHaptic)
                QuickTab.NOTES -> NotesTab(accent, onHaptic)
            }
        }
    }
}

private fun Context.start(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

@Composable
private fun androidx.compose.foundation.layout.RowScope.QuickToggle(icon: ImageVector, label: String, on: Boolean, accent: Color, onClick: () -> Unit) {
    val colors = LocalPillColors.current
    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) accent else colors.sub.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (on) Color.Black else colors.fg, modifier = Modifier.size(20.dp))
        }
        Text(label, color = colors.sub, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun fieldColors(accent: Color) = LocalPillColors.current.let { c ->
    OutlinedTextFieldDefaults.colors(focusedTextColor = c.fg, unfocusedTextColor = c.fg, focusedBorderColor = accent, cursorColor = accent)
}

@Composable
private fun CalcTab(accent: Color) {
    val colors = LocalPillColors.current
    var expr by remember { mutableStateOf("") }
    val result = remember(expr) {
        Units.convert(expr)?.let { "${it.from} = ${it.to}" }
            ?: Calc.evaluate(expr)?.let { "= " + Calc.format(it) }
    }
    Column {
        OutlinedTextField(expr, { expr = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
            placeholder = { Text("12*7, 5 km to mi…", fontSize = 14.sp) }, colors = fieldColors(accent))
        Text(result ?: " ", color = accent, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
        if (result == null && expr.isNotBlank()) Text("Not a sum or conversion yet", color = colors.sub, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun ClipTab(accent: Color, onHaptic: () -> Unit) {
    val colors = LocalPillColors.current
    val ctx = LocalContext.current
    var clip by remember { mutableStateOf<String?>(null) }
    var read by remember { mutableStateOf(false) }
    // Android only lets an app read the clipboard while one of its windows has focus; this panel does.
    LaunchedEffect(Unit) {
        delay(250)
        clip = runCatching {
            ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
        }.getOrNull()
        read = true
    }
    Column {
        Text(
            when { !read -> "Reading…"; clip.isNullOrBlank() -> "Clipboard is empty"; else -> clip!! },
            color = if (clip.isNullOrBlank()) colors.sub else colors.fg, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.sub.copy(alpha = 0.12f)).padding(10.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ clip?.let { c -> onHaptic(); LookoutApp.prefs.notes = listOf(c) + LookoutApp.prefs.notes } }, enabled = !clip.isNullOrBlank()) {
                Text("Save to notes", color = accent, fontSize = 13.sp)
            }
            TextButton({ onHaptic(); runCatching { ctx.getSystemService(ClipboardManager::class.java)?.clearPrimaryClip() }; clip = null },
                enabled = !clip.isNullOrBlank()) { Text("Clear", color = colors.sub, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun NotesTab(accent: Color, onHaptic: () -> Unit) {
    val colors = LocalPillColors.current
    var text by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(LookoutApp.prefs.notes) }
    fun add() {
        if (text.isBlank()) return
        onHaptic(); notes = listOf(text.trim()) + notes; LookoutApp.prefs.notes = notes; text = ""
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(18.dp),
                placeholder = { Text("Quick note…", fontSize = 14.sp) }, colors = fieldColors(accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }))
            IconButton({ add() }) { Icon(Icons.AutoMirrored.Rounded.Send, "Add", tint = accent) }
        }
        notes.take(2).forEachIndexed { i, n ->
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("• $n", color = colors.fg, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton({ notes = notes.filterIndexed { j, _ -> j != i }; LookoutApp.prefs.notes = notes }, Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = colors.sub, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (notes.size > 2) Text("+${notes.size - 2} more — all notes in Lookout › Pill", color = colors.sub, fontSize = 11.sp)
    }
}
