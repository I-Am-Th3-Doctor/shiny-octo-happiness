package io.github.iamth3doctor.searchlight.data

import io.github.iamth3doctor.searchlight.ui.GlassTint
import io.github.iamth3doctor.searchlight.apps.FavoriteSlots
import android.content.Context
import io.github.iamth3doctor.searchlight.cards.CardType
import io.github.iamth3doctor.searchlight.cards.QuickAction
import io.github.iamth3doctor.searchlight.cards.SlotConfig
import io.github.iamth3doctor.searchlight.gestures.GestureAction
import io.github.iamth3doctor.searchlight.gestures.HomeGesture
import io.github.iamth3doctor.searchlight.weather.GeoPlace
import io.github.iamth3doctor.searchlight.weather.TempUnit
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.widgets.GridSpec
import io.github.iamth3doctor.searchlight.widgets.WidgetGrid

/** All persisted state. Everything stays in this app's private storage. */
class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("searchlight", Context.MODE_PRIVATE)
    private val usageSp = context.getSharedPreferences("usage", Context.MODE_PRIVATE)

    // Read once; launch counts are consulted on every keystroke.
    private val usage = HashMap<String, Int>().apply {
        usageSp.all.forEach { (k, v) -> if (v is Int) put(k, v) }
    }

    private val spellingSp = context.getSharedPreferences("spellings", Context.MODE_PRIVATE)

    // Misspelled searches you corrected by tapping the app you meant: query -> app key.
    private val spellings = HashMap<String, String>().apply {
        spellingSp.all.forEach { (k, v) -> if (v is String) put(k, v) }
    }

    private val favoriteListeners = mutableListOf<() -> Unit>()

    init {
        // The predicted slot can't be pinned any more: a pin left from before is released.
        if (sp.contains(KEY_PREDICTION_PINNED)) sp.edit().remove(KEY_PREDICTION_PINNED).apply()
    }

    /** Off by default: the idle home screen shows the glance cards, the keyboard would cover them. */
    var autoOpenKeyboard: Boolean
        get() = sp.getBoolean(KEY_AUTO_KEYBOARD, false)
        set(value) = sp.edit().putBoolean(KEY_AUTO_KEYBOARD, value).apply()

    /** Custom pill text; empty means the automatic "Good morning/afternoon/evening". */
    var greeting: String
        get() = sp.getString(KEY_GREETING, "").orEmpty()
        set(value) = sp.edit().putString(KEY_GREETING, value.trim()).apply()

    var webEngine: WebEngine
        get() = WebEngine.entries.firstOrNull { it.name == sp.getString(KEY_WEB_ENGINE, null) } ?: WebEngine.GOOGLE
        set(value) = sp.edit().putString(KEY_WEB_ENGINE, value.name).apply()

    /** The saved custom engine (empty until saved). Kept when another engine is picked. */
    val customEngineName: String get() = sp.getString(KEY_CUSTOM_ENGINE_NAME, "").orEmpty()
    val customEngineUrl: String get() = sp.getString(KEY_CUSTOM_ENGINE_URL, "").orEmpty()
    val hasCustomEngine: Boolean get() = WebSearchUrl.check(customEngineName, customEngineUrl) == null

    /** Saves the custom engine and selects it; refused (false, nothing changes) unless [WebSearchUrl.check] passes. */
    fun saveCustomEngine(name: String, url: String): Boolean {
        if (WebSearchUrl.check(name, url) != null) return false
        sp.edit().putString(KEY_CUSTOM_ENGINE_NAME, name.trim()).putString(KEY_CUSTOM_ENGINE_URL, url.trim())
            .putString(KEY_WEB_ENGINE, WebEngine.CUSTOM.name).apply()
        return true
    }

    /** Where a web search goes: the chosen preset, or the saved custom engine (Google if there's none). */
    val webTarget: WebTarget
        get() {
            val e = webEngine
            if (e != WebEngine.CUSTOM) return WebTarget(e.label, e.template)
            return if (hasCustomEngine) WebTarget(customEngineName, customEngineUrl) else WebTarget(WebEngine.GOOGLE.label, WebEngine.GOOGLE.template)
        }

    /** The "grant access to search contacts & files" row in results, until dismissed. */
    var accessHintDismissed: Boolean
        get() = sp.getBoolean(KEY_ACCESS_HINT_DISMISSED, false)
        set(value) = sp.edit().putBoolean(KEY_ACCESS_HINT_DISMISSED, value).apply()

    /** Asked once whether to allow notification access for the unread badges (whatever the answer). */
    var badgeAccessAsked: Boolean
        get() = sp.getBoolean(KEY_BADGE_ASKED, false)
        set(value) = sp.edit().putBoolean(KEY_BADGE_ASKED, value).apply()

    /** Asked once to turn on the accessibility service that double-tap to lock needs. */
    var lockAccessAsked: Boolean
        get() = sp.getBoolean(KEY_LOCK_ASKED, false)
        set(value) = sp.edit().putBoolean(KEY_LOCK_ASKED, value).apply()

    /** Focus: home shows only search and the favorites. Stays on until turned off, restarts too. */
    var focusMode: Boolean
        get() = sp.getBoolean(KEY_FOCUS, false)
        set(value) {
            // Every way in or out comes through here: the glass goes clear on the way in and
            // back to what it was on the way out (FocusGlass).
            if (value != focusMode) saveGlass(if (value) FocusGlass.enter(glassState()) else FocusGlass.exit(glassState()))
            sp.edit().putBoolean(KEY_FOCUS, value).apply()
            focusListeners.toList().forEach { it() }
        }

    /** The Glass transparency slider moved: in Focus, that level then stays after leaving it. */
    fun setGlassLevelByUser(value: Int) = saveGlass(FocusGlass.userSet(glassState(), value.coerceIn(0, GlassTint.LEVEL_MAX)))

    private fun glassState() = FocusGlass.State(
        glassLevel,
        sp.getInt(KEY_GLASS_BEFORE_FOCUS, -1).takeIf { it >= 0 },
        sp.getBoolean(KEY_GLASS_CHANGED_IN_FOCUS, false),
    )

    private fun saveGlass(s: FocusGlass.State) {
        sp.edit()
            .putInt(KEY_GLASS_LEVEL, s.level.coerceIn(0, GlassTint.LEVEL_MAX))
            .putInt(KEY_GLASS_BEFORE_FOCUS, s.saved ?: -1)
            .putBoolean(KEY_GLASS_CHANGED_IN_FOCUS, s.changedInFocus)
            .apply()
    }

    /**
     * The apps that stay available in Focus (packages). Set once from the default Phone and
     * Messaging apps ([ensureFocusAllowlist]); from then on it's the person's list.
     */
    var focusAllowlist: Set<String>
        get() = sp.getStringSet(KEY_FOCUS_ALLOWLIST, null)?.toSet() ?: emptySet()
        set(value) {
            sp.edit().putStringSet(KEY_FOCUS_ALLOWLIST, value.toSet()).apply()
            focusListeners.toList().forEach { it() }
        }

    /** First setup only: the default Phone and Messaging apps. Later default changes don't touch it. */
    fun ensureFocusAllowlist(defaults: List<String>) {
        if (!sp.contains(KEY_FOCUS_ALLOWLIST)) sp.edit().putStringSet(KEY_FOCUS_ALLOWLIST, defaults.toSet()).apply()
    }

    /** What happens to apps not on the allowlist in Focus: Blocked (default) or Hidden. */
    var focusRestriction: io.github.iamth3doctor.searchlight.focus.FocusRules.Restriction
        get() = io.github.iamth3doctor.searchlight.focus.FocusRules.Restriction.entries
            .firstOrNull { it.name == sp.getString(KEY_FOCUS_RESTRICTION, null) }
            ?: io.github.iamth3doctor.searchlight.focus.FocusRules.Restriction.BLOCKED
        set(value) {
            sp.edit().putString(KEY_FOCUS_RESTRICTION, value.name).apply()
            focusListeners.toList().forEach { it() }
        }

    /** The interruption filter from before Focus turned DND on (FocusRules.NONE: none saved). */
    var dndBeforeFocus: Int
        get() = sp.getInt(KEY_DND_BEFORE_FOCUS, io.github.iamth3doctor.searchlight.focus.FocusRules.NONE)
        set(value) = sp.edit().putInt(KEY_DND_BEFORE_FOCUS, value).apply()

    /** Asked once to grant Do Not Disturb access for Focus; told once it's unavailable without it. */
    var focusDndAsked: Boolean
        get() = sp.getBoolean(KEY_FOCUS_DND_ASKED, false)
        set(value) = sp.edit().putBoolean(KEY_FOCUS_DND_ASKED, value).apply()
    var focusDndNoticeShown: Boolean
        get() = sp.getBoolean(KEY_FOCUS_DND_NOTICE, false)
        set(value) = sp.edit().putBoolean(KEY_FOCUS_DND_NOTICE, value).apply()

    private val focusListeners = mutableListOf<() -> Unit>()
    fun addFocusListener(l: () -> Unit) { focusListeners += l }
    fun removeFocusListener(l: () -> Unit) { focusListeners -= l }

    /** Runtime permissions we've asked for at least once (Android stops showing the prompt after a denial). */
    fun wasAsked(permission: String) = permission in sp.getStringSet(KEY_ASKED, emptySet()).orEmpty()
    fun markAsked(permissions: Array<String>) =
        sp.edit().putStringSet(KEY_ASKED, sp.getStringSet(KEY_ASKED, emptySet()).orEmpty() + permissions).apply()

    // ---- Widget Center ----

    /** All built-in cards in display order (new card types get appended). */
    var cardOrder: List<CardType>
        get() {
            val saved = sp.getString(KEY_CARDS, null).orEmpty().split(',')
                .mapNotNull { n -> CardType.entries.firstOrNull { it.name == n } }.distinct()
            return saved + CardType.entries.filter { it !in saved }
        }
        set(value) = sp.edit().putString(KEY_CARDS, value.joinToString(",") { it.name }).apply()

    var disabledCards: Set<CardType>
        get() = sp.getStringSet(KEY_DISABLED_CARDS, emptySet()).orEmpty()
            .mapNotNullTo(HashSet()) { n -> CardType.entries.firstOrNull { it.name == n } }
        set(value) = sp.edit().putStringSet(KEY_DISABLED_CARDS, value.mapTo(HashSet()) { it.name }).apply()

    /** What the pager shows, in order. */
    val enabledCards: List<CardType> get() = disabledCards.let { off -> cardOrder.filter { it !in off } }

    /** The card the home screen returns to. Weather by default. */
    var idleCard: CardType
        get() = CardType.entries.firstOrNull { it.name == sp.getString(KEY_IDLE_CARD, null) } ?: CardType.WEATHER
        set(value) = sp.edit().putString(KEY_IDLE_CARD, value.name).apply()

    var musicAutoFront: Boolean
        get() = sp.getBoolean(KEY_MUSIC_FRONT, true)
        set(value) = sp.edit().putBoolean(KEY_MUSIC_FRONT, value).apply()

    // ---- Island ----

    /** Home's island at the top of the screen. */
    var islandOn: Boolean
        get() = sp.getBoolean(KEY_ISLAND_ON, true)
        set(value) = sp.edit().putBoolean(KEY_ISLAND_ON, value).apply()

    /** The island while the drawer, search or the keyboard is up. */
    var islandWhileBusy: io.github.iamth3doctor.searchlight.island.IslandModel.Busy
        get() = io.github.iamth3doctor.searchlight.island.IslandModel.Busy.entries.firstOrNull { it.name == sp.getString(KEY_ISLAND_BUSY, null) }
            ?: io.github.iamth3doctor.searchlight.island.IslandModel.Busy.SMALL
        set(value) = sp.edit().putString(KEY_ISLAND_BUSY, value.name).apply()

    /** What the island does with nothing going on. */
    var islandIdle: io.github.iamth3doctor.searchlight.island.IslandModel.Idle
        get() = io.github.iamth3doctor.searchlight.island.IslandModel.Idle.entries.firstOrNull { it.name == sp.getString(KEY_ISLAND_IDLE, null) }
            ?: io.github.iamth3doctor.searchlight.island.IslandModel.Idle.MINIMAL
        set(value) = sp.edit().putString(KEY_ISLAND_IDLE, value.name).apply()

    /** Accent colours from the artwork or the notification's own colour. */
    var islandDynamicColor: Boolean
        get() = sp.getBoolean(KEY_ISLAND_DYNAMIC, true)
        set(value) = sp.edit().putBoolean(KEY_ISLAND_DYNAMIC, value).apply()

    /** New notifications show in the island. */
    var islandNotifications: Boolean
        get() = sp.getBoolean(KEY_ISLAND_NOTES, true)
        set(value) = sp.edit().putBoolean(KEY_ISLAND_NOTES, value).apply()

    /** Apps whose notifications stay out of the island. */
    var islandMutedApps: Set<String>
        get() = sp.getStringSet(KEY_ISLAND_MUTED, null)?.toSet().orEmpty()
        set(value) = sp.edit().putStringSet(KEY_ISLAND_MUTED, value).apply()

    /** Per-app island colours, "package|background|text". */
    var islandAppColors: Set<String>
        get() = sp.getStringSet(KEY_ISLAND_COLORS, null)?.toSet().orEmpty()
        set(value) = sp.edit().putStringSet(KEY_ISLAND_COLORS, value).apply()


    /** Package name of the music app the Music tile binds to; null = whatever is playing. */
    var defaultMusicPackage: String?
        get() = sp.getString(KEY_MUSIC_PACKAGE, null)
        set(value) = sp.edit().putString(KEY_MUSIC_PACKAGE, value).apply()

    /** The four Quick Actions slots, in order. Unknown/missing entries fall back per slot. */
    var quickActionSlots: List<QuickAction>
        get() = SlotConfig.parse(
            sp.getString(KEY_QA_SLOTS, null),
            QuickAction.entries.mapTo(HashSet()) { it.name },
            QuickAction.DEFAULTS.map { it.name },
        ).map { QuickAction.valueOf(it) }
        set(value) = sp.edit().putString(KEY_QA_SLOTS, SlotConfig.serialize(value.map { it.name })).apply()

    fun setQuickActionSlot(index: Int, action: QuickAction) {
        quickActionSlots = quickActionSlots.toMutableList().also { it[index] = action }
    }

    /** Real Android widgets on the home grid (folded): cell position + span each, never pixels. */
    var widgetGrid: List<GridSpec>
        get() = WidgetGrid.parse(sp.getString(KEY_WIDGET_GRID, null))
        set(value) = sp.edit().putString(KEY_WIDGET_GRID, WidgetGrid.serialize(value)).apply()

    /** The same widgets' own arrangement on the unfolded screen (7 columns). */
    /** Which built-in widget each built-in id (negative) is: "id:key;id:key". Missing: Calendar (the first one). */
    var builtInTypes: Map<Int, String>
        get() = sp.getString(KEY_BUILTIN_TYPES, null).orEmpty().split(';').mapNotNull { e ->
            val id = e.substringBefore(':', "").toIntOrNull() ?: return@mapNotNull null
            id to e.substringAfter(':')
        }.toMap()
        set(value) = sp.edit().putString(KEY_BUILTIN_TYPES, value.entries.joinToString(";") { "${it.key}:${it.value}" }).apply()

    /** The weather screen's sound and haptics (on unless turned off there; never while the phone is silenced). */
    var weatherSound: Boolean
        get() = sp.getBoolean(KEY_WEATHER_SOUND, true)
        set(value) = sp.edit().putBoolean(KEY_WEATHER_SOUND, value).apply()

    /** The weather app's front page: "scene" (the living scene, the default) or "gestalt". */
    var weatherHero: String
        get() = sp.getString(KEY_WEATHER_HERO, null) ?: "scene"
        set(value) = sp.edit().putString(KEY_WEATHER_HERO, value).apply()

    /** What the Gestalt front page's dial shows ([io.github.iamth3doctor.searchlight.weather.GestaltArt.Dial] key). */
    var weatherDial: String?
        get() = sp.getString(KEY_WEATHER_DIAL, null)
        set(value) = sp.edit().putString(KEY_WEATHER_DIAL, value).apply()

    /** The weather app's skin ([io.github.iamth3doctor.searchlight.weather.WeatherSkin] key; null: the default). */
    var weatherSkin: String?
        get() = sp.getString(KEY_WEATHER_SKIN, null)
        set(value) = sp.edit().putString(KEY_WEATHER_SKIN, value).apply()

    var widgetGridUnfolded: List<GridSpec>
        get() = WidgetGrid.parse(sp.getString(KEY_WIDGET_GRID_UNFOLDED, null))
        set(value) = sp.edit().putString(KEY_WIDGET_GRID_UNFOLDED, WidgetGrid.serialize(value)).apply()

    /** The calendar the Calendar widget adds events to (-1: the primary Google calendar). */
    var calendarTarget: Long
        get() = sp.getLong(KEY_CALENDAR_TARGET, -1L)
        set(value) = sp.edit().putLong(KEY_CALENDAR_TARGET, value).apply()

    /** Event occurrences whose "Next up" takeover was dismissed ("id:begin:end"; see NextUp.entry). */
    var nextUpDismissed: Set<String>
        get() = sp.getStringSet(KEY_NEXT_UP_DISMISSED, null)?.toSet().orEmpty()
        set(value) = sp.edit().putStringSet(KEY_NEXT_UP_DISMISSED, HashSet(value)).apply()

    /** The Calendar widget has asked Android for calendar access at least once. */
    var calendarPermissionAsked: Boolean
        get() = sp.getBoolean(KEY_CALENDAR_PERMISSION_ASKED, false)
        set(value) = sp.edit().putBoolean(KEY_CALENDAR_PERMISSION_ASKED, value).apply()

    /**
     * The pre-grid single-column layout ("id:heightDp,…"), returned once and then deleted.
     * Only used to carry existing widgets over to the grid.
     */
    fun takeLegacyWidgetStack(): List<Pair<Int, Int>>? {
        val raw = sp.getString(KEY_LEGACY_WIDGETS, null) ?: return null
        sp.edit().remove(KEY_LEGACY_WIDGETS).apply()
        return raw.split(',').mapNotNull { part ->
            val bits = part.split(':')
            val id = bits.getOrNull(0)?.trim()?.toIntOrNull() ?: return@mapNotNull null
            val h = bits.getOrNull(1)?.trim()?.toIntOrNull() ?: return@mapNotNull null
            id to h
        }
    }

    // ---- Weather ----

    /** Default °F. Stored as a name so it survives app updates. */
    var tempUnit: TempUnit
        get() = TempUnit.entries.firstOrNull { it.name == sp.getString(KEY_TEMP_UNIT, null) } ?: TempUnit.FAHRENHEIT
        set(value) = sp.edit().putString(KEY_TEMP_UNIT, value.name).apply()

    /** null = use device location; otherwise the place picked by ZIP/city search. */
    var manualPlace: GeoPlace?
        get() {
            val name = sp.getString(KEY_PLACE_NAME, null) ?: return null
            return GeoPlace(
                name,
                sp.getString(KEY_PLACE_ADMIN, null),
                sp.getString(KEY_PLACE_COUNTRY, null),
                java.lang.Double.longBitsToDouble(sp.getLong(KEY_PLACE_LAT, 0)),
                java.lang.Double.longBitsToDouble(sp.getLong(KEY_PLACE_LON, 0)),
            )
        }
        set(value) {
            val e = sp.edit()
            if (value == null) {
                e.remove(KEY_PLACE_NAME).remove(KEY_PLACE_ADMIN).remove(KEY_PLACE_COUNTRY).remove(KEY_PLACE_LAT).remove(KEY_PLACE_LON)
            } else {
                e.putString(KEY_PLACE_NAME, value.name).putString(KEY_PLACE_ADMIN, value.admin)
                    .putString(KEY_PLACE_COUNTRY, value.countryCode)
                    .putLong(KEY_PLACE_LAT, java.lang.Double.doubleToRawLongBits(value.latitude))
                    .putLong(KEY_PLACE_LON, java.lang.Double.doubleToRawLongBits(value.longitude))
            }
            e.apply()
        }

    var lastWeather: WeatherData?
        get() = sp.getString(KEY_WEATHER, null)?.let(WeatherData::fromJson)
        set(value) = sp.edit().putString(KEY_WEATHER, value?.toJson()).apply()

    /** The city the weather shows (picked on the weather screen); null = home (device location or [manualPlace]). */
    var weatherCity: GeoPlace?
        get() = sp.getString("weather_city", null)?.let { runCatching { placeFromJson(org.json.JSONObject(it)) }.getOrNull() }
        set(value) = sp.edit().putString("weather_city", value?.let { placeToJson(it).toString() }).apply()

    /** Cities saved on the weather screen (besides home), in the order saved. */
    var weatherCities: List<GeoPlace>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("weather_cities", "[]"))
            (0 until a.length()).map { placeFromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        set(value) = sp.edit().putString("weather_cities",
            org.json.JSONArray().apply { value.forEach { put(placeToJson(it)) } }.toString()).apply()

    /** The last good reading for each place ([key]: "home", or the city's coordinates), for switching back offline. */
    fun cachedWeather(key: String): WeatherData? =
        sp.getString("weather_cache_$key", null)?.let { runCatching { WeatherData.fromJson(it) }.getOrNull() }

    fun cacheWeather(key: String, data: WeatherData?) =
        sp.edit().putString("weather_cache_$key", data?.toJson()).apply()

    private fun placeToJson(p: GeoPlace) = org.json.JSONObject().put("n", p.name).putOpt("a", p.admin).putOpt("c", p.countryCode)
        .put("lat", p.latitude).put("lon", p.longitude)

    private fun placeFromJson(o: org.json.JSONObject) = GeoPlace(o.getString("n"), o.optString("a").takeIf { it.isNotBlank() },
        o.optString("c").takeIf { it.isNotBlank() }, o.getDouble("lat"), o.getDouble("lon"))

    // ---- Favorites: an ordered list of up to MAX_FAVORITES app keys ----

    /** Manual = the six you pick; Automatic = picked from your app usage (see AutoFavorites). */
    var favoritesMode: FavoritesMode
        get() = FavoritesMode.entries.firstOrNull { it.name == sp.getString(KEY_FAVORITES_MODE, null) } ?: FavoritesMode.MANUAL
        set(value) {
            sp.edit().putString(KEY_FAVORITES_MODE, value.name).apply()
            favoriteListeners.toList().forEach { it() }
        }

    /** The six you picked. Kept untouched while Automatic is on, so switching back restores them. */
    val manualFavorites: List<String>
        get() = sp.getString(KEY_FAVORITES, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    /** Most-launched apps first, as last ranked; empty until ranked (or without usage access). */
    val autoFavorites: List<String>
        get() = sp.getString(KEY_AUTO_FAVORITES, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    /** When [autoFavorites] was last ranked; 0 = never, or usage access was lost. */
    val autoFavoritesAt: Long get() = sp.getLong(KEY_AUTO_FAVORITES_AT, 0)

    /**
     * The ranking, and the default Phone and Messaging apps it was made with ([defaultPackages],
     * to notice a change; [defaultKeys], the same as app keys, kept within the six).
     */
    fun saveAutoFavorites(keys: List<String>, at: Long, defaultPackages: List<String> = emptyList(), defaultKeys: List<String> = emptyList()) {
        sp.edit().putString(KEY_AUTO_FAVORITES, keys.joinToString("\n")).putLong(KEY_AUTO_FAVORITES_AT, at)
            .putString(KEY_AUTO_DEFAULTS, defaultPackages.joinToString("\n"))
            .putString(KEY_AUTO_DEFAULT_KEYS, defaultKeys.joinToString("\n"))
            .apply()
        favoriteListeners.toList().forEach { it() }
    }

    /** The default Phone and Messaging packages the ranking was last made with. */
    val autoDefaultPackages: List<String>
        get() = sp.getString(KEY_AUTO_DEFAULTS, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    private val autoDefaultKeys: List<String>
        get() = sp.getString(KEY_AUTO_DEFAULT_KEYS, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    /**
     * Apps added from a long-press menu while Automatic shows: they go first in the row, ahead of
     * the ranking, and come off with Remove. The manual six stay untouched underneath.
     */
    val autoAdded: List<String>
        get() = sp.getString(KEY_AUTO_ADDED, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    /** Automatic is on and has a ranking to show (needs usage access); otherwise the manual six show. */
    val autoFavoritesActive: Boolean get() = favoritesMode == FavoritesMode.AUTOMATIC && autoFavoritesAt > 0

    /**
     * What the popup, rail and Settings show, best first. Automatic: the ranking, then your manual
     * picks to fill any gap. May hold more than six (and apps since uninstalled): callers keep the
     * first six that are still installed.
     */
    val favorites: List<String>
        get() = if (!autoFavoritesActive) manualFavorites else io.github.iamth3doctor.searchlight.apps.AutoFavorites.keepDefaultsInSix(
            (autoAdded + autoFavorites + manualFavorites).distinct(), autoAdded, autoFavorites, autoDefaultKeys,
        )

    /** Added by you (the long-press menu then offers Remove): to the manual picks, or in Automatic, [autoAdded]. */
    fun isFavorite(key: String) = key in (if (autoFavoritesActive) autoAdded else manualFavorites)

    // ---- Predicted 6th slot (Manual mode): five picks plus a predicted app ----

    /** "Glass transparency": 0 (Clear) to 100 (Solid); [GlassTint.LEVEL_DEFAULT] is the stock look. */
    var glassLevel: Int
        get() = sp.getInt(KEY_GLASS_LEVEL, GlassTint.LEVEL_DEFAULT).coerceIn(0, GlassTint.LEVEL_MAX)
        set(value) = sp.edit().putInt(KEY_GLASS_LEVEL, value.coerceIn(0, GlassTint.LEVEL_MAX)).apply()

    /** The setting. Only does anything in Manual mode (see [predictedSlotActive]). */
    var predictedSlot: Boolean
        get() = sp.getBoolean(KEY_PREDICTED_SLOT, false)
        set(value) {
            sp.edit().putBoolean(KEY_PREDICTED_SLOT, value).apply()
            favoriteListeners.toList().forEach { it() }
        }

    val predictedSlotActive: Boolean get() = predictedSlot && favoritesMode == FavoritesMode.MANUAL


    /** Best predictions first, as last worked out; empty without usage access or history. */
    val predictions: List<String>
        get() = sp.getString(KEY_PREDICTIONS, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    val predictionsAt: Long get() = sp.getLong(KEY_PREDICTIONS_AT, 0)

    fun savePredictions(keys: List<String>, at: Long) {
        if (keys == predictions && at != 0L && predictionsAt != 0L) {
            sp.edit().putLong(KEY_PREDICTIONS_AT, at).apply() // same answer: nothing to redraw
            return
        }
        sp.edit().putString(KEY_PREDICTIONS, keys.joinToString("\n")).putLong(KEY_PREDICTIONS_AT, at).apply()
        favoriteListeners.toList().forEach { it() }
    }


    /**
     * Adds [key] to the first free slot of the row: the manual picks (five of them while the
     * predicted 6th slot is on, which stays the prediction), or in Automatic the apps you added.
     */
    fun addFavorite(key: String): FavoriteSlots.AddResult {
        if (autoFavoritesActive) {
            val (list, result) = FavoriteSlots.add(autoAdded, key, FavoriteSlots.COUNT)
            if (result == FavoriteSlots.AddResult.ADDED) saveAutoAdded(list)
            return result
        }
        val (list, result) = FavoriteSlots.add(manualFavorites, key, FavoriteSlots.capacity(predictedSlotActive))
        if (result == FavoriteSlots.AddResult.ADDED) saveFavorites(list)
        return result
    }

    /** Takes [key] off the row: from what you added in Automatic, else from the manual picks. */
    fun removeFavorite(key: String) {
        if (autoFavoritesActive && key in autoAdded) saveAutoAdded(autoAdded - key) else saveFavorites(manualFavorites - key)
    }

    private fun saveAutoAdded(list: List<String>) {
        sp.edit().putString(KEY_AUTO_ADDED, list.joinToString("\n")).apply()
        favoriteListeners.toList().forEach { it() }
    }

    fun moveFavorite(key: String, delta: Int) {
        val list = manualFavorites.toMutableList()
        val from = list.indexOf(key)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        saveFavorites(list)
    }

    private fun saveFavorites(list: List<String>) {
        sp.edit().putString(KEY_FAVORITES, list.joinToString("\n")).apply()
        favoriteListeners.toList().forEach { it() }
    }

    fun addFavoritesListener(l: () -> Unit) { favoriteListeners += l }
    fun removeFavoritesListener(l: () -> Unit) { favoriteListeners -= l }

    /** The icon pack's package; null = the system's icons. */
    var iconPack: String?
        get() = sp.getString(KEY_ICON_PACK, null)
        set(value) = sp.edit().putString(KEY_ICON_PACK, value).apply()

    /** Searchlight's own icon theme (assets/icontheme): on unless turned off. */
    var iconTheme: Boolean
        get() = sp.getBoolean(KEY_ICON_THEME, true)
        set(value) = sp.edit().putBoolean(KEY_ICON_THEME, value).apply()

    // ---- Settings screens: their look (Material 3) ----

    /** Light or dark for the settings screens: 0 = follow the system, 1 = light, 2 = dark. */
    var settingsTheme: Int
        get() = sp.getInt(KEY_SETTINGS_THEME, 0).coerceIn(0, 2)
        set(value) = sp.edit().putInt(KEY_SETTINGS_THEME, value.coerceIn(0, 2)).apply()

    /** Settings' colors from the wallpaper (Material You, Android 12+); off: from [settingsSeed]. */
    var settingsDynamicColor: Boolean
        get() = sp.getBoolean(KEY_SETTINGS_DYNAMIC, true)
        set(value) = sp.edit().putBoolean(KEY_SETTINGS_DYNAMIC, value).apply()

    /** Which seed color settings use when dynamic color is off (index into SettingsScheme.SEEDS). */
    var settingsSeed: Int
        get() = sp.getInt(KEY_SETTINGS_SEED, 0)
        set(value) = sp.edit().putInt(KEY_SETTINGS_SEED, value).apply()

    // ---- Settings screens: which sections are open ----

    fun sectionExpanded(screen: String, key: String, default: Boolean): Boolean =
        sp.getBoolean("$KEY_SECTION$screen.$key", default)

    fun setSectionExpanded(screen: String, key: String, open: Boolean) =
        sp.edit().putBoolean("$KEY_SECTION$screen.$key", open).apply()

    // ---- Home gestures: one action per swipe, the same folded and unfolded ----

    fun gestureAction(g: HomeGesture): GestureAction =
        GestureAction.entries.firstOrNull { it.name == sp.getString(KEY_GESTURE + g.name, null) } ?: g.default

    /** Launch App: the package to open (null when another action is chosen). */
    fun gestureApp(g: HomeGesture): String? = sp.getString(KEY_GESTURE_APP + g.name, null)

    fun setGesture(g: HomeGesture, action: GestureAction, appPackage: String? = null) {
        sp.edit().putString(KEY_GESTURE + g.name, action.name)
            .putString(KEY_GESTURE_APP + g.name, appPackage.takeIf { action == GestureAction.LAUNCH_APP })
            .apply()
    }

    // ---- Launch counts: feed the ranking so your usual app wins ties ----

    fun launchCount(key: String): Int = usage[key] ?: 0

    fun recordLaunch(key: String) {
        val n = launchCount(key) + 1
        usage[key] = n
        usageSp.edit().putInt(key, n).apply()
    }

    // ---- Learned spellings: a misspelled search goes straight to the app you picked for it ----

    /** The app (its key) you picked for this normalized query, if you taught one. */
    fun learnedSpelling(query: String): String? = spellings[query]

    fun learnSpelling(query: String, appKey: String) {
        if (spellings[query] == appKey) return
        val edit = spellingSp.edit()
        if (query !in spellings && spellings.size >= MAX_SPELLINGS) {
            spellings.keys.first().let { spellings.remove(it); edit.remove(it) }
        }
        spellings[query] = appKey
        edit.putString(query, appKey).apply()
    }

    fun forgetSpellings() {
        spellings.clear()
        spellingSp.edit().clear().apply()
    }

    companion object {
        const val MAX_FAVORITES = 6
        private const val MAX_SPELLINGS = 300
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_GESTURE = "gesture_"
        private const val KEY_SECTION = "section_open."
        private const val KEY_ICON_PACK = "icon_pack"
        private const val KEY_ICON_THEME = "icon_theme"
        private const val KEY_SETTINGS_THEME = "settings_theme"
        private const val KEY_SETTINGS_DYNAMIC = "settings_dynamic_color"
        private const val KEY_SETTINGS_SEED = "settings_seed"
        const val KEY_BADGE_ASKED = "badge_access_asked"
        const val KEY_LOCK_ASKED = "lock_access_asked"
        private const val KEY_FOCUS = "focus_mode"
        private const val KEY_FOCUS_ALLOWLIST = "focus_allowlist"
        private const val KEY_FOCUS_RESTRICTION = "focus_restriction"
        private const val KEY_DND_BEFORE_FOCUS = "focus_dnd_before"
        const val KEY_FOCUS_DND_ASKED = "focus_dnd_asked"
        const val KEY_FOCUS_DND_NOTICE = "focus_dnd_notice"
        private const val KEY_GLASS_BEFORE_FOCUS = "glass_level_before_focus"
        private const val KEY_GLASS_CHANGED_IN_FOCUS = "glass_level_changed_in_focus"
        /** The glass setting's key: the slider writes it, every screen reads it on start. */
        const val KEY_GLASS_LEVEL = "glass_level"
        private const val KEY_GESTURE_APP = "gesture_app_"
        private const val KEY_FAVORITES_MODE = "favorites_mode"
        private const val KEY_PREDICTED_SLOT = "predicted_slot"
        private const val KEY_PREDICTION_PINNED = "prediction_pinned"
        private const val KEY_PREDICTIONS = "predictions"
        private const val KEY_PREDICTIONS_AT = "predictions_at"
        private const val KEY_AUTO_FAVORITES = "auto_favorites"
        private const val KEY_AUTO_ADDED = "auto_favorites_added"
        private const val KEY_AUTO_FAVORITES_AT = "auto_favorites_at"
        private const val KEY_AUTO_DEFAULTS = "auto_favorites_defaults"
        private const val KEY_AUTO_DEFAULT_KEYS = "auto_favorites_default_keys"
        private const val KEY_AUTO_KEYBOARD = "auto_keyboard_v2"
        private const val KEY_GREETING = "greeting"
        private const val KEY_WEB_ENGINE = "web_engine"
        private const val KEY_CUSTOM_ENGINE_NAME = "custom_engine_name"
        private const val KEY_CUSTOM_ENGINE_URL = "custom_engine_url"
        private const val KEY_ACCESS_HINT_DISMISSED = "access_hint_dismissed"
        private const val KEY_ASKED = "permissions_asked"
        private const val KEY_CARDS = "cards"
        private const val KEY_DISABLED_CARDS = "cards_disabled"
        private const val KEY_IDLE_CARD = "idle_card"
        private const val KEY_MUSIC_FRONT = "music_auto_front"
        private const val KEY_ISLAND_ON = "island_on"
        private const val KEY_ISLAND_IDLE = "island_idle"
        private const val KEY_ISLAND_BUSY = "island_while_busy"
        private const val KEY_ISLAND_DYNAMIC = "island_dynamic_color"
        private const val KEY_ISLAND_NOTES = "island_notifications"
        private const val KEY_ISLAND_MUTED = "island_muted_apps"
        private const val KEY_ISLAND_COLORS = "island_app_colors"
        private const val KEY_MUSIC_PACKAGE = "music_default_package"
        private const val KEY_QA_SLOTS = "quick_action_slots"
        private const val KEY_LEGACY_WIDGETS = "widgets"
        private const val KEY_WIDGET_GRID = "widget_grid"
        private const val KEY_WIDGET_GRID_UNFOLDED = "widget_grid_unfolded"
        private const val KEY_BUILTIN_TYPES = "builtin_widget_types"
        private const val KEY_WEATHER_SOUND = "weather_sound"
        private const val KEY_WEATHER_HERO = "weather_hero"
        private const val KEY_WEATHER_DIAL = "weather_dial"
        private const val KEY_WEATHER_SKIN = "weather_skin"
        private const val KEY_CALENDAR_PERMISSION_ASKED = "calendar_permission_asked"
        private const val KEY_CALENDAR_TARGET = "calendar_target"
        private const val KEY_NEXT_UP_DISMISSED = "next_up_dismissed"
        private const val KEY_TEMP_UNIT = "temp_unit"
        private const val KEY_PLACE_NAME = "place_name"
        private const val KEY_PLACE_ADMIN = "place_admin"
        private const val KEY_PLACE_COUNTRY = "place_country"
        private const val KEY_PLACE_LAT = "place_lat"
        private const val KEY_PLACE_LON = "place_lon"
        private const val KEY_WEATHER = "last_weather"
    }
}

enum class FavoritesMode { MANUAL, AUTOMATIC }

/**
 * Web search engines, in the Settings list's order (stored by name: new ones only go at the
 * end). The first four are the originals. [CUSTOM] is the person's own: its name and URL are in
 * Prefs ([Prefs.customEngineName], [Prefs.customEngineUrl]), see [Prefs.webTarget].
 */
enum class WebEngine(val label: String, val template: String) {
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BRAVE("Brave", "https://search.brave.com/search?q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s"),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query=%s"),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=%s"),
    QWANT("Qwant", "https://www.qwant.com/?q=%s"),
    YAHOO("Yahoo", "https://search.yahoo.com/search?p=%s"),
    MOJEEK("Mojeek", "https://www.mojeek.com/search?q=%s"),
    CUSTOM("Custom", "");

    fun url(query: String): String = WebSearchUrl.build(template, query)
}
