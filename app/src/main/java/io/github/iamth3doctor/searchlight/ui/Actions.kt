package io.github.iamth3doctor.searchlight.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.contacts.ContactEntry
import io.github.iamth3doctor.searchlight.data.WebTarget
import java.io.File

/** Intents for everything that isn't launching an app. */
object Actions {

    fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    /**
     * A content:// URI another app can be granted for [file]: [content] (MediaStore's, when the
     * file came from there) or our FileProvider's. Null if neither can hand it out (a file
     * outside shared storage, say).
     */
    private fun uriFor(context: Context, file: File, content: Uri? = null): Uri? = content ?: try {
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** MIME for opening: MediaStore's when it has a real one, else from the extension. */
    private fun typeOf(name: String, mime: String?) =
        mime?.takeIf { it.contains('/') && it != "application/octet-stream" } ?: mimeOf(name)

    /**
     * Opens a file in the app that handles its type (ACTION_VIEW, read access granted). No app
     * for the type: the "Open with" chooser for any app.
     */
    fun openFile(context: Context, path: String, content: Uri? = null, mime: String? = null) {
        val file = File(path)
        val uri = uriFor(context, file, content) ?: return cantOpen(context)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, typeOf(file.name, mime))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!start(context, intent, toastOnFail = false)) openWith(context, path, content)
    }

    fun openWith(context: Context, path: String, content: Uri? = null) {
        val file = File(path)
        val uri = uriFor(context, file, content) ?: return cantOpen(context)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(intent, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun share(context: Context, path: String, content: Uri? = null, mime: String? = null) {
        val file = File(path)
        val uri = uriFor(context, file, content) ?: return cantOpen(context)
        val intent = Intent(Intent.ACTION_SEND)
            .setType(typeOf(file.name, mime))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(intent, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun cantOpen(context: Context) {
        Toast.makeText(context, R.string.no_app_for_action, Toast.LENGTH_SHORT).show()
    }

    /** Opens a folder (relative to shared storage) in the system Files app. */
    fun openFolder(context: Context, relativeDir: String) = openFolderDocument(context, "primary:$relativeDir")

    /**
     * The Files app's id for the folder a file at [path] is in: "primary:Download/x" for phone
     * storage, "1A2B-3C4D:Music" for an SD card. Null if it isn't on either (a granted folder
     * from another provider).
     */
    fun folderDocumentId(path: String): String? {
        val dir = path.substringBeforeLast('/', "")
        val primary = android.os.Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        return when {
            dir == primary -> "primary:"
            dir.startsWith("$primary/") -> "primary:" + dir.removePrefix("$primary/")
            dir.startsWith("/storage/") -> {
                val rest = dir.removePrefix("/storage/")
                val volume = rest.substringBefore('/')
                if (volume.isEmpty() || volume == "emulated" || volume == "self") null else "$volume:" + rest.substringAfter('/', "")
            }
            else -> null
        }
    }

    /** Opens the folder [documentId] ("primary:Download") in the system Files app. */
    fun openFolderDocument(context: Context, documentId: String) {
        val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", documentId)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!start(context, intent, toastOnFail = false)) {
            copy(context, "/" + documentId.substringAfter(':'))
            Toast.makeText(context, R.string.folder_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    /** Songs, photos and videos from MediaStore: open in whatever app handles the type. */
    fun openMedia(context: Context, uri: Uri, mime: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        start(context, intent)
    }

    fun shareMedia(context: Context, uri: Uri, mime: String) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openContact(context: Context, c: ContactEntry) =
        start(context, Intent(Intent.ACTION_VIEW, c.lookupUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Opens the dialer with the number filled in; no CALL_PHONE permission needed. */
    fun dial(context: Context, number: String) =
        start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Places the call to [number]. Needs CALL_PHONE (the caller checks); only ever on a tap. */
    fun call(context: Context, number: String) =
        start(context, Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    fun message(context: Context, number: String) =
        start(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** The last web search URL opened (device tests check it without loading anything). */
    @Volatile var lastWebSearchUrl: String? = null
        private set

    fun webSearch(context: Context, engine: WebTarget, query: String): Boolean {
        val url = engine.url(query)
        lastWebSearchUrl = url
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * "y lofi" / "m tacos" / "w turing": the app's own search when it's installed (YouTube's
     * search intent, a Maps geo query), else the same search on the web.
     */
    fun prefixSearch(context: Context, m: io.github.iamth3doctor.searchlight.search.PrefixShortcuts.Match) {
        val q = Uri.encode(m.query)
        val (app, web) = when (m.target) {
            io.github.iamth3doctor.searchlight.search.PrefixShortcuts.Target.YOUTUBE ->
                Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", m.query) to
                    "https://www.youtube.com/results?search_query=$q"
            io.github.iamth3doctor.searchlight.search.PrefixShortcuts.Target.MAPS ->
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")) to "https://www.google.com/maps/search/?api=1&query=$q"
            io.github.iamth3doctor.searchlight.search.PrefixShortcuts.Target.WIKIPEDIA ->
                Intent(Intent.ACTION_VIEW, Uri.parse("https://en.wikipedia.org/wiki/Special:Search?search=$q")) to
                    "https://en.wikipedia.org/wiki/Special:Search?search=$q"
        }
        if (!start(context, app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), toastOnFail = false)) {
            start(context, Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** The last calendar intent's data (tests: which event or day was opened). */
    @Volatile var lastCalendarUri: Uri? = null

    /** Tests: false records [lastCalendarUri] without starting the calendar app. */
    @Volatile var startCalendar = true

    /** The last video-call link opened, and (tests) whether to really open it. */
    @Volatile var lastCallLink: String? = null
    @Volatile var startCallLinks = true

    /** A meeting's video-call link: the Zoom / Meet / Teams app if installed (it claims the link), else the browser. */
    fun openCallLink(context: Context, url: String): Boolean {
        lastCallLink = url
        if (!startCallLinks) return true
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The calendar app on this event, at this occurrence. */
    fun openEvent(context: Context, e: io.github.iamth3doctor.searchlight.calendar.EventEntry) =
        openEvent(context, e.eventId, e.begin, e.end)

    fun openEvent(context: Context, eventId: Long, begin: Long, end: Long): Boolean {
        val uri = android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, eventId)
        lastCalendarUri = uri
        if (!startCalendar) return true
        return start(
            context,
            Intent(Intent.ACTION_VIEW, uri)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, end)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * The calendar app straight at this event (its detail, where the app takes event links, as
     * Google Calendar does); an app that doesn't: the calendar app on the event's day instead.
     */
    fun openEventOrDay(context: Context, eventId: Long, begin: Long, end: Long): Boolean {
        val uri = android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, eventId)
        lastCalendarUri = uri
        if (!startCalendar) return true
        val opened = start(
            context,
            Intent(Intent.ACTION_VIEW, uri)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, end)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            toastOnFail = false,
        )
        return opened || openCalendarAt(context, begin)
    }

    /** The calendar app on the day holding [timeMs]. */
    fun openCalendarAt(context: Context, timeMs: Long): Boolean {
        val uri = android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(timeMs.toString()).build()
        lastCalendarUri = uri
        if (!startCalendar) return true
        return start(context, Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("Searchlight", text))
        Toast.makeText(context, context.getString(R.string.copied, text), Toast.LENGTH_SHORT).show()
    }

    private fun start(context: Context, intent: Intent, toastOnFail: Boolean = true): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        if (toastOnFail) Toast.makeText(context, R.string.no_app_for_action, Toast.LENGTH_SHORT).show()
        false
    } catch (e: SecurityException) {
        if (toastOnFail) Toast.makeText(context, R.string.no_app_for_action, Toast.LENGTH_SHORT).show()
        false
    }
}
