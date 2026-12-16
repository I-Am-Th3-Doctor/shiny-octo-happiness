package dev.searchlight.lookout.system

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Every way Lookout can be summoned, for Setup & diagnostics. */
enum class Trigger(val title: String) {
    BUBBLE("Owl bubble"),
    ZONE_BL("Tap zone: bottom-left"),
    ZONE_BR("Tap zone: bottom-right"),
    ZONE_TOP("Tap zone: status-bar strip"),
    TWO_FINGER("Two-finger gesture"),
    A11Y_BUTTON("Accessibility button"),
    QS_TILE("Quick Settings tile"),
    ASSIST("Assistant (hold power / assist gesture)"),
}

/** One detection: which trigger, what it saw (e.g. "double tap"), what it did, and when. */
data class Fired(val trigger: Trigger, val saw: String, val did: String, val over: String? = null, val at: Long = System.currentTimeMillis())

/**
 * In-memory record of the last detection per trigger (never persisted, never leaves the phone).
 * Lets Setup show "last tap/gesture detected" honestly: a trigger with no entry has never fired
 * since the service started.
 */
object Triggers {
    val last = MutableStateFlow<Map<Trigger, Fired>>(emptyMap())
    val latest = MutableStateFlow<Fired?>(null)
    /** For the proof checklist: per foreground app, which bubble/zone tap patterns were detected over it. */
    val seenOver = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    fun fired(t: Trigger, saw: String, did: String) {
        val over = dev.searchlight.lookout.overlay.OverlayService.instance?.env?.value?.foregroundPkg
        val f = Fired(t, saw, did, over)
        last.update { it + (t to f) }
        latest.value = f
        if (over != null) seenOver.update { m -> m + (over to (m[over].orEmpty() + saw)) }
        Diag.info("Trigger ${t.title}: $saw → $did (over ${over ?: "?"})")
    }
}
