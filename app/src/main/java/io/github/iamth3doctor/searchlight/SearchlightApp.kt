package io.github.iamth3doctor.searchlight

import android.app.Application
import android.content.Context
import io.github.iamth3doctor.searchlight.apps.AppRepository
import io.github.iamth3doctor.searchlight.apps.AppShortcuts
import io.github.iamth3doctor.searchlight.apps.AutoFavorites
import io.github.iamth3doctor.searchlight.contacts.ContactRepository
import io.github.iamth3doctor.searchlight.data.Prefs
import io.github.iamth3doctor.searchlight.files.FileSearch
import io.github.iamth3doctor.searchlight.iconpack.IconPacks
import io.github.iamth3doctor.searchlight.media.MediaRepository
import io.github.iamth3doctor.searchlight.media.Thumbnails
import io.github.iamth3doctor.searchlight.messages.MessageRepository
import io.github.iamth3doctor.searchlight.search.BackgroundSearch
import io.github.iamth3doctor.searchlight.search.CurrencyRates
import io.github.iamth3doctor.searchlight.calendar.CalendarSearch
import io.github.iamth3doctor.searchlight.weather.WeatherRepository

class SearchlightApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var apps: AppRepository
        private set
    lateinit var autoFavorites: AutoFavorites
        private set
    lateinit var shortcuts: AppShortcuts
        private set
    lateinit var iconPacks: IconPacks
    lateinit var iconThemes: io.github.iamth3doctor.searchlight.iconpack.IconThemes
        private set
    lateinit var contacts: ContactRepository
        private set
    lateinit var files: FileSearch
        private set
    lateinit var messages: MessageRepository
        private set
    lateinit var media: MediaRepository
        private set
    lateinit var thumbnails: Thumbnails
        private set
    lateinit var background: BackgroundSearch
        private set
    lateinit var weather: WeatherRepository
        private set
    lateinit var currency: CurrencyRates
        private set
    lateinit var focusDnd: io.github.iamth3doctor.searchlight.focus.FocusDnd
        private set
    lateinit var calendar: CalendarSearch
        private set
    /** The battery's own record (the Battery page's graph and figures), kept from install. */
    lateinit var battery: io.github.iamth3doctor.searchlight.battery.BatteryHistory
        private set
    /** Wallpapers: what Searchlight set, and the day/night pair that follows the theme. */
    lateinit var wallpapers: io.github.iamth3doctor.searchlight.wallpaper.WallpaperStore
        private set
    /** The Calendar widget's events (the home grid's built-in widget). */
    lateinit var calendarEvents: io.github.iamth3doctor.searchlight.calendar.CalendarEvents
        private set

    override fun onCreate() {
        super.onCreate()
        io.github.iamth3doctor.searchlight.diag.UiLog.init(this) // stalls and island failures, kept for the Widget Center
        prefs = Prefs(this)
        io.github.iamth3doctor.searchlight.island.IslandFeed.setEnabled(prefs.islandOn) // before the listener's first read
        io.github.iamth3doctor.searchlight.ui.FrostedDrawable.setGlassLevel(prefs.glassLevel)
        apps = AppRepository(this, prefs)
        autoFavorites = AutoFavorites(this, prefs, apps)
        contacts = ContactRepository(this)
        files = FileSearch(this)
        messages = MessageRepository(this, contacts)
        media = MediaRepository(this)
        thumbnails = Thumbnails(this)
        calendar = CalendarSearch(this)
        calendarEvents = io.github.iamth3doctor.searchlight.calendar.CalendarEvents(this)
        currency = CurrencyRates(this)
        background = BackgroundSearch(files, media, messages, calendar)
        weather = WeatherRepository(this, prefs)
        io.github.iamth3doctor.searchlight.weatherapp.Skins.init(prefs.weatherSkin)
        // Focus: the allowlist starts as the default Phone and Messaging apps (once), and DND
        // follows Focus whichever way it's turned on or off.
        prefs.ensureFocusAllowlist(autoFavorites.defaultPackages())
        focusDnd = io.github.iamth3doctor.searchlight.focus.FocusDnd(this, prefs)
        prefs.addFocusListener { focusDnd.sync() }
        iconPacks = IconPacks(this, prefs, apps)
        iconPacks.start()
        iconThemes = io.github.iamth3doctor.searchlight.iconpack.IconThemes(this, prefs, apps)
        iconThemes.start()
        apps.start()
        shortcuts = AppShortcuts(this, apps, prefs)
        shortcuts.start()
        startSources()
        weather.start()
        battery = io.github.iamth3doctor.searchlight.battery.BatteryHistory(this)
        battery.start()
        wallpapers = io.github.iamth3doctor.searchlight.wallpaper.WallpaperStore(this)
        wallpapers.syncTheme(io.github.iamth3doctor.searchlight.wallpaper.WallpaperStore.isNight(resources.configuration))
        // The theme turning from day to night (or back), and a fold: the day/night wallpaper follows
        // the one, and the crop learns the other screen's shape.
        registerComponentCallbacks(object : android.content.ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
                wallpapers.noteScreen()
                wallpapers.syncTheme(io.github.iamth3doctor.searchlight.wallpaper.WallpaperStore.isNight(newConfig))
            }
            @Deprecated("Required by the interface") override fun onLowMemory() = Unit
        })
    }

    /**
     * Starts every optional search source that now has permission. Cheap and idempotent:
     * called at startup and whenever we come back from a permissions screen.
     */
    fun startSources() {
        contacts.start()
        files.start()
        messages.start()
        media.start()
    }
}

val Context.searchlight: SearchlightApp get() = applicationContext as SearchlightApp
