package io.github.iamth3doctor.searchlight.search

import kotlin.math.ln
import kotlin.math.min

/** Ranks items for a query: match quality first, then how often you launch them. Pure Kotlin. */
object Ranking {

    /** Up to +80 for frequently launched items; always smaller than the gap between match tiers. */
    fun usageBoost(launchCount: Int): Int = if (launchCount <= 0) 0 else min(80, (20 * ln(1.0 + launchCount)).toInt())

    fun <T> rank(
        rawQuery: String,
        items: List<T>,
        key: (T) -> MatchKey,
        launchCount: (T) -> Int,
        limit: Int = 40,
    ): List<T> = rankScored(rawQuery, items, key, launchCount, limit).map { it.first }

    /**
     * A match at or above this (before the usage boost) is a direct one: exact, a prefix, a word,
     * initials or a substring. Below it the query only resembles the name (letters in order, or typos).
     */
    const val SURE = 500

    /** The score an app name gets: the normal tiers, then the deeper typo tier ([FuzzyMatcher.typoScore]). */
    fun appScore(q: String, key: MatchKey): Int = FuzzyMatcher.score(q, key).takeIf { it > 0 } ?: FuzzyMatcher.typoScore(q, key)

    /**
     * Whether search isn't sure which app was meant: no app name matches the query directly, but
     * one resembles it. Then the best guess gets a "Did you mean" row. Short queries are left
     * alone: "mps" is more likely an abbreviation than a typo.
     * @param q a query already passed through [FuzzyMatcher.normalize]; [bestBase] the best app's [appScore].
     */
    fun unsure(q: String, bestBase: Int): Boolean = FuzzyMatcher.compact(q).length >= 4 && bestBase in 1 until SURE

    /** Like [rank], keeping each item's final score so different sources can be merged. [typos]: also the deeper typo tier (apps). */
    fun <T> rankScored(
        rawQuery: String,
        items: List<T>,
        key: (T) -> MatchKey,
        launchCount: (T) -> Int,
        limit: Int = 40,
        typos: Boolean = false,
    ): List<Pair<T, Int>> {
        val q = FuzzyMatcher.normalize(rawQuery)
        if (q.isEmpty()) return emptyList()
        val scored = ArrayList<Scored<T>>()
        for (item in items) {
            val k = key(item)
            val s = if (typos) appScore(q, k) else FuzzyMatcher.score(q, k)
            if (s > 0) scored += Scored(item, s + usageBoost(launchCount(item)), k.original)
        }
        scored.sortWith(
            compareByDescending<Scored<T>> { it.score }
                .thenBy { it.label.length }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        )
        return scored.asSequence().take(limit).map { it.item to it.score }.toList()
    }

    private class Scored<T>(val item: T, val score: Int, val label: String)
}
