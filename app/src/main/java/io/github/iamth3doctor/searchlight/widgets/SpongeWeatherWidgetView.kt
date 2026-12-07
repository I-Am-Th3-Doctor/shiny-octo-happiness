package io.github.iamth3doctor.searchlight.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.weather.ConditionVisual
import io.github.iamth3doctor.searchlight.weather.Daylight
import io.github.iamth3doctor.searchlight.weather.WeatherRepository
import io.github.iamth3doctor.searchlight.weather.WeatherText

/**
 * Sponge Weather (2 × 2): just the condition as a big chunky sponge object ([SpongeArt]), centered
 * and floating on the wallpaper. No card, no background and no text; the details are in the
 * weather screen it opens. The same forecast and place as the other weather widgets; the sun or
 * the moon by the same sunrise and sunset as the weather screen.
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
    val art = ImageView(context)
    /** The picture showing ([SpongeArt.name]). */
    var artName: String = ""
        private set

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
        background = null
        clipChildren = false
        clipToPadding = false

        art.scaleType = ImageView.ScaleType.FIT_CENTER
        art.tag = "sponge_weather_art"
        art.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val inset = context.px(R.dimen.space_xs)
        addView(art, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(inset, inset, inset, inset) })

        setOnClickListener { onOpen?.invoke() }
        setOnLongClickListener {
            onLongPress?.invoke()
            true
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
        val isDay = data?.let { Daylight.isDay(it, now) } ?: true
        val visual = data?.let { ConditionVisual.of(it.weatherCode, isDay) } ?: ConditionVisual.CLOUDY
        val name = SpongeArt.name(visual, isDay)
        if (name != artName) {
            artName = name
            art.setImageResource(drawableFor(name))
        }
        // No text on the widget, but a screen reader still hears the weather.
        contentDescription = if (data != null) context.getString(R.string.weather_widget_desc, "${WeatherText.f(data.temperatureC)}°F", data.condition, data.locationName)
            else context.getString(R.string.widget_sponge_weather)
    }

    companion object {
        private const val TICK_MS = 60_000L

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
