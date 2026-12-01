package com.broadsheet.launcher.data.battery

// Ported from Searchlight (same repository).

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat

/**
 * The battery right now, everything the page shows, read from Android: the battery broadcast
 * (charge, state, charger, health, temperature, voltage, cycle count, charging policy) and
 * BatteryManager (current, charge counter, the time-to-full estimate), the system's own estimate of
 * how long the charge lasts, and Battery Saver. Fields the phone doesn't report are null.
 */
data class BatteryReading(
    val level: Int,
    val status: Int,
    /** BatteryManager.BATTERY_PLUGGED_*; 0 on battery. */
    val plugged: Int,
    val health: Int,
    val tempTenthsC: Int?,
    val milliVolts: Int?,
    /** µA, positive into the battery, negative out of it. */
    val microAmps: Int?,
    val technology: String?,
    val chargeCounterUah: Int?,
    /** The design capacity in mAh, where the phone tells it. */
    val designMah: Double?,
    val cycleCount: Int?,
    /** BatteryManager's charging policy (1 normal, 2/3 adaptive, 4 long life), where it's reported. */
    val chargingPolicy: Int?,
    /** The system's estimate: ms until full (charging) ... */
    val untilFullMs: Long?,
    /** ... or ms the charge lasts (on battery). */
    val untilEmptyMs: Long?,
    val saverOn: Boolean,
) {
    val charging: Boolean get() = status == BatteryManager.BATTERY_STATUS_CHARGING
    val onCharger: Boolean get() = plugged != 0
    val full: Boolean get() = status == BatteryManager.BATTERY_STATUS_FULL || (onCharger && level >= 100)
    val wireless: Boolean get() = plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS
    /** Watts into the battery while charging (measured, not the charger's rating). */
    val watts: Double? get() = if (charging) BatteryMath.watts(microAmps, milliVolts ?: 0)?.takeIf { it > 0.05 } else null
    /** On the charger but not taking charge before full: held by a charge limit or protection. */
    val held: Boolean get() = onCharger && status == BatteryManager.BATTERY_STATUS_NOT_CHARGING && level < 100
    /** A health percentage from real numbers, or null (then [health]'s word). */
    val healthPercent: Int? get() = chargeCounterUah?.let { BatteryMath.healthPercent(it, level, designMah) }

    companion object {
        /** Battery Saver's own setting (what a granted WRITE_SECURE_SETTINGS can change). */
        const val LOW_POWER = "low_power"
        /** The broadcast's cycle count (public from Android 14). */
        private const val EXTRA_CYCLE_COUNT = "android.os.extra.CYCLE_COUNT"
        /** The broadcast's charging policy (Android 14+). */
        private const val EXTRA_CHARGING_STATUS = "android.os.extra.CHARGING_STATUS"

        /** Tests: a reading to show in place of the phone's. */
        @Volatile var override: BatteryReading? = null

        private var design: Double? = null
        private var designRead = false

        fun read(context: Context): BatteryReading? {
            override?.let { return it }
            val i = ContextCompat.registerReceiver(context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                ?: return null
            return from(context, i)
        }

        fun from(context: Context, i: Intent): BatteryReading? {
            val raw = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (raw < 0 || scale <= 0) return null
            val level = raw * 100 / scale
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            val bm = context.getSystemService(BatteryManager::class.java)
            val pm = context.getSystemService(PowerManager::class.java)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
            val current = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
            val counter = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 && it != Int.MIN_VALUE }
            val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
            val mv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 }
            val cycles = if (i.hasExtra(EXTRA_CYCLE_COUNT)) i.getIntExtra(EXTRA_CYCLE_COUNT, -1).takeIf { it >= 0 } else null
            val policy = if (i.hasExtra(EXTRA_CHARGING_STATUS)) i.getIntExtra(EXTRA_CHARGING_STATUS, -1).takeIf { it > 0 } else null
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val toFull = if (plugged != 0 && Build.VERSION.SDK_INT >= 28) bm?.computeChargeTimeRemaining()?.takeIf { it > 0 } else null
            val toEmpty = if (plugged == 0 && Build.VERSION.SDK_INT >= 31) {
                try { pm?.batteryDischargePrediction?.toMillis()?.takeIf { it > 0 } } catch (e: Exception) { null }
            } else null
            return BatteryReading(
                level = level,
                status = status,
                plugged = plugged,
                health = i.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN),
                tempTenthsC = temp,
                milliVolts = mv,
                microAmps = BatteryMath.microAmps(current, charging),
                technology = i.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() },
                chargeCounterUah = counter,
                designMah = designCapacity(context),
                cycleCount = cycles,
                chargingPolicy = policy,
                untilFullMs = toFull,
                untilEmptyMs = toEmpty,
                saverOn = pm?.isPowerSaveMode == true,
            )
        }

        /**
         * The battery's design capacity in mAh, from the phone's power profile (the figure its own
         * battery screen uses), where it's readable; null if not.
         */
        private fun designCapacity(context: Context): Double? {
            if (designRead) return design
            designRead = true
            design = try {
                val c = Class.forName("com.android.internal.os.PowerProfile")
                val profile = c.getConstructor(Context::class.java).newInstance(context)
                (c.getMethod("getBatteryCapacity").invoke(profile) as? Double)?.takeIf { it >= 1000 }
            } catch (e: Throwable) { null }
            return design
        }
    }
}
