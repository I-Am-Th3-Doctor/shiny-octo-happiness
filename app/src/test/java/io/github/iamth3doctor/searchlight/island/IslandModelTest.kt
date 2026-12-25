package io.github.iamth3doctor.searchlight.island

import io.github.iamth3doctor.searchlight.island.IslandModel.Item
import io.github.iamth3doctor.searchlight.island.IslandModel.Kind
import io.github.iamth3doctor.searchlight.island.IslandModel.WeatherLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandModelTest {

    @Test
    fun theQueueRunsCallTimerMediaNavigationChargingNotification() {
        val q = IslandModel.order(listOf(
            Item(Kind.NOTIFICATION, "n"), Item(Kind.CHARGING, "c"), Item(Kind.NAVIGATION, "nav"),
            Item(Kind.MEDIA, "m"), Item(Kind.TIMER, "t"), Item(Kind.CALL, "call"),
        ))
        assertEquals(listOf("call", "t", "m", "nav", "c", "n"), q.map { it.key })
    }

    @Test
    fun withinAKindTheOrderGivenIsKept() {
        val q = IslandModel.order(listOf(Item(Kind.TIMER, "a"), Item(Kind.CALL, "x"), Item(Kind.TIMER, "b")))
        assertEquals(listOf("x", "a", "b"), q.map { it.key })
    }

    @Test
    fun theCarouselKeepsItsPlaceUntilSomethingMoreImportantArrives() {
        val q = listOf(Item(Kind.TIMER, "t"), Item(Kind.MEDIA, "m"), Item(Kind.CHARGING, "c"))
        assertEquals(0, IslandModel.front(q, pinned = null, arrived = emptySet()))
        assertEquals(2, IslandModel.front(q, pinned = "c", arrived = emptySet()))
        // A new timer outranks charging: it comes to the front.
        assertEquals(0, IslandModel.front(q, pinned = "c", arrived = setOf("t")))
        // Something less important arriving doesn't move it.
        assertEquals(1, IslandModel.front(q, pinned = "m", arrived = setOf("c")))
        // The pinned one went away: the first.
        assertEquals(0, IslandModel.front(q, pinned = "gone", arrived = emptySet()))
    }

    @Test
    fun theCarouselWraps() {
        assertEquals(1, IslandModel.turn(0, 3, +1))
        assertEquals(2, IslandModel.turn(0, 3, -1))
        assertEquals(0, IslandModel.turn(2, 3, +1))
        assertEquals(0, IslandModel.turn(0, 0, +1))
    }

    @Test
    fun mediaShowsDockedOrWithoutATile() {
        assertTrue(IslandModel.mediaShows(playing = true, docked = true, tileShown = true))
        assertTrue(IslandModel.mediaShows(playing = false, docked = true, tileShown = true))
        assertTrue(IslandModel.mediaShows(playing = true, docked = false, tileShown = false))
        assertFalse(IslandModel.mediaShows(playing = true, docked = false, tileShown = true))
        assertFalse(IslandModel.mediaShows(playing = false, docked = false, tileShown = false))
    }

    @Test
    fun timesRead() {
        assertEquals("4:05", IslandModel.timeLeft(245_000L, 0L))
        assertEquals("1:02:03", IslandModel.timeLeft(3_723_000L, 0L))
        assertEquals("0:01", IslandModel.timeLeft(500L, 0L))
        assertEquals("0:00", IslandModel.timeLeft(0L, 5_000L))
        assertEquals("0:42", IslandModel.elapsed(1_000L, 43_500L))
        assertEquals("0:00", IslandModel.elapsed(10_000L, 0L))
        assertEquals("3:45", IslandModel.trackTime(225_000L))
    }

    @Test
    fun theIslandPullsHarderAsTheCardNears() {
        assertEquals(1f, IslandModel.pull(50f, armedPx = 100f, reachPx = 400f), 0f)
        assertEquals(0.5f, IslandModel.pull(250f, armedPx = 100f, reachPx = 400f), 1e-6f)
        assertEquals(0f, IslandModel.pull(600f, armedPx = 100f, reachPx = 400f), 0f)
    }

    @Test
    fun itHidesFullScreenAndInPhoneLandscape() {
        assertFalse(IslandModel.autoHidden(statusBarVisible = true, landscape = false, smallestWidthDp = 360))
        assertTrue(IslandModel.autoHidden(statusBarVisible = false, landscape = false, smallestWidthDp = 360))
        assertTrue(IslandModel.autoHidden(statusBarVisible = true, landscape = true, smallestWidthDp = 360))
        // A big inner screen turned sideways keeps it.
        assertFalse(IslandModel.autoHidden(statusBarVisible = true, landscape = true, smallestWidthDp = 700))
    }

    @Test
    fun itCentresUnderAMiddleCutoutElseOnTheScreen() {
        assertEquals(500f, IslandModel.centreX(1000, 480, 520), 0f)
        assertEquals(530f, IslandModel.centreX(1000, 510, 550), 0f)
        // A corner camera: the screen's middle.
        assertEquals(500f, IslandModel.centreX(1000, 880, 940), 0f)
        assertEquals(500f, IslandModel.centreX(1000, null, null), 0f)
    }

    @Test
    fun appColorsRoundTrip() {
        val c = IslandModel.AppColors(0xFF123456.toInt(), 0xFFFFFFFF.toInt())
        val parsed = IslandModel.parseAppColors(setOf(IslandModel.formatAppColors("com.x", c), "bad", "|1|2"))
        assertEquals(mapOf("com.x" to c), parsed)
    }

    @Test
    fun textReadsOnItsBackground() {
        assertEquals(0xFFFFFFFF.toInt(), IslandModel.readableOn(0xFF000000.toInt()))
        assertEquals(0xFF111111.toInt(), IslandModel.readableOn(0xFFFFFFFF.toInt()))
        assertEquals(0xFF111111.toInt(), IslandModel.readableOn(0xFFFFD34D.toInt()))
    }

    @Test
    fun vividPicksTheMostColourfulPixel() {
        val grey = intArrayOf(0xFF808080.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        assertNull(IslandModel.vivid(grey))
        val withRed = grey + 0xFFE02020.toInt()
        assertEquals(0xFFE02020.toInt(), IslandModel.vivid(withRed))
        // A dark colour is lifted so it reads on black.
        val lifted = IslandModel.vivid(intArrayOf(0xFF400060.toInt()))!!
        assertTrue(((lifted shr 8) and 0xFF).coerceAtLeast(lifted and 0xFF) >= 160)
    }

    @Test
    fun weatherLookFollowsTheSky() {
        assertEquals(WeatherLook.CLEAR_DAY, IslandModel.weatherLook(0, isDay = true, falling = false))
        assertEquals(WeatherLook.CLEAR_NIGHT, IslandModel.weatherLook(1, isDay = false, falling = false))
        assertEquals(WeatherLook.CLOUD, IslandModel.weatherLook(3, isDay = true, falling = false))
        // A rain code with nothing falling is cloud, as in the living scene.
        assertEquals(WeatherLook.CLOUD, IslandModel.weatherLook(61, isDay = true, falling = false))
        assertEquals(WeatherLook.RAIN, IslandModel.weatherLook(61, isDay = true, falling = true))
        assertEquals(WeatherLook.SNOW, IslandModel.weatherLook(73, isDay = true, falling = true))
        assertEquals(WeatherLook.STORM, IslandModel.weatherLook(95, isDay = false, falling = true))
        assertEquals(WeatherLook.FOG, IslandModel.weatherLook(45, isDay = true, falling = false))
    }

    @Test
    fun busyHidesOnlyWhenSetAndNothingNeedsControls() {
        assertFalse(IslandModel.hiddenWhileBusy(IslandModel.Busy.SMALL, needsControls = false))
        assertFalse(IslandModel.hiddenWhileBusy(IslandModel.Busy.SMALL, needsControls = true))
        assertTrue(IslandModel.hiddenWhileBusy(IslandModel.Busy.HIDE, needsControls = false))
        assertFalse(IslandModel.hiddenWhileBusy(IslandModel.Busy.HIDE, needsControls = true))
    }

    private fun n(k: String) = Item(Kind.NOTIFICATION, k)

    @Test fun dismissingAdvancesAndWraps() {
        val three = listOf(Item(Kind.MEDIA, "m"), n("a"), n("b"), n("c"))
        // The one being read goes: the next notification after it.
        assertEquals("b", IslandModel.nextAfterRemoval(three, three - n("a"), "a"))
        assertEquals("c", IslandModel.nextAfterRemoval(three, three - n("b"), "b"))
        // The last one goes: round to the first notification left (not the music).
        assertEquals("a", IslandModel.nextAfterRemoval(three, three - n("c"), "c"))
        // One by one, as fast as you like: b, then c, then nothing (close).
        val afterA = three - n("a")
        assertEquals("c", IslandModel.nextAfterRemoval(afterA, afterA - n("b"), "b"))
        assertNull(IslandModel.nextAfterRemoval(listOf(Item(Kind.MEDIA, "m"), n("c")), listOf(Item(Kind.MEDIA, "m")), "c"))
        assertNull(IslandModel.nextAfterRemoval(emptyList(), emptyList(), "x"))
        // Two gone at once (the next one too): the one after those.
        assertEquals("c", IslandModel.nextAfterRemoval(three, listOf(Item(Kind.MEDIA, "m"), n("c")), "a"))
        // Only one that arrived meanwhile is left: that one.
        assertEquals("d", IslandModel.nextAfterRemoval(listOf(n("a")), listOf(n("d")), "a"))
    }

    @Test fun openCarouselHoldsStill() {
        val before = listOf("a", "b", "c")
        // A new notification sorted in front by the feed goes to the end while the card is open.
        assertEquals(listOf("a", "b", "c", "d"), IslandModel.stable(listOf(n("d"), n("a"), n("b"), n("c")), before).map { it.key })
        // Kinds keep their priority: a call still comes first.
        assertEquals(listOf("call", "a", "b", "c"),
            IslandModel.stable(listOf(n("a"), Item(Kind.CALL, "call"), n("b"), n("c")), before).map { it.key })
        // The open one stays in front when something new arrives (only non-notifications may take it).
        val q = IslandModel.stable(listOf(n("d"), n("a"), n("b"), n("c")), before)
        assertEquals(1, IslandModel.front(q, "b", emptySet()))
    }
}
