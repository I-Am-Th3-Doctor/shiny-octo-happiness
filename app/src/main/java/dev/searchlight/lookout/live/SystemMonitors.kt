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
    private var btRegistered = false

    private fun btAllowed() = prefs.live(LiveKind.BLUETOOTH) &&
        ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED

    companion object {
        const val ACTION_BATTERY_LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
    }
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
            val plug = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_AC -> "Plugged in"
                BatteryManager.BATTERY_PLUGGED_DOCK -> "Dock"
                else -> ""
            }
            val remaining = if (charging) runCatching {
                ctx.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining()?.takeIf { it > 0 }?.let { (it / 60_000).toInt() }
            }.getOrNull() else null
            LiveStore.charging.value = ChargeInfo(pct, charging, status == BatteryManager.BATTERY_STATUS_FULL, plug, remaining)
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

    // ---- Bluetooth devices + their battery (needs "Nearby devices" — asked only when you turn it on)
    private val bt = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            runCatching { onBluetooth(i) }.onFailure { dev.searchlight.lookout.system.Diag.error("bluetooth", it) }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun onBluetooth(i: Intent) {
        val dev = i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java) ?: return
        val name = runCatching { dev.alias ?: dev.name }.getOrNull()?.ifBlank { null } ?: "Bluetooth device"
        val cur = LiveStore.bluetooth.value
        when (i.action) {
            android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val level = batteryOf(dev)
                LiveStore.bluetooth.value = BtDevice(dev.address, name, level, System.currentTimeMillis())
                if (settled && prefs.live(LiveKind.BLUETOOTH)) {
                    LiveStore.emit(PillEvent(LiveKind.BLUETOOTH, AccentSlot.DEVICE, name,
                        level?.let { "Connected · $it%" } ?: "Connected", Icons.Rounded.Headphones, durationMs = 3000))
                }
            }
            android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                if (cur?.address == dev.address) LiveStore.bluetooth.value = null
            ACTION_BATTERY_LEVEL -> {
                val level = i.getIntExtra(EXTRA_BATTERY_LEVEL, -1).takeIf { it in 0..100 }
                LiveStore.bluetooth.value = (cur?.takeIf { it.address == dev.address } ?: BtDevice(dev.address, name, null, System.currentTimeMillis()))
                    .copy(level = level)
            }
        }
    }

    /** BluetoothDevice.getBatteryLevel() isn't in the public SDK; try it, fall back to the broadcast. */
    private fun batteryOf(dev: android.bluetooth.BluetoothDevice): Int? = runCatching {
        (dev.javaClass.getMethod("getBatteryLevel").invoke(dev) as Int).takeIf { it in 0..100 }
    }.getOrNull()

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
            // Bluetooth headphones get the richer Bluetooth expansion (name + battery) instead.
            if (hp.type != AudioDeviceInfo.TYPE_WIRED_HEADPHONES && hp.type != AudioDeviceInfo.TYPE_WIRED_HEADSET &&
                hp.type != AudioDeviceInfo.TYPE_USB_HEADSET && btAllowed()) return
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
        refreshBluetooth()
        refreshHeadphones()
        updateLocked()
    }

    /** Registers the Bluetooth receiver once the toggle is on and "Nearby devices" is granted. */
    fun refreshBluetooth() {
        if (btRegistered || !btAllowed()) return
        runCatching {
            ctx.registerReceiver(bt, IntentFilter().apply {
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(ACTION_BATTERY_LEVEL)
            }, Context.RECEIVER_EXPORTED) // protected system broadcasts; nothing else can send them
            btRegistered = true
        }
    }

    fun stop() {
        listOf(battery, ringer, dnd, screen).forEach { runCatching { ctx.unregisterReceiver(it) } }
        if (btRegistered) runCatching { ctx.unregisterReceiver(bt) }
        btRegistered = false
        runCatching { audio?.unregisterAudioDeviceCallback(devices) }
    }
}
