package io.github.iamth3doctor.searchlight.wallpaper

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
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
import kotlin.math.max

/**
 * The crop for a picked photo: move and pinch it inside a frame the shape of the widest screen
 * (unfolded, on a foldable), with the narrower screen's share dashed inside it. The photo always
 * covers the frame, so the wallpaper is never stretched and never has bars. "Use photo" saves the
 * crop and opens it in the preview, where it's set.
 */
class WallpaperCropActivity : Activity() {

    private val store get() = searchlight.wallpapers
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    lateinit var crop: CropView
        private set
    private lateinit var done: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri = intent.data ?: run { finish(); return }
        current = this
        val screens = store.screens()
        crop = CropView(this).apply {
            aspect = CropMath.cropAspect(screens)
            innerAspect = CropMath.innerAspect(screens)
            tag = "wallpaper_crop_view"
        }
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(TextView(this).apply {
            setText(if (crop.innerAspect != null) R.string.wallpapers_crop_help_fold else R.string.wallpapers_crop_help)
            type(Type.CAPTION)
            setTextColor(0xDDFFFFFF.toInt())
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_m)
            setPadding(p, p, p, px(R.dimen.space_s))
        })
        content.addView(crop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val p = px(R.dimen.space_m)
            setPadding(p, p, p, p)
        }
        bar.addView(button(R.string.wallpapers_crop_cancel, "wallpaper_crop_cancel") { finish() })
        done = button(R.string.wallpapers_crop_done, "wallpaper_crop_done") { useCrop() }.apply { isEnabled = false; alpha = 0.4f }
        bar.addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(R.dimen.size_touch)).apply { marginStart = px(R.dimen.space_s) })
        content.addView(bar)
        root.addView(content)
        setContentView(root)
        edgeToEdge(lightBackground = false)
        content.padForSystemBars()
        load(uri)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        store.noteScreen() // a fold: the frame keeps its shape (both screens'), the view re-fits it
    }

    override fun onDestroy() {
        worker.shutdownNow()
        if (current === this) current = null
        super.onDestroy()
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
        background = GradientDrawable().apply { setColor(getColor(R.color.surface_raised)); cornerRadius = pxF(R.dimen.radius_pill) }
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Reads the photo (turned upright, at most [MAX_SIDE] on its long side). */
    private fun load(uri: Uri) {
        worker.execute {
            val b = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = max(info.size.width, info.size.height)
                    if (s > MAX_SIDE) decoder.setTargetSampleSize(CropMath.sampleSize(info.size.width, info.size.height, info.size.width * MAX_SIDE / s, info.size.height * MAX_SIDE / s))
                }
            } catch (e: Exception) { null }
            main.post {
                if (isDestroyed) return@post
                if (b == null) {
                    Toast.makeText(this, R.string.wallpapers_photo_unreadable, Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    crop.bitmap = b
                    done.isEnabled = true
                    done.alpha = 1f
                }
            }
        }
    }

    /** Saves the framed part (scaled down to the tallest screen, its shape kept) and opens its preview. */
    fun useCrop() {
        val src = crop.bitmap ?: return
        val r = crop.cropInImage() ?: return
        done.isEnabled = false
        val (_, tall) = store.fullSize()
        worker.execute {
            val key = try {
                val (w, h) = CropMath.outputSize(r, tall)
                val m = Matrix().apply { setScale(w / r.width, h / r.height) }
                val out = Bitmap.createBitmap(src, r.left.toInt(), r.top.toInt(), r.width.toInt().coerceAtLeast(1), r.height.toInt().coerceAtLeast(1), m, true)
                store.savePhoto(out).also { if (out !== src) out.recycle() }
            } catch (e: Exception) { null }
            main.post {
                if (key == null) {
                    done.isEnabled = true
                    Toast.makeText(this, R.string.wallpapers_failed, Toast.LENGTH_LONG).show()
                } else {
                    lastSaved = key
                    WallpaperPreviewActivity.open(this, key)
                    finish()
                }
            }
        }
    }

    /**
     * The photo under a fixed frame: drag to move it, pinch to zoom; it always covers the frame.
     * On a size change (a fold) it keeps the same part of the photo in the middle, at the same zoom.
     */
    class CropView(context: Context) : View(context) {
        var aspect = CropMath.FALLBACK_ASPECT
            set(v) { field = v; relayout() }
        var innerAspect: Float? = null
            set(v) { field = v; invalidate() }
        var bitmap: Bitmap? = null
            set(v) { field = v; zoom = 1f; focusX = -1f; relayout() }

        /** The frame on screen, and the photo's scale and corner. */
        var frame = Box(0f, 0f, 0f, 0f)
            private set
        var scale = 1f
            private set
        var imageX = 0f
            private set
        var imageY = 0f
            private set
        /** How far past "just covers" it's zoomed (1 = just covers), and the photo point at the frame's centre. */
        private var zoom = 1f
        private var focusX = -1f
        private var focusY = -1f

        private val margin = context.resources.getDimension(R.dimen.space_l)
        private val dim = Paint().apply { color = 0xB3000000.toInt() }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2 * context.resources.displayMetrics.density
            color = 0xFFFFFFFF.toInt()
        }
        private val dashed = Paint(edge).apply {
            color = 0xB3FFFFFF.toInt()
            strokeWidth = edge.strokeWidth * 0.75f
            val d = 6 * context.resources.displayMetrics.density
            pathEffect = DashPathEffect(floatArrayOf(d, d), 0f)
        }
        private val drawMatrix = Matrix()
        private val shade = Path()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = relayout()

        private fun relayout() {
            val b = bitmap
            if (width == 0 || height == 0) return
            frame = CropMath.frame(Box(margin, margin, width - margin, height - margin), aspect)
            if (b != null) {
                if (focusX < 0) { focusX = b.width / 2f; focusY = b.height / 2f }
                scale = CropMath.coverScale(b.width.toFloat(), b.height.toFloat(), frame) * zoom
                imageX = frame.centerX - focusX * scale
                imageY = frame.centerY - focusY * scale
                clamp()
            }
            invalidate()
        }

        private fun clamp() {
            val b = bitmap ?: return
            imageX = CropMath.clampEdge(imageX, b.width * scale, frame.left, frame.right)
            imageY = CropMath.clampEdge(imageY, b.height * scale, frame.top, frame.bottom)
            focusX = (frame.centerX - imageX) / scale
            focusY = (frame.centerY - imageY) / scale
        }

        /** The frame in the photo's own pixels. */
        fun cropInImage(): Box? {
            val b = bitmap ?: return null
            return CropMath.cropInImage(frame, imageX, imageY, scale, b.width, b.height)
        }

        private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val b = bitmap ?: return false
                val cover = CropMath.coverScale(b.width.toFloat(), b.height.toFloat(), frame)
                val next = (scale * d.scaleFactor).coerceIn(cover, cover * MAX_ZOOM)
                // Zoom about the fingers.
                imageX = d.focusX - (d.focusX - imageX) * next / scale
                imageY = d.focusY - (d.focusY - imageY) * next / scale
                scale = next
                zoom = scale / cover
                clamp()
                invalidate()
                return true
            }
        })
        private var lastX = 0f
        private var lastY = 0f

        override fun onTouchEvent(e: MotionEvent): Boolean {
            pinch.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; parent?.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                    // Carry on from wherever the remaining fingers are.
                    val i = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.actionIndex == 0 && e.pointerCount > 1) 1 else 0
                    lastX = e.getX(i); lastY = e.getY(i)
                }
                MotionEvent.ACTION_MOVE -> if (!pinch.isInProgress) {
                    moveBy(e.x - lastX, e.y - lastY)
                    lastX = e.x; lastY = e.y
                }
            }
            return true
        }

        /** Moves the photo by ([dx], [dy]) on screen, as a drag does. */
        fun moveBy(dx: Float, dy: Float) {
            imageX += dx
            imageY += dy
            clamp()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val b = bitmap
            if (b != null) {
                drawMatrix.setScale(scale, scale)
                drawMatrix.postTranslate(imageX, imageY)
                canvas.drawBitmap(b, drawMatrix, null)
            }
            // Dim all but the frame.
            shade.reset()
            shade.fillType = Path.FillType.EVEN_ODD
            shade.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            shade.addRect(frame.left, frame.top, frame.right, frame.bottom, Path.Direction.CW)
            canvas.drawPath(shade, dim)
            canvas.drawRect(RectF(frame.left, frame.top, frame.right, frame.bottom), edge)
            innerAspect?.let { a ->
                val i = CropMath.inner(frame, a)
                canvas.drawRect(i.left, i.top, i.right, i.bottom, dashed)
            }
        }

        companion object {
            const val MAX_ZOOM = 5f
        }
    }

    companion object {
        private const val MAX_SIDE = 4096

        /** The crop on screen, and the last photo it saved (tests). */
        @Volatile internal var current: WallpaperCropActivity? = null
        @Volatile internal var lastSaved: String? = null

        fun open(context: Context, uri: Uri) {
            context.startActivity(Intent(context, WallpaperCropActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}
