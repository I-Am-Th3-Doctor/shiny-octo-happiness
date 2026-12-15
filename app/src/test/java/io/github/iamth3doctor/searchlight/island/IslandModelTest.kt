package io.github.iamth3doctor.searchlight.island

import io.github.iamth3doctor.searchlight.island.IslandModel.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IslandModelTest {

    private val playingTile = IslandModel.Media(playing = true, docked = false, tileShown = true)

    @Test
    fun nothingActiveHidesTheIsland() {
        assertNull(IslandModel.active(IslandModel.Inputs()))
        // Playing with its tile in the strip: the tile shows it, not the island.
        assertNull(IslandModel.active(IslandModel.Inputs(media = playingTile)))
    }

    @Test
    fun oneThingAtATimeByPriority() {
        val all = IslandModel.Inputs(
            call = IslandModel.Call("dialer"),
            timer = IslandModel.Timer("clock", 1_000L),
            media = playingTile.copy(docked = true),
            charging = IslandModel.Charging(72),
        )
        assertEquals(Kind.CALL, IslandModel.active(all))
        assertEquals(Kind.TIMER, IslandModel.active(all.copy(call = null)))
        assertEquals(Kind.MEDIA, IslandModel.active(all.copy(call = null, timer = null)))
        assertEquals(Kind.CHARGING, IslandModel.active(all.copy(call = null, timer = null, media = null)))
    }

    @Test
    fun mediaShowsDockedOrWithoutATile() {
        assertEquals(Kind.MEDIA, IslandModel.active(IslandModel.Inputs(media = playingTile.copy(docked = true))))
        // Docked and paused: it stays, so play can resume from the island.
        assertEquals(Kind.MEDIA, IslandModel.active(IslandModel.Inputs(media = IslandModel.Media(false, docked = true, tileShown = true))))
        assertEquals(Kind.MEDIA, IslandModel.active(IslandModel.Inputs(media = playingTile.copy(tileShown = false))))
        assertNull(IslandModel.active(IslandModel.Inputs(media = IslandModel.Media(false, docked = false, tileShown = false))))
    }

    @Test
    fun timeLeftReads() {
        assertEquals("4:05", IslandModel.timeLeft(245_000L, 0L))
        assertEquals("1:02:03", IslandModel.timeLeft(3_723_000L, 0L))
        assertEquals("0:01", IslandModel.timeLeft(500L, 0L))
        assertEquals("0:00", IslandModel.timeLeft(0L, 5_000L))
    }

    @Test
    fun theIslandPullsHarderAsTheCardNears() {
        assertEquals(1f, IslandModel.pull(50f, armedPx = 100f, reachPx = 400f), 0f)
        assertEquals(0.5f, IslandModel.pull(250f, armedPx = 100f, reachPx = 400f), 1e-6f)
        assertEquals(0f, IslandModel.pull(600f, armedPx = 100f, reachPx = 400f), 0f)
    }
}
