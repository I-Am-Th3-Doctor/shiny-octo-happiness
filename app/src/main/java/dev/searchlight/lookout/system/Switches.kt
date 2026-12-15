package dev.searchlight.lookout.system

import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.provider.Settings
import dev.searchlight.lookout.live.LookoutNotificationListener
import dev.searchlight.lookout.search.Fuzzy

enum class SwitchKind(val title: String, val aliases: List<String>) {
    TORCH("Torch", listOf("torch", "flashlight", "flash light", "flash")),
    WIFI("Wi-Fi", listOf("wifi", "wi fi", "wlan")),
    BLUETOOTH("Bluetooth", listOf("bluetooth", "bt")),
    DND("Do Not Disturb", listOf("dnd", "do not disturb")),
}

data class SwitchQuery(val kind: SwitchKind, val desired: Boolean?)

/**
 * Torch and DND are flipped directly. Android doesn't let regular apps toggle Wi-Fi or
 * Bluetooth (API 29+/33+), so those open the system panel / settings page — the closest fallback.
 */
object Switches {
    fun parse(raw: String): SwitchQuery? {
        var q = Fuzzy.normalize(raw)
        if (q.isEmpty()) return null
        var desired: Boolean? = null
        val tokens = q.split(' ').toMutableList()
        tokens.removeAll { it == "turn" || it == "switch" || it == "toggle" || it == "the" }
        if (tokens.lastOrNull() == "on" || tokens.firstOrNull() == "on") { desired = true; tokens.remove("on") }
        if (tokens.lastOrNull() == "off" || tokens.firstOrNull() == "off") { desired = false; tokens.remove("off") }
        q = tokens.joinToString(" ")
        if (q.isEmpty()) return null
        for (k in SwitchKind.entries) {
            for (a in k.aliases) {
                if (q == a || q.replace(" ", "") == a.replace(" ", "")) return SwitchQuery(k, desired)
                if (desired == null && q.length >= 3 && a.length > 3 && a.startsWith(q)) return SwitchQuery(k, null)
            }
        }
        return null
    }

    fun isOn(ctx: Context, k: SwitchKind): Boolean = when (k) {
        SwitchKind.TORCH -> Torch.on.value
        SwitchKind.WIFI -> ctx.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
        SwitchKind.BLUETOOTH -> runCatching { ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)
        SwitchKind.DND -> ctx.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            ?.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN } == true
    }

    /** Whether flipping happens in place (true) or by opening a system screen (false). */
    fun isDirect(k: SwitchKind) = k == SwitchKind.TORCH ||
        (k == SwitchKind.DND && LookoutNotificationListener.instance != null)

    /** Returns an Intent to launch when the switch can't be flipped in place. */
    fun set(ctx: Context, k: SwitchKind, on: Boolean): Intent? = when (k) {
        SwitchKind.TORCH -> { Torch.set(on); null }
        SwitchKind.WIFI -> Intent(Settings.Panel.ACTION_WIFI)
        SwitchKind.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        SwitchKind.DND -> {
            val l = LookoutNotificationListener.instance
            if (l != null) {
                l.requestInterruptionFilter(
                    if (on) android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_PRIORITY
                    else android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_ALL
                )
                null
            } else Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
        }
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
