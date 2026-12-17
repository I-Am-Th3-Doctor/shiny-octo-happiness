package dev.searchlight.lookout

import android.app.Application
import dev.searchlight.lookout.data.Prefs
import dev.searchlight.lookout.search.AppIndex
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.system.Torch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LookoutApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var apps: AppIndex
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        instance = this
        Diag.init(this)
        dev.searchlight.lookout.system.ServiceLog.init(this)
        // Log the accessibility switch flipping, even when it's flipped from outside Lookout.
        runCatching {
            val me = android.content.ComponentName(this, dev.searchlight.lookout.overlay.OverlayService::class.java)
            fun on() = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().split(':').any { android.content.ComponentName.unflattenFromString(it) == me }
            var was = on()
            contentResolver.registerContentObserver(
                android.provider.Settings.Secure.getUriFor(android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false,
                object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        val now = on()
                        if (now != was) {
                            was = now
                            dev.searchlight.lookout.system.ServiceLog.log(now,
                                if (now) "switched on in Android's accessibility settings (or its shortcut)"
                                else "switched off in Android's accessibility settings, the floating accessibility button, or the volume-key shortcut")
                        }
                    }
                })
        }.onFailure { Diag.error("service observer", it) }
        prefs = Prefs(this)
        apps = AppIndex(this, scope)
        runCatching { apps.start() }.onFailure { Diag.error("AppIndex.start", it) }
        runCatching { Torch.init(this) }.onFailure { Diag.error("Torch.init", it) }
    }

    companion object {
        lateinit var instance: LookoutApp
            private set
        val prefs: Prefs get() = instance.prefs
        val apps: AppIndex get() = instance.apps
    }
}
