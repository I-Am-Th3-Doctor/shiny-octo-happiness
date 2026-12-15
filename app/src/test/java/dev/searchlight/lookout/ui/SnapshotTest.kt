package dev.searchlight.lookout.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders previews to app/build/snapshots. Opt-in via LOOKOUT_SNAPSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class SnapshotTest {
    @get:Rule val rule = createComposeRule()

    @Before fun gate() = Assume.assumeTrue(System.getenv("LOOKOUT_SNAPSHOTS") != null)

    private fun snap(name: String, content: @Composable () -> Unit) {
        rule.setContent(content)
        rule.mainClock.advanceTimeBy(1200)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("build/snapshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun juiceGallery() = snap("juice") {
        Column(Modifier.background(Color(0xFF101010)).padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf(
                    "idle" to JuiceLook(),
                    "search" to JuiceLook(glow = true),
                    "sunny" to JuiceLook(sunglasses = true, facingLeft = false),
                    "cold" to JuiceLook(scarf = true),
                ).forEach { (n, l) -> Column { Juice(l, Modifier.size(84.dp), animate = false); Text(n, color = Color.White, fontSize = 11.sp) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf(
                    "rain" to JuiceLook(umbrella = true),
                    "music" to JuiceLook(headphones = true),
                    "night" to JuiceLook(sleepy = true),
                    "small" to JuiceLook(glow = true),
                ).forEach { (n, l) ->
                    Column { Juice(l, Modifier.size(if (n == "small") 44.dp else 84.dp), animate = false); Text(n, color = Color.White, fontSize = 11.sp) }
                }
            }
        }
    }

    @Test fun pillStates() = snap("pill") {
        Column(Modifier.background(Color(0xFF3A4A5A)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(380.dp, 50.dp)) { PillHost(PillGeo(112f, 34f, 400f), true, false, {}, { _, _ -> }, {}) }
            Box(Modifier.size(380.dp, 50.dp)) { PillHost(PillGeo(112f, 34f, 400f), true, true, {}, { _, _ -> }, {}) }
        }
    }
}
