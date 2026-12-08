package io.github.iamth3doctor.searchlight.weather

import kotlin.math.abs
import kotlin.math.hypot

/**
 * The Gestalt front page's pictures, as numbers: the halftone dot cloud (its density the real
 * cloud cover), where the dial's bold tick sits (wind, the sun, humidity), and the hourly strip's
 * bars. Pure; JVM-tested.
 */
object GestaltArt {

    /** What the tick ring round the cloud shows. */
    enum class Dial(val key: String) {
        WIND("wind"), SUN("sun"), HUMIDITY("humidity");

        /** The next one, for the Dials tab. */
        fun next(): Dial = entries[(ordinal + 1) % entries.size]

        companion object {
            fun of(key: String?): Dial = entries.firstOrNull { it.key == key } ?: WIND
        }
    }

    /** One dot of the cloud: its centre (x, y in -1..1, y down) and radius in the same units. */
    data class Dot(val x: Float, val y: Float, val r: Float)

    /** The halftone grid: [GRID] cells across the circle. */
    const val GRID = 27
    private const val CELL = 2f / GRID

    /** Even a clear sky keeps a faint outline of the cloud; full cover fills every cell. */
    const val MIN_KEEP = 0.14

    /** The cloud's puffs (x, y, r) and its flat base, in the unit circle (y down). */
    private val PUFFS = floatArrayOf(
        -0.46f, 0.10f, 0.38f,
        -0.02f, -0.20f, 0.52f,
        0.48f, 0.04f, 0.40f,
    )
    private const val BASE_TOP = 0.08f
    private const val BASE_BOTTOM = 0.46f
    private const val BASE_LEFT = -0.82f
    private const val BASE_RIGHT = 0.86f

    /** Whether (x, y) is inside the cloud's shape. */
    fun inCloud(x: Float, y: Float): Boolean {
        if (y > BASE_BOTTOM) return false
        if (y >= BASE_TOP && x in BASE_LEFT..BASE_RIGHT) {
            // The base's ends are rounded off.
            val r = (BASE_BOTTOM - BASE_TOP) / 2
            val cy = BASE_TOP + r
            if (x < BASE_LEFT + r) return hypot(x - (BASE_LEFT + r), y - cy) <= r
            if (x > BASE_RIGHT - r) return hypot(x - (BASE_RIGHT - r), y - cy) <= r
            return true
        }
        for (i in PUFFS.indices step 3) if (hypot(x - PUFFS[i], y - PUFFS[i + 1]) <= PUFFS[i + 2]) return true
        return false
    }

    /** How many of the cloud's cells hold a dot at [cover] (0..1). */
    fun keep(cover: Double): Double = MIN_KEEP + (1 - MIN_KEEP) * cover.coerceIn(0.0, 1.0)

    /** A steady 0..1 per cell, so the same cover always draws the same dots. */
    private fun hash(i: Int, j: Int): Double {
        var h = i * 374_761_393 + j * 668_265_263
        h = (h xor (h ushr 13)) * 1_274_126_177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16_777_216.0
    }

    /**
     * The cloud in dots for [cover] (0..1): a grid over the cloud's shape, each cell kept or not by
     * the cover (more cloud, more dots), each dot bigger toward the cloud's shaded underside.
     */
    fun cloudDots(cover: Double): List<Dot> {
        val keep = keep(cover)
        val out = ArrayList<Dot>()
        for (j in 0 until GRID) for (i in 0 until GRID) {
            val x = -1 + CELL * (i + 0.5f)
            val y = -1 + CELL * (j + 0.5f)
            if (!inCloud(x, y)) continue
            if (hash(i, j) >= keep) continue
            // Lit from above: small dots on top, full dots along the base.
            val shade = ((y + 0.72f) / 1.18f).coerceIn(0f, 1f)
            out += Dot(x, y, CELL * (0.20f + 0.24f * shade))
        }
        return out
    }

    /** The bold tick for the wind: where it comes from, as on a compass (0 at the top, clockwise). */
    fun windAngle(fromDeg: Double): Double = ((fromDeg % 360) + 360) % 360

    /**
     * The bold tick for the sun: sunrise at 9 o'clock, over the top at midday, sunset at 3 o'clock;
     * between sunset and the next sunrise it goes on round the bottom.
     */
    fun sunAngle(now: Long, sunrise: Long, sunset: Long, nextSunrise: Long? = null): Double {
        if (sunset <= sunrise) return 0.0
        return when {
            now in sunrise..sunset -> 270 + 180.0 * (now - sunrise) / (sunset - sunrise)
            now > sunset -> {
                val next = nextSunrise ?: (sunrise + 86_400_000L)
                if (next <= sunset) 90.0 else 90 + 180.0 * ((now - sunset).toDouble() / (next - sunset)).coerceIn(0.0, 1.0)
            }
            else -> {
                // Before today's sunrise: the night since yesterday's sunset.
                val prevSet = sunset - 86_400_000L
                90 + 180.0 * ((now - prevSet).toDouble() / (sunrise - prevSet)).coerceIn(0.0, 1.0)
            }
        } % 360
    }

    /** The bold tick for humidity: the % of the way round the ring. */
    fun humidityAngle(pct: Int): Double = pct.coerceIn(0, 100) * 3.6

    /** One bar of the hourly strip: when, its temperature (°C), whether it's now or the day's high, and its precipitation (mm). */
    data class Bar(val time: Long, val tempC: Double, val now: Boolean, val high: Boolean, val precipMm: Double = 0.0)

    private const val HOUR = 3_600_000L

    /**
     * The strip: now (at [nowTempC]), then the next [n] - 1 whole hours. The bar at the day's high
     * hour is bold when it's ahead; once the high has passed, the warmest hour still to come is.
     */
    fun strip(hourly: List<HourPoint>, now: Long, nowTempC: Double, utcOffsetSec: Int, n: Int = 9): List<Bar> {
        val next = (Math.floorDiv(now, HOUR) + 1) * HOUR
        val times = listOf(now) + (0 until n - 1).map { next + it * HOUR }
        val temps = times.mapIndexed { k, t ->
            if (k == 0) nowTempC else hourly.firstOrNull { abs(it.time - t) < HOUR / 2 }?.tempC
        }
        // Each bar's precipitation: the hour it falls in (now: the current hour).
        fun precipAt(t: Long) = hourly.lastOrNull { it.time <= t && t < it.time + HOUR }?.precipMm ?: 0.0
        val bars = times.indices.filter { temps[it] != null }.map { times[it] to temps[it]!! }
        if (bars.isEmpty()) return emptyList()
        val off = utcOffsetSec * 1000L
        val today = Math.floorDiv(now + off, 86_400_000L)
        val todays = hourly.filter { Math.floorDiv(it.time + off, 86_400_000L) == today }
        val dayHigh = todays.maxByOrNull { it.tempC }
        val highAt = dayHigh?.time?.takeIf { t -> bars.drop(1).any { abs(it.first - t) < HOUR / 2 } }
            ?: bars.drop(1).maxByOrNull { it.second }?.first
        return bars.mapIndexed { k, (t, c) ->
            Bar(t, c, now = k == 0, high = k > 0 && highAt != null && abs(t - highAt) < HOUR / 2, precipMm = precipAt(t))
        }
    }
}
