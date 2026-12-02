package io.github.iamth3doctor.searchlight.wallpaper

import kotlin.math.max
import kotlin.math.min

/**
 * Searchlight's own wallpapers: natural scenes painted from code (tools/wallpapers/make_wallpapers.py),
 * shipped in assets/wallpapers at 2000 x 2400, wide enough for the unfolded screen and tall enough
 * for the folded one, so either only ever crops them.
 */
enum class Bundled(val id: String) {
    CUMULUS("cumulus"),
    CIRRUS("cirrus"),
    RIDGELINE("ridgeline"),
    STILL_LAKE("still_lake"),
    DAWN_HAZE("dawn_haze"),
    NIGHT_RIDGE("night_ridge");

    val key: String get() = WallpaperKeys.BUNDLED + id
    val asset: String get() = "wallpapers/$id.jpg"

    companion object {
        fun of(key: String?): Bundled? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A wallpaper Searchlight can set, as a saved key: "bundled:<id>" for one of its own, or
 * "photo:<file>" for a photo the user picked and cropped (kept in the app's files).
 */
object WallpaperKeys {
    const val BUNDLED = "bundled:"
    const val PHOTO = "photo:"
    private val SAFE_NAME = Regex("[A-Za-z0-9_.-]+")

    fun photo(fileName: String) = PHOTO + fileName

    /** The photo's file name, or null for anything else (or a name that isn't a plain file name). */
    fun photoFile(key: String?): String? =
        key?.takeIf { it.startsWith(PHOTO) }?.removePrefix(PHOTO)?.takeIf { it.matches(SAFE_NAME) && it != "." && it != ".." }

    fun isKnown(key: String?): Boolean = Bundled.of(key) != null || photoFile(key) != null
}

/** Where a wallpaper is set. */
enum class Screens(val home: Boolean, val lock: Boolean) {
    HOME(true, false),
    LOCK(false, true),
    BOTH(true, true),
}

object DayNight {
    /** The wallpaper the theme calls for: night's at night, day's by day; one alone serves both. */
    fun pick(day: String?, night: String?, isNight: Boolean): String? =
        if (isNight) night ?: day else day ?: night
}

/** A rectangle in plain numbers (so the crop math runs in unit tests). */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
}

/**
 * The crop: the photo is cut to the widest of the phone's screens (unfolded, on a foldable), so
 * every screen only crops the result further, centred, and none ever stretches it or shows bars.
 */
object CropMath {
    /** A tall phone's shape, for when no screen size is known. */
    const val FALLBACK_ASPECT = 9f / 19.5f

    /** Each screen as portrait width / height. */
    fun portraitAspects(screens: List<Pair<Int, Int>>): List<Float> =
        screens.filter { it.first > 0 && it.second > 0 }
            .map { (w, h) -> min(w, h).toFloat() / max(w, h) }

    /** The crop's shape (width / height): the widest screen's. */
    fun cropAspect(screens: List<Pair<Int, Int>>): Float = portraitAspects(screens).maxOrNull() ?: FALLBACK_ASPECT

    /** The narrowest screen's shape, when it's clearly narrower than the crop (shown inside it); else null. */
    fun innerAspect(screens: List<Pair<Int, Int>>): Float? {
        val a = portraitAspects(screens)
        val lo = a.minOrNull() ?: return null
        val hi = a.max()
        return lo.takeIf { it < hi * 0.96f }
    }

    /** The largest box of [aspect] inside [area], centred in it. */
    fun frame(area: Box, aspect: Float): Box {
        var w = area.width
        var h = w / aspect
        if (h > area.height) {
            h = area.height
            w = h * aspect
        }
        return Box(area.centerX - w / 2, area.centerY - h / 2, area.centerX + w / 2, area.centerY + h / 2)
    }

    /** A box of [aspect] as tall as [outer], centred in it (the narrower screen's share of the crop). */
    fun inner(outer: Box, aspect: Float): Box {
        val w = min(outer.width, outer.height * aspect)
        return Box(outer.centerX - w / 2, outer.top, outer.centerX + w / 2, outer.bottom)
    }

    /** The smallest scale at which an image of [imgW] x [imgH] covers [frame]. */
    fun coverScale(imgW: Float, imgH: Float, frame: Box): Float = max(frame.width / imgW, frame.height / imgH)

    /**
     * Where the image's left (or top) edge may go, scaled to [size] on screen, so it still covers
     * the frame from [lo] to [hi].
     */
    fun clampEdge(edge: Float, size: Float, lo: Float, hi: Float): Float = edge.coerceIn(hi - size, lo)

    /** The frame in the image's own pixels, for an image drawn at [scale] with its corner at ([x], [y]). */
    fun cropInImage(frame: Box, x: Float, y: Float, scale: Float, imgW: Int, imgH: Int): Box = Box(
        ((frame.left - x) / scale).coerceIn(0f, imgW.toFloat()),
        ((frame.top - y) / scale).coerceIn(0f, imgH.toFloat()),
        ((frame.right - x) / scale).coerceIn(0f, imgW.toFloat()),
        ((frame.bottom - y) / scale).coerceIn(0f, imgH.toFloat()),
    )

    /** The saved size: the crop, brought down (never up) to [maxHeight] tall, its shape kept. */
    fun outputSize(crop: Box, maxHeight: Int): Pair<Int, Int> {
        val s = min(1f, maxHeight / crop.height)
        return max(1, (crop.width * s).toInt()) to max(1, (crop.height * s).toInt())
    }

    /** The largest power of two to decode an image of [w] x [h] at, still covering [needW] x [needH]. */
    fun sampleSize(w: Int, h: Int, needW: Int, needH: Int): Int {
        var s = 1
        while (w / (s * 2) >= needW && h / (s * 2) >= needH) s *= 2
        return s
    }
}
