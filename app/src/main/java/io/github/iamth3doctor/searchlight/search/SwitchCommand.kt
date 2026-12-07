package io.github.iamth3doctor.searchlight.search

import java.util.Locale

/** A quick setting the search bar can act as a switch for. */
enum class QuickSwitch { WIFI, BLUETOOTH, TORCH }

/**
 * What the search text asks of a quick setting: "wifi" names the switch; "wifi on" / "torch off"
 * (then Enter) also sets it. Pure; JVM-tested.
 *
 * @property on true for "… on", false for "… off", null when only the setting was named.
 */
data class SwitchCommand(val target: QuickSwitch, val on: Boolean?) {
    companion object {
        private val NAMES = mapOf(
            "wifi" to QuickSwitch.WIFI,
            "wi-fi" to QuickSwitch.WIFI,
            "wi fi" to QuickSwitch.WIFI,
            "bluetooth" to QuickSwitch.BLUETOOTH,
            "torch" to QuickSwitch.TORCH,
            "flashlight" to QuickSwitch.TORCH,
        )

        /** The command in [query], or null when it isn't one (case and extra spaces ignored). */
        fun parse(query: String): SwitchCommand? {
            val q = query.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            NAMES[q]?.let { return SwitchCommand(it, null) }
            val state = when {
                q.endsWith(" on") -> true
                q.endsWith(" off") -> false
                else -> return null
            }
            val name = q.substringBeforeLast(' ')
            return NAMES[name]?.let { SwitchCommand(it, state) }
        }
    }
}
