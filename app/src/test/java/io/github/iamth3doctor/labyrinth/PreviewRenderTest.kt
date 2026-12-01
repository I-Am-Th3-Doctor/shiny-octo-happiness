package io.github.iamth3doctor.labyrinth

import io.github.iamth3doctor.labyrinth.maze.CameraRig
import io.github.iamth3doctor.labyrinth.maze.Density
import io.github.iamth3doctor.labyrinth.maze.GeometryBuilder
import io.github.iamth3doctor.labyrinth.maze.Mat4
import io.github.iamth3doctor.labyrinth.maze.Maze
import io.github.iamth3doctor.labyrinth.maze.Theme
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Renders the real maze geometry with a tiny software rasterizer (same fog maths as the GL
 * shader) so the look can be checked without a phone. Opt-in:
 *   ./gradlew testDebugUnitTest --tests '*PreviewRenderTest*' -PpreviewDir=/some/dir
 */
class PreviewRenderTest {

    private val dir = System.getProperty("preview.dir").orEmpty()

    @Test
    fun renderContactSheets() {
        assumeTrue(dir.isNotEmpty())
        File(dir).mkdirs()
        // Folded-ish portrait and unfolded near-square.
        for ((name, w, h) in listOf(Triple("folded", 270, 600), Triple("unfolded", 480, 520))) {
            for (theme in Theme.ALL) {
                sheet(File(dir, "${theme.key}_$name.png"), theme, w, h, Density.NORMAL, seed = 21L)
            }
        }
        sheet(File(dir, "dense_neon_folded.png"), Theme.NEON, 270, 600, Density.DENSE, seed = 8L)
        sheet(File(dir, "penrose_ink.png"), Theme.INK, 360, 600, Density.NORMAL, seed = 21L, penrose = true, step = 22)
        sheet(File(dir, "penrose_neon.png"), Theme.NEON, 360, 600, Density.NORMAL, seed = 21L, penrose = true, step = 22)
        sheet(File(dir, "reshuffle_deep.png"), Theme.DEEP, 360, 600, Density.NORMAL, seed = 5L, reshuffleAt = 2, step = 6)
    }

    private fun sheet(
        out: File, theme: Theme, w: Int, h: Int, density: Density, seed: Long,
        penrose: Boolean = false, reshuffleAt: Int = -1, step: Int = 120,
    ) {
        val cols = 4
        val rows = 2
        val img = IntArray(w * cols * h * rows)
        val iw = w * cols
        val maze = Maze(seed, density)
        val cam = CameraRig()
        val geo = GeometryBuilder()
        val r = Raster(w, h)
        var frame = 0
        if (penrose) {
            // Travel until an open (Penrose) section is just ahead.
            while (maze.visible.none { it.open && it.index - maze.s in -0.5..0.5 }) {
                maze.update(1.0 / 30, 0.85); cam.update(maze, 1f / 30, 0f)
            }
        }
        // One panel every `step` frames of travel (~4 seconds by default).
        for (panel in 0 until cols * rows) {
            if (panel == reshuffleAt) maze.reshuffle()
            repeat(step) {
                maze.update(1.0 / 30, 0.85)
                cam.update(maze, 1f / 30, 0f)
                frame++
            }
            geo.build(maze, theme)
            r.draw(geo, cam, theme)
            for (y in 0 until h) for (x in 0 until w) img[((panel / cols) * h + y) * iw + (panel % cols) * w + x] = r.color[y * w + x]
        }
        writePng(out, img, iw, h * rows)
    }

    private fun writePng(f: File, px: IntArray, w: Int, h: Int) {
        val raw = ByteArrayOutputStream()
        DeflaterOutputStream(raw).use { z ->
            val row = ByteArray(1 + w * 3)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val c = px[y * w + x]
                    row[1 + x * 3] = (c shr 16).toByte(); row[2 + x * 3] = (c shr 8).toByte(); row[3 + x * 3] = c.toByte()
                }
                z.write(row)
            }
        }
        DataOutputStream(f.outputStream().buffered()).use { o ->
            o.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
            fun chunk(type: String, data: ByteArray) {
                o.writeInt(data.size)
                val tb = type.toByteArray()
                o.write(tb); o.write(data)
                val crc = CRC32(); crc.update(tb); crc.update(data)
                o.writeInt(crc.value.toInt())
            }
            val hdr = ByteArrayOutputStream()
            DataOutputStream(hdr).apply { writeInt(w); writeInt(h); write(byteArrayOf(8, 2, 0, 0, 0)) }
            chunk("IHDR", hdr.toByteArray())
            chunk("IDAT", raw.toByteArray())
            chunk("IEND", ByteArray(0))
        }
    }

    private class Raster(val w: Int, val h: Int) {
        val color = IntArray(w * h)
        val depth = FloatArray(w * h)
        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val mvp = FloatArray(16)
        private val sx = FloatArray(3); private val sy = FloatArray(3); private val sz = FloatArray(3)
        private val dist = FloatArray(3)

        fun draw(g: GeometryBuilder, cam: CameraRig, t: Theme) {
            val aspect = w.toFloat() / h
            Mat4.perspective(proj, Mat4.fovFor(aspect), aspect, 0.04f, 40f)
            val e = cam.eye; val c = cam.target
            Mat4.lookAt(view, e[0], e[1], e[2], c[0], c[1], c[2])
            Mat4.multiply(mvp, proj, view)
            color.fill(rgb(t.fog[0], t.fog[1], t.fog[2]))
            depth.fill(Float.MAX_VALUE)
            val tr = g.tris
            var i = 0
            while (i < g.triFloats) {
                tri(tr, i, e, t, 0f)
                i += 18
            }
            val ln = g.lines
            i = 0
            while (i < g.lineFloats) {
                line(ln, i, e, t)
                i += 12
            }
        }

        private fun project(v: FloatArray, o: Int, k: Int): Boolean {
            val x = v[o]; val y = v[o + 1]; val z = v[o + 2]
            val cx = mvp[0] * x + mvp[4] * y + mvp[8] * z + mvp[12]
            val cy = mvp[1] * x + mvp[5] * y + mvp[9] * z + mvp[13]
            val cw = mvp[3] * x + mvp[7] * y + mvp[11] * z + mvp[15]
            if (cw < 0.04f) return false
            sx[k] = (cx / cw * 0.5f + 0.5f) * w
            sy[k] = (1f - (cy / cw * 0.5f + 0.5f)) * h
            sz[k] = cw
            return true
        }

        private fun tri(v: FloatArray, o: Int, e: FloatArray, t: Theme, bias: Float) {
            for (k in 0 until 3) {
                if (!project(v, o + k * 6, k)) return
                dist[k] = d3(v, o + k * 6, e)
            }
            val minX = max(0, min(sx[0], min(sx[1], sx[2])).toInt())
            val maxX = min(w - 1, max(sx[0], max(sx[1], sx[2])).toInt() + 1)
            val minY = max(0, min(sy[0], min(sy[1], sy[2])).toInt())
            val maxY = min(h - 1, max(sy[0], max(sy[1], sy[2])).toInt() + 1)
            val area = (sx[1] - sx[0]) * (sy[2] - sy[0]) - (sx[2] - sx[0]) * (sy[1] - sy[0])
            if (abs(area) < 1e-6f) return
            for (py in minY..maxY) for (px in minX..maxX) {
                val x = px + 0.5f; val y = py + 0.5f
                val w0 = ((sx[1] - x) * (sy[2] - y) - (sx[2] - x) * (sy[1] - y)) / area
                val w1 = ((sx[2] - x) * (sy[0] - y) - (sx[0] - x) * (sy[2] - y)) / area
                val w2 = 1 - w0 - w1
                if (w0 < 0 || w1 < 0 || w2 < 0) continue
                val z = 1f / (w0 / sz[0] + w1 / sz[1] + w2 / sz[2]) + bias
                val idx = py * w + px
                if (z >= depth[idx]) continue
                depth[idx] = z
                val dd = w0 * dist[0] + w1 * dist[1] + w2 * dist[2]
                color[idx] = fogged(v[o + 3], v[o + 4], v[o + 5], dd, t)
            }
        }

        private fun line(v: FloatArray, o: Int, e: FloatArray, t: Theme) {
            if (!project(v, o, 0) || !project(v, o + 6, 1)) return
            val d0 = d3(v, o, e); val d1 = d3(v, o + 6, e)
            val n = max(abs(sx[1] - sx[0]), abs(sy[1] - sy[0])).toInt().coerceIn(1, 4000)
            for (k in 0..n) {
                val f = k / n.toFloat()
                val px = (sx[0] + (sx[1] - sx[0]) * f).toInt()
                val py = (sy[0] + (sy[1] - sy[0]) * f).toInt()
                if (px !in 0 until w || py !in 0 until h) continue
                val z = 1f / (1f / sz[0] + (1f / sz[1] - 1f / sz[0]) * f)
                val idx = py * w + px
                if (z > depth[idx] + 0.02f + z * 0.01f) continue
                color[idx] = fogged(v[o + 3], v[o + 4], v[o + 5], d0 + (d1 - d0) * f, t)
            }
        }

        private fun d3(v: FloatArray, o: Int, e: FloatArray): Float {
            val dx = v[o] - e[0]; val dy = v[o + 1] - e[1]; val dz = v[o + 2] - e[2]
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        private fun fogged(r: Float, g: Float, b: Float, d: Float, t: Theme): Int {
            val x = ((d - t.fogStart) / (t.fogEnd - t.fogStart)).coerceIn(0f, 1f)
            val f = x * x * (3 - 2 * x)
            return rgb(r + (t.fog[0] - r) * f, g + (t.fog[1] - g) * f, b + (t.fog[2] - b) * f)
        }

        private fun rgb(r: Float, g: Float, b: Float): Int =
            ((r.coerceIn(0f, 1f) * 255).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255).toInt()
    }
}
