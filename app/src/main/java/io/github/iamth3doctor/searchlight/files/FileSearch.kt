package io.github.iamth3doctor.searchlight.files

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * File search's sources, merged by BackgroundSearch so a file is listed once:
 *
 * - [store]: MediaStore's files on every storage volume (phone storage and an SD card):
 *   Downloads, Documents, DCIM, Pictures, Movies, Music, Android/media. It shows what Android
 *   lets us see: photos, videos and music with those permissions; other apps' documents only
 *   with All Files Access (Android 11 and later).
 * - [trees]: folders you granted (Storage Access Framework), every file in them, documents and
 *   hidden files included. Android doesn't offer the storage root, Download itself,
 *   Android/data or Android/obb for this; Documents and Download's subfolders it does.
 * - [index]: a walk of all of shared storage, only if All Files Access is on (optional, never
 *   asked for by file search).
 *
 * Hidden files are kept (marked hidden); only [FileJunk] is left out.
 *
 * - The last index is loaded from disk at startup, so file results work right after a cold start.
 * - A fresh scan runs at startup, when it's more than [STALE_MS] old on resume, and (debounced)
 *   whenever MediaStore reports changes.
 * - Searching happens in BackgroundSearch, on an immutable snapshot of [index].
 *
 * Public methods: main thread only.
 */
class FileSearch(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val indexer = Executors.newSingleThreadExecutor()
    private val cacheFile = File(context.filesDir, "files.index")
    private val listeners = mutableListOf<() -> Unit>()

    @Volatile var index: FileIndex = FileIndex.EMPTY
        private set

    /** MediaStore's files (see the class comment). */
    @Volatile var store: FileIndex = FileIndex.EMPTY
        private set

    /** The last search's file results (Settings' diagnostics). -1: none yet. */
    @Volatile var lastResultCount = -1
    @Volatile var lastQuery = ""
    @Volatile var lastQueryAt = 0L

    /** Why the last MediaStore query failed, if it did (Settings' diagnostics). */
    @Volatile var storeError: String? = null
        private set
    private var storeQueued = false

    /** Non-null while a scan is running: entries seen so far. */
    @Volatile var scanning: Int? = null
        private set

    private var loadedCache = false
    private var observing = false
    private var scanQueued = false

    /** Full file search: every file, documents included. */
    fun hasPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Any file search at all: All Files Access, media permissions, or a granted folder. */
    fun hasSomeAccess(): Boolean = hasPermission() || hasMediaAccess() || grantedTrees().isNotEmpty()

    /** Photos, videos or music: what MediaStore shows without All Files Access. */
    fun hasMediaAccess(): Boolean = if (Build.VERSION.SDK_INT >= 33) {
        granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) ||
            granted(Manifest.permission.READ_MEDIA_AUDIO) ||
            (Build.VERSION.SDK_INT >= 34 && granted("android.permission.READ_MEDIA_VISUAL_USER_SELECTED"))
    } else {
        granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** What the store and walk can see now, so a change of access reloads the store. */
    private fun accessKey() = "${hasPermission()}|${hasMediaAccess()}|" + if (Build.VERSION.SDK_INT >= 33)
        listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO).joinToString { granted(it).toString() }
    else ""
    private var storeFor: String? = null

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun notifyListeners() = listeners.toList().forEach { it() }

    /** Call on app start and on every resume; cheap when nothing needs doing. */
    fun start() {
        startStore()
        startTrees()
        if (!hasPermission()) {
            if (index !== FileIndex.EMPTY) {
                index = FileIndex.EMPTY
                notifyListeners()
            }
            return
        }
        if (!loadedCache) {
            loadedCache = true
            indexer.execute {
                val cached = FileIndex.read(cacheFile)
                if (cached != null) main.post { if (index === FileIndex.EMPTY) { index = cached; notifyListeners() } }
            }
        }
        if (!observing) {
            observing = true
            context.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
        }
        if (System.currentTimeMillis() - index.builtAt > STALE_MS) rescan()
    }

    private val rescanRunnable = Runnable { rescan() }

    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(rescanRunnable)
            main.postDelayed(rescanRunnable, 30_000)
        }
    }

    // ------------------------------------------------------------------ MediaStore

    private var storeObserving = false
    private val reloadStoreRunnable = Runnable { reloadStore() }

    private val storeObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(reloadStoreRunnable)
            main.postDelayed(reloadStoreRunnable, 5_000) // a download finishing shows up quickly
        }
    }

    private fun startStore() {
        val key = accessKey()
        if (!hasPermission() && !hasMediaAccess()) {
            storeFor = null
            if (store !== FileIndex.EMPTY) {
                store = FileIndex.EMPTY
                notifyListeners()
            }
            return
        }
        if (!storeObserving) {
            storeObserving = true
            try {
                context.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, storeObserver)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't watch MediaStore", e)
            }
        }
        if (key != storeFor || System.currentTimeMillis() - store.builtAt > STALE_MS) {
            storeFor = key
            reloadStore()
        }
    }

    private fun reloadStore() {
        if (storeQueued || (!hasPermission() && !hasMediaAccess())) return
        storeQueued = true
        indexer.execute {
            val fresh = try {
                queryStore().also { storeError = null }
            } catch (t: Throwable) {
                Log.w(TAG, "MediaStore file query failed", t)
                storeError = t.javaClass.simpleName + (t.message?.let { ": $it" } ?: "")
                null
            }
            main.post {
                storeQueued = false
                if (fresh != null) store = fresh
                notifyListeners()
            }
        }
    }

    /** Files MediaStore listed on each volume ("external_primary", an SD card's id), last load. */
    @Volatile var storeVolumes: Map<String, Int> = emptyMap()
        private set

    /** Every file MediaStore shows us, on every external volume, as a [FileIndex]. */
    @Suppress("DEPRECATION") // DATA: the real path, for opening by path and merging with the other sources
    private fun queryStore(): FileIndex {
        val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val dirs = ArrayList<String>()
        val dirIndex = HashMap<String, Int>()
        val entries = ArrayList<FileEntry>()
        val excluded = IntArray(FileJunk.Rule.entries.size)
        val volumes = LinkedHashMap<String, Int>()
        val cols = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.RELATIVE_PATH, MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MIME_TYPE,
        )
        // Folders have no MIME type; files without an extension do (application/octet-stream).
        val where = "${MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL"
        val names = try { MediaStore.getExternalVolumeNames(context) } catch (e: Exception) { setOf(MediaStore.VOLUME_EXTERNAL) }
        for (volume in names) {
            var count = 0
            context.contentResolver.query(MediaStore.Files.getContentUri(volume), cols, where, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val relative = c.getString(2)?.trim('/') ?: ""
                    val junk = FileJunk.ofDir(relative) ?: FileJunk.ofName(name)
                    if (junk != null) {
                        excluded[junk.ordinal]++
                        continue
                    }
                    val data = c.getString(3)
                    val dir = when {
                        data != null && data.contains('/') -> data.substringBeforeLast('/')
                        relative.isNotEmpty() -> "$root/$relative"
                        else -> root
                    }
                    val d = dirIndex.getOrPut(dir) { dirs += dir; dirs.size - 1 }
                    val kind = when (c.getInt(6)) {
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> FileEntry.KIND_IMAGE
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> FileEntry.KIND_VIDEO
                        MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> FileEntry.KIND_AUDIO
                        else -> FileEntry.KIND_FILE
                    }
                    entries += FileEntry(d, name, c.getLong(4), c.getLong(5) * 1000, false, c.getLong(0), kind, c.getString(7))
                    count++
                }
            }
            volumes[volume] = count
        }
        storeVolumes = volumes
        return FileIndex(root, dirs, entries, System.currentTimeMillis(), excluded)
    }

    // ------------------------------------------------------------------ granted folders

    /** A folder you granted, and what's in it. */
    class Tree(val uri: Uri, val label: String, val index: FileIndex, val error: String?)

    @Volatile var trees: List<Tree> = emptyList()
        private set

    /** Non-null while granted folders are being read. */
    @Volatile var treesLoading = false
        private set
    private var treesFor: List<Uri>? = null

    /** Folders granted to us, for reading, that still are (Android keeps them across restarts). Cached: searched per keystroke. */
    fun grantedTrees(): List<Uri> = grantedCache ?: loadGranted()

    private var grantedCache: List<Uri>? = null

    private fun loadGranted(): List<Uri> = (try {
        context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
            .map { it.uri }
    } catch (e: Exception) {
        emptyList()
    }).also { grantedCache = it }

    /** The folder picker came back with [uri]: keep access to it and add it to search. */
    fun addTree(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w(TAG, "Couldn't keep folder access", e)
        }
        reloadTrees(force = true)
    }

    fun removeTree(uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w(TAG, "Couldn't release folder access", e)
        }
        reloadTrees(force = true)
    }

    private fun startTrees() {
        val granted = loadGranted()
        val stale = trees.any { System.currentTimeMillis() - it.index.builtAt > STALE_MS }
        if (granted != treesFor || stale) reloadTrees(force = false)
    }

    private fun reloadTrees(force: Boolean) {
        if (treesLoading && !force) return
        val granted = loadGranted()
        treesFor = granted
        treesLoading = true
        notifyListeners()
        indexer.execute {
            val fresh = granted.map { uri ->
                try {
                    val (label, index) = indexTree(uri)
                    Tree(uri, label, index, null)
                } catch (t: Throwable) {
                    Log.w(TAG, "Couldn't read granted folder $uri", t)
                    Tree(uri, uri.lastPathSegment?.substringAfter(':') ?: "?", FileIndex.EMPTY, t.javaClass.simpleName + (t.message?.let { ": $it" } ?: ""))
                }
            }
            main.post {
                trees = fresh
                treesLoading = false
                notifyListeners()
            }
        }
    }

    /**
     * Every document under a granted folder. Phone storage and SD card folders get their real
     * paths (so they merge with MediaStore's and open by folder); other providers' are shown as
     * "Folder/sub".
     */
    private fun indexTree(tree: Uri): Pair<String, FileIndex> {
        val r = context.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val local = tree.authority == EXTERNAL_STORAGE_AUTHORITY
        val volume = rootId.substringBefore(':')
        val volumeRoot = if (volume == "primary") Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') else "/storage/$volume"
        val rootRel = rootId.substringAfter(':', "").trim('/')
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        var label = rootRel.substringAfterLast('/').ifEmpty { volume }
        r.query(DocumentsContract.buildDocumentUriUsingTree(tree, rootId), cols, null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(1)?.let { label = it }
        }
        val root = if (local) volumeRoot else ""
        val dirs = ArrayList<String>()
        val entries = ArrayList<FileEntry>()
        val excluded = IntArray(FileJunk.Rule.entries.size)
        val stack = ArrayDeque<Pair<String, String>>() // document id, its folder's path
        stack.addLast(rootId to if (local) (if (rootRel.isEmpty()) volumeRoot else "$volumeRoot/$rootRel") else label)
        while (stack.isNotEmpty() && entries.size < MAX_TREE_ENTRIES) {
            val (docId, dirPath) = stack.removeLast()
            val dirIndex = dirs.size
            dirs += dirPath
            val rel = dirPath.removePrefix(root).trimStart('/')
            r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId), cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1)?.takeIf { it.isNotEmpty() } ?: continue
                    val mime = c.getString(2)
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val junk = if (isDir) FileJunk.ofDir(if (rel.isEmpty()) name else "$rel/$name") else FileJunk.ofName(name)
                    if (junk != null) {
                        excluded[junk.ordinal]++
                        continue
                    }
                    val size = if (c.isNull(3)) 0L else c.getLong(3)
                    val modified = if (c.isNull(4)) 0L else c.getLong(4)
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                    entries += FileEntry(dirIndex, name, if (isDir) 0 else size, modified, isDir, mime = if (isDir) null else mime, docUri = uri)
                    if (isDir) stack.addLast(id to "$dirPath/$name")
                }
            }
        }
        return label to FileIndex(root, dirs, entries, System.currentTimeMillis(), excluded)
    }

    /** Every source to search, in merge order (the walk first: it has folders). */
    fun sources(): List<FileIndex> = listOf(index, store) + trees.map { it.index }

    fun rescan() {
        reloadStore()
        reloadTrees(force = false)
        if (scanQueued || !hasPermission()) return
        scanQueued = true
        scanning = 0
        notifyListeners()
        indexer.execute {
            val root = Environment.getExternalStorageDirectory()
            val fresh = try {
                FileIndex.scan(root, System.currentTimeMillis(), progress = { n ->
                    scanning = n
                    main.post(::notifyListeners)
                })
            } catch (e: Throwable) { // out of memory too: never leave the scan stuck "queued"
                Log.w(TAG, "File scan failed", e)
                null
            }
            if (fresh != null) {
                try {
                    fresh.write(cacheFile)
                } catch (e: Throwable) {
                    Log.w(TAG, "Couldn't save file index", e)
                }
            }
            main.post {
                scanQueued = false
                scanning = null
                if (fresh != null) index = fresh
                notifyListeners()
            }
        }
    }

    private companion object {
        const val TAG = "FileSearch"
        const val STALE_MS = 15 * 60 * 1000L
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        const val MAX_TREE_ENTRIES = 200_000
    }
}
