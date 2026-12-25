package io.github.iamth3doctor.searchlight.island

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * What the home screen's island shows, as plain data (JVM-tested): the live activities in
 * priority order, the carousel between them, times, colours, the weather look and where the
 * pill sits.
 */
object IslandModel {

    /**
     * The kinds of live activity, most important first: a call, then a ringing alarm, a timer
     * or stopwatch, the screen being recorded, media, navigation, a live update (scores and the
     * like), charging, a Bluetooth device connecting, a notification, and (when the island is
     * set to show it while idle) the weather.
     */
    enum class Kind { CALL, ALARM, TIMER, RECORDING, MEDIA, NAVIGATION, LIVE, CHARGING, BLUETOOTH, NOTIFICATION, WEATHER }

    /** One live activity: its [kind] and a [key] that stays the same while it's the same thing. */
    data class Item(val kind: Kind, val key: String)

    /** The queue: by kind's priority; within a kind, in the order given. */
    fun order(items: List<Item>): List<Item> = items.withIndex()
        .sortedWith(compareBy({ it.value.kind.ordinal }, { it.index }))
        .map { it.value }

    /**
     * Which item is in front: the one the carousel was turned to ([pinned]), while it's still
     * there and nothing more important than it has arrived since ([arrived]); else the first.
     */
    fun front(queue: List<Item>, pinned: String?, arrived: Set<String>): Int {
        val i = queue.indexOfFirst { it.key == pinned }
        if (i < 0) return 0
        val more = queue.subList(0, i).any { it.key in arrived }
        return if (more) 0 else i
    }

    /**
     * While the card is open the carousel holds still: what was there keeps its place, and what
     * arrives goes after the rest of its kind (it doesn't jump in ahead of the one being read).
     * Kinds keep their priority order.
     */
    fun stable(queue: List<Item>, previous: List<String>): List<Item> {
        val at = HashMap<String, Int>(previous.size * 2)
        previous.forEachIndexed { i, k -> at[k] = i }
        return queue.withIndex()
            .sortedWith(compareBy({ it.value.kind.ordinal }, { at[it.value.key] ?: Int.MAX_VALUE }, { it.index }))
            .map { it.value }
    }

    /**
     * The open card's notification [removed] went (dismissed, or cleared by its own action or
     * app): the next notification after it in [previous] that's still in [current], wrapping
     * round to the first (or one that just arrived); null when none is left (then the island
     * collapses).
     */
    fun nextAfterRemoval(previous: List<Item>, current: List<Item>, removed: String): String? {
        val present = current.mapTo(HashSet()) { it.key }
        val i = previous.indexOfFirst { it.key == removed }
        val n = previous.size
        for (step in 1..n) {
            val item = previous[Math.floorMod((if (i < 0) -1 else i) + step, n)]
            if (item.key != removed && item.kind == Kind.NOTIFICATION && item.key in present) return item.key
        }
        return current.firstOrNull { it.kind == Kind.NOTIFICATION && it.key != removed }?.key
    }

    /** The carousel turned by [step] (±1) from [index] among [size] items, wrapping round. */
    fun turn(index: Int, size: Int, step: Int): Int = if (size <= 0) 0 else Math.floorMod(index + step, size)

    /**
     * Media shows when the tile was dragged into the island ([docked]), or when it's playing
     * with no Music tile in the strip to show it (with the tile there, the tile is where it
     * plays until it's dragged up).
     */
    fun mediaShows(playing: Boolean, docked: Boolean, tileShown: Boolean): Boolean = docked || (playing && !tileShown)

    /** "4:05", "1:02:03": the time left until [endsAt] at [now], never below zero. */
    fun timeLeft(endsAt: Long, now: Long): String = clock((endsAt - now + 999) / 1000)

    /** "0:42", "1:02:03": the time since [since] (a stopwatch, a call), never below zero. */
    fun elapsed(since: Long, now: Long): String = clock((now - since) / 1000)

    private fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** "1:23 / 3:45" style position of a track; minutes:seconds. */
    fun trackTime(ms: Long): String = clock(ms / 1000)

    /**
     * How strongly the island calls a dragged card in: 0 far away, rising to 1 as the finger
     * nears it. [armedPx]: within this the drop lands in the island.
     */
    fun pull(distancePx: Float, armedPx: Float, reachPx: Float): Float =
        (1f - ((distancePx - armedPx) / (reachPx - armedPx))).coerceIn(0f, 1f)

    /**
     * The island steps out of the way when the status bar is hidden (something full screen) and
     * in landscape on a phone-sized screen. A big screen in landscape (the Fold's inner display
     * turned sideways) keeps it: there's room.
     */
    fun autoHidden(statusBarVisible: Boolean, landscape: Boolean, smallestWidthDp: Int): Boolean =
        !statusBarVisible || (landscape && smallestWidthDp < 600)

    /**
     * Where the pill's centre goes across the screen: under the camera cutout when the cutout is
     * near the middle of the top edge (within a fifth of the width), else the screen's middle.
     * In px of the screen.
     */
    fun centreX(screenWidth: Int, cutoutLeft: Int?, cutoutRight: Int?): Float {
        val middle = screenWidth / 2f
        val cutout = if (cutoutLeft != null && cutoutRight != null && cutoutRight > cutoutLeft) (cutoutLeft + cutoutRight) / 2f else null
        val base = if (cutout != null && abs(cutout - middle) <= screenWidth / 5f) cutout else middle
        return base
    }


    // ------------------------------------------------------------------ colours

    /** An app's own colours for its island: background and text, ARGB. */
    data class AppColors(val background: Int, val text: Int)

    /** Kept as "package|background|text" (hex ARGB). */
    fun parseAppColors(entries: Set<String>): Map<String, AppColors> = entries.mapNotNull { e ->
        val p = e.split('|')
        if (p.size != 3 || p[0].isBlank()) return@mapNotNull null
        val bg = p[1].toLongOrNull(16)?.toInt() ?: return@mapNotNull null
        val fg = p[2].toLongOrNull(16)?.toInt() ?: return@mapNotNull null
        p[0] to AppColors(bg, fg)
    }.toMap()

    fun formatAppColors(pkg: String, c: AppColors): String =
        "$pkg|${Integer.toHexString(c.background)}|${Integer.toHexString(c.text)}"

    /** White or near-black text, whichever reads better on [bg]. */
    fun readableOn(bg: Int): Int = if (luminance(bg) > 0.45) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()

    fun luminance(c: Int): Double {
        fun ch(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    /**
     * The artwork's most vivid colour, for the waveform and accents: from a few pixels, the most
     * saturated one that's neither near-black nor near-white; null for a grey picture.
     */
    fun vivid(pixels: IntArray): Int? {
        var best: Int? = null
        var bestScore = 0.18
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            if (hi < 60 || lo > 225) continue
            val sat = (hi - lo) / hi.toDouble()
            val score = sat * (0.6 + 0.4 * (hi / 255.0))
            if (score > bestScore) { bestScore = score; best = p or 0xFF000000.toInt() }
        }
        return best?.let { lift(it) }
    }

    /** A colour bright enough to read on the black pill. */
    fun lift(c: Int): Int {
        var r = (c shr 16) and 0xFF
        var g = (c shr 8) and 0xFF
        var b = c and 0xFF
        val hi = max(r, max(g, b)).coerceAtLeast(1)
        if (hi < 170) {
            val k = 170.0 / hi
            r = (r * k).toInt().coerceAtMost(255); g = (g * k).toInt().coerceAtMost(255); b = (b * k).toInt().coerceAtMost(255)
        }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    // ------------------------------------------------------------------ weather

    /** The island's weather look, from the same condition codes the living scene uses. */
    enum class WeatherLook(val top: Int, val bottom: Int, val accent: Int) {
        CLEAR_DAY(0xFF1E6FD9.toInt(), 0xFFF2A93B.toInt(), 0xFFFFD34D.toInt()),
        CLEAR_NIGHT(0xFF0B1433.toInt(), 0xFF27306B.toInt(), 0xFFC9D3FF.toInt()),
        CLOUD(0xFF39424E.toInt(), 0xFF5E6A78.toInt(), 0xFFDDE3EA.toInt()),
        FOG(0xFF5A5F66.toInt(), 0xFF8A8F96.toInt(), 0xFFE8E8E8.toInt()),
        RAIN(0xFF0F2A4A.toInt(), 0xFF2D5D8C.toInt(), 0xFF7CC4FF.toInt()),
        SNOW(0xFF6F8FB3.toInt(), 0xFFBFD6EE.toInt(), 0xFFFFFFFF.toInt()),
        STORM(0xFF1B1030.toInt(), 0xFF4A2F6B.toInt(), 0xFFFFE066.toInt()),
    }

    /** [code]: WMO weather code; [falling]: rain or snow is coming down now (the scene's rule). */
    fun weatherLook(code: Int, isDay: Boolean, falling: Boolean): WeatherLook = when {
        code in 95..99 -> WeatherLook.STORM
        falling && (code in 71..77 || code == 85 || code == 86) -> WeatherLook.SNOW
        falling -> WeatherLook.RAIN
        code == 45 || code == 48 -> WeatherLook.FOG
        code == 0 || code == 1 -> if (isDay) WeatherLook.CLEAR_DAY else WeatherLook.CLEAR_NIGHT
        else -> if (isDay) WeatherLook.CLOUD else WeatherLook.CLEAR_NIGHT.takeIf { code == 2 } ?: WeatherLook.CLOUD
    }

    /** What the idle island does: nothing, a small pill, or the weather. */
    enum class Idle { HIDDEN, MINIMAL, WEATHER }

    /** While the app drawer, search or the keyboard is up: the small pill, or out of the way. */
    enum class Busy { SMALL, HIDE }

    /**
     * Busy (drawer, search, keyboard), the island hides when set to, unless something there
     * still wants its controls (media playing, a call).
     */
    fun hiddenWhileBusy(setting: Busy, needsControls: Boolean): Boolean = setting == Busy.HIDE && !needsControls
}
