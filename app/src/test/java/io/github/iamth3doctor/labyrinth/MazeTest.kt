package io.github.iamth3doctor.labyrinth

import io.github.iamth3doctor.labyrinth.maze.CameraRig
import io.github.iamth3doctor.labyrinth.maze.Cell
import io.github.iamth3doctor.labyrinth.maze.DX
import io.github.iamth3doctor.labyrinth.maze.DZ
import io.github.iamth3doctor.labyrinth.maze.Density
import io.github.iamth3doctor.labyrinth.maze.GeometryBuilder
import io.github.iamth3doctor.labyrinth.maze.LEVEL_CLEARANCE
import io.github.iamth3doctor.labyrinth.maze.Maze
import io.github.iamth3doctor.labyrinth.maze.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class MazeTest {

    private fun checkPath(m: Maze) {
        for (i in 1 until m.path.size) {
            val a = m.path[i - 1]
            val b = m.path[i]
            assertEquals("indices contiguous", a.index + 1, b.index)
            assertEquals("next cell lies in the exit direction", a.x + DX[a.dirOut], b.x)
            assertEquals(a.z + DZ[a.dirOut], b.z)
            assertEquals("entered the way we left", a.dirOut, b.dirIn)
            assertEquals("floors meet", a.y1, b.y0, 1e-5f)
            if (a.y0 != a.y1) assertEquals("only straight cells slope", a.dirIn, a.dirOut)
        }
    }

    @Test
    fun pathStaysContinuousForAnHourOfTravel() {
        for (density in Density.values()) {
            val m = Maze(42L + density.ordinal, density)
            val dt = 1.0 / 30
            var frames = 0
            while (m.time < 60 * 60) {
                m.update(dt, 1.45)
                if (frames % 900 == 0) m.reshuffle()
                if (frames % 97 == 0) checkPath(m)
                frames++
            }
            checkPath(m)
            assertTrue("travelled far", m.s > 4000)
            val rate = m.forcedOverlaps.toDouble() / m.decisions
            assertTrue("generator rarely boxed in ($rate) for $density", rate < 0.02)
        }
    }

    @Test
    fun visibleCorridorNeverOverlapsItself() {
        val m = Maze(7L)
        repeat(30 * 60 * 20) {
            m.update(1.0 / 30, 0.85)
            val seen = HashSet<Long>()
            for (c in m.visible) assertTrue("path cell drawn twice", seen.add(c.key))
            for (c in m.visibleStubs) assertTrue("stub collides", seen.add(c.key))
        }
    }

    @Test
    fun liveCorridorKeepsLevelsApart() {
        // Where the path crosses itself (Penrose loops), the two levels must clear each other.
        val m = Maze(99L, Density.DENSE)
        repeat(30 * 60 * 20) {
            m.update(1.0 / 30, 1.2)
            val byKey = HashMap<Long, MutableList<Cell>>()
            val from = m.s.toInt() - 1
            for (c in m.path) if (c.index >= from && c.dirOut >= 0) byKey.getOrPut(c.key) { mutableListOf() }.add(c)
            var overlaps = 0
            for (cells in byKey.values) for (i in cells.indices) for (j in i + 1 until cells.size) {
                if (abs(cells[i].centerY - cells[j].centerY) < LEVEL_CLEARANCE) overlaps++
            }
            assertTrue("forced overlaps stay rare", overlaps <= 1)
        }
    }

    @Test
    fun cameraMovesSmoothlyAndNeverRepeats() {
        val m = Maze(1234L)
        val cam = CameraRig()
        val prev = FloatArray(3)
        var first = true
        val signature = StringBuilder()
        repeat(30 * 60 * 10) { f ->
            m.update(1.0 / 30, 0.85)
            cam.update(m, 1f / 30, 0f)
            if (!first) {
                val dx = cam.eye[0] - prev[0]; val dy = cam.eye[1] - prev[1]; val dz = cam.eye[2] - prev[2]
                val step = sqrt(dx * dx + dy * dy + dz * dz)
                assertTrue("no jumps (step=$step at frame $f)", step < 0.12f)
            }
            first = false
            cam.eye.copyInto(prev)
        }
        // Turn sequence over the whole run: no 60-cell window recurs (no loop point).
        val m2 = Maze(5L)
        val turns = ArrayList<Int>()
        var lastIndex = -1
        while (turns.size < 3000) {
            m2.update(1.0 / 30, 1.45)
            for (c in m2.path) if (c.index > lastIndex && c.dirOut >= 0 && c.index < m2.s) {
                turns.add(((c.dirOut - c.dirIn + 5) and 3) * 3 + (if (c.y1 > c.y0) 1 else if (c.y1 < c.y0) 2 else 0))
                lastIndex = c.index
            }
        }
        turns.forEach { signature.append(('a' + it)) }
        val sig = signature.toString()
        val windows = HashSet<String>()
        for (i in 0..sig.length - 60) assertTrue("repeat at $i", windows.add(sig.substring(i, i + 60)))
    }

    @Test
    fun geometryIsFiniteAndBounded() {
        val m = Maze(3L, Density.DENSE)
        val g = GeometryBuilder()
        var maxTris = 0
        repeat(30 * 120) {
            m.update(1.0 / 30, 1.0)
            if (it % 400 == 0) m.reshuffle()
            g.build(m, Theme.NEON)
            for (i in 0 until g.triFloats) assertTrue(g.tris[i].isFinite())
            for (i in 0 until g.lineFloats) assertTrue(g.lines[i].isFinite())
            maxTris = maxOf(maxTris, g.triFloats / 18)
        }
        assertTrue("cheap enough for a phone ($maxTris tris)", maxTris < 3000)
    }

    @Test
    fun reshuffleChangesTheCorridorAhead() {
        val m = Maze(11L)
        repeat(90) { m.update(1.0 / 30, 0.85) }
        val before = m.path.filter { it.index > m.s + 3 }.map { it.key }
        m.reshuffle()
        m.update(1.0 / 30, 0.85)
        val after = m.path.filter { it.index > m.s + 3 }.map { it.key }
        assertTrue("layout ahead changed", before != after)
        assertTrue("old section is dissolving", m.dying.isNotEmpty())
    }
}
