package io.github.iamth3doctor.searchlight.search

import io.github.iamth3doctor.searchlight.apps.AppEntry
import io.github.iamth3doctor.searchlight.calendar.EventEntry
import io.github.iamth3doctor.searchlight.contacts.ContactEntry
import io.github.iamth3doctor.searchlight.data.WebTarget
import io.github.iamth3doctor.searchlight.files.FileEntry
import io.github.iamth3doctor.searchlight.files.FileIndex
import io.github.iamth3doctor.searchlight.media.PhotoEntry
import io.github.iamth3doctor.searchlight.media.SongEntry
import io.github.iamth3doctor.searchlight.messages.MessageEntry

sealed interface SearchResult {
    class Calc(val expression: String, val value: String) : SearchResult
    /** A unit or currency conversion: [value] shown big (and copied on tap), [detail] under it. */
    class Convert(val value: String, val detail: String, val copyText: String) : SearchResult
    /** "y lofi": search [match]'s app for its query. */
    class Shortcut(val match: PrefixShortcuts.Match) : SearchResult
    /** While a shortcut key is typed alone: what typing on will search. */
    class ShortcutHint(val target: PrefixShortcuts.Target) : SearchResult
    class Event(val entry: EventEntry) : SearchResult
    class App(val entry: AppEntry) : SearchResult
    /** "Did you mean Instagram?": search's best guess when no app name matched the query directly. */
    class DidYouMean(val entry: AppEntry) : SearchResult
    class Contact(val entry: ContactEntry) : SearchResult
    class Song(val entry: SongEntry) : SearchResult
    class Photo(val entry: PhotoEntry) : SearchResult
    /** [matchIndex] is where the query matched in the body, or -1 if it matched the sender. */
    class Message(val entry: MessageEntry, val sender: String, val matchIndex: Int) : SearchResult
    class File(val index: FileIndex, val entry: FileEntry) : SearchResult {
        /** MediaStore's URI for a file that came from there (its collection's, so viewers know it); else null. */
        fun contentUri(): android.net.Uri? {
            entry.docUri?.let { return android.net.Uri.parse(it) }
            if (entry.storeId < 0) return null
            val base = when (entry.kind) {
                FileEntry.KIND_IMAGE -> android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                FileEntry.KIND_VIDEO -> android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                FileEntry.KIND_AUDIO -> android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else -> android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL)
            }
            return android.content.ContentUris.withAppendedId(base, entry.storeId)
        }
    }
    /**
     * In Files when no file matched and search can't see every file: why, and a tap to fix it.
     * [partial]: photos, videos and music are searched, documents aren't.
     */
    class FileAccess(val partial: Boolean) : SearchResult
    /** The end of the Files section's page: [remaining] more files match; a tap shows the next page. */
    class MoreFiles(val remaining: Int) : SearchResult
    class Web(val query: String, val engine: WebTarget) : SearchResult
    /** "Search contacts, files & more" — shown until access is granted or the hint is dismissed. */
    data object AccessHint : SearchResult
}
