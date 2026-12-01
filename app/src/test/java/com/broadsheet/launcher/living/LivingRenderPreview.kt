package com.broadsheet.launcher.living

import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.weather.LivingScene
import com.broadsheet.launcher.ui.LivingEngraving
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Writes sample prints to build/outputs/living/ for a visual check. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LivingRenderPreview {
    private fun scene(dl: Double = 1.0, sunY: Double = 0.18, sunX: Double = 0.62, sun: Boolean = true, moon: Boolean = false,
                      elong: Double = 60.0, cover: Double = 0.0, dark: Double = 0.0, rain: Int = 0, snow: Int = 0, fog: Boolean = false) =
        LivingScene(dl, sun, sunX, sunY, moon, 0.35, 0.22, elong, cover, dark, rain, snow, fog)

    @Test fun samples() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File("build/outputs/living").apply { mkdirs() }
        val cases = mapOf(
            "1_clear_afternoon" to scene(),
            "2_partly" to scene(cover = 0.45, dark = 0.2),
            "3_overcast" to scene(cover = 0.97, dark = 0.6, sun = false),
            "4_rain" to scene(cover = 0.95, dark = 0.65, sun = false, rain = 1),
            "5_heavy_rain" to scene(cover = 1.0, dark = 0.85, sun = false, rain = 3),
            "6_snow" to scene(cover = 0.97, dark = 0.6, sun = false, snow = 2),
            "7_fog" to scene(fog = true, sunY = 0.25, sun = false),
            "8_dawn" to scene(dl = 0.55, sunY = 0.40, sunX = 0.12),
            "9_night_crescent" to scene(dl = 0.0, sun = false, moon = true, elong = 60.0),
            "10_night_full" to scene(dl = 0.0, sun = false, moon = true, elong = 180.0),
        )
        for ((name, s) in cases) {
            val t0 = System.nanoTime()
            val b = LivingEngraving.render(ctx, s, 900, 600, lightInk = false)
            println("RENDER $name ${(System.nanoTime() - t0) / 1_000_000} ms")
            File(dir, "$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val n = LivingEngraving.render(ctx, cases.getValue("9_night_crescent"), 900, 600, lightInk = true)
        File(dir, "11_night_print_crescent.png").outputStream().use { n.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
