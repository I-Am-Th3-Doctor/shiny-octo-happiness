package io.github.iamth3doctor.searchlight.search

import android.os.Handler
import android.os.Looper
import io.github.iamth3doctor.searchlight.calendar.CalendarSearch
import io.github.iamth3doctor.searchlight.files.FileEntry
import io.github.iamth3doctor.searchlight.files.FileIndex
import io.github.iamth3doctor.searchlight.files.FileSearch
import io.github.iamth3doctor.searchlight.media.MediaRepository
import io.github.iamth3doctor.searchlight.messages.MessageRepository
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * The part of search too big for the main thread: songs, photos, messages and the file index.
 * One worker thread; a newer query cancels an older one mid-scan, so typing never queues up work.
 */
class BackgroundSearch(
    private val files: FileSearch,
    private val media: MediaRepository,
    private val messages: MessageRepository,
    private val calendar: CalendarSearch,
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val generation = AtomicInteger()

    private var pending: Runnable? = null

    /**
     * Searches [query] on the worker after a short pause in typing ([DEBOUNCE_MS]); a newer call
     * replaces a pending one and cancels one already running.
     */
    fun search(query: String, onResult: (List<SearchResult>) -> Unit) {
        val gen = generation.incrementAndGet()
        pending?.let(main::removeCallbacks)
        val start = Runnable { pending = null; launch(query, gen, onResult) }
        pending = start
        main.postDelayed(start, DEBOUNCE_MS)
    }

    private fun launch(query: String, gen: Int, onResult: (List<SearchResult>) -> Unit) {
        if (generation.get() != gen) return
        val index = files.index
        val store = files.store
        val photosFromMedia = media.searchesPhotos()
        val full = files.hasPermission()
        val some = files.hasSomeAccess()
        worker.execute {
            val cancelled = { generation.get() != gen }
            if (cancelled()) return@execute
            val out = ArrayList<SearchResult>()

            calendar.search(query, MAX_EVENTS).forEach { out += SearchResult.Event(it) }
            val songs = media.searchSongs(query, MAX_SONGS)
            songs.forEach { out += SearchResult.Song(it) }
            if (photosFromMedia) media.searchPhotos(query, MAX_PHOTOS).forEach { out += SearchResult.Photo(it) }
            messages.search(query, MAX_MESSAGES, cancelled).forEach { (m, idx) ->
                out += SearchResult.Message(m, messages.senderName(m), idx)
            }
            if (cancelled()) return@execute

            // Songs already listed by title shouldn't show again as files.
            val songPaths = songs.mapNotNullTo(HashSet()) { it.path?.let { p -> File(p).absolutePath } }
            val now = System.currentTimeMillis()
            val want = MAX_FILES + songPaths.size
            // The walk first (it has folders too), then MediaStore's files it doesn't have yet.
            val merged = ArrayList<Triple<FileIndex, FileEntry, Int>>()
            val seen = HashSet<String>()
            for ((e, score) in index.searchScored(query, want, now, cancelled)) {
                val path = index.pathOf(e)
                if (path in songPaths || !seen.add(path)) continue
                merged += Triple(index, e, score)
            }
            if (cancelled()) return@execute
            for ((e, score) in store.searchScored(query, want + MAX_FILES, now, cancelled)) {
                val path = store.pathOf(e)
                if (path in songPaths || !seen.add(path)) continue
                // Photos & videos already in their own section (no All Files Access) don't show twice.
                if (photosFromMedia && (e.kind == FileEntry.KIND_IMAGE || e.kind == FileEntry.KIND_VIDEO)) continue
                if (e.kind == FileEntry.KIND_AUDIO && songs.any { it.id == e.storeId }) continue
                merged += Triple(store, e, score)
            }
            if (cancelled()) return@execute
            merged.sortWith(compareByDescending<Triple<FileIndex, FileEntry, Int>> { it.third }
                .thenBy { it.second.name.length }.thenByDescending { it.second.modified })
            val shown = merged.take(MAX_FILES)
            shown.forEach { (ix, e, _) -> out += SearchResult.File(ix, e) }
            files.lastResultCount = shown.size
            files.lastQueryAt = now
            // Never a silent nothing: no file matched and search can't see every file → say why.
            if (shown.isEmpty() && !full && FuzzyMatcher.normalize(query).length >= 2) {
                out += SearchResult.FileAccess(partial = some)
            }

            main.post { if (!cancelled()) onResult(out) }
        }
    }

    fun cancel() {
        generation.incrementAndGet()
        pending?.let(main::removeCallbacks)
        pending = null
    }

    private companion object {
        const val MAX_SONGS = 4
        const val MAX_EVENTS = 4
        const val MAX_PHOTOS = 8
        const val MAX_MESSAGES = 4
        const val MAX_FILES = 20
        /** Typing faster than this doesn't start a search per letter. */
        const val DEBOUNCE_MS = 120L
    }
}
