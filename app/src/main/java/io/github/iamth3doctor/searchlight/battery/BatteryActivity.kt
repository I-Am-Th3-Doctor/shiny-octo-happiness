package io.github.iamth3doctor.searchlight.battery

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.Type
import io.github.iamth3doctor.searchlight.ui.edgeToEdge
import io.github.iamth3doctor.searchlight.ui.padForSystemBars
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.type
import io.github.iamth3doctor.searchlight.weather.Daylight
import io.github.iamth3doctor.searchlight.weatherapp.Expander
import io.github.iamth3doctor.searchlight.weatherapp.Moonlight
import io.github.iamth3doctor.searchlight.weatherapp.NightSkyView
import io.github.iamth3doctor.searchlight.weatherapp.SceneRenderer
import io.github.iamth3doctor.searchlight.weatherapp.WeatherFormat
import java.time.Instant
import java.time.ZoneId

/**
 * The battery, as a page of its own (from the Battery & Signals tile), in the weather details' look:
 * frosted panels over a soft daylight sky, or at night (sunset to sunrise) dark frosted glass and
 * moonlit print over the night sky, the two fading into each other. A glass battery filled to the
 * charge, the three things that matter most (charge, charging and how fast, how long), the last 24
 * hours drawn, the battery's numbers in cards that open to say what they mean, Battery Saver and
 * battery protection, and the phone's own battery settings. Everything follows the battery live.
 */
class BatteryActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val history get() = searchlight.battery

    /** Now, in ms (tests). */
    var clock: () -> Long = System::currentTimeMillis

    /** Tests: force the theme (true night, false day); null: by the sun. */
    var nightOverride: Boolean? = null

    /** The page is in its night theme (or fading into it). */
    var night = false
        private set

    lateinit var hero: BatteryHeroView
        private set
    lateinit var graph: BatteryGraphView
        private set
    lateinit var nightSky: NightSkyView
        private set
    lateinit var body: LinearLayout
        private set
    lateinit var scroll: ScrollView
        private set
    private lateinit var veil: View
    private lateinit var back: ImageView
    private lateinit var titleView: TextView

    /** The headline trio's values (tests read them). */
    lateinit var trioLevel: TextView
        private set
    lateinit var trioState: TextView
        private set
    lateinit var trioTime: TextView
        private set
    /** The line under the hero: state, watts, time. */
    lateinit var heroLine: TextView
        private set
    lateinit var recordingNote: TextView
        private set
    lateinit var saverSwitch: Switch
        private set
    lateinit var saverAction: TextView
        private set
    lateinit var protectionValue: TextView
        private set

    /** The metric cards by key: "temp", "health", "screen", "apps", "power", "cycles". */
    val cards = LinkedHashMap<String, BatteryTile>()

    /** The open card's key, or null. Stays open when the page rebuilds (fold, theme). */
    var expanded: String? = null
        private set

    /** The last reading shown. */
    var reading: BatteryReading? = null
        private set

    private var themeFade: android.animation.ValueAnimator? = null
    private var built = false

    private val dayFg = 0xFF1C1C21.toInt()
    private val dayDim = 0xA61C1C21.toInt()
    private val dayAccent = 0xFF2A2A30.toInt()
    private val dayInset = 0x99FFFFFF.toInt()
    private val fg get() = if (night) Moonlight.INK else dayFg
    private val dim get() = if (night) Moonlight.INK_DIM else dayDim
    private val accent get() = if (night) Moonlight.ACCENT else dayAccent

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = refresh()
    }

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            main.postDelayed(this, TICK_MS)
        }
    }

    private val historyChanged: () -> Unit = { renderGraph() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        edgeToEdge(lightBackground = true)
        val frame = FrameLayout(this).apply { tag = "battery_page" }
        // The day sky behind frosted glass; the night sky over it from sunset to sunrise.
        frame.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(DAY_SKY_TOP, DAY_SKY_MID, DAY_SKY_BOTTOM))
        }, match())
        veil = View(this).apply { setBackgroundColor(FROSTED_VEIL); tag = "battery_veil" }
        frame.addView(veil, match())
        nightSky = NightSkyView(this).apply { tag = "battery_night_sky" }
        frame.addView(nightSky, match())

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val m = px(R.dimen.space_m)
        val button = px(R.dimen.size_cal_chevron) + px(R.dimen.space_xs)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(m - px(R.dimen.space_s), m / 2, m - px(R.dimen.space_s), m / 2)
        }
        back = ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_down)
            val p = px(R.dimen.space_s)
            setPadding(p, p, p, p)
            contentDescription = getString(R.string.battery_back)
            tag = "battery_back"
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(button, button))
        titleView = TextView(this).apply {
            type(Type.TILE_TITLE)
            typeface = Typeface.create(typeface, 700, false)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            text = getString(R.string.battery_page_title)
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(R.dimen.space_s) })
        col.addView(header)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "battery_body" }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(m, 0, m, m)
            addView(body, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        frame.addView(col, match())
        col.padForSystemBars()
        setContentView(frame)
        hero = BatteryHeroView(this).apply { tag = "battery_hero" }
        graph = BatteryGraphView(this).apply { tag = "battery_graph" }
        setNight(nightNow(), animate = false)
    }

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    override fun onStart() {
        super.onStart()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(this, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        history.addListener(historyChanged)
        refresh()
        main.postDelayed(tick, TICK_MS)
    }

    override fun onStop() {
        try { unregisterReceiver(receiver) } catch (e: Exception) { /* not registered */ }
        history.removeListener(historyChanged)
        main.removeCallbacks(tick)
        super.onStop()
    }

    override fun onDestroy() {
        themeFade?.cancel()
        if (current === this) current = null
        super.onDestroy()
    }

    /** Folded or unfolded: laid out again for the new width (the open card stays open). */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        build()
        refresh()
    }

    /** Wide (unfolded): the hero beside the headline trio, metric cards three to a row. */
    fun wide(): Boolean = resources.configuration.screenWidthDp >= WIDE_DP

    // ------------------------------------------------------------------ night and day

    /** Night now: sunset to sunrise where the weather is (or, before any forecast, 7 PM to 7 AM). */
    fun nightNow(): Boolean {
        nightOverride?.let { return it }
        val t = clock()
        val data = searchlight.weather.state.data
        if (data != null) return !Daylight.isDay(data, t)
        val h = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).hour
        return h >= 19 || h < 7
    }

    /**
     * The page's theme, day or [night]: the night sky in the frosted veil's place and every piece of
     * print in moonlight; by day, as it was. With [animate], a smooth fade (the sky crossfades, the
     * page dips and comes back in its new colours); without, straight to it.
     */
    fun setNight(night: Boolean, animate: Boolean) {
        themeFade?.let { themeFade = null; it.cancel() }
        val from = nightSky.level
        val to = if (night) 1f else 0f
        val swap = night != this.night || !built
        moonTonight()
        if (!animate || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            this.night = night
            sky(to)
            if (swap) { build(); refresh() }
            return
        }
        var swapped = !swap
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(THEME_FADE_MS)
        anim.interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
        anim.addUpdateListener {
            val f = it.animatedValue as Float
            sky(from + (to - from) * f)
            if (swap) body.alpha = kotlin.math.abs(1 - 2 * f)
            if (!swapped && f >= 0.5f) {
                swapped = true
                this.night = night
                build()
                refresh()
            }
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                if (themeFade !== anim) return
                themeFade = null
                if (this@BatteryActivity.night != night) { this@BatteryActivity.night = night; build(); refresh() }
                body.alpha = 1f
                sky(to)
            }
        })
        themeFade = anim
        anim.start()
    }

    /** The backdrop and header between day (0) and night (1). */
    private fun sky(level: Float) {
        nightSky.level = level
        veil.alpha = 1f - level
        val ev = android.animation.ArgbEvaluator()
        val ink = ev.evaluate(level, dayFg, Moonlight.INK) as Int
        titleView.setTextColor(ink)
        back.setColorFilter(ink)
        val shadow = if (level > 0f) 3 * resources.displayMetrics.density else 0f
        titleView.setShadowLayer(shadow, 0f, 1f, SceneRenderer.withAlpha(Moonlight.SHADOW, (Moonlight.SHADOW ushr 24) / 255.0 * level))
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = level < 0.5f
            isAppearanceLightNavigationBars = level < 0.5f
        }
    }

    private fun moonTonight() {
        val t = clock()
        nightSky.moonLit = io.github.iamth3doctor.searchlight.weather.Moon.illumination(t)
        nightSky.waxing = io.github.iamth3doctor.searchlight.weather.MetricArt.waxing(t)
    }

    // ------------------------------------------------------------------ building the page

    private fun text(style: Int, dimmed: Boolean = false, bold: Boolean = false) = TextView(this).apply {
        type(style)
        if (bold) typeface = Typeface.create(typeface, 700, false)
        setTextColor(if (dimmed) dim else fg)
        includeFontPadding = false
        if (night) setShadowLayer(3 * resources.displayMetrics.density, 0f, 1f, Moonlight.SHADOW)
    }

    private fun label(res: Int) = text(Type.CAPTION, bold = true).apply {
        text = getString(res).uppercase()
        setTextColor(accent)
        letterSpacing = 0.08f
    }

    private fun inset() = GradientDrawable().apply {
        cornerRadius = pxF(R.dimen.radius_card) / 2
        setColor(if (night) Moonlight.GLASS else dayInset)
        if (night) setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), Moonlight.GLASS_EDGE)
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun panel(tag: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = inset()
        val p = px(R.dimen.space_s) + px(R.dimen.space_xs)
        setPadding(p, p, p, p)
        this.tag = tag
    }

    private fun ripple() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(if (night) 0x33FFFFFF else 0x1F000000),
        null, GradientDrawable().apply { cornerRadius = pxF(R.dimen.radius_card) / 3; setColor(0xFF000000.toInt()) })

    /** (Re)builds the page's views in the current theme and width; [refresh] fills them in. */
    fun build() {
        built = true
        body.removeAllViews()
        cards.clear()
        (hero.parent as? ViewGroup)?.removeView(hero)
        (graph.parent as? ViewGroup)?.removeView(graph)
        hero.ink = fg
        hero.inkShadow = if (night) Moonlight.SHADOW else 0
        graph.night = night
        val s = px(R.dimen.space_s)
        val m = px(R.dimen.space_m)

        // The hero and its line, then the headline trio (side by side when unfolded).
        val heroBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; tag = "battery_hero_box" }
        heroBox.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(R.dimen.size_weather_metric_art) * 3 / 2))
        heroLine = text(Type.BODY, bold = true).apply { gravity = Gravity.CENTER; tag = "battery_hero_line" }
        heroBox.addView(heroLine, lp(s))
        val trio = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; tag = "battery_trio" }
        fun trioCell(labelRes: Int, tag: String): TextView {
            val cell = panel("battery_trio_cell").apply { minimumHeight = px(R.dimen.size_row_tall) }
            cell.addView(label(labelRes))
            val v = text(Type.TILE_TITLE, bold = true).apply { this.tag = tag; maxLines = 3 }
            cell.addView(v, lp(px(R.dimen.space_xs)))
            trio.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (trio.childCount > 0) marginStart = s
            })
            return v
        }
        trioLevel = trioCell(R.string.battery_trio_charge, "battery_trio_level")
        trioState = trioCell(R.string.battery_trio_state, "battery_trio_state")
        trioTime = trioCell(R.string.battery_trio_time, "battery_trio_time")
        if (wide()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(heroBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(trio, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f).apply { marginStart = m })
            body.addView(row, lp())
        } else {
            body.addView(trio, lp())
            body.addView(heroBox, lp(m))
        }

        // The last 24 hours.
        val graphBox = panel("battery_graph_box")
        graphBox.addView(label(R.string.battery_graph_title))
        graphBox.addView(graph, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(R.dimen.size_weather_precip_graph)).apply { topMargin = s })
        recordingNote = text(Type.CAPTION, dimmed = true).apply { tag = "battery_recording_note"; visibility = View.GONE }
        graphBox.addView(recordingNote, lp(px(R.dimen.space_xs)))
        body.addView(graphBox, lp(m))

        // The numbers, each opening to say what it means.
        // Cycle count only where the phone tells it; otherwise no card at all.
        val keys = listOf("temp", "health", "screen", "power") + if (BatteryReading.read(this)?.cycleCount != null) listOf("cycles") else emptyList()
        val made = keys.map { tile(it) }
        val per = if (wide()) 3 else 2
        made.chunked(per).forEachIndexed { i, group ->
            val row = BatteryRow(this, s).apply { tag = "battery_metric_row" }
            group.forEach { row.addView(it) }
            body.addView(row, lp(if (i == 0) m else s))
        }
        val apps = tile("apps")
        body.addView(apps, lp(s))

        // Battery Saver and protection.
        val status = panel("battery_status")
        val saverRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = px(R.dimen.size_touch) }
        val saverText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        saverText.addView(text(Type.BODY, bold = true).apply { text = getString(R.string.battery_saver) })
        saverText.addView(text(Type.CAPTION, dimmed = true).apply { text = getString(R.string.battery_saver_sub); tag = "battery_saver_sub" })
        saverRow.addView(saverText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        saverSwitch = Switch(this).apply {
            tag = "battery_saver_switch"
            contentDescription = getString(R.string.battery_saver)
            setOnClickListener { setSaver(isChecked) }
        }
        tintSwitch(saverSwitch)
        saverRow.addView(saverSwitch)
        status.addView(saverRow)
        status.addView(View(this).apply { setBackgroundColor(SceneRenderer.withAlpha(dim, 0.25)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, resources.displayMetrics.density.toInt().coerceAtLeast(1)).apply { topMargin = s; bottomMargin = s })
        val protRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = px(R.dimen.size_touch) }
        protRow.addView(text(Type.BODY, bold = true).apply { text = getString(R.string.battery_protection) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        protectionValue = text(Type.BODY, dimmed = true).apply { gravity = Gravity.END; tag = "battery_protection_value" }
        protRow.addView(protectionValue, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        status.addView(protRow)
        body.addView(status, lp(m))

        // Quick actions: Battery Saver, the phone's battery settings.
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; tag = "battery_actions" }
        saverAction = action(R.string.battery_action_saver, "battery_action_saver") { setSaver(!(reading?.saverOn ?: false)) }
        actions.addView(saverAction, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(action(R.string.battery_action_settings, "battery_action_settings") { openBatterySettings() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = s })
        body.addView(actions, lp(s))

        graph.onPick = { /* the label is drawn on the graph */ }
        renderGraph()
    }

    private fun tintSwitch(sw: Switch) {
        val on = if (night) Moonlight.ACCENT else BatteryMath.GREEN
        val off = if (night) 0xFF5A6478.toInt() else 0xFFB9BCC4.toInt()
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = android.content.res.ColorStateList(states, intArrayOf(if (night) 0xFFF4F6FA.toInt() else 0xFFFFFFFF.toInt(), if (night) 0xFFC9D3E2.toInt() else 0xFFF4F4F6.toInt()))
        sw.trackTintList = android.content.res.ColorStateList(states, intArrayOf(on, off))
    }

    private fun action(res: Int, tag: String, onTap: () -> Unit) = text(Type.BODY, bold = true).apply {
        text = getString(res)
        gravity = Gravity.CENTER
        this.tag = tag
        minHeight = px(R.dimen.size_touch)
        val p = px(R.dimen.space_s)
        setPadding(p, p, p, p)
        background = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply {
            cornerRadius = pxF(R.dimen.radius_pill)
            setColor(if (night) Moonlight.CHIP else dayInset)
            setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), if (night) Moonlight.GLASS_EDGE else 0x1F1C1C21)
        }, ripple()))
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }

    /** One metric card: its label, value and a line under; tap it and it opens to say what it means. */
    private fun tile(key: String): BatteryTile {
        val labelRes = when (key) {
            "temp" -> R.string.battery_card_temp
            "health" -> R.string.battery_card_health
            "screen" -> R.string.battery_card_screen
            "power" -> R.string.battery_card_power
            "cycles" -> R.string.battery_card_cycles
            else -> R.string.battery_card_apps
        }
        val t = BatteryTile(this, key).apply {
            background = inset()
            val p = px(R.dimen.space_s) + px(R.dimen.space_xs)
            setPadding(p, p, p, p)
        }
        t.addView(label(labelRes), lp())
        t.value = text(Type.TILE_TITLE, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; tag = "battery_card_value_$key" }
        t.addView(t.value, lp(px(R.dimen.space_xs)))
        t.sub = text(Type.BODY, dimmed = true).apply { tag = "battery_card_sub_$key" }
        t.addView(t.sub, lp(px(R.dimen.space_xs) / 2))
        if (key == "apps") {
            t.list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "battery_apps_list" }
            t.addView(t.list, lp(px(R.dimen.space_xs)))
        }
        t.note = text(Type.BODY).apply { setLineSpacing(0f, 1.15f); tag = "battery_card_note_$key" }
        t.finish(px(R.dimen.space_s))
        t.setOnClickListener { toggle(key) }
        if (expanded == key) t.expander.open = 1f
        androidx.core.view.ViewCompat.setStateDescription(t, getString(if (expanded == key) R.string.weather_metric_open else R.string.weather_metric_hint))
        cards[key] = t
        return t
    }

    /** Opens card [key] (closing any other), or closes it if it's the one open. */
    fun toggle(key: String) {
        val old = expanded
        expanded = if (old == key) null else key
        old?.let { k -> cards[k]?.let { slide(it, false) } }
        expanded?.let { k -> cards[k]?.let { slide(it, true) } }
    }

    private fun slide(t: BatteryTile, open: Boolean) {
        androidx.core.view.ViewCompat.setStateDescription(t, getString(if (open) R.string.weather_metric_open else R.string.weather_metric_hint))
        t.slide?.cancel()
        val to = if (open) 1f else 0f
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { t.expander.open = to; return }
        val a = android.animation.ValueAnimator.ofFloat(t.expander.open, to).setDuration(EXPAND_MS)
        a.interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
        a.addUpdateListener { t.expander.open = it.animatedValue as Float }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(x: android.animation.Animator) {
                if (open) t.requestRectangleOnScreen(android.graphics.Rect(0, 0, t.width, t.height))
            }
        })
        t.slide = a
        a.start()
    }

    // ------------------------------------------------------------------ filling it in

    /** Reads the battery and fills the page in (live: on every battery change, and every few seconds). */
    fun refresh() {
        if (!built) return
        if (themeFade == null && nightNow() != night) { setNight(!night, animate = true); return }
        val r = BatteryReading.read(this) ?: return
        reading = r
        val now = clock()
        hero.level = r.level
        hero.charging = r.charging
        hero.update()
        trioLevel.text = "${r.level}%"
        trioLevel.setTextColor(if (r.level < 20) BatteryMath.levelColor(r.level) else fg)
        // The state on its own line, then the charger and the watts: "Charging" / "wired · 65W".
        trioState.text = stateText(r, withCharger = true).replaceFirst(" · ", "\n")
        trioTime.text = timeText(r, now)
        heroLine.text = listOfNotNull(stateText(r, withCharger = false), timeText(r, now).takeIf { it != getString(R.string.battery_time_none) })
            .joinToString(" · ")
        fillCards(r, now)
        saverSwitch.isChecked = r.saverOn
        saverAction.text = getString(if (r.saverOn) R.string.battery_action_saver_off else R.string.battery_action_saver)
        protectionValue.text = protectionText(r)
        renderGraph()
    }

    /** "Charging · 65W", "Charging wirelessly · 12W", "Full", "On battery". */
    fun stateText(r: BatteryReading, withCharger: Boolean): String {
        val w = r.watts?.let { " · " + BatteryMath.wattsText(it) } ?: ""
        return when {
            r.full -> getString(R.string.battery_state_full)
            r.held -> getString(R.string.battery_state_held)
            r.charging -> getString(if (withCharger) (if (r.wireless) R.string.battery_state_charging_wireless else R.string.battery_state_charging_wired)
                else R.string.battery_state_charging) + w
            r.onCharger -> getString(R.string.battery_state_plugged)
            else -> getString(R.string.battery_state_battery)
        }
    }

    /** The system's own estimate: "Full by 6:30 AM", "Until 6:30 AM"; or that there's none yet. */
    fun timeText(r: BatteryReading, now: Long): String {
        val fmt = WeatherFormat.time(this)
        fun at(ms: Long) = fmt.format(Instant.ofEpochMilli(now + ms).atZone(ZoneId.systemDefault()))
        return when {
            r.full -> getString(R.string.battery_time_full)
            r.untilFullMs != null -> getString(R.string.battery_time_until_full, at(r.untilFullMs))
            !r.onCharger && r.untilEmptyMs != null -> getString(R.string.battery_time_until, at(r.untilEmptyMs))
            else -> getString(R.string.battery_time_none)
        }
    }

    private fun protectionText(r: BatteryReading): String = when {
        r.chargingPolicy == POLICY_LONGLIFE -> getString(R.string.battery_protection_limit)
        r.chargingPolicy == POLICY_ADAPTIVE_AON || r.chargingPolicy == POLICY_ADAPTIVE_AC -> getString(R.string.battery_protection_adaptive)
        r.held -> getString(R.string.battery_protection_holding)
        r.chargingPolicy == POLICY_DEFAULT -> getString(R.string.battery_protection_off)
        else -> getString(R.string.battery_protection_unknown)
    }

    private fun healthWord(h: Int): String = getString(when (h) {
        BatteryManager.BATTERY_HEALTH_GOOD -> R.string.battery_health_good
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> R.string.battery_health_overheat
        BatteryManager.BATTERY_HEALTH_DEAD -> R.string.battery_health_dead
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> R.string.battery_health_over_voltage
        BatteryManager.BATTERY_HEALTH_COLD -> R.string.battery_health_cold
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> R.string.battery_health_failure
        else -> R.string.battery_health_unknown
    })

    private fun fillCards(r: BatteryReading, now: Long) {
        val none = getString(R.string.battery_not_reported)
        // Temperature.
        cards["temp"]?.let { c ->
            val f = r.tempTenthsC?.let { BatteryMath.fahrenheit(it) }
            c.value.text = f?.let { "$it°F" } ?: none
            c.sub.text = f?.let { getString(when { it >= 113 -> R.string.battery_temp_hot; it >= 98 -> R.string.battery_temp_warm; it < 41 -> R.string.battery_temp_cold; else -> R.string.battery_temp_normal }) } ?: ""
            c.note.text = getString(R.string.battery_explain_temp)
        }
        // Health: a real percentage, or the system's word. Never a made-up number.
        cards["health"]?.let { c ->
            val pct = r.healthPercent
            if (pct != null && r.chargeCounterUah != null && r.designMah != null) {
                c.value.text = "$pct%"
                c.sub.text = getString(R.string.battery_health_capacity, BatteryMath.fullMah(r.chargeCounterUah, r.level), r.designMah.toInt())
                c.note.text = getString(R.string.battery_explain_health_pct)
            } else {
                c.value.text = healthWord(r.health)
                c.sub.text = getString(R.string.battery_health_system)
                c.note.text = getString(R.string.battery_explain_health_word)
            }
        }
        // Screen on since the last full charge.
        cards["screen"]?.let { c ->
            val pts = history.points
            val full = BatteryLog.lastFullCharge(pts)
            val from = full ?: BatteryLog.recordingSince(pts) ?: now
            val events = BatteryUsage.screenEvents(this, from - BatteryLog.HOUR, now) ?: history.screen
            val on = BatteryLog.total(BatteryLog.screenOnSpans(events, from, now))
            c.value.text = BatteryMath.duration(on)
            val since = sinceText(from, now)
            c.sub.text = if (full != null) getString(R.string.battery_screen_since_full, since) else getString(R.string.battery_screen_since_recording, since)
            c.note.text = getString(R.string.battery_explain_screen)
        }
        // Voltage and current.
        cards["power"]?.let { c ->
            c.value.text = r.microAmps?.let { BatteryMath.milliAmpsText(it) } ?: none
            c.sub.text = listOfNotNull(r.milliVolts?.let { BatteryMath.voltsText(it) }, r.technology).joinToString(" · ")
            c.note.text = getString(R.string.battery_explain_power)
        }
        // Cycle count, only where the phone tells it.
        cards["cycles"]?.let { c ->
            c.value.text = r.cycleCount?.toString() ?: none
            c.sub.text = getString(R.string.battery_cycles_sub)
            c.note.text = getString(R.string.battery_explain_cycles)
        }
        cards["apps"]?.let { fillApps(it, now) }
    }

    /** "3:10 PM" today, else "Nov 29, 3:10 PM". */
    private fun sinceText(t: Long, now: Long): String {
        val z = ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(t).atZone(z)
        val time = WeatherFormat.time(this).format(at)
        return if (at.toLocalDate() == Instant.ofEpochMilli(now).atZone(z).toLocalDate()) time
        else java.time.format.DateTimeFormatter.ofPattern("MMM d", resources.configuration.locales[0]).format(at) + ", " + time
    }

    /** The apps' card: the five heaviest with usage access; without it, the phone as a whole, and why. */
    private fun fillApps(c: BatteryTile, now: Long) {
        val list = c.list ?: return
        list.removeAllViews()
        val from = now - BatteryLog.DAY
        val pts = BatteryLog.window(history.points, now)
        if (BatteryUsage.hasAccess(this)) {
            val per = BatteryLog.foregroundSpans(BatteryUsage.moves(this, from, now), from, now)
            val top = BatteryLog.topDrain(pts, per, n = 12)
                .mapNotNull { d -> BatteryUsage.label(this, d.packageName).takeIf { it.isNotBlank() }?.let { it to d } }
                .take(5)
            c.value.text = getString(R.string.battery_apps_value)
            c.sub.text = getString(R.string.battery_apps_sub)
            if (top.isEmpty()) {
                list.addView(text(Type.BODY, dimmed = true).apply { text = getString(R.string.battery_apps_none) })
            } else for ((name, d) in top) list.addView(appRow(name, BatteryMath.drainText(d.drained), BatteryMath.duration(d.onScreen)))
            c.note.text = getString(R.string.battery_explain_apps)
        } else {
            // The phone as a whole: screen on against screen off, from Searchlight's own record.
            val whole = Span(maxOf(from, BatteryLog.recordingSince(pts) ?: now), now)
            val onSpans = BatteryLog.screenOnSpans(history.screen, whole.start, now)
            val offSpans = BatteryLog.complement(onSpans, whole)
            c.value.text = getString(R.string.battery_apps_system_value)
            c.sub.text = getString(R.string.battery_apps_needs_access)
            list.addView(appRow(getString(R.string.battery_usage_screen_on), BatteryMath.drainText(BatteryLog.drainDuring(pts, onSpans)), BatteryMath.duration(BatteryLog.total(onSpans))))
            list.addView(appRow(getString(R.string.battery_usage_screen_off), BatteryMath.drainText(BatteryLog.drainDuring(pts, offSpans)), BatteryMath.duration(BatteryLog.total(offSpans))))
            list.addView(text(Type.CAPTION, bold = true).apply {
                text = getString(R.string.battery_apps_grant)
                setTextColor(accent)
                tag = "battery_apps_grant"
                val p = px(R.dimen.space_s)
                setPadding(0, p, p, p)
                setOnClickListener { openUsageAccess() }
            })
            c.note.text = getString(R.string.battery_explain_system)
        }
    }

    private fun appRow(name: String, drain: String, time: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        tag = "battery_app_row"
        val p = px(R.dimen.space_xs)
        setPadding(0, p, 0, p)
        addView(text(Type.BODY, bold = true).apply { text = name; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(text(Type.BODY, dimmed = true).apply { text = time; gravity = Gravity.END },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(R.dimen.space_s) })
        addView(text(Type.BODY, bold = true).apply { text = drain; gravity = Gravity.END; minEms = 3 },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(R.dimen.space_s) })
    }

    /** The graph from the record, and the note while it holds under a day. */
    fun renderGraph() {
        if (!built) return
        val now = clock()
        val pts = history.points
        graph.update(pts, now)
        val since = BatteryLog.recordingSince(pts)
        if (since == null || since > now - BatteryLog.DAY) {
            recordingNote.visibility = View.VISIBLE
            recordingNote.text = if (since == null) getString(R.string.battery_recording_starting)
                else getString(R.string.battery_recording_since, sinceText(since, now))
        } else recordingNote.visibility = View.GONE
    }

    // ------------------------------------------------------------------ actions

    /** Can Battery Saver be switched from here (WRITE_SECURE_SETTINGS granted over adb)? */
    fun canSwitchSaver(): Boolean =
        checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Battery Saver on or off: directly where allowed, otherwise the phone's Battery Saver screen. */
    fun setSaver(on: Boolean) {
        if (canSwitchSaver()) {
            try {
                Settings.Global.putInt(contentResolver, BatteryReading.LOW_POWER, if (on) 1 else 0)
                // Show the new state at once; the system's broadcast brings the reading in line.
                saverSwitch.isChecked = on
                saverAction.text = getString(if (on) R.string.battery_action_saver_off else R.string.battery_action_saver)
                return
            } catch (e: Exception) { /* fall through to the settings screen */ }
        }
        saverSwitch.isChecked = reading?.saverOn ?: false
        try {
            startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        } catch (e: Exception) { openBatterySettings() }
    }

    private fun openBatterySettings() {
        try { startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) } catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (x: Exception) { /* none */ }
        }
    }

    private fun openUsageAccess() {
        try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } catch (e: Exception) { openBatterySettings() }
    }

    companion object {
        /** The page open now (tests). */
        @Volatile var current: BatteryActivity? = null
            private set

        fun open(from: Context) = from.startActivity(Intent(from, BatteryActivity::class.java))

        const val TICK_MS = 3_000L
        const val THEME_FADE_MS = 900L
        const val EXPAND_MS = 320L
        const val WIDE_DP = 600
        /** The frosted veil over the day sky (the weather details' own). */
        const val FROSTED_VEIL = 0xC7F4F5F7.toInt()
        /** A soft daylight sky, top to bottom. */
        const val DAY_SKY_TOP = 0xFF8DB6DC.toInt()
        const val DAY_SKY_MID = 0xFFC9DCEC.toInt()
        const val DAY_SKY_BOTTOM = 0xFFEFE6D8.toInt()
        const val POLICY_DEFAULT = 1
        const val POLICY_ADAPTIVE_AON = 2
        const val POLICY_ADAPTIVE_AC = 3
        const val POLICY_LONGLIFE = 4
    }
}

/** A metric card: a label, value and line, and under them (opened by a tap) what it means. */
class BatteryTile(context: Context, val key: String) : LinearLayout(context) {
    lateinit var value: TextView
    lateinit var sub: TextView
    lateinit var note: TextView
    var list: LinearLayout? = null
    val expander = Expander(context)
    var slide: android.animation.ValueAnimator? = null

    init {
        orientation = VERTICAL
        tag = "battery_card_$key"
        isClickable = true
        isFocusable = true
    }

    fun finish(noteTop: Int) {
        addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        note.setPadding(0, noteTop, 0, 0)
        expander.addView(note, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        expander.tag = "battery_card_open_$key"
        addView(expander, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    val isOpen get() = expander.open > 0f
}

/**
 * A row of metric cards, side by side and level: each as tall as the tallest one shut, plus its own
 * explainer while open (the others stay as they were), as the weather's cards do.
 */
class BatteryRow(context: Context, private val gap: Int) : ViewGroup(context) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val n = childCount
        if (n == 0) { setMeasuredDimension(w, 0); return }
        val col = (w - gap * (n - 1)) / n
        var compact = 0
        for (k in 0 until n) {
            val ch = getChildAt(k)
            ch.measure(MeasureSpec.makeMeasureSpec(col, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val extra = (ch as? BatteryTile)?.expander?.measuredHeight ?: 0
            compact = maxOf(compact, ch.measuredHeight - extra)
        }
        var tallest = 0
        for (k in 0 until n) {
            val ch = getChildAt(k)
            val extra = (ch as? BatteryTile)?.expander?.measuredHeight ?: 0
            val h = compact + extra
            ch.measure(MeasureSpec.makeMeasureSpec(col, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            tallest = maxOf(tallest, h)
        }
        setMeasuredDimension(w, tallest)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var x = 0
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (k in 0 until childCount) {
            val ch = getChildAt(if (rtl) childCount - 1 - k else k)
            ch.layout(x, 0, x + ch.measuredWidth, ch.measuredHeight)
            x += ch.measuredWidth + gap
        }
    }
}
