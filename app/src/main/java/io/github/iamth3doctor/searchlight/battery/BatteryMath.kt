package io.github.iamth3doctor.searchlight.battery

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The battery's numbers, as the page shows them: the current in one unit and one direction, watts,
 * °F, health against the design, the charge's colour. No Android here, so every rule is unit tested.
 */
object BatteryMath {

    /** Healthy charge: a leaf green. */
    const val GREEN = 0xFF3E9B4F.toInt()
    /** Under 20%: amber. */
    const val AMBER = 0xFFE09A2B.toInt()
    /** Under 10%: a brick red. */
    const val RED = 0xFFCF4433.toInt()
    /** A charging session on the graph: warm sunlight. */
    const val CHARGE = 0xFFF2BE3A.toInt()

    /** The charge's colour: green while healthy, amber below 20%, red below 10%. */
    fun levelColor(level: Int): Int = when {
        level < 10 -> RED
        level < 20 -> AMBER
        else -> GREEN
    }

    /**
     * The current in µA, positive charging and negative draining, whatever the phone reports: µA as
     * Android asks, or mA (some phones), with either sign. [raw] Integer.MIN_VALUE or 0: not reported.
     * [charging]: the battery is taking charge right now (so the current flows in).
     */
    fun microAmps(raw: Int, charging: Boolean): Int? {
        if (raw == Int.MIN_VALUE || raw == 0) return null
        // Under 10 A in mA reads as a few thousand at most: a value that small can only be mA.
        val ua = if (abs(raw) < 10_000) raw * 1000 else raw
        val size = abs(ua)
        return if (charging) size else -size
    }

    /** Watts flowing (charging, positive) from µA and mV; null without both. */
    fun watts(microAmps: Int?, milliVolts: Int): Double? {
        if (microAmps == null || milliVolts <= 0) return null
        return microAmps / 1_000_000.0 * (milliVolts / 1000.0)
    }

    /** "65W", "7.5W" (under 10 W, to a tenth). */
    fun wattsText(w: Double): String {
        val a = abs(w)
        return if (a < 9.95) String.format(java.util.Locale.US, "%.1fW", a) else "${a.roundToInt()}W"
    }

    /** "−1,240 mA" / "+3,100 mA". */
    fun milliAmpsText(microAmps: Int): String {
        val ma = (microAmps / 1000.0).roundToInt()
        val sign = if (ma > 0) "+" else if (ma < 0) "−" else ""
        return sign + String.format(java.util.Locale.US, "%,d mA", abs(ma))
    }

    /** "4.12 V". */
    fun voltsText(milliVolts: Int): String = String.format(java.util.Locale.US, "%.2f V", milliVolts / 1000.0)

    /** °F from the battery's tenths of a °C. */
    fun fahrenheit(tenthsC: Int): Int = (tenthsC / 10.0 * 9 / 5 + 32).roundToInt()

    /**
     * What the battery holds now as a percentage of what it was built to hold: from the charge
     * counter (µAh in it now) at [level]%, against the design capacity (mAh). Only when the numbers
     * make sense (a real design capacity, enough charge in it to scale from, a result between half
     * and a little over new); otherwise null, and the page shows the system's health word instead.
     */
    fun healthPercent(chargeCounterUah: Int, level: Int, designMah: Double?): Int? {
        if (designMah == null || designMah < 1000 || designMah > 20_000) return null
        if (chargeCounterUah <= 0 || chargeCounterUah == Int.MIN_VALUE || level < 30) return null
        val fullMah = chargeCounterUah / 1000.0 / (level / 100.0)
        val pct = fullMah / designMah * 100
        if (pct < 50 || pct > 110) return null
        return pct.roundToInt().coerceAtMost(100)
    }

    /** The full charge it holds now, in mAh (as [healthPercent] works it out). */
    fun fullMah(chargeCounterUah: Int, level: Int): Int = (chargeCounterUah / 1000.0 / (level / 100.0)).roundToInt()

    /** "3 h 05 m", "45 m", "0 m". */
    fun duration(ms: Long): String {
        val min = (ms / 60_000L).coerceAtLeast(0)
        return if (min >= 60) "${min / 60} h ${(min % 60).toString().padStart(2, '0')} m" else "$min m"
    }

    /** A drain figure: "12%", "under 1%". */
    fun drainText(pct: Double): String = if (pct < 0.5) "under 1%" else "${pct.roundToInt()}%"
}
