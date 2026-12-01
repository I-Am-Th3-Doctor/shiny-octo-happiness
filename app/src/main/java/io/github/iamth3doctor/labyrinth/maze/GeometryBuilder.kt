package io.github.iamth3doctor.labyrinth.maze

import kotlin.math.sin

/**
 * Turns the maze's visible cells into flat-shaded triangles plus clean edge lines.
 * Rebuilt every frame (a few hundred quads), which makes every wall free to slide,
 * rise, sink or drift on its own.
 *
 * Vertex layout for both arrays: x, y, z, r, g, b.
 */
class GeometryBuilder {
    var tris = FloatArray(32 * 1024)
        private set
    var triFloats = 0
        private set
    var lines = FloatArray(32 * 1024)
        private set
    var lineFloats = 0
        private set

    private lateinit var theme: Theme
    private var time = 0f

    fun build(maze: Maze, theme: Theme) {
        this.theme = theme
        triFloats = 0
        lineFloats = 0
        time = maze.time.toFloat()
        val s = maze.s.toFloat()
        for (c in maze.visible) {
            val d = c.index - s
            val a = maze.appear(c, d)
            if (a > 0.003f) emitCell(c, d, a)
        }
        for (c in maze.visibleStubs) {
            val d = c.index - s
            val a = maze.appear(c, d)
            if (a > 0.003f) emitCell(c, d + c.stubDepth * 0.7f, a)
        }
        // Sections being torn down: they sink/slide/split away where they stood.
        for (c in maze.dying) {
            val d = c.index - s
            if (d < -2f) continue
            val a = maze.appear(c, d)
            if (a <= 0.003f) continue
            emitCell(c, d, a)
            for (st in c.stubs) emitCell(st, d + st.stubDepth * 0.7f, a)
        }
    }

    // ---- per cell --------------------------------------------------------------------------

    private val cx = FloatArray(4)
    private val cz = FloatArray(4)
    private val cy = FloatArray(4)

    private fun emitCell(c: Cell, d: Float, a: Float) {
        val edge = theme.edges[c.tint % theme.edges.size]
        val amp = reformAmp(d)
        val h1 = hash(c.id, 7)

        // Floor: corners shrink toward the centre while the cell forms or dissolves.
        val fx = c.x.toFloat()
        val fz = c.z.toFloat()
        val sc = 0.5f * (if (a < 1f) 0.35f + 0.65f * a else 1f)
        cx[0] = fx - sc; cz[0] = fz - sc
        cx[1] = fx + sc; cz[1] = fz - sc
        cx[2] = fx + sc; cz[2] = fz + sc
        cx[3] = fx - sc; cz[3] = fz + sc
        for (i in 0 until 4) cy[i] = c.drawFloorAt(cx[i], cz[i])
        val floorCol = shade(theme.floor, c.tint, 0f)
        quad(floorCol, edge, a)
        if (c.pattern == 4 && a > 0.6f) {
            // Floor diagonal: a false perspective cue that fights the real one.
            line(cx[0], cy[0] + 0.004f, cz[0], cx[2], cy[2] + 0.004f, cz[2], edge, 0.7f)
        }

        val wallH = if (c.open) PARAPET_H else WALL_H
        if (!c.open) {
            val lift = (h1 - 0.5f) * amp * 0.5f + wallH * (if (c.anim == ANIM_DROP) (1f - a) else 0f)
            val k = if (c.anim == ANIM_RISE) a else 1f
            for (i in 0 until 4) cy[i] = c.drawFloorAt(cx[i], cz[i]) + wallH * k + lift
            quad(shade(theme.ceiling, c.tint, 0f), edge, a)
        }

        val open = c.openMask()
        for (side in 0 until 4) {
            if (open and (1 shl side) != 0) continue
            wall(c, side, wallH, d, a, amp, edge)
        }
    }

    private fun wall(c: Cell, side: Int, h: Float, d: Float, a: Float, amp: Float, edge: FloatArray) {
        val dx = DX[side].toFloat()
        val dz = DZ[side].toFloat()
        val px = -dz
        val pz = dx
        val mx = c.x + 0.5f * dx
        val mz = c.z + 0.5f * dz
        var ax = mx - 0.5f * px; var az = mz - 0.5f * pz
        var bx = mx + 0.5f * px; var bz = mz + 0.5f * pz
        var ya = c.drawFloorAt(ax, az)
        var yb = c.drawFloorAt(bx, bz)
        var top = h

        // Forming / dissolving.
        when (c.anim) {
            ANIM_RISE -> top = h * a
            ANIM_DROP -> { ya += h * (1 - a); yb += h * (1 - a) }
            ANIM_SLIDE -> { bx = ax + (bx - ax) * a; bz = az + (bz - az) * a; yb = ya + (yb - ya) * a }
            else -> { // split: shrink about the panel's middle
                val k = (1 - a) * 0.5f
                val nax = ax + (bx - ax) * k; val naz = az + (bz - az) * k
                val nbx = bx - (bx - ax) * k; val nbz = bz - (bz - az) * k
                val nya = ya + (yb - ya) * k; val nyb = yb - (yb - ya) * k
                ax = nax; az = naz; bx = nbx; bz = nbz; ya = nya; yb = nyb
                top = h * (0.4f + 0.6f * a)
            }
        }

        // Re-forming as you approach: far panels drift along their own plane and up/down,
        // locking into place by the time you're close.
        if (amp > 0f) {
            val wid = c.id * 4 + side
            val n1 = (hash(wid, 1) * 2 - 1) * 0.75f + 0.35f * sin(time * 0.7f + hash(wid, 2) * 6.283f)
            val n2 = (hash(wid, 3) * 2 - 1) * 0.6f + 0.3f * sin(time * 0.55f + hash(wid, 4) * 6.283f)
            val slide = n1 * amp * 0.7f
            ax += px * slide; az += pz * slide
            bx += px * slide; bz += pz * slide
            val lift = n2 * amp * 0.55f
            ya += lift; yb += lift
        }

        val col = shade(if (side and 1 == 0) theme.wallA else theme.wallB, c.tint, if (side >= 2) -0.04f else 0f)
        cx[0] = ax; cz[0] = az; cy[0] = ya
        cx[1] = bx; cz[1] = bz; cy[1] = yb
        cx[2] = bx; cz[2] = bz; cy[2] = yb + top
        cx[3] = ax; cz[3] = az; cy[3] = ya + top
        quad(col, edge, a)

        if (!c.open && a > 0.5f && d < 10f) {
            // Inset a hair toward the cell centre so pattern lines never z-fight the wall.
            val ix = -dx * 0.004f
            val iz = -dz * 0.004f
            pattern(c.pattern, ax + ix, az + iz, ya, bx + ix, bz + iz, yb, top, edge)
        }
    }

    private fun pattern(p: Int, ax: Float, az: Float, ya: Float, bx: Float, bz: Float, yb: Float, h: Float, col: FloatArray) {
        fun pt(u: Float, v: Float, out: FloatArray) {
            out[0] = ax + (bx - ax) * u
            out[1] = ya + (yb - ya) * u + h * v
            out[2] = az + (bz - az) * u
        }
        val p0 = pa
        val p1 = pb
        fun seg(u0: Float, v0: Float, u1: Float, v1: Float) {
            pt(u0, v0, p0); pt(u1, v1, p1)
            line(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], col, 0.85f)
        }
        when (p) {
            1 -> { seg(0.33f, 0.12f, 0.33f, 0.88f); seg(0.67f, 0.12f, 0.67f, 0.88f) }
            2 -> { seg(0f, 0.46f, 1f, 0.46f); seg(0f, 0.54f, 1f, 0.54f) }
            3 -> { seg(0.15f, 0.15f, 0.85f, 0.15f); seg(0.85f, 0.15f, 0.85f, 0.85f); seg(0.85f, 0.85f, 0.15f, 0.85f); seg(0.15f, 0.85f, 0.15f, 0.15f) }
            4 -> seg(0f, 0f, 1f, 1f)
            5 -> { // Penrose stair motif: steps climbing along the wall.
                seg(0f, 0.2f, 0.33f, 0.2f); seg(0.33f, 0.2f, 0.33f, 0.5f)
                seg(0.33f, 0.5f, 0.67f, 0.5f); seg(0.67f, 0.5f, 0.67f, 0.8f)
                seg(0.67f, 0.8f, 1f, 0.8f)
            }
        }
    }

    private val pa = FloatArray(3)
    private val pb = FloatArray(3)

    // ---- primitives --------------------------------------------------------------------------

    private fun quad(col: FloatArray, edge: FloatArray, a: Float) {
        ensureTris(36)
        val t = tris
        var o = triFloats
        for (i in QUAD) {
            t[o++] = cx[i]; t[o++] = cy[i]; t[o++] = cz[i]
            t[o++] = col[0]; t[o++] = col[1]; t[o++] = col[2]
        }
        triFloats = o
        for (i in 0 until 4) {
            val j = (i + 1) and 3
            line(cx[i], cy[i], cz[i], cx[j], cy[j], cz[j], edge, a)
        }
    }

    private fun line(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: FloatArray, a: Float) {
        ensureLines(12)
        val l = lines
        var o = lineFloats
        // Lines fade with the cell by blending toward the face colour range (alpha-free).
        val k = a.coerceIn(0f, 1f)
        val r = col[0] * k + theme.fog[0] * (1 - k)
        val g = col[1] * k + theme.fog[1] * (1 - k)
        val b = col[2] * k + theme.fog[2] * (1 - k)
        l[o++] = x0; l[o++] = y0; l[o++] = z0; l[o++] = r; l[o++] = g; l[o++] = b
        l[o++] = x1; l[o++] = y1; l[o++] = z1; l[o++] = r; l[o++] = g; l[o++] = b
        lineFloats = o
    }

    private val shadeOut = Array(8) { FloatArray(3) }
    private var shadeIdx = 0
    private fun shade(base: FloatArray, tint: Int, bias: Float): FloatArray {
        val out = shadeOut[shadeIdx]
        shadeIdx = (shadeIdx + 1) and 7
        val k = 1f + (tint - 1.5f) * 0.05f + bias
        out[0] = (base[0] * k).coerceIn(0f, 1f)
        out[1] = (base[1] * k).coerceIn(0f, 1f)
        out[2] = (base[2] * k).coerceIn(0f, 1f)
        return out
    }

    private fun ensureTris(n: Int) {
        if (triFloats + n > tris.size) tris = tris.copyOf(tris.size * 2)
    }

    private fun ensureLines(n: Int) {
        if (lineFloats + n > lines.size) lines = lines.copyOf(lines.size * 2)
    }

    companion object {
        private val QUAD = intArrayOf(0, 1, 2, 0, 2, 3)

        /** How scrambled a wall is at path-distance [d]: locked within ~2.5 cells, drifting far off. */
        fun reformAmp(d: Float): Float = ((d - 2.5f) / 5f).coerceIn(0f, 1f)

        fun hash(id: Long, salt: Int): Float {
            var h = id * -0x61c8864680b583ebL + salt * 0x632BE59BD9B4E019L
            h = (h xor (h ushr 31)) * -0x40a7b892e31b1a47L
            h = h xor (h ushr 29)
            return ((h ushr 40) and 0xffffff).toFloat() / 0x1000000.toFloat()
        }
    }
}
