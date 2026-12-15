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
