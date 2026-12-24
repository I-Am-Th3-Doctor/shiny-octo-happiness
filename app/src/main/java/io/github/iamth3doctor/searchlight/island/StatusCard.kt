package io.github.iamth3doctor.searchlight.island

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The Material 3 colour roles the island's status card uses, for light or dark. From the
 * wallpaper's palette (Material You) when Android has one and it's wanted, otherwise
 * Searchlight's own terracotta scheme.
 */
data class M3Colors(
    val surfaceContainerHigh: Int,
    val surfaceContainer: Int,
    val surfaceVariant: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outlineVariant: Int,
    val primary: Int,
    /** primary, secondary and tertiary containers, each with the colour that goes on it. */
    val containers: List<Pair<Int, Int>>,
) {
    companion object {
        /** [dynamic]: use the wallpaper's colours where Android offers them (12 and later). */
        fun of(context: Context, dynamic: Boolean): M3Colors {
            val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            if (dynamic && Build.VERSION.SDK_INT >= 31) {
                try { return monet(context, dark) } catch (e: Exception) { /* no palette: our own */ }
            }
            return if (dark) DARK else LIGHT
        }

        /**
         * The wallpaper's tonal palettes, mapped to M3 roles by tone (the system's own
         * surface-container colours only exist from Android 14, so they're mixed here from
         * the neutral tones either side).
         */
        @androidx.annotation.RequiresApi(31)
        private fun monet(context: Context, dark: Boolean): M3Colors {
            fun c(id: Int) = context.getColor(id)
            val n1 = intArrayOf(
                android.R.color.system_neutral1_50, android.R.color.system_neutral1_100, android.R.color.system_neutral1_800,
                android.R.color.system_neutral1_900,
            ).map(::c)
            val (n50, n100, n800, n900) = n1
            return if (dark) M3Colors(
                surfaceContainerHigh = mix(n900, n800, 0.7f), // tone 17
                surfaceContainer = mix(n900, n800, 0.2f), // tone 12
                surfaceVariant = c(android.R.color.system_neutral2_700),
                onSurface = c(android.R.color.system_neutral1_100),
                onSurfaceVariant = c(android.R.color.system_neutral2_200),
                outlineVariant = c(android.R.color.system_neutral2_700),
                primary = c(android.R.color.system_accent1_200),
                containers = listOf(
                    c(android.R.color.system_accent1_700) to c(android.R.color.system_accent1_100),
                    c(android.R.color.system_accent2_700) to c(android.R.color.system_accent2_100),
                    c(android.R.color.system_accent3_700) to c(android.R.color.system_accent3_100),
                ),
            ) else M3Colors(
                surfaceContainerHigh = mix(n100, n50, 0.4f), // tone 92
                surfaceContainer = mix(n100, n50, 0.8f), // tone 94
                surfaceVariant = c(android.R.color.system_neutral2_100),
                onSurface = c(android.R.color.system_neutral1_900),
                onSurfaceVariant = c(android.R.color.system_neutral2_700),
                outlineVariant = c(android.R.color.system_neutral2_200),
                primary = c(android.R.color.system_accent1_600),
                containers = listOf(
                    c(android.R.color.system_accent1_100) to c(android.R.color.system_accent1_900),
                    c(android.R.color.system_accent2_100) to c(android.R.color.system_accent2_900),
                    c(android.R.color.system_accent3_100) to c(android.R.color.system_accent3_900),
                ),
            )
        }

        /** [a] → [b] by [t], channel by channel (opaque). */
        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        // Searchlight's own: an M3 tonal scheme from its terracotta accent (#9C4A2F).
        private val LIGHT = M3Colors(
            surfaceContainerHigh = 0xFFF7E4DF.toInt(),
            surfaceContainer = 0xFFFCEAE5.toInt(),
            surfaceVariant = 0xFFF5DED8.toInt(),
            onSurface = 0xFF231917.toInt(),
            onSurfaceVariant = 0xFF53433F.toInt(),
            outlineVariant = 0xFFD8C2BC.toInt(),
            primary = 0xFF8F4C38.toInt(),
            containers = listOf(
                0xFFFFDBD1.toInt() to 0xFF3A0B01.toInt(),
                0xFFFFDBD1.toInt() to 0xFF2C150F.toInt(),
                0xFFFBDFA6.toInt() to 0xFF231B00.toInt(),
            ),
        )
        private val DARK = M3Colors(
            surfaceContainerHigh = 0xFF322825.toInt(),
            surfaceContainer = 0xFF271D1B.toInt(),
            surfaceVariant = 0xFF53433F.toInt(),
            onSurface = 0xFFF1DFDA.toInt(),
            onSurfaceVariant = 0xFFD8C2BC.toInt(),
            outlineVariant = 0xFF53433F.toInt(),
            primary = 0xFFFFB5A0.toInt(),
            containers = listOf(
                0xFF723523.toInt() to 0xFFFFDBD1.toInt(),
                0xFF5D4037.toInt() to 0xFFFFDBD1.toInt(),
                0xFF534619.toInt() to 0xFFF8E287.toInt(),
            ),
        )
    }
}

/**
 * The idle status card in Material 3: the time and date, then one tonal row per stat, each
 * with its icon in a round tonal container. Read-only: nothing in it takes a tap (the whole
 * card is the island's, as before).
 */
class StatusCard(private val context: Context, private val m3: M3Colors) {

    /** One stat: [icon] in container [tone] (0 primary, 1 secondary, 2 tertiary), [label] and [value]. */
    class Row(
        val icon: Int,
        val label: CharSequence,
        val value: CharSequence,
        val tone: Int,
        /** A line under the label (e.g. "Charging · Full in 40 min"). */
        val support: CharSequence? = null,
        /** 0–100: a progress bar under the row (the battery). */
        val progress: Int? = null,
    )

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()

    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun build(time: CharSequence, date: CharSequence, rows: List<Row>, animateIn: Boolean): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(20f)
            setPadding(p, p, p, p)
        }
        // displaySmall, bold; titleMedium in onSurfaceVariant.
        col.addView(text(time, 36f, m3.onSurface, Typeface.DEFAULT_BOLD, spacing = 0f))
        col.addView(text(date, 16f, m3.onSurfaceVariant, medium, spacing = 0.15f), lp(top = 2f))
        rows.forEachIndexed { i, r ->
            val v = row(r)
            col.addView(v, lp(top = if (i == 0) 8f else 12f))
            if (animateIn) {
                // A quiet entrance: each row a beat after the one above.
                v.alpha = 0f
                v.translationY = dp(8f).toFloat()
                v.animate().alpha(1f).translationY(0f).setStartDelay(60L + i * 30L).setDuration(220L)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
        return col
    }

    private fun row(r: Row): View {
        val (fill, ink) = m3.containers[r.tone.mod(m3.containers.size)]
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(m3.surfaceContainer); cornerRadius = 16 * density }
            setPadding(dp(12f), dp(12f), dp(16f), dp(12f))
        }
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // The leading icon in a 40dp filled tonal circle.
        val holder = FrameLayout(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
        }
        holder.addView(ImageView(context).apply {
            setImageDrawable(try { context.getDrawable(r.icon)?.mutate() } catch (e: Exception) { null })
            setColorFilter(ink)
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
        line.addView(holder, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        // labelLarge (and its supporting line) in onSurfaceVariant.
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        words.addView(text(r.label, 14f, m3.onSurfaceVariant, medium, spacing = 0.1f))
        r.support?.takeIf { it.isNotEmpty() }?.let { words.addView(text(it, 12f, m3.onSurfaceVariant, Typeface.DEFAULT, spacing = 0.4f)) }
        line.addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12f) })
        // titleMedium in onSurface, at the end.
        line.addView(text(r.value, 16f, m3.onSurface, medium, spacing = 0.15f, lines = 2).apply { gravity = Gravity.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f) })
        box.addView(line)
        r.progress?.let { box.addView(Progress(it), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8f)).apply { topMargin = dp(12f) }) }
        return box
    }

    /** An M3 linear progress indicator: 8dp, round caps, [m3].primary on a surfaceVariant track. */
    private inner class Progress(private val percent: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val r = h / 2f
            paint.color = m3.surfaceVariant
            rect.set(0f, 0f, width.toFloat(), h)
            canvas.drawRoundRect(rect, r, r, paint)
            val p = percent.coerceIn(0, 100)
            if (p > 0) {
                paint.color = m3.primary
                rect.set(0f, 0f, (width * p / 100f).coerceAtLeast(h), h)
                canvas.drawRoundRect(rect, r, r, paint)
            }
        }
    }

    private fun text(s: CharSequence, sp: Float, color: Int, face: Typeface, spacing: Float, lines: Int = 1) = TextView(context).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = face
        letterSpacing = spacing / sp // M3 gives tracking in sp
        isAllCaps = false
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun lp(top: Float) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(top)
    }
}
