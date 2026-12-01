package com.broadsheet.launcher.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Environment
import android.os.SystemClock
import com.broadsheet.launcher.R
import com.broadsheet.launcher.service.WallpaperNightReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Settings › Wallpaper: renders Broadsheet's paper, engraving or newsprint photo (day print or
 * night print) and sets it as Android's home and lock screen wallpaper; switches print at
 * sunset/sunrise; keeps the previous wallpaper so it can be put back.
 */
object Wallpapers {
    const val PAPER = 0xFFF6F1E6.toInt()
    const val INK = 0xFF191919.toInt()
    const val NIGHT = 0xFF000000.toInt()
    private const val MAX_SIDE = 3200
    /** The engraving has a printed frame round its edge; crop inside it. */
    private const val FRAME_INSET = 60

    private val lock = Mutex()
    @Volatile private var selfSetUntil = 0L

    /** Tests can stand in for "may this app read the current wallpaper image" (All files access). */
    @Volatile var canReadWallpaper: (Context) -> Boolean = {
        android.os.Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()
    }

    /** All files access only exists from Android 11. */
    val canAskForWallpaperAccess get() = android.os.Build.VERSION.SDK_INT >= 30

    fun photoFile(ctx: Context) = File(ctx.filesDir, "wallpaper_photo.png")
    private fun backupFile(ctx: Context, lockScreen: Boolean) = File(ctx.filesDir, if (lockScreen) "prev_wallpaper_lock.img" else "prev_wallpaper_home.img")

    /** Night from the same rule as the page: Settings › Night page, and the weather location's sun times. */
    fun isNight(s: LauncherState, now: Long = System.currentTimeMillis()): Boolean = when (s.settings.nightMode) {
        NightMode.OFF -> false
        NightMode.ALWAYS -> true
        NightMode.AUTO -> WeatherRepository.isNight(s.weather, now) ?: false
    }

    /**
     * Size of the wallpaper bitmap: large enough for every screen this phone has. On a
     * foldable it's a square as big as the largest side, so Android's own centre-crop fits
     * both the tall outer screen and the near-square inner one.
     */
    fun targetSize(ctx: Context): Pair<Int, Int> {
        var w = 0; var h = 0
        val dm = ctx.getSystemService(DisplayManager::class.java)
        for (d in dm?.displays.orEmpty()) for (m in d.supportedModes) {
            w = max(w, m.physicalWidth); h = max(h, m.physicalHeight)
        }
        val wm = WallpaperManager.getInstance(ctx)
        w = max(w, wm.desiredMinimumWidth); h = max(h, wm.desiredMinimumHeight)
        if (w <= 0 || h <= 0) { val r = ctx.resources.displayMetrics; w = r.widthPixels; h = r.heightPixels }
        if (isFoldable(ctx)) { val side = max(w, h); w = side; h = side }
        val scale = min(1f, MAX_SIDE.toFloat() / max(w, h))
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    private fun isFoldable(ctx: Context) =
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)

    /** The grey (0 = ink, 255 = paper) artwork for a choice, or null for plain paper / no photo yet. */
    fun loadGray(ctx: Context, choice: WallpaperChoice, sampleTo: Int = Int.MAX_VALUE): Bitmap? {
        val opts = BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.RGB_565 }
        fun sample(w: Int, h: Int) = generateSequence(1) { it * 2 }.takeWhile { max(w, h) / (it * 2) >= sampleTo }.lastOrNull() ?: 1
        return when (choice) {
            WallpaperChoice.PAPER -> null
            WallpaperChoice.ENGRAVING -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
                BitmapFactory.decodeResource(ctx.resources, R.drawable.engraving_wallpaper, bounds)
                opts.inSampleSize = sample(bounds.outWidth, bounds.outHeight)
                BitmapFactory.decodeResource(ctx.resources, R.drawable.engraving_wallpaper, opts)?.let { cropFrame(it, FRAME_INSET / opts.inSampleSize) }
            }
            WallpaperChoice.PHOTO -> {
                val f = photoFile(ctx).takeIf { it.exists() } ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, bounds)
                opts.inSampleSize = sample(bounds.outWidth, bounds.outHeight)
                BitmapFactory.decodeFile(f.path, opts)
            }
        }
    }

    private fun cropFrame(b: Bitmap, inset: Int): Bitmap =
        if (inset <= 0 || b.width <= inset * 4 || b.height <= inset * 4) b
        else Bitmap.createBitmap(b, inset, inset, b.width - 2 * inset, b.height - 2 * inset)

    /** Centre-crop [src] to fill w × h. */
    fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scale = max(w.toFloat() / src.width, h.toFloat() / src.height)
        val cw = (w / scale).roundToInt().coerceAtMost(src.width)
        val ch = (h / scale).roundToInt().coerceAtMost(src.height)
        val l = (src.width - cw) / 2; val t = (src.height - ch) / 2
        Canvas(out).drawBitmap(src, Rect(l, t, l + cw, t + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Grey -> mix(dark, light), as the page prints it. */
    fun twoTone(dark: Int, light: Int): ColorMatrixColorFilter {
        fun ch(c: Int, shift: Int) = (c shr shift and 0xFF).toFloat()
        val l = floatArrayOf(0.299f, 0.587f, 0.114f)
        val rows = listOf(16, 8, 0).map { sh ->
            val d = ch(dark, sh); val span = (ch(light, sh) - d) / 255f
            floatArrayOf(span * l[0], span * l[1], span * l[2], 0f, d)
        }
        return ColorMatrixColorFilter(ColorMatrix(rows[0] + rows[1] + rows[2] + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
    }

    /**
     * The finished wallpaper: day = ink on paper; night = the e-reader print (inverted and
     * dithered, paper-white on black). Plain paper is a solid sheet in either.
     */
    fun render(ctx: Context, choice: WallpaperChoice, night: Boolean, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(if (night) NIGHT else PAPER)
        val gray = loadGray(ctx, choice) ?: return out
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (night) {
            // Dither at half size (dots a touch larger, like newsprint) to keep memory modest.
            val half = centerCrop(gray, (w / 2).coerceAtLeast(1), (h / 2).coerceAtLeast(1))
            val dithered = Engrave.nightDither(half)
            paint.colorFilter = twoTone(NIGHT, PAPER)
            paint.isFilterBitmap = false
            c.drawBitmap(dithered, null, Rect(0, 0, w, h), paint)
        } else {
            paint.colorFilter = twoTone(INK, PAPER)
            c.drawBitmap(centerCrop(gray, w, h), 0f, 0f, paint)
        }
        return out
    }

    // ---------------------------------------------------------------- set / switch

    /** Sets home and lock screen to [choice] in the day or night print. */
    suspend fun apply(ctx: Context, store: Store, choice: WallpaperChoice, night: Boolean): Boolean = lock.withLock {
        withContext(Dispatchers.Default) {
            try {
                val (w, h) = targetSize(ctx)
                val bmp = render(ctx, choice, night, w, h)
                val wm = WallpaperManager.getInstance(ctx)
                selfSetUntil = SystemClock.elapsedRealtime() + 10_000
                val id = wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
                store.update { s -> s.copy(wallpaper = s.wallpaper.copy(applied = choice, appliedNight = night, systemId = id)) }
                scheduleNextSwitch(ctx, store.state.value)
                true
            } catch (_: Exception) { false }
        }
    }

    /**
     * Keeps the system wallpaper on the right print: called when the page turns to night or day,
     * when home is shown, and by the sunset/sunrise alarm. Stops if the wallpaper was changed
     * outside Broadsheet.
     */
    suspend fun syncNight(ctx: Context, store: Store, night: Boolean = isNight(store.state.value)) {
        val w = store.state.value.wallpaper
        val choice = w.applied ?: return
        if (!stillOurs(ctx, w)) { forget(ctx, store); return }
        if (w.appliedNight != night) apply(ctx, store, choice, night) else scheduleNextSwitch(ctx, store.state.value)
    }

    /** Is the system wallpaper still the one Broadsheet set? */
    fun stillOurs(ctx: Context, w: WallpaperState): Boolean {
        val wm = WallpaperManager.getInstance(ctx)
        if (try { wm.wallpaperInfo != null } catch (_: Exception) { false }) return false   // someone chose a live wallpaper
        val id = try { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) } catch (_: Exception) { -1 }
        return id <= 0 || w.systemId <= 0 || id == w.systemId
    }

    /** Android said the wallpaper changed: if it wasn't us, stop managing it. */
    fun onSystemWallpaperChanged(ctx: Context, store: Store) {
        if (SystemClock.elapsedRealtime() < selfSetUntil) return
        if (store.state.value.wallpaper.applied != null) forget(ctx, store)
    }

    private fun forget(ctx: Context, store: Store) {
        store.update { s -> s.copy(wallpaper = s.wallpaper.copy(applied = null)) }
        cancelSwitch(ctx)
    }

    // ---------------------------------------------------------------- sunset / sunrise alarm

    private fun switchIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, WallpaperNightReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Next sunset or sunrise at the weather location (null if unknown or night mode isn't automatic). */
    fun nextSwitchAt(s: LauncherState, now: Long = System.currentTimeMillis()): Long? {
        if (s.settings.nightMode != NightMode.AUTO) return null
        val w = s.weather ?: return null
        return (w.sunrises + w.sunsets).filter { it > now }.minOrNull()
    }

    fun scheduleNextSwitch(ctx: Context, s: LauncherState) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val at = if (s.wallpaper.applied != null) nextSwitchAt(s) else null
        if (at == null) { am.cancel(switchIntent(ctx)); return }
        // A 10-minute window needs no exact-alarm permission and is plenty for a sunset.
        am.setWindow(AlarmManager.RTC_WAKEUP, at + 30_000, 10 * 60_000L, switchIntent(ctx))
    }

    private fun cancelSwitch(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java)?.cancel(switchIntent(ctx))
    }

    // ---------------------------------------------------------------- previous wallpaper

    enum class BackupResult { ALREADY_SAVED, SAVED, LIVE_SAVED, DEFAULT_SAVED, NEEDS_PERMISSION, FAILED }

    /**
     * Saves the wallpaper that's there now, before Broadsheet replaces it. Never overwrites a
     * saved one with Broadsheet's own. Android 14+ only lets apps read the current image with
     * All files access; a live wallpaper is saved by name.
     */
    suspend fun saveCurrent(ctx: Context, store: Store): BackupResult = withContext(Dispatchers.IO) {
        val st = store.state.value.wallpaper
        if (st.backup != null && st.applied != null && stillOurs(ctx, st)) return@withContext BackupResult.ALREADY_SAVED
        val wm = WallpaperManager.getInstance(ctx)
        val live = try { wm.wallpaperInfo?.component } catch (_: Exception) { null }
        if (live != null) {
            store.update { it.copy(wallpaper = it.wallpaper.copy(backup = WallpaperBackup(liveComponent = live.flattenToString(), savedAt = System.currentTimeMillis()))) }
            return@withContext BackupResult.LIVE_SAVED
        }
        if (!canReadWallpaper(ctx)) return@withContext BackupResult.NEEDS_PERMISSION
        try {
            val home = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)
            if (home == null) {
                store.update { it.copy(wallpaper = it.wallpaper.copy(backup = WallpaperBackup(wasDefault = true, savedAt = System.currentTimeMillis()))) }
                return@withContext BackupResult.DEFAULT_SAVED
            }
            home.use { pfd -> java.io.FileInputStream(pfd.fileDescriptor).use { it.copyTo(backupFile(ctx, false).outputStream()) } }
            val lockPfd = try { wm.getWallpaperFile(WallpaperManager.FLAG_LOCK) } catch (_: Exception) { null }
            val hasLock = lockPfd != null
            lockPfd?.use { pfd -> java.io.FileInputStream(pfd.fileDescriptor).use { it.copyTo(backupFile(ctx, true).outputStream()) } }
            store.update { it.copy(wallpaper = it.wallpaper.copy(backup = WallpaperBackup(hasSystemImage = true, hasLockImage = hasLock, savedAt = System.currentTimeMillis()))) }
            BackupResult.SAVED
        } catch (_: SecurityException) {
            BackupResult.NEEDS_PERMISSION
        } catch (_: Exception) {
            BackupResult.FAILED
        }
    }

    enum class RestoreResult { RESTORED, OPENED_LIVE_PICKER, OPENED_PICKER, FAILED }

    /** Puts the saved wallpaper back on home and lock screen, and stops Broadsheet managing it. */
    suspend fun restore(ctx: Context, store: Store): RestoreResult = lock.withLock {
        withContext(Dispatchers.IO) {
            val b = store.state.value.wallpaper.backup
            val wm = WallpaperManager.getInstance(ctx)
            fun done(r: RestoreResult): RestoreResult {
                store.update { s -> s.copy(wallpaper = s.wallpaper.copy(applied = null)) }
                cancelSwitch(ctx)
                return r
            }
            try {
                selfSetUntil = SystemClock.elapsedRealtime() + 10_000
                when {
                    b?.liveComponent != null -> {
                        // Android only lets the user re-apply a live wallpaper, from its own screen.
                        val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName.unflattenFromString(b.liveComponent))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        withContext(Dispatchers.Main) { ctx.startActivity(i) }
                        done(RestoreResult.OPENED_LIVE_PICKER)
                    }
                    b?.hasSystemImage == true -> {
                        val home = backupFile(ctx, false)
                        val lockF = backupFile(ctx, true).takeIf { b.hasLockImage && it.exists() }
                        if (lockF == null) {
                            home.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK) }
                        } else {
                            home.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_SYSTEM) }
                            lockF.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_LOCK) }
                        }
                        done(RestoreResult.RESTORED)
                    }
                    b?.wasDefault == true -> {
                        wm.clear(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
                        done(RestoreResult.RESTORED)
                    }
                    else -> {
                        val i = Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Choose a wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        withContext(Dispatchers.Main) { ctx.startActivity(i) }
                        done(RestoreResult.OPENED_PICKER)
                    }
                }
            } catch (_: Exception) { RestoreResult.FAILED }
        }
    }
}
