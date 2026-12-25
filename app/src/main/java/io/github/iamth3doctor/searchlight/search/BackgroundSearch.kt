package io.github.iamth3doctor.searchlight.search

import android.os.Handler
import android.os.Looper
import io.github.iamth3doctor.searchlight.calendar.CalendarSearch
import io.github.iamth3doctor.searchlight.files.FileSearch
import io.github.iamth3doctor.searchlight.media.MediaRepository
import io.github.iamth3doctor.searchlight.messages.MessageRepository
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
     * replaces a pending one and cancels one already running. [onResult] gets the other slow
     * results (and a file-access row if one's due) and every matching file, best first.
     */
    fun search(query: String, onResult: (List<SearchResult>, FileMatches) -> Unit) {
        val gen = generation.incrementAndGet()
        pending?.let(main::removeCallbacks)
        val start = Runnable { pending = null; launch(query, gen, onResult) }
        pending = start
        main.postDelayed(start, DEBOUNCE_MS)
    }

    /** The search panel opened with nothing typed: the most recently changed files. */
    fun recent(onResult: (FileMatches) -> Unit) {
        val gen = generation.incrementAndGet()
        pending?.let(main::removeCallbacks)
        pending = null
        val sources = files.sources()
        worker.execute {
            if (generation.get() != gen) return@execute
            val seen = HashSet<String>()
            val all = ArrayList<SearchResult.File>()
            for (ix in sources) for (e in ix.recent(MAX_RECENT)) {
                if (seen.add(ix.pathOf(e))) all += SearchResult.File(ix, e)
            }
            all.sortByDescending { it.entry.modified }
            val list = all.take(MAX_RECENT)
            main.post { if (generation.get() == gen) onResult(FileMatches("", list.size, list)) }
        }
    }

    private fun launch(query: String, gen: Int, onResult: (List<SearchResult>, FileMatches) -> Unit) {
        if (generation.get() != gen) return
        val sources = files.sources()
        val photosFromMedia = media.searchesPhotos()
        val full = files.hasPermission()
        val some = files.hasSomeAccess()
        worker.execute {
            val cancelled = { generation.get() != gen }
            if (cancelled()) return@execute
            val out = ArrayList<SearchResult>()

            calendar.search(query, MAX_EVENTS).forEach { out += SearchResult.Event(it) }
            media.searchSongs(query, MAX_SONGS).forEach { out += SearchResult.Song(it) }
            if (photosFromMedia) media.searchPhotos(query, MAX_PHOTOS).forEach { out += SearchResult.Photo(it) }
            messages.search(query, MAX_MESSAGES, cancelled).forEach { (m, idx) ->
                out += SearchResult.Message(m, messages.senderName(m), idx)
            }
            if (cancelled()) return@execute

            // Every source, every match: the walk first (it has folders), then MediaStore, then
            // granted folders; a file in more than one is listed once.
            val now = System.currentTimeMillis()
            val merged = ArrayList<Pair<SearchResult.File, Int>>()
            val seen = HashSet<String>()
            for (ix in sources) {
                for ((e, score) in ix.searchScored(query, Int.MAX_VALUE, now, cancelled)) {
                    if (seen.add(ix.pathOf(e))) merged += SearchResult.File(ix, e) to score
                }
                if (cancelled()) return@execute
            }
            merged.sortWith(compareByDescending<Pair<SearchResult.File, Int>> { it.second }
                .thenBy { it.first.entry.name.length }.thenByDescending { it.first.entry.modified })
            val found = merged.map { it.first }
            files.lastQuery = query.trim()
            files.lastResultCount = found.size
            files.lastQueryAt = now
            // Never a silent nothing: no file matched and search can't see every file → say why.
            if (found.isEmpty() && !full && FuzzyMatcher.normalize(query).length >= 2) {
                out += SearchResult.FileAccess(partial = some)
            }

            val matches = FileMatches(query, found.size, found)
            main.post { if (!cancelled()) onResult(out, matches) }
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
        const val MAX_RECENT = 30
        /** Typing faster than this doesn't start a search per letter. */
        const val DEBOUNCE_MS = 120L
    }
}

/** Files matching [query] (all of them, best first): the Files section pages through [items]. */
class FileMatches(val query: String, val total: Int, val items: List<SearchResult.File>) {
    companion object {
        val NONE = FileMatches("", 0, emptyList())
    }
}
