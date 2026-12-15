package dev.searchlight.lookout.live

import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dev.searchlight.lookout.system.Diag

/**
 * Fires a notification's own PendingIntents (its buttons, inline reply, content tap). Lookout
 * never taps the screen: these are the same intents the notification shade would send.
 */
object Actions {
    private fun opts(): Bundle = ActivityOptions.makeBasic()
        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        .toBundle()

    fun send(ctx: Context, pi: PendingIntent?, fill: Intent? = null): Boolean {
        if (pi == null) return false
        return runCatching { pi.send(ctx, 0, fill, null, null, null, opts()); true }
            .onFailure { Diag.error("notification action", it) }.getOrDefault(false)
    }

    fun run(ctx: Context, a: NotifAction) = send(ctx, a.intent)

    /** Inline reply: fill the action's RemoteInput like the shade does, then send it. */
    fun reply(ctx: Context, a: NotifAction, text: String): Boolean {
        val ri: RemoteInput = a.reply ?: return false
        val fill = Intent()
        RemoteInput.addResultsToIntent(arrayOf(ri), fill, Bundle().apply { putCharSequence(ri.resultKey, text) })
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return send(ctx, a.intent, fill)
    }
}
