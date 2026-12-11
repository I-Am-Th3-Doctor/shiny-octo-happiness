package io.github.iamth3doctor.searchlight.weatherapp

import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.padForSystemBars
import io.github.iamth3doctor.searchlight.weather.Daylight
import io.github.iamth3doctor.searchlight.weather.DayPoint
import io.github.iamth3doctor.searchlight.weather.HeroReadings
import io.github.iamth3doctor.searchlight.weather.Moon
import io.github.iamth3doctor.searchlight.weather.HourPoint
import io.github.iamth3doctor.searchlight.weather.JuiceArt
import io.github.iamth3doctor.searchlight.weather.NwsAlerts
import io.github.iamth3doctor.searchlight.weather.Precip
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.weather.WeatherAlert
import io.github.iamth3doctor.searchlight.weather.WeatherCodes
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherRepository
import io.github.iamth3doctor.searchlight.weather.WeatherText
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlin.math.roundToInt

/**
 * Juice-1 (grey): light grey pages, big black type, white and condition-colored cards, flat. The
 * front page (the city, a pill when an alert or rain is coming, the temperature, Searchlight's
 * weather buddy, the condition with feels-like and wind, Hourly / Daily cards, the 7 days), the
 * forecast, the conditions as card rows with their explainers, and a bottom nav: Weather, Alerts,
 * Cities, Style. The same reading as the living scene.
 */
class JuiceUi(private val a: WeatherActivity, private val skin: FlatSkin, repo: WeatherRepository) : ThemeUi {
    override val style = HeroStyle.JUICE
    private val f = FlatType(a, skin)
    private val readings = ThemeReadings(a)
    private fun dp(v: Float) = f.dp(v).toInt()
    private val card = skin.card ?: 0xFFFFFFFF.toInt()

    // ------------------------------------------------------------------ pages

    private val heroBody = column()
    private val heroScroll = ScrollView(a).apply {
        isVerticalScrollBarEnabled = false
        addView(heroBody, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    private val navs = ArrayList<JuiceNav>()
    private val heroView = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(skin.paper)
        tag = "weather_juice"
        isClickable = true
        addView(heroScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(nav(JuiceGlyph.WEATHER), JuiceNav.lp())
    }

    private val forecastBody = column()
    private val conditionsBody = column()
    private val alertsBody = column()
    private val alertBody = column()
    private val citiesBody = column()
    private val styleBody = column()
    val citiesView = PlacesView(a, true, repo, skin, showStyle = false)

    private val forecastPage = page(a.getString(R.string.weather_gestalt_forecast), forecastBody, "weather_juice_screen_forecast", back = true)
    private val conditionsTitle = f.text(30f, FlatType.HEAVY).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
    private val conditionsPage = page(conditionsTitle, conditionsBody, "weather_juice_screen_conditions", back = true)
    private val alertsPage = page(a.getString(R.string.weather_juice_alerts), alertsBody, "weather_juice_screen_alerts", nav = JuiceGlyph.ALERTS)
    private val alertPage = page(a.getString(R.string.weather_alert_title), alertBody, "weather_juice_screen_alert", back = true)
    private val citiesPage = page(a.getString(R.string.weather_juice_cities), citiesBody, "weather_juice_screen_cities", nav = JuiceGlyph.CITIES)
    private val stylePage = page(a.getString(R.string.weather_juice_style), styleBody, "weather_juice_screen_style", nav = JuiceGlyph.STYLE)

    override val hero: View get() = heroView
    override val pages: List<View> get() = listOf(forecastPage, conditionsPage, alertsPage, alertPage, citiesPage, stylePage)
    override val forecast: View get() = forecastPage
    override val conditions: View get() = conditionsPage
    override val alerts: View get() = alertsPage
    override val places: View get() = citiesPage

    /** The front page's cards: hourly (false) or daily (true). */
    var daily = false
        private set
    /** The forecast's day opened in place, or null. */
    var openDay: Int? = null
        private set
    /** The conditions card opened to its explainer, or null. */
    var expanded: String? = null
        private set

    init {
        citiesBody.addView(f.text(15f, FlatType.MEDIUM, dim = true).apply { text = a.getString(R.string.weather_juice_cities_hint) }, lp())
        citiesBody.addView(citiesView.root, lp(dp(12f)))
        citiesView.onPicked = { a.screens.clear(); a.render() }
    }

    private fun column() = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private fun lp(top: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }
    private fun wrap(top: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun nav(active: Int) = JuiceNav(a, skin, active).apply { onTab = { tab(it) }; navs += this }

    private fun page(title: String, body: LinearLayout, tag: String, back: Boolean = false, nav: Int? = null): SwipeFrame =
        page(f.text(30f, FlatType.HEAVY).apply { text = title }, body, tag, back, nav)

    private fun page(title: TextView, body: LinearLayout, tag: String, back: Boolean = false, nav: Int? = null): SwipeFrame {
        val frame = SwipeFrame(a).apply {
            this.tag = tag
            isClickable = true
            setBackgroundColor(skin.paper)
        }
        val col = column()
        val m = dp(20f)
        val header = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(if (back) m - dp(10f) else m, dp(12f), m, dp(8f))
        }
        if (back) header.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_arrow_down)
            setColorFilter(skin.ink)
            val p = dp(10f)
            setPadding(p, p, p, p)
            contentDescription = a.getString(R.string.weather_back)
            this.tag = "weather_juice_back"
            setOnClickListener { a.back() }
        }, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (back) dp(4f) else 0 })
        col.addView(header)
        val scroll = TopScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(m, 0, m, m)
            addView(body, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (nav != null) col.addView(nav(nav), JuiceNav.lp())
        frame.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        col.padForSystemBars()
        if (back) {
            frame.onSwipeDown = { a.back() }
            frame.canSwipeDown = { !scroll.canScrollVertically(-1) }
        }
        return frame
    }

    /** A bottom tab: Weather (the front page), Alerts, Cities, Style. */
    private fun tab(i: Int) {
        val target = when (i) {
            JuiceGlyph.ALERTS -> alertsPage
            JuiceGlyph.CITIES -> citiesPage
            JuiceGlyph.STYLE -> stylePage
            else -> null
        }
        if (target != null && a.screens.top === target) return
        a.screens.clear()
        when (i) {
            JuiceGlyph.ALERTS -> renderAlertsList(a.lastState(), a.clock())
            JuiceGlyph.CITIES -> citiesView.render()
            JuiceGlyph.STYLE -> renderStyle()
        }
        target?.let { a.screens.push(it) }
    }

    // ------------------------------------------------------------------ pieces

    private fun rounded(color: Int, radius: Float = 20f, outline: Boolean = false) = GradientDrawable().apply {
        cornerRadius = f.dp(radius)
        setColor(color)
        if (outline) setStroke(dp(1f).coerceAtLeast(1), JuiceColors.HAIRLINE)
    }

    private fun cardBox(pad: Float = 16f) = column().apply {
        background = rounded(card)
        val p = dp(pad)
        setPadding(p, p, p, p)
    }

    /** One line of centered type that shrinks to fit rather than wrap. */
    private fun oneLine(size: Float, weight: Int, dim: Boolean = false) = f.text(size, weight, dim).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(11, size.toInt(), 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }

    private fun deg(c: Double) = "${WeatherText.f(c)}°"
    private fun zone(data: WeatherData) = ZoneOffset.ofTotalSeconds(data.detail?.utcOffsetSec ?: 0)
    private fun hour(data: WeatherData, t: Long) = readings.hour(data, t)
    private fun inches(mm: Double) = String.format(java.util.Locale.US, "%.2f in", Precip.inches(mm))

    private fun rule(color: Int = skin.ink, h: Float = 1.5f) = View(a).apply { setBackgroundColor(color) } to
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h).coerceAtLeast(1))

    private fun LinearLayout.addRule(color: Int = skin.ink, h: Float = 1.5f, top: Int = 0) {
        val (v, p) = rule(color, h)
        p.topMargin = top
        addView(v, p)
    }

    /** One hour's card: its time, the condition, the temperature, and any rain (amount and chance). */
    private fun hourCard(data: WeatherData, time: Long, tempC: Double, code: Int, now: Boolean, mm: Double?, chance: Int?): View {
        val tone = JuiceArt.tone(code, Daylight.isDay(data, time))
        val ink = JuiceColors.ink(tone)
        val box = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val p = dp(10f)
            setPadding(p, dp(14f), p, dp(12f))
            background = rounded(JuiceColors.card(tone), 18f, outline = JuiceColors.outlined(tone)).apply {
                if (now) setStroke(dp(2.5f), skin.ink)
            }
            tag = "weather_juice_hour"
        }
        box.addView(JuiceIcon(a).apply { this.tone = tone; color = ink }, LinearLayout.LayoutParams(dp(30f), dp(30f)))
        box.addView(f.text(22f, FlatType.MEDIUM).apply { text = deg(tempC); setTextColor(ink) }, wrap(dp(8f)))
        box.addView(if (now) f.text(12f, FlatType.BOLD).apply {
            // The current hour: a black tag, so a white (dry) card reads as now, not as a gap.
            text = a.getString(R.string.weather_gestalt_now)
            setTextColor(card)
            background = rounded(skin.ink, 999f)
            setPadding(dp(10f), dp(2f), dp(10f), dp(3f))
            tag = "weather_juice_hour_now"
        } else f.text(13f, FlatType.BOLD).apply {
            text = hour(data, time).lowercase().replace(" ", "")
            setTextColor(ink); alpha = 0.7f
        }, wrap(dp(4f)))
        val wet = (mm ?: 0.0) > 0.0 || (chance ?: 0) >= 30
        if (wet) box.addView(f.text(11f, FlatType.BOLD).apply {
            text = listOfNotNull(chance?.takeIf { it > 0 }?.let { "$it%" }, (mm ?: 0.0).takeIf { it > 0 }?.let { inches(it) }).joinToString("\n")
            gravity = Gravity.CENTER
            setTextColor(ink)
            tag = "weather_juice_hour_rain"
        }, wrap(dp(4f)))
        box.contentDescription = "${if (now) "Now" else hour(data, time)}, ${deg(tempC)}, ${WeatherCodes.describe(code)}" +
            (chance?.let { ", $it% chance of rain" } ?: "")
        return box
    }

    /** The next 24 hours as cards, now first (bold-bordered). */
    private fun hourCards(data: WeatherData, c: SceneConditions, now: Long): View {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        val hourly = data.detail?.hourly.orEmpty()
        val cur = hourly.lastOrNull { it.time <= now && now < it.time + HOUR }
        val cards = ArrayList<View>()
        cards += hourCard(data, now, c.tempC, c.code, true, cur?.precipMm, cur?.precipProb)
        val next = (Math.floorDiv(now, HOUR) + 1) * HOUR
        for (h in hourly.filter { it.time >= next }.take(23)) cards += hourCard(data, h.time, h.tempC, h.code, false, h.precipMm, h.precipProb)
        cards.forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(dp(76f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(10f) })
        }
        return scroller(row, "weather_juice_hourly")
    }

    /** The 7 days as cards (the front page's Daily tab). */
    private fun dayCards(data: WeatherData): View {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        val days = data.detail?.daily.orEmpty().take(7)
        days.forEachIndexed { i, day ->
            val tone = JuiceArt.tone(day.code, true)
            val ink = JuiceColors.ink(tone)
            val box = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10f), dp(14f), dp(10f), dp(12f))
                background = rounded(JuiceColors.card(tone), 18f, outline = JuiceColors.outlined(tone)).apply { if (i == 0) setStroke(dp(2.5f), skin.ink) }
                isClickable = true
                tag = "weather_juice_day_card"
                setOnClickListener { a.openDay(i) }
            }
            box.addView(f.text(13f, FlatType.BOLD).apply { text = dayName(data, day, i, short = true); setTextColor(ink) })
            box.addView(JuiceIcon(a).apply { this.tone = tone; color = ink }, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { topMargin = dp(8f) })
            box.addView(f.text(20f, FlatType.MEDIUM).apply { text = deg(day.highC); setTextColor(ink) }, wrap(dp(8f)))
            box.addView(f.text(15f, FlatType.MEDIUM).apply { text = deg(day.lowC); setTextColor(ink); alpha = 0.6f }, wrap())
            day.precipPct?.takeIf { it > 0 }?.let { pct -> box.addView(f.text(11f, FlatType.BOLD).apply { text = "$pct%"; setTextColor(ink) }, wrap(dp(4f))) }
            row.addView(box, LinearLayout.LayoutParams(dp(76f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(10f) })
        }
        return scroller(row, "weather_juice_daily_cards")
    }

    /** A sideways row of cards, opening at its first card (now, or today), fully in view. */
    private fun scroller(row: LinearLayout, key: String) = HorizontalScrollView(a).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
        tag = key
        row.isBaselineAligned = false
        row.gravity = Gravity.TOP
        addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        post { scrollTo(0, 0) }
    }

    private fun dayName(data: WeatherData, day: DayPoint, i: Int, short: Boolean): String {
        val locale = a.resources.configuration.locales[0]
        return if (i == 0) a.getString(R.string.weather_detail_today)
        else Instant.ofEpochMilli(day.date).atOffset(zone(data)).dayOfWeek.getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, locale)
    }

    /** One day's row: its tile, its name and condition, its rain on a line of its own, its high and low. */
    private fun dayRow(data: WeatherData, day: DayPoint, i: Int, onTap: () -> Unit): View {
        val tone = JuiceArt.tone(day.code, true)
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(76f)
            isClickable = true
            tag = "weather_juice_day"
            setOnClickListener { onTap() }
        }
        val tile = FrameLayout(a).apply { background = rounded(JuiceColors.card(tone), 14f, outline = JuiceColors.outlined(tone)) }
        tile.addView(JuiceIcon(a).apply { this.tone = tone; color = JuiceColors.ink(tone) },
            FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER))
        row.addView(tile, LinearLayout.LayoutParams(dp(50f), dp(50f)))
        val col = column()
        col.addView(f.text(18f, FlatType.BOLD).apply { text = dayName(data, day, i, short = false) })
        col.addView(f.text(14f, FlatType.MEDIUM, dim = true).apply {
            text = WeatherCodes.describe(day.code)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            tag = "weather_juice_day_condition"
        })
        val rain = listOfNotNull(day.precipPct?.takeIf { it > 0 }?.let { "$it%" }, day.precipMm?.takeIf { it > 0 }?.let { inches(it) })
        if (rain.isNotEmpty()) col.addView(f.text(14f, FlatType.BOLD).apply {
            text = rain.joinToString(" · ")
            tag = "weather_juice_day_precip"
        })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14f) })
        row.addView(f.text(22f, FlatType.MEDIUM).apply { text = deg(day.highC); gravity = Gravity.END },
            LinearLayout.LayoutParams(dp(52f), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(f.text(22f, FlatType.MEDIUM, dim = true).apply { text = deg(day.lowC); gravity = Gravity.END },
            LinearLayout.LayoutParams(dp(52f), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.contentDescription = "${dayName(data, day, i, false)}, ${WeatherCodes.describe(day.code)}, high ${deg(day.highC)}, low ${deg(day.lowC)}" +
            (day.precipPct?.let { ", $it% chance of precipitation" } ?: "")
        return row
    }

    /** "7 days ........ High / Low", over a rule. */
    private fun daysHeader(body: LinearLayout, top: Int) {
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        head.addView(f.text(18f, FlatType.BOLD).apply { text = a.getString(R.string.weather_detail_daily) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(f.text(15f, FlatType.MEDIUM, dim = true).apply { text = a.getString(R.string.weather_juice_high_low) })
        body.addView(head, lp(top))
        body.addRule(top = dp(10f))
    }

    /** The pill: an alert in effect, else the rain or snow coming; null for neither. */
    private fun pill(data: WeatherData, now: Long): Pair<String, Int>? {
        NwsAlerts.active(data.alerts, now).firstOrNull()?.let { return it.event to JuiceColors.ORANGE }
        val w = JuiceArt.rainWindow(data.detail?.hourly.orEmpty(), now) ?: return null
        return rainWords(data, w, now) to JuiceColors.TEAL
    }

    private fun rainWords(data: WeatherData, w: JuiceArt.Window, now: Long): String {
        val span = if (w.start <= now) a.getString(R.string.weather_juice_until, hour(data, w.end))
            else a.getString(R.string.weather_juice_rain_window, hour(data, w.start), hour(data, w.end))
        return a.getString(if (w.snow) R.string.weather_juice_snow_pill else R.string.weather_juice_rain_pill, span)
    }

    // ------------------------------------------------------------------ the front page

    private var heroKey: Any? = null

    /**
     * The front page's refresh: a flat grey circle, a dark arrow; a spinner while any refresh runs.
     * Kept across rebuilds (re-added to each new top row), so it keeps spinning.
     */
    private val heroRefresh = FlatRefreshButton(a, fill = 0xFFDEDEE2.toInt(), ring = null, ink = skin.ink).apply {
        tag = "weather_juice_hero_refresh"
        setOnClickListener { a.refreshNow(fromHero = true) }
    }
    /** A refresh tapped here failed: a short note on a card pill, gone after a few seconds. */
    private val heroRefreshNote = f.text(14f, FlatType.BOLD).apply {
        tag = "weather_juice_hero_refresh_note"
        text = a.getString(R.string.weather_refresh_failed)
        setTextColor(skin.inkDim)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        visibility = View.GONE
    }
    private val hideRefreshNote = Runnable { heroRefreshNote.visibility = View.GONE }

    override fun showRefreshing(on: Boolean) { heroRefresh.running = on }
    override fun showRefreshFailed() {
        heroRefreshNote.removeCallbacks(hideRefreshNote)
        heroRefreshNote.visibility = View.VISIBLE
        heroRefreshNote.postDelayed(hideRefreshNote, 4_000L)
    }

    override fun renderHero(state: WeatherRepository.State, c: SceneConditions, now: Long, place: String) {
        val data = state.data
        val alerting = data != null && NwsAlerts.active(data.alerts, now).isNotEmpty()
        for (n in navs) n.alerting(alerting)
        // Rebuilt for a new reading, a new five minutes, or a tab; not on every tick (the cards keep their place).
        val key = listOf(state, now / (5 * 60_000L), daily, place)
        if (key == heroKey) return
        heroKey = key
        val keepY = heroScroll.scrollY
        heroBody.removeAllViews()
        val m = dp(20f)
        heroBody.setPadding(m, dp(16f), m, dp(20f))

        // The city (tap: Cities) and the pill.
        val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(f.text(24f, FlatType.BOLD).apply {
            text = "$place  ⌄"
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            tag = "weather_juice_city"
            setOnClickListener { tab(JuiceGlyph.CITIES) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        data?.let { pill(it, now) }?.let { (words, dot) ->
            val p = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(card, 999f)
                elevation = f.dp(2f)
                setPadding(dp(16f), dp(12f), dp(18f), dp(12f))
                tag = "weather_juice_pill"
                isClickable = true
                contentDescription = words
                setOnClickListener { tab(JuiceGlyph.ALERTS) }
            }
            p.addView(View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(dot) } },
                LinearLayout.LayoutParams(dp(10f), dp(10f)).apply { marginEnd = dp(10f) })
            p.addView(f.text(15f, FlatType.BOLD).apply { text = words; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(170f) })
            top.addView(p, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        }
        // Refresh, at the row's end.
        (heroRefresh.parent as? ViewGroup)?.removeView(heroRefresh)
        heroRefresh.running = a.manualRefreshing
        top.addView(heroRefresh, LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { marginStart = dp(8f) })
        heroBody.addView(top, lp())
        (heroRefreshNote.parent as? ViewGroup)?.removeView(heroRefreshNote)
        heroBody.addView(heroRefreshNote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })

        // The temperature, big.
        heroBody.addView(f.text(112f, FlatType.MEDIUM).apply {
            text = if (data != null) deg(c.tempC) else "--°"
            includeFontPadding = false
            letterSpacing = -0.04f
            gravity = Gravity.CENTER
            tag = "weather_juice_temp"
            setOnClickListener { a.openDetails() }
        }, lp(dp(24f)))

        // The buddy, dressed for the sky (JuiceArt.outfit): the umbrella only while rain or snow is
        // falling this hour (the rain window has started; rain still to come is the pill's and the
        // onset line's to announce), a scarf below 40°F.
        val window = data?.let { JuiceArt.rainWindow(it.detail?.hourly.orEmpty(), now) }
        val heroTone = JuiceArt.tone(c.code, data?.let { Daylight.isDay(it, now) } ?: true)
        heroBody.addView(JuiceBuddy(a).apply {
            // Overcast's outfit turns over with the local date (day of year mod 3).
            val dayOfYear = java.time.Instant.ofEpochMilli(now).atOffset(java.time.ZoneOffset.ofTotalSeconds(data?.detail?.utcOffsetSec ?: 0)).dayOfYear
            outfit = JuiceArt.outfit(heroTone, data?.let { c.tempC }, window != null && window.start <= now, dayOfYear)
            tag = "weather_juice_buddy"
            setOnClickListener { a.openDetails() }
        }, LinearLayout.LayoutParams(dp(120f), dp(130f)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8f) })

        // The condition, feels like, the wind; the high and low.
        if (data != null) {
            val d = data.detail
            val feels = if (c.live) d?.feelsLikeC?.let { deg(it) } ?: "${HeroReadings.approxFeelsF(c)}°" else "${HeroReadings.approxFeelsF(c)}°"
            val wind = a.getString(R.string.weather_juice_wind_calm)
            val condition = WeatherCodes.describe(c.code)
            val line = SpannableStringBuilder(condition)
            line.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, condition.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            line.append(" · " + a.getString(R.string.weather_widget_feels, feels))
            line.setSpan(ForegroundColorSpan(skin.inkDim), condition.length, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // Two deliberate lines, each kept whole: it shrinks rather than wrap a word onto its own line.
            heroBody.addView(oneLine(18f, FlatType.MEDIUM).apply {
                text = line
                tag = "weather_juice_condition"
                setOnClickListener { a.openDetails() }
            }, lp(dp(14f)))
            heroBody.addView(oneLine(16f, FlatType.MEDIUM, dim = true).apply {
                text = if (c.windMph < 0.5) wind else a.getString(R.string.weather_juice_wind, "${c.windMph.roundToInt()} mph")
                tag = "weather_juice_wind"
                setOnClickListener { a.openDetails() }
            }, lp(dp(2f)))
            readings.rainNote(data, now, dryToo = false, falling = true)?.let { note ->
                heroBody.addView(oneLine(14f, FlatType.BOLD).apply { text = note; tag = "weather_juice_rain_onset" }, lp(dp(6f)))
            }
            val today = d?.daily?.firstOrNull()
            heroBody.addView(f.text(15f, FlatType.MEDIUM, dim = true).apply {
                text = a.getString(R.string.weather_gestalt_high, deg(today?.highC ?: data.highC)) + "  ·  " +
                    a.getString(R.string.weather_gestalt_low, deg(today?.lowC ?: data.lowC))
                gravity = Gravity.CENTER
            }, lp(dp(4f)))
        } else {
            heroBody.addView(f.text(17f, FlatType.MEDIUM, dim = true).apply {
                text = a.getString(R.string.weather_loading); gravity = Gravity.CENTER
            }, lp(dp(14f)))
        }

        // Hourly / Daily, and the cards.
        // Each tab is one line of type, as wide as its word, its underline drawn under it (the
        // active one); nothing in the row can stretch a tab or squeeze the other.
        val tabs = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        for ((isDaily, res) in listOf(false to R.string.weather_juice_hourly, true to R.string.weather_juice_daily)) {
            val on = daily == isDaily
            tabs.addView(f.text(18f, if (on) FlatType.BOLD else FlatType.MEDIUM, dim = !on).apply {
                text = a.getString(res)
                maxLines = 1
                setPadding(dp(4f), dp(6f), dp(4f), dp(10f))
                if (on) background = android.graphics.drawable.LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(GradientDrawable().apply { setColor(skin.ink) })).apply {
                    setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                    setLayerHeight(0, dp(3.5f))
                }
                isClickable = true
                tag = "weather_juice_tab_" + (if (isDaily) "daily" else "hourly")
                setOnClickListener { if (daily != isDaily) { daily = isDaily; a.render() } }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(32f) })
        }
        heroBody.addView(tabs, lp(dp(24f)))
        heroBody.addRule(JuiceColors.HAIRLINE, 1f)
        if (data != null) {
            heroBody.addView(if (daily) dayCards(data) else hourCards(data, c, now), lp(dp(12f)))
            // The 7 days.
            val days = data.detail?.daily.orEmpty().take(7)
            if (days.isNotEmpty()) {
                daysHeader(heroBody, dp(28f))
                days.forEachIndexed { i, day ->
                    heroBody.addView(dayRow(data, day, i) { a.openDay(i) }, lp())
                    if (i < days.size - 1) heroBody.addRule(JuiceColors.HAIRLINE, 1f)
                }
            }
            // On to the forecast and the conditions.
            val more = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            for ((res, go) in listOf<Pair<Int, () -> Unit>>(R.string.weather_gestalt_forecast to { a.openWeek() },
                R.string.weather_gestalt_conditions to { a.openDetails() })) {
                more.addView(f.text(16f, FlatType.BOLD).apply {
                    text = a.getString(res) + "  ›"
                    gravity = Gravity.CENTER
                    background = rounded(card, 999f)
                    setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
                    tag = "weather_juice_more_" + a.resources.getResourceEntryName(res)
                    setOnClickListener { go() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (more.childCount > 0) dp(10f) else 0 })
            }
            heroBody.addView(more, lp(dp(20f)))
            heroBody.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply {
                text = a.getString(R.string.weather_updated, WeatherFormat.time(a).format(Instant.ofEpochMilli(data.fetchedAt).atZone(java.time.ZoneId.systemDefault())))
                gravity = Gravity.CENTER
            }, lp(dp(14f)))
        }
        heroView.contentDescription = a.getString(R.string.weather_gestalt_desc,
            (if (data != null) deg(c.tempC) else "--°") + "F", if (data != null) WeatherCodes.describe(c.code) else "", place)
        if (keepY > 0) heroScroll.post { heroScroll.scrollTo(0, keepY) }
    }

    override fun canSwipeUp(): Boolean = !heroScroll.canScrollVertically(1)

    // ------------------------------------------------------------------ forecast

    override fun selectDay(i: Int?) { openDay = i }

    override fun renderForecast(state: WeatherRepository.State, c: SceneConditions, now: Long) {
        forecastBody.removeAllViews()
        val data = state.data
        if (data == null || data.detail == null) { empty(forecastBody, state); return }
        forecastBody.addView(f.text(18f, FlatType.BOLD).apply { text = a.getString(R.string.weather_gestalt_next_hours) }, lp(dp(4f)))
        forecastBody.addView(hourCards(data, c, now), lp(dp(12f)))
        forecastBody.addView(f.text(15f, FlatType.BOLD).apply { text = readings.rainNote(data, now, dryToo = true, falling = true) }, lp(dp(12f)))
        val days = data.detail.daily.take(7)
        if (openDay != null && openDay!! >= days.size) openDay = null
        daysHeader(forecastBody, dp(24f))
        days.forEachIndexed { i, day ->
            forecastBody.addView(dayRow(data, day, i) { openDay = if (openDay == i) null else i; renderForecast(state, c, now) }, lp())
            if (openDay == i) forecastBody.addView(dayDetail(data, day), lp(dp(2f)).apply { bottomMargin = dp(10f) })
            if (i < days.size - 1) forecastBody.addRule(JuiceColors.HAIRLINE, 1f)
        }
    }

    /** A day opened in place: what it'll be like, its hours as cards, the numbers. */
    private fun dayDetail(data: WeatherData, day: DayPoint): View {
        val d = data.detail!!
        val box = cardBox().apply { tag = "weather_juice_day_detail" }
        val hours = d.hourly.filter { it.time >= day.date && it.time < day.date + DAY_MS }
        val (dayCode, nightCode) = if (hours.isNotEmpty()) WeatherText.dayAndNight(hours, day.code, hours.first().time + 12 * HOUR, d.utcOffsetSec)
            else day.code to null
        box.addView(f.text(15f, FlatType.MEDIUM).apply { text = WeatherText.daySummary(day.highC, dayCode, nightCode); setLineSpacing(0f, 1.15f) })
        if (hours.isNotEmpty()) {
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            hours.forEachIndexed { k, h ->
                row.addView(hourCard(data, h.time, h.tempC, h.code, false, h.precipMm, h.precipProb),
                    LinearLayout.LayoutParams(dp(70f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (k > 0) marginStart = dp(8f) })
            }
            box.addView(scroller(row, "weather_juice_day_${day.date}"), lp(dp(12f)))
        }
        val facts = ArrayList<Pair<String, String>>()
        facts += a.getString(R.string.weather_juice_high_low) to "${deg(day.highC)} / ${deg(day.lowC)}"
        day.precipPct?.let { facts += a.getString(R.string.weather_day_rain_chance) to "$it%" }
        day.precipMm?.let { facts += a.getString(R.string.weather_day_precip) to inches(it) }
        day.uvMax?.let { facts += a.getString(R.string.weather_day_uv) to "${it.roundToInt()} ${WeatherText.uvRating(it)}" }
        hours.mapNotNull { it.windMph }.maxOrNull()?.let { facts += a.getString(R.string.weather_day_wind) to "${it.roundToInt()} mph" }
        readings.time(data, day.sunrise)?.let { facts += a.getString(R.string.weather_day_sunrise) to it }
        readings.time(data, day.sunset)?.let { facts += a.getString(R.string.weather_day_sunset) to it }
        for (pair in facts.chunked(2)) {
            val line = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            for ((k, v) in pair) {
                val cell = column().apply { tag = "weather_juice_day_fact" }
                cell.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply { text = k })
                cell.addView(f.text(18f, FlatType.BOLD).apply { text = v })
                line.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            if (pair.size == 1) line.addView(View(a), LinearLayout.LayoutParams(0, 0, 1f))
            box.addView(line, lp(dp(12f)))
        }
        return box
    }

    private fun empty(body: LinearLayout, state: WeatherRepository.State) {
        body.addView(f.text(17f, FlatType.MEDIUM, dim = true).apply {
            text = a.getString(when (state.problem) {
                WeatherRepository.Problem.NEEDS_LOCATION -> R.string.weather_needs_location
                WeatherRepository.Problem.LOCATION_UNAVAILABLE -> R.string.weather_no_fix
                WeatherRepository.Problem.NETWORK -> R.string.weather_failed
                null -> R.string.weather_loading
            })
        }, lp(dp(8f)))
    }

    // ------------------------------------------------------------------ conditions

    /** The conditions page's rows by key (tests). */
    val metricRows = LinkedHashMap<String, View>()

    override fun renderConditions(state: WeatherRepository.State, c: SceneConditions, now: Long) {
        conditionsBody.removeAllViews()
        metricRows.clear()
        val data = state.data
        conditionsTitle.text = data?.locationName ?: a.getString(R.string.weather_details_title)
        if (data == null) { empty(conditionsBody, state); return }
        val d = data.detail

        // Now.
        val now1 = cardBox(18f).apply { tag = "weather_juice_now" }
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(f.text(64f, FlatType.MEDIUM).apply { text = deg(data.temperatureC); includeFontPadding = false })
        val tone = JuiceArt.tone(data.weatherCode, Daylight.isDay(data, now))
        row.addView(FrameLayout(a).apply {
            background = rounded(JuiceColors.card(tone), 14f, outline = JuiceColors.outlined(tone))
            addView(JuiceIcon(a).apply { this.tone = tone; color = JuiceColors.ink(tone) }, FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER))
            tag = "weather_juice_now_icon"
        }, LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginStart = dp(10f) })
        val today = d?.daily?.firstOrNull()
        val col = column()
        col.addView(f.text(18f, FlatType.BOLD).apply { text = data.condition })
        d?.feelsLikeC?.let { fl -> col.addView(f.text(15f, FlatType.MEDIUM, dim = true).apply { text = a.getString(R.string.weather_widget_feels, deg(fl)) }) }
        col.addView(f.text(15f, FlatType.MEDIUM, dim = true).apply { text = a.getString(R.string.weather_widget_hi_lo, deg(today?.highC ?: data.highC), deg(today?.lowC ?: data.lowC)) })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14f) })
        now1.addView(row)
        if (d != null) {
            val (dayCode, nightCode) = WeatherText.dayAndNight(d.hourly, data.weatherCode, now, d.utcOffsetSec)
            now1.addView(f.text(15f, FlatType.MEDIUM).apply {
                text = WeatherText.daySummary(d.daily.firstOrNull()?.highC ?: data.highC, dayCode, nightCode); setLineSpacing(0f, 1.15f)
            }, lp(dp(10f)))
        }
        val foot = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        foot.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply {
            text = a.getString(R.string.weather_updated, WeatherFormat.time(a).format(Instant.ofEpochMilli(data.fetchedAt).atZone(java.time.ZoneId.systemDefault())))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        foot.addView(f.text(14f, FlatType.BOLD).apply {
            text = a.getString(R.string.weather_gestalt_refresh)
            background = rounded(skin.paper, 999f)
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            contentDescription = a.getString(R.string.weather_refresh)
            tag = "weather_juice_refresh"
            setOnClickListener { a.refreshNow() }
        })
        now1.addView(foot, lp(dp(12f)))
        conditionsBody.addView(now1, lp(dp(4f)))

        val metrics = readings.metrics(data, c, now).associateBy { it.key }

        // Now: precipitation (rate, chance, type; when it's coming), feels like, wind.
        section(R.string.weather_gestalt_now)
        val precip = cardBox().apply { tag = "weather_juice_precip"; background = rounded(JuiceColors.TEAL_TINT) }
        precip.addView(labelRow(MetricGlyph.DROP, a.getString(R.string.weather_gestalt_precip)))
        val reading = Precip.now(data, now)
        val trio = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        for ((k, v) in listOf(
            a.getString(R.string.weather_precip_rate) to Precip.format(reading.rateIn),
            a.getString(R.string.weather_precip_chance) to (reading.chance?.let { "$it%" } ?: a.getString(R.string.weather_detail_none)),
            a.getString(R.string.weather_precip_type) to a.getString(when (reading.type) {
                Precip.Type.RAIN -> R.string.weather_precip_rain
                Precip.Type.SNOW -> R.string.weather_precip_snow
                Precip.Type.NONE -> R.string.weather_precip_none
            }),
        )) {
            val cell = column()
            cell.addView(f.text(12f, FlatType.BOLD, dim = true).apply { text = k; letterSpacing = 0.08f })
            cell.addView(f.text(20f, FlatType.BOLD).apply { text = v })
            trio.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        precip.addView(trio, lp(dp(8f)))
        precip.addView(f.text(15f, FlatType.BOLD).apply { text = readings.rainNote(data, now, dryToo = true, falling = true) }, lp(dp(10f)))
        conditionsBody.addView(precip, lp(dp(10f)))
        // (The plain precipitation card would only repeat this one.)
        metrics["feels"]?.let { m ->
            // The temperature is the header's; the card keeps feels like and its explainer.
            add(ThemeMetric(m.key, m.label, m.value, feelsWhy(data, c), m.angle, m.fill, m.note), MetricGlyph.THERMO)
        }
        metrics["wind"]?.let { m ->
            val from = d?.windFromDeg
            add(m, MetricGlyph.WIND, side = if (from != null && (d?.windMph ?: 0.0) >= 0.5)
                WindCompassView(a, from, skin.ink, skin.inkDim).apply { tag = "weather_juice_compass" } to dp(46f) else null)
        }

        // Air: humidity, pressure, cloud cover, visibility, air quality.
        section(R.string.weather_juice_section_air)
        metrics["humidity"]?.let { m ->
            add(m, MetricGlyph.DROP, below = d?.humidity?.let { FillBarView(a, it / 100f).apply { tag = "weather_juice_humidity_bar" } })
        }
        metrics["pressure"]?.let { add(it, MetricGlyph.GAUGE) }
        metrics["cloud"]?.let { add(it, MetricGlyph.CLOUD) }
        metrics["visibility"]?.let { add(it, MetricGlyph.EYE, dot = d?.visibilityM?.let { v -> rating(WeatherText.visibilityRating(v)) }) }
        metrics["aqi"]?.let { add(it, MetricGlyph.LEAF, dot = d?.aqi?.let { q -> rating(WeatherText.aqiRating(q)) }) }

        // Sky: the sun (its path today), the moon, UV.
        section(R.string.weather_juice_section_sky)
        metrics["sun"]?.let { m ->
            val rise = today?.sunrise
            val set = today?.sunset
            val arc = if (rise != null && set != null && set > rise) {
                val frac = ((now - rise).toDouble() / (set - rise)).coerceIn(0.0, 1.0).toFloat()
                SunArcView(a, frac, now in rise..set, skin.ink).apply { tag = "weather_juice_sun_arc" } to dp(104f)
            } else null
            add(m, MetricGlyph.SUN, side = arc)
        }
        metrics["moon"]?.let { add(it, MetricGlyph.MOON, moonAge = Moon.age(now)) }
        metrics["uv"]?.let { add(it, MetricGlyph.SUN, dot = d?.uvIndex?.let { u -> rating(WeatherText.uvRating(u)) }) }
    }

    /** A small header over a group of cards. */
    private fun section(res: Int) {
        conditionsBody.addView(f.label(a.getString(res)).apply { setTextColor(skin.inkDim); tag = "weather_juice_section" },
            lp(dp(if (conditionsBody.childCount <= 1) 22f else 26f)).apply { marginStart = dp(4f) })
    }

    private fun add(m: ThemeMetric, glyph: Int, side: Pair<View, Int>? = null, below: View? = null, dot: Int? = null, moonAge: Double? = null) =
        conditionsBody.addView(metricCard(m, glyph, side, below, dot, moonAge), lp(dp(10f)))

    /** Why it feels as it does, in a line: the wind's chill, the damp's warmth, or about the air. */
    private fun feelsWhy(data: WeatherData, c: SceneConditions): String {
        val d = data.detail
        val air = WeatherText.f(data.temperatureC)
        val feels = d?.feelsLikeC?.let { WeatherText.f(it) } ?: HeroReadings.approxFeelsF(c)
        val windy = (d?.windMph ?: c.windMph) >= 4
        return a.getString(when {
            feels <= air - 2 -> if (windy) R.string.weather_juice_feels_wind else R.string.weather_juice_feels_colder
            feels >= air + 2 -> if ((d?.humidity ?: 0) >= 60) R.string.weather_juice_feels_humid else R.string.weather_juice_feels_warmer
            else -> R.string.weather_juice_feels_same
        })
    }

    /** A rating's color: green for good or low, then yellow, red, purple. */
    private fun rating(word: String): Int = when (word) {
        "Good", "Low" -> JuiceColors.GOOD
        "Moderate" -> JuiceColors.FAIR
        "High", "Unhealthy for sensitive groups" -> JuiceColors.ORANGE
        "Poor", "Very high", "Unhealthy" -> JuiceColors.BAD
        else -> JuiceColors.WORST
    }

    /** A card's label with its teal icon. */
    private fun labelRow(glyph: Int, label: String, moonAge: Double? = null) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(MetricGlyph(a, glyph).apply { tag = "weather_juice_metric_icon"; this.moonAge = moonAge }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(8f) })
        addView(f.text(14f, FlatType.MEDIUM, dim = true).apply { text = label })
    }

    private fun metricCard(m: ThemeMetric, glyph: Int, side: Pair<View, Int>?, below: View?, dot: Int?, moonAge: Double?): View {
        val box = cardBox().apply { tag = "weather_juice_metric_${m.key}"; isClickable = true }
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val col = column()
        col.addView(labelRow(glyph, m.label, moonAge))
        col.addView(f.text(24f, FlatType.BOLD).apply { text = m.value; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, lp(dp(4f)))
        if (!m.sub.isNullOrBlank()) {
            val subRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            if (dot != null) subRow.addView(View(a).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(dot) }
                tag = "weather_juice_rating_dot"
            }, LinearLayout.LayoutParams(dp(9f), dp(9f)).apply { marginEnd = dp(7f) })
            subRow.addView(f.text(14f, FlatType.MEDIUM, dim = true).apply { text = m.sub })
            col.addView(subRow)
        }
        head.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        side?.let { (v, w) ->
            head.addView(v, LinearLayout.LayoutParams(w, if (w > dp(80f)) dp(56f) else w).apply { marginStart = dp(8f); marginEnd = dp(18f) })
        }
        val chevron = f.text(22f, FlatType.BOLD, dim = true).apply { text = "›"; rotation = if (expanded == m.key) 90f else 0f }
        head.addView(chevron)
        box.addView(head)
        below?.let { box.addView(it, lp(dp(12f)).apply { height = dp(8f) }) }
        val note = f.text(15f, FlatType.MEDIUM).apply {
            text = m.note
            setLineSpacing(0f, 1.15f)
            tag = "weather_juice_metric_note"
            visibility = if (expanded == m.key) View.VISIBLE else View.GONE
        }
        box.addView(note, lp(dp(10f)))
        box.contentDescription = "${m.label}: ${m.value}" + (m.sub?.let { ", $it" } ?: "")
        androidx.core.view.ViewCompat.setStateDescription(box, a.getString(if (expanded == m.key) R.string.weather_metric_open else R.string.weather_metric_hint))
        box.setOnClickListener {
            expanded = if (expanded == m.key) null else m.key
            for ((k, v) in metricRows) {
                val open = k == expanded
                v.findViewWithTag<View>("weather_juice_metric_note")?.visibility = if (open) View.VISIBLE else View.GONE
                androidx.core.view.ViewCompat.setStateDescription(v, a.getString(if (open) R.string.weather_metric_open else R.string.weather_metric_hint))
            }
            chevronFor.forEach { (k, c) -> c.rotation = if (k == expanded) 90f else 0f }
        }
        metricRows[m.key] = box
        chevronFor[m.key] = chevron
        return box
    }

    private val chevronFor = HashMap<String, TextView>()

    // ------------------------------------------------------------------ alerts

    /** The Alerts tab: each alert in effect (tap: in full), and the rain or snow coming. */
    private fun renderAlertsList(state: WeatherRepository.State, now: Long) {
        alertsBody.removeAllViews()
        val data = state.data
        val alerts = data?.let { NwsAlerts.active(it.alerts, now) }.orEmpty()
        val zone = data?.let { zone(it) } ?: ZoneOffset.UTC
        val fmt = DateTimeFormatter.ofPattern(
            if (android.text.format.DateFormat.is24HourFormat(a)) "EEE HH:mm" else "EEE h:mm${WeatherFormat.NBSP}a", a.resources.configuration.locales[0])
        for (al in alerts) {
            val box = cardBox().apply {
                tag = "weather_juice_alert"
                isClickable = true
                setOnClickListener { showAlert(data!!, al) }
            }
            val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(JuiceColors.ORANGE) } },
                LinearLayout.LayoutParams(dp(10f), dp(10f)).apply { marginEnd = dp(10f) })
            head.addView(f.text(19f, FlatType.BOLD).apply { text = al.event }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(f.text(22f, FlatType.BOLD, dim = true).apply { text = "›" })
            box.addView(head)
            if (al.headline.isNotBlank()) box.addView(f.text(15f, FlatType.MEDIUM).apply { text = al.headline; maxLines = 3; ellipsize = TextUtils.TruncateAt.END }, lp(dp(6f)))
            al.expires?.let { box.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply {
                text = a.getString(R.string.weather_alert_expires, fmt.format(Instant.ofEpochMilli(it).atOffset(zone)))
            }, lp(dp(6f))) }
            alertsBody.addView(box, lp(dp(if (alertsBody.childCount == 0) 4f else 12f)))
        }
        val window = data?.let { JuiceArt.rainWindow(it.detail?.hourly.orEmpty(), now) }
        if (data != null && window != null) {
            val box = cardBox().apply { tag = "weather_juice_rain_card"; isClickable = true; setOnClickListener { a.openWeek() } }
            val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(JuiceColors.TEAL) } },
                LinearLayout.LayoutParams(dp(10f), dp(10f)).apply { marginEnd = dp(10f) })
            head.addView(f.text(19f, FlatType.BOLD).apply { text = a.getString(if (window.snow) R.string.weather_juice_snow_title else R.string.weather_juice_rain_title) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(f.text(22f, FlatType.BOLD, dim = true).apply { text = "›" })
            box.addView(head)
            box.addView(f.text(15f, FlatType.MEDIUM).apply { text = rainWords(data, window, now) + " · " + (readings.rainNote(data, now, dryToo = false, falling = true) ?: "") }, lp(dp(6f)))
            alertsBody.addView(box, lp(dp(if (alertsBody.childCount == 0) 4f else 12f)))
        }
        if (alerts.isEmpty()) alertsBody.addView(f.text(16f, FlatType.MEDIUM, dim = true).apply {
            text = a.getString(R.string.weather_juice_no_alerts); tag = "weather_juice_no_alerts"
        }, lp(dp(if (alertsBody.childCount == 0) 8f else 18f)))
    }

    /** One alert in full: the same as the living scene's alert screen, in a card. */
    private fun showAlert(data: WeatherData, al: WeatherAlert) {
        alertBody.removeAllViews()
        val zone = zone(data)
        val fmt = DateTimeFormatter.ofPattern(
            if (android.text.format.DateFormat.is24HourFormat(a)) "EEE HH:mm" else "EEE h:mm${WeatherFormat.NBSP}a", a.resources.configuration.locales[0])
        fun at(ms: Long?) = ms?.let { fmt.format(Instant.ofEpochMilli(it).atOffset(zone)) }
        val box = cardBox(18f)
        box.addView(f.text(13f, FlatType.BOLD).apply { text = NwsAlerts.pill(al); setTextColor(JuiceColors.ORANGE); letterSpacing = 0.06f; tag = "alert_pill" })
        box.addView(f.text(26f, FlatType.BOLD).apply { text = al.event; tag = "alert_event" }, lp(dp(6f)))
        if (al.headline.isNotBlank()) box.addView(f.text(16f, FlatType.BOLD).apply { text = al.headline; tag = "alert_headline" }, lp(dp(6f)))
        val whenText = listOfNotNull(at(al.effective)?.let { a.getString(R.string.weather_alert_effective, it) },
            at(al.expires)?.let { a.getString(R.string.weather_alert_expires, it) }).joinToString("  ·  ")
        if (whenText.isNotBlank()) box.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply { text = whenText; tag = "alert_times" }, lp(dp(6f)))
        if (al.description.isNotBlank()) box.addView(f.text(15f, FlatType.MEDIUM).apply { text = al.description; setLineSpacing(0f, 1.15f); tag = "alert_description" }, lp(dp(12f)))
        if (al.instruction.isNotBlank()) {
            box.addView(f.text(14f, FlatType.BOLD).apply { text = a.getString(R.string.weather_alert_what_to_do) }, lp(dp(14f)))
            box.addView(f.text(15f, FlatType.MEDIUM).apply { text = al.instruction; setLineSpacing(0f, 1.15f); tag = "alert_instruction" }, lp(dp(4f)))
        }
        if (al.sender.isNotBlank()) box.addView(f.text(13f, FlatType.MEDIUM, dim = true).apply { text = al.sender }, lp(dp(12f)))
        alertBody.addView(box, lp(dp(4f)))
        a.screens.push(alertPage)
    }

    override fun renderAlerts(data: WeatherData, now: Long): Boolean {
        renderAlertsList(a.lastState(), now)
        return true
    }

    override fun closesWithoutAlerts(top: View): Boolean = top === alertPage

    // ------------------------------------------------------------------ cities and style

    override fun renderPlaces() = citiesView.render()

    /** The Style tab: every style, the one showing marked; picking one changes every screen. */
    private fun renderStyle() {
        styleBody.removeAllViews()
        styleBody.addView(f.text(15f, FlatType.MEDIUM, dim = true).apply { text = a.getString(R.string.weather_juice_style_desc) }, lp())
        val list = cardBox(6f)
        val showing = a.searchlight.prefs.weatherHero
        HeroStyle.entries.forEachIndexed { i, st ->
            val on = HeroStyle.of(showing) == st
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(64f)
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                isClickable = true
                tag = "weather_juice_style_${st.key}"
                setOnClickListener {
                    if (HeroStyle.of(a.searchlight.prefs.weatherHero) == st) return@setOnClickListener
                    a.searchlight.prefs.weatherHero = st.key
                    a.screens.clear()
                    a.applyFrontPage()
                    a.render()
                }
            }
            row.addView(View(a).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (on) setColor(skin.ink) else setStroke(dp(2f), skin.inkDim)
                }
            }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(14f) })
            val col = column()
            col.addView(f.text(18f, FlatType.BOLD).apply { text = a.getString(st.title) })
            st.sub?.let { col.addView(f.text(14f, FlatType.MEDIUM, dim = true).apply { text = a.getString(it) }) }
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(row, lp())
            if (i < HeroStyle.entries.size - 1) list.addRule(JuiceColors.HAIRLINE, 1f)
        }
        styleBody.addView(list, lp(dp(14f)))
    }

    // ------------------------------------------------------------------ keeping current

    override fun renderTop(top: View, state: WeatherRepository.State, c: SceneConditions, now: Long): Boolean = when (top) {
        forecastPage -> { renderForecast(state, c, now); true }
        conditionsPage -> { renderConditions(state, c, now); true }
        alertsPage -> { renderAlertsList(state, now); true }
        else -> false
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY_MS = 24 * HOUR
    }
}
