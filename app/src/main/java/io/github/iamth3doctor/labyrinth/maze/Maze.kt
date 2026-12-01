package io.github.iamth3doctor.labyrinth.maze

import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

/** Grid directions. A turn of -1 / +1 rotates through this list. */
const val EAST = 0
const val SOUTH = 1
const val WEST = 2
const val NORTH = 3
val DX = intArrayOf(1, 0, -1, 0)
val DZ = intArrayOf(0, 1, 0, -1)

/** Corridor height, low-wall height for open (Penrose) sections, and the minimum vertical
 *  gap that lets two corridors share the same grid square at different levels. */
const val WALL_H = 1.05f
const val PARAPET_H = 0.28f
const val LEVEL_CLEARANCE = 1.3f

/** How the walls of a newly formed or dissolving section animate. */
const val ANIM_RISE = 0
const val ANIM_SLIDE = 1
const val ANIM_DROP = 2
const val ANIM_SPLIT = 3
const val ANIM_STYLES = 4

const val PATTERN_COUNT = 6

/**
 * One grid square of corridor. Path cells are the route the camera travels; stub cells are
 * side passages that branch off a junction and lead nowhere (they are never travelled).
 */
class Cell(
    val x: Int,
    val z: Int,
    /** Direction of travel when entering this cell. */
    val dirIn: Int,
    /** Floor height at the entry edge. */
    val y0: Float,
    /** Path index (for stubs: the parent's index). */
    val index: Int,
    val id: Long,
    val isStub: Boolean = false,
) {
    /** Direction of travel when leaving; -1 while undecided (the newest cell). */
    var dirOut = -1
    /** Floor height at the exit edge. Only straight cells slope. */
    var y1 = y0
    /** Open sections have knee-high walls and no ceiling, so you can see the corridor climb around you. */
    var open = false
    /** Extra open sides (junction openings), bitmask over directions. */
    var branchMask = 0
    val stubs = ArrayList<Cell>(0)
    /** Stub only: how far from the junction, and whether the far end opens into the void. */
    var stubDepth = 0
    var stubEnd = false
    var stubEndOpen = false

    var pattern = 0
    var tint = 0
    var born = -100.0
    var died = Double.NaN
    var anim = ANIM_RISE

    val centerY get() = (y0 + y1) * 0.5f
    val key get() = key(x, z)

    fun openMask(): Int {
        var m = 1 shl ((dirIn + 2) and 3)
        if (isStub) {
            if (dirOut >= 0 && (!stubEnd || stubEndOpen)) m = m or (1 shl dirOut)
        } else {
            if (dirOut >= 0) m = m or (1 shl dirOut)
            m = m or branchMask
        }
        return m
    }

    /** Floor height at a world-space point on this cell (slopes run along [dirIn]). */
    fun floorAt(px: Float, pz: Float): Float {
        if (y0 == y1) return y0
        return y0 + (y1 - y0) * along(px, pz)
    }

    /** Render-time height offsets at the entry/exit edges (the Penrose warp); set per frame. */
    var warp0 = 0f
    var warp1 = 0f

    /** Floor height as drawn: the true floor plus the warp. Camera motion uses [floorAt]. */
    fun drawFloorAt(px: Float, pz: Float): Float {
        if (warp0 == warp1) return floorAt(px, pz) + warp0
        val u = along(px, pz)
        return y0 + (y1 - y0) * u + warp0 + (warp1 - warp0) * u
    }

    private fun along(px: Float, pz: Float): Float {
        val ex = x - 0.5f * DX[dirIn]
        val ez = z - 0.5f * DZ[dirIn]
        return ((px - ex) * DX[dirIn] + (pz - ez) * DZ[dirIn]).coerceIn(0f, 1f)
    }

    companion object {
        fun key(x: Int, z: Int): Long = (x.toLong() shl 32) xor (z.toLong() and 0xffffffffL)
    }
}

/** Maze density: how often junctions and turns appear. */
enum class Density(val runMin: Int, val runMax: Int, val branchChance: Float, val rearrangeEvery: Double) {
    SPARSE(3, 6, 0.18f, 6.5),
    NORMAL(2, 4, 0.34f, 4.5),
    DENSE(1, 2, 0.55f, 3.0),
}

/**
 * An endless procedurally generated corridor. The camera rides a smooth curve through the
 * centres of [path] cells; new cells are generated ahead, old ones discarded behind. Parts of
 * the corridor ahead are periodically torn down and regrown ("junctions rearranging").
 *
 * Pure Kotlin: no Android types, so it can be tested and preview-rendered on the JVM.
 */
class Maze(seed: Long, var density: Density = Density.NORMAL) {

    private var rng = Random(seed)
    private var nextId = 1L

    /** Contiguous path: path[i].index == path[0].index + i. The last cell is undecided. */
    val path = ArrayList<Cell>()
    /** Cells (and their stubs) that were removed by a rearrangement and are dissolving. */
    val dying = ArrayList<Cell>()

    /** Camera position along the path, in cells. */
    var s = 2.0
        private set
    /** Animation clock, in seconds. */
    var time = 0.0
        private set

    /** Path-distance ahead at which drawing stops (the first point where the corridor would
     *  overlap itself on screen). Smoothed so geometry fades in rather than popping. */
    var cut = AHEAD.toFloat()
        private set

    /** Path cells to draw this frame, near to far. */
    val visible = ArrayList<Cell>()
    /** Stub cells to draw this frame. */
    val visibleStubs = ArrayList<Cell>()

    /** Diagnostics: how often the generator was boxed in and had to accept an overlap. */
    var forcedOverlaps = 0
        private set
    var decisions = 0
        private set

    private class Step(
        val turn: Int,
        val dy: Float = 0f,
        val open: Boolean = false,
        val branchy: Boolean = true,
    )

    private val plan = ArrayDeque<Step>()
    private var pattern = 0
    private var tint = 0
    private var loopCooldown = 2
    private var rearrangeIn = 5.0
    private var birthTime = -100.0
    private var birthStagger = 0.0
    private var birthFrom = 0
    private var birthAnim = ANIM_RISE
    private var avoidDir = -1
    private val occ = HashMap<Long, FloatArray>()
    private val occN = HashMap<Long, Int>()
    private val stubOcc = HashMap<Long, ArrayList<Float>>()
    private val fillSeen = HashSet<Long>()
    private val fillQueue = ArrayList<Long>()
    private var targetCut = AHEAD.toFloat()
    private val seen = HashSet<Long>()

    init {
        path.add(Cell(0, 0, EAST, 0f, 0, nextId++))
        extend()
        refreshVisible(0.0)
        cut = targetCut
    }

    private val base get() = path[0].index
    fun cell(index: Int): Cell = path[(index - base).coerceIn(0, path.size - 1)]

    /** Advance by [dt] seconds, moving [speed] cells per second. */
    fun update(dt: Double, speed: Double) {
        time += dt
        s += speed * dt

        val keepFrom = floor(s).toInt() - 3
        var drop = 0
        while (drop < path.size - 8 && path[drop].index < keepFrom) drop++
        if (drop > 0) path.subList(0, drop).clear()
        extend()

        dying.removeAll { time - it.died > DISSOLVE + 0.6 }

        rearrangeIn -= dt
        if (rearrangeIn <= 0) {
            rearrangeIn = density.rearrangeEvery * (0.75 + rng.nextDouble() * 0.5)
            val k = floor(s).toInt() + 5 + rng.nextInt(4)
            // Re-routing would erase a Penrose loop that's on its way; remodel locally instead.
            val loopAhead = path.any { it.open && it.index >= k - 1 }
            if (loopAhead || rng.nextFloat() < 0.35f) remodel(k) else rearrange(k, forceChange = true)
        }
        refreshVisible(dt)
    }

    /** Double-tap: tear down everything just ahead of the camera and regrow it with a fresh seed. */
    fun reshuffle() {
        rng = Random(rng.nextLong() xor System.nanoTime())
        plan.clear()
        loopCooldown = 0
        rearrangeIn = density.rearrangeEvery + 1.0
        rearrange(floor(s).toInt() + 2, forceChange = true, stagger = 0.05)
    }

    /**
     * Replace the corridor from path index [from] onward. The cell at [from] keeps its position
     * (the camera may already be heading into it) but is rebuilt with new exits.
     */
    private fun rearrange(from: Int, forceChange: Boolean, stagger: Double = 0.09) {
        val minFrom = floor(s).toInt() + 2
        val k = from.coerceAtLeast(minFrom)
        val start = k - base
        if (start <= 0 || start >= path.size - 1) return
        val anim = rng.nextInt(ANIM_STYLES)
        for (i in start until path.size) {
            val c = path[i]
            c.died = time
            c.anim = anim
            dying.add(c)
        }
        val old = path[start]
        val keepDirOut = old.dirOut
        path.subList(start, path.size).clear()
        val fresh = Cell(old.x, old.z, old.dirIn, old.y0, old.index, nextId++)
        path.add(fresh)
        plan.clear()
        if (forceChange) avoidDir = keepDirOut
        birthTime = time
        birthStagger = stagger
        birthFrom = k
        birthAnim = rng.nextInt(ANIM_STYLES)
        stamp(fresh)
        extend()
        birthTime = -100.0
    }

    /**
     * Rearrange the junctions around path index [from] without moving the path: walls and side
     * openings dissolve and re-form elsewhere, and the section takes on a new wall pattern.
     */
    private fun remodel(from: Int) {
        val start = (from - 1).coerceAtLeast(floor(s).toInt() + 2) - base
        val end = minOf(start + 5, path.size - 1)
        if (start <= 0 || start >= end) return
        val anim = rng.nextInt(ANIM_STYLES)
        birthTime = time
        birthStagger = 0.07
        birthFrom = base + start
        birthAnim = rng.nextInt(ANIM_STYLES)
        val newPattern = rng.nextInt(PATTERN_COUNT)
        val fresh = ArrayList<Cell>()
        for (i in start until end) {
            val old = path[i]
            old.died = time
            old.anim = anim
            dying.add(old)
            val c = Cell(old.x, old.z, old.dirIn, old.y0, old.index, nextId++)
            c.dirOut = old.dirOut
            c.y1 = old.y1
            c.open = old.open
            c.pattern = if (old.open) old.pattern else newPattern
            c.tint = old.tint
            stamp(c)
            path[i] = c
            fresh.add(c)
        }
        rebuildOccupancy()
        for (c in fresh) {
            if (!c.open && c.y0 == c.y1 && rng.nextFloat() < density.branchChance + 0.25f) addBranches(c)
        }
        birthTime = -100.0
    }

    private fun stamp(c: Cell) {
        c.born = if (birthTime < 0) -100.0 else birthTime + (c.index - birthFrom) * birthStagger
        c.anim = birthAnim
    }

    private fun extend() {
        while (path.last().index < s + AHEAD) generateNext()
    }

    // ---- generation ----------------------------------------------------------------------

    private fun rebuildOccupancy() {
        occ.clear()
        occN.clear()
        stubOcc.clear()
        val from = floor(s).toInt() - 3
        for (c in path) {
            if (c.index < from) continue
            occupy(c)
            for (st in c.stubs) occupyStub(st)
        }
    }

    private fun occupy(c: Cell) {
        val k = c.key
        val n = occN[k] ?: 0
        val arr = occ[k]?.let { if (it.size > n) it else it.copyOf(n * 2 + 2) } ?: FloatArray(4)
        arr[n] = c.centerY
        occ[k] = arr
        occN[k] = n + 1
    }

    private fun occupyStub(c: Cell) {
        stubOcc.getOrPut(c.key) { ArrayList(1) }.add(c.centerY)
    }

    /** Is (x, z) free at height y? The path only avoids itself: side passages are decoration
     *  and get trimmed when the path needs their square. Stubs avoid everything. */
    private fun free(x: Int, z: Int, y: Float, forStub: Boolean = false): Boolean {
        val k = Cell.key(x, z)
        occ[k]?.let { arr ->
            val n = occN[k] ?: 0
            for (i in 0 until n) if (abs(arr[i] - y) < LEVEL_CLEARANCE) return false
        }
        if (forStub) stubOcc[k]?.let { ys -> for (v in ys) if (abs(v - y) < LEVEL_CLEARANCE) return false }
        return true
    }

    /** Free squares reachable from (x, z) at height y, up to [SPACE_LIMIT]: a cheap flood fill
     *  so the generator never walks into a pocket of its own corridor. */
    private fun space(x: Int, z: Int, y: Float): Int {
        if (!free(x, z, y)) return 0
        fillSeen.clear()
        fillQueue.clear()
        fillSeen.add(Cell.key(x, z))
        fillQueue.add(Cell.key(x, z))
        var head = 0
        while (head < fillQueue.size && fillSeen.size < SPACE_LIMIT) {
            val k = fillQueue[head++]
            val cx = (k shr 32).toInt()
            val cz = k.toInt()
            for (d in 0 until 4) {
                val nx = cx + DX[d]
                val nz = cz + DZ[d]
                val nk = Cell.key(nx, nz)
                if (nk in fillSeen || !free(nx, nz, y)) continue
                fillSeen.add(nk)
                fillQueue.add(nk)
            }
        }
        return fillSeen.size
    }

    private fun generateNext() {
        val last = path.last()
        rebuildOccupancy()
        decisions++
        if (plan.isEmpty()) refill()

        var step = plan.first()
        var dir = (last.dirIn + step.turn + 4) and 3
        var dy = if (step.turn == 0) step.dy else 0f
        val wantY = last.y0 + dy
        val blocked = space(last.x + DX[dir], last.z + DZ[dir], wantY) < SPACE_LIMIT
        val avoided = avoidDir >= 0 && dir == avoidDir
        if (blocked || avoided) {
            if (blocked) plan.clear() else plan.removeFirst()
            var best = 0
            var bestTurn = 0
            for (t in intArrayOf(0, -1, 1).also { it.shuffle(rng) }) {
                val d = (last.dirIn + t + 4) and 3
                if (d == avoidDir) continue
                val score = space(last.x + DX[d], last.z + DZ[d], last.y0)
                if (score > best) { best = score; bestTurn = t }
            }
            if (best == 0 && avoidDir >= 0) {
                // Nothing else fits: keep the old exit after all.
                val t = (avoidDir - last.dirIn + 5 and 3) - 1
                if (t in -1..1 && space(last.x + DX[avoidDir], last.z + DZ[avoidDir], last.y0) > 0) { best = 1; bestTurn = t }
            }
            if (best == 0) {
                forcedOverlaps++
                bestTurn = intArrayOf(0, -1, 1)[rng.nextInt(3)]
            }
            step = Step(bestTurn)
            dir = (last.dirIn + bestTurn + 4) and 3
            dy = 0f
        } else {
            plan.removeFirst()
        }
        avoidDir = -1

        last.dirOut = dir
        last.y1 = last.y0 + dy
        last.open = step.open
        last.pattern = pattern
        last.tint = tint

        val next = Cell(last.x + DX[dir], last.z + DZ[dir], dir, last.y1, last.index + 1, nextId++)
        next.pattern = pattern
        next.tint = tint
        stamp(next)
        trimStubsAt(next)
        path.add(next)
        occupy(next)
        if (step.branchy && dy == 0f && rng.nextFloat() < density.branchChance) addBranches(last)
    }

    /** The path claimed a square a side passage was using: cut that passage short there. */
    private fun trimStubsAt(c: Cell) {
        val k = c.key
        if (stubOcc[k] == null) return
        for (p in path) {
            if (p.stubs.isEmpty()) continue
            val hit = p.stubs.indexOfFirst { it.key == k && abs(it.centerY - c.centerY) < LEVEL_CLEARANCE }
            if (hit < 0) continue
            // Stub cells are stored passage by passage; drop the rest of this passage.
            var end = hit + 1
            while (end < p.stubs.size && p.stubs[end].stubDepth > p.stubs[hit].stubDepth) end++
            val firstOfPassage = p.stubs[hit].stubDepth == 1
            val side = p.stubs[hit - p.stubs[hit].stubDepth + 1].dirIn
            p.stubs.subList(hit, end).clear()
            if (firstOfPassage) {
                p.branchMask = p.branchMask and (1 shl side).inv()
            } else {
                val prev = p.stubs[hit - 1]
                prev.stubEnd = true
                prev.stubEndOpen = false
            }
        }
    }

    private fun addBranches(c: Cell) {
        val entry = (c.dirIn + 2) and 3
        val sides = (0..3).filter { it != entry && it != c.dirOut }.shuffled(rng)
        val want = if (density == Density.DENSE && rng.nextFloat() < 0.35f) 2 else 1
        var made = 0
        for (side in sides) {
            if (made >= want) break
            if (buildStub(c, side)) made++
        }
    }

    private fun buildStub(parent: Cell, side: Int): Boolean {
        val len = 1 + rng.nextInt(3)
        var px = parent.x
        var pz = parent.z
        var dir = side
        var y = parent.y0
        val made = ArrayList<Cell>(len)
        for (j in 0 until len) {
            val nx = px + DX[dir]
            val nz = pz + DZ[dir]
            if (!free(nx, nz, y, forStub = true)) break
            val st = Cell(nx, nz, dir, y, parent.index, nextId++, isStub = true)
            st.stubDepth = j + 1
            st.pattern = parent.pattern
            st.tint = parent.tint
            st.born = parent.born
            st.anim = parent.anim
            val r = rng.nextFloat()
            if (j < len - 1 && r < 0.4f) {
                // Kink: phantom passages that bend away, often back toward where you came from.
                st.dirOut = (dir + if (rng.nextBoolean()) 1 else 3) and 3
            } else {
                st.dirOut = dir
                // Impossible stairs: side passages that climb or plunge steeply into the fog.
                if (r > 0.55f) st.y1 = y + if (rng.nextBoolean()) 0.45f else -0.45f
            }
            occupyStub(st)
            made.add(st)
            px = nx; pz = nz; dir = st.dirOut; y = st.y1
        }
        if (made.isEmpty()) return false
        val end = made.last()
        end.stubEnd = true
        end.stubEndOpen = rng.nextFloat() < 0.4f
        parent.branchMask = parent.branchMask or (1 shl side)
        parent.stubs.addAll(made)
        return true
    }

    /** Plan the next stretch of corridor. */
    private fun refill() {
        pattern = rng.nextInt(PATTERN_COUNT)
        tint = rng.nextInt(4)
        loopCooldown--
        val r = rng.nextFloat()
        val turn = if (rng.nextBoolean()) 1 else -1
        when {
            loopCooldown <= 0 && r < 0.16f -> {
                // Penrose loop: a closed square of corridor that climbs (or falls) all the way
                // round and arrives back at its own start, one level up. Low walls, no ceiling.
                loopCooldown = 5
                val climb = if (rng.nextFloat() < 0.65f) 0.4f else -0.4f
                val circuits = 1 + rng.nextInt(2)
                for (c in 0 until circuits) {
                    plan.add(Step(if (c == 0) 0 else turn, open = true, branchy = false))
                    plan.add(Step(0, climb, open = true, branchy = false))
                    repeat(3) {
                        plan.add(Step(turn, open = true, branchy = false))
                        plan.add(Step(0, climb, open = true, branchy = false))
                    }
                }
                plan.add(Step(0, branchy = false))
            }
            r < 0.36f -> {
                // A ramp: the corridor tilts up or down for a few squares.
                val dy = if (rng.nextBoolean()) 0.25f else -0.25f
                repeat(2 + rng.nextInt(3)) { plan.add(Step(0, dy, branchy = false)) }
                plan.add(Step(turn))
            }
            r < 0.5f && density != Density.SPARSE -> {
                // Zigzag.
                var t = turn
                repeat(2 + rng.nextInt(2)) {
                    plan.add(Step(t)); plan.add(Step(0)); t = -t
                }
            }
            else -> {
                val n = density.runMin + rng.nextInt(density.runMax - density.runMin + 1)
                repeat(n) { plan.add(Step(0)) }
                plan.add(Step(turn))
            }
        }
    }

    // ---- what to draw --------------------------------------------------------------------

    private fun refreshVisible(dt: Double) {
        visible.clear()
        visibleStubs.clear()
        seen.clear()
        val here = floor(s).toInt()
        targetCut = (path.last().index - 1 - s).toFloat()
        for (c in path) {
            if (c.index < here) continue
            if (c.dirOut < 0) break
            if (!seen.add(c.key)) {
                // The corridor comes back over itself (a Penrose loop). Stop drawing just before,
                // so the loop always looks like it closes on the square you are standing in.
                targetCut = (c.index - s).toFloat()
                break
            }
            visible.add(c)
        }
        // The two squares just behind the camera, unless the loop ahead already covers them.
        for (back in 1..2) {
            val c = cell(here - back)
            if (c.index == here - back && seen.add(c.key)) visible.add(0, c)
        }
        applyWarp()
        // Side passages, unless they'd collide with corridor already on screen.
        for (c in visible) {
            for (st in c.stubs) if (seen.add(st.key)) {
                st.warp0 = c.warp0; st.warp1 = c.warp0
                visibleStubs.add(st)
            }
        }
        val step = (CUT_SPEED * dt).toFloat()
        cut = if (targetCut < cut) targetCut else minOf(targetCut, cut + step)
    }

    /**
     * Penrose warp. In open (loop) sections each ramp's apparent rise shrinks with its distance
     * ahead, so you see every flight climb, yet the far side of the square seems to sit almost
     * level with you: the corridor climbs forever without getting anywhere. The warp accumulates
     * along the path from zero at the camera, so it is continuous at every edge and in time.
     */
    private fun applyWarp() {
        var w = 0f
        val here = floor(s).toInt()
        for (c in visible) {
            if (c.index <= here) { c.warp0 = 0f; c.warp1 = 0f; continue }
            c.warp0 = w
            if (c.open && c.y1 != c.y0) w -= (c.y1 - c.y0) * smooth((c.index - s.toFloat()) / WARP_REACH)
            c.warp1 = w
        }
        val lastShown = visible.lastOrNull()?.index ?: here
        for (c in path) if (c.index > maxOf(here, lastShown)) { c.warp0 = w; c.warp1 = w }
        for (d in dying) {
            val live = if (d.index - base in path.indices) path[d.index - base] else null
            d.warp0 = live?.warp0 ?: 0f
            d.warp1 = live?.warp1 ?: 0f
            for (st in d.stubs) { st.warp0 = d.warp0; st.warp1 = d.warp0 }
        }
    }

    /** 0..1 visibility of a cell from birth/death animation and the draw cut. */
    fun appear(c: Cell, d: Float): Float {
        var a = 1f
        if (c.born > time - DISSOLVE) a *= smooth(((time - c.born) / DISSOLVE).toFloat())
        if (!c.died.isNaN()) a *= 1f - smooth(((time - c.died) / DISSOLVE).toFloat())
        a *= smooth((cut - d) / 2.2f)
        return a
    }

    // ---- camera --------------------------------------------------------------------------

    /** Point on the smooth camera curve at path position [t]: out = (x, floorY, z). */
    fun curve(t: Double, out: FloatArray) {
        val i = floor(t).toInt()
        val f = (t - i).toFloat()
        val p0 = cell(i - 1)
        val p1 = cell(i)
        val p2 = cell(i + 1)
        val p3 = cell(i + 2)
        out[0] = catmull(p0.x.toFloat(), p1.x.toFloat(), p2.x.toFloat(), p3.x.toFloat(), f)
        out[1] = catmull(p0.centerY, p1.centerY, p2.centerY, p3.centerY, f)
        out[2] = catmull(p0.z.toFloat(), p1.z.toFloat(), p2.z.toFloat(), p3.z.toFloat(), f)
    }

    /** 0..1: how much of the corridor just ahead of path position [t] is open (a Penrose loop). */
    fun openness(t: Double): Float {
        val i = floor(t).toInt()
        var n = 0
        for (k in i until i + 4) if (cell(k).open) n++
        return n / 4f
    }

    companion object {
        const val AHEAD = 20
        const val DISSOLVE = 0.9
        const val CUT_SPEED = 5.0
        const val SPACE_LIMIT = 24
        const val WARP_REACH = 5f

        fun smooth(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        fun catmull(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
            val t2 = t * t
            val t3 = t2 * t
            return 0.5f * ((2 * b) + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
        }
    }
}
