package io.github.iamth3doctor.searchlight.widgets

import io.github.iamth3doctor.searchlight.weather.ConditionVisual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpongeArtTest {

    @Test fun everyConditionHasASpongePictureByDayAndByNight() {
        for (v in ConditionVisual.entries) for (day in listOf(true, false)) {
            assertTrue("$v day=$day", SpongeArt.name(v, day) in SpongeArt.ALL)
        }
    }

    @Test fun theSunByDayTheMoonAndVioletCloudsByNight() {
        assertEquals("clear_day", SpongeArt.name(ConditionVisual.of(0, true), true))
        assertEquals("clear_night", SpongeArt.name(ConditionVisual.of(0, false), false))
        assertEquals("partly_day", SpongeArt.name(ConditionVisual.of(2, true), true))
        assertEquals("partly_night", SpongeArt.name(ConditionVisual.of(2, false), false))
        assertEquals("cloudy_day", SpongeArt.name(ConditionVisual.of(3, true), true))
        assertEquals("cloudy_night", SpongeArt.name(ConditionVisual.of(3, false), false))
        assertEquals("rain_day", SpongeArt.name(ConditionVisual.of(61, true), true))
        assertEquals("snow_night", SpongeArt.name(ConditionVisual.of(73, false), false))
        assertEquals("thunder_day", SpongeArt.name(ConditionVisual.of(95, true), true))
        assertEquals("fog_night", SpongeArt.name(ConditionVisual.of(45, false), false))
    }

    @Test fun everyPictureIsBundled() {
        val dir = listOf(File("src/main/res/drawable-nodpi"), File("app/src/main/res/drawable-nodpi")).first { it.isDirectory }
        for (n in SpongeArt.ALL) assertTrue(n, File(dir, "sponge_$n.webp").isFile)
        assertEquals(SpongeArt.ALL.size, SpongeArt.ALL.toSet().size)
    }
}
