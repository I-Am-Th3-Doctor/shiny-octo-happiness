package io.github.iamth3doctor.searchlight.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import java.io.File
import java.util.concurrent.Executors

/**
 * Sets wallpapers through WallpaperManager (home, lock or both), remembers what Searchlight set so
 * the picker can mark the current one without reading the wallpaper back (that would take photo
 * access), and keeps the optional day and night pair, switching between them when the theme turns
 * from day to night and back. Everything slow runs on one background thread, in order.
 */
class WallpaperStore(private val context: Context) {

    private val sp = context.getSharedPreferences("wallpapers", Context.MODE_PRIVATE)
    private val wm: WallpaperManager get() = WallpaperManager.getInstance(context)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()

    /** Where picked photos are kept, once cropped. */
    val photoDir: File get() = File(context.filesDir, "wallpapers").apply { mkdirs() }

    var day: String?
        get() = sp.getString(KEY_DAY, null)?.takeIf(WallpaperKeys::isKnown)
        private set(v) = sp.edit().putString(KEY_DAY, v).apply()
    var night: String?
        get() = sp.getString(KEY_NIGHT, null)?.takeIf(WallpaperKeys::isKnown)
        private set(v) = sp.edit().putString(KEY_NIGHT, v).apply()

    private var homeKey: String?
        get() = sp.getString(KEY_HOME, null)
        set(v) = sp.edit().putString(KEY_HOME, v).apply()
    private var homeId: Int
        get() = sp.getInt(KEY_HOME_ID, NO_ID)
        set(v) = sp.edit().putInt(KEY_HOME_ID, v).apply()
    private var lockKey: String?
        get() = sp.getString(KEY_LOCK, null)
        set(v) = sp.edit().putString(KEY_LOCK, v).apply()
    private var lockId: Int
        get() = sp.getInt(KEY_LOCK_ID, NO_ID)
        set(v) = sp.edit().putInt(KEY_LOCK_ID, v).apply()

    /** The theme the day/night pair was last applied for ("day"/"night"), and which wallpaper. */
    private var appliedTheme: String?
        get() = sp.getString(KEY_APPLIED_THEME, null)
        set(v) = sp.edit().putString(KEY_APPLIED_THEME, v).apply()
    private var appliedKey: String?
        get() = sp.getString(KEY_APPLIED, null)
        set(v) = sp.edit().putString(KEY_APPLIED, v).apply()

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = main.post { listeners.toList().forEach { it() } }

    // ------------------------------------------------------------------ what's on now

    private fun id(which: Int): Int = try { wm.getWallpaperId(which) } catch (e: Exception) { NO_ID }

    /** A live wallpaper on the home screen, if one is. */
    fun live(): android.app.WallpaperInfo? = try { wm.wallpaperInfo } catch (e: Exception) { null }

    /**
     * The key of the wallpaper on the home (or lock) screen, when it's one Searchlight set and
     * nothing has replaced it since; null otherwise (set elsewhere, live, or the phone's default).
     */
    fun currentKey(home: Boolean): String? {
        if (home) {
            if (live() != null) return null
            val now = id(WallpaperManager.FLAG_SYSTEM)
            return homeKey.takeIf { now != NO_ID && now == homeId }
        }
        val now = id(WallpaperManager.FLAG_LOCK)
        if (now == NO_ID) return currentKey(home = true) // the lock screen shows the home wallpaper
        return lockKey.takeIf { now == lockId }
    }

    /** Whether the lock screen has a wallpaper of its own (else it shows the home screen's). */
    fun lockSeparate(): Boolean = id(WallpaperManager.FLAG_LOCK) != NO_ID

    // ------------------------------------------------------------------ images

    /**
     * The screens' sizes, each as w x h: this window's now and every other one seen before (a
     * foldable's folded and unfolded screens), remembered as the launcher sees them.
     */
    fun screens(): List<Pair<Int, Int>> {
        noteScreen()
        val seen = sp.getStringSet(KEY_SCREENS, emptySet()).orEmpty().mapNotNull { s ->
            s.split('x').takeIf { it.size == 2 }?.let { (w, h) -> w.toIntOrNull()?.let { a -> h.toIntOrNull()?.let { b -> a to b } } }
        }
        return seen.ifEmpty { context.resources.displayMetrics.let { listOf(it.widthPixels to it.heightPixels) } }
    }

    /** Remembers this window's full size (portrait), so a later crop covers this screen too. */
    fun noteScreen() {
        val (w, h) = try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.let { it.width() to it.height() }
            } else {
                @Suppress("DEPRECATION")
                android.util.DisplayMetrics().also { context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(it) }
                    .let { it.widthPixels to it.heightPixels }
            }
        } catch (e: Exception) { return }
        if (w <= 0 || h <= 0) return
        val entry = "${minOf(w, h)}x${maxOf(w, h)}"
        val set = sp.getStringSet(KEY_SCREENS, emptySet()).orEmpty()
        if (entry !in set) sp.edit().putStringSet(KEY_SCREENS, (set + entry).toList().takeLast(4).toSet()).apply()
    }

    /** The tallest screen's long side and the widest screen's short side: an image this size fills any of them. */
    fun fullSize(): Pair<Int, Int> {
        val s = screens()
        val tall = s.maxOf { maxOf(it.first, it.second) }
        val wide = s.maxOf { minOf(it.first, it.second) }
        return wide to tall
    }

    /** Decodes [key]'s image at about [needW] x [needH] (never smaller, unless the image is). */
    fun decode(key: String, needW: Int, needH: Int): Bitmap? = try {
        val open: () -> java.io.InputStream = Bundled.of(key)?.let { b -> { context.assets.open(b.asset) } }
            ?: WallpaperKeys.photoFile(key)?.let { name -> { File(photoDir, name).inputStream() } }
            ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = CropMath.sampleSize(bounds.outWidth, bounds.outHeight, needW.coerceAtLeast(1), needH.coerceAtLeast(1))
        }
        open().use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (e: Exception) {
        Log.w(TAG, "can't read $key", e)
        null
    }

    /** Saves a cropped photo; returns its key. */
    fun savePhoto(bitmap: Bitmap): String? = try {
        val name = "photo_${System.currentTimeMillis()}.jpg"
        File(photoDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        WallpaperKeys.photo(name).also { dropUnusedPhotos(keep = it) }
    } catch (e: Exception) {
        Log.w(TAG, "can't save the photo", e)
        null
    }

    /** Deletes saved photos no screen, day or night choice uses any more (keeping [keep]). */
    private fun dropUnusedPhotos(keep: String?) {
        val used = setOf(homeKey, lockKey, day, night, keep).mapNotNull(WallpaperKeys::photoFile).toSet()
        photoDir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------ setting

    /** Sets [key] on [screens] in the background; [done] gets whether it worked, on the main thread. */
    fun set(key: String, screens: Screens, done: (Boolean) -> Unit = {}) {
        worker.execute {
            val ok = setNow(key, screens)
            if (ok) {
                // Chosen by hand: the day/night pair would only undo it at the next sunset, so it ends.
                day = null
                night = null
                appliedKey = null
                appliedTheme = null
            }
            main.post { done(ok) }
            changed()
        }
    }

    private fun setNow(key: String, screens: Screens): Boolean {
        val (w, h) = fullSize()
        val bmp = decode(key, w, h) ?: return false
        return try {
            val before = if (screens == Screens.HOME) currentKey(home = false) else null
            var flags = 0
            if (screens.home) flags = flags or WallpaperManager.FLAG_SYSTEM
            if (screens.lock) flags = flags or WallpaperManager.FLAG_LOCK
            wm.setBitmap(bmp, null, true, flags)
            // Read the ids back: setting only the home screen gives the lock screen its own copy of
            // what it showed, and setting both leaves it following the home screen.
            if (screens.home) {
                homeKey = key
                homeId = id(WallpaperManager.FLAG_SYSTEM)
            }
            val lid = id(WallpaperManager.FLAG_LOCK)
            lockId = lid
            lockKey = when {
                screens.lock -> key
                lid == NO_ID -> null
                else -> before
            }
            dropUnusedPhotos(keep = key)
            true
        } catch (e: Exception) {
            Log.w(TAG, "can't set $key", e)
            false
        } finally {
            bmp.recycle()
        }
    }

    /** The phone's own default wallpaper back on both screens; the day/night pair ends. */
    fun restoreDefault(done: (Boolean) -> Unit = {}) {
        worker.execute {
            val ok = try {
                wm.clear(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
                true
            } catch (e: Exception) {
                Log.w(TAG, "can't restore the default", e)
                false
            }
            if (ok) {
                val screens = sp.getStringSet(KEY_SCREENS, emptySet()).orEmpty()
                sp.edit().clear().putStringSet(KEY_SCREENS, screens).apply()
                dropUnusedPhotos(keep = null)
            }
            main.post { done(ok) }
            changed()
        }
    }

    // ------------------------------------------------------------------ day and night

    /** Chooses [key] for the day (or night); it goes on both screens when the theme calls for it. */
    fun choose(key: String?, forNight: Boolean) {
        if (forNight) night = key else day = key
        appliedKey = null
        appliedTheme = null
        changed()
        syncTheme(isNight(context.resources.configuration))
    }

    /** Ends the day/night pair (the wallpaper on now stays). */
    fun clearDayNight() {
        day = null
        night = null
        appliedKey = null
        appliedTheme = null
        changed()
    }

    /** Whether the pair is in use. */
    val dayNightOn: Boolean get() = day != null || night != null

    /**
     * The theme is [night] (or day): puts the pair's wallpaper for it on both screens, once per
     * change of theme (or of the pair), so a wallpaper set elsewhere in the meantime stays until then.
     */
    fun syncTheme(night: Boolean) {
        val want = DayNight.pick(day, this.night, night) ?: return
        val theme = if (night) "night" else "day"
        if (appliedTheme == theme && appliedKey == want) return
        appliedTheme = theme
        appliedKey = want
        worker.execute {
            if (!setNow(want, Screens.BOTH)) {
                appliedTheme = null
                appliedKey = null
            }
            changed()
        }
    }

    /** Runs [block] on the wallpaper thread, after anything already queued there (for tests). */
    fun afterQueued(block: () -> Unit) = worker.execute(block)

    companion object {
        private const val TAG = "Wallpapers"
        const val NO_ID = -1
        private const val KEY_DAY = "day"
        private const val KEY_NIGHT = "night"
        private const val KEY_HOME = "home"
        private const val KEY_HOME_ID = "home_id"
        private const val KEY_LOCK = "lock"
        private const val KEY_LOCK_ID = "lock_id"
        private const val KEY_APPLIED_THEME = "applied_theme"
        private const val KEY_APPLIED = "applied"
        private const val KEY_SCREENS = "screens"

        fun isNight(config: Configuration): Boolean =
            (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}

/** A wallpaper's name: one of Searchlight's own by its name, else "Your photo". */
fun Context.wallpaperName(key: String): String = getString(
    when (Bundled.of(key)) {
        Bundled.CUMULUS -> io.github.iamth3doctor.searchlight.R.string.wallpaper_cumulus
        Bundled.CIRRUS -> io.github.iamth3doctor.searchlight.R.string.wallpaper_cirrus
        Bundled.RIDGELINE -> io.github.iamth3doctor.searchlight.R.string.wallpaper_ridgeline
        Bundled.STILL_LAKE -> io.github.iamth3doctor.searchlight.R.string.wallpaper_still_lake
        Bundled.DAWN_HAZE -> io.github.iamth3doctor.searchlight.R.string.wallpaper_dawn_haze
        Bundled.NIGHT_RIDGE -> io.github.iamth3doctor.searchlight.R.string.wallpaper_night_ridge
        null -> io.github.iamth3doctor.searchlight.R.string.wallpapers_your_photo
    },
)
