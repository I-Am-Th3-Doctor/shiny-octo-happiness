package io.github.iamth3doctor.searchlight.weatherapp

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.ui.Type
import io.github.iamth3doctor.searchlight.ui.color
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.type
import io.github.iamth3doctor.searchlight.weather.ConditionVisual
import io.github.iamth3doctor.searchlight.weather.DayLapse
import io.github.iamth3doctor.searchlight.weather.DayPoint
import io.github.iamth3doctor.searchlight.weather.WeatherCodes
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherText
import io.github.iamth3doctor.searchlight.widgets.ConditionView
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.TextStyle

/**
 * The 7-day view's content: a window on the scene, then a row per day (its condition, chance of
 * rain, low and high). Hold a day and the window plays that whole day as a time-lapse from its
 * real hourly forecast, midnight to midnight in [DayLapse.PLAY_MS]: the sun rises, arcs and sets,
 * the moon takes the night, clouds, rain and wind come and go at their hours, and the temperature,
 * condition and an hour readout ("2 PM · 44° · 10% rain") ride along over a thin bar showing where
 * in the day it is (and, in blue, when rain is due). Let go and it goes back to now. Otherwise the
 * window shows the weather now, alive, like the scene on the hero.
 *
 * The window's scene is the whole page's backdrop (the caller lays out [preview] behind it all);
 * the list sits over it on frosted glass, pale with dark print by day, dark with moonlight print
 * at night ([level]). Tap a day for its view ([onDayTapped]).
 */
class WeekView(private val context: Context, private val light: Boolean) {

    val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** The window the held day plays in. */
    val window = DayLapseWindow(context)
    val preview get() = window.preview
    val caption = TextView(context)
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** Over the window while a day plays: its temperature and condition, the hour, and where in the day. */
    val overlay get() = window.overlay
    val lapseTemp get() = window.lapseTemp
    val lapseCondition get() = window.lapseCondition
    val readout get() = window.readout
    val lapseBar get() = window.lapseBar

    /** How far through the played day (0..1), while one plays (tests). */
    val progress get() = window.progress

    /** The clock the time-lapse plays by (tests can drive it). */
    var playClock: () -> Long
        get() = window.playClock
        set(value) { window.playClock = value }

    /** The day being played (index into the forecast), or null. */
    val previewDay: Int? get() = window.day

    /** The time the preview shows while playing (tests). */
    val previewTime: Long? get() = window.previewTime

    /** Light haptics on hold. */
    var haptics = true

    var clock: () -> Long = System::currentTimeMillis

    /** A hold ended (the window is back on now): the screen's idle timer starts over. */
    var onSettled: (() -> Unit)? = null

    /** Playing another day: away from now. */
    val awayFromNow: Boolean get() = previewDay != null

    private var data: WeatherData? = null

    /** A tap on a day (not a hold): open that day ([Int] into the forecast). */
    var onDayTapped: ((Int) -> Unit)? = null

    private fun px(t: Int) = context.px(t)
    private val dayFg = if (light) 0xFF1C1C21.toInt() else context.color(R.color.on_surface)
    private val dayDim = if (light) 0xA61C1C21.toInt() else context.color(R.color.on_surface_dim)

    /** 0 the day theme, 1 the night theme (sunset to sunrise); between, fading. */
    var level = 0f
        set(value) { field = value.coerceIn(0f, 1f); paint() }
    val night: Boolean get() = level >= 0.5f
    private val ev = android.animation.ArgbEvaluator()
    private fun between(day: Int, night: Int) = ev.evaluate(level, day, night) as Int
    private val fg get() = between(dayFg, Moonlight.INK)
    private val dim get() = between(dayDim, Moonlight.INK_DIM)

    /** The days' print, to recolor with the theme. */
    private val inkViews = ArrayList<TextView>()
    private val dimViews = ArrayList<TextView>()
    private var captionBright = false
    private val listGlass = GradientDrawable().apply { cornerRadius = context.pxF(R.dimen.radius_card) / 2 }

    init {
        // The window's scene is the page's own backdrop now (the caller lays it out behind
        // everything); the window keeps its place for the bar and the readout over it.
        window.liftScene()
        root.addView(window.root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(R.dimen.size_weather_week_preview)))
        caption.type(Type.BODY)
        caption.setTextColor(dim)
        caption.gravity = Gravity.CENTER
        caption.text = context.getString(R.string.weather_week_hint)
        root.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(R.dimen.space_s) })
        // Frosted glass over the scene: pale by day, dark at night, the scene faintly through it.
        list.background = listGlass
        list.tag = "weather_week_list"
        val p = px(R.dimen.space_s)
        list.setPadding(p, p / 2, p, p / 2)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(R.dimen.space_m) })
        paint()
    }

    /**
     * The theme's colors on everything: the days' print, the glass behind them, the caption (with a
     * soft edge so it reads straight over the scene), the window's readout.
     */
    private fun paint() {
        val d = context.resources.displayMetrics.density
        listGlass.setColor(between(WeatherActivity.FROSTED_VEIL, Moonlight.GLASS))
        listGlass.setStroke(d.toInt().coerceAtLeast(1), between(DAY_EDGE, Moonlight.GLASS_EDGE))
        for (t in inkViews) t.setTextColor(fg)
        for (t in dimViews) t.setTextColor(dim)
        caption.setTextColor(if (captionBright) fg else dim)
        caption.setShadowLayer(3 * d, 0f, 1f, between(DAY_GLOW, Moonlight.SHADOW))
        previewDay?.let { highlight(it, true) }
        window.level = level
    }

    private fun text(style: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        type(style)
        if (bold) typeface = Typeface.create(typeface, 700, false)
        setTextColor(color)
        includeFontPadding = false
    }

    private fun deg(c: Double) = "${WeatherText.f(c)}°"

    fun render(data: WeatherData?) {
        this.data = data
        list.removeAllViews()
        inkViews.clear()
        dimViews.clear()
        live()
        val d = data?.detail ?: return
        val zone = ZoneOffset.ofTotalSeconds(d.utcOffsetSec)
        val locale = context.resources.configuration.locales[0]
        val hv = px(R.dimen.size_weather_visual_hour) + px(R.dimen.space_xs)
        val col = px(R.dimen.size_cal_chevron)
        d.daily.take(7).forEachIndexed { i, day ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = col + px(R.dimen.space_s)
                val p = px(R.dimen.space_s)
                setPadding(p, 0, p, 0)
                tag = "weather_week_day"
                background = GradientDrawable().apply { cornerRadius = context.pxF(R.dimen.radius_card) / 3; setColor(0) }
            }
            val name = dayName(i, day, zone, locale)
            row.addView(text(Type.BODY, fg, bold = i == 0).apply { text = name; inkViews += this }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(ConditionView(context, glow = false).apply { visual = ConditionVisual.of(day.code, true) }, LinearLayout.LayoutParams(hv, hv))
            val rain = text(Type.CAPTION, context.color(R.color.weather_drop)).apply {
                text = day.precipPct?.let { "$it%" } ?: ""
                gravity = Gravity.END
                isSingleLine = true
            }
            // Room for "100%" on one line.
            val rainW = maxOf(col, kotlin.math.ceil(rain.paint.measureText("100%")).toInt() + px(R.dimen.space_xs) / 2)
            row.addView(rain, LinearLayout.LayoutParams(rainW, ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(text(Type.BODY, dim).apply { text = deg(day.lowC); gravity = Gravity.END; dimViews += this },
                LinearLayout.LayoutParams(col + px(R.dimen.space_s), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(text(Type.BODY, fg, bold = true).apply { text = deg(day.highC); gravity = Gravity.END; inkViews += this },
                LinearLayout.LayoutParams(col + px(R.dimen.space_s), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.contentDescription = "$name, ${WeatherCodes.describe(day.code)}, high ${deg(day.highC)}, low ${deg(day.lowC)}" +
                (day.precipPct?.let { ", $it% chance of precipitation" } ?: "") + ". Hold to preview."
            row.setOnClickListener { onDayTapped?.invoke(i) }
            DayLapseWindow.holdToPlay(row, isHeld = { previewDay == i }, onHold = { startPreview(i) }, onRelease = { stopPreview() })
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun dayName(i: Int, day: DayPoint, zone: ZoneOffset, locale: java.util.Locale): String =
        if (i == 0) context.getString(R.string.weather_detail_today)
        else Instant.ofEpochMilli(day.date).atOffset(zone).dayOfWeek.getDisplayName(TextStyle.SHORT, locale)

    /** Plays day [i] in the window, midnight to midnight, from the start, until [stopPreview]. */
    fun startPreview(i: Int) {
        val all = data ?: return
        val d = all.detail ?: return
        val day = d.daily.getOrNull(i) ?: return
        previewDay?.let { highlight(it, false) }
        if (!window.play(all, i)) return
        highlight(i, true)
        if (haptics) list.getChildAt(i)?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val zone = ZoneOffset.ofTotalSeconds(d.utcOffsetSec)
        val wet = window.wetWindows(all, i)
        val hf = WeatherFormat.hour(context)
        fun hour(ms: Long) = hf.format(Instant.ofEpochMilli(ms).atOffset(zone))
        caption.text = "${dayName(i, day, zone, context.resources.configuration.locales[0])} · " +
            "${WeatherCodes.describe(day.code)} · ${deg(day.highC)} / ${deg(day.lowC)}" +
            (wet.firstOrNull()?.let { (a, b) -> " · " + context.getString(R.string.weather_week_wet, hour(a), hour(b)) } ?: "")
        captionBright = true
        caption.setTextColor(fg)
    }

    private fun highlight(i: Int, on: Boolean) {
        list.getChildAt(i)?.let { (it.background as? GradientDrawable)?.setColor(if (on) (if (light && !night) 0x1A000000 else 0x26FFFFFF) else 0) }
    }

    /** Stops the time-lapse: the window eases back to the weather now, alive. */
    fun stopPreview() {
        val i = previewDay ?: return
        window.stop(data, clock())
        highlight(i, false)
        caption.text = context.getString(R.string.weather_week_hint)
        captionBright = false
        caption.setTextColor(dim)
        onSettled?.invoke()
    }

    /** The weather now in the window (kept up as time passes); not while a day plays. */
    fun live() = window.showLive(data, clock())

    /** Stops everything (the screen is closing). */
    fun stop() = stopPreview()

    private companion object {
        /** The day glass's edge, and the soft pale glow under the dark print on the open scene. */
        const val DAY_EDGE = 0x59FFFFFF
        const val DAY_GLOW = 0x8CFFFFFF.toInt()
    }
}

/**
 * The time-lapse's bar: the whole day, when rain is due (blue), and the gold pin where the day is.
 * While a day plays the pin travels it, start to end; at rest it stands at NOW (and slides back
 * there when the day is let go).
 */
class LapseBarView(context: Context) : View(context) {
    /** Wet spans as fractions of the day. */
    var windows: List<Pair<Float, Float>> = emptyList()
        set(value) { field = value; invalidate() }
    /** Where the pin is (0..1 through the day). */
    var progress = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    /** At rest: the pin marks now (not a played moment). */
    var atNow = true
        set(value) { field = value; invalidate() }

    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val wet = context.color(R.color.weather_drop)
    /** At night (the 7 days' night theme): a pale track on the dark sky. */
    var night = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private var slide: android.animation.ValueAnimator? = null

    /** Sliding back to NOW. */
    val returning: Boolean get() = slide != null

    /** Slides the pin to [f] (NOW), easing. */
    fun returnTo(f: Float) {
        cancelReturn()
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { progress = f; return }
        slide = android.animation.ValueAnimator.ofFloat(progress, f).apply {
            duration = 420
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { progress = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (slide === animation) slide = null }
            })
            start()
        }
    }

    fun cancelReturn() {
        val s = slide ?: return
        slide = null
        s.cancel()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val d = resources.displayMetrics.density
        val h = 4 * d
        val cy = height / 2f
        val r = h / 2
        val l = 8 * d
        val w = width - 2 * l
        val pin = Skins.current.accent
        paint.color = if (Skins.current.light && !night) 0x33000000 else 0x40FFFFFF
        canvas.drawRoundRect(l, cy - r, l + w, cy + r, r, r, paint)
        paint.color = wet
        for ((a, b) in windows) canvas.drawRoundRect(l + w * a, cy - r, l + w * b, cy + r, r, r, paint)
        paint.color = SceneRenderer.withAlpha(pin, 0.9)
        canvas.drawRoundRect(l, cy - r / 2, l + w * progress, cy + r / 2, r, r, paint)
        // The pin: gold, with a dark ring so it reads over any sky.
        val x = l + w * progress
        paint.setShadowLayer(3 * d, 0f, 0f, 0x80000000.toInt())
        paint.color = 0xFF1A1408.toInt()
        canvas.drawCircle(x, cy, 7 * d, paint)
        paint.clearShadowLayer()
        paint.color = pin
        canvas.drawCircle(x, cy, 5.5f * d, paint)
    }
}
