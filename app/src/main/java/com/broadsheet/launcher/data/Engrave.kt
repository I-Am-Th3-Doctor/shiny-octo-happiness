package com.broadsheet.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import com.broadsheet.launcher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Image processing for the picture tile. All outputs are 8-bit grey images where
 * 0 = ink and 255 = paper; the UI maps those two ends onto the current palette.
 */
object Engrave {
    private const val MAX_W = 1000

    fun pictureFile(context: Context) = File(context.filesDir, "picture.png")

    /** Day image: the user's engraved photo if they set one, otherwise the bundled engraving. */
    suspend fun loadDay(context: Context, custom: Boolean): Bitmap = withContext(Dispatchers.Default) {
        val f = pictureFile(context)
        if (custom && f.exists()) BitmapFactory.decodeFile(f.path)
        else BitmapFactory.decodeResource(context.resources, R.drawable.engraving_default, BitmapFactory.Options().apply { inScaled = false })
    }

    /** Converts a photo to an engraved / newsprint look and saves it for the picture tile. */
    suspend fun importPhoto(context: Context, uri: Uri, maxW: Int = MAX_W, out: File = pictureFile(context)): Boolean =
        withContext(Dispatchers.Default) {
            try {
                val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    if (w > maxW) d.setTargetSize(maxW, info.size.height * maxW / w)
                }
                val engraved = engrave(src)
                out.outputStream().use { engraved.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            } catch (_: Exception) { false }
        }

    private fun luminance(src: Bitmap): Pair<FloatArray, Int> {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.copy(Bitmap.Config.ARGB_8888, false).getPixels(px, 0, w, 0, 0, w, h)
        val lum = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            val a = (c ushr 24 and 0xFF) / 255f
            val l = (0.299f * (c shr 16 and 0xFF) + 0.587f * (c shr 8 and 0xFF) + 0.114f * (c and 0xFF)) / 255f
            lum[i] = l * a + (1 - a)  // transparent -> paper
        }
        return lum to w
    }

    /**
     * Line engraving: a single screen of parallel lines at 30°, each line swelling where the
     * photo is dark, with a gentle hand-cut wobble. Supersampled 2x for smooth line edges.
     */
    fun engrave(src: Bitmap): Bitmap {
        val (lumRaw, w) = luminance(src)
        val h = lumRaw.size / w
        // Contrast stretch on the 2nd..98th percentile.
        val sorted = lumRaw.copyOf().also { it.sort() }
        val lo = sorted[(sorted.size * 0.02).toInt()]
        val hi = sorted[(sorted.size * 0.98).toInt().coerceAtMost(sorted.size - 1)]
        val range = max(0.05f, hi - lo)
        val period = max(4f, w / 160f)
        val th = (30.0 * PI / 180).toFloat()
        val sn = sin(th); val cs = cos(th)
        val out = IntArray(w * h)
        val ss = 2
        for (y in 0 until h) for (x in 0 until w) {
            val tone = 1f - ((lumRaw[y * w + x] - lo) / range).coerceIn(0f, 1f) // 1 = dark
            var inkCount = 0
            for (sy in 0 until ss) for (sx in 0 until ss) {
                val fx = x + (sx + 0.5f) / ss
                val fy = y + (sy + 0.5f) / ss
                val u = -fx * sn + fy * cs + 0.6f * period * 0.15f * sin(fx / (period * 6f))
                val phase = ((u / period) % 1f + 1f) % 1f
                val dist = abs(phase - 0.5f) * 2f
                if (dist > 1f - tone * 1.02f) inkCount++
            }
            val g = 255 - inkCount * 255 / (ss * ss)
            out[y * w + x] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Night image, printed the way an e-reader prints in dark mode: tones inverted, then
     * Floyd–Steinberg dithered to pure black and white.
     */
    fun nightDither(day: Bitmap): Bitmap {
        val (lum, w) = luminance(day)
        val h = lum.size / w
        val buf = FloatArray(lum.size) { 1f - lum[it] }
        val out = IntArray(lum.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val old = buf[i]
            val v = if (old >= 0.5f) 1f else 0f
            val err = old - v
            if (x + 1 < w) buf[i + 1] += err * 7 / 16
            if (y + 1 < h) {
                if (x > 0) buf[i + w - 1] += err * 3 / 16
                buf[i + w] += err * 5 / 16
                if (x + 1 < w) buf[i + w + 1] += err * 1 / 16
            }
            val g = if (v > 0f) 255 else 0
            out[i] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
