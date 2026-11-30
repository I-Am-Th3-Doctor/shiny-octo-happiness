package com.broadsheet.launcher.data

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.telephony.TelephonyManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

data class BatteryInfo(val percent: Int, val charging: Boolean)

data class SignalInfo(
    val wifiConnected: Boolean,
    val wifiBars: Int,          // 0..4
    val mobileConnected: Boolean,
    val mobileBars: Int,        // 0..4, -1 when unknown / no SIM
    val carrier: String?,
    val airplane: Boolean,
)

data class MemoryInfo(val storageFree: Long, val storageTotal: Long, val ramFree: Long, val ramTotal: Long)

class DeviceStatus(private val context: Context) {

    fun battery(): Flow<BatteryInfo> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { trySend(parse(i)) }
        }
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        sticky?.let { trySend(parse(it)) }
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    private fun parse(i: Intent): BatteryInfo {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return BatteryInfo(level * 100 / scale, charging)
    }

    /** Polls every few seconds while collected: cheap, and avoids phone-state permissions. */
    fun signal(): Flow<SignalInfo> = flow {
        while (true) {
            emit(readSignal())
            delay(5_000)
        }
    }.distinctUntilChanged()

    private fun readSignal(): SignalInfo {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val tm = context.getSystemService(TelephonyManager::class.java)
        var wifi = false; var wifiBars = 0; var mobile = false
        @Suppress("DEPRECATION")
        val networks: Array<Network> = cm.allNetworks
        for (n in networks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                wifi = true
                val rssi = if (android.os.Build.VERSION.SDK_INT >= 29) caps.signalStrength else Int.MIN_VALUE
                wifiBars = when {
                    rssi == Int.MIN_VALUE -> 3
                    rssi >= -55 -> 4
                    rssi >= -66 -> 3
                    rssi >= -77 -> 2
                    rssi >= -88 -> 1
                    else -> 0
                }
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) mobile = true
        }
        val bars = try { tm?.signalStrength?.level ?: -1 } catch (_: Exception) { -1 }
        val carrier = try { tm?.networkOperatorName?.ifBlank { null } } catch (_: Exception) { null }
        val airplane = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        return SignalInfo(wifi, wifiBars, mobile, bars, carrier, airplane)
    }

    fun memory(): Flow<MemoryInfo> = flow {
        while (true) {
            emit(readMemory())
            delay(15_000)
        }
    }

    private fun readMemory(): MemoryInfo {
        val stat = StatFs(Environment.getDataDirectory().path)
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return MemoryInfo(stat.availableBytes, stat.totalBytes, mi.availMem, mi.totalMem)
    }
}
