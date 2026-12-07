package io.github.iamth3doctor.searchlight.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typo-tolerant app search: misspelled names still find the app, and search knows when it is guessing. */
class TypoSearchTest {

    private val apps = listOf(
        "Chrome", "Calculator", "Camera", "Gmail", "Google Maps", "Google", "Maps", "YouTube", "YouTube Music",
        "WhatsApp", "Settings", "Spotify", "Signal", "Photos", "Instagram", "Instacart", "Netflix", "Telegram",
    ).map { MatchKey(it) }

    private fun apps(q: String) = Ranking.rankScored(q, apps, { it }, { 0 }, typos = true).map { it.first.original }

    private fun first(q: String) = apps(q).firstOrNull()

    private fun base(q: String, label: String): Int = Ranking.appScore(FuzzyMatcher.normalize(q), MatchKey(label))

    @Test fun misspelledNamesFindTheApp() {
        assertEquals("Instagram", first("instgram"))
        assertEquals("WhatsApp", first("whatsap"))
        assertEquals("Spotify", first("spotfy"))
        assertEquals("Netflix", first("netflx"))
        assertEquals("Chrome", first("chrme"))
    }

    @Test fun swappedLettersFindTheApp() {
        assertEquals("Instagram", first("isntagram"))
        assertEquals("Instagram", first("instagarm"))
        assertEquals("WhatsApp", first("whtasapp"))
        assertEquals("Camera", first("cmaera"))
        assertEquals("Calculator", first("calcualtor"))
        assertEquals("Telegram", first("telgeram"))
    }

    @Test fun wrongAndExtraLetters() {
        assertEquals("Spotify", first("spotifu"))
        assertEquals("Netflix", first("netfllix"))
        // Two mistakes in a longer name: a missing letter and a swap.
        assertEquals("Settings", first("setigns"))
    }

    @Test fun exactAndPrefixMatchesAreUnchanged() {
        assertEquals(1000, base("Spotify", "Spotify"))
        assertEquals("WhatsApp", first("whatsapp"))
        assertEquals(listOf("Instacart", "Instagram"), apps("insta").sorted())
        assertEquals(FuzzyMatcher.score("ma", MatchKey("Maps")), base("ma", "Maps"))
    }

    @Test fun guessingOnlyWhenNoNameMatchesDirectly() {
        fun unsure(q: String) = Ranking.unsure(FuzzyMatcher.normalize(q), base(q, first(q)!!))
        assertTrue(unsure("instgram"))
        assertTrue(unsure("isntagram"))
        assertTrue(unsure("spotfy"))
        assertFalse(unsure("whatsap"))   // a prefix: sure
        assertFalse(unsure("insta"))
        assertFalse(unsure("Spotify"))
        assertFalse(unsure("mps"))       // short: an abbreviation, not a typo
    }

    @Test fun farOffWordsDoNotMatch() {
        assertTrue(apps("zzzzzz").isEmpty())
        assertTrue(apps("qwerty").isEmpty())
        assertEquals(0, FuzzyMatcher.typoScore("cam", MatchKey("Camera")))
    }

    @Test fun deeperTypoTierIsForAppsOnly() {
        // Contacts and the rest rank without it: two typos don't match there.
        assertTrue(Ranking.rank("setigns", apps, { it }, { 0 }).isEmpty())
        assertEquals(listOf("Settings"), apps("setigns").take(1))
    }
}
