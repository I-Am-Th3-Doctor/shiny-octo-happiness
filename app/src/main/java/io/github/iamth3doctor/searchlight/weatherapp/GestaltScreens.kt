package io.github.iamth3doctor.searchlight.weatherapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.ui.padForSystemBars
import io.github.iamth3doctor.searchlight.weather.DayPoint
import io.github.iamth3doctor.searchlight.weather.GestaltArt
import io.github.iamth3doctor.searchlight.weather.HeroReadings
import io.github.iamth3doctor.searchlight.weather.MetricArt
import io.github.iamth3doctor.searchlight.weather.Moon
import io.github.iamth3doctor.searchlight.weather.NwsAlerts
import io.github.iamth3doctor.searchlight.weather.Precip
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.WeatherCodes
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherRepository
import io.github.iamth3doctor.searchlight.weather.WeatherText
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.TextStyle
import kotlin.math.roundToInt

/**
 * The flat skins' screens past the front page, on the same data as the living scene's: Forecast (the
 * hourly curve with its rain, then the 7 days as a flat list, each day opening in place), Conditions
 * (now, precipitation, and every metric as a row with a small dial; tap one for how it works), the
 * alerts in full, and Locations. Only paper and ink ([FlatSkin]).
 */
class GestaltScreens(
    private val context: Context,
    val skin: FlatSkin,
    repo: WeatherRepository,
    /** Back one screen. */
    private val back: () -> Unit,
) {
    private val f = FlatType(context, skin)
    private fun dp(v: Float) = f.dp(v).toInt()

    /** The tabs on the forecast: Today and Dials go back to the front page; search to Locations. */
    var onTab: ((GestaltHeroView.Tab) -> Unit)? = null
        set(value) { field = value; forecastTabs.onTab = value }
    var onSearch: (() -> Unit)? = null
        set(value) { field = value; forecastTabs.onSearch = value }
    var onRefresh: (() -> Unit)? = null

    private val forecastBody = column()
    private val conditionsBody = column()
    private val alertBody = column()
    private val forecastTabs = FlatTabBar(context, skin).apply { active = GestaltHeroView.Tab.FORECAST }
    private val forecastDots = PageDots(context, skin).apply { active = GestaltHeroView.Tab.FORECAST.ordinal }

    val forecastTitle = f.text(30f, FlatType.BLACK).apply { text = context.getString(R.string.weather_gestalt_forecast) }
    val conditionsTitle = f.text(30f, FlatType.BLACK).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
    val updated = f.text(13f, FlatType.MEDIUM).apply { tag = "weather_gestalt_updated" }

    val forecastScreen: SwipeFrame = screen(forecastTitle, forecastDots, forecastBody, "weather_gestalt_screen_forecast", forecastTabs)
    val conditionsScreen: SwipeFrame = screen(conditionsTitle, refreshButton(), conditionsBody, "weather_gestalt_screen_conditions")
    val alertScreen: SwipeFrame = screen(f.text(30f, FlatType.BLACK).apply { text = context.getString(R.string.weather_alert_title) },
        null, alertBody, "weather_gestalt_screen_alert")
    val places = PlacesView(context, true, repo, skin)
    val placesScreen: SwipeFrame = screen(f.text(30f, FlatType.BLACK).apply { text = context.getString(R.string.weather_places_title) },
        null, places.root, "weather_gestalt_screen_places")

    /** The day opened in the forecast's list, or null. */
    var openDay: Int? = null
        private set

    /** The conditions row opened to its explainer, or null. */
    var expanded: String? = null
        private set

    /** The conditions rows by key (tests). */
    val metricRows = LinkedHashMap<String, View>()

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun lp(top: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun screen(title: View, action: View?, content: View, tag: String, bottom: View? = null): SwipeFrame {
        val frame = SwipeFrame(context).apply {
            this.tag = tag
            isClickable = true
            setBackgroundColor(skin.paper)
        }
        val col = column()
        val m = dp(24f)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(m - dp(10f), dp(8f), m, dp(8f))
        }
        val b = dp(44f)
        header.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_arrow_down)
            setColorFilter(skin.ink)
            val p = dp(10f)
            setPadding(p, p, p, p)
            contentDescription = context.getString(R.string.weather_back)
            this.tag = "weather_gestalt_back"
            setOnClickListener { back() }
        }, LinearLayout.LayoutParams(b, b))
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f) })
        if (action != null) header.addView(action, if (action is PageDots) LinearLayout.LayoutParams(dp(52f), dp(16f))
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(header)
        val scroll = TopScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(m, 0, m, m)
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (bottom != null) col.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { leftMargin = m; rightMargin = m; bottomMargin = dp(12f); topMargin = dp(8f) })
        frame.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        col.padForSystemBars()
        frame.onSwipeDown = { back() }
        frame.canSwipeDown = { !scroll.canScrollVertically(-1) }
        return frame
    }

    private fun refreshButton() = f.text(14f, FlatType.BOLD).apply {
        text = context.getString(R.string.weather_gestalt_refresh)
        val p = dp(12f)
        setPadding(p + p / 2, p / 2 + 2, p + p / 2, p / 2 + 2)
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 999f; setStroke(dp(2f), skin.ink) }
        contentDescription = context.getString(R.string.weather_refresh)
        tag = "weather_gestalt_refresh"
        setOnClickListener { onRefresh?.invoke() }
    }

    private fun deg(c: Double) = "${WeatherText.f(c)}°"
    private fun zone(data: WeatherData) = ZoneOffset.ofTotalSeconds(data.detail?.utcOffsetSec ?: 0)
    private fun hour(data: WeatherData, t: Long) = WeatherFormat.hour(context).format(Instant.ofEpochMilli(t).atOffset(zone(data)))
    private fun time(data: WeatherData, t: Long?) = t?.let { WeatherFormat.time(context).format(Instant.ofEpochMilli(it).atOffset(zone(data))) }
    private val none get() = context.getString(R.string.weather_detail_none)

    private fun empty(body: LinearLayout, state: WeatherRepository.State) {
        body.addView(f.text(17f, FlatType.MEDIUM).apply {
            text = context.getString(when (state.problem) {
                WeatherRepository.Problem.NEEDS_LOCATION -> R.string.weather_needs_location
                WeatherRepository.Problem.LOCATION_UNAVAILABLE -> R.string.weather_no_fix
                WeatherRepository.Problem.NETWORK -> R.string.weather_failed
                null -> R.string.weather_loading
            })
        }, lp(dp(8f)))
    }

    /** When rain or snow is next expected: the same words as the living scene's precip card. */
    fun rainNote(data: WeatherData, now: Long, dryToo: Boolean): String? {
        val next = Precip.nextWet(data, now)
        return when {
            next == null -> if (dryToo) context.getString(R.string.weather_precip_dry) else null
            next.time <= now -> context.getString(if (SceneModel.isSnow(next.code)) R.string.weather_precip_snow_now else R.string.weather_precip_rain_now)
            else -> context.getString(if (SceneModel.isSnow(next.code)) R.string.weather_precip_snow_around else R.string.weather_precip_rain_around,
                hour(data, next.time))
        }
    }

    private fun section(body: LinearLayout, name: String, top: Int = dp(28f)) {
        body.addView(f.rule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3f)).apply { topMargin = top })
        body.addView(f.label(name), lp(dp(8f)))
    }

    // ------------------------------------------------------------------ forecast

    /** The forecast: the next 24 hours' curve (rain in dots), when rain is coming, then the 7 days. */
    fun renderForecast(state: WeatherRepository.State, c: SceneConditions, now: Long) {
        forecastBody.removeAllViews()
        val data = state.data
        val d = data?.detail
        if (data == null || d == null) { empty(forecastBody, state); return }
        section(forecastBody, context.getString(R.string.weather_gestalt_next_hours), top = dp(4f))
        val bars = GestaltArt.strip(d.hourly, now, c.tempC, d.utcOffsetSec, n = 24)
        forecastBody.addView(StripView(context, skin).apply {
            tag = "weather_gestalt_forecast_strip"
            show(bars, GestaltHeroView.labelsFor(bars, context.getString(R.string.weather_gestalt_now), every = 4) { hour(data, it) })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140f)).apply { topMargin = dp(8f) })
        forecastBody.addView(f.text(15f, FlatType.BOLD).apply { text = rainNote(data, now, dryToo = true); tag = "weather_gestalt_rain_onset" }, lp(dp(6f)))

        section(forecastBody, context.getString(R.string.weather_detail_daily))
        val days = d.daily.take(7)
        val lo = days.minOfOrNull { it.lowC } ?: 0.0
        val hi = days.maxOfOrNull { it.highC } ?: 0.0
        val locale = context.resources.configuration.locales[0]
        if (openDay != null && openDay!! >= days.size) openDay = null
        days.forEachIndexed { i, day ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60f)
                tag = "weather_gestalt_day"
                isClickable = true
                setOnClickListener { openDay = if (openDay == i) null else i; renderForecast(state, c, now) }
            }
            val name = if (i == 0) context.getString(R.string.weather_detail_today)
                else Instant.ofEpochMilli(day.date).atOffset(zone(data)).dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
            val left = column()
            left.addView(f.text(19f, FlatType.HEAVY).apply { text = name })
            left.addView(f.text(13f, FlatType.MEDIUM).apply {
                text = WeatherCodes.describe(day.code) + (day.precipPct?.takeIf { it > 0 }?.let { " · $it%" } ?: "")
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(f.text(16f, FlatType.MEDIUM).apply { text = deg(day.lowC); gravity = Gravity.END },
                LinearLayout.LayoutParams(dp(40f), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(RangeView(context, skin).apply { set(day.lowC, day.highC, lo, hi) },
                LinearLayout.LayoutParams(dp(96f), dp(16f)).apply { marginStart = dp(8f); marginEnd = dp(8f) })
            row.addView(f.text(16f, FlatType.HEAVY).apply { text = deg(day.highC) },
                LinearLayout.LayoutParams(dp(40f), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.contentDescription = "$name, ${WeatherCodes.describe(day.code)}, high ${deg(day.highC)}, low ${deg(day.lowC)}" +
                (day.precipPct?.let { ", $it% chance of precipitation" } ?: "")
            forecastBody.addView(row, lp(if (i == 0) dp(4f) else 0))
            if (openDay == i) forecastBody.addView(dayDetail(data, day), lp(dp(4f)))
            if (i < days.size - 1) forecastBody.addView(f.rule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)))
        }
    }

    /** Opens the forecast's day [i] (null: none) at its next render, as the living scene's details open a day. */
    fun selectDay(i: Int?) { openDay = i }

    /** A day opened in place: what it'll be like, its hours, the numbers. */
    private fun dayDetail(data: WeatherData, day: DayPoint): View {
        val d = data.detail!!
        val box = column().apply { tag = "weather_gestalt_day_detail"; setPadding(0, dp(4f), 0, dp(14f)) }
        val hours = d.hourly.filter { it.time >= day.date && it.time < day.date + DAY_MS }
        val (dayCode, nightCode) = if (hours.isNotEmpty()) WeatherText.dayAndNight(hours, day.code, hours.first().time + 12 * HOUR, d.utcOffsetSec)
            else day.code to null
        box.addView(f.text(15f, FlatType.MEDIUM).apply {
            text = WeatherText.daySummary(day.highC, dayCode, nightCode)
            setLineSpacing(0f, 1.15f)
        })
        if (hours.isNotEmpty()) {
            val top = hours.maxByOrNull { it.tempC }
            val bars = hours.map { GestaltArt.Bar(it.time, it.tempC, now = false, high = it === top, precipMm = it.precipMm ?: 0.0) }
            box.addView(StripView(context, skin).apply {
                show(bars, bars.mapIndexed { k, b -> if (k % 4 == 0) hour(data, b.time) to deg(b.tempC) else null })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120f)).apply { topMargin = dp(10f) })
        }
        val facts = ArrayList<Pair<String, String>>()
        facts += context.getString(R.string.weather_gestalt_high_low) to "${deg(day.highC)} / ${deg(day.lowC)}"
        day.precipPct?.let { facts += context.getString(R.string.weather_day_rain_chance) to "$it%" }
        day.precipMm?.let { facts += context.getString(R.string.weather_day_precip) to String.format(java.util.Locale.US, "%.2f in", it / 25.4) }
        day.uvMax?.let { facts += context.getString(R.string.weather_day_uv) to "${it.roundToInt()} ${WeatherText.uvRating(it)}" }
        hours.mapNotNull { it.windMph }.maxOrNull()?.let { facts += context.getString(R.string.weather_day_wind) to "${it.roundToInt()} mph" }
        time(data, day.sunrise)?.let { facts += context.getString(R.string.weather_day_sunrise) to it }
        time(data, day.sunset)?.let { facts += context.getString(R.string.weather_day_sunset) to it }
        for (pair in facts.chunked(2)) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((k, v) in pair) {
                val cell = column().apply { tag = "weather_gestalt_day_fact" }
                cell.addView(f.label(k))
                cell.addView(f.text(18f, FlatType.HEAVY).apply { text = v })
                line.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            if (pair.size == 1) line.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            box.addView(line, lp(dp(10f)))
        }
        return box
    }

    // ------------------------------------------------------------------ conditions

    /** One conditions row: its label, value, a second line, the little dial, and how it works. */
    private class Metric(val key: String, val label: String, val value: String, val sub: String?,
                         val angle: Double?, val fill: Double?, val note: String)

    /** Now, precipitation, and every metric the living scene's details show, each a row with a dial. */
    fun renderConditions(state: WeatherRepository.State, c: SceneConditions, now: Long) {
        conditionsBody.removeAllViews()
        metricRows.clear()
        val data = state.data
        conditionsTitle.text = data?.locationName ?: context.getString(R.string.weather_details_title)
        updated.text = data?.let { context.getString(R.string.weather_updated, WeatherFormat.time(context).format(
            Instant.ofEpochMilli(it.fetchedAt).atZone(java.time.ZoneId.systemDefault()))) } ?: ""
        conditionsBody.addView(updated, lp())
        val d = data?.detail
        if (data == null) { empty(conditionsBody, state); return }

        // Now: the temperature, the condition, feels like, the high and low, the day in words.
        val nowRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nowRow.addView(f.text(72f, FlatType.BLACK).apply {
            text = deg(data.temperatureC); includeFontPadding = false; tag = "weather_gestalt_conditions_temp"
        })
        val nowCol = column()
        nowCol.addView(f.text(19f, FlatType.HEAVY).apply { text = data.condition })
        d?.feelsLikeC?.let { fl -> nowCol.addView(f.text(15f, FlatType.MEDIUM).apply { text = context.getString(R.string.weather_widget_feels, deg(fl)) }) }
        nowCol.addView(f.text(15f, FlatType.MEDIUM).apply { text = context.getString(R.string.weather_widget_hi_lo, deg(data.highC), deg(data.lowC)) })
        nowRow.addView(nowCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16f) })
        conditionsBody.addView(nowRow, lp(dp(8f)))
        if (d != null) {
            val (dayCode, nightCode) = WeatherText.dayAndNight(d.hourly, data.weatherCode, now, d.utcOffsetSec)
            conditionsBody.addView(f.text(15f, FlatType.MEDIUM).apply {
                text = WeatherText.daySummary(d.daily.firstOrNull()?.highC ?: data.highC, dayCode, nightCode)
                setLineSpacing(0f, 1.15f)
            }, lp(dp(8f)))
        }

        // Precipitation: rate, chance, type now; the hours' amounts on the curve; when it's coming.
        section(conditionsBody, context.getString(R.string.weather_gestalt_precip))
        val reading = Precip.now(data, now)
        val trio = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; tag = "weather_gestalt_precip" }
        for ((k, v) in listOf(
            context.getString(R.string.weather_precip_rate) to Precip.format(reading.rateIn),
            context.getString(R.string.weather_precip_chance) to (reading.chance?.let { "$it%" } ?: none),
            context.getString(R.string.weather_precip_type) to context.getString(when (reading.type) {
                Precip.Type.RAIN -> R.string.weather_precip_rain
                Precip.Type.SNOW -> R.string.weather_precip_snow
                Precip.Type.NONE -> R.string.weather_precip_none
            }),
        )) {
            val cell = column()
            cell.addView(f.label(k))
            cell.addView(f.text(20f, FlatType.HEAVY).apply { text = v })
            trio.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        conditionsBody.addView(trio, lp(dp(6f)))
        if (d != null) {
            val bars = GestaltArt.strip(d.hourly, now, c.tempC, d.utcOffsetSec, n = 24)
            conditionsBody.addView(StripView(context, skin).apply {
                tag = "weather_gestalt_precip_strip"
                show(bars, bars.mapIndexed { k, b ->
                    if (k % 4 != 0) null else (if (b.now) context.getString(R.string.weather_gestalt_now) else hour(data, b.time)) to
                        String.format(java.util.Locale.US, "%.2f", Precip.inches(b.precipMm))
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120f)).apply { topMargin = dp(10f) })
        }
        conditionsBody.addView(f.text(15f, FlatType.BOLD).apply { text = rainNote(data, now, dryToo = true) }, lp(dp(6f)))

        // Every metric, as a row with its dial.
        section(conditionsBody, context.getString(R.string.weather_gestalt_conditions))
        val metrics = metrics(data, c, now)
        metrics.forEachIndexed { i, m ->
            conditionsBody.addView(metricRow(m), lp())
            if (i < metrics.size - 1) conditionsBody.addView(f.rule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)))
        }
    }

    private fun metricRow(m: Metric): View {
        val box = column().apply {
            tag = "weather_gestalt_metric_${m.key}"
            isClickable = true
            setPadding(0, dp(10f), 0, dp(10f))
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val col = column()
        col.addView(f.label(m.label))
        col.addView(f.text(22f, FlatType.HEAVY).apply { text = m.value; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (!m.sub.isNullOrBlank()) col.addView(f.text(14f, FlatType.MEDIUM).apply { text = m.sub })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(DialView(context, skin, cloud = false).apply { show(0.0, m.angle, m.fill, "") },
            LinearLayout.LayoutParams(dp(64f), dp(64f)).apply { marginStart = dp(12f) })
        box.addView(row)
        val note = f.text(15f, FlatType.MEDIUM).apply {
            text = m.note
            setLineSpacing(0f, 1.15f)
            tag = "weather_gestalt_metric_note"
            visibility = if (expanded == m.key) View.VISIBLE else View.GONE
        }
        box.addView(note, lp(dp(8f)))
        box.contentDescription = "${m.label}: ${m.value}" + (m.sub?.let { ", $it" } ?: "")
        androidx.core.view.ViewCompat.setStateDescription(box, context.getString(if (expanded == m.key) R.string.weather_metric_open else R.string.weather_metric_hint))
        box.setOnClickListener { toggle(m.key) }
        metricRows[m.key] = box
        return box
    }

    /** Opens row [key]'s explainer (closing any other), or closes it if it's the one open. */
    fun toggle(key: String) {
        expanded = if (expanded == key) null else key
        for ((k, v) in metricRows) {
            val open = k == expanded
            v.findViewWithTag<View>("weather_gestalt_metric_note")?.visibility = if (open) View.VISIBLE else View.GONE
            androidx.core.view.ViewCompat.setStateDescription(v, context.getString(if (open) R.string.weather_metric_open else R.string.weather_metric_hint))
        }
    }

    /** The metrics, with the living scene's explainers (the same notes as its details' cards). */
    private fun metrics(data: WeatherData, c: SceneConditions, now: Long): List<Metric> {
        val d = data.detail
        val out = ArrayList<Metric>()
        val today = d?.daily?.firstOrNull()
        val NB = WeatherFormat.NBSP

        // Feels like and the temperature (°F round the ring, 0 to 100).
        val feelsC = d?.feelsLikeC
        val feelsF = feelsC?.let { WeatherText.f(it) } ?: HeroReadings.approxFeelsF(c)
        out += Metric("feels", context.getString(R.string.weather_gestalt_feels), "$feelsF°",
            context.getString(R.string.weather_gestalt_temp_is, deg(data.temperatureC)),
            feelsF.coerceIn(0, 100) * 3.6, feelsF.coerceIn(0, 100) * 3.6,
            context.getString(R.string.weather_gestalt_feels_note, "$feelsF°", deg(data.temperatureC)))

        // Wind: the bold tick where it comes from.
        val windNote = d?.windMph?.let { mph ->
            if (mph.roundToInt() < 1) context.getString(R.string.weather_metric_calm)
            else context.getString(R.string.weather_metric_wind, mph.roundToInt().toString(), WeatherText.compass(d?.windFromDeg ?: 0.0), MetricArt.windWord(mph))
        } ?: none
        out += Metric("wind", context.getString(R.string.weather_detail_wind), d?.windMph?.let { WeatherText.wind(it, d?.windFromDeg) } ?: none, null,
            d?.windMph?.takeIf { it >= 0.5 }?.let { GestaltArt.windAngle(d?.windFromDeg ?: 0.0) }, null, windNote)

        // Humidity and the dew point.
        val humNote = d?.dewPointC?.let { dew ->
            context.getString(R.string.weather_metric_dew, deg(dew), MetricArt.humidityNote(data.temperatureC, dew))
        } ?: none
        out += Metric("humidity", context.getString(R.string.weather_detail_humidity), d?.humidity?.let { "$it%" } ?: none,
            d?.dewPointC?.let { context.getString(R.string.weather_detail_dew, deg(it)) },
            d?.humidity?.let { GestaltArt.humidityAngle(it) }, d?.humidity?.let { GestaltArt.humidityAngle(it) } ?: 0.0, humNote)

        // Pressure, and which way it's going.
        val trend = d?.let { MetricArt.pressureTrend(it.hourly, now) }
        val presNote = d?.pressureHpa?.let { p ->
            (trend?.let { "${WeatherText.pressure(p)} ${it.arrow} ${it.note}\n" } ?: "") + MetricArt.pressureLevel(p)
        } ?: none
        val presF = d?.pressureHpa?.let { MetricArt.pressureFraction(it) * 360 }
        out += Metric("pressure", context.getString(R.string.weather_detail_pressure), d?.pressureHpa?.let { WeatherText.pressure(it) } ?: none,
            trend?.let { "${it.arrow} ${it.note}" }, presF, presF ?: 0.0, presNote)

        // Cloud cover: the hero's dots, here a share of the ring.
        val cloud = (c.cloudCover * 100).roundToInt()
        out += Metric("cloud", context.getString(R.string.weather_gestalt_cloud), "$cloud%", WeatherCodes.describe(c.code),
            cloud * 3.6, cloud * 3.6, context.getString(R.string.weather_gestalt_cloud_note, cloud, cloudWord(cloud)))

        // Precipitation: the chance and the amount this hour.
        val reading = Precip.now(data, now)
        out += Metric("precip", context.getString(R.string.weather_day_precip), reading.chance?.let { "$it%" } ?: none,
            Precip.format(reading.rateIn).lowercase().replace(" in", " in/h"),
            reading.chance?.let { it * 3.6 }, (reading.chance ?: 0) * 3.6, rainNote(data, now, dryToo = true) ?: none)

        // The sun: its place between sunrise and sunset.
        val rise = today?.sunrise
        val set = today?.sunset
        val sunNote = if (rise != null && set != null) {
            context.getString(R.string.weather_metric_daylight, MetricArt.duration(set - rise)) + " · " + when {
                now < rise -> context.getString(R.string.weather_metric_sun_before, MetricArt.duration(rise - now))
                now < set -> context.getString(R.string.weather_metric_sun_up, MetricArt.duration(set - now))
                else -> context.getString(R.string.weather_metric_sun_down)
            }
        } else none
        out += Metric("sun", context.getString(R.string.weather_detail_sun), "↑$NB${time(data, rise) ?: none}", "↓$NB${time(data, set) ?: none}",
            if (rise != null && set != null) GestaltArt.sunAngle(now, rise, set, d?.daily?.getOrNull(1)?.sunrise) else null, null, sunNote)

        // The moon: its phase, how lit, when it's up.
        val off = d?.utcOffsetSec ?: 0
        val dayStart = Moon.dayStart(now, off)
        val moon = Moon.times(dayStart, data.latitude, data.longitude)
        val moonDay = MetricArt.moonDay(dayStart, data.latitude, data.longitude)
        val lit = (Moon.illumination(now) * 100).roundToInt()
        val firstDark = moonDay.visible.indexOfFirst { it }
        val moonNote = Moon.phase(now).label + " · " + context.getString(R.string.weather_detail_lit, lit) + "\n" + when {
            !moonDay.upAtAll -> context.getString(R.string.weather_metric_moon_none)
            firstDark < 0 -> context.getString(R.string.weather_metric_moon_day)
            else -> {
                var end = firstDark
                while (end + 1 < moonDay.steps && moonDay.visible[end + 1]) end++
                fun step(k: Int) = dayStart + k * MetricArt.STEP_MIN * 60_000L
                context.getString(R.string.weather_metric_moon_dark, "${time(data, step(firstDark))}–${time(data, step(end + 1))}")
            }
        }
        out += Metric("moon", context.getString(R.string.weather_detail_moon), Moon.phase(now).label,
            "↑$NB${time(data, moon.rise) ?: context.getString(R.string.weather_detail_no_rise)}   ↓$NB${time(data, moon.set) ?: context.getString(R.string.weather_detail_no_set)}" +
                " · " + context.getString(R.string.weather_detail_lit, lit),
            null, lit * 3.6, moonNote)

        // UV, visibility, air quality.
        val uvNote = d?.uvIndex?.let { context.getString(R.string.weather_metric_uv, it.roundToInt().toString(), WeatherText.uvRating(it), MetricArt.uvAdvice(it)) } ?: none
        val uvF = d?.uvIndex?.let { (it / 11.0).coerceIn(0.0, 1.0) * 360 }
        out += Metric("uv", context.getString(R.string.weather_detail_uv), d?.uvIndex?.let { it.roundToInt().toString() } ?: none,
            listOfNotNull(d?.uvIndex?.let { WeatherText.uvRating(it) }, today?.uvMax?.let { "max ${it.roundToInt()}" }).joinToString(" · ").ifBlank { null },
            uvF, uvF ?: 0.0, uvNote)
        val visNote = d?.visibilityM?.let { context.getString(R.string.weather_metric_vis, WeatherText.visibility(it), WeatherText.visibilityRating(it)) } ?: none
        val visF = d?.visibilityM?.let { (WeatherText.miles(it) / 10.0).coerceIn(0.0, 1.0) * 360 }
        out += Metric("visibility", context.getString(R.string.weather_detail_visibility), d?.visibilityM?.let { WeatherText.visibility(it) } ?: none,
            d?.visibilityM?.let { WeatherText.visibilityRating(it) }, visF, visF ?: 0.0, visNote)
        val aqiNote = d?.aqi?.let { context.getString(R.string.weather_metric_aqi, it, WeatherText.aqiRating(it), MetricArt.aqiAdvice(it)) } ?: none
        val aqiF = d?.aqi?.let { (it / 300.0).coerceIn(0.0, 1.0) * 360 }
        out += Metric("aqi", context.getString(R.string.weather_detail_aqi), d?.aqi?.toString() ?: none,
            d?.aqi?.let { WeatherText.aqiRating(it) }, aqiF, aqiF ?: 0.0, aqiNote)
        return out
    }

    private fun cloudWord(pct: Int): String = context.getString(when {
        pct < 13 -> R.string.weather_gestalt_cloud_clear
        pct < 38 -> R.string.weather_gestalt_cloud_few
        pct < 63 -> R.string.weather_gestalt_cloud_partly
        pct < 88 -> R.string.weather_gestalt_cloud_mostly
        else -> R.string.weather_gestalt_cloud_overcast
    })

    // ------------------------------------------------------------------ alerts

    /** The alerts in effect, in full: the same as the living scene's alert screen, in ink. */
    fun renderAlerts(data: WeatherData, now: Long): Boolean {
        val alerts = NwsAlerts.active(data.alerts, now)
        alertBody.removeAllViews()
        if (alerts.isEmpty()) return false
        val zone = zone(data)
        val fmt = java.time.format.DateTimeFormatter.ofPattern(
            if (android.text.format.DateFormat.is24HourFormat(context)) "EEE HH:mm" else "EEE h:mm${WeatherFormat.NBSP}a", context.resources.configuration.locales[0])
        fun at(ms: Long?) = ms?.let { fmt.format(Instant.ofEpochMilli(it).atOffset(zone)) }
        alerts.forEachIndexed { i, a ->
            if (i > 0) alertBody.addView(f.rule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3f)).apply { topMargin = dp(24f) })
            alertBody.addView(f.banner().apply { text = NwsAlerts.pill(a); tag = "alert_pill" },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(if (i == 0) 4f else 16f) })
            alertBody.addView(f.text(26f, FlatType.BLACK).apply { text = a.event; tag = "alert_event" }, lp(dp(10f)))
            if (a.headline.isNotBlank()) alertBody.addView(f.text(16f, FlatType.BOLD).apply { text = a.headline; tag = "alert_headline" }, lp(dp(6f)))
            val whenText = listOfNotNull(at(a.effective)?.let { context.getString(R.string.weather_alert_effective, it) },
                at(a.expires)?.let { context.getString(R.string.weather_alert_expires, it) }).joinToString("  ·  ")
            if (whenText.isNotBlank()) alertBody.addView(f.text(13f, FlatType.BOLD, dim = true).apply { text = whenText; tag = "alert_times" }, lp(dp(6f)))
            if (a.description.isNotBlank()) alertBody.addView(f.text(15f, FlatType.MEDIUM).apply {
                text = a.description; setLineSpacing(0f, 1.15f); tag = "alert_description"
            }, lp(dp(10f)))
            if (a.instruction.isNotBlank()) {
                alertBody.addView(f.label(context.getString(R.string.weather_alert_what_to_do)), lp(dp(12f)))
                alertBody.addView(f.text(15f, FlatType.MEDIUM).apply { text = a.instruction; setLineSpacing(0f, 1.15f); tag = "alert_instruction" }, lp(dp(4f)))
            }
            if (a.sender.isNotBlank()) alertBody.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply { text = a.sender }, lp(dp(10f)))
        }
        return true
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY_MS = 24 * HOUR
    }
}

/** A day's low-to-high as a thick ink bar on a thin track spanning the week's coldest to warmest. */
class RangeView(context: Context, skin: FlatSkin) : View(context) {
    private val density = resources.displayMetrics.density
    private var from = 0f
    private var to = 1f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.inkDim; strokeWidth = 1.5f * density; strokeCap = Paint.Cap.ROUND }
    private val span = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.ink; strokeWidth = 7f * density; strokeCap = Paint.Cap.ROUND }

    fun set(low: Double, high: Double, weekLow: Double, weekHigh: Double) {
        val w = (weekHigh - weekLow).takeIf { it > 0 } ?: 1.0
        from = ((low - weekLow) / w).toFloat().coerceIn(0f, 1f)
        to = ((high - weekLow) / w).toFloat().coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val pad = span.strokeWidth / 2
        val y = height / 2f
        val w = width - 2 * pad
        canvas.drawLine(pad, y, pad + w, y, track)
        canvas.drawLine(pad + from * w, y, pad + maxOf(to, from + 0.02f) * w, y, span)
    }
}
