package dev.searchlight.lookout.ui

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

/** The lighthouse-keeper owl's palette: deep navy, cream, warm amber, brass. */
object OwlPalette {
    val Navy = Color(0xFF1B2A4A)
    val NavyDeep = Color(0xFF111C33)
    val NavyLight = Color(0xFF2E4372)
    val Cream = Color(0xFFF4E7CB)
    val CreamShade = Color(0xFFE2CFA6)
    val Amber = Color(0xFFF2A33A)
    val AmberDeep = Color(0xFFC77A17)
    val Brass = Color(0xFFC9A04A)
    val BrassDark = Color(0xFF7E5E22)
    val Glow = Color(0xFFFFC24D)
    val Ink = Color(0xFF0B1222)
}

/** Lantern brightness for each state (before the first-tap flash and the alert glow are added). */
object OwlLight {
    const val SLEEPY = 0.08f
    const val IDLE = 0.30f
}

/**
 * The lighthouse-keeper owl: a compact round navy owl with a cream belly, an amber scarf, big
 * eyes and a small brass lantern held out in the inward wing. Flat shapes with soft shading so it
 * stays readable at bubble size (~56 dp).
 *
 * [light] 0..1 is the lantern: very dim asleep, dim at rest, bright amber with a soft halo when
 * search or the top six is open. [swing] (degrees) swings the lantern from the wing while the
 * bubble is dragged. [breathe] (-1..1) is the idle breathing. Drawn entirely in code.
 */
fun DrawScope.drawOwl(look: JuiceLook, bob: Float, blink: Float, light: Float, lift: Float, swing: Float = 0f, breathe: Float = 0f) {
    val s = size.minDimension
    if (s < 4f) return // gradients throw on a zero radius
    val P = OwlPalette
    val dir = if (look.facingLeft) -1f else 1f
    val scale = 1f + 0.08f * lift
    val cx = size.width / 2 - dir * s * 0.07f
    val cy = s * 0.57f + bob * s * 0.016f - lift * s * 0.03f
    val r = s * 0.31f * scale
    val bw = r * (1f + 0.025f * breathe) // breathing widens the body a touch
    val bh = r * (1.04f - 0.015f * breathe)
    val lit = light.coerceIn(0f, 1f)

    // ---- lantern geometry: hangs from the tip of the inward wing.
    val pivot = Offset(cx + dir * r * 1.02f, cy + r * 0.02f)
    val lw = r * 0.44f
    val lh = r * 0.56f
    val lanternC = Offset(pivot.x, pivot.y + r * 0.22f + lh * 0.5f)

    // Halo first, so it sits behind everything. Only above half brightness: alert, not ambient.
    if (lit > 0.5f) {
        val k = (lit - 0.5f) / 0.5f
        // Kept inside the bubble's own bounds (its window clips): fades out before any edge.
        val room = minOf(lanternC.x, size.width - lanternC.x, lanternC.y, size.height - lanternC.y)
        val halo = minOf(r * (0.75f + 0.55f * k), room).coerceAtLeast(lw)
        drawCircle(
            Brush.radialGradient(listOf(P.Glow.copy(alpha = 0.55f * k), P.Glow.copy(alpha = 0.18f * k), Color.Transparent),
                center = lanternC, radius = halo),
            halo, lanternC,
        )
    }

    // ---- ear tufts
    for (sx in listOf(-1f, 1f)) {
        val tuft = Path().apply {
            moveTo(cx + sx * bw * 0.30f, cy - bh * 0.80f)
            quadraticTo(cx + sx * bw * 0.62f, cy - bh * 1.12f, cx + sx * bw * 0.80f, cy - bh * 1.16f)
            quadraticTo(cx + sx * bw * 0.80f, cy - bh * 0.88f, cx + sx * bw * 0.72f, cy - bh * 0.58f)
            close()
        }
        drawPath(tuft, P.NavyDeep)
    }

    if (look.headphones) {
        drawArc(Color(0xFF263238), 190f, 160f, false, Offset(cx - bw * 1.08f, cy - bh * 1.08f), Size(bw * 2.16f, bh * 2.16f),
            style = Stroke(s * 0.045f, cap = StrokeCap.Round))
    }

    // ---- body: navy with a soft top-left highlight
    val bodyRect = Rect(cx - bw, cy - bh, cx + bw, cy + bh)
    drawOval(
        Brush.radialGradient(listOf(P.NavyLight, P.Navy, P.NavyDeep), center = Offset(cx - bw * 0.35f, cy - bh * 0.45f), radius = r * 1.75f),
        bodyRect.topLeft, bodyRect.size,
    )
    // faint rim so the navy body still reads on dark wallpapers
    drawOval(P.NavyLight.copy(alpha = 0.7f), bodyRect.topLeft, bodyRect.size, style = Stroke(s * 0.012f))
    // lantern light warms the near side of the body a little
    if (lit > 0.05f) {
        clipPath(Path().apply { addOval(bodyRect) }) {
            drawCircle(Brush.radialGradient(listOf(P.Glow.copy(alpha = 0.22f * lit), Color.Transparent), center = lanternC, radius = r * 1.3f),
                r * 1.3f, lanternC)
        }
    }

    // ---- cream belly (plain: feather marks read as a second face at bubble size)
    val belly = Rect(cx - bw * 0.6f, cy + bh * 0.08f, cx + bw * 0.6f, cy + bh * 0.98f)
    drawOval(Brush.verticalGradient(listOf(P.Cream, P.CreamShade), startY = belly.top, endY = belly.bottom), belly.topLeft, belly.size)

    // ---- outer wing (away from the lantern)
    drawOval(P.NavyDeep, Offset(cx - dir * bw * 0.98f - r * 0.2f, cy - bh * 0.05f), Size(r * 0.4f, r * 0.86f))

    // ---- amber scarf: band across the neck (below the beak) + a tail on the outer side
    val scarfTop = cy + bh * 0.10f
    val scarfH = bh * 0.22f
    clipPath(Path().apply { addOval(bodyRect) }) {
        drawRect(
            Brush.verticalGradient(listOf(P.Amber, P.AmberDeep), startY = scarfTop, endY = scarfTop + scarfH),
            Offset(cx - bw, scarfTop), Size(bw * 2, scarfH),
        )
    }
    val tailX = cx - dir * bw * 0.36f
    withTransform({ rotate(dir * 10f, Offset(tailX, scarfTop + scarfH * 0.6f)) }) {
        drawRoundRect(P.AmberDeep, Offset(tailX - r * 0.1f, scarfTop + scarfH * 0.5f), Size(r * 0.2f, r * 0.44f), CornerRadius(r * 0.06f))
        drawLine(P.Amber, Offset(tailX - r * 0.1f, scarfTop + scarfH * 0.5f + r * 0.38f), Offset(tailX + r * 0.1f, scarfTop + scarfH * 0.5f + r * 0.38f), s * 0.012f)
    }

    // ---- eyes: big cream discs, amber ring, dark pupils looking toward the screen centre
    val eyeY = cy - bh * 0.36f
    val eyeDx = bw * 0.40f
    val er = r * 0.34f
    for (sx in listOf(-1f, 1f)) {
        val c = Offset(cx + sx * eyeDx, eyeY)
        drawCircle(P.Cream, er * 1.08f, c)
        drawCircle(lerpTo(P.AmberDeep, P.Amber, 0.5f + 0.5f * lit), er * 0.74f, c)
        val pupil = Offset(c.x + dir * er * 0.14f, c.y + er * 0.04f)
        drawCircle(P.Ink, er * 0.46f, pupil)
        drawCircle(Color.White, er * 0.15f, Offset(pupil.x + dir * er * 0.12f - er * 0.05f, pupil.y - er * 0.18f))
        // lids: half-closed when sleepy, fully down at the peak of a blink
        val lid = if (look.sleepy) maxOf(0.55f, blink) else blink
        if (lid > 0.02f) {
            clipPath(Path().apply { addOval(Rect(c, er * 1.1f)) }) {
                drawRect(P.Navy, Offset(c.x - er * 1.2f, c.y - er * 1.2f), Size(er * 2.4f, er * 2.2f * lid))
            }
            drawLine(P.NavyDeep, Offset(c.x - er * 1.0f, c.y - er * 1.1f + er * 2.2f * lid), Offset(c.x + er * 1.0f, c.y - er * 1.1f + er * 2.2f * lid),
                s * 0.016f, StrokeCap.Round)
        }
    }
    // brows: give the face expression (soft when sleepy, raised when alert)
    val browLift = if (look.sleepy) -0.05f else 0.08f * lit
    for (sx in listOf(-1f, 1f)) {
        val x0 = cx + sx * eyeDx * 0.2f
        val x1 = cx + sx * eyeDx * 1.5f
        drawLine(P.NavyDeep, Offset(x0, eyeY - er * (1.12f + browLift)), Offset(x1, eyeY - er * (1.32f + browLift)), s * 0.03f, StrokeCap.Round)
    }
    if (look.sunglasses && !look.sleepy) {
        for (sx in listOf(-1f, 1f)) {
            val c = Offset(cx + sx * eyeDx, eyeY)
            drawCircle(Brush.verticalGradient(listOf(Color(0xFF3A3A3A), Color(0xFF0E0E0E)), startY = c.y - er, endY = c.y + er), er * 0.98f, c)
            drawLine(Color.White.copy(alpha = 0.35f), Offset(c.x - er * 0.45f, c.y - er * 0.35f), Offset(c.x - er * 0.1f, c.y - er * 0.55f), s * 0.012f, StrokeCap.Round)
        }
        drawLine(Color(0xFF0E0E0E), Offset(cx - eyeDx + er * 0.95f, eyeY), Offset(cx + eyeDx - er * 0.95f, eyeY), s * 0.02f)
    }

    // ---- beak
    val beak = Path().apply {
        moveTo(cx - r * 0.1f, eyeY + er * 0.62f)
        lineTo(cx + r * 0.1f, eyeY + er * 0.62f)
        lineTo(cx + dir * r * 0.02f, eyeY + er * 1.18f)
        close()
    }
    drawPath(beak, P.Amber)
    drawLine(P.AmberDeep, Offset(cx - r * 0.1f, eyeY + er * 0.62f), Offset(cx + r * 0.1f, eyeY + er * 0.62f), s * 0.008f)

    // ---- headgear
    if (look.umbrella) {
        // sou'wester: a lighthouse keeper's rain hat, amber with a wide sloping brim
        val top = cy - bh * 1.02f
        val crown = Path().apply {
            moveTo(cx - bw * 0.62f, cy - bh * 0.72f)
            quadraticTo(cx - bw * 0.55f, top - r * 0.22f, cx, top - r * 0.24f)
            quadraticTo(cx + bw * 0.55f, top - r * 0.22f, cx + bw * 0.62f, cy - bh * 0.72f)
            close()
        }
        drawPath(crown, Brush.verticalGradient(listOf(P.Amber, P.AmberDeep), startY = top - r * 0.24f, endY = cy - bh * 0.72f))
        drawOval(P.AmberDeep, Offset(cx - bw * 1.0f, cy - bh * 0.82f), Size(bw * 2.0f, r * 0.24f))
        drawOval(P.Amber, Offset(cx - bw * 0.96f, cy - bh * 0.84f), Size(bw * 1.92f, r * 0.16f))
    } else if (look.scarf) {
        // cold: knit cap with a cream band and bobble
        val capTop = cy - bh * 1.08f
        drawArc(P.Amber, 180f, 180f, true, Offset(cx - bw * 0.62f, capTop), Size(bw * 1.24f, r * 0.62f))
        drawRoundRect(P.Cream, Offset(cx - bw * 0.66f, capTop + r * 0.26f), Size(bw * 1.32f, r * 0.16f), CornerRadius(r * 0.06f))
        drawCircle(P.Cream, r * 0.12f, Offset(cx, capTop - r * 0.02f))
    }

    if (look.headphones) {
        for (sx in listOf(-1f, 1f)) {
            drawRoundRect(Color(0xFF263238), Offset(cx + sx * bw * 1.0f - r * 0.15f, cy - bh * 0.5f), Size(r * 0.3f, r * 0.56f), CornerRadius(r * 0.14f))
            drawRoundRect(P.Amber, Offset(cx + sx * bw * 1.0f - r * 0.06f, cy - bh * 0.36f), Size(r * 0.12f, r * 0.28f), CornerRadius(r * 0.06f))
        }
    }

    // ---- lantern, swinging from the wing tip
    withTransform({ rotate(swing, pivot) }) {
        // handle
        drawArc(P.BrassDark, 180f, 180f, false, Offset(pivot.x - lw * 0.3f, pivot.y), Size(lw * 0.6f, r * 0.44f),
            style = Stroke(s * 0.018f, cap = StrokeCap.Round))
        drawLine(P.BrassDark, Offset(pivot.x, pivot.y), Offset(pivot.x, pivot.y + r * 0.22f), s * 0.014f)
        val top = lanternC.y - lh * 0.5f
        // cap
        val cap = Path().apply {
            moveTo(lanternC.x - lw * 0.62f, top + lh * 0.16f)
            lineTo(lanternC.x, top - lh * 0.02f)
            lineTo(lanternC.x + lw * 0.62f, top + lh * 0.16f)
            close()
        }
        drawPath(cap, P.Brass)
        // glass + flame
        val gTop = top + lh * 0.16f
        val gH = lh * 0.66f
        drawRoundRect(
            Brush.verticalGradient(
                listOf(lerpTo(Color(0xFF5A4520), Color(0xFFFFF3D0), lit), lerpTo(Color(0xFF3E2F14), P.Glow, lit)),
                startY = gTop, endY = gTop + gH,
            ),
            Offset(lanternC.x - lw / 2, gTop), Size(lw, gH), CornerRadius(lw * 0.14f),
        )
        drawOval(lerpTo(Color(0xFF8A6A30), Color.White, lit), Offset(lanternC.x - lw * 0.12f, gTop + gH * 0.3f), Size(lw * 0.24f, gH * 0.42f))
        // frame bars
        drawLine(P.BrassDark, Offset(lanternC.x - lw / 2, gTop), Offset(lanternC.x - lw / 2, gTop + gH), s * 0.012f)
        drawLine(P.BrassDark, Offset(lanternC.x + lw / 2, gTop), Offset(lanternC.x + lw / 2, gTop + gH), s * 0.012f)
        // base
        drawRoundRect(P.Brass, Offset(lanternC.x - lw * 0.62f, gTop + gH), Size(lw * 1.24f, lh * 0.16f), CornerRadius(lh * 0.05f))
    }

    // ---- inward wing over the handle, so the owl visibly holds it
    val wing = Path().apply {
        moveTo(cx + dir * bw * 0.80f, cy - bh * 0.12f)
        quadraticTo(cx + dir * bw * 1.12f, cy - bh * 0.1f, pivot.x + dir * r * 0.06f, pivot.y + r * 0.02f)
        quadraticTo(pivot.x - dir * r * 0.1f, cy + bh * 0.42f, cx + dir * bw * 0.74f, cy + bh * 0.5f)
        close()
    }
    drawPath(wing, P.NavyDeep)
}

private fun lerpTo(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(a.red + (b.red - a.red) * k, a.green + (b.green - a.green) * k, a.blue + (b.blue - a.blue) * k, 1f)
}
