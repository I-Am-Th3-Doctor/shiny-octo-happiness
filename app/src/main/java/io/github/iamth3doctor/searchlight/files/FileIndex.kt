package io.github.iamth3doctor.searchlight.files

import io.github.iamth3doctor.searchlight.search.FuzzyMatcher
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.min

/** One file or folder in shared storage. The full path is `dirs[dir] + "/" + name`. */
class FileEntry(
    val dir: Int,
    val name: String,
    val size: Long,
    val modified: Long,
    val isDir: Boolean,
    /** MediaStore row id when the entry came from MediaStore (-1: from the disk walk). */
    val storeId: Long = -1,
    /** Which MediaStore collection opens it: [KIND_FILE], [KIND_IMAGE], [KIND_VIDEO], [KIND_AUDIO]. */
    val kind: Int = KIND_FILE,
    /** MediaStore's MIME type, when it knows one. */
    val mime: String? = null,
    /** A granted folder's document URI (Storage Access Framework), for opening; null otherwise. */
    val docUri: String? = null,
) {
    /** Lowercased, accent-stripped name, built once so each keystroke only does indexOf. */
    val folded: String = FileMatcher.fold(name)

    companion object {
        const val KIND_FILE = 0
        const val KIND_IMAGE = 1
        const val KIND_VIDEO = 2
        const val KIND_AUDIO = 3
    }
}

/**
 * An in-memory snapshot of files: a walk of a root (normally /storage/emulated/0), MediaStore's
 * list, or a granted folder's. Pure Kotlin + java.io so it's unit-tested on the JVM.
 *
 * [excluded]: how many entries each [FileJunk.Rule] left out while building (not saved).
 */
class FileIndex(
    val root: String,
    val dirs: List<String>,
    val entries: List<FileEntry>,
    val builtAt: Long,
    val excluded: IntArray = IntArray(FileJunk.Rule.entries.size),
) {

    fun pathOf(e: FileEntry): String = dirs[e.dir] + "/" + e.name

    /** The folder an entry lives in, relative to the root ("" for the root itself). */
    fun relativeDirOf(e: FileEntry): String = relativeDir(e.dir)

    private fun relativeDir(dir: Int): String = dirs[dir].removePrefix(root).trimStart('/')

    /** Lowercased relative folders, made on the first path search. */
    private val foldedDirs: List<String> by lazy { dirs.indices.map { FileMatcher.fold(relativeDir(it)) } }

    /** A dotfile or something in a dot folder (listed, marked hidden). */
    fun isHidden(e: FileEntry): Boolean = FileJunk.isHidden(relativeDirOf(e), e.name)

    /** The [limit] most recently changed files (not folders, not hidden), newest first. */
    fun recent(limit: Int): List<FileEntry> = entries.asSequence()
        .filter { !it.isDir && it.modified > 0 && !it.name.startsWith('.') }
        .sortedByDescending { it.modified }
        .filter { !isHidden(it) }
        .take(limit)
        .toList()

    fun search(rawQuery: String, limit: Int, now: Long, cancelled: () -> Boolean = { false }): List<FileEntry> =
        searchScored(rawQuery, limit, now, cancelled).map { it.first }

    /**
     * Every match (up to [limit]) with its score, best first, so indexes can be merged and
     * counted. Name tiers (exact, prefix, word, anywhere: [FileMatcher.score]) come first, then
     * the extension ("pdf": every PDF), then the folder ("whatsapp", "download/report").
     */
    fun searchScored(rawQuery: String, limit: Int, now: Long, cancelled: () -> Boolean = { false }): List<Pair<FileEntry, Int>> {
        val q = FuzzyMatcher.normalize(rawQuery).trim('/')
        if (q.length < 2) return emptyList()
        val qc = FuzzyMatcher.compact(q)
        val words = q.split(' ', '/').filter { it.isNotEmpty() }
        val pathQuery = q.contains('/')
        val scored = ArrayList<Pair<FileEntry, Int>>()
        for ((i, e) in entries.withIndex()) {
            if (i and 4095 == 0 && cancelled()) return emptyList()
            val s = if (pathQuery) pathScore(q, words, e) else FileMatcher.nameScore(q, qc, e.folded, words).let { n ->
                if (n > 0) n else folderScore(q, words, e)
            }
            if (s > 0) scored += e to s + FileMatcher.recencyBoost(e.modified, now) + if (e.isDir) 10 else 0
        }
        // Typos only when few names match: a typo guess never pushes out a real match.
        if (scored.size < FileMatcher.TYPO_WHEN_FEWER && qc.length >= FileMatcher.MIN_TYPO && words.size == 1 && !pathQuery) {
            for ((i, e) in entries.withIndex()) {
                if (i and 4095 == 0 && cancelled()) return emptyList()
                if (FileMatcher.nameScore(q, qc, e.folded, words) > 0 || folderScore(q, words, e) > 0) continue
                if (FileMatcher.oneTypo(qc, e.folded)) scored += e to FileMatcher.TYPO + FileMatcher.recencyBoost(e.modified, now)
            }
        }
        scored.sortWith(COMPARE)
        return if (scored.size > limit) scored.subList(0, limit).toList() else scored
    }

    /** "download/report": the folder and name together. */
    private fun pathScore(q: String, words: List<String>, e: FileEntry): Int {
        val full = foldedDirs[e.dir] + "/" + e.folded
        return when {
            full.endsWith(q) -> FileMatcher.PATH_END
            full.contains(q) -> FileMatcher.PATH_IN
            words.size > 1 && FileMatcher.inOrder(full, words) -> FileMatcher.PATH_WORDS
            else -> 0
        }
    }

    /** The name didn't match: does its folder ("whatsapp", or "work invoice" across both)? */
    private fun folderScore(q: String, words: List<String>, e: FileEntry): Int {
        val dir = foldedDirs[e.dir]
        if (dir.isEmpty()) return 0
        if (q.length >= 3 && dir.contains(q)) return FileMatcher.FOLDER
        if (words.size > 1 && words.all { dir.contains(it) || e.folded.contains(it) }) return FileMatcher.FOLDER_WORDS
        return 0
    }

    fun write(file: File) {
        val tmp = File(file.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { out ->
            out.writeInt(VERSION)
            out.writeUTF(root)
            out.writeLong(builtAt)
            out.writeInt(dirs.size)
            dirs.forEach(out::writeUTF)
            out.writeInt(entries.size)
            for (e in entries) {
                out.writeInt(e.dir)
                out.writeUTF(e.name)
                out.writeLong(e.size)
                out.writeLong(e.modified)
                out.writeBoolean(e.isDir)
            }
        }
        tmp.renameTo(file)
    }

    companion object {
        private const val VERSION = 2 // 2: hidden files kept, junk left out
        const val DEFAULT_MAX_ENTRIES = 400_000

        val EMPTY = FileIndex("", emptyList(), emptyList(), 0)

        /** Best score first; then the shorter name, then the newer file. */
        val COMPARE: Comparator<Pair<FileEntry, Int>> = compareByDescending<Pair<FileEntry, Int>> { it.second }
            .thenBy { it.first.name.length }.thenByDescending { it.first.modified }

        fun read(file: File): FileIndex? = try {
            DataInputStream(file.inputStream().buffered(1 shl 16)).use { input ->
                if (input.readInt() != VERSION) return null
                val root = input.readUTF()
                val builtAt = input.readLong()
                val dirs = List(input.readInt()) { input.readUTF() }
                val entries = List(input.readInt()) {
                    FileEntry(input.readInt(), input.readUTF(), input.readLong(), input.readLong(), input.readBoolean())
                }
                FileIndex(root, dirs, entries, builtAt)
            }
        } catch (e: Exception) {
            null
        }

        /**
         * Walks [root] depth-first. Hidden files and folders are kept (marked hidden in results);
         * only [FileJunk] is left out: thumbnails, caches, trash, Android/data + Android/obb
         * (app-private, unreadable anyway). Android/media, where WhatsApp and others keep your
         * photos and documents, stays.
         */
        fun scan(
            root: File,
            now: Long,
            maxEntries: Int = DEFAULT_MAX_ENTRIES,
            cancelled: () -> Boolean = { false },
            progress: (Int) -> Unit = {},
        ): FileIndex? {
            val rootPath = root.absolutePath.trimEnd('/')
            val excluded = IntArray(FileJunk.Rule.entries.size)
            val dirs = ArrayList<String>()
            val entries = ArrayList<FileEntry>()
            val stack = ArrayDeque<String>()
            stack.addLast(rootPath)
            while (stack.isNotEmpty()) {
                if (cancelled()) return null
                val dirPath = stack.removeLast()
                val children = File(dirPath).listFiles() ?: continue
                val dirIndex = dirs.size
                dirs += dirPath
                val rel = dirPath.removePrefix(rootPath).trimStart('/')
                for (child in children) {
                    val name = child.name
                    val isDir = child.isDirectory
                    val path = "$dirPath/$name"
                    val junk = if (isDir) FileJunk.ofDir(if (rel.isEmpty()) name else "$rel/$name") else FileJunk.ofName(name)
                    if (junk != null) {
                        excluded[junk.ordinal]++
                        continue
                    }
                    entries += FileEntry(dirIndex, name, if (isDir) 0 else child.length(), child.lastModified(), isDir)
                    if (isDir) stack.addLast(path)
                    if (entries.size >= maxEntries) return FileIndex(rootPath, dirs, entries, now, excluded)
                    if (entries.size % 5000 == 0) progress(entries.size)
                }
            }
            return FileIndex(rootPath, dirs, entries, now, excluded)
        }
    }
}

/** Substring-based scoring for file names: fast enough for hundreds of thousands of entries. */
object FileMatcher {

    fun fold(name: String): String {
        var ascii = true
        for (c in name) if (c.code >= 128) { ascii = false; break }
        if (ascii) return name.lowercase()
        return buildString(name.length) { name.forEach { append(FuzzyMatcher.fold(it)) } }
    }

    /**
     * @param q normalized query, [qc] the same with separators removed.
     *  1000 exact (with or without extension) · 900 prefix · 800 word start ("tax" in
     *  "2024_tax_return.pdf") · 600 anywhere · 550 ignoring separators ("taxreturn") ·
     *  520 every word of a several-word query, in any order ("return tax"). One-typo matches
     *  ([oneTypo], [TYPO]) are a separate, later pass.
     */
    fun score(q: String, qc: String, folded: String, words: List<String> = emptyList()): Int {
        if (folded == q) return 1000
        val dot = folded.lastIndexOf('.')
        if (dot > 0 && folded.length - dot <= 6 && folded.regionMatches(0, q, 0, dot) && q.length == dot) return 1000
        if (folded.startsWith(q)) return 900 + coverage(q.length, folded.length)
        var idx = folded.indexOf(q)
        var best = 0
        while (idx > 0) {
            val prev = folded[idx - 1]
            if (!prev.isLetterOrDigit()) return 800 + coverage(q.length, folded.length)
            if (best == 0) best = 600 - min(idx, 50)
            idx = folded.indexOf(q, idx + 1)
        }
        if (best > 0) return best
        if (qc.length >= 3 && containsIgnoringSeparators(folded, qc)) return 550
        if (words.size > 1 && words.all { folded.contains(it) }) return 520
        return 0
    }

    /**
     * [score], with a match only in the extension ranked as a type match: "pdf" lists every
     * PDF below names that contain "pdf".
     */
    fun nameScore(q: String, qc: String, folded: String, words: List<String> = emptyList()): Int {
        val s = score(q, qc, folded, words)
        val dot = folded.lastIndexOf('.')
        if (dot <= 0 || folded.length - dot > 7) return s
        val ext = folded.substring(dot + 1)
        val qe = q.removePrefix(".")
        val inBase = folded.regionMatchesAnywhere(q, dot)
        if (!inBase && s in 1 until 1000 && !q.contains('.')) {
            return when {
                ext == qe -> EXTENSION
                ext.startsWith(qe) -> EXTENSION_PART
                else -> s
            }
        }
        if (s == 0 && ext == qe) return EXTENSION
        return s
    }

    /** Does [q] occur in this[0, end)? */
    private fun String.regionMatchesAnywhere(q: String, end: Int): Boolean {
        val i = indexOf(q)
        return i >= 0 && i + q.length <= end
    }

    /** [words] all in [hay], in this order. */
    fun inOrder(hay: String, words: List<String>): Boolean {
        var from = 0
        for (w in words) {
            val i = hay.indexOf(w, from)
            if (i < 0) return false
            from = i + w.length
        }
        return true
    }

    // Below the name tiers (1000 exact … 520 every word, see [score]):
    /** "download/report" at the end of folder/name, or anywhere in it. */
    const val PATH_END = 760
    const val PATH_IN = 720
    /** "pdf": the extension; "pd": its start. */
    const val EXTENSION = 500
    const val EXTENSION_PART = 470
    /** "download/rep port": every part, in order. */
    const val PATH_WORDS = 450
    /** "whatsapp": the folder's name; "work invoice": every word, in folder or name. */
    const val FOLDER_WORDS = 420
    const val FOLDER = 400

    /** Queries this long (letters and digits) may match a name with one typo. */
    const val MIN_TYPO = 4
    const val TYPO = 300
    /** Typo guesses only when fewer real matches than this. */
    const val TYPO_WHEN_FEWER = 30

    /**
     * Is one word of [folded] (the name's runs of letters and digits; the extension too) within
     * one typo of [qc] (a substitution, insertion, deletion or swap of neighbours), or does a
     * word start with [qc] give or take one typo? "reciept" → "receipt.pdf", "invioce" →
     * "invoice_march.pdf". No allocation, so it can run over every file.
     */
    fun oneTypo(qc: String, folded: String): Boolean {
        var i = 0
        val n = folded.length
        while (i < n) {
            while (i < n && !folded[i].isLetterOrDigit()) i++
            val start = i
            while (i < n && folded[i].isLetterOrDigit()) i++
            val len = i - start
            val longer = len > qc.length // a longer word: its start, with one typo ("reciept" → "receipts")
            if (len >= qc.length - 1 && withinOne(qc, folded, start, if (longer) qc.length + 1 else len, longer)) return true
        }
        return false
    }

    /**
     * [qc] against folded[start, start+len): within one edit. With [prefix], only the start of a
     * longer word is compared, so a trailing difference is free (it's a prefix match).
     */
    private fun withinOne(qc: String, s: String, start: Int, len: Int, prefix: Boolean): Boolean {
        val m = qc.length
        var a = 0
        var b = 0
        while (a < m && b < len && qc[a] == s[start + b]) { a++; b++ }
        if (a == m) return prefix || len - b <= 1
        if (b == len) return m - a <= 1 && !prefix
        fun rest(x: Int, y: Int): Boolean {
            var p = x
            var q = y
            while (p < m && q < len && qc[p] == s[start + q]) { p++; q++ }
            return p == m && (prefix || q == len)
        }
        // substitution, insertion in the name, deletion from the name, swap of neighbours
        if (rest(a + 1, b + 1)) return true
        if (rest(a, b + 1)) return true
        if (rest(a + 1, b)) return true
        return a + 1 < m && b + 1 < len && qc[a] == s[start + b + 1] && qc[a + 1] == s[start + b] && rest(a + 2, b + 2)
    }

    /** Is [needle] (letters/digits only) a substring of [hay] once its separators are skipped? No allocation. */
    internal fun containsIgnoringSeparators(hay: String, needle: String): Boolean {
        val first = needle[0]
        for (start in hay.indices) {
            if (hay[start] != first) continue
            var h = start + 1
            var n = 1
            while (n < needle.length && h < hay.length) {
                val c = hay[h++]
                if (!c.isLetterOrDigit()) continue
                if (c != needle[n]) break
                n++
            }
            if (n == needle.length) return true
        }
        return false
    }

    /** Recently touched files float up a little: +30 this week, +15 this month. */
    fun recencyBoost(modified: Long, now: Long): Int {
        val age = now - modified
        return when {
            age < 7 * DAY -> 30
            age < 30 * DAY -> 15
            else -> 0
        }
    }

    private const val DAY = 24L * 60 * 60 * 1000

    private fun coverage(matched: Int, total: Int) = if (total <= 0) 0 else min(20, 20 * matched / total)
}
