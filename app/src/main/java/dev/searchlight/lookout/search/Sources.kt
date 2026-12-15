package dev.searchlight.lookout.search

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import java.time.LocalDate
import java.time.ZoneId

data class ContactHit(val id: Long, val lookup: String?, val name: String, val number: String, val label: String?)

data class EventHit(
    val id: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val location: String?,
    val joinUrl: String?,
    val color: Int,
)

object ContactsSource {
    fun granted(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun search(ctx: Context, q: String, limit: Int = 5): List<ContactHit> {
        if (q.length < 2 || !granted(ctx)) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q))
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
        )
        val out = LinkedHashMap<Long, ContactHit>()
        runCatching {
            ctx.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < limit * 2) {
                    val id = c.getLong(0)
                    val superPrimary = c.getInt(6) == 1
                    if (out.containsKey(id) && !superPrimary) continue
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, c.getInt(4), c.getString(5)).toString()
                    out[id] = ContactHit(id, c.getString(1), c.getString(2) ?: continue, c.getString(3) ?: continue, label)
                }
            }
        }
        return out.values.take(limit)
    }
}

object CalendarSource {
    private val meeting = Regex(
        "https?://(?:[\\w-]+\\.)?(?:meet\\.google\\.com/[a-z\\-]+|zoom\\.us/(?:j|my|w)/[^\\s<>\"]+|teams\\.microsoft\\.com/l/meetup-join/[^\\s<>\"]+|teams\\.live\\.com/meet/[^\\s<>\"]+|webex\\.com/[^\\s<>\"]+|whereby\\.com/[^\\s<>\"]+|meet\\.jit\\.si/[^\\s<>\"]+|facetime\\.apple\\.com/[^\\s<>\"]+)",
        RegexOption.IGNORE_CASE,
    )

    fun granted(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun eventsOn(ctx: Context, day: LocalDate): List<EventHit> {
        if (!granted(ctx)) return emptyList()
        val zone = ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, start)
        ContentUris.appendId(b, end)
        val proj = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.DISPLAY_COLOR,
        )
        val out = ArrayList<EventHit>()
        runCatching {
            ctx.contentResolver.query(b.build(), proj, "${CalendarContract.Instances.VISIBLE}=1", null,
                "${CalendarContract.Instances.ALL_DAY} DESC, ${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    val loc = c.getString(5)
                    val desc = c.getString(6)
                    val join = meeting.find(loc.orEmpty())?.value ?: meeting.find(desc.orEmpty())?.value
                    out += EventHit(c.getLong(0), c.getString(1)?.ifBlank { null } ?: "(No title)", c.getLong(2), c.getLong(3),
                        c.getInt(4) == 1, loc?.ifBlank { null }, join?.trimEnd('.', ',', ')'), c.getInt(7))
                }
            }
        }
        return out
    }
}
