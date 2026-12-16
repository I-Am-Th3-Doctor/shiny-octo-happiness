package dev.searchlight.lookout.ui.island

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.live.LiveStore
import dev.searchlight.lookout.live.Weather
import dev.searchlight.lookout.ui.LocalPillColors
import dev.searchlight.lookout.ui.accentColor
import kotlinx.coroutines.delay

/**
 * The idle island opened: a read-only status card. Battery and charging state, the time and
 * date, the weather (when a weather app has said), Bluetooth audio with each device's battery,
 * and the network. No toggles. Tap again or swipe up to put it away.
 */
@Composable
fun StatusCard(h: Float) {
    val ctx = LocalContext.current
    val colors = LocalPillColors.current
    val charge by LiveStore.charging.collectAsState()
    val weather by LiveStore.weather.collectAsState()
    val bt by LiveStore.bluetooth.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L + 50); now = System.currentTimeMillis() }
    }
    val date = java.util.Date(now)
    val time = android.text.format.DateFormat.getTimeFormat(ctx).format(date)
    val day = android.text.format.DateFormat.format(
        android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEMMMMd"), date).toString()
    val fresh = weather.condition != Weather.UNKNOWN && now - weather.at < 6 * 3600_000L
    val accent = accentColor(AccentSlot.CHARGING)
    val headsets = remember(now, bt) { headsets(ctx, bt) }
    val network = remember(now) { networkName(ctx) }

    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Spacer(Modifier.height((h - 2f).dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(time, color = colors.fg, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(day, color = colors.sub, fontSize = 14.sp)
            val c = charge
            if (c != null) {
                val state = when {
                    !c.charging -> null
                    c.full || c.level >= 100 -> "Charged"
                    c.minutesToFull != null -> c.minutesToFull.let { m -> if (m >= 60) "full in ${m / 60} h ${m % 60} min" else "full in $m min" }
                    else -> "Charging"
                }
                Info("Battery", listOfNotNull("${c.level}%", state).joinToString(" · "), 14f)
                Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.sub.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(c.level.coerceIn(0, 100) / 100f).height(6.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (c.level <= 15 && !c.charging) Color(0xFFFF9F0A) else accent))
                }
            }
            if (fresh) Info("Weather", listOfNotNull(weather.tempC?.let { "$it°" }, weatherLabel(weather.condition)).joinToString(" · "), 10f)
            if (headsets.isEmpty()) Info("Bluetooth", "None connected", 10f)
            else headsets.forEachIndexed { i, (name, level) ->
                Info(if (i == 0) "Bluetooth" else "", if (level != null) "$name · $level%" else name, if (i == 0) 10f else 4f)
            }
            Info("Network", network, 10f)
        }
    }
}

@Composable
private fun Info(label: String, value: String, top: Float) {
    val colors = LocalPillColors.current
    Row(Modifier.fillMaxWidth().padding(top = top.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = colors.sub, fontSize = 13.sp, modifier = Modifier.width(92.dp))
        Text(value, color = colors.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
    }
}

private val BT_TYPES = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
)

/** Bluetooth audio connected now (no permission needed to list outputs), with battery when known. */
private fun headsets(ctx: Context, bt: dev.searchlight.lookout.live.BtDevice?): List<Pair<String, Int?>> {
    val names = runCatching {
        ctx.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
            .filter { it.type in BT_TYPES }
            .mapNotNull { it.productName?.toString()?.takeIf { n -> n.isNotBlank() } }
            .distinct()
    }.getOrDefault(emptyList())
    val out = names.map { n -> n to (bt?.takeIf { it.name == n }?.level) }.toMutableList()
    if (bt != null && out.none { it.first == bt.name }) out += bt.name to bt.level
    return out
}

/**
 * The network, without a network permission (Lookout declares none): Wi-Fi when the Wi-Fi
 * radio reports an association, airplane mode, else the mobile carrier when a SIM is ready.
 */
@Suppress("DEPRECATION")
private fun networkName(ctx: Context): String {
    val cr = ctx.contentResolver
    if (runCatching { Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }.getOrDefault(false)) {
        val wifiOn = wifiConnected(ctx)
        return if (wifiOn) "Wi-Fi (airplane mode)" else "Airplane mode"
    }
    if (wifiConnected(ctx)) return "Wi-Fi"
    val tm = ctx.getSystemService(TelephonyManager::class.java)
    val carrier = runCatching { tm?.networkOperatorName }.getOrNull()?.takeIf { it.isNotBlank() }
    val ready = runCatching { tm?.simState == TelephonyManager.SIM_STATE_READY }.getOrDefault(false)
    return when {
        ready && carrier != null -> "Mobile · $carrier"
        ready -> "Mobile"
        else -> "No connection"
    }
}

@Suppress("DEPRECATION")
private fun wifiConnected(ctx: Context): Boolean = runCatching {
    val wm = ctx.applicationContext.getSystemService(WifiManager::class.java) ?: return false
    wm.isWifiEnabled && wm.connectionInfo?.let { it.networkId != -1 || it.supplicantState == android.net.wifi.SupplicantState.COMPLETED } == true
}.getOrDefault(false)
