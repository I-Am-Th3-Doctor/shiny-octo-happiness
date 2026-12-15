package dev.searchlight.lookout

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import dev.searchlight.lookout.overlay.OverlayService

/** Invisible trampoline for the QS tile, ASSIST intent and assistant gesture. */
class SummonActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        summon(this)
        finish()
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
    }

    companion object {
        fun summon(ctx: android.content.Context) {
            val svc = OverlayService.instance
            if (svc != null) svc.openSearch()
            else ctx.startActivity(Intent(ctx, SearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
