package dev.searchlight.lookout.search

import dev.searchlight.lookout.system.SwitchKind
import dev.searchlight.lookout.system.Switches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SearchLogicTest {
    private fun m(q: String, label: String): Fuzzy.Match? {
        val n = Fuzzy.normalize(label)
        val words = n.split(' ')
        return Fuzzy.match(Fuzzy.normalize(q), n, words, n.replace(" ", ""), Fuzzy.initials(words))
    }

    @Test fun typoFindsInstagram() {
        val r = m("instgram", "Instagram")
        assertNotNull(r); assertTrue(r!!.fuzzy)
        assertNotNull(m("spotfy", "Spotify"))
        assertNotNull(m("whatsapo", "WhatsApp"))
        assertNotNull(m("yuotube", "YouTube")) // transposition
    }

    @Test fun exactBeatsFuzzy() {
        val exact = m("insta", "Instagram")!!
        assertFalse(exact.fuzzy)
        assertTrue(exact.score > m("instgram", "Instagram")!!.score)
        assertTrue(m("maps", "Google Maps")!!.score in 760..800)
        assertEquals(720, m("gm", "Google Maps")!!.score)
    }

    @Test fun noFalsePositivesForShortQueries() {
        assertNull(m("xyz", "Instagram"))
        assertNull(m("cat", "Chrome"))
    }

    @Test fun calculator() {
        assertEquals(14.0, Calc.evaluate("2+3*4")!!, 1e-9)
        assertEquals(20.0, Calc.evaluate("(2+3)*4")!!, 1e-9)
        assertEquals(10.0, Calc.evaluate("20% of 50")!!, 1e-9)
        assertEquals(1024.0, Calc.evaluate("2^10")!!, 1e-9)
        assertEquals(12.0, Calc.evaluate("3 x 4")!!, 1e-9)
        assertEquals(3.0, Calc.evaluate("sqrt 9")!!, 1e-9)
        assertNull(Calc.evaluate("42"))
        assertNull(Calc.evaluate("spotify"))
        assertEquals("1,234", Calc.format(1234.0))
    }

    @Test fun units() {
        assertEquals("3.106855961 mi", Units.convert("5 km")!!.to)
        assertEquals("32 °F", Units.convert("0 c to f")!!.to)
        assertEquals("2.204622622 lb", Units.convert("1 kg in lbs")!!.to)
        assertNull(Units.convert("5 km to kg"))
        assertNull(Units.convert("hello"))
    }

    @Test fun dates() {
        val wed = LocalDate.of(2026, 12, 16) // a Wednesday
        assertEquals(wed, DateParse.parse("today", wed))
        assertEquals(wed.plusDays(1), DateParse.parse("tomorrow", wed))
        assertEquals(LocalDate.of(2026, 12, 18), DateParse.parse("friday", wed))
        assertEquals(LocalDate.of(2026, 12, 18), DateParse.parse("fri", wed))
        assertEquals(wed, DateParse.parse("wednesday", wed))
        assertEquals(LocalDate.of(2026, 12, 25), DateParse.parse("dec 25", wed))
        assertEquals(LocalDate.of(2026, 12, 25), DateParse.parse("25th december", wed))
        assertEquals(LocalDate.of(2027, 1, 3), DateParse.parse("jan 3", wed))
        assertEquals(LocalDate.of(2026, 12, 25), DateParse.parse("2026-12-25", wed))
        assertNull(DateParse.parse("spotify", wed))
    }

    @Test fun switches() {
        assertEquals(SwitchKind.TORCH, Switches.parse("torch on")!!.kind)
        assertEquals(true, Switches.parse("torch on")!!.desired)
        assertEquals(false, Switches.parse("turn off flashlight")!!.desired)
        assertEquals(SwitchKind.WIFI, Switches.parse("wi-fi")!!.kind)
        assertEquals(SwitchKind.BLUETOOTH, Switches.parse("blu")!!.kind)
        assertNull(Switches.parse("spotify"))
    }

    @Test fun categories() {
        assertEquals("music", Categories.forQuery("music")!!.id)
        assertEquals("pay", Categories.forQuery("pay")!!.id)
        assertEquals("maps", Categories.forQuery("maps")!!.id)
    }
}
