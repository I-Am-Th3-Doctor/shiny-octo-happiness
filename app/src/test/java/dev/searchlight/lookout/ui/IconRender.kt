package dev.searchlight.lookout.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the launcher icon layers. Opt-in: LOOKOUT_SNAPSHOTS=1 → build/snapshots/icon.png */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class IconRender {
    @Before fun gate() = Assume.assumeTrue(System.getenv("LOOKOUT_SNAPSHOTS") != null)

    @Test fun render() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val size = 432
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        listOf(dev.searchlight.lookout.R.drawable.ic_launcher_background, dev.searchlight.lookout.R.drawable.ic_launcher_foreground).forEach {
            val d = ctx.getDrawable(it)!!
            d.setBounds(0, 0, size, size); d.draw(c)
        }
        File("build/snapshots").mkdirs()
        File("build/snapshots/icon.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
