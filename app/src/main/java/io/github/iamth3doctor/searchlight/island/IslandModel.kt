package io.github.iamth3doctor.searchlight.island

/**
 * What the home screen's island shows, as plain data (JVM-tested). One thing at a time, by
 * priority: an incoming call, then a running timer, then media, then charging. Nothing active:
 * the island is hidden.
 */
object IslandModel {

    enum class Kind { CALL, TIMER, MEDIA, CHARGING }

    /** An incoming call posted by [pkg] (its notification's category and call type; never who's calling). */
    data class Call(val pkg: String)

    /** A countdown running in [pkg], ending at [endsAt] (epoch ms). */
    data class Timer(val pkg: String, val endsAt: Long)

    /**
     * Media from the Music tile's session. [docked]: the tile was dragged into the island (it
     * leaves the strip until restored). [tileShown]: a Music tile is in the strip at all.
     */
    data class Media(val playing: Boolean, val docked: Boolean, val tileShown: Boolean)

    data class Charging(val level: Int)

    data class Inputs(
        val call: Call? = null,
        val timer: Timer? = null,
        val media: Media? = null,
        val charging: Charging? = null,
    )

    /**
     * What's active now, or null. Media shows when docked, or when it's playing with no Music
     * tile in the strip to show it (with the tile there, the tile is where it plays until it's
     * dragged up).
     */
    fun active(i: Inputs): Kind? = when {
        i.call != null -> Kind.CALL
        i.timer != null -> Kind.TIMER
        i.media != null && (i.media.docked || (i.media.playing && !i.media.tileShown)) -> Kind.MEDIA
        i.charging != null -> Kind.CHARGING
        else -> null
    }

    /** "4:05", "1:02:03": the time left until [endsAt] at [now], never below zero. */
    fun timeLeft(endsAt: Long, now: Long): String {
        val s = ((endsAt - now + 999) / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /**
     * How strongly the island calls a dragged card in: 0 far away, rising to 1 as the finger
     * nears it. [armedPx]: within this the drop lands in the island.
     */
    fun pull(distancePx: Float, armedPx: Float, reachPx: Float): Float =
        (1f - ((distancePx - armedPx) / (reachPx - armedPx))).coerceIn(0f, 1f)
}
