package dev.searchlight.lookout.live

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Vibration
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import kotlinx.coroutines.flow.MutableStateFlow

/** Battery, ringer, DND, headphones and lock state — all from local system broadcasts. */
class SystemMonitors(private val ctx: Context) {
    val locked = MutableStateFlow(false)
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var lastPlugged = -1
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val prefs get() = LookoutApp.prefs
    private val settled get() = SystemClock.elapsedRealtime() - startedAt > 2500

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = (level * 100 / scale).coerceIn(0, 100)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val charging = plugged != 0 &&
                (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
            LiveStore.charging.value = ChargeInfo(pct, charging, status == BatteryManager.BATTERY_STATUS_FULL)
            if (lastPlugged == 0 && plugged != 0 && prefs.live(LiveKind.CHARGING)) {
                val how = when (plugged) {
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless charging"
                    BatteryManager.BATTERY_PLUGGED_USB -> "Charging over USB"
                    else -> "Charging"
                }
                LiveStore.emit(PillEvent(LiveKind.CHARGING, AccentSlot.CHARGING, "$pct%", how, Icons.Rounded.BatteryChargingFull))
            }
            lastPlugged = plugged
        }
    }

    private val ringer = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (isInitialStickyBroadcast || !settled || !prefs.live(LiveKind.RINGER)) return
            val e = when (audio?.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> PillEvent(LiveKind.RINGER, AccentSlot.NOTIFY, "Silent", null, Icons.Rounded.NotificationsOff, durationMs = 1800)
                AudioManager.RINGER_MODE_VIBRATE -> PillEvent(LiveKind.RINGER, AccentSlot.NOTIFY, "Vibrate", null, Icons.Rounded.Vibration, durationMs = 1800)
                else -> PillEvent(LiveKind.RINGER, AccentSlot.NOTIFY, "Ring", null, Icons.Rounded.NotificationsActive, durationMs = 1800)
            }
            LiveStore.emit(e)
        }
    }

    private val dnd = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!settled || !prefs.live(LiveKind.RINGER)) return
            val f = ctx.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            val on = f != null && f != NotificationManager.INTERRUPTION_FILTER_ALL
            LiveStore.emit(PillEvent(LiveKind.RINGER, AccentSlot.NOTIFY,
                if (on) "Do Not Disturb on" else "Do Not Disturb off", null, Icons.Rounded.DoNotDisturbOn, durationMs = 1800))
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = updateLocked()
    }

    private val headphoneTypes = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET,
    )

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            refreshHeadphones()
            val hp = added.firstOrNull { it.type in headphoneTypes && it.isSink } ?: return
            if (settled && prefs.live(LiveKind.HEADPHONES)) {
                LiveStore.emit(PillEvent(LiveKind.HEADPHONES, AccentSlot.MUSIC,
                    hp.productName?.toString()?.ifBlank { null } ?: "Headphones", "Connected", Icons.Rounded.Headphones, durationMs = 2200))
            }
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refreshHeadphones()
    }

    private fun refreshHeadphones() {
        LiveStore.headphones.value = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.any { it.type in headphoneTypes } == true
    }

    fun updateLocked() {
        locked.value = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    }

    fun start() {
        startedAt = SystemClock.elapsedRealtime()
        val flag = Context.RECEIVER_NOT_EXPORTED
        ctx.registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED), flag)
        ctx.registerReceiver(ringer, IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION), flag)
        ctx.registerReceiver(dnd, IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED), flag)
        ctx.registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        }, flag)
        audio?.registerAudioDeviceCallback(devices, handler)
        refreshHeadphones()
        updateLocked()
    }

    fun stop() {
        listOf(battery, ringer, dnd, screen).forEach { runCatching { ctx.unregisterReceiver(it) } }
        runCatching { audio?.unregisterAudioDeviceCallback(devices) }
    }
}
