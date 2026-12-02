package io.github.iamth3doctor.searchlight.wallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.Type
import io.github.iamth3doctor.searchlight.ui.edgeToEdge
import io.github.iamth3doctor.searchlight.ui.padForSystemBars
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.type
import java.util.concurrent.Executors

/**
 * One wallpaper, full screen and full bleed: scaled to cover the screen and cropped, never
 * stretched, folded or unfolded (the picture is loaded big enough for either). "Set wallpaper"
 * offers the home screen, the lock screen or both; "Day & night" makes it the day's or the
 * night's wallpaper.
 */
class WallpaperPreviewActivity : Activity() {

    private val store get() = searchlight.wallpapers
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    lateinit var key: String
        private set
    lateinit var image: ImageView
        private set
    private lateinit var actions: LinearLayout
    private lateinit var busy: ProgressBar
    private var bitmap: Bitmap? = null

    /** The last dialog shown (tests). */
    internal var lastDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = intent.getStringExtra(EXTRA_KEY)?.takeIf(WallpaperKeys::isKnown) ?: run { finish(); return }
        current = this
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP // covers the screen; the overflow is cropped
            tag = "wallpaper_preview_image"
            contentDescription = nameOf(key)
        }
        root.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Over the picture, kept clear of the system bars: close at the top, the actions at the bottom.
        val overlay = FrameLayout(this)
        val pad = px(R.dimen.space_m)
        overlay.setPadding(pad, pad, pad, pad)
        overlay.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            contentDescription = getString(R.string.wallpapers_close)
            background = pill()
            val p = px(R.dimen.space_s)
            setPadding(p, p, p, p)
            setOnClickListener { finish() }
        }, FrameLayout.LayoutParams(px(R.dimen.size_touch), px(R.dimen.size_touch), Gravity.TOP or Gravity.START))
        overlay.addView(TextView(this).apply {
            text = nameOf(key)
            type(Type.BODY)
            setTextColor(0xFFFFFFFF.toInt())
            setShadowLayer(6f, 0f, 1f, 0xAA000000.toInt())
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(R.dimen.size_touch), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(button(R.string.wallpapers_daynight_action, "wallpaper_daynight_action") { showDayNight() })
            addView(button(R.string.wallpapers_set, "wallpaper_set_action") { showSet() }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(R.dimen.size_touch)).apply { marginStart = px(R.dimen.space_s) })
        }
        overlay.addView(actions, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        busy = ProgressBar(this).apply { visibility = View.GONE }
        overlay.addView(busy, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        edgeToEdge(lightBackground = false)
        overlay.padForSystemBars()
        load()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        store.noteScreen() // folded or unfolded: the picture already covers either; the view re-crops it
    }

    override fun onDestroy() {
        loader.shutdownNow()
        if (current === this) current = null
        super.onDestroy()
    }

    private fun load() {
        val (w, h) = store.fullSize()
        loader.execute {
            val b = store.decode(key, w, h)
            main.post {
                if (isDestroyed) return@post
                if (b == null) {
                    Toast.makeText(this, R.string.wallpapers_failed, Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    bitmap = b
                    image.setImageBitmap(b)
                }
            }
        }
    }

    /** Whether the picture is on screen (tests). */
    val loaded: Boolean get() = bitmap != null

    private fun pill() = GradientDrawable().apply {
        setColor(getColor(R.color.surface_raised))
        cornerRadius = pxF(R.dimen.radius_pill)
    }

    private fun button(text: Int, tag: String, onClick: () -> Unit) = TextView(this).apply {
        setText(text)
        this.tag = tag
        type(Type.BODY)
        setTextColor(getColor(R.color.on_surface))
        gravity = Gravity.CENTER
        minHeight = px(R.dimen.size_touch)
        val p = px(R.dimen.space_l)
        setPadding(p, 0, p, 0)
        background = pill()
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** "Set wallpaper": Home screen, Lock screen, or Both. */
    fun showSet(): AlertDialog = AlertDialog.Builder(this)
        .setTitle(R.string.wallpapers_set)
        .setItems(arrayOf(getString(R.string.wallpapers_home), getString(R.string.wallpapers_lock), getString(R.string.wallpapers_both))) { _, which ->
            setOn(listOf(Screens.HOME, Screens.LOCK, Screens.BOTH)[which])
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show().also { lastDialog = it }

    /** Sets it on [screens]; back to the picker once it's on. */
    fun setOn(screens: Screens) {
        val pairWasOn = store.dayNightOn
        working(true)
        store.set(key, screens) { ok ->
            working(false)
            if (!ok) {
                Toast.makeText(this, R.string.wallpapers_failed, Toast.LENGTH_LONG).show()
                return@set
            }
            val where = getString(when (screens) {
                Screens.HOME -> R.string.wallpapers_set_home
                Screens.LOCK -> R.string.wallpapers_set_lock
                Screens.BOTH -> R.string.wallpapers_set_both
            })
            Toast.makeText(this, if (pairWasOn) where + " " + getString(R.string.wallpapers_daynight_ended) else where, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    /** "Day & night": this one for the day, or for the night. */
    fun showDayNight(): AlertDialog = AlertDialog.Builder(this)
        .setTitle(R.string.wallpapers_daynight_action)
        .setMessage(R.string.wallpapers_daynight_help)
        .setPositiveButton(R.string.wallpapers_use_day) { _, _ -> choose(forNight = false) }
        .setNeutralButton(R.string.wallpapers_use_night) { _, _ -> choose(forNight = true) }
        .setNegativeButton(android.R.string.cancel, null)
        .show().also { lastDialog = it }

    fun choose(forNight: Boolean) {
        store.choose(key, forNight)
        Toast.makeText(this, if (forNight) R.string.wallpapers_chosen_night else R.string.wallpapers_chosen_day, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun working(on: Boolean) {
        busy.visibility = if (on) View.VISIBLE else View.GONE
        actions.alpha = if (on) 0.4f else 1f
        for (i in 0 until actions.childCount) actions.getChildAt(i).isEnabled = !on
    }

    private fun nameOf(key: String): String = wallpaperName(key)

    companion object {
        const val EXTRA_KEY = "wallpaper_key"

        /** The preview on screen (tests). */
        @Volatile internal var current: WallpaperPreviewActivity? = null

        fun open(context: Context, key: String) {
            context.startActivity(Intent(context, WallpaperPreviewActivity::class.java).putExtra(EXTRA_KEY, key).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}
