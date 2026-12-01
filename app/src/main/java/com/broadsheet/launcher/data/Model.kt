package com.broadsheet.launcher.data

import kotlinx.serialization.Serializable

/** Every kind of tile that can live on the home grid. */
@Serializable
enum class TileType(val title: String, val defaultW: Int, val defaultH: Int) {
    CLOCK("Clock", 6, 2),
    CALENDAR("Month calendar", 3, 2),
    WEATHER("Weather", 3, 2),
    MUSIC("Music", 3, 1),
    BATTERY("Battery", 3, 1),
    SIGNAL("Signal", 3, 1),
    STORAGE("Storage & RAM", 3, 1),
    QUOTE("Quote", 6, 1),
    PICTURE("Picture", 6, 2),
    SEARCH("Google search bar", 6, 1),
    /** A third of the default 6-column page, like Paper Launcher's 3-across app tiles. */
    APP("App", 2, 1),
}

/**
 * The six everyday apps placed on a new home screen and in the top-six panel, in this order.
 * [accentIcon]: the Browser globe and Camera are printed in the accent colour.
 */
@Serializable
enum class AppRole(val title: String, val accentIcon: Boolean) {
    PHONE("Phone", false),
    MESSAGES("Messages", false),
    BROWSER("Browser", true),
    SETTINGS("Settings", false),
    PHOTOS("Photos", false),
    CAMERA("Camera", true),
}

/** One entry of the top-six panel. */
@Serializable
data class Shortcut(val appKey: String, val role: AppRole? = null)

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
    /** For the six default app tiles: which everyday app this is (label + house icon). */
    val role: AppRole? = null,
    /**
     * For tiles bound to the top six: which slot (0-5) they show. The slot decides the app,
     * so changing a slot in Settings changes the tile and the panel together.
     */
    val slot: Int? = null,
)

/** What an app tile opens: its top-six slot if it has one, else its own app. */
fun Tile.target(s: LauncherState): Shortcut? =
    if (slot != null) s.topSix.getOrNull(slot) else appKey?.let { Shortcut(it, role) }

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
    val columns: Int = 6,
    val rows: Int = 11,
    val iconSizeDp: Int = 44,
    val cornerDp: Int = 0,
    val showStatusBar: Boolean = true,
    /** The music tile's player: opened when nothing is playing (package name; null = not chosen). */
    val musicPlayer: String? = null,
    /** Prints each gesture step at the top of the home screen (also always in logcat). */
    val showGestureLog: Boolean = false,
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
        Gesture.TRIPLE_TAP -> GestureAction(ActionType.TOP_SIX)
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
    val version: Int = CURRENT_VERSION,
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
    /** Set once the six default app tiles and the top-six panel have been filled in. */
    val defaultAppsPlaced: Boolean = false,
    val wallpaper: WallpaperState = WallpaperState(),
    /** The top-six panel: six slots in a fixed order (null = empty slot). Settings › Top six edits them. */
    val topSix: List<Shortcut?> = emptyList(),
)

const val CURRENT_VERSION = 3

/** Settings › Wallpaper: what Android's own wallpaper (home + lock screen) is set to. */
@Serializable
enum class WallpaperChoice(val title: String) {
    PAPER("Plain paper"),
    ENGRAVING("Engraved mountains"),
    PHOTO("My photo as newsprint"),
}

/** The wallpaper that was there before Broadsheet's, so it can be put back. */
@Serializable
data class WallpaperBackup(
    /** A live wallpaper's component: restored through Android's own "Set wallpaper" screen. */
    val liveComponent: String? = null,
    /** Static images copied to app storage (lock only if it differed from home). */
    val hasSystemImage: Boolean = false,
    val hasLockImage: Boolean = false,
    /** Android's built-in default was showing: restore by clearing. */
    val wasDefault: Boolean = false,
    val savedAt: Long = 0,
)

@Serializable
data class WallpaperState(
    /** The Broadsheet wallpaper currently set on the system, or null when it isn't ours. */
    val applied: WallpaperChoice? = null,
    /** Which variant is on the system right now (night print or day). */
    val appliedNight: Boolean = false,
    /** Android's id for the wallpaper we set, to notice if it's changed elsewhere. */
    val systemId: Int = -1,
    val backup: WallpaperBackup? = null,
)

fun defaultPage(): Page {
    var n = 0
    fun t(type: TileType, c: Int, r: Int, w: Int = type.defaultW, h: Int = type.defaultH) =
        Tile("t${n++}", type, c, r, w, h)
    return Page(
        listOf(
            t(TileType.CLOCK, 0, 0),
            t(TileType.CALENDAR, 0, 2),
            t(TileType.WEATHER, 3, 2),
            t(TileType.QUOTE, 0, 4),
            t(TileType.BATTERY, 0, 5),
            t(TileType.SIGNAL, 3, 5),
            t(TileType.MUSIC, 0, 6),
            t(TileType.STORAGE, 3, 6),
            t(TileType.PICTURE, 0, 7),
            // Rows 9-10: the six app tiles, filled in once the apps are known (DefaultApps).
        )
    )
}
