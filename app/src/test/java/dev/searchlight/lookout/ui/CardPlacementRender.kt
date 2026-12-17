package dev.searchlight.lookout.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Diagram of where the compact search card lands for bubble positions on the inner and cover
 * screens (with and without the keyboard). Opt-in: LOOKOUT_SNAPSHOTS=1 → build/snapshots/card_placement.png
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CardPlacementRender {
    @Before fun gate() = Assume.assumeTrue(System.getenv("LOOKOUT_SNAPSHOTS") != null)

    @Test fun render() {
        val k = 0.5f // px per dp in the diagram
        val screens = listOf("inner" to Size(840f, 940f), "cover" to Size(400f, 880f))
        val cases = listOf("left" to (0f to 280f), "right" to (1f to 280f), "bottom-left" to (0f to -150f), "mid" to (0.5f to 420f),
            "top-right" to (1f to 20f), "left + keyboard" to (0f to 380f))
        val gap = 20f
        val cellW = screens.sumOf { it.second.width.toDouble() }.toFloat() * k + gap * 3
        val w = (cases.size * (840f * k + gap) + gap).toInt()
        val h = (screens.size * (940f * k + gap) + gap).toInt()
        val img = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat())) {
            drawRect(Color(0xFFEDEDED))
            screens.forEachIndexed { si, (_, sz) ->
                cases.forEachIndexed { ci, (_, c) ->
                    val (fx, yy) = c
                    val ime = if (ci == cases.lastIndex) sz.height * 0.38f else 0f
                    translate(gap + ci * (840f * k + gap), gap + si * (940f * k + gap)) {
                        val sw = sz.width; val sh = sz.height
                        drawRect(Color(0xFF8FA6B8), size = Size(sw * k, sh * k)) // "the app"
                        if (ime > 0) drawRect(Color(0xFF444444), Offset(0f, (sh - ime) * k), Size(sw * k, ime * k))
                        val b = 56f
                        val bx = (sw - b) * fx
                        val by = if (yy < 0) sh + yy else yy
                        val m = 12f; val top = 36f
                        val bottom = sh - maxOf(ime, 24f) - m
                        val cw = CardLayout.cardWidth(sw, m, 520f)
                        val ch = 64f + 60f * 5
                        val p = CardLayout.place(sw, bx, by, b, b, cw, ch, m, top, bottom, gap = 8f, decideBottom = sh - 24f - m)
                        drawRoundRect(Color(0xFFF6F2EA), Offset(p.left * k, p.top * k), Size(cw * k, ch * k), CornerRadius(30f * k))
                        drawRoundRect(Color(0xFF1B2A4A), Offset(p.left * k, p.top * k), Size(cw * k, ch * k), CornerRadius(30f * k), style = Stroke(2f))
                        drawRoundRect(Color(0xFFDDDDDD), Offset((p.left + 8) * k, (p.top + 8) * k), Size((cw - 16) * k, 50f * k), CornerRadius(25f * k))
                        drawCircle(Color.White, b / 2 * k + 2f, Offset((bx + b / 2) * k, (by + b / 2) * k))
                        drawCircle(Color(0xFF1B2A4A), b / 2 * k, Offset((bx + b / 2) * k, (by + b / 2) * k))
                        drawCircle(Color(0xFFF2A900), 7f * k, Offset((bx + b / 2) * k, (by + b / 2) * k))
                    }
                }
            }
        }
        val out = File("build/snapshots").apply { mkdirs() }
        File(out, "card_placement.png").outputStream().use { img.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
