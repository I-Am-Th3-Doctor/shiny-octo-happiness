package io.github.iamth3doctor.searchlight.files

import android.Manifest
import android.content.Context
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
 * File search's two sources:
 *
 * - [index]: a walk of every file and folder in shared storage. Needs All Files Access.
 * - [store]: MediaStore's list of files (Downloads, Documents, DCIM, Pictures, Music, Movies...),
 *   queried by display name. It works with whatever access Android gives: with All Files Access,
 *   every file (PDFs, docs, zips, APKs too), so results come straight away even before the walk
 *   finishes, or if it fails; with only Photos & videos and Music access, those (Android 11 and later
 *   show apps no one else's documents without All Files Access).
 *
 * Search merges the two (BackgroundSearch), so a file is listed once.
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

    /** Some file search: full, or just the photos, videos and music Android lets us see. */
    fun hasSomeAccess(): Boolean = hasPermission() || if (Build.VERSION.SDK_INT >= 33) {
        granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) ||
            granted(Manifest.permission.READ_MEDIA_AUDIO) ||
            (Build.VERSION.SDK_INT >= 34 && granted("android.permission.READ_MEDIA_VISUAL_USER_SELECTED"))
    } else {
        granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** What the store and walk can see now, so a change of access reloads the store. */
    private fun accessKey() = "${hasPermission()}|${hasSomeAccess()}|" + if (Build.VERSION.SDK_INT >= 33)
        listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO).joinToString { granted(it).toString() }
    else ""
    private var storeFor: String? = null

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun notifyListeners() = listeners.toList().forEach { it() }

    /** Call on app start and on every resume; cheap when nothing needs doing. */
    fun start() {
        startStore()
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
        if (!hasSomeAccess()) {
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
        if (storeQueued || !hasSomeAccess()) return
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

    /** Every file MediaStore shows us, on the external volumes, as a [FileIndex]. */
    @Suppress("DEPRECATION") // DATA: the real path, for opening by path and merging with the walk
    private fun queryStore(): FileIndex {
        val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val dirs = ArrayList<String>()
        val dirIndex = HashMap<String, Int>()
        val entries = ArrayList<FileEntry>()
        val cols = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.RELATIVE_PATH, MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MIME_TYPE,
        )
        // Folders aren't rows worth listing (the walk has them); pending and trashed files aren't real yet.
        val where = "${MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL"
        val uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        context.contentResolver.query(uri, cols, where, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)?.takeIf { it.isNotBlank() && !it.startsWith('.') } ?: continue
                val data = c.getString(3)
                val dir = when {
                    data != null && data.contains('/') -> data.substringBeforeLast('/')
                    else -> c.getString(2)?.trimEnd('/')?.let { "$root/$it" } ?: root
                }
                if (dir.contains("/.")) continue // hidden folders, as the walk skips them
                val d = dirIndex.getOrPut(dir) { dirs += dir; dirs.size - 1 }
                val kind = when (c.getInt(6)) {
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> FileEntry.KIND_IMAGE
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> FileEntry.KIND_VIDEO
                    MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> FileEntry.KIND_AUDIO
                    else -> FileEntry.KIND_FILE
                }
                entries += FileEntry(d, name, c.getLong(4), c.getLong(5) * 1000, false, c.getLong(0), kind, c.getString(7))
            }
        }
        return FileIndex(root, dirs, entries, System.currentTimeMillis())
    }

    fun rescan() {
        reloadStore()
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
    }
}
