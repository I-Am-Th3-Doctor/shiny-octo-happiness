package com.broadsheet.launcher.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UpcomingEvent(
    val eventId: Long,
    val title: String,
    val begin: Long,
    val end: Long,
) {
    /** Identifies this one occurrence, so dismissing it never hides other occurrences. */
    val instanceKey get() = "$eventId@$begin"
}

/**
 * Reads (never writes) the device's synced Google Calendar, primary calendar only,
 * through Android's calendar provider. No account sign-in inside Broadsheet.
 */
class CalendarRepository(private val context: Context) {

    fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun primaryCalendarIds(): List<Long> {
        val ids = mutableListOf<Long>()
        val proj = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.OWNER_ACCOUNT,
            CalendarContract.Calendars.IS_PRIMARY,
        )
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, proj, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val type = c.getString(2) ?: ""
                if (type != "com.google") continue
                val isPrimary = c.getInt(4) == 1 || (c.getString(1) != null && c.getString(1) == c.getString(3))
                if (isPrimary) ids += c.getLong(0)
            }
        }
        return ids
    }

    /**
     * The event that should take over the calendar tile: in progress now, or starting
     * within the next 60 minutes. All-day events and dismissed instances are skipped.
     */
    suspend fun nextUp(dismissed: Set<String>, now: Long = System.currentTimeMillis()): UpcomingEvent? =
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext null
            try {
                val cals = primaryCalendarIds()
                if (cals.isEmpty()) return@withContext null
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(builder, now - 24 * 3600_000L)
                ContentUris.appendId(builder, now + 60 * 60_000L)
                val proj = arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.CALENDAR_ID,
                    CalendarContract.Instances.SELF_ATTENDEE_STATUS,
                )
                val sel = "${CalendarContract.Instances.CALENDAR_ID} IN (${cals.joinToString(",")})"
                val found = mutableListOf<UpcomingEvent>()
                context.contentResolver.query(builder.build(), proj, sel, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                    while (c.moveToNext()) {
                        if (c.getInt(4) == 1) continue
                        if (c.getInt(6) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                        val e = UpcomingEvent(c.getLong(0), c.getString(1)?.ifBlank { null } ?: "(No title)", c.getLong(2), c.getLong(3))
                        val inProgress = e.begin <= now && e.end > now
                        val soon = e.begin > now && e.begin - now <= 60 * 60_000L
                        if ((inProgress || soon) && e.instanceKey !in dismissed) found += e
                    }
                }
                // Prefer what's coming up soonest; among in-progress events, the latest to start.
                found.filter { it.begin > now }.minByOrNull { it.begin }
                    ?: found.maxByOrNull { it.begin }
            } catch (_: Exception) { null }
        }

    /** Opens Google Calendar directly at this event occurrence. */
    fun openEvent(e: UpcomingEvent) {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.eventId)
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(Intent(intent).setPackage(GOOGLE_CALENDAR))
        } catch (_: Exception) {
            try { context.startActivity(intent) } catch (_: Exception) {}
        }
    }

    fun openCalendar(at: Long = System.currentTimeMillis()) {
        val launch = context.packageManager.getLaunchIntentForPackage(GOOGLE_CALENDAR)
        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/$at"))
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    companion object { const val GOOGLE_CALENDAR = "com.google.android.calendar" }
}
