package com.broadsheet.launcher.data

import kotlinx.serialization.Serializable

/** Every kind of tile that can live on the home grid. */
@Serializable
enum class TileType(val title: String, val defaultW: Int, val defaultH: Int) {
    CLOCK("Clock", 4, 2),
    CALENDAR("Month calendar", 2, 2),
    WEATHER("Weather", 2, 2),
    MUSIC("Music", 2, 1),
    BATTERY("Battery", 2, 1),
    SIGNAL("Signal", 2, 1),
    STORAGE("Storage & RAM", 2, 1),
    QUOTE("Quote", 4, 1),
    PICTURE("Picture", 4, 2),
    SEARCH("Google search bar", 4, 1),
    APP("App", 1, 1),
}

@Serializable
data class Tile(
    val id: String,
    val type: TileType,
    val col: Int,
    val row: Int,
    val w: Int,
    val h: Int,
    /** For [TileType.APP]: the app key (see [AppKey]). */
    val appKey: String? = null,
)

@Serializable
data class Page(val tiles: List<Tile> = emptyList())

@Serializable
enum class Gesture(val title: String) {
    SWIPE_UP("Swipe up"),
    SWIPE_DOWN("Swipe down"),
    SWIPE_LEFT("Swipe left"),
    SWIPE_RIGHT("Swipe right"),
    DOUBLE_TAP("Double tap"),
    TRIPLE_TAP("Triple tap"),
    LONG_PRESS("Long press"),
}

@Serializable
enum class ActionType(val title: String) {
    NONE("None"),
    TOP_SIX("Open the top-six panel"),
    SEARCH("Open search"),
    LOCK("Lock screen"),
    DRAWER("Open app drawer"),
    CALENDAR("Open calendar"),
    APP("Open an app"),
}

@Serializable
data class GestureAction(val type: ActionType = ActionType.NONE, val appKey: String? = null)

@Serializable
enum class WeekStart(val title: String, val isoDay: Int) {
    MONDAY("Monday", 1), SATURDAY("Saturday", 6), SUNDAY("Sunday", 7)
}

@Serializable
enum class NightMode(val title: String) {
    AUTO("Sunset to sunrise"), OFF("Off (always day)"), ALWAYS("Always night")
}

@Serializable
data class Settings(
    val accent: Long = 0xFFB91C1C,
    val use24h: Boolean = false,
    val fahrenheit: Boolean = true,
    val columns: Int = 4,
    val rows: Int = 9,
    val iconSizeDp: Int = 44,
    val cornerDp: Int = 0,
    val showStatusBar: Boolean = true,
    val weekStart: WeekStart = WeekStart.SUNDAY,
    val nightMode: NightMode = NightMode.AUTO,
    val layoutLocked: Boolean = false,
    val lockEnabled: Boolean = false,
    val iconPack: String? = null,
    val gestures: Map<Gesture, GestureAction> = defaultGestures(),
    /** Manual weather location. Null = use the device's coarse location. */
    val manualLocation: SavedLocation? = null,
)

fun defaultGestures(): Map<Gesture, GestureAction> = Gesture.entries.associateWith {
    when (it) {
        Gesture.SWIPE_UP -> GestureAction(ActionType.DRAWER)
        Gesture.DOUBLE_TAP -> GestureAction(ActionType.LOCK)
        else -> GestureAction(ActionType.NONE)
    }
}

@Serializable
data class SavedLocation(val name: String, val lat: Double, val lon: Double)

/** User overrides for one app. */
@Serializable
data class AppMeta(
    val label: String? = null,
    val hidden: Boolean = false,
    /** "pack:<package>:<drawableName>" or "file:<name>" (custom image in filesDir). */
    val icon: String? = null,
)

@Serializable
data class WeatherCache(
    val tempC: Double,
    val code: Int,
    val place: String,
    val lat: Double,
    val lon: Double,
    val fetchedAt: Long,
    /** Epoch millis for the next few sunrise/sunset times, from Open-Meteo `daily`. */
    val sunrises: List<Long> = emptyList(),
    val sunsets: List<Long> = emptyList(),
)

@Serializable
data class LauncherState(
    val version: Int = 1,
    val settings: Settings = Settings(),
    val pages: List<Page> = listOf(defaultPage()),
    val apps: Map<String, AppMeta> = emptyMap(),
    val launchCounts: Map<String, Int> = emptyMap(),
    /** Next Up takeovers dismissed with ×, keyed "eventId@beginMillis". */
    val dismissedEvents: Set<String> = emptySet(),
    val quoteOffset: Int = 0,
    val quoteOffsetDay: Long = 0,
    val weather: WeatherCache? = null,
    /** True when the user picked their own photo for the picture tile. */
    val customPicture: Boolean = false,
)

fun defaultPage(): Page {
    var n = 0
    fun t(type: TileType, c: Int, r: Int, w: Int = type.defaultW, h: Int = type.defaultH) =
        Tile("t${n++}", type, c, r, w, h)
    return Page(
        listOf(
            t(TileType.CLOCK, 0, 0),
            t(TileType.CALENDAR, 0, 2),
            t(TileType.WEATHER, 2, 2),
            t(TileType.QUOTE, 0, 4),
            t(TileType.BATTERY, 0, 5),
            t(TileType.SIGNAL, 2, 5),
            t(TileType.MUSIC, 0, 6),
            t(TileType.STORAGE, 2, 6),
            t(TileType.PICTURE, 0, 7),
        )
    )
}
