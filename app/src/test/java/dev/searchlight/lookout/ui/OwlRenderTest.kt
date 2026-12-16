package dev.searchlight.lookout.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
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
 * Draws the bubble characters straight into bitmaps (no window, no Compose runtime) at the real
 * bubble size for a few screen densities, to check they read at ~56 dp. Opt-in: LOOKOUT_SNAPSHOTS=1.
 * Output: app/build/snapshots/owl_*.png
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class OwlRenderTest {
    @Before fun gate() = Assume.assumeTrue(System.getenv("LOOKOUT_SNAPSHOTS") != null)

    private var states = listOf(
        "idle" to Triple(JuiceLook(owl = true), OwlLight.IDLE, 0f),
        "first tap" to Triple(JuiceLook(owl = true), OwlLight.IDLE + (1 - OwlLight.IDLE) * 0.85f, 0f),
        "alert" to Triple(JuiceLook(owl = true, glow = true), 1f, 0f),
        "sleepy" to Triple(JuiceLook(owl = true, sleepy = true), OwlLight.SLEEPY, 0f),
        "rain" to Triple(JuiceLook(owl = true, umbrella = true), OwlLight.IDLE, 0f),
        "cold" to Triple(JuiceLook(owl = true, scarf = true), OwlLight.IDLE, 0f),
        "sunny" to Triple(JuiceLook(owl = true, sunglasses = true), OwlLight.IDLE, 0f),
        "music" to Triple(JuiceLook(owl = true, headphones = true), OwlLight.IDLE, 0f),
        "drag" to Triple(JuiceLook(owl = true, lifted = true), OwlLight.IDLE, 22f),
        "right edge" to Triple(JuiceLook(owl = true, facingLeft = false), OwlLight.IDLE, 0f),
        "juice" to Triple(JuiceLook(), 0f, 0f),
    )

    private fun render(name: String, sizeDp: Float, density: Float, bg: Color) {
        val cell = (sizeDp * density).toInt()
        val gap = (8 * density).toInt()
        val w = states.size * (cell + gap) + gap
        val h = cell + gap * 2
        val img = ImageBitmap(w, h)
        val canvas = Canvas(img)
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
            drawRect(bg)
            states.forEachIndexed { i, (_, st) ->
                val (look, light, swing) = st
                translate(gap + i * (cell + gap).toFloat(), gap.toFloat()) {
                    val inner = CanvasDrawScope()
                    // draw in a cell-sized scope
                    drawContext.canvas.save()
                    drawContext.canvas.clipRect(0f, 0f, cell.toFloat(), cell.toFloat())
                    inner.draw(Density(density), LayoutDirection.Ltr, drawContext.canvas, Size(cell.toFloat(), cell.toFloat())) {
                        if (look.owl) drawOwl(look, 0f, 0f, light, if (look.lifted) 1f else 0f, swing, 0f)
                        else drawJuice(look, 0f, 0f, 0f, 0f)
                    }
                    drawContext.canvas.restore()
                }
            }
        }
        val out = File("build/snapshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { img.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val baseStates = states

    private fun colourways(portrait: Boolean) = dev.searchlight.lookout.data.OwlColorway.entries.flatMap { c ->
        listOf(
            "${c.key} idle" to Triple(JuiceLook(owl = true, owlColors = c, portrait = portrait), OwlLight.IDLE, 0f),
            "${c.key} alert" to Triple(JuiceLook(owl = true, owlColors = c, portrait = portrait, glow = true), 1f, 0f),
        )
    }

    @Test fun colourwaysAndFraming() {
        states = colourways(false)
        render("owl_colours_large", 140f, 2f, Color(0xFFEEF2F7))
        render("owl_colours_56dp_3x", 56f, 3f, Color(0xFF101418))
        states = colourways(true)
        render("owl_portrait_large", 140f, 2f, Color(0xFFEEF2F7))
        render("owl_portrait_56dp_3x", 56f, 3f, Color(0xFF101418))
        states = baseStates
    }

    @Test fun bubbleSizes() {
        render("owl_56dp_3x_dark", 56f, 3f, Color(0xFF101418))
        render("owl_56dp_3x_light", 56f, 3f, Color(0xFFF2F2F2))
        render("owl_56dp_2.2x_photo", 56f, 2.2f, Color(0xFF7A8E6A))
        render("owl_40dp_3x_dark", 40f, 3f, Color(0xFF101418))
        render("owl_large", 140f, 2f, Color(0xFF55606E))
    }
}
