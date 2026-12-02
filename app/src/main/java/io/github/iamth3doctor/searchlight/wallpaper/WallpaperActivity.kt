package io.github.iamth3doctor.searchlight.wallpaper

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.Posture
import io.github.iamth3doctor.searchlight.ui.Type
import io.github.iamth3doctor.searchlight.ui.edgeToEdge
import io.github.iamth3doctor.searchlight.ui.isLightTheme
import io.github.iamth3doctor.searchlight.ui.padForSystemBars
import io.github.iamth3doctor.searchlight.ui.primaryText
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.secondaryText
import io.github.iamth3doctor.searchlight.ui.type
import java.util.concurrent.Executors

/**
 * Wallpapers (from a long-press on empty home space, or Settings): the wallpaper on now, marked
 * current, then Searchlight's own, "My photos" (the system photo picker, then a crop), the system's
 * live wallpapers, the optional day and night pair, and the phone's default back. Any wallpaper
 * opens full screen first ([WallpaperPreviewActivity]), where it's set.
 */
class WallpaperActivity : Activity() {

    private val store get() = searchlight.wallpapers
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    private lateinit var column: LinearLayout
    private val storeChanged: () -> Unit = { render() }
    private val colorsChanged = WallpaperManager.OnColorsChangedListener { _, _ -> render() }

    /** The last dialog shown (tests). */
    internal var lastDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        val pad = px(R.dimen.space_m)
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, 0, pad, pad) }
        val scroll = ScrollView(this).apply { addView(column); tag = "wallpaper_scroll" }
        setContentView(scroll)
        edgeToEdge(lightBackground = isLightTheme())
        scroll.padForSystemBars()
        store.addListener(storeChanged)
        WallpaperManager.getInstance(this).addOnColorsChangedListener(colorsChanged, main)
    }

    override fun onResume() {
        super.onResume()
        render() // the wallpaper may have changed elsewhere (a live one, the system's own screen)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        store.noteScreen()
        render() // folded or unfolded: tiles reshape to the screen, more of them a row unfolded
    }

    override fun onDestroy() {
        store.removeListener(storeChanged)
        WallpaperManager.getInstance(this).removeOnColorsChangedListener(colorsChanged)
        loader.shutdownNow()
        if (current === this) current = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ the page

    private val unfolded get() = Posture.of(resources.configuration) == Posture.UNFOLDED

    /** Rebuilds the page from what's on now. */
    fun render() {
        if (isFinishing) return
        column.removeAllViews()
        column.addView(TextView(this, null, 0, R.style.PageTitle).apply { setText(R.string.wallpapers_title) })

        // On now, marked current: home, and lock if it has its own.
        column.addView(header(R.string.wallpapers_current))
        val homeKey = store.currentKey(home = true)
        val lockKey = store.currentKey(home = false)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; tag = "wallpaper_current" }
        val cols = if (unfolded) 6 else 3
        row.addView(currentTile(home = true, homeKey), cell(first = true))
        if (store.lockSeparate()) row.addView(currentTile(home = false, lockKey), cell(first = false))
        fill(row, cols)
        column.addView(row)

        // Searchlight's own.
        column.addView(header(R.string.wallpapers_section_searchlight))
        var line: LinearLayout? = null
        Bundled.entries.forEachIndexed { i, b ->
            if (i % cols == 0) line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also {
                column.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(R.dimen.space_s) })
            }
            val isCurrent = b.key == homeKey || b.key == lockKey
            line!!.addView(tile(nameOf(b.key), isCurrent, "wallpaper_bundled_${b.id}") { img -> loadThumb(img, b.key) { store.decode(b.key, THUMB_W, THUMB_H) } }
                .apply { setOnClickListener { WallpaperPreviewActivity.open(this@WallpaperActivity, b.key) } }, cell(first = i % cols == 0))
        }
        line?.let { fill(it, cols) }

        // The phone's own photos, and its live wallpapers.
        column.addView(header(R.string.wallpapers_section_photos))
        column.addView(actionRow(R.string.wallpapers_photos_action, R.string.wallpapers_photos_help, "wallpaper_photos") { pickPhoto() })
        column.addView(header(R.string.wallpapers_section_live))
        column.addView(actionRow(R.string.wallpapers_live_action, R.string.wallpapers_live_help, "wallpaper_live") { openLiveWallpapers() })

        // Day and night.
        column.addView(header(R.string.wallpapers_section_daynight))
        column.addView(caption(R.string.wallpapers_daynight_help))
        column.addView(pairRow(forNight = false))
        column.addView(pairRow(forNight = true))
        if (store.dayNightOn) column.addView(actionRow(R.string.wallpapers_daynight_off, 0, "wallpaper_daynight_off") { store.clearDayNight() })

        // The phone's default.
        column.addView(header(R.string.wallpapers_section_default))
        column.addView(actionRow(R.string.wallpapers_restore, R.string.wallpapers_restore_help, "wallpaper_restore") { confirmRestore() })
    }

    private fun header(text: Int) = TextView(this, null, 0, R.style.SettingsSection).apply { setText(text) }

    private fun caption(text: Int) = TextView(this).apply {
        setText(text)
        type(Type.CAPTION)
        setTextColor(secondaryText())
        setPadding(0, 0, 0, px(R.dimen.space_s))
    }

    private fun cell(first: Boolean) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        if (!first) marginStart = px(R.dimen.space_s)
    }

    /** Fills a short row with empty places, so its tiles stay the size of a full row's. */
    private fun fill(row: LinearLayout, cols: Int) {
        while (row.childCount < cols) row.addView(View(this), cell(first = row.childCount == 0))
    }

    /** A screen-shaped picture with a name under it, and a "Current" chip when it's on now. */
    private fun tile(name: CharSequence, isCurrent: Boolean, tag: String, fill: (ImageView) -> Unit): LinearLayout {
        val radius = pxF(R.dimen.radius_tile)
        val box = FrameLayout(this)
        val img = AspectImageView(this, screenRatio()).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
            }
            clipToOutline = true
            setBackgroundColor(0x33888888)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        fill(img)
        box.addView(img)
        if (isCurrent) box.addView(TextView(this).apply {
            setText(R.string.wallpapers_current_chip)
            this.tag = "wallpaper_current_chip"
            type(Type.CAPTION)
            setTextColor(getColor(R.color.on_accent))
            background = GradientDrawable().apply { setColor(getColor(R.color.accent)); cornerRadius = pxF(R.dimen.radius_pill) }
            val p = px(R.dimen.space_xs)
            setPadding(2 * p, p / 2, 2 * p, p / 2)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            setMargins(px(R.dimen.space_s), px(R.dimen.space_s), 0, 0)
        })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.tag = tag
            isClickable = true
            setBackgroundResource(selectable())
            contentDescription = if (isCurrent) "$name, ${getString(R.string.wallpapers_current_chip)}" else name
            addView(box)
            addView(TextView(context).apply {
                text = name
                type(Type.CAPTION)
                setTextColor(primaryText())
                maxLines = 2
                setPadding(0, px(R.dimen.space_xs), 0, 0)
            })
        }
    }

    /** What's on the home (or lock) screen now, always marked current. */
    private fun currentTile(home: Boolean, key: String?): View {
        val where = getString(if (home) R.string.wallpapers_home else R.string.wallpapers_lock)
        val live = if (home) store.live() else null
        val name = when {
            key != null -> nameOf(key)
            live != null -> getString(R.string.wallpapers_live_named, live.loadLabel(packageManager))
            else -> getString(R.string.wallpapers_elsewhere)
        }
        return tile("$where\n$name", isCurrent = true, tag = if (home) "wallpaper_current_home" else "wallpaper_current_lock") { img ->
            when {
                key != null -> loadThumb(img, key) { store.decode(key, THUMB_W, THUMB_H) }
                live != null -> loadThumb(img, "live:" + live.component.flattenToString()) {
                    (live.loadThumbnail(packageManager) as? BitmapDrawable)?.bitmap
                }
                else -> loadThumb(img, "system:" + (if (home) "home" else "lock") + ":" + wallpaperId(home)) { systemThumb(home) }
            }
        }.apply {
            // The current one opens the same preview where Searchlight's own is; set elsewhere, nothing to preview.
            if (key != null) setOnClickListener { WallpaperPreviewActivity.open(this@WallpaperActivity, key) }
        }
    }

    private fun wallpaperId(home: Boolean): Int = try {
        WallpaperManager.getInstance(this).getWallpaperId(if (home) WallpaperManager.FLAG_SYSTEM else WallpaperManager.FLAG_LOCK)
    } catch (e: Exception) { -1 }

    /**
     * A wallpaper set outside Searchlight: its picture where the phone lets us read it (with
     * photo access, already given or not: never asked for here), else its colours as a gradient.
     */
    private fun systemThumb(home: Boolean): Bitmap? {
        val wm = WallpaperManager.getInstance(this)
        val readable = checkSelfPermission(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        if (readable) try {
            val d: Drawable? = if (!home && Build.VERSION.SDK_INT >= 34) wm.getDrawable(WallpaperManager.FLAG_LOCK) else if (home) wm.drawable else null
            (d as? BitmapDrawable)?.bitmap?.let { b ->
                val s = minOf(1f, THUMB_H.toFloat() / b.height)
                return Bitmap.createScaledBitmap(b, maxOf(1, (b.width * s).toInt()), maxOf(1, (b.height * s).toInt()), true)
            }
        } catch (e: Exception) { /* fall back to the colours */ }
        val colors = try { wm.getWallpaperColors(if (home) WallpaperManager.FLAG_SYSTEM else WallpaperManager.FLAG_LOCK) } catch (e: Exception) { null }
        val c = listOfNotNull(colors?.primaryColor, colors?.secondaryColor, colors?.tertiaryColor).map { it.toArgb() }
        if (c.isEmpty()) return null
        val g = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, (if (c.size == 1) c + c else c).toIntArray())
        val bmp = Bitmap.createBitmap(120, (120 * screenRatio()).toInt(), Bitmap.Config.ARGB_8888)
        g.setBounds(0, 0, bmp.width, bmp.height)
        g.draw(android.graphics.Canvas(bmp))
        return bmp
    }

    private fun actionRow(title: Int, summary: Int, tag: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(R.dimen.size_row)
        this.tag = tag
        setBackgroundResource(selectable())
        addView(TextView(context).apply { setText(title); type(Type.BODY); setTextColor(primaryText()) })
        if (summary != 0) addView(TextView(context).apply { setText(summary); type(Type.CAPTION); setTextColor(secondaryText()) })
        setOnClickListener { onClick() }
    }

    /** The day (or night) choice: its picture and name, or "Not chosen"; tapped when chosen, it can be cleared. */
    private fun pairRow(forNight: Boolean): View {
        val key = if (forNight) store.night else store.day
        val size = px(R.dimen.size_row)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(R.dimen.size_row)
            tag = if (forNight) "wallpaper_night" else "wallpaper_day"
            setBackgroundResource(selectable())
            addView(TextView(context).apply {
                setText(if (forNight) R.string.wallpapers_night else R.string.wallpapers_day)
                type(Type.BODY)
                setTextColor(primaryText())
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = key?.let { nameOf(it) } ?: getString(R.string.wallpapers_not_chosen)
                tag = if (forNight) "wallpaper_night_value" else "wallpaper_day_value"
                type(Type.CAPTION)
                setTextColor(secondaryText())
                setPadding(0, 0, px(R.dimen.space_s), 0)
            })
            if (key != null) addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                val r = pxF(R.dimen.space_s)
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, r)
                }
                clipToOutline = true
                loadThumb(this, key) { store.decode(key, THUMB_W, THUMB_H) }
            }, LinearLayout.LayoutParams((size * 0.6f).toInt(), (size * 0.9f).toInt()))
            setOnClickListener {
                if (key == null) {
                    Toast.makeText(context, R.string.wallpapers_daynight_how, Toast.LENGTH_LONG).show()
                } else {
                    lastDialog = AlertDialog.Builder(context)
                        .setTitle(if (forNight) R.string.wallpapers_night else R.string.wallpapers_day)
                        .setMessage(nameOf(key))
                        .setPositiveButton(R.string.wallpapers_daynight_clear) { _, _ -> store.choose(null, forNight) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    // ------------------------------------------------------------------ sources

    /** The system photo picker (no storage permission); on older phones, the system's file chooser. */
    fun pickPhoto() {
        val pick = if (Build.VERSION.SDK_INT >= 33 || (Build.VERSION.SDK_INT >= 30 && android.os.ext.SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2)) {
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        } else {
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(pick, REQ_PHOTO)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.wallpapers_photos_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Activity results, as the rest of Searchlight")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        WallpaperCropActivity.open(this, uri)
    }

    /** The system's live-wallpaper picker; where a phone has none, its own wallpaper chooser. */
    fun openLiveWallpapers() {
        for (i in listOf(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER), Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), getString(R.string.wallpapers_live_action)))) {
            try {
                startActivity(i)
                return
            } catch (e: Exception) { /* try the next */ }
        }
        Toast.makeText(this, R.string.wallpapers_live_unavailable, Toast.LENGTH_LONG).show()
    }

    fun confirmRestore() {
        lastDialog = AlertDialog.Builder(this)
            .setTitle(R.string.wallpapers_restore)
            .setMessage(R.string.wallpapers_restore_confirm)
            .setPositiveButton(R.string.wallpapers_restore_go) { _, _ ->
                store.restoreDefault { ok ->
                    Toast.makeText(this, if (ok) R.string.wallpapers_restored else R.string.wallpapers_failed, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ pictures

    /** The screen's height / width, so every tile is the screen's own shape. */
    private fun screenRatio(): Float {
        val c = resources.configuration
        return if (c.screenWidthDp > 0 && c.screenHeightDp > 0) c.screenHeightDp.toFloat() / c.screenWidthDp else 2f
    }

    private fun loadThumb(img: ImageView, cacheKey: String, make: () -> Bitmap?) {
        thumbs.get(cacheKey)?.let { img.setImageBitmap(it); return }
        img.tag = cacheKey
        loader.execute {
            val b = try { make() } catch (e: Exception) { null }
            if (b != null) thumbs.put(cacheKey, b)
            main.post { if (img.tag == cacheKey && b != null) img.setImageBitmap(b) }
        }
    }

    fun nameOf(key: String): String = wallpaperName(key)

    private fun selectable(): Int {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        try { return a.getResourceId(0, 0) } finally { a.recycle() }
    }

    /** An image as tall as its width times [ratio]. */
    private class AspectImageView(context: Context, private val ratio: Float) : ImageView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(w, (w * ratio).toInt())
        }
    }

    companion object {
        private const val REQ_PHOTO = 41
        const val THUMB_W = 240
        const val THUMB_H = 400
        private val thumbs = LruCache<String, Bitmap>(24)

        /** The page on screen (tests). */
        @Volatile internal var current: WallpaperActivity? = null

        fun open(context: Context) {
            context.startActivity(Intent(context, WallpaperActivity::class.java).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }

        /** Forgets cached pictures (a photo file may have been replaced). */
        fun forgetThumbs() = thumbs.evictAll()
    }
}
