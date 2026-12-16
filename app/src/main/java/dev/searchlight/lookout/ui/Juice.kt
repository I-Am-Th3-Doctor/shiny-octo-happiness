package dev.searchlight.lookout.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** What Juice is wearing / doing. [facingLeft] makes him look toward the screen centre. */
@Immutable
data class JuiceLook(
    val glow: Boolean = false,
    val sunglasses: Boolean = false,
    val scarf: Boolean = false,
    val umbrella: Boolean = false,
    val headphones: Boolean = false,
    val sleepy: Boolean = false,
    val facingLeft: Boolean = true,
    val lifted: Boolean = false,
    /** Draw the owl (with lantern) instead of Juice. */
    val owl: Boolean = false,
    /** The owl's colourway. */
    val owlColors: dev.searchlight.lookout.data.OwlColorway = dev.searchlight.lookout.data.OwlColorway.NAVY,
    /** Frame the owl head-and-scarf in a round disc instead of the full figure with lantern. */
    val portrait: Boolean = false,
)

private val Ink = Color(0xFF3E2723)
private val LampBody = Color(0xFF37474F)

/**
 * The bubble character: Juice (round, yellow, searchlight lamp on his head) or the owl with a
 * lantern ([JuiceLook.owl]). [flash] (0..1) brightens the lamp/lantern right away, used as the
 * first-tap feedback while Lookout waits to see whether a double or triple tap follows.
 */
@Composable
fun Juice(look: JuiceLook, modifier: Modifier = Modifier, animate: Boolean = true, flash: Float = 0f, swing: Float = 0f) {
    // Idle motion comes in short bursts so the always-on overlay isn't redrawing every frame.
    val phase = remember { Animatable(0f) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        while (true) {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(2600, easing = LinearEasing))
            delay(Random.nextLong(4000, 9000))
        }
    }
    val blink = remember { Animatable(0f) }
    LaunchedEffect(animate, look.sleepy) {
        if (!animate || look.sleepy) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(2200, 5200))
            blink.animateTo(1f, tween(70))
            blink.animateTo(0f, tween(110))
        }
    }
    val glow by animateFloatAsState(if (look.glow) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 300f), label = "glow")
    val lift by animateFloatAsState(if (look.lifted) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "lift")
    Canvas(modifier) {
        val bob = if (animate) sin(phase.value * 2 * PI).toFloat() else 0f
        val up = maxOf(glow, flash.coerceIn(0f, 1f))
        if (look.owl) {
            // Lantern: very dim asleep, dim at rest; the first-tap flash and the alert glow raise it.
            val base = if (look.sleepy) OwlLight.SLEEPY else OwlLight.IDLE
            val breathe = if (animate) sin(phase.value * 4 * PI).toFloat() else 0f
            drawOwl(look, bob, blink.value, base + (1f - base) * up, lift, swing, breathe)
        } else drawJuice(look, bob, blink.value, up, lift)
    }
}

fun DrawScope.drawJuice(look: JuiceLook, bob: Float, blink: Float, glow: Float, lift: Float) {
    val s = size.minDimension
    if (s < 4f) return // gradients throw on a zero radius
    val dir = if (look.facingLeft) -1f else 1f
    val scale = 1f + 0.1f * lift
    val cx = size.width / 2
    val cy = s * 0.6f + bob * s * 0.018f - lift * s * 0.03f
    val r = s * 0.31f * scale

    // Beam from the lamp, angled up toward the screen centre.
    if (glow > 0.01f) {
        val lampX = cx + dir * r * 0.32f
        val lampY = cy - r * 1.05f
        val beam = Path().apply {
            moveTo(lampX, lampY)
            lineTo(lampX + dir * s * 0.55f, lampY - s * 0.5f)
            lineTo(lampX + dir * s * 0.02f, lampY - s * 0.62f)
            close()
        }
        drawPath(beam, Brush.linearGradient(
            listOf(Color(0xFFFFF3B0).copy(alpha = 0.75f * glow), Color(0x00FFF3B0)),
            start = Offset(lampX, lampY), end = Offset(lampX + dir * s * 0.3f, lampY - s * 0.55f),
        ))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF8E1).copy(alpha = 0.9f * glow), Color(0x00FFF8E1)),
            center = Offset(lampX, lampY), radius = r * 0.75f), r * 0.75f, Offset(lampX, lampY))
    }

    // Umbrella (behind him, on the inward side).
    if (look.umbrella) {
        val ux = cx + dir * r * 0.95f
        val uy = cy - r * 0.95f
        val ur = r * 0.78f
        drawLine(Color(0xFF5D4037), Offset(ux, uy), Offset(ux, cy + r * 0.25f), strokeWidth = s * 0.03f, cap = StrokeCap.Round)
        drawArc(Color(0xFF5D4037), 0f, 180f, false, Offset(ux - r * 0.16f, cy + r * 0.1f), Size(r * 0.16f, r * 0.24f),
            style = Stroke(s * 0.03f, cap = StrokeCap.Round))
        drawArc(Brush.verticalGradient(listOf(Color(0xFF4FC3F7), Color(0xFF0288D1)), startY = uy - ur, endY = uy),
            180f, 180f, true, Offset(ux - ur, uy - ur), Size(ur * 2, ur * 2))
        for (k in 1..3) {
            val x = ux - ur + ur * 2 * k / 4f
            drawLine(Color.White.copy(alpha = 0.35f), Offset(ux, uy - ur), Offset(x, uy), strokeWidth = s * 0.012f)
        }
    }

    // Headphone band behind the head.
    if (look.headphones) {
        drawArc(Color(0xFF263238), 190f, 160f, false, Offset(cx - r * 1.08f, cy - r * 1.08f), Size(r * 2.16f, r * 2.16f),
            style = Stroke(s * 0.045f, cap = StrokeCap.Round))
    }

    // Lamp: housing + lens.
    val hw = r * 0.62f
    val hh = r * 0.36f
    val hx = cx - hw / 2 + dir * r * 0.05f
    val hy = cy - r * 1.02f - hh / 2
    drawRoundRect(LampBody, Offset(hx, hy), Size(hw, hh), CornerRadius(hh * 0.35f))
    drawRoundRect(Color(0xFF546E7A), Offset(hx + hw * 0.12f, hy + hh * 0.15f), Size(hw * 0.4f, hh * 0.18f), CornerRadius(hh * 0.1f))
    val lensC = Offset(if (dir < 0) hx + hh * 0.18f else hx + hw - hh * 0.18f, hy + hh / 2)
    drawCircle(Color(0xFF263238), hh * 0.58f, lensC)
    drawCircle(lerpColor(Color(0xFFFFF3C4), Color.White, glow), hh * 0.44f, lensC)

    // Body.
    val body = Brush.radialGradient(
        listOf(Color(0xFFFFE680), Color(0xFFFFC928), Color(0xFFF2A900)),
        center = Offset(cx - r * 0.35f, cy - r * 0.4f), radius = r * 1.7f,
    )
    drawCircle(body, r, Offset(cx, cy))
    drawCircle(Color(0xFFC88A00), r, Offset(cx, cy), style = Stroke(s * 0.012f))

    // Scarf, clipped to the body.
    if (look.scarf) {
        val clip = Path().apply { addOval(Rect(Offset(cx, cy), r)) }
        clipPath(clip) {
            drawRect(Color(0xFFE53935), Offset(cx - r, cy + r * 0.46f), Size(r * 2, r * 0.3f))
            for (k in 0..5) drawRect(Color(0xFFFFCDD2).copy(alpha = 0.7f),
                Offset(cx - r + k * r * 0.38f, cy + r * 0.46f), Size(r * 0.1f, r * 0.3f))
        }
        withTransform({ rotate(-dir * 12f, Offset(cx - dir * r * 0.35f, cy + r * 0.7f)) }) {
            drawRoundRect(Color(0xFFC62828), Offset(cx - dir * r * 0.35f - r * 0.12f, cy + r * 0.62f), Size(r * 0.24f, r * 0.55f), CornerRadius(r * 0.06f))
        }
    }

    // Face — shifted slightly toward where he's looking.
    val fx = cx + dir * r * 0.08f
    val eyeY = cy - r * 0.1f
    val eyeDx = r * 0.32f
    drawCircle(Color(0xFFFF8A80).copy(alpha = 0.45f), r * 0.12f, Offset(fx - r * 0.55f, cy + r * 0.16f))
    drawCircle(Color(0xFFFF8A80).copy(alpha = 0.45f), r * 0.12f, Offset(fx + r * 0.55f, cy + r * 0.16f))
    if (look.sleepy) {
        for (sx in listOf(-1f, 1f)) {
            drawArc(Ink, 20f, 140f, false, Offset(fx + sx * eyeDx - r * 0.12f, eyeY - r * 0.1f), Size(r * 0.24f, r * 0.18f),
                style = Stroke(s * 0.022f, cap = StrokeCap.Round))
        }
        // little "z"
        val zx = cx - dir * r * 1.05f
        val zy = cy - r * 0.9f
        val z = r * 0.22f
        val p = Path().apply { moveTo(zx, zy); lineTo(zx + z, zy); lineTo(zx, zy + z); lineTo(zx + z, zy + z) }
        drawPath(p, Color.White.copy(alpha = 0.85f), style = Stroke(s * 0.02f, cap = StrokeCap.Round))
    } else {
        val eh = r * 0.25f * (1f - 0.9f * blink)
        for (sx in listOf(-1f, 1f)) {
            val c = Offset(fx + sx * eyeDx, eyeY)
            drawOval(Ink, Offset(c.x - r * 0.085f, c.y - eh / 2), Size(r * 0.17f, eh))
            if (blink < 0.5f) drawCircle(Color.White, r * 0.035f, Offset(c.x + dir * r * 0.025f, c.y - eh * 0.22f))
        }
        if (look.sunglasses) {
            for (sx in listOf(-1f, 1f)) {
                val c = Offset(fx + sx * eyeDx, eyeY)
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF424242), Color(0xFF111111)), startY = c.y - r * 0.15f, endY = c.y + r * 0.15f),
                    Offset(c.x - r * 0.2f, c.y - r * 0.15f), Size(r * 0.4f, r * 0.3f), CornerRadius(r * 0.09f))
                drawLine(Color.White.copy(alpha = 0.35f), Offset(c.x - r * 0.1f, c.y - r * 0.08f), Offset(c.x - r * 0.02f, c.y - r * 0.08f), s * 0.012f, StrokeCap.Round)
            }
            drawLine(Color(0xFF111111), Offset(fx - eyeDx + r * 0.2f, eyeY - r * 0.05f), Offset(fx + eyeDx - r * 0.2f, eyeY - r * 0.05f), s * 0.02f)
        }
    }
    // Smile.
    drawArc(Ink, 20f, 140f, false, Offset(fx - r * 0.22f, cy + r * 0.02f), Size(r * 0.44f, r * 0.32f),
        style = Stroke(s * 0.024f, cap = StrokeCap.Round))

    // Ear cups in front.
    if (look.headphones) {
        for (sx in listOf(-1f, 1f)) {
            drawRoundRect(Color(0xFF263238), Offset(cx + sx * r * 1.0f - r * 0.15f, cy - r * 0.3f), Size(r * 0.3f, r * 0.56f), CornerRadius(r * 0.14f))
            drawRoundRect(Color(0xFFFF5E8A), Offset(cx + sx * r * 1.0f - r * 0.06f, cy - r * 0.16f), Size(r * 0.12f, r * 0.28f), CornerRadius(r * 0.06f))
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f,
)
