package dev.searchlight.lookout.search

import java.text.Normalizer
import kotlin.math.min

/** Small, dependency-free fuzzy matcher tuned for short labels like app names. */
object Fuzzy {
    private val marks = Regex("\\p{Mn}+")
    private val nonAlnum = Regex("[^a-z0-9 ]")
    private val spaces = Regex("\\s+")

    fun normalize(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "")
        return n.lowercase().replace('-', ' ').replace(nonAlnum, " ").replace(spaces, " ").trim()
    }

    fun initials(words: List<String>) = words.mapNotNull { it.firstOrNull() }.joinToString("")

    /** [fuzzy] means the match needed typo tolerance — the caller may offer "Did you mean". */
    data class Match(val score: Int, val fuzzy: Boolean)

    fun allowedTypos(len: Int) = when {
        len < 4 -> 0
        len <= 5 -> 1
        len <= 8 -> 2
        else -> 3
    }

    /**
     * @param q normalized query
     * @param label normalized label
     */
    fun match(q: String, label: String, words: List<String>, compact: String, initials: String): Match? {
        if (q.isEmpty() || label.isEmpty()) return null
        val qc = q.replace(" ", "")
        if (label == q || compact == qc) return Match(1000, false)
        if (label.startsWith(q) || compact.startsWith(qc)) return Match(900 - min(60, label.length - q.length), false)
        if (words.any { it.startsWith(q) }) return Match(800 - min(40, label.length - q.length), false)
        if (qc.length >= 2 && initials.startsWith(qc)) return Match(720, false)
        if (q.length >= 2 && (label.contains(q) || compact.contains(qc))) return Match(600, false)

        val allowed = allowedTypos(qc.length)
        if (allowed > 0) {
            var best = Int.MAX_VALUE
            val targets = if (words.size > 1) words + compact else listOf(compact)
            for (t in targets) {
                for (len in (qc.length - 1)..(qc.length + 1)) {
                    if (len < 1 || len > t.length) continue
                    best = min(best, osa(qc, t, len))
                }
                if (t.length < qc.length - 1) best = min(best, osa(qc, t, t.length))
            }
            if (best <= allowed) return Match(520 - best * 80, true)
        }
        if (qc.length >= 3 && isSubsequence(qc, compact)) {
            return Match(300 + qc.length * 8 - min(80, compact.length - qc.length), false)
        }
        return null
    }

    fun isSubsequence(q: String, t: String): Boolean {
        var i = 0
        for (c in t) if (i < q.length && q[i] == c) i++
        return i == q.length
    }

    /** Optimal-string-alignment distance between [a] and the first [bLen] chars of [b]. */
    fun osa(a: String, b: String, bLen: Int = b.length): Int {
        val n = a.length
        val m = bLen
        val d = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) d[i][0] = i
        for (j in 0..m) d[0][j] = j
        for (i in 1..n) for (j in 1..m) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[n][m]
    }
}
