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

private val OwlInk = Color(0xFF2B1D14)
private val Feather = Color(0xFF8D6E63)
private val FeatherDark = Color(0xFF5D4037)
private val Belly = Color(0xFFD7CCC8)

/**
 * The owl bubble: a round little owl holding a lantern on the side facing the screen centre.
 * [light] (0..1) is how bright the lantern is: it rests dim, brightens at once on the first tap
 * (so the tap-count wait is visible) and stays lit while search is open. Drawn entirely in code.
 */
fun DrawScope.drawOwl(look: JuiceLook, bob: Float, blink: Float, light: Float, lift: Float) {
    val s = size.minDimension
    if (s < 4f) return // gradients throw on a zero radius
    val dir = if (look.facingLeft) -1f else 1f
    val scale = 1f + 0.1f * lift
    val cx = size.width / 2 - dir * s * 0.06f
    val cy = s * 0.56f + bob * s * 0.018f - lift * s * 0.03f
    val r = s * 0.30f * scale

    // Lantern, hanging from the inward wing. Drawn first so its halo sits behind the owl.
    val lx = cx + dir * r * 1.05f
    val ly = cy + r * 0.38f
    val lw = r * 0.46f
    val lh = r * 0.58f
    val lit = 0.28f + 0.72f * light.coerceIn(0f, 1f)
    if (light > 0.01f) {
        val halo = r * (0.9f + 0.7f * light)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE082).copy(alpha = 0.85f * light), Color(0x00FFE082)),
            center = Offset(lx, ly), radius = halo), halo, Offset(lx, ly))
    }
    // handle
    drawArc(Color(0xFF3E2723), 180f, 180f, false, Offset(lx - lw * 0.28f, ly - lh * 0.5f - lw * 0.32f), Size(lw * 0.56f, lw * 0.56f),
        style = Stroke(s * 0.02f, cap = StrokeCap.Round))
    // cap + base
    drawRoundRect(Color(0xFF3E2723), Offset(lx - lw * 0.6f, ly - lh * 0.5f), Size(lw * 1.2f, lh * 0.16f), CornerRadius(lh * 0.06f))
    drawRoundRect(Color(0xFF3E2723), Offset(lx - lw * 0.6f, ly + lh * 0.38f), Size(lw * 1.2f, lh * 0.14f), CornerRadius(lh * 0.06f))
    // glass with the flame light
    val glassTop = ly - lh * 0.34f
    val glassH = lh * 0.72f
    drawRoundRect(
        Brush.verticalGradient(
            listOf(lerpTo(Color(0xFF8D6E3A), Color(0xFFFFF8E1), lit), lerpTo(Color(0xFF6D4C1F), Color(0xFFFFB300), lit)),
            startY = glassTop, endY = glassTop + glassH,
        ),
        Offset(lx - lw / 2, glassTop), Size(lw, glassH), CornerRadius(lw * 0.18f),
    )
    drawOval(lerpTo(Color(0xFFBF8F3F), Color.White, lit), Offset(lx - lw * 0.13f, ly - lh * 0.12f), Size(lw * 0.26f, lh * 0.36f))
    drawLine(Color(0xFF3E2723), Offset(lx, glassTop), Offset(lx, glassTop + glassH), s * 0.01f)

    // Ear tufts.
    for (sx in listOf(-1f, 1f)) {
        val tuft = Path().apply {
            moveTo(cx + sx * r * 0.35f, cy - r * 0.78f)
            lineTo(cx + sx * r * 0.78f, cy - r * 1.18f)
            lineTo(cx + sx * r * 0.72f, cy - r * 0.6f)
            close()
        }
        drawPath(tuft, FeatherDark)
    }

    // Headphone band behind the head.
    if (look.headphones) {
        drawArc(Color(0xFF263238), 190f, 160f, false, Offset(cx - r * 1.08f, cy - r * 1.08f), Size(r * 2.16f, r * 2.16f),
            style = Stroke(s * 0.045f, cap = StrokeCap.Round))
    }

    // Body.
    val body = Brush.radialGradient(
        listOf(Color(0xFFA1887F), Feather, FeatherDark),
        center = Offset(cx - r * 0.35f, cy - r * 0.4f), radius = r * 1.7f,
    )
    drawOval(body, Offset(cx - r, cy - r), Size(r * 2, r * 2.05f))
    // belly with a few feather marks
    drawOval(Belly, Offset(cx - r * 0.56f, cy + r * 0.05f), Size(r * 1.12f, r * 0.92f))
    for ((dx, dy) in listOf(-0.22f to 0.35f, 0.18f to 0.32f, -0.02f to 0.58f, -0.3f to 0.68f, 0.26f to 0.66f)) {
        drawArc(Color(0xFFA1887F), 20f, 140f, false, Offset(cx + dx * r - r * 0.09f, cy + dy * r - r * 0.05f), Size(r * 0.18f, r * 0.12f),
            style = Stroke(s * 0.012f, cap = StrokeCap.Round))
    }
    // wings; the inward one reaches out to the lantern handle
    drawOval(FeatherDark, Offset(cx - dir * r * 1.02f - r * 0.2f, cy - r * 0.05f), Size(r * 0.4f, r * 0.85f))
    val wing = Path().apply {
        moveTo(cx + dir * r * 0.82f, cy - r * 0.05f)
        quadraticTo(cx + dir * r * 1.15f, cy + r * 0.0f, lx, ly - lh * 0.5f - lw * 0.05f)
        quadraticTo(cx + dir * r * 1.05f, cy + r * 0.5f, cx + dir * r * 0.78f, cy + r * 0.6f)
        close()
    }
    drawPath(wing, FeatherDark)

    // Scarf, clipped to the body.
    if (look.scarf) {
        val clip = Path().apply { addOval(Rect(Offset(cx - r, cy - r), Size(r * 2, r * 2.05f))) }
        clipPath(clip) {
            drawRect(Color(0xFFE53935), Offset(cx - r, cy + r * 0.12f), Size(r * 2, r * 0.24f))
            for (k in 0..5) drawRect(Color(0xFFFFCDD2).copy(alpha = 0.7f), Offset(cx - r + k * r * 0.38f, cy + r * 0.12f), Size(r * 0.1f, r * 0.24f))
        }
        drawRoundRect(Color(0xFFC62828), Offset(cx - dir * r * 0.4f - r * 0.1f, cy + r * 0.26f), Size(r * 0.2f, r * 0.45f), CornerRadius(r * 0.05f))
    }

    // Face disc + big eyes, looking toward the screen centre.
    val eyeY = cy - r * 0.3f
    val eyeDx = r * 0.4f
    val er = r * 0.33f
    for (sx in listOf(-1f, 1f)) drawCircle(Color(0xFFEFEBE9), er * 1.12f, Offset(cx + sx * eyeDx, eyeY))
    if (look.sleepy) {
        for (sx in listOf(-1f, 1f)) {
            drawArc(OwlInk, 20f, 140f, false, Offset(cx + sx * eyeDx - er * 0.55f, eyeY - er * 0.3f), Size(er * 1.1f, er * 0.7f),
                style = Stroke(s * 0.024f, cap = StrokeCap.Round))
        }
        val zx = cx - dir * r * 1.1f
        val zy = cy - r * 1.05f
        val z = r * 0.22f
        val p = Path().apply { moveTo(zx, zy); lineTo(zx + z, zy); lineTo(zx, zy + z); lineTo(zx + z, zy + z) }
        drawPath(p, Color.White.copy(alpha = 0.85f), style = Stroke(s * 0.02f, cap = StrokeCap.Round))
    } else {
        for (sx in listOf(-1f, 1f)) {
            val c = Offset(cx + sx * eyeDx, eyeY)
            // iris warms a little with the lantern
            drawCircle(lerpTo(Color(0xFFFFA000), Color(0xFFFFD54F), light), er * 0.78f, c)
            val eh = er * 1.0f * (1f - 0.92f * blink)
            drawOval(OwlInk, Offset(c.x + dir * er * 0.12f - er * 0.38f, c.y - eh / 2), Size(er * 0.76f, eh))
            if (blink < 0.5f) drawCircle(Color.White, er * 0.16f, Offset(c.x + dir * er * 0.2f, c.y - er * 0.2f))
            // eyelid while blinking
            if (blink > 0.05f) drawArc(Feather, 180f, 180f, true, Offset(c.x - er * 1.12f, c.y - er * 1.12f * blink), Size(er * 2.24f, er * 2.24f * blink))
        }
        if (look.sunglasses) {
            for (sx in listOf(-1f, 1f)) {
                val c = Offset(cx + sx * eyeDx, eyeY)
                drawCircle(Brush.verticalGradient(listOf(Color(0xFF424242), Color(0xFF111111)), startY = c.y - er, endY = c.y + er), er * 0.95f, c)
                drawLine(Color.White.copy(alpha = 0.35f), Offset(c.x - er * 0.4f, c.y - er * 0.4f), Offset(c.x - er * 0.05f, c.y - er * 0.55f), s * 0.012f, StrokeCap.Round)
            }
            drawLine(Color(0xFF111111), Offset(cx - eyeDx + er * 0.9f, eyeY), Offset(cx + eyeDx - er * 0.9f, eyeY), s * 0.02f)
        }
    }
    // Beak.
    val beak = Path().apply {
        moveTo(cx - r * 0.1f, eyeY + er * 0.55f)
        lineTo(cx + r * 0.1f, eyeY + er * 0.55f)
        lineTo(cx + dir * r * 0.02f, eyeY + er * 1.15f)
        close()
    }
    drawPath(beak, Color(0xFFFF8F00))

    // Ear cups in front.
    if (look.headphones) {
        for (sx in listOf(-1f, 1f)) {
            drawRoundRect(Color(0xFF263238), Offset(cx + sx * r * 1.0f - r * 0.15f, cy - r * 0.5f), Size(r * 0.3f, r * 0.56f), CornerRadius(r * 0.14f))
            drawRoundRect(Color(0xFFFF5E8A), Offset(cx + sx * r * 1.0f - r * 0.06f, cy - r * 0.36f), Size(r * 0.12f, r * 0.28f), CornerRadius(r * 0.06f))
        }
    }

    // Umbrella overhead (rain).
    if (look.umbrella) {
        val ux = cx - dir * r * 0.2f
        val uy = cy - r * 1.15f
        val ur = r * 0.8f
        drawArc(Brush.verticalGradient(listOf(Color(0xFF4FC3F7), Color(0xFF0288D1)), startY = uy - ur * 0.7f, endY = uy),
            180f, 180f, true, Offset(ux - ur, uy - ur * 0.7f), Size(ur * 2, ur * 1.4f))
        drawLine(Color(0xFF5D4037), Offset(ux, uy - ur * 0.7f), Offset(ux, uy + r * 0.05f), strokeWidth = s * 0.02f, cap = StrokeCap.Round)
    }
}

private fun lerpTo(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(a.red + (b.red - a.red) * k, a.green + (b.green - a.green) * k, a.blue + (b.blue - a.blue) * k, 1f)
}
