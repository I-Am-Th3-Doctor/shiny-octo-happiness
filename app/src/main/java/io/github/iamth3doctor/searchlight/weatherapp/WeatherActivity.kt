package io.github.iamth3doctor.searchlight.weatherapp

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.FrostedDrawable
import io.github.iamth3doctor.searchlight.ui.Type
import io.github.iamth3doctor.searchlight.ui.color
import io.github.iamth3doctor.searchlight.ui.edgeToEdge
import io.github.iamth3doctor.searchlight.ui.isLightTheme
import io.github.iamth3doctor.searchlight.ui.padForSystemBars
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.type
import io.github.iamth3doctor.searchlight.weather.DayBar
import io.github.iamth3doctor.searchlight.weather.GestaltArt
import io.github.iamth3doctor.searchlight.weather.HeroReadings
import io.github.iamth3doctor.searchlight.weather.WeatherSkin
import io.github.iamth3doctor.searchlight.weather.NwsAlerts
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.SceneSound
import io.github.iamth3doctor.searchlight.weather.WeatherCodes
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherRepository
import io.github.iamth3doctor.searchlight.weather.WeatherText
import kotlin.math.roundToInt

/**
 * The weather, as a place: a full-screen living scene of the conditions (sky, sun or moon, clouds,
 * rain, snow, lightning, fog, birds, all moving with the wind), the temperature as a giant number,
 * the day along the bottom to scrub through like a timelapse. Drag the bar, or the number itself,
 * and the scene, number, condition and sound all follow the hour. Tap the scene for the quick
 * numbers over it; swipe up for the 7 days, and again for the details; the precipitation opens the full details; the place
 * name opens locations.
 *
 * Every other view (7 days, details, an alert, locations) is a screen of its own, opaque, that
 * replaces the scene rather than floating over it: one goes out completely before the next comes in.
 */
class WeatherActivity : Activity() {

    private val repo: WeatherRepository get() = searchlight.weather

    lateinit var scene: WeatherSceneView
        private set
    lateinit var bar: DayBarView
        private set
    lateinit var panel: WeatherDataPanel
        private set
    lateinit var muteButton: ImageView
        private set
    lateinit var offlineGlyph: ImageView
        private set
    /** The top-left button: a small cloud; one tap opens the data screen ([openDetails]). */
    lateinit var menuButton: ImageView
        private set
    lateinit var hero: HeroTempView
        private set
    /** The hero: the big number in the scene, the callouts round it, the condition and timeline under. */
    lateinit var heroBox: HeroLayout
        private set
    lateinit var heroCondition: TextView
        private set
    /** The callouts' leader lines, over the scene. */
    lateinit var leaders: LeaderLinesView
        private set
    lateinit var alertPill: TextView
        private set
    lateinit var placeButton: TextView
        private set
    lateinit var weekHandle: View
        private set
    lateinit var scrim: View
        private set
    lateinit var quick: QuickDataView
        private set
    lateinit var week: WeekView
        private set
    lateinit var places: PlacesView
        private set

    /** The scene and everything on it (the "hero" screen). */
    lateinit var heroScreen: SwipeFrame
        private set
    /** The living scene's top-to-bottom column (hidden while the Gestalt front page shows). */
    private lateinit var heroColumn: LinearLayout
    /** The look chosen under Locations > Style: the living scene (the default) or a flat skin. */
    val style: HeroStyle get() = HeroStyle.of(searchlight.prefs.weatherHero)
    /** A flat style's front page (null: none built; built when a flat style is first chosen). */
    var gestalt: GestaltHeroView? = null
        private set
    /** A flat style's other screens: forecast, conditions, alerts, locations. */
    var flat: GestaltScreens? = null
        private set
    /** A flat style is the one showing: every screen is its. */
    val gestaltShown: Boolean get() = style.skin != null
    private var root: FrameLayout? = null
    /** What the Gestalt page's dial shows. */
    var dial: GestaltArt.Dial
        get() = GestaltArt.Dial.of(searchlight.prefs.weatherDial)
        set(value) { searchlight.prefs.weatherDial = value.key }
    lateinit var weekScreen: SwipeFrame
        private set
    lateinit var dataScreen: SwipeFrame
        private set
    lateinit var alertScreen: SwipeFrame
        private set
    lateinit var placesScreen: SwipeFrame
        private set
    lateinit var screens: ScreenStack
        private set

    /**
     * The data screen's living scene, behind its numbers (dimmed by [dataScrim]): the weather now, an
     * hour dragged to across the screen, or a held 7 DAYS row's day playing full-screen. No bar or
     * readout over it: the scene and the big number show the hour.
     */
    lateinit var detailLapse: DayLapseWindow
        private set
    lateinit var dataScrim: View
        private set

    /** The data screen's night sky (the night theme's backdrop: stars and tonight's moon). */
    lateinit var dataNightSky: NightSkyView
        private set
    /** The data screen's back arrow. */
    private lateinit var dataBack: ImageView
    private var lastBack: ImageView? = null

    /** The details are in their night theme (sunset to sunrise), or fading into it. */
    var detailsNight = false
        private set
    /** Tests: force the details' theme (true night, false day); null: by the sun. */
    var nightOverride: Boolean? = null
    /** The fade between the day and night themes, while it runs. */
    private var themeFade: android.animation.ValueAnimator? = null
    /** Whether the fade between themes is under way (tests). */
    val themeFading: Boolean get() = themeFade != null

    /** The 7 days are in their night theme (sunset to sunrise), or fading into it. */
    var weekNight = false
        private set
    /** The fade between the 7 days' day and night themes, while it runs. */
    private var weekFade: android.animation.ValueAnimator? = null
    /** Whether the 7 days' fade between themes is under way (tests). */
    val weekFading: Boolean get() = weekFade != null
    /** The 7 days' header: its title, back arrow and "Details" (they follow the theme). */
    private lateinit var weekTitle: TextView
    private lateinit var weekBack: ImageView
    private lateinit var weekDetails: TextView
    /** The 7 days' stars and tonight's moon, over their scene at night. */
    lateinit var weekNightSky: NightSkyView
        private set
    /** The hour swiped to on the 7 days' scene; null: now. */
    var weekScrubTime: Long? = null
        private set
    private var weekScrubBase = DayBar.BEFORE_HOURS
    /** The hour dragged to on the data screen's scene; null: now. */
    var detailScrubTime: Long? = null
        private set
    /** Whether a finger is dragging the data screen's scene through the hours. */
    val detailScrubbing: Boolean get() = ::dataScreen.isInitialized && dataScreen.draggingX
    private var detailScrubBase = DayBar.BEFORE_HOURS
    private val HOUR_MS = 3_600_000L
    lateinit var dataScroll: ScrollView
        private set
    private var lastScroll: TopScrollView? = null
    lateinit var weekScroll: TopScrollView

    private lateinit var quickScroll: ScrollView
    private lateinit var alertList: LinearLayout
    private lateinit var dataTitle: TextView

    /** The data screen's header: when the reading was fetched, and a note when a refresh asked for failed. */
    lateinit var dataUpdated: TextView
    lateinit var refreshNote: TextView

    /** The data screen's refresh button: its arrow, or a spinner while a refresh asked for runs. */
    lateinit var refreshButton: FrameLayout
    lateinit var refreshIcon: ImageView
    lateinit var refreshSpinner: SpinnerView

    /** The hero's refresh button (the same as the data screen's), and its note under the top row. */
    lateinit var heroRefresh: RefreshChip
    lateinit var heroRefreshNote: TextView
    /** The running tapped refresh was asked for on the hero: it answers there. */
    private var refreshFromHero = false
    private val hideHeroNote = Runnable { heroRefreshNote.visibility = View.GONE }

    /** The reading when the refresh button was tapped; null when no tapped refresh is running. */
    private var refreshFrom: WeatherRepository.State? = null
    val manualRefreshing: Boolean get() = refreshFrom != null

    val sound = WeatherSound()

    /** Now, in ms (tests may pin it). */
    var clock: () -> Long = System::currentTimeMillis

    /** The previewed time, or null: live. */
    val scrubTime: Long? get() = bar.scrubTime

    val quickShown: Boolean get() = quickScroll.visibility == View.VISIBLE
    val dataShown: Boolean get() = screens.top === dataScreen
    val weekShown: Boolean get() = screens.top === weekScreen
    val alertShown: Boolean get() = screens.top === alertScreen
    val placesShown: Boolean get() = screens.top === placesScreen

    private val main = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { render() }
    private val tick = object : Runnable {
        override fun run() {
            // Live, the sun and moon move on; scrubbed, nothing changes.
            if (bar.scrubTime == null) render()
            main.postDelayed(this, TICK_MS)
        }
    }

    /** The look: Frost, monochrome frosted glass (the only one). */
    val skin: WeatherSkin = WeatherSkin.DEFAULT
    private val skinned get() = true
    private var light = false
    private val fg get() = if (skinned) skin.ink else if (light) 0xFF1C1C21.toInt() else 0xFFFFFFFF.toInt()
    private val dim get() = if (skinned) skin.inkDim else if (light) 0xA61C1C21.toInt() else color(R.color.on_surface_dim)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        light = skin.light
        edgeToEdge(lightBackground = false)

        val root = FrameLayout(this)
        this.root = root
        heroScreen = buildHero()
        root.addView(heroScreen, match())

        // The other screens: each opaque, each on its own. The details sit over a living scene, so they're always light-on-dark.
        panel = WeatherDataPanel(this, light = true).apply { clock = { this@WeatherActivity.clock() } }
        panel.precip.onScrub = { t -> if (t == null) bar.goLive() else bar.scrubTo(t) }
        panel.precip.onPicked = { armIdle() }
        // Tapping a day in the 7 DAYS (or backing out of it) is a touch: the count to now starts over.
        panel.onDayChanged = { armIdle() }
        detailLapse = DayLapseWindow(this, card = false).apply {
            preview.tag = "weather_data_scene"
            // The details' own big number and condition play along with the day.
            onFrame = { c, r -> panel.showMoment(c.tempC, WeatherCodes.describe(r.code)) }
        }
        dataTitle = title("")
        dataScreen = screen(dataHeader(), buildRefreshButton(), panel.body, "weather_screen_data", backdrop = detailLapse)
        dataScroll = lastScroll!!
        dataBack = lastBack!!
        // Drag sideways across the data screen: the scene behind goes through the hours (the hourly
        // strip and the precip card keep their own sideways drags).
        dataScreen.canDragXAt = { x, y ->
            detailScrubBase = detailScrubHour()
            detailLapse.day == null && !overOwnDrag(dataScreen, x, y)
        }
        dataScreen.onDragX = { dx -> scrubDetails(dx) }
        dataScreen.onDragXEnd = { armIdle() }

        week = WeekView(this, light).apply {
            clock = { this@WeatherActivity.clock() }
            // A day played and let go: the scene is back on now.
            onSettled = { weekScrubTime = null; armIdle() }
            // Tap a day: the details, with that day open in them.
            onDayTapped = { i -> openDay(i) }
        }
        val details = TextView(this).apply {
            type(Type.BODY)
            typeface = Typeface.create(typeface, 700, false)
            setTextColor(fg)
            text = getString(R.string.weather_details)
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_s)
            setPadding(p, p, p, p)
            tag = "weather_week_details"
            setOnClickListener { openDetails() }
        }
        weekDetails = details
        weekTitle = title(getString(R.string.weather_week_title))
        weekScreen = screen(weekTitle, details, week.root, "weather_screen_week")
        weekBack = lastBack!!
        // The weather now fills the whole page, edge to edge, behind the list's frosted glass.
        weekScreen.background = GradientDrawable().apply { setColor(0xFF000000.toInt()) }
        week.preview.tag = "weather_week_scene"
        weekScreen.addView(week.preview, 0, match())
        // At night, stars and tonight's moon over it, large and clear (its own small moon left out).
        weekNightSky = NightSkyView(this).apply { clearSky = true; tag = "weather_week_night_sky" }
        weekScreen.addView(weekNightSky, 1, match())
        // Swipe sideways across it: the scene (and the readout over it) goes through the hours.
        weekScreen.canDragXAt = { _, _ ->
            weekScrubBase = weekScrubHour()
            week.previewDay == null
        }
        weekScreen.onDragX = { dx -> scrubWeek(dx) }
        weekScreen.onDragXEnd = { armIdle() }
        // One vertical stack: hero, swipe up to the 7 days, swipe up again (once the list is at its
        // bottom) to the details; swipe down steps back the same way.
        weekScroll = lastScroll!!
        weekScroll.leaveUpAtBottom = true
        weekScreen.onSwipeUp = { openDetails() }
        weekScreen.canSwipeUp = { !weekScroll.canScrollVertically(1) && week.previewDay == null }

        alertList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        alertScreen = screen(title(getString(R.string.weather_alert_title)), null, alertList, "weather_screen_alert")

        places = PlacesView(this, light, repo).apply {
            onPicked = { screens.pop(); render() }
            frontPage = { searchlight.prefs.weatherHero }
            onFrontPage = { key -> searchlight.prefs.weatherHero = key; applyFrontPage(); render() }
        }
        placesScreen = screen(title(getString(R.string.weather_places_title)), null, places.root, "weather_screen_places")


        for (s in listOf(weekScreen, dataScreen, alertScreen, placesScreen)) {
            s.visibility = View.GONE
            root.addView(s, match())
        }
        screens = ScreenStack(heroScreen) { onScreen(it) }
        applyFrontPage()

        setContentView(root)
        current = this
        updateSoundButton()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        render()
        // Opened from the widget's alert glyph: straight to the alert.
        if (intent.getBooleanExtra(EXTRA_ALERT, false)) showAlerts()
    }

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    // ------------------------------------------------------------------ the hero screen

    private fun buildHero(): SwipeFrame {
        val frame = SwipeFrame(this).apply { tag = "weather_screen_hero" }
        // The scene, realistic: soft clouds, real sunlight, natural color; a few clouds drift in front of the number.
        scene = WeatherSceneView(this, mini = false).apply {
            renderer.cartoon = false
            setOnClickListener { toggleQuick() }
            renderer.onStrike = { main.post { onStrike() } }
        }
        frame.addView(scene, match())
        // Under the quick numbers, the scene dims.
        scrim = View(this).apply { setBackgroundColor(FROSTED_VEIL); visibility = View.GONE }
        frame.addView(scrim, match())
        // The callouts' leader lines: over the scene, under everything on it.
        leaders = LeaderLinesView(this, scene).apply { skin = this@WeatherActivity.skin; tag = "weather_hero_leaders" }
        frame.addView(leaders, match())

        // Top to bottom, never overlapping: the top row, an alert, the hero (or the quick numbers), "7 days", the day.
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val m = px(R.dimen.space_m)
        column.setPadding(m, m, m, m)
        val button = px(R.dimen.size_cal_chevron) + px(R.dimen.space_xs)

        val top = FrameLayout(this)
        val topLeft = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        menuButton = ImageView(this).apply {
            background = chip()
            setImageResource(R.drawable.ic_cloud)
            val p = px(R.dimen.space_s) + px(R.dimen.space_xs) / 2
            setPadding(p, p, p, p)
            contentDescription = getString(R.string.weather_more_desc)
            tag = "weather_menu_button"
            setOnClickListener { openDetails() }
        }
        topLeft.addView(menuButton, LinearLayout.LayoutParams(button, button))
        offlineGlyph = ImageView(this).apply {
            setImageResource(R.drawable.ic_cloud_off)
            alpha = 0.8f
            contentDescription = getString(R.string.weather_offline_desc)
            visibility = View.GONE
        }
        val g = px(R.dimen.space_m) + px(R.dimen.space_xs)
        topLeft.addView(offlineGlyph, LinearLayout.LayoutParams(g, g).apply { marginStart = px(R.dimen.space_s) })
        top.addView(topLeft, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, button, Gravity.START or Gravity.CENTER_VERTICAL))
        placeButton = TextView(this).apply {
            type(Type.BODY)
            typeface = Typeface.create(typeface, 700, false)
            setTextColor(fg)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_s)
            setPadding(p * 2, 0, p * 2, 0)
            background = GradientDrawable().apply { cornerRadius = 999f; setColor(glass()) }
            tag = "weather_place_button"
            setOnClickListener { openPlaces() }
        }
        val side = button * 2 + px(R.dimen.space_s)
        top.addView(placeButton, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, button, Gravity.CENTER)
            .apply { leftMargin = side; rightMargin = side })
        muteButton = ImageView(this).apply {
            background = chip()
            val p = px(R.dimen.space_s) + px(R.dimen.space_xs) / 2
            setPadding(p, p, p, p)
            setOnClickListener { toggleSound() }
        }
        top.addView(muteButton, FrameLayout.LayoutParams(button, button, Gravity.END or Gravity.CENTER_VERTICAL))
        // Refresh, by the sound button: the data screen's button, here too.
        heroRefresh = refreshChip("weather_hero_refresh", px(R.dimen.space_s) + px(R.dimen.space_xs) / 2, button) { refreshNow(fromHero = true) }
        top.addView(heroRefresh.button, FrameLayout.LayoutParams(button, button, Gravity.END or Gravity.CENTER_VERTICAL)
            .apply { marginEnd = button + px(R.dimen.space_s) })
        column.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, button))
        // What the hero's refresh came to: the new time for a moment, or that the last data stays.
        heroRefreshNote = TextView(this).apply {
            type(Type.CAPTION)
            setTextColor(fg)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_s)
            setPadding(p * 2, p / 2, p * 2, p / 2)
            background = GradientDrawable().apply { cornerRadius = 999f; setColor(glass()) }
            visibility = View.GONE
            tag = "weather_hero_refresh_note"
        }
        column.addView(heroRefreshNote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(R.dimen.space_s) })

        // A severe-weather alert, when there is one: a bold pill on its own row.
        alertPill = TextView(this).apply {
            type(Type.BODY)
            typeface = Typeface.create(typeface, 700, false)
            letterSpacing = 0.08f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_s)
            setPadding(p * 2, p, p * 2, p)
            setTextColor(if (skinned) skin.onAccent else if (light) 0xFFFFFFFF.toInt() else color(R.color.on_gold))
            background = GradientDrawable().apply { cornerRadius = 999f; setColor(if (skinned) skin.accent else color(if (light) R.color.accent else R.color.gold)) }
            elevation = px(R.dimen.space_xs).toFloat()
            visibility = View.GONE
            setOnClickListener { showAlerts() }
        }
        column.addView(alertPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, button)
            .apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(R.dimen.space_s) })

        val middle = FrameLayout(this)
        // The hero: the temperature, oversized and dimensional, inside the scene; the callouts round it;
        // the condition in words and the next hours at the bottom.
        hero = HeroTempView(this).apply {
            stepPx = { (bar.width / DayBar.HOURS.toFloat()).coerceAtLeast(18 * resources.displayMetrics.density) }
            onScrubStart = { dragBase = bar.scrubHour ?: DayBar.BEFORE_HOURS }
            onScrubSteps = { steps -> bar.scrubToHour((dragBase + steps).coerceIn(0, DayBar.HOURS)) }
            setOnClickListener { toggleQuick() }
        }
        heroBox = HeroLayout(this, hero, HeroLayout.frontFor(this, scene)).apply {
            tag = "weather_hero"
            style(skin)
        }
        heroCondition = heroBox.condition
        leaders.callouts = heroBox.callouts
        leaders.number = hero
        leaders.floor = heroBox.condition
        // The leader lines follow the scene (the sun moves, the clouds drift) frame by frame.
        val redrawFront = scene.frontRedraw
        scene.frontRedraw = { redrawFront?.invoke(); leaders.invalidate() }
        middle.addView(heroBox, match())

        // The quick numbers: in the hero's place (never over it), over the dimmed scene. Tap to put them away.
        quick = QuickDataView(this).apply { onMore = { openDetails() } }
        quickScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            visibility = View.GONE
            addView(quick.root)
            quick.root.setOnClickListener { toggleQuick() }
        }
        middle.addView(quickScroll, match())
        column.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = px(R.dimen.space_s) })

        // "7 days" (or swipe up), just over the day.
        val handleInk = if (skinned) skin.ink else 0xFFFFFFFF.toInt()
        weekHandle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_xs)
            setPadding(p * 3, p, p * 3, p)
            contentDescription = getString(R.string.weather_week_open_desc)
            tag = "weather_week_handle"
            background = GradientDrawable().apply { cornerRadius = 999f; setColor(glass()) }
            addView(ImageView(this@WeatherActivity).apply { setImageResource(R.drawable.ic_arrow_up); setColorFilter(handleInk) },
                LinearLayout.LayoutParams(px(R.dimen.space_m), px(R.dimen.space_m)))
            addView(TextView(this@WeatherActivity).apply {
                type(Type.CAPTION)
                typeface = Typeface.create(typeface, 700, false)
                letterSpacing = 0.08f
                setTextColor(handleInk)
                if (!skin.light) setShadowLayer(pxF(R.dimen.glass_text_shadow), 0f, 1f, 0x99000000.toInt())
                text = getString(R.string.weather_week_open).uppercase()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(R.dimen.space_xs) })
            setOnClickListener { openWeek() }
        }
        column.addView(weekHandle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = px(R.dimen.space_xs) })

        bar = DayBarView(this).apply {
            this.light = this@WeatherActivity.light
            if (skinned) this.skin = this@WeatherActivity.skin
            background = FrostedDrawable(this, pxF(R.dimen.radius_card) / 1.5f, glass(), glass(),
                glassBorder(), pxF(R.dimen.stroke_glass), wallpaper = false)
            onScrub = {
                render()
                if (!returning) armIdle()
            }
        }
        column.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(R.dimen.size_weather_bar)))
        frame.addView(column, match())
        column.padForSystemBars()
        heroColumn = column


        frame.onSwipeUp = { openWeek() }
        frame.canSwipeUp = { !quickShown || !quickScroll.canScrollVertically(1) }
        return frame
    }

    private var dragBase = DayBar.BEFORE_HOURS

    /** The front page chosen: the living scene and all on it, or the Gestalt page in its place. */
    fun applyFrontPage() {
        val skin = style.skin
        if (skin != null) ensureFlat(skin)
        val g = skin != null
        if (g && quickShown) setQuick(false)
        gestalt?.visibility = if (g) View.VISIBLE else View.GONE
        for (v in listOf(scene, leaders, heroColumn)) v.visibility = if (g) View.GONE else View.VISIBLE
        if (g) scrim.visibility = View.GONE
    }

    /** The flat style's screens, when a flat style is the one showing (null: the living scene's). */
    private val flatOn: GestaltScreens? get() = flat?.takeIf { gestaltShown }

    /** Builds [skin]'s front page and screens (once per skin; another skin replaces them). */
    private fun ensureFlat(skin: FlatSkin) {
        if (flat?.skin == skin) return
        val root = root ?: return
        gestalt?.let { heroScreen.removeView(it) }
        flat?.let { old -> for (v in listOf(old.forecastScreen, old.conditionsScreen, old.alertScreen, old.placesScreen)) root.removeView(v) }
        val hero = GestaltHeroView(this, skin).apply {
            onTab = { t -> flatTab(t) }
            onSearch = { openPlaces() }
            onDetails = { openDetails() }
            onAlert = { showAlerts() }
        }
        heroScreen.addView(hero, match())
        hero.padForSystemBars()
        gestalt = hero
        val fs = GestaltScreens(this, skin, repo) { back() }.apply {
            onTab = { t -> flatTab(t) }
            onSearch = { openPlaces() }
            onRefresh = { refreshNow() }
            places.frontPage = { searchlight.prefs.weatherHero }
            places.onFrontPage = { key -> searchlight.prefs.weatherHero = key; applyFrontPage(); render() }
            places.onPicked = { this@WeatherActivity.screens.pop(); render() }
        }
        for (v in listOf(fs.forecastScreen, fs.conditionsScreen, fs.alertScreen, fs.placesScreen)) {
            v.visibility = View.GONE
            root.addView(v, match())
        }
        flat = fs
    }

    /** A flat style's tab: Today (the front page), Forecast, or Dials (the next dial, on the front page). */
    private fun flatTab(t: GestaltHeroView.Tab) {
        val hero = gestalt ?: return
        when (t) {
            GestaltHeroView.Tab.TODAY -> { screens.clear(); hero.tab = GestaltHeroView.Tab.TODAY }
            GestaltHeroView.Tab.FORECAST -> openWeek()
            GestaltHeroView.Tab.DIALS -> {
                screens.clear()
                // Each tap: the next dial.
                dial = dial.next()
                hero.tab = GestaltHeroView.Tab.DIALS
                render()
            }
        }
    }

    private var flatRendered: WeatherRepository.State? = null

    /** The flat style's screen on top, kept current: a new reading redraws it. */
    private fun renderFlatScreens(state: WeatherRepository.State, c: SceneConditions, now: Long) {
        val f = flat ?: return
        if (state === flatRendered) return
        when (screens.top) {
            f.forecastScreen -> f.renderForecast(state, c, now)
            f.conditionsScreen -> f.renderConditions(state, c, now)
            else -> return
        }
        flatRendered = state
    }

    /** The Gestalt page for the moment showing. */
    private fun renderGestalt(data: WeatherData?, c: SceneConditions, place: String, now: Long) {
        val gestalt = gestalt ?: return
        val detail = data?.detail
        val off = detail?.utcOffsetSec ?: 0
        val zone = java.time.ZoneOffset.ofTotalSeconds(off)
        val tf = WeatherFormat.time(this)
        val hf = WeatherFormat.hour(this)
        fun at(ms: Long) = tf.format(java.time.Instant.ofEpochMilli(ms).atOffset(zone))
        val dayMs = 86_400_000L
        val today = Math.floorDiv(c.timeMs + off * 1000L, dayMs)
        val days = detail?.daily.orEmpty()
        val todayI = days.indexOfFirst { Math.floorDiv(it.date + off * 1000L, dayMs) == today }
        val day = days.getOrNull(todayI)
        val hi = day?.highC ?: data?.highC
        val lo = day?.lowC ?: data?.lowC
        val d = dial
        var angle: Double? = null
        var fill: Double? = null
        val caption: String
        when (d) {
            GestaltArt.Dial.WIND -> {
                val mph = Math.round(c.windMph)
                if (data != null && mph >= 1) {
                    angle = GestaltArt.windAngle(c.windFromDeg)
                    caption = getString(R.string.weather_gestalt_dial_wind, "$mph mph ${WeatherText.compass(c.windFromDeg)}")
                } else caption = getString(R.string.weather_gestalt_dial_wind, if (data != null) "calm" else "—")
            }
            GestaltArt.Dial.SUN -> {
                val rise = day?.sunrise
                val set = day?.sunset
                if (rise != null && set != null) {
                    val next = days.getOrNull(todayI + 1)?.sunrise
                    angle = GestaltArt.sunAngle(c.timeMs, rise, set, next)
                    caption = when {
                        c.timeMs < rise -> getString(R.string.weather_gestalt_dial_sun_rise, at(rise))
                        c.timeMs <= set -> getString(R.string.weather_gestalt_dial_sun_set, at(set))
                        next != null -> getString(R.string.weather_gestalt_dial_sun_rise, at(next))
                        else -> getString(R.string.weather_gestalt_dial_sun_set, at(set))
                    }
                } else caption = getString(R.string.weather_gestalt_dial_none, getString(R.string.weather_gestalt_dial_sun))
            }
            GestaltArt.Dial.HUMIDITY -> {
                val pct = detail?.humidity
                if (pct != null) {
                    angle = GestaltArt.humidityAngle(pct)
                    fill = angle
                    caption = getString(R.string.weather_gestalt_dial_humidity, pct)
                } else caption = getString(R.string.weather_gestalt_dial_none, getString(R.string.weather_gestalt_dial_humidity_name))
            }
        }
        val bars = if (data != null) GestaltArt.strip(detail?.hourly.orEmpty(), c.timeMs, c.tempC, off) else emptyList()
        val labels = GestaltHeroView.labelsFor(bars, getString(R.string.weather_gestalt_now)) {
            hf.format(java.time.Instant.ofEpochMilli(it).atOffset(zone))
        }
        val alerts = NwsAlerts.active(data?.alerts, now)
        // Under the temperature: feels like and the pressure; when rain is coming.
        val feels = if (data == null) null else if (c.live) detail?.feelsLikeC?.let { "${WeatherText.f(it)}°" } ?: "${HeroReadings.approxFeelsF(c)}°"
            else "${HeroReadings.approxFeelsF(c)}°"
        val pressure = detail?.pressureHpa?.let { WeatherText.pressure(it) }
        val details = feels?.let { fl -> if (pressure != null) getString(R.string.weather_gestalt_details, fl, pressure) else getString(R.string.weather_widget_feels, fl) }
        gestalt.show(GestaltHeroView.Model(
            details = details,
            rain = data?.let { flat?.rainNote(it, now, dryToo = false) },
            city = place,
            condition = if (data != null) WeatherCodes.describe(c.code) else getString(R.string.weather_loading),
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

    private fun glass() = if (skinned) skin.glass else color(if (light) R.color.settings_glass_light else R.color.settings_glass_dark)

    private fun glassBorder() = if (skinned) SceneRenderer.withAlpha(skin.ink, 0.18)
        else color(if (light) R.color.settings_glass_border_light else R.color.glass_border)

    private fun chip() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(glass())
        setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), glassBorder())
    }

    // ------------------------------------------------------------------ the other screens

    private fun title(text: String) = TextView(this).apply {
        type(Type.TILE_TITLE)
        typeface = Typeface.create(typeface, 700, false)
        setTextColor(fg)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        this.text = text
    }

    /**
     * A screen of its own: opaque, a header (back, [titleView], [action]), then [content] scrolling under it.
     * With a [backdrop], the content scrolls over its living scene (dimmed), light-on-dark.
     */
    private fun screen(titleView: View, action: View?, content: View, tag: String, backdrop: DayLapseWindow? = null): SwipeFrame {
        val frame = SwipeFrame(this).apply {
            this.tag = tag
            isClickable = true
            background = if (backdrop != null) GradientDrawable().apply { setColor(0xFF000000.toInt()) }
            else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
                color(if (light) R.color.settings_page_light_top else R.color.settings_page_dark_top),
                color(if (light) R.color.settings_page_light_bottom else R.color.settings_page_dark_bottom),
            ))
        }
        val ink = fg
        if (backdrop != null) {
            frame.addView(backdrop.preview, match())
            // Dimmed like the hero's under its quick numbers, so the numbers read over any sky.
            // Frosted over: a white veil, so the dark numbers read over any sky.
            dataScrim = View(this).apply { setBackgroundColor(FROSTED_VEIL); this.tag = "weather_data_scrim" }
            frame.addView(dataScrim, match())
            // At night, the night sky in the veil's place (faded between the two).
            dataNightSky = NightSkyView(this)
            frame.addView(dataNightSky, match())
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val m = px(R.dimen.space_m)
        val button = px(R.dimen.size_cal_chevron) + px(R.dimen.space_xs)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(m - px(R.dimen.space_s), m / 2, m - px(R.dimen.space_s), m / 2)
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_down)
            setColorFilter(ink)
            val p = px(R.dimen.space_s)
            setPadding(p, p, p, p)
            contentDescription = getString(R.string.weather_back)
            this.tag = "weather_screen_back"
            setOnClickListener { back() }
            lastBack = this
        }, LinearLayout.LayoutParams(button, button))
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(R.dimen.space_s) })
        if (action != null) header.addView(action)
        col.addView(header)
        val scroll = TopScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(m, 0, m, m)
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        lastScroll = scroll
        frame.addView(col, match())
        col.padForSystemBars()
        // Swipe down (from the top of the list) to go back.
        frame.onSwipeDown = { back() }
        frame.canSwipeDown = { !scroll.canScrollVertically(-1) }
        return frame
    }

    /** The data screen's title: the place, when it was fetched, and (after a failed refresh) a short note. */
    private fun dataHeader(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(dataTitle)
        dataUpdated = TextView(this).apply {
            type(Type.CAPTION)
            setTextColor(dim)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            tag = "weather_updated"
        }
        col.addView(dataUpdated)
        refreshNote = TextView(this).apply {
            type(Type.CAPTION)
            setTextColor(fg)
            text = getString(R.string.weather_refresh_failed)
            visibility = View.GONE
            tag = "weather_refresh_note"
        }
        col.addView(refreshNote)
        return col
    }

    /** A refresh button: its frosted chip, the arrow, and the spinner that takes the arrow's place. */
    class RefreshChip(val button: FrameLayout, val icon: ImageView, val spinner: SpinnerView)

    /** Round frosted glass like the scene's buttons: the refresh arrow, a spinner in its place while fetching. */
    private fun refreshChip(tag: String, pad: Int, size: Int, onTap: () -> Unit): RefreshChip {
        val button = FrameLayout(this).apply {
            background = chip()
            this.tag = tag
            contentDescription = getString(R.string.weather_refresh)
            setOnClickListener { onTap() }
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh)
            setColorFilter(fg)
            setPadding(pad, pad, pad, pad)
        }
        button.addView(icon, match())
        val spinner = SpinnerView(this).apply {
            color = fg
            visibility = View.GONE
            this.tag = "${tag}_spinner"
        }
        val inner = size - 2 * px(R.dimen.space_s) - px(R.dimen.space_xs)
        button.addView(spinner, FrameLayout.LayoutParams(inner, inner, Gravity.CENTER))
        return RefreshChip(button, icon, spinner)
    }

    private fun buildRefreshButton(): View {
        val size = px(R.dimen.size_cal_chevron) + px(R.dimen.space_xs)
        val c = refreshChip("weather_refresh", px(R.dimen.space_s), size) { refreshNow() }
        refreshButton = c.button
        refreshIcon = c.icon
        refreshSpinner = c.spinner
        return FrameLayout(this).apply {
            addView(refreshButton, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            setPadding(px(R.dimen.space_xs), 0, px(R.dimen.space_xs), 0)
            // At the top, by the place: it stays put when the note shows under the time.
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.TOP }
        }
    }

    /**
     * The refresh button: fetch everything again now (conditions, hours, days, precipitation, alerts).
     * The screen keeps what it shows meanwhile; the automatic refreshes carry on as before.
     */
    fun refreshNow(fromHero: Boolean = false) {
        if (refreshFrom != null) return
        refreshNote.visibility = View.GONE
        main.removeCallbacks(hideHeroNote)
        heroRefreshNote.visibility = View.GONE
        refreshFromHero = fromHero
        // Already fetching on its own: the spinner waits for that answer.
        repo.refresh()
        refreshFrom = repo.state
        showRefreshing(true)
        armIdle()
    }

    /** The spinner in the arrow's place while fetching; the arrow back when the answer lands. */
    private fun showRefreshing(on: Boolean) {
        for (c in listOf(RefreshChip(refreshButton, refreshIcon, refreshSpinner), heroRefresh)) {
            c.button.contentDescription = getString(if (on) R.string.weather_refreshing else R.string.weather_refresh)
            c.spinner.visibility = if (on) View.VISIBLE else View.GONE
            c.icon.visibility = if (on) View.GONE else View.VISIBLE
        }
    }

    /** The header follows the reading: its time, and the tapped refresh's spinner and note. */
    private fun renderRefresh(state: WeatherRepository.State) {
        val data = state.data
        dataUpdated.text = if (data != null) getString(R.string.weather_updated, WeatherFormat.time(this).format(
            java.time.Instant.ofEpochMilli(data.fetchedAt).atZone(java.time.ZoneId.systemDefault()))) else ""
        dataUpdated.visibility = if (data != null) View.VISIBLE else View.GONE
        val from = refreshFrom
        if (from != null && state !== from && !state.loading) {
            // The answer landed: a new reading (and its time), or the last one kept with a note.
            refreshFrom = null
            showRefreshing(false)
            refreshNote.visibility = if (state.problem != null && data != null) View.VISIBLE else View.GONE
            if (refreshFromHero) {
                refreshFromHero = false
                val failed = state.problem != null && data != null
                when {
                    failed -> heroRefreshNote.text = getString(R.string.weather_refresh_failed)
                    data != null -> heroRefreshNote.text = dataUpdated.text
                }
                heroRefreshNote.visibility = if (failed || data != null) View.VISIBLE else View.GONE
                // The new time shows for a moment; the note that the last data stays, until a refresh works.
                if (!failed) main.postDelayed(hideHeroNote, HERO_NOTE_MS)
            }
        } else if (from == null && state.problem == null && !state.loading) {
            refreshNote.visibility = View.GONE
            if (heroRefreshNote.text.toString() == getString(R.string.weather_refresh_failed)) heroRefreshNote.visibility = View.GONE
        }
    }

    /** A screen came in: status bar icons to suit it; anything left playing on the way out stops. */
    private fun onScreen(v: View) {
        // Frosted throughout: light, so the status and navigation bars' icons are dark (on the
        // details' night sky, light icons).
        barsFor(v)
        if (v !== weekScreen) { week.stopPreview(); endWeekScrub() }
        if (v !== dataScreen) { panel.closeDay(animate = false); endDetailScrub() }
        armIdle()
    }

    fun openWeek() {
        if (quickShown) setQuick(false)
        flatOn?.let { f ->
            f.renderForecast(repo.state, conditions(), clock())
            flatRendered = repo.state
            if (screens.top !== f.forecastScreen) screens.push(f.forecastScreen)
            return
        }
        // The theme for now: night from sunset to sunrise, as on the details.
        setWeekNight(detailsNightNow(), animate = false)
        week.haptics = soundOn()
        week.render(repo.state.data)
        weekRendered = repo.state
        screens.push(weekScreen)
    }

    /** The status and navigation bars' icons: dark on the frosted screens, light on the details' night sky. */
    private fun barsFor(v: View) {
        val dark = (v === dataScreen && detailsNight) || (v === weekScreen && weekNight)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    /** Night on the details now: from sunset to sunrise at the place (the sunrise and sunset the forecast gives). */
    fun detailsNightNow(): Boolean {
        nightOverride?.let { return it }
        val data = repo.state.data ?: return false
        return !io.github.iamth3doctor.searchlight.weather.Daylight.isDay(data, clock())
    }

    /**
     * The details' theme, day or [night]: the night sky (stars, tonight's moon) in the frosted
     * veil's place, and every piece of print in moonlight; day, exactly as it was. With [animate],
     * a smooth fade: the sky crossfades, the header's print eases between the two, and the panel
     * dips and comes back in its new colors. Without, straight to it (opening the page).
     */
    fun setDetailsNight(night: Boolean, animate: Boolean) {
        val fade = themeFade
        if (fade != null) { themeFade = null; fade.cancel() }
        val from = dataNightSky.level
        val to = if (night) 1f else 0f
        detailsNight = night
        moonTonight()
        detailLapse.preview.renderer.hideMoon = night
        barsFor(screens.top)
        if (!animate || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            themeLevel(to)
            val changed = panel.night != night
            panel.night = night
            panel.body.alpha = 1f
            // The page already open (sunrise or sunset with no animations): its print redrawn in the new theme.
            if (changed && dataShown) {
                panel.render(repo.state)
                panelState = repo.state
                panel.precip.update(repo.state.data, clock(), bar.scrubTime)
            }
            return
        }
        val needSwap = panel.night != night
        var swapped = !needSwap
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(THEME_FADE_MS)
        anim.interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
        anim.addUpdateListener {
            val f = it.animatedValue as Float
            themeLevel(from + (to - from) * f)
            // The panel's print dips out, changes, and comes back.
            if (needSwap) panel.body.alpha = kotlin.math.abs(1 - 2 * f)
            if (!swapped && f >= 0.5f) {
                swapped = true
                panel.night = night
                if (dataShown) {
                    panel.render(repo.state)
                    panelState = repo.state
                    panel.precip.update(repo.state.data, clock(), bar.scrubTime)
                }
            }
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                if (themeFade !== anim) return
                themeFade = null
                if (panel.night != night) {
                    panel.night = night
                    if (dataShown) { panel.render(repo.state); panelState = repo.state; panel.precip.update(repo.state.data, clock(), bar.scrubTime) }
                }
                panel.body.alpha = 1f
                themeLevel(to)
            }
        })
        themeFade = anim
        anim.start()
    }

    /**
     * The 7 days' theme, day or [night]: by day the scene with dark print on pale frosted glass, as
     * it was; at night the night scene with every piece of print in moonlight on dark frosted glass.
     * With [animate], a smooth fade between the two.
     */
    fun setWeekNight(night: Boolean, animate: Boolean) {
        val fade = weekFade
        if (fade != null) { weekFade = null; fade.cancel() }
        val from = week.level
        val to = if (night) 1f else 0f
        weekNight = night
        moonTonight()
        week.preview.renderer.hideMoon = night
        barsFor(screens.top)
        if (!animate || !android.animation.ValueAnimator.areAnimatorsEnabled()) { weekLevel(to); return }
        val anim = android.animation.ValueAnimator.ofFloat(from, to).setDuration(THEME_FADE_MS)
        anim.interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
        anim.addUpdateListener { weekLevel(it.animatedValue as Float) }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                if (weekFade !== anim) return
                weekFade = null
                weekLevel(to)
            }
        })
        weekFade = anim
        anim.start()
    }

    /** The 7 days between day (0) and night (1): the list, the caption, the header. */
    private fun weekLevel(level: Float) {
        week.level = level
        weekNightSky.level = level
        val ev = android.animation.ArgbEvaluator()
        val ink = ev.evaluate(level, fg, Moonlight.INK) as Int
        // A soft edge under the print, so it reads straight over the scene: pale by day, dark at night.
        val shadow = ev.evaluate(level, 0x8CFFFFFF.toInt(), Moonlight.SHADOW) as Int
        val r = 3 * resources.displayMetrics.density
        for (t in listOf(weekTitle, weekDetails)) { t.setTextColor(ink); t.setShadowLayer(r, 0f, 1f, shadow) }
        weekBack.setColorFilter(ink)
    }

    /** Day [i] from the 7 days: the details, with that day open in their 7 DAYS. */
    fun openDay(i: Int) {
        flatOn?.let { f ->
            // A flat style: the forecast, with that day open in its list.
            f.selectDay(i)
            openWeek()
            return
        }
        week.stopPreview()
        openDetails()
        panel.openDay(i, animate = false)
        armIdle()
    }

    /** The night sky's moon as it is tonight. */
    private fun moonTonight() {
        val t = clock()
        dataNightSky.moonLit = io.github.iamth3doctor.searchlight.weather.Moon.illumination(t)
        dataNightSky.waxing = io.github.iamth3doctor.searchlight.weather.MetricArt.waxing(t)
        if (::weekNightSky.isInitialized) {
            weekNightSky.moonLit = dataNightSky.moonLit
            weekNightSky.waxing = dataNightSky.waxing
        }
    }

    /** The details' backdrop and header between day (0) and night (1). */
    private fun themeLevel(level: Float) {
        dataNightSky.level = level
        dataScrim.alpha = 1f - level
        val ev = android.animation.ArgbEvaluator()
        fun between(day: Int, night: Int) = ev.evaluate(level, day, night) as Int
        val ink = between(fg, Moonlight.INK)
        val inkDim = between(dim, Moonlight.INK_DIM)
        val shadow = if (level > 0f) 3 * resources.displayMetrics.density else 0f
        val shadowColor = SceneRenderer.withAlpha(Moonlight.SHADOW, (Moonlight.SHADOW ushr 24) / 255.0 * level)
        for (t in listOf(dataTitle, refreshNote)) { t.setTextColor(ink); t.setShadowLayer(shadow, 0f, 1f, shadowColor) }
        dataUpdated.setTextColor(inkDim)
        dataUpdated.setShadowLayer(shadow, 0f, 1f, shadowColor)
        dataBack.setColorFilter(ink)
        refreshIcon.setColorFilter(ink)
        refreshSpinner.color = ink
        refreshSpinner.invalidate()
        (refreshButton.background as? GradientDrawable)?.apply {
            setColor(between(glass(), Moonlight.CHIP))
            setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), between(glassBorder(), Moonlight.GLASS_EDGE))
        }
    }

    fun openDetails() {
        if (quickShown) setQuick(false)
        flatOn?.let { f ->
            if (screens.top === f.conditionsScreen) return
            f.renderConditions(repo.state, conditions(), clock())
            flatRendered = repo.state
            screens.push(f.conditionsScreen)
            return
        }
        if (dataShown) return
        // The theme for now: night from sunset to sunrise.
        setDetailsNight(detailsNightNow(), animate = false)
        panel.render(repo.state)
        panelState = repo.state
        panel.precip.update(repo.state.data, clock(), bar.scrubTime)
        dataTitle.text = repo.state.data?.locationName ?: getString(R.string.weather_details_title)
        detailScrubTime = null
        detailLapse.showLive(repo.state.data, clock())
        screens.push(dataScreen)
    }

    fun openPlaces() {
        if (quickShown) setQuick(false)
        flatOn?.let { f ->
            f.places.render()
            if (screens.top !== f.placesScreen) screens.push(f.placesScreen)
            return
        }
        places.render()
        screens.push(placesScreen)
    }

    /** The details open or closed (from the scene). */
    fun toggleData() {
        if (dataShown || (flat != null && screens.top === flat?.conditionsScreen)) back() else openDetails()
    }

    /** Back: out of a day opened in the details' 7 DAYS first, then the quick numbers, then the screen on top, then the weather. */
    fun back() {
        when {
            dataShown && panel.openDay != null -> panel.closeDay()
            screens.depth > 0 -> screens.pop()
            quickShown -> setQuick(false)
            else -> finish()
        }
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onStart() {
        super.onStart()
        repo.addListener(listener)
        render()
        // Opening the screen is a refresh (the last good scene shows meanwhile, and stays offline).
        repo.refresh()
        main.postDelayed(tick, TICK_MS)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        armIdle()
        updateSoundButton()
        if (soundOn()) sound.start()
        render()
    }

    override fun onPause() {
        resumed = false
        disarmIdle()
        bar.cancelSlide()
        sound.stop()
        week.stopPreview()
        super.onPause()
    }

    override fun onStop() {
        repo.removeListener(listener)
        main.removeCallbacks(tick)
        super.onStop()
    }

    override fun onDestroy() {
        week.stop()
        main.removeCallbacks(hideHeroNote)
        if (current === this) current = null
        super.onDestroy()
    }

    @Deprecated("Back closes the screen on top first")
    @Suppress("DEPRECATION")
    override fun onBackPressed() = back()

    // ------------------------------------------------------------------ the scene

    /** What the scene shows: the scrubbed time's forecast, or now. */
    fun conditions(): SceneConditions {
        val data = repo.state.data ?: placeholder()
        val t = bar.scrubTime ?: clock()
        return SceneModel.at(data, t, live = bar.scrubTime == null)
    }

    /** Before any reading: a mild day over Tacoma, so the screen is never blank. */
    private fun placeholder() = WeatherData("Tacoma", 47.25, -122.44, 12.0, 2, true, 14.0, 6.0, clock())

    private var panelState: WeatherRepository.State? = null
    private var weekRendered: WeatherRepository.State? = null

    fun render() {
        if (!::bar.isInitialized || !::screens.isInitialized) return
        val state = repo.state
        val now = clock()
        bar.update(state.data, now, bar.scrubTime)
        val c = conditions()
        scene.conditions = c
        menuButton.setColorFilter(fg)
        offlineGlyph.visibility = if (state.data != null && state.problem == WeatherRepository.Problem.NETWORK) View.VISIBLE else View.GONE
        offlineGlyph.setColorFilter(fg)

        // The sound of the hour showing: rain, wind, crickets at night, or quiet; a little softer while scrubbing.
        val levels = SceneSound.levels(c)
        sound.rain = levels.rain
        sound.wind = levels.wind
        sound.crickets = levels.crickets
        sound.volume = if (bar.scrubTime != null) 0.6f else 1f

        // The hero follows the scene: now, or the hour being played.
        val data = state.data
        hero.number = if (data != null) WeatherText.f(c.tempC).toString() else "--"
        heroCondition.text = (if (data != null) WeatherCodes.describe(c.code) else getString(R.string.weather_loading)).uppercase()
        // Round the number: the callouts (each pointing at what it describes), and under the condition the next hours.
        val zone = java.time.ZoneOffset.ofTotalSeconds(data?.detail?.utcOffsetSec ?: 0)
        val tf = WeatherFormat.time(this)
        val hf = WeatherFormat.hour(this)
        for (callout in HeroReadings.callouts(data, c) { tf.format(java.time.Instant.ofEpochMilli(it).atOffset(zone)) }) {
            heroBox.callouts[callout.key]?.show(callout)
        }
        heroBox.timeline.show(HeroReadings.timeline(data, c), { hf.format(java.time.Instant.ofEpochMilli(it).atOffset(zone)) },
            getString(R.string.weather_bar_now).uppercase())
        leaders.windEast = c.windEastMph
        // The sun and moon's callout across the sky from them.
        scene.renderer.bodyPoint()?.let { heroBox.sunOnLeft = it[0] > scene.width / 2f }
        leaders.invalidate()
        val place = data?.locationName ?: repo.city?.name ?: repo.homeName() ?: getString(R.string.weather_places_home_unknown)
        placeButton.text = "$place  ▾"
        if (gestaltShown) {
            renderGestalt(data, c, place, now)
            renderFlatScreens(state, c, now)
            // No living scene, so none of its sound.
            sound.volume = 0f
        }
        placeButton.contentDescription = getString(R.string.weather_places_desc, place)

        // Alerts: a pill only while one is in effect; nothing at all otherwise.
        val alerts = NwsAlerts.active(data?.alerts, now)
        if (alerts.isEmpty()) {
            alertPill.visibility = View.GONE
            if (alertShown || (flat != null && screens.top === flat?.alertScreen)) screens.pop()
        } else {
            alertPill.visibility = View.VISIBLE
            alertPill.text = NwsAlerts.pill(alerts.first()) + if (alerts.size > 1) "  +${alerts.size - 1}" else ""
            alertPill.contentDescription = getString(R.string.weather_alert_pill_desc, alerts.first().event)
        }

        if (quickShown) quick.render(data, c)
        renderRefresh(state)
        // Sunset or sunrise while the details are open: they fade into the other theme.
        if (dataShown && themeFade == null && detailsNightNow() != detailsNight) setDetailsNight(!detailsNight, animate = true)
        if (dataShown && detailsNight) moonTonight()
        // The details and 7 days rebuild when the reading changes; scrubbing only moves the precip card along.
        if (dataShown && state !== panelState) {
            panel.render(state)
            panelState = state
            dataTitle.text = data?.locationName ?: getString(R.string.weather_details_title)
        }
        if (weekShown && state !== weekRendered) {
            week.render(data)
            weekRendered = state
        }
        // Sunset or sunrise while the 7 days are open: they fade into the other theme.
        if (weekShown && weekFade == null && detailsNightNow() != weekNight) setWeekNight(!weekNight, animate = true)
        if (weekShown && weekNight) moonTonight()
        // The 7 days' window and the details' scene show the weather now (unless a day is playing or an hour swiped to).
        if (weekShown && weekScrubTime == null) week.live()
        if (dataShown && detailScrubTime == null) detailLapse.showLive(data, now)
        panel.precip.update(data, now, bar.scrubTime)
        scene.contentDescription = getString(R.string.weather_scene_desc, "${WeatherText.f(c.tempC)}°F", WeatherCodes.describe(c.code))
    }

    /** Tap on the scene: the quick numbers over the dimmed scene, or back to the scene alone. */
    fun toggleQuick() = setQuick(!quickShown)

    /**
     * Straight to the full numbers over the scene (temperature, feels like, cloud, rain chance, wind,
     * humidity, dew point, UV, visibility, sun, moon), from wherever (the scene's tap toggles them).
     */
    fun openQuick() {
        if (screens.depth > 0) screens.clear()
        // A flat style has no quick numbers over a scene: its conditions screen has them all.
        if (gestaltShown) { openDetails(); return }
        setQuick(true)
    }

    fun setQuick(show: Boolean) {
        if (show == quickShown) return
        if (show) quick.render(repo.state.data, conditions())
        // The quick numbers take the hero's place: never both.
        heroBox.visibility = if (show) View.GONE else View.VISIBLE
        leaders.visibility = if (show) View.GONE else View.VISIBLE
        quickScroll.visibility = if (show) View.VISIBLE else View.GONE
        scrim.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            scrim.alpha = 0f
            scrim.animate().alpha(1f).setDuration(180).start()
        }
    }

    // ------------------------------------------------------------------ alerts

    /** The alerts in effect, in full, on their own screen: event, headline, when, what's happening, what to do. */
    fun showAlerts() {
        val data = repo.state.data ?: return
        val alerts = NwsAlerts.active(data.alerts, clock())
        if (alerts.isEmpty()) return
        if (quickShown) setQuick(false)
        flatOn?.let { f ->
            f.renderAlerts(data, clock())
            if (screens.top !== f.alertScreen) screens.push(f.alertScreen)
            return
        }
        alertList.removeAllViews()
        val accent = fg
        val zone = java.time.ZoneOffset.ofTotalSeconds(data.detail?.utcOffsetSec ?: 0)
        val fmt = java.time.format.DateTimeFormatter.ofPattern(
            if (android.text.format.DateFormat.is24HourFormat(this)) "EEE HH:mm" else "EEE h:mm${WeatherFormat.NBSP}a", resources.configuration.locales[0])
        fun at(ms: Long?) = ms?.let { fmt.format(java.time.Instant.ofEpochMilli(it).atOffset(zone)) }
        fun text(style: Int, color: Int, weight: Int = 400, value: CharSequence) = TextView(this).apply {
            type(style)
            if (weight != 400) typeface = Typeface.create(typeface, weight, false)
            setTextColor(color)
            text = value
            setLineSpacing(0f, 1.15f)
        }
        fun lp(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }
        alerts.forEachIndexed { i, a ->
            val top = if (i == 0) 0 else px(R.dimen.space_l)
            alertList.addView(text(Type.CAPTION, accent, 700, NwsAlerts.pill(a)).apply { letterSpacing = 0.08f; tag = "alert_pill" }, lp(top))
            alertList.addView(text(Type.TILE_TITLE, fg, 700, a.event).apply { tag = "alert_event" }, lp(px(R.dimen.space_xs)))
            if (a.headline.isNotBlank()) alertList.addView(text(Type.BODY, fg, 600, a.headline).apply { tag = "alert_headline" }, lp(px(R.dimen.space_xs)))
            val whenText = listOfNotNull(at(a.effective)?.let { getString(R.string.weather_alert_effective, it) },
                at(a.expires)?.let { getString(R.string.weather_alert_expires, it) }).joinToString("  ·  ")
            if (whenText.isNotBlank()) alertList.addView(text(Type.CAPTION, dim, 600, whenText).apply { tag = "alert_times" }, lp(px(R.dimen.space_xs)))
            if (a.description.isNotBlank()) alertList.addView(text(Type.BODY, fg, value = a.description).apply { tag = "alert_description" }, lp(px(R.dimen.space_s)))
            if (a.instruction.isNotBlank()) {
                alertList.addView(text(Type.CAPTION, accent, 700, getString(R.string.weather_alert_what_to_do).uppercase())
                    .apply { letterSpacing = 0.08f }, lp(px(R.dimen.space_s)))
                alertList.addView(text(Type.BODY, fg, value = a.instruction).apply { tag = "alert_instruction" }, lp(px(R.dimen.space_xs)))
            }
            if (a.sender.isNotBlank()) alertList.addView(text(Type.CAPTION, dim, value = a.sender), lp(px(R.dimen.space_s)))
        }
        screens.push(alertScreen)
    }

    fun hideAlerts() {
        if (alertShown) screens.pop()
    }

    // ------------------------------------------------------------------ the details' scene, dragged through the hours

    /** A sideways drag [dx] on the data screen: the scene behind goes to that hour, the big number with it. */
    private fun scrubDetails(dx: Float) {
        val data = repo.state.data ?: return
        val now = clock()
        val start = DayBar.start(now)
        val step = (dataScreen.width / DayBar.HOURS.toFloat()).coerceAtLeast(18 * resources.displayMetrics.density)
        val hour = (detailScrubBase + (dx / step).roundToInt()).coerceIn(0, DayBar.HOURS)
        val t = start + hour * HOUR_MS
        if (t == detailScrubTime) return
        disarmIdle()
        detailScrubTime = t
        detailLapse.showAt(data, t)
        if (soundOn()) dataScreen.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** A sideways swipe [dx] on the 7 days: the scene behind them goes to that hour, the readout with it. */
    private fun scrubWeek(dx: Float) {
        val data = repo.state.data ?: return
        if (week.previewDay != null) return
        val start = DayBar.start(clock())
        val step = (weekScreen.width / DayBar.HOURS.toFloat()).coerceAtLeast(18 * resources.displayMetrics.density)
        val hour = (weekScrubBase + (dx / step).roundToInt()).coerceIn(0, DayBar.HOURS)
        val t = start + hour * HOUR_MS
        if (t == weekScrubTime) return
        disarmIdle()
        weekScrubTime = t
        week.window.showAt(data, t)
        if (soundOn()) weekScreen.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Where a swipe starts on the 7 days: from the hour it's on. */
    private fun weekScrubHour(): Int =
        weekScrubTime?.let { ((it - DayBar.start(clock())) / HOUR_MS).toInt().coerceIn(0, DayBar.HOURS) } ?: DayBar.BEFORE_HOURS

    /** The 7 days' scene back to now, easing there, the readout and pin with it. */
    private fun endWeekScrub() {
        if (weekScrubTime == null) return
        weekScrubTime = null
        week.live()
    }

    /** Where a drag starts on the data screen: from the hour it's on. */
    private fun detailScrubHour(): Int =
        detailScrubTime?.let { ((it - DayBar.start(clock())) / HOUR_MS).toInt().coerceIn(0, DayBar.HOURS) } ?: DayBar.BEFORE_HOURS

    /** The data screen's scene back to now, easing there, and its big number with it. */
    private fun endDetailScrub() {
        if (detailScrubTime == null) return
        detailScrubTime = null
        detailLapse.showLive(repo.state.data, clock())
        panel.showMoment(null, null)
    }

    /** Whether ([x], [y] in [frame]) is over something with a sideways drag of its own (the hourly strip, the precip card). */
    private fun overOwnDrag(frame: View, x: Float, y: Float): Boolean {
        val o = IntArray(2).also { frame.getLocationOnScreen(it) }
        val sx = o[0] + x.roundToInt()
        val sy = o[1] + y.roundToInt()
        fun hit(v: View): Boolean {
            if (!v.isShown) return false
            val p = IntArray(2).also { v.getLocationOnScreen(it) }
            return sx >= p[0] && sx < p[0] + v.width && sy >= p[1] && sy < p[1] + v.height
        }
        fun walk(v: View): Boolean {
            if (!hit(v)) return false
            if (v === panel.precip.root || v is android.widget.HorizontalScrollView) return true
            return v is ViewGroup && (0 until v.childCount).any { walk(v.getChildAt(it)) }
        }
        return walk(panel.body)
    }

    // ------------------------------------------------------------------ back to now on its own

    private var resumed = false
    private var touching = false

    /** When (uptime) the screen goes back to now on its own, if it's left alone till then; null: not counting. */
    var idleReturnAt: Long? = null
        private set

    /** Showing anything but now: a scrubbed hour (the bar, the number, the precip graph), another day. */
    val awayFromNow: Boolean
        get() = bar.scrubTime != null || week.awayFromNow || panel.precip.awayFromToday || detailLapse.day != null ||
            detailScrubTime != null || weekScrubTime != null

    /** A finger is down, holding or dragging: the idle count waits for it to lift. */
    private val idleBusy: Boolean
        get() = touching || bar.isDragging || hero.scrubbing || week.previewDay != null || detailLapse.day != null || bar.returning ||
            detailScrubbing || (::weekScreen.isInitialized && weekScreen.draggingX)

    private val idleReturn = Runnable {
        idleReturnAt = null
        returnToNow()
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val a = ev.actionMasked
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            touching = true
            disarmIdle()
            bar.cancelSlide()
        }
        val handled = super.dispatchTouchEvent(ev)
        if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
            touching = false
            armIdle()
        }
        return handled
    }

    /** (Re)starts the count to going back to now: from this moment, if away from now and nothing is held. */
    fun armIdle() {
        disarmIdle()
        if (!resumed || !::bar.isInitialized || !awayFromNow || idleBusy) return
        val ms = idleMsOverride ?: IDLE_MS
        idleReturnAt = android.os.SystemClock.uptimeMillis() + ms
        main.postDelayed(idleReturn, ms)
    }

    private fun disarmIdle() {
        main.removeCallbacks(idleReturn)
        idleReturnAt = null
    }

    /** Back to now, smoothly: the scrubber slides back to NOW with the scene and number following it. */
    fun returnToNow() {
        if (!awayFromNow || idleBusy) return
        if (panel.precip.awayFromToday) panel.precip.backToToday()
        if (bar.scrubTime != null) bar.slideToNow { render() }
        endDetailScrub()
        endWeekScrub()
        disarmIdle()
    }

    // ------------------------------------------------------------------ sound and haptics

    /** Silent, vibrate or Do Not Disturb: the screen stays quiet whatever the toggle says. */
    fun systemQuiet(): Boolean {
        quietOverride?.let { return it }
        val audio = getSystemService(AudioManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        val ringerQuiet = audio != null && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
        val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        val dnd = filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        return ringerQuiet || dnd
    }

    /** Sound and haptics: on unless turned off here, and never while the phone is silenced. */
    fun soundOn(): Boolean = searchlight.prefs.weatherSound && !systemQuiet()

    private fun toggleSound() {
        if (systemQuiet()) {
            Toast.makeText(this, R.string.weather_sound_silenced, Toast.LENGTH_SHORT).show()
            updateSoundButton()
            return
        }
        searchlight.prefs.weatherSound = !searchlight.prefs.weatherSound
        updateSoundButton()
        if (soundOn()) sound.start() else sound.stop()
    }

    fun updateSoundButton() {
        val on = soundOn()
        muteButton.setImageResource(if (on) R.drawable.ic_volume else R.drawable.ic_volume_off)
        muteButton.setColorFilter(fg)
        muteButton.contentDescription = getString(if (on) R.string.weather_sound_on else R.string.weather_sound_off)
        bar.haptics = on
    }

    /** Lightning struck in the scene: thunder, and a light tap. */
    var strikesFelt = 0
        private set

    private fun onStrike() {
        if (!soundOn()) return
        strikesFelt++
        sound.thunder()
        scene.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    companion object {
        private const val TICK_MS = 30_000L
        /** How long the hero shows a refresh's new time. */
        private const val HERO_NOTE_MS = 4_000L
        /** Left alone this long away from now, the screen goes back to now on its own. */
        const val IDLE_MS = 5_000L

        /** Tests: how long before going back to now (null: [IDLE_MS]). */
        @Volatile var idleMsOverride: Long? = null

        /** Tests: stand in for silent / Do Not Disturb (null: the real state). */
        @Volatile var quietOverride: Boolean? = null

        /** The screen that's open (tests). */
        @Volatile var current: WeatherActivity? = null
            private set

        /** The frosted white veil over the scene behind the quick numbers and the details. */
        const val FROSTED_VEIL = 0xC7F4F5F7.toInt()

        /** The fade between the details' day and night themes. */
        const val THEME_FADE_MS = 1200L

        /** The Gestalt front page's key ([io.github.iamth3doctor.searchlight.data.Prefs.weatherHero]). */
        const val HERO_GESTALT = "gestalt"

        /** Opens straight to the severe-weather alert's details. */
        const val EXTRA_ALERT = "alert"

        fun open(context: Context, alert: Boolean = false) {
            context.startActivity(Intent(context, WeatherActivity::class.java).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (alert) putExtra(EXTRA_ALERT, true)
            })
        }
    }
}
