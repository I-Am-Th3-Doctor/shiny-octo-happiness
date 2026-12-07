package io.github.iamth3doctor.searchlight.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.ContextCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.search.QuickSwitch
import io.github.iamth3doctor.searchlight.search.SwitchCommand

/**
 * The search bar's end button as a quick-settings switch: typing "wifi", "bluetooth" or "torch"
 * shows that setting's switch (filled when on), and "torch on" / "wifi off" with Enter sets it.
 *
 * Android's limits, as on the Quick Actions tile: the torch switches here, but since Android 10
 * apps may not switch Wi-Fi or Bluetooth themselves, so those open the system Wi-Fi panel /
 * Bluetooth page, where it's one tap. The switch always shows the real state.
 */
class SearchSwitch(
    private val activity: Activity,
    private val button: View,
    private val circle: View,
    private val icon: ImageView,
) {
    private val main = Handler(Looper.getMainLooper())
    private val camera = activity.getSystemService(CameraManager::class.java)
    private val wifi = activity.applicationContext.getSystemService(WifiManager::class.java)
    private val bluetooth = activity.getSystemService(BluetoothManager::class.java)?.adapter
    private val torchId: String? = try {
        camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    } catch (e: Exception) {
        null
    }
    private var torchOn = false

    /** The setting the switch is showing now, or null when it's hidden. */
    var shown: QuickSwitch? = null
        private set

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) {
                torchOn = enabled
                draw()
            }
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = draw()
    }

    init {
        button.setOnClickListener { shown?.let { set(it, !isOn(it)) } }
    }

    fun start() {
        torchId?.let { camera.registerTorchCallback(torchCallback, main) }
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(activity, stateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        draw()
    }

    fun stop() {
        torchId?.let { camera.unregisterTorchCallback(torchCallback) }
        try { activity.unregisterReceiver(stateReceiver) } catch (e: Exception) { /* not registered */ }
    }

    /** Shows the switch for the setting [query] names, or hides it. True when it's showing. */
    fun update(query: String): Boolean {
        shown = SwitchCommand.parse(query)?.target?.takeIf(::available)
        button.visibility = if (shown != null) View.VISIBLE else View.GONE
        draw()
        return shown != null
    }

    /** Enter on "torch on" / "wifi off" …: does it and returns true; false if [query] isn't one. */
    fun runCommand(query: String): Boolean {
        val cmd = SwitchCommand.parse(query) ?: return false
        val on = cmd.on ?: return false
        if (!available(cmd.target)) return false
        if (isOn(cmd.target) == on) {
            Toast.makeText(activity, activity.getString(R.string.switch_already, label(cmd.target), stateText(on).lowercase()), Toast.LENGTH_SHORT).show()
        } else {
            set(cmd.target, on)
        }
        return true
    }

    fun isOn(s: QuickSwitch): Boolean = when (s) {
        QuickSwitch.TORCH -> torchOn
        QuickSwitch.WIFI -> wifi?.isWifiEnabled == true
        QuickSwitch.BLUETOOTH -> try { bluetooth?.isEnabled == true } catch (e: SecurityException) { false }
    }

    private fun available(s: QuickSwitch) = when (s) {
        QuickSwitch.TORCH -> torchId != null
        QuickSwitch.WIFI -> wifi != null
        QuickSwitch.BLUETOOTH -> bluetooth != null
    }

    private fun set(s: QuickSwitch, on: Boolean) {
        when (s) {
            QuickSwitch.TORCH -> try {
                camera.setTorchMode(torchId ?: return, on)
            } catch (e: Exception) {
                Toast.makeText(activity, R.string.qa_torch_busy, Toast.LENGTH_SHORT).show()
            }
            // Since Android 10, apps may not switch Wi-Fi themselves: the system panel has its switch.
            QuickSwitch.WIFI -> open(Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS))
            // Bluetooth likewise (and asking would need a new permission on Android 12+).
            QuickSwitch.BLUETOOTH -> open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun open(intent: Intent, fallback: Intent? = null) {
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            fallback?.let { runCatching { activity.startActivity(it) } }
        }
    }

    private fun label(s: QuickSwitch) = activity.getString(
        when (s) {
            QuickSwitch.WIFI -> R.string.qa_wifi
            QuickSwitch.BLUETOOTH -> R.string.qa_bluetooth
            QuickSwitch.TORCH -> R.string.qa_torch
        },
    )

    private fun stateText(on: Boolean) = activity.getString(if (on) R.string.state_on else R.string.state_off)

    /** Filled accent when on, the plain control circle when off (as on the Quick Actions tile). */
    fun draw() {
        val s = shown ?: return
        val on = isOn(s)
        icon.setImageResource(
            when (s) {
                QuickSwitch.WIFI -> R.drawable.ic_wifi
                QuickSwitch.BLUETOOTH -> R.drawable.ic_bluetooth
                QuickSwitch.TORCH -> R.drawable.ic_flashlight
            },
        )
        circle.backgroundTintList = ColorStateList.valueOf(activity.color(if (on) R.color.accent else R.color.control_off))
        icon.imageTintList = ColorStateList.valueOf(activity.color(if (on) R.color.on_accent else R.color.on_surface))
        button.contentDescription = label(s)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            button.stateDescription = stateText(on)
        } else {
            button.contentDescription = activity.getString(R.string.switch_desc, label(s), stateText(on))
        }
    }
}
