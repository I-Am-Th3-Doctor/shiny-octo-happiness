package io.github.iamth3doctor.searchlight.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.ui.Type
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.type
import io.github.iamth3doctor.searchlight.weather.ConditionVisual
import io.github.iamth3doctor.searchlight.weather.Daylight
import io.github.iamth3doctor.searchlight.weather.WeatherRepository
import io.github.iamth3doctor.searchlight.weather.WeatherText

/**
 * Sponge Weather (2 × 2): the place, the temperature now and the condition as a chunky sponge
 * object ([SpongeArt]) on a near-black card. The same forecast and place as the other weather
 * widgets; the sun or the moon by the same sunrise and sunset as the weather screen.
 * Tap: the weather screen ([onOpen]). Long press: the grid's edit mode.
 */
@SuppressLint("ViewConstructor")
class SpongeWeatherWidgetView(
    context: Context,
    private val repo: WeatherRepository,
) : FrameLayout(context) {

    var onLongPress: (() -> Unit)? = null
    var onOpen: (() -> Unit)? = null

    /** Now, in ms (tests may pin it). */
    var clock: () -> Long = System::currentTimeMillis

    // Read by tests.
    val cityView = TextView(context)
    val tempView = TextView(context)
    val art = ImageView(context)
    /** The picture showing ([SpongeArt.name]). */
    var artName: String = ""
        private set

    private val row = LinearLayout(context)
    private val pad = context.px(R.dimen.space_s) + context.px(R.dimen.space_xs)

    private val listener: () -> Unit = { render() }
    private val tick = object : Runnable {
        override fun run() {
            render()
            postDelayed(this, TICK_MS)
        }
    }

    init {
        isClickable = true
        isLongClickable = true
        isFocusable = true
        tag = "sponge_weather"
        val r = context.pxF(R.dimen.radius_card)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        clipToOutline = true
        background = GradientDrawable().apply { cornerRadius = r; setColor(CARD) }
        foreground = GradientDrawable().apply {
            cornerRadius = r
            setStroke(context.pxF(R.dimen.stroke_glass).toInt().coerceAtLeast(1), BORDER)
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        cityView.apply {
            type(Type.BODY)
            typeface = Typeface.create(typeface, 700, false)
            setTextColor(TEXT)
            includeFontPadding = false
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            tag = "sponge_weather_city"
        }
        col.addView(cityView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        tempView.apply {
            type(Type.GLANCE)
            typeface = Typeface.create(typeface, 700, false)
            setTextColor(TEXT)
            includeFontPadding = false
            maxLines = 1
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            tag = "sponge_weather_temp"
            // As large as fits beside the picture.
            setAutoSizeTextTypeUniformWithConfiguration(14, 64, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        row.addView(tempView, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        art.scaleType = ImageView.ScaleType.FIT_CENTER
        art.tag = "sponge_weather_art"
        art.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(art, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT))
        col.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = context.px(R.dimen.space_xs) })
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        setOnClickListener { onOpen?.invoke() }
        setOnLongClickListener {
            onLongPress?.invoke()
            true
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The picture: a square as tall as the row allows, up to 58% of the width.
        val rowH = h - 2 * pad - cityView.measuredHeight - context.px(R.dimen.space_xs)
        val size = minOf(rowH, ((w - 2 * pad) * 0.58f).toInt()).coerceAtLeast(0)
        val lp = art.layoutParams as LinearLayout.LayoutParams
        if (lp.width != size) {
            lp.width = size
            post { art.layoutParams = lp }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        repo.addListener(listener)
        render()
        postDelayed(tick, TICK_MS)
    }

    override fun onDetachedFromWindow() {
        repo.removeListener(listener)
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    fun render() {
        val data = repo.state.data
        val now = clock()
        cityView.text = data?.locationName ?: ""
        tempView.text = SpannableString("${data?.let { WeatherText.f(it.temperatureC) } ?: "--"}°F").apply {
            setSpan(RelativeSizeSpan(0.45f), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val isDay = data?.let { Daylight.isDay(it, now) } ?: true
        val visual = data?.let { ConditionVisual.of(it.weatherCode, isDay) } ?: ConditionVisual.CLOUDY
        val name = SpongeArt.name(visual, isDay)
        if (name != artName) {
            artName = name
            art.setImageResource(drawableFor(name))
        }
        contentDescription = if (data != null) context.getString(R.string.weather_widget_desc, "${WeatherText.f(data.temperatureC)}°F", data.condition, data.locationName)
            else context.getString(R.string.widget_sponge_weather)
    }

    companion object {
        private const val TICK_MS = 60_000L
        /** Near-black, a touch green, as in the references. */
        const val CARD = 0xFF1E2220.toInt()
        private const val BORDER = 0x26FFFFFF
        private const val TEXT = 0xFFFFFFFF.toInt()

        fun drawableFor(name: String): Int = when (name) {
            "clear_day" -> R.drawable.sponge_clear_day
            "clear_night" -> R.drawable.sponge_clear_night
            "partly_day" -> R.drawable.sponge_partly_day
            "partly_night" -> R.drawable.sponge_partly_night
            "cloudy_night" -> R.drawable.sponge_cloudy_night
            "rain_day" -> R.drawable.sponge_rain_day
            "rain_night" -> R.drawable.sponge_rain_night
            "snow_day" -> R.drawable.sponge_snow_day
            "snow_night" -> R.drawable.sponge_snow_night
            "thunder_day" -> R.drawable.sponge_thunder_day
            "thunder_night" -> R.drawable.sponge_thunder_night
            "fog_day" -> R.drawable.sponge_fog_day
            "fog_night" -> R.drawable.sponge_fog_night
            else -> R.drawable.sponge_cloudy_day
        }
    }
}
