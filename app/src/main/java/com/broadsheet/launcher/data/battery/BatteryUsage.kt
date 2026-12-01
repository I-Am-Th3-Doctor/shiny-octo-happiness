package com.broadsheet.launcher.data.battery

// Ported from Searchlight (same repository).

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Where the charge went, as far as an ordinary app can see it. With usage access: each app's time on
 * screen (from Android's usage events) and the charge the battery record shows used meanwhile, so
 * the heaviest apps can be named. Without it: the phone as a whole, screen on against screen off,
 * from Broadsheet's own record. Android keeps exact per-app battery figures to system apps.
 */
object BatteryUsage {

    /** Tests: stand in for the usage-access grant (null: the real one). */
    @Volatile var accessOverride: Boolean? = null

    fun hasAccess(context: Context): Boolean {
        accessOverride?.let { return it }
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** The apps' moves to and from the screen between [from] and [now] (empty without access). */
    fun moves(context: Context, from: Long, now: Long): List<Triple<Long, String, Boolean>> {
        if (!hasAccess(context)) return emptyList()
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val out = ArrayList<Triple<Long, String, Boolean>>()
        try {
            val events = usm.queryEvents(from, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> out += Triple(e.timeStamp, e.packageName, true)
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> out += Triple(e.timeStamp, e.packageName, false)
                }
            }
        } catch (e: Exception) { /* no usage data: an empty list */ }
        return out
    }

    /** The screen on and off between [from] and [now] from Android's own events (null without access). */
    fun screenEvents(context: Context, from: Long, now: Long): List<ScreenEvent>? {
        if (!hasAccess(context)) return null
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val out = ArrayList<ScreenEvent>()
        try {
            val events = usm.queryEvents(from, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> out += ScreenEvent(e.timeStamp, true)
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> out += ScreenEvent(e.timeStamp, false)
                }
            }
        } catch (e: Exception) { return null }
        return out.takeIf { it.isNotEmpty() }
    }

    /** An app's name for the list ("" when it can't be found). */
    fun label(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { "" }
}
