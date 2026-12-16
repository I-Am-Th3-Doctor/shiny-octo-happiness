package dev.searchlight.lookout.system

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.SummonActivity
import java.text.DateFormat
import java.util.Date

/** QS tile: tap to summon search from anywhere. */
class SearchTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; subtitle = "Search"; updateTile() }
    }

    override fun onClick() {
        Triggers.fired(Trigger.QS_TILE, "tile tap", "search")
        val pi = PendingIntent.getActivity(this, 0,
            Intent(this, SummonActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        if (isLocked) unlockAndRun { startActivityAndCollapse(pi) } else startActivityAndCollapse(pi)
    }
}

/** QS tile: pause the pill and Juice for one hour (tap again to resume). */
class PauseTileService : TileService() {
    companion object {
        fun refresh(ctx: Context) = runCatching {
            requestListeningState(ctx, ComponentName(ctx, PauseTileService::class.java))
        }
    }

    override fun onStartListening() = render()

    override fun onClick() {
        val p = LookoutApp.prefs
        if (p.isPaused) p.resume() else p.pauseOneHour()
        render()
    }

    private fun render() {
        val p = LookoutApp.prefs
        qsTile?.apply {
            if (p.isPaused) {
                state = Tile.STATE_ACTIVE
                label = "Lookout paused"
                subtitle = "Until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(p.pausedUntil))
            } else {
                state = Tile.STATE_INACTIVE
                label = "Pause Lookout"
                subtitle = "For 1 hour"
            }
            updateTile()
        }
    }
}
