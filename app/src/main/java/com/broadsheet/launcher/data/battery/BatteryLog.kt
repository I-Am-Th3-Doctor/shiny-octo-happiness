package com.broadsheet.launcher.data.battery

// Ported from Searchlight (same repository).

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One recorded reading: when, the charge (0..100), and whether the phone was on a charger. */
data class LevelPoint(val time: Long, val level: Int, val charging: Boolean)

/** The screen came on ([on]) or went off at [time]. */
data class ScreenEvent(val time: Long, val on: Boolean)

/** A stretch of time, from [start] up to [end]. */
data class Span(val start: Long, val end: Long) {
    val length: Long get() = max(0L, end - start)
}

/** An app's share of the drain: its time on screen and the charge used meanwhile. */
data class AppDrain(val packageName: String, val onScreen: Long, val drained: Double)

/**
 * The battery's recorded history, as plain lists: what the page's graph, its screen-on time and its
 * drain figures are worked out from. Nothing here touches Android, so the rules are unit tested.
 */
object BatteryLog {
    const val MINUTE = 60_000L
    const val HOUR = 60 * MINUTE
    const val DAY = 24 * HOUR
    /** How much is kept: two days, so a whole 24 hours is always there to draw. */
    const val KEEP = 2 * DAY
    /** A reading the same as the last one is still kept this often, so a flat line has points. */
    const val STEADY = 15 * MINUTE

    /**
     * [points] with [p] added, or null when it adds nothing (the same charge and charger as the
     * last reading, under [STEADY] ago). Readings older than [KEEP] go.
     */
    fun append(points: List<LevelPoint>, p: LevelPoint): List<LevelPoint>? {
        val last = points.lastOrNull()
        if (last != null) {
            if (p.time < last.time) return null
            if (p.level == last.level && p.charging == last.charging && p.time - last.time < STEADY) return null
        }
        return (points + p).filter { it.time >= p.time - KEEP }
    }

    /** [events] with [e] added (a repeat of the last state is dropped), trimmed to [KEEP]. */
    fun appendScreen(events: List<ScreenEvent>, e: ScreenEvent): List<ScreenEvent>? {
        val last = events.lastOrNull()
        if (last != null && (last.on == e.on || e.time < last.time)) return null
        return (events + e).filter { it.time >= e.time - KEEP }
    }

    /** The readings of the last [span] up to [now] (the one just before it too, so the line starts at the edge). */
    fun window(points: List<LevelPoint>, now: Long, span: Long = DAY): List<LevelPoint> {
        val from = now - span
        val inside = points.filter { it.time in from..now }
        val before = points.lastOrNull { it.time < from }
        return if (before != null) listOf(before) + inside else inside
    }

    /** The charge at [t], between the two readings round it; null outside what's recorded. */
    fun levelAt(points: List<LevelPoint>, t: Long): Double? {
        if (points.isEmpty() || t < points.first().time || t > points.last().time) return null
        val i = points.indexOfLast { it.time <= t }
        val a = points[i]
        val b = points.getOrNull(i + 1) ?: return a.level.toDouble()
        if (b.time == a.time) return b.level.toDouble()
        val f = (t - a.time).toDouble() / (b.time - a.time)
        return a.level + (b.level - a.level) * f
    }

    /** On a charger at [t] (as the last reading before it says). */
    fun chargingAt(points: List<LevelPoint>, t: Long): Boolean = points.lastOrNull { it.time <= t }?.charging ?: false

    /** Each time on a charger: from its first reading on one to the first reading off it (or [now]). */
    fun chargingSessions(points: List<LevelPoint>, now: Long): List<Span> {
        val out = ArrayList<Span>()
        var start: Long? = null
        for (p in points) {
            if (p.charging && start == null) start = p.time
            if (!p.charging && start != null) { out += Span(start, p.time); start = null }
        }
        start?.let { out += Span(it, now) }
        return out
    }

    /**
     * The last full charge: the moment the phone came off the charger after reaching 100%, as the
     * system counts "since last full charge"; still on it at 100%, the moment it got there. Null if
     * no full charge is recorded.
     */
    fun lastFullCharge(points: List<LevelPoint>): Long? {
        val i = points.indexOfLast { it.level >= 100 && it.charging }
        if (i < 0) return null
        return points.drop(i + 1).firstOrNull { !it.charging }?.time ?: points[i].time
    }

    /** When the recording starts (its first reading), or null with none. */
    fun recordingSince(points: List<LevelPoint>): Long? = points.firstOrNull()?.time

    /**
     * The spans the screen was on between [from] and [now]. Before the first event inside, the screen
     * is as the last event before [from] left it (or as the first event inside implies).
     */
    fun screenOnSpans(events: List<ScreenEvent>, from: Long, now: Long): List<Span> {
        if (now <= from) return emptyList()
        val inside = events.filter { it.time in from..now }
        val before = events.lastOrNull { it.time < from }
        var onSince: Long? = when {
            before != null -> if (before.on) from else null
            inside.isNotEmpty() -> if (!inside.first().on) from else null
            else -> null
        }
        val out = ArrayList<Span>()
        for (e in inside) {
            if (e.on && onSince == null) onSince = e.time
            if (!e.on && onSince != null) { out += Span(onSince, e.time); onSince = null }
        }
        onSince?.let { out += Span(it, now) }
        return out.filter { it.length > 0 }
    }

    /** All the time in [spans]. */
    fun total(spans: List<Span>): Long = spans.sumOf { it.length }

    /** The spans of [whole] not in [spans] ([spans] in order, not overlapping). */
    fun complement(spans: List<Span>, whole: Span): List<Span> {
        val out = ArrayList<Span>()
        var t = whole.start
        for (s in spans.sortedBy { it.start }) {
            val a = max(s.start, whole.start)
            val b = min(s.end, whole.end)
            if (b <= a) continue
            if (a > t) out += Span(t, a)
            t = max(t, b)
        }
        if (t < whole.end) out += Span(t, whole.end)
        return out
    }

    /**
     * The charge used (percentage points) during [spans]: every fall in the recorded charge inside
     * them, off the charger. A rise (charging) adds nothing back.
     */
    fun drainDuring(points: List<LevelPoint>, spans: List<Span>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (s in spans) {
            val a = max(s.start, points.first().time)
            val b = min(s.end, points.last().time)
            if (b <= a) continue
            val times = listOf(a) + points.map { it.time }.filter { it > a && it < b } + b
            for (k in 1 until times.size) {
                val t0 = times[k - 1]
                val t1 = times[k]
                if (chargingAt(points, t0)) continue
                val l0 = levelAt(points, t0) ?: continue
                val l1 = levelAt(points, t1) ?: continue
                if (l0 > l1) sum += l0 - l1
            }
        }
        return sum
    }

    /**
     * The apps that used the most charge while on screen: each app's own time in front ([perApp]),
     * the drain recorded over it, the [n] heaviest (then the longest on screen). Apps barely seen
     * (under a minute) are left out.
     */
    fun topDrain(points: List<LevelPoint>, perApp: Map<String, List<Span>>, n: Int = 5): List<AppDrain> =
        perApp.map { (pkg, spans) -> AppDrain(pkg, total(spans), drainDuring(points, spans)) }
            .filter { it.onScreen >= MINUTE }
            .sortedWith(compareByDescending<AppDrain> { (it.drained * 10).roundToInt() }.thenByDescending { it.onScreen })
            .take(n)

    /**
     * Each app's time in front, from its moves to and from the foreground in order ([moves]: time,
     * package, true coming to the front). An app still in front runs to [now]; one already in front
     * at [from] (its first move a leave) starts there.
     */
    fun foregroundSpans(moves: List<Triple<Long, String, Boolean>>, from: Long, now: Long): Map<String, List<Span>> {
        val open = HashMap<String, Long>()
        val seen = HashSet<String>()
        val out = HashMap<String, MutableList<Span>>()
        for ((t, pkg, front) in moves.sortedBy { it.first }) {
            if (t < from || t > now) continue
            if (front) {
                if (pkg !in open) open[pkg] = t
            } else {
                val start = open.remove(pkg) ?: if (pkg !in seen) from else null
                if (start != null && t > start) out.getOrPut(pkg) { ArrayList() } += Span(start, t)
            }
            seen += pkg
        }
        for ((pkg, start) in open) if (now > start) out.getOrPut(pkg) { ArrayList() } += Span(start, now)
        return out
    }

    /**
     * Time until empty from the recent drain, when Android doesn't give its own estimate: the fall
     * over the last stretch off the charger (up to 3 hours, at least 30 minutes and 2 points), as a
     * rate. Null when there's no steady drain to go by.
     */
    fun estimateEmptyMs(points: List<LevelPoint>, now: Long): Long? {
        val last = points.lastOrNull() ?: return null
        if (last.charging) return null
        val off = points.takeLastWhile { !it.charging }.filter { it.time >= now - 3 * HOUR }
        if (off.size < 2) return null
        val span = off.last().time - off.first().time
        val drop = off.first().level - off.last().level
        if (span < 30 * MINUTE || drop < 2) return null
        val perMs = drop.toDouble() / span
        return (last.level / perMs).toLong()
    }

    /** The nearest reading to [t] (a tap on the graph). */
    fun nearest(points: List<LevelPoint>, t: Long): LevelPoint? = points.minByOrNull { abs(it.time - t) }
}
