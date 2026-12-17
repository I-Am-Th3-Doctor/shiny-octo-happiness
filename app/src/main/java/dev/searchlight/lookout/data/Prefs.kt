package dev.searchlight.lookout.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Which physical screen of the foldable we're on. Alignment/position is stored per screen. */
enum class ScreenKind(val key: String, val title: String) {
    COVER("cover", "Cover screen"),
    INNER("inner", "Inner screen");

    companion object {
        fun of(config: Configuration): ScreenKind =
            if (config.smallestScreenWidthDp >= 600) INNER else COVER
    }
}

enum class ThemeMode(val key: String, val title: String) {
    BLACK("black", "True Black"),
    YOU("you", "Material You"),
    LIGHT("light", "Light"),
}

enum class AccentSlot(val key: String, val title: String, val default: Long) {
    IDLE("idle", "Idle pill", 0xFFFFD54A),
    SEARCH("search", "Search", 0xFFFFD54A),
    CHARGING("charging", "Charging", 0xFF4CD964),
    MUSIC("music", "Music", 0xFFFF5E8A),
    CALL("call", "Call", 0xFF34C759),
    TIMER("timer", "Timer / stopwatch", 0xFFFF9F0A),
    NOTIFY("notify", "Notifications & alerts", 0xFF64B5F6),
    NAV("nav", "Navigation", 0xFF2ECC9A),
    ALARM("alarm", "Alarm", 0xFFFFB340),
    RECORD("record", "Screen recording", 0xFFFF453A),
    DEVICE("device", "Bluetooth devices", 0xFF5AC8FA),
}

enum class LiveKind(val key: String, val title: String) {
    CHARGING("charging", "Charging"),
    MUSIC("music", "Music playing"),
    TIMER("timer", "Timer & stopwatch"),
    CALL("call", "Ongoing call"),
    RINGER("ringer", "Silent / vibrate / Do Not Disturb"),
    HEADPHONES("headphones", "Headphones connected"),
    NOTIFICATIONS("notifications", "Notifications"),
    ALARM("alarm", "Alarm & snooze"),
    NAVIGATION("navigation", "Navigation"),
    LIVE("live", "Live updates & scores"),
    RECORDING("recording", "Screen recording"),
    BLUETOOTH("bluetooth", "Bluetooth device battery"),
    WEATHER("weather", "Weather"),
}

enum class TapGesture(val key: String, val title: String, val taps: Int) {
    OFF("off", "Off", 0),
    DOUBLE("double", "Double-tap", 2),
    TRIPLE("triple", "Triple-tap", 3),
}

/** What a summon trigger (owl taps, a tap zone, a two-finger gesture) does. */
enum class SummonAction(val key: String, val title: String) {
    NONE("none", "Nothing"),
    SEARCH("search", "Search"),
    TOP_SIX("top_six", "Top six"),
}

/** Optional invisible tap zones. Off by default; every touch inside one is consumed. */
enum class TapZone(val key: String, val title: String, val where: String) {
    BOTTOM_LEFT("bl", "Bottom-left corner", "the bottom-left corner, above the navigation area"),
    BOTTOM_RIGHT("br", "Bottom-right corner", "the bottom-right corner, above the navigation area"),
    STATUS_STRIP("top", "Status-bar strip", "the status bar, from the left edge to the island"),
}

/** The lighthouse-keeper owl's colourways. */
enum class OwlColorway(val key: String, val title: String) {
    NAVY("navy", "Navy & amber"),
    FOREST("forest", "Forest & cream"),
    CHARCOAL("charcoal", "Charcoal & ember"),
    PLUM("plum", "Plum & gold"),
}

/** How the owl sits in the bubble. */
enum class BubbleFraming(val key: String, val title: String) {
    FULL("full", "Full owl with lantern"),
    PORTRAIT("portrait", "Head in a circle"),
}

/** The bubble character. */
enum class BubbleCharacter(val key: String, val title: String) {
    OWL("owl", "Lighthouse-keeper owl"),
    JUICE("juice", "Juice"),
}

enum class SourceKind(val key: String, val title: String, val subtitle: String) {
    APPS("apps", "Apps", "Fuzzy, typo-tolerant app search with categories"),
    CONTACTS("contacts", "Contacts", "Names with inline call and text buttons"),
    CALENDAR("calendar", "Calendar", "\"today\", \"tomorrow\", weekdays and dates"),
    SETTINGS("settings", "Android settings", "Jump straight to a Settings page"),
    SWITCHES("switches", "Quick switches", "Torch, Wi-Fi, Bluetooth, Do Not Disturb"),
    CALCULATOR("calculator", "Calculator & units", "Inline maths and unit conversions"),
    HANDOFF("handoff", "Web & in-app handoff", "Pass the query to your browser or other apps"),
}

enum class Attire(val key: String, val title: String) {
    SUNGLASSES("sunglasses", "Sunglasses on clear days"),
    SCARF("scarf", "Bundled up when it's cold (owl: knit cap)"),
    UMBRELLA("umbrella", "Rain gear while rain is falling (owl: sou'wester)"),
    HEADPHONES("headphones", "Headphones with music"),
    SLEEPY("sleepy", "Sleepy at night and in Do Not Disturb"),
}

enum class WeatherMode(val key: String, val title: String) {
    AUTO("auto", "From weather app"),
    CLEAR("clear", "Clear"),
    COLD("cold", "Cold"),
    RAIN("rain", "Rain"),
    OFF("off", "Off"),
}

/**
 * All settings live in one SharedPreferences file so backup/restore is a straight dump.
 * [version] ticks on every change so Compose and the overlay can react.
 */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("lookout", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _version.value++ }

    init {
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun setB(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    private fun f(k: String, d: Float) = sp.getFloat(k, d)
    private fun setF(k: String, v: Float) = sp.edit().putFloat(k, v).apply()

    // ---- search sources
    fun source(s: SourceKind) = b("src_${s.key}", true)
    fun setSource(s: SourceKind, on: Boolean) = setB("src_${s.key}", on)

    // ---- live activities
    fun live(k: LiveKind) = b("live_${k.key}", true)
    fun setLive(k: LiveKind, on: Boolean) = setB("live_${k.key}", on)

    // ---- look
    var theme: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.key == sp.getString("theme", "black") } ?: ThemeMode.BLACK
        set(v) = sp.edit().putString("theme", v.key).apply()

    fun accent(slot: AccentSlot): Int = sp.getInt("accent_${slot.key}", slot.default.toInt())
    fun setAccent(slot: AccentSlot, color: Int) = sp.edit().putInt("accent_${slot.key}", color).apply()

    var haptics: Boolean
        get() = b("haptics", true)
        set(v) = setB("haptics", v)

    // ---- pill
    var pillEnabled: Boolean
        get() = b("pill_enabled", true)
        set(v) = setB("pill_enabled", v)
    /** Apps whose notifications never reach the island. */
    var notifBlocked: Set<String>
        get() = sp.getStringSet("notif_blocked", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("notif_blocked", v).apply()
    /** Per-app island colour (ARGB); absent = taken from the app icon. */
    /** An app's own island colours: background and text (ARGB), or null for automatic. */
    fun appColors(pkg: String): Pair<Int, Int>? {
        if (!sp.contains("app_colors_$pkg")) return null
        val p = sp.getString("app_colors_$pkg", "")!!.split('|')
        val bg = p.getOrNull(0)?.toLongOrNull(16)?.toInt() ?: return null
        val fg = p.getOrNull(1)?.toLongOrNull(16)?.toInt() ?: return null
        return bg to fg
    }
    fun setAppColors(pkg: String, c: Pair<Int, Int>?) = sp.edit().apply {
        if (c == null) remove("app_colors_$pkg") else putString("app_colors_$pkg", "${Integer.toHexString(c.first)}|${Integer.toHexString(c.second)}")
    }.apply()
    fun appColorPkgs(): List<String> = sp.all.keys.filter { it.startsWith("app_colors_") }.map { it.removePrefix("app_colors_") }

    /** Top-six apps panel: which Juice gesture opens it. */
    var topSixGesture: TapGesture
        get() = TapGesture.entries.firstOrNull { it.key == sp.getString("top_six_gesture", null) } ?: TapGesture.DOUBLE
        set(v) { sp.edit().putString("top_six_gesture", v.key).apply() }
    /** The six apps (package names), in order; empty = the most-used. */
    var topSix: List<String>
        get() = sp.getString("top_six_apps", "")!!.split(',').filter { it.isNotBlank() }
        set(v) { sp.edit().putString("top_six_apps", v.take(6).joinToString(",")).apply() }
    /** How long Juice waits for a second (or third) tap, ms. */
    var tapWindowMs: Float
        get() = f("tap_window_ms", 300f)
        set(v) = setF("tap_window_ms", v)
    var hideKeyboard: Boolean
        get() = b("island_hide_keyboard", true)
        set(v) = setB("island_hide_keyboard", v)
    var headsUpMs: Float
        get() = f("island_headsup_ms", 4500f)
        set(v) = setF("island_headsup_ms", v)
    /** Camera cutout the island last measured on each screen, "l,t,r,b@WxH". */
    fun detectedCutout(s: ScreenKind): String? = sp.getString("cutout_${s.key}", null)
    fun setDetectedCutout(s: ScreenKind, v: String) { if (detectedCutout(s) != v) sp.edit().putString("cutout_${s.key}", v).apply() }
    var pipOnCollapse: Boolean
        get() = b("pill_pip_on_collapse", true)
        set(v) = setB("pill_pip_on_collapse", v)
    var pillIdleVisible: Boolean
        get() = b("pill_idle_visible", true)
        set(v) = setB("pill_idle_visible", v)
    var hidePillLandscape: Boolean
        get() = b("pill_hide_landscape", true)
        set(v) = setB("pill_hide_landscape", v)

    fun pillX(s: ScreenKind) = f("pill_x_${s.key}", 0f)
    fun pillY(s: ScreenKind) = f("pill_y_${s.key}", 0f)
    fun pillW(s: ScreenKind) = f("pill_w_${s.key}", 112f)
    fun pillH(s: ScreenKind) = f("pill_h_${s.key}", 34f)
    fun setPillX(s: ScreenKind, v: Float) = setF("pill_x_${s.key}", v)
    fun setPillY(s: ScreenKind, v: Float) = setF("pill_y_${s.key}", v)
    fun setPillW(s: ScreenKind, v: Float) = setF("pill_w_${s.key}", v)
    fun setPillH(s: ScreenKind, v: Float) = setF("pill_h_${s.key}", v)
    fun resetPill(s: ScreenKind) = sp.edit()
        .remove("pill_x_${s.key}").remove("pill_y_${s.key}")
        .remove("pill_w_${s.key}").remove("pill_h_${s.key}").apply()

    // ---- Juice
    var juiceEnabled: Boolean
        get() = b("juice_enabled", true)
        set(v) = setB("juice_enabled", v)
    var juiceSize: Float
        get() = f("juice_size", 56f)
        set(v) = setF("juice_size", v)
    var attireEnabled: Boolean
        get() = b("attire_enabled", true)
        set(v) = setB("attire_enabled", v)

    fun attire(a: Attire) = b("attire_${a.key}", true)
    fun setAttire(a: Attire, on: Boolean) = setB("attire_${a.key}", on)

    fun juiceRight(s: ScreenKind) = b("juice_right_${s.key}", false)
    fun setJuiceRight(s: ScreenKind, right: Boolean) = setB("juice_right_${s.key}", right)
    fun juiceY(s: ScreenKind) = f("juice_y_${s.key}", 0.30f)
    fun setJuiceY(s: ScreenKind, v: Float) = setF("juice_y_${s.key}", v)
    fun resetJuice(s: ScreenKind) = sp.edit().remove("juice_right_${s.key}").remove("juice_y_${s.key}").apply()

    // ---- the bubble (owl / Juice) — the always-on summon surface
    var bubbleCharacter: BubbleCharacter
        get() = BubbleCharacter.entries.firstOrNull { it.key == sp.getString("bubble_character", null) } ?: BubbleCharacter.OWL
        set(v) { sp.edit().putString("bubble_character", v.key).apply() }
    var owlColorway: OwlColorway
        get() = OwlColorway.entries.firstOrNull { it.key == sp.getString("owl_colorway", null) } ?: OwlColorway.NAVY
        set(v) { sp.edit().putString("owl_colorway", v.key).apply() }
    var bubbleFraming: BubbleFraming
        get() = BubbleFraming.entries.firstOrNull { it.key == sp.getString("bubble_framing", null) } ?: BubbleFraming.FULL
        set(v) { sp.edit().putString("bubble_framing", v.key).apply() }
    /** Opacity once the bubble has been left alone for a moment (0.2..1). */
    var bubbleRestAlpha: Float
        get() = f("bubble_rest_alpha", 0.85f)
        set(v) = setF("bubble_rest_alpha", v)
    /** How much of the bubble tucks off the screen edge at rest (0..0.6 of its width). */
    var bubblePeek: Float
        get() = f("bubble_peek", 0f)
        set(v) = setF("bubble_peek", v)
    var bubbleHideFullscreen: Boolean
        get() = b("bubble_hide_fullscreen", b("hide_fullscreen", true))
        set(v) = setB("bubble_hide_fullscreen", v)
    var bubbleHideGames: Boolean
        get() = b("bubble_hide_games", b("hide_games", true))
        set(v) = setB("bubble_hide_games", v)
    var bubbleHideKeyboard: Boolean
        get() = b("bubble_hide_keyboard", true)
        set(v) = setB("bubble_hide_keyboard", v)

    // ---- on-screen search (opt-in; off by default)
    /** Read the visible screen of the app underneath when search opens. Off unless you turn it on. */
    var screenSearch: Boolean
        get() = b("screen_search", false)
        set(v) = setB("screen_search", v)
    /** True once the disclosure has been shown and accepted. */
    var screenDisclosed: Boolean
        get() = b("screen_disclosed", false)
        set(v) = setB("screen_disclosed", v)
    /** Apps you excluded by hand. */
    var screenExcluded: Set<String>
        get() = sp.getStringSet("screen_excluded", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("screen_excluded", v).apply()
    /** Auto-detected (banking/finance/password) apps you chose to allow anyway. */
    var screenAllowed: Set<String>
        get() = sp.getStringSet("screen_allowed", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("screen_allowed", v).apply()

    // ---- invisible tap zones (off by default)
    var zonesEnabled: Boolean
        get() = b("zones_enabled", false)
        set(v) = setB("zones_enabled", v)
    fun zoneOn(z: TapZone) = b("zone_on_${z.key}", false)
    fun setZoneOn(z: TapZone, v: Boolean) = setB("zone_on_${z.key}", v)
    /** Tap count for a zone: double or triple (never single — a single tap must stay the app's). */
    fun zoneTaps(z: TapZone): TapGesture =
        TapGesture.entries.firstOrNull { it.key == sp.getString("zone_taps_${z.key}", null) && it != TapGesture.OFF } ?: TapGesture.DOUBLE
    fun setZoneTaps(z: TapZone, g: TapGesture) { sp.edit().putString("zone_taps_${z.key}", g.key).apply() }
    fun zoneAction(z: TapZone): SummonAction =
        SummonAction.entries.firstOrNull { it.key == sp.getString("zone_action_${z.key}", null) && it != SummonAction.NONE }
            ?: if (z == TapZone.BOTTOM_RIGHT) SummonAction.TOP_SIX else SummonAction.SEARCH
    fun setZoneAction(z: TapZone, a: SummonAction) { sp.edit().putString("zone_action_${z.key}", a.key).apply() }
    /** Side of a corner zone, dp. */
    var zoneSize: Float
        get() = f("zone_size", 48f)
        set(v) = setF("zone_size", v)
    var zonesHideFullscreen: Boolean
        get() = b("zones_hide_fullscreen", true)
        set(v) = setB("zones_hide_fullscreen", v)
    var zonesHideKeyboard: Boolean
        get() = b("zones_hide_keyboard", true)
        set(v) = setB("zones_hide_keyboard", v)

    /**
     * Claim the system accessibility button (floating button / nav-bar icon) as a search trigger.
     * Off by default: Android draws that button itself, with Lookout's app icon, and leaves it out
     * of screenshots — it looked like a second, uncapturable character beside the bubble.
     */
    var a11yButtonEnabled: Boolean
        get() = b("a11y_button_enabled", false)
        set(v) = setB("a11y_button_enabled", v)

    // ---- two-finger accessibility gestures (needs touch exploration: opt-in)
    var twoFingerEnabled: Boolean
        get() = b("two_finger_enabled", false)
        set(v) = setB("two_finger_enabled", v)
    var twoFingerDouble: SummonAction
        get() = SummonAction.entries.firstOrNull { it.key == sp.getString("two_finger_double", null) } ?: SummonAction.SEARCH
        set(v) { sp.edit().putString("two_finger_double", v.key).apply() }
    var twoFingerTriple: SummonAction
        get() = SummonAction.entries.firstOrNull { it.key == sp.getString("two_finger_triple", null) } ?: SummonAction.TOP_SIX
        set(v) { sp.edit().putString("two_finger_triple", v.key).apply() }

    var weatherMode: WeatherMode
        get() = WeatherMode.entries.firstOrNull { it.key == sp.getString("weather_mode", "auto") } ?: WeatherMode.AUTO
        set(v) = sp.edit().putString("weather_mode", v.key).apply()
    var weatherPkg: String?
        get() = sp.getString("weather_pkg", null)
        set(v) = sp.edit().putString("weather_pkg", v).apply()

    // ---- hide rules (apply to pill and Juice)
    var hideFullscreen: Boolean
        get() = b("hide_fullscreen", true)
        set(v) = setB("hide_fullscreen", v)
    var hideGames: Boolean
        get() = b("hide_games", true)
        set(v) = setB("hide_games", v)
    var hideJuiceLandscape: Boolean
        get() = b("hide_juice_landscape", true)
        set(v) = setB("hide_juice_landscape", v)
    var hiddenPkgs: Set<String>
        get() = sp.getStringSet("hidden_pkgs", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("hidden_pkgs", v).apply()

    // ---- pause
    var pausedUntil: Long
        get() = sp.getLong("paused_until", 0L)
        set(v) = sp.edit().putLong("paused_until", v).apply()
    val isPaused get() = System.currentTimeMillis() < pausedUntil

    fun pauseOneHour() { pausedUntil = System.currentTimeMillis() + 60 * 60 * 1000L }
    fun resume() { pausedUntil = 0L }

    // ---- learned corrections: normalized query -> package
    val corrections: Map<String, String>
        get() = readMap("corrections").mapValues { it.value.toString() }

    fun learn(query: String, pkg: String) {
        if (query.isBlank()) return
        val m = JSONObject(sp.getString("corrections", "{}")!!)
        m.put(query, pkg)
        sp.edit().putString("corrections", m.toString()).apply()
    }

    fun clearCorrections() = sp.edit().remove("corrections").apply()

    // ---- launch counts for "frequent" suggestions
    val launchCounts: Map<String, Int>
        get() = readMap("launch_counts").mapValues { (it.value as? Number)?.toInt() ?: 0 }

    fun recordLaunch(pkg: String) {
        val m = JSONObject(sp.getString("launch_counts", "{}")!!)
        m.put(pkg, m.optInt(pkg, 0) + 1)
        sp.edit().putString("launch_counts", m.toString()).apply()
    }

    private fun readMap(key: String): Map<String, Any> {
        val o = runCatching { JSONObject(sp.getString(key, "{}")!!) }.getOrElse { JSONObject() }
        return o.keys().asSequence().associateWith { o.get(it) }
    }

    // ---- backup / restore
    fun exportJson(): String {
        val out = JSONObject()
        out.put("app", "lookout")
        out.put("format", 1)
        out.put("exportedAt", System.currentTimeMillis())
        val p = JSONObject()
        for ((k, v) in sp.all) {
            if (k == "paused_until") continue
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            p.put(k, e)
        }
        out.put("prefs", p)
        return out.toString(2)
    }

    /** Returns number of restored keys, or -1 if the file isn't a Lookout backup. */
    fun importJson(text: String): Int {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return -1
        if (root.optString("app") != "lookout") return -1
        val p = root.optJSONObject("prefs") ?: return -1
        val ed = sp.edit().clear()
        var n = 0
        for (k in p.keys()) {
            val e = p.getJSONObject(k)
            when (e.optString("t")) {
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "s" -> ed.putString(k, e.getString("v"))
                "ss" -> {
                    val a = e.getJSONArray("v")
                    ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                }
                else -> continue
            }
            n++
        }
        ed.apply()
        return n
    }
}

/** Call at the top of a composable to recompose whenever any setting changes. */
@Composable
fun Prefs.observe(): Long = version.collectAsState().value
