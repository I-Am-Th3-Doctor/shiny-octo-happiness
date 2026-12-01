package com.broadsheet.launcher.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.broadsheet.launcher.app
import com.broadsheet.launcher.data.Wallpapers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Sunset / sunrise alarm: switches the system wallpaper to the night or day print. */
class WallpaperNightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { Wallpapers.syncNight(context, context.app.store) } finally { pending.finish() }
        }
    }
}
