package io.github.iamth3doctor.searchlight.weatherapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HeroStyleTest {

    @Test
    fun theLivingSceneIsTheDefault() {
        assertEquals(HeroStyle.SCENE, HeroStyle.of(null))
        assertEquals(HeroStyle.SCENE, HeroStyle.of("nonsense"))
        assertNull(HeroStyle.SCENE.skin)
    }

    @Test
    fun gestaltIsAFlatYellowSkin() {
        val g = HeroStyle.of("gestalt")
        assertEquals(HeroStyle.GESTALT, g)
        assertNotNull(g.skin)
        assertEquals(0xFFFFD60A.toInt(), g.skin!!.paper)
    }

    @Test
    fun everyStyleHasItsOwnKey() {
        assertEquals(HeroStyle.entries.size, HeroStyle.entries.map { it.key }.toSet().size)
    }
}
