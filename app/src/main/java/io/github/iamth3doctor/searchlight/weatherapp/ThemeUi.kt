package io.github.iamth3doctor.searchlight.weatherapp

import android.view.View
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.weather.GestaltArt
import io.github.iamth3doctor.searchlight.weather.HeroReadings
import io.github.iamth3doctor.searchlight.weather.NwsAlerts
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.weather.WeatherCodes
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherRepository
import io.github.iamth3doctor.searchlight.weather.WeatherText

/**
 * A themed style's whole app ([HeroStyle] with a [FlatSkin]): its front page and the screens over
 * it, drawn from the same reading as the living scene. The weather screen routes to these when the
 * style is chosen; each style is one implementation.
 */
interface ThemeUi {
    val style: HeroStyle
    /** The front page, over the living scene's (which hides). */
    val hero: View
    /** The screens over the front page (added hidden; pushed when opened). */
    val pages: List<View>
    val forecast: View
    val conditions: View
    /** Where an alert opens (the alerts in full, or the style's alerts list). */
    val alerts: View
    val places: View

    fun renderHero(state: WeatherRepository.State, c: SceneConditions, now: Long, place: String)
    fun renderForecast(state: WeatherRepository.State, c: SceneConditions, now: Long)
    fun renderConditions(state: WeatherRepository.State, c: SceneConditions, now: Long)
    /** Fills [alerts]; false when none is in effect and the style has nothing to show without one. */
    fun renderAlerts(data: WeatherData, now: Long): Boolean
    fun renderPlaces()
    /** The forecast opens with day [i] open (null: none). */
    fun selectDay(i: Int?)
    /** Whether a swipe up on the front page may open the forecast (not while its own list scrolls). */
    fun canSwipeUp(): Boolean = true
    /** Redraws [top] for a new reading, if it's one of this style's; false if it isn't. */
    fun renderTop(top: View, state: WeatherRepository.State, c: SceneConditions, now: Long): Boolean
    /** Whether an alerts screen with nothing in effect should close (a list of none can stay). */
    fun closesWithoutAlerts(top: View): Boolean = top === alerts
    /** A refresh is running (any button started it): the front page's refresh button spins. */
    fun showRefreshing(on: Boolean) {}
    /** A refresh started on the front page failed: its short note, in the style's own look. */
    fun showRefreshFailed() {}
}

/** Gestalt (yellow): the dot cloud and dials front page, its forecast, conditions, alerts, locations. */
class GestaltUi(private val a: WeatherActivity, skin: FlatSkin, repo: WeatherRepository) : ThemeUi {
    override val style = HeroStyle.GESTALT
    private val heroView = GestaltHeroView(a, skin)
    val screens = GestaltScreens(a, skin, repo) { a.back() }
    override val hero: View get() = heroView
    override val pages: List<View> get() = listOf(screens.forecastScreen, screens.conditionsScreen, screens.alertScreen, screens.placesScreen)
    override val forecast: View get() = screens.forecastScreen
    override val conditions: View get() = screens.conditionsScreen
    override val alerts: View get() = screens.alertScreen
    override val places: View get() = screens.placesScreen

    init {
        heroView.onTab = { tab(it) }
        heroView.onSearch = { a.openPlaces() }
        heroView.onDetails = { a.openDetails() }
        heroView.onAlert = { a.showAlerts() }
        screens.onTab = { tab(it) }
        screens.onSearch = { a.openPlaces() }
        screens.onRefresh = { a.refreshNow() }
        heroView.onRefresh = { a.refreshNow(fromHero = true) }
        screens.places.frontPage = { a.searchlight.prefs.weatherHero }
        screens.places.onFrontPage = { key -> a.searchlight.prefs.weatherHero = key; a.applyFrontPage(); a.render() }
        screens.places.onPicked = { a.screens.pop(); a.render() }
    }

    /** A tab: Today (the front page), Forecast, or Dials (the next dial, on the front page). */
    private fun tab(t: GestaltHeroView.Tab) {
        when (t) {
            GestaltHeroView.Tab.TODAY -> { a.screens.clear(); heroView.tab = GestaltHeroView.Tab.TODAY }
            GestaltHeroView.Tab.FORECAST -> a.openWeek()
            GestaltHeroView.Tab.DIALS -> {
                a.screens.clear()
                // Each tap: the next dial.
                a.dial = a.dial.next()
                heroView.tab = GestaltHeroView.Tab.DIALS
                a.render()
            }
        }
    }

    override fun showRefreshing(on: Boolean) { heroView.refresh.running = on }
    override fun showRefreshFailed() = heroView.showRefreshFailed()

    override fun renderForecast(state: WeatherRepository.State, c: SceneConditions, now: Long) = screens.renderForecast(state, c, now)
    override fun renderConditions(state: WeatherRepository.State, c: SceneConditions, now: Long) = screens.renderConditions(state, c, now)
    override fun renderAlerts(data: WeatherData, now: Long): Boolean = screens.renderAlerts(data, now)
    override fun renderPlaces() = screens.places.render()
    override fun selectDay(i: Int?) = screens.selectDay(i)

    override fun renderTop(top: View, state: WeatherRepository.State, c: SceneConditions, now: Long): Boolean = when (top) {
        screens.forecastScreen -> { screens.renderForecast(state, c, now); true }
        screens.conditionsScreen -> { screens.renderConditions(state, c, now); true }
        else -> false
    }

    override fun renderHero(state: WeatherRepository.State, c: SceneConditions, now: Long, place: String) {
        heroView.refresh.running = a.manualRefreshing
        val data = state.data
        val gestalt = heroView
        val detail = data?.detail
        val off = detail?.utcOffsetSec ?: 0
        val zone = java.time.ZoneOffset.ofTotalSeconds(off)
        val tf = WeatherFormat.time(a)
        val hf = WeatherFormat.hour(a)
        fun at(ms: Long) = tf.format(java.time.Instant.ofEpochMilli(ms).atOffset(zone))
        val dayMs = 86_400_000L
        val today = Math.floorDiv(c.timeMs + off * 1000L, dayMs)
        val days = detail?.daily.orEmpty()
        val todayI = days.indexOfFirst { Math.floorDiv(it.date + off * 1000L, dayMs) == today }
        val day = days.getOrNull(todayI)
        val hi = day?.highC ?: data?.highC
        val lo = day?.lowC ?: data?.lowC
        val d = a.dial
        var angle: Double? = null
        var fill: Double? = null
        val caption: String
        when (d) {
            GestaltArt.Dial.WIND -> {
                val mph = Math.round(c.windMph)
                if (data != null && mph >= 1) {
                    angle = GestaltArt.windAngle(c.windFromDeg)
                    caption = a.getString(R.string.weather_gestalt_dial_wind, "$mph mph ${WeatherText.compass(c.windFromDeg)}")
                } else caption = a.getString(R.string.weather_gestalt_dial_wind, if (data != null) "calm" else "—")
            }
            GestaltArt.Dial.SUN -> {
                val rise = day?.sunrise
                val set = day?.sunset
                if (rise != null && set != null) {
                    val next = days.getOrNull(todayI + 1)?.sunrise
                    angle = GestaltArt.sunAngle(c.timeMs, rise, set, next)
                    caption = when {
                        c.timeMs < rise -> a.getString(R.string.weather_gestalt_dial_sun_rise, at(rise))
                        c.timeMs <= set -> a.getString(R.string.weather_gestalt_dial_sun_set, at(set))
                        next != null -> a.getString(R.string.weather_gestalt_dial_sun_rise, at(next))
                        else -> a.getString(R.string.weather_gestalt_dial_sun_set, at(set))
                    }
                } else caption = a.getString(R.string.weather_gestalt_dial_none, a.getString(R.string.weather_gestalt_dial_sun))
            }
            GestaltArt.Dial.HUMIDITY -> {
                val pct = detail?.humidity
                if (pct != null) {
                    angle = GestaltArt.humidityAngle(pct)
                    fill = angle
                    caption = a.getString(R.string.weather_gestalt_dial_humidity, pct)
                } else caption = a.getString(R.string.weather_gestalt_dial_none, a.getString(R.string.weather_gestalt_dial_humidity_name))
            }
        }
        val bars = if (data != null) GestaltArt.strip(detail?.hourly.orEmpty(), c.timeMs, c.tempC, off) else emptyList()
        val labels = GestaltHeroView.labelsFor(bars, a.getString(R.string.weather_gestalt_now)) {
            hf.format(java.time.Instant.ofEpochMilli(it).atOffset(zone))
        }
        val alerts = NwsAlerts.active(data?.alerts, now)
        // Under the temperature: feels like and the pressure; when rain is coming.
        val feels = if (data == null) null else if (c.live) detail?.feelsLikeC?.let { "${WeatherText.f(it)}°" } ?: "${HeroReadings.approxFeelsF(c)}°"
            else "${HeroReadings.approxFeelsF(c)}°"
        val pressure = detail?.pressureHpa?.let { WeatherText.pressure(it) }
        val details = feels?.let { fl -> if (pressure != null) a.getString(R.string.weather_gestalt_details, fl, pressure) else a.getString(R.string.weather_widget_feels, fl) }
        gestalt.show(GestaltHeroView.Model(
            details = details,
            rain = data?.let { screens.rainNote(it, now, dryToo = false) },
            city = place,
            condition = if (data != null) WeatherCodes.describe(c.code) else a.getString(R.string.weather_loading),
            temp = if (data != null) "${WeatherText.f(c.tempC)}°" else "--°",
            high = if (data != null) hi?.let { "${WeatherText.f(it)}°" } else null,
            low = if (data != null) lo?.let { "${WeatherText.f(it)}°" } else null,
            cover = if (data != null) c.cloudCover else 0.0,
            dial = d,
            dialAngle = angle,
            dialFill = fill,
            dialCaption = caption,
            bars = bars,
            labels = labels,
            alert = alerts.firstOrNull()?.let { NwsAlerts.pill(it) + if (alerts.size > 1) "  +${alerts.size - 1}" else "" },
        ))
    }
}
