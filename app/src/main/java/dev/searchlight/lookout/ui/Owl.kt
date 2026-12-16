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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.searchlight.lookout.data.OwlColorway

/** One colourway of the lighthouse-keeper owl. */
class OwlPal(
    val body: Color, val bodyDeep: Color, val bodyLight: Color,
    val belly: Color, val bellyShade: Color,
    val scarf: Color, val scarfDeep: Color,
    val band: Color, val emblem: Color,
    val metal: Color, val metalDark: Color,
)

object OwlPalette {
    val Face = Color(0xFFFBF4E6)
    val FaceShade = Color(0xFFEADFC8)
    val Iris = Color(0xFFB0702C)
    val IrisDeep = Color(0xFF5E3512)
    val Ink = Color(0xFF120C08)
    val Beak = Color(0xFFF0A92E)
    val BeakDeep = Color(0xFFC07A12)
    val Feet = Color(0xFFE99A2C)
    val Glow = Color(0xFFFFC24D)
    /** Kept for anything that wants "the owl's navy". */
    val Navy = Color(0xFF1B2A4A)

    fun of(c: OwlColorway): OwlPal = when (c) {
        OwlColorway.NAVY -> OwlPal(
            Color(0xFF1B2A4A), Color(0xFF111C33), Color(0xFF2E4372),
            Color(0xFFF6EBD2), Color(0xFFE3D2AE),
            Color(0xFFF0A13A), Color(0xFFC27A1C),
            Color(0xFFF3E6CB), Color(0xFFE0922A),
            Color(0xFFD4A84A), Color(0xFF7E5E22),
        )
        OwlColorway.FOREST -> OwlPal(
            Color(0xFF27613A), Color(0xFF173F25), Color(0xFF3B8352),
            Color(0xFFF6EBD2), Color(0xFFE3D2AE),
            Color(0xFFF1DFC8), Color(0xFFD6BFA0),
            Color(0xFFF3E6CB), Color(0xFF7FA88A),
            Color(0xFFB8653A), Color(0xFF6B341A),
        )
        OwlColorway.CHARCOAL -> OwlPal(
            Color(0xFF4A4E55), Color(0xFF2F3237), Color(0xFF686D75),
            Color(0xFFD9DCE1), Color(0xFFBCC1C8),
            Color(0xFFD5521F), Color(0xFFA23A12),
            Color(0xFFD5521F), Color(0xFFE9E4DA),
            Color(0xFF3A3530), Color(0xFF1C1915),
        )
        OwlColorway.PLUM -> OwlPal(
            Color(0xFF6A2C7A), Color(0xFF461B52), Color(0xFF8A4A9B),
            Color(0xFFF1E3EF), Color(0xFFDCC6DA),
            Color(0xFFD9A93A), Color(0xFFAB7F1C),
            Color(0xFFD9A93A), Color(0xFFE6B24A),
            Color(0xFFD9B04E), Color(0xFF7E5E22),
        )
    }
}

/** Lantern brightness for each state (before the first-tap flash and the alert glow are added). */
object OwlLight {
    const val SLEEPY = 0.08f
    const val IDLE = 0.30f
}

/**
 * The lighthouse-keeper owl: round body, keeper's cap with a lighthouse badge, big cream face
 * discs with brown eyes, a fringed knit scarf, a cream scalloped belly, little feet, and a brass
 * lantern held up in the wing facing the screen centre. Flat shapes with soft shading; fine
 * detail (knit ribs, belly scallops, feather layers) only when drawn large enough to see it.
 *
 * [light] 0..1 is the lantern: very dim asleep, dim at rest, bright with a soft halo when search
 * or the top six is open. [swing] (degrees) swings it while dragged; [breathe] (-1..1) is idle
 * breathing. With [JuiceLook.portrait] the owl is framed head-and-scarf in a round disc, and the
 * disc's rim carries the lantern light instead. Drawn entirely in code.
 */
fun DrawScope.drawOwl(look: JuiceLook, bob: Float, blink: Float, light: Float, lift: Float, swing: Float = 0f, breathe: Float = 0f) {
    val s = size.minDimension
    if (s < 4f) return // gradients throw on a zero radius
    val pal = OwlPalette.of(look.owlColors)
    if (look.portrait) { drawOwlPortrait(look, pal, bob, blink, light, breathe); return }
    drawOwlFigure(look, pal, s, bob, blink, light, lift, swing, breathe, withLantern = true)
}

private fun DrawScope.drawOwlPortrait(look: JuiceLook, pal: OwlPal, bob: Float, blink: Float, light: Float, breathe: Float) {
    val s = size.minDimension
    val c = Offset(size.width / 2, size.height / 2)
    val rad = s * 0.47f
    val lit = light.coerceIn(0f, 1f)
    val disc = Path().apply { addOval(Rect(c, rad)) }
    drawCircle(Brush.radialGradient(listOf(Color(0xFFF7F9FC), Color(0xFFDCE4EE)), center = c, radius = rad), rad, c)
    clipPath(disc) {
        // the figure, scaled up so head and scarf fill the disc
        val k = 1.32f
        val dir = if (look.facingLeft) -1f else 1f
        // head-and-scarf centre of the figure, mapped onto the disc centre
        translate(c.x - k * (s * 0.5f - dir * s * 0.1f), c.y - k * s * 0.44f) {
            scale(k, k, pivot = Offset.Zero) {
                drawOwlFigure(look, pal, s, bob, blink, light, 0f, 0f, breathe, withLantern = false)
            }
        }
        // warm inner glow along the rim when the lantern is up
        if (lit > 0.35f) drawCircle(
            Brush.radialGradient(0.78f to Color.Transparent, 1f to OwlPalette.Glow.copy(alpha = 0.55f * (lit - 0.35f) / 0.65f),
                center = c, radius = rad), rad, c,
        )
    }
    drawCircle(lerpTo(Color(0xFFC9D3DF), OwlPalette.Glow, lit), rad, c, style = Stroke(s * (0.02f + 0.02f * lit)))
}

private fun DrawScope.drawOwlFigure(
    look: JuiceLook, pal: OwlPal, s: Float, bob: Float, blink: Float, light: Float, lift: Float, swing: Float, breathe: Float,
    withLantern: Boolean,
) {
    val P = OwlPalette
    val detail = s * (if (look.portrait) 1.32f else 1f) >= 150f // enough pixels for knit/scallops
    val dir = if (look.facingLeft) -1f else 1f
    val sc = 1f + 0.06f * lift
    val cx = s * 0.5f - dir * s * 0.1f
    val cy = s * 0.58f + bob * s * 0.014f - lift * s * 0.03f
    val r = s * 0.27f * sc
    val bw = r * 1.05f * (1f + 0.02f * breathe)
    val bh = r * 1.14f * (1f - 0.012f * breathe)
    val lit = light.coerceIn(0f, 1f)
    val bodyRect = Rect(cx - bw, cy - bh, cx + bw, cy + bh)
    val bodyPath = Path().apply { addOval(bodyRect) }

    // ---- lantern geometry (held up by the inward wing)
    val hand = Offset(cx + dir * bw * 1.22f, cy - bh * 0.12f)
    val lw = r * 0.5f
    val lh = r * 0.82f
    val ringH = r * 0.16f
    val lanternC = Offset(hand.x, hand.y + ringH + lh * 0.5f)

    if (withLantern && lit > 0.5f) {
        val k = (lit - 0.5f) / 0.5f
        val room = minOf(lanternC.x, size.width - lanternC.x, lanternC.y, size.height - lanternC.y)
        val halo = minOf(r * (0.8f + 0.5f * k), room).coerceAtLeast(lw * 0.8f)
        drawCircle(
            Brush.radialGradient(listOf(P.Glow.copy(alpha = 0.6f * k), P.Glow.copy(alpha = 0.2f * k), Color.Transparent), center = lanternC, radius = halo),
            halo, lanternC,
        )
    }

    // ---- feet
    for (sx in listOf(-1f, 1f)) {
        val fx = cx + sx * bw * 0.36f
        val fy = cy + bh * 0.96f
        for (t in -1..1) drawOval(P.Feet, Offset(fx + t * r * 0.11f - r * 0.07f, fy - r * 0.02f), Size(r * 0.14f, r * 0.17f))
    }

    // ---- ear tufts (peek out from under the cap)
    for (sx in listOf(-1f, 1f)) {
        val tuft = Path().apply {
            moveTo(cx + sx * bw * 0.48f, cy - bh * 0.78f)
            quadraticTo(cx + sx * bw * 0.86f, cy - bh * 0.98f, cx + sx * bw * 1.0f, cy - bh * 1.04f)
            quadraticTo(cx + sx * bw * 0.98f, cy - bh * 0.74f, cx + sx * bw * 0.86f, cy - bh * 0.5f)
            close()
        }
        drawPath(tuft, pal.body)
    }

    if (look.headphones) {
        drawArc(Color(0xFF263238), 195f, 150f, false, Offset(cx - bw * 1.04f, cy - bh * 1.12f), Size(bw * 2.08f, bh * 1.6f),
            style = Stroke(s * 0.04f, cap = StrokeCap.Round))
    }

    // ---- body
    drawOval(
        Brush.radialGradient(listOf(pal.bodyLight, pal.body, pal.bodyDeep), center = Offset(cx - bw * 0.3f, cy - bh * 0.5f), radius = r * 1.9f),
        bodyRect.topLeft, bodyRect.size,
    )
    drawOval(pal.bodyLight.copy(alpha = 0.6f), bodyRect.topLeft, bodyRect.size, style = Stroke(s * 0.01f))
    if (withLantern && lit > 0.05f) clipPath(bodyPath) {
        drawCircle(Brush.radialGradient(listOf(P.Glow.copy(alpha = 0.22f * lit), Color.Transparent), center = lanternC, radius = r * 1.3f), r * 1.3f, lanternC)
    }

    // ---- belly: cream, scalloped when large
    val belly = Rect(cx - bw * 0.66f, cy + bh * 0.02f, cx + bw * 0.66f, cy + bh * 0.98f)
    clipPath(bodyPath) {
        drawOval(Brush.verticalGradient(listOf(pal.belly, pal.bellyShade), startY = belly.top, endY = belly.bottom), belly.topLeft, belly.size)
        if (detail) {
            val rowH = bh * 0.15f
            var row = 0
            var y = belly.top + bh * 0.3f
            while (y < belly.bottom - rowH * 0.4f) {
                val off = if (row % 2 == 0) 0f else bw * 0.1f
                var x = belly.left + bw * 0.08f + off
                while (x < belly.right - bw * 0.1f) {
                    drawArc(pal.bellyShade, 20f, 140f, false, Offset(x, y - rowH * 0.5f), Size(bw * 0.2f, rowH),
                        style = Stroke(s * 0.007f, cap = StrokeCap.Round))
                    x += bw * 0.2f
                }
                y += rowH; row++
            }
        }
    }

    // ---- outer wing, folded at the side
    val ow = Path().apply {
        val x0 = cx - dir * bw * 0.86f
        moveTo(x0, cy - bh * 0.08f)
        quadraticTo(cx - dir * bw * 1.2f, cy + bh * 0.3f, cx - dir * bw * 0.92f, cy + bh * 0.82f)
        quadraticTo(cx - dir * bw * 0.6f, cy + bh * 0.5f, x0, cy - bh * 0.08f)
        close()
    }
    drawPath(ow, pal.bodyDeep)

    // ---- face discs, eyes, lids, brows
    val eyeY = cy - bh * 0.38f
    val eyeDx = bw * 0.42f
    val dx = bw * 0.5f
    val dy = bh * 0.40f
    for (sx in listOf(-1f, 1f)) {
        val c = Offset(cx + sx * eyeDx, eyeY)
        drawOval(Brush.radialGradient(listOf(P.Face, P.FaceShade), center = c, radius = dx * 1.2f), Offset(c.x - dx, c.y - dy), Size(dx * 2, dy * 2))
    }
    val er = minOf(dx, dy) * 0.62f
    for (sx in listOf(-1f, 1f)) {
        val c = Offset(cx + sx * eyeDx + dir * er * 0.08f, eyeY + er * 0.05f)
        drawCircle(Brush.radialGradient(listOf(lerpTo(P.Iris, Color(0xFFE0A04C), lit * 0.6f), P.IrisDeep), center = Offset(c.x, c.y + er * 0.3f), radius = er), er, c)
        drawCircle(P.Ink, er * 0.68f, c)
        drawCircle(Color.White, er * 0.26f, Offset(c.x + er * 0.25f, c.y - er * 0.28f))
        drawCircle(Color.White.copy(alpha = 0.85f), er * 0.11f, Offset(c.x - er * 0.25f, c.y + er * 0.25f))
        val lid = if (look.sleepy) maxOf(0.55f, blink) else blink
        if (lid > 0.02f) {
            val disc = Rect(Offset(cx + sx * eyeDx - dx, eyeY - dy), Size(dx * 2, dy * 2))
            clipPath(Path().apply { addOval(disc) }) {
                drawRect(pal.body, Offset(disc.left, disc.top), Size(disc.width, disc.height * lid))
            }
            val ly = disc.top + disc.height * lid
            drawLine(pal.bodyDeep, Offset(c.x - er * 1.2f, ly), Offset(c.x + er * 1.2f, ly), s * 0.014f, StrokeCap.Round)
        }
    }
    if (look.sunglasses && !look.sleepy) {
        for (sx in listOf(-1f, 1f)) {
            val c = Offset(cx + sx * eyeDx, eyeY)
            drawCircle(Brush.verticalGradient(listOf(Color(0xFF3A3A3A), Color(0xFF0E0E0E)), startY = c.y - er, endY = c.y + er), er * 1.25f, c)
            drawLine(Color.White.copy(alpha = 0.35f), Offset(c.x - er * 0.6f, c.y - er * 0.45f), Offset(c.x - er * 0.15f, c.y - er * 0.7f), s * 0.012f, StrokeCap.Round)
        }
        drawLine(Color(0xFF0E0E0E), Offset(cx - eyeDx + er * 1.2f, eyeY), Offset(cx + eyeDx - er * 1.2f, eyeY), s * 0.018f)
    }

    // ---- beak
    val beakTop = eyeY + dy * 0.45f
    val beak = Path().apply {
        moveTo(cx - r * 0.12f, beakTop)
        quadraticTo(cx, beakTop - r * 0.05f, cx + r * 0.12f, beakTop)
        lineTo(cx + dir * r * 0.015f, beakTop + r * 0.22f)
        close()
    }
    drawPath(beak, Brush.verticalGradient(listOf(P.Beak, P.BeakDeep), startY = beakTop, endY = beakTop + r * 0.22f))

    // ---- knit scarf: wrap around the neck (below the face discs) + a short fringed tail
    //      drooping on the outer side, away from the lantern
    val scarfTop = cy + bh * 0.06f
    val scarfH = bh * 0.24f
    val wrap = Rect(cx - bw * 1.04f, scarfTop, cx + bw * 1.04f, scarfTop + scarfH)
    drawRoundRect(Brush.verticalGradient(listOf(pal.scarf, pal.scarfDeep), startY = wrap.top, endY = wrap.bottom),
        wrap.topLeft, wrap.size, CornerRadius(scarfH * 0.5f))
    if (detail) {
        var x = wrap.left + scarfH * 0.4f
        while (x < wrap.right - scarfH * 0.3f) {
            drawLine(pal.scarfDeep.copy(alpha = 0.5f), Offset(x, wrap.top + scarfH * 0.2f), Offset(x, wrap.bottom - scarfH * 0.2f), s * 0.006f)
            x += scarfH * 0.32f
        }
    }
    val knot = Offset(cx - dir * bw * 0.62f, scarfTop + scarfH * 0.6f)
    val tailLen = bh * 0.5f
    val tailW = scarfH * 0.62f
    withTransform({ rotate(dir * 22f, knot) }) {
        drawRoundRect(Brush.verticalGradient(listOf(pal.scarf, pal.scarfDeep), startY = knot.y, endY = knot.y + tailLen),
            Offset(knot.x - tailW / 2, knot.y), Size(tailW, tailLen), CornerRadius(tailW * 0.3f))
        if (detail) drawLine(pal.scarfDeep.copy(alpha = 0.5f), Offset(knot.x, knot.y + tailLen * 0.15f), Offset(knot.x, knot.y + tailLen * 0.85f), s * 0.006f)
        for (k in 0..3) {
            val x = knot.x - tailW / 2 + tailW * (0.15f + 0.233f * k)
            drawLine(pal.scarfDeep, Offset(x, knot.y + tailLen), Offset(x, knot.y + tailLen + r * 0.1f), s * 0.011f, StrokeCap.Round)
        }
    }
    drawCircle(pal.scarfDeep, scarfH * 0.34f, knot)

    // ---- headgear: keeper's cap by default; sou'wester in rain, knit beanie in the cold
    val headTop = cy - bh * 0.98f
    when {
        look.umbrella -> {
            val crown = Path().apply {
                moveTo(cx - bw * 0.7f, headTop + bh * 0.2f)
                quadraticTo(cx - bw * 0.62f, headTop - r * 0.36f, cx, headTop - r * 0.38f)
                quadraticTo(cx + bw * 0.62f, headTop - r * 0.36f, cx + bw * 0.7f, headTop + bh * 0.2f)
                close()
            }
            drawPath(crown, Brush.verticalGradient(listOf(Color(0xFFFFC93C), Color(0xFFE3A21A)), startY = headTop - r * 0.38f, endY = headTop + bh * 0.2f))
            drawOval(Color(0xFFC98A10), Offset(cx - bw * 1.08f, headTop + bh * 0.1f), Size(bw * 2.16f, r * 0.3f))
            drawOval(Color(0xFFFFC93C), Offset(cx - bw * 1.02f, headTop + bh * 0.08f), Size(bw * 2.04f, r * 0.2f))
        }
        look.scarf -> {
            drawArc(pal.scarf, 180f, 180f, true, Offset(cx - bw * 0.72f, headTop - r * 0.2f), Size(bw * 1.44f, r * 0.8f))
            drawRoundRect(pal.belly, Offset(cx - bw * 0.76f, headTop + r * 0.1f), Size(bw * 1.52f, r * 0.18f), CornerRadius(r * 0.08f))
            drawCircle(pal.belly, r * 0.13f, Offset(cx, headTop - r * 0.2f))
        }
        else -> withTransform({ rotate(dir * 5f, Offset(cx, headTop)) }) {
            val capW = bw * 1.36f
            val crownTop = headTop - r * 0.42f
            val crown = Path().apply {
                moveTo(cx - capW / 2, headTop + r * 0.12f)
                quadraticTo(cx - capW * 0.56f, crownTop, cx, crownTop)
                quadraticTo(cx + capW * 0.56f, crownTop, cx + capW / 2, headTop + r * 0.12f)
                close()
            }
            drawPath(crown, Brush.verticalGradient(listOf(pal.bodyLight, pal.body), startY = crownTop, endY = headTop))
            drawRoundRect(pal.band, Offset(cx - capW * 0.5f, headTop - r * 0.02f), Size(capW, r * 0.16f), CornerRadius(r * 0.06f))
            // visor
            drawOval(pal.bodyDeep, Offset(cx - capW * 0.44f + dir * r * 0.06f, headTop + r * 0.08f), Size(capW * 0.88f, r * 0.17f))
            // lighthouse badge
            val bx = cx
            val by = crownTop + r * 0.12f
            val bhgt = r * 0.24f
            val tower = Path().apply {
                moveTo(bx - r * 0.05f, by + bhgt); lineTo(bx - r * 0.03f, by + r * 0.06f)
                lineTo(bx + r * 0.03f, by + r * 0.06f); lineTo(bx + r * 0.05f, by + bhgt); close()
            }
            drawPath(tower, pal.emblem)
            drawRect(pal.emblem, Offset(bx - r * 0.04f, by), Size(r * 0.08f, r * 0.05f))
            drawCircle(P.Glow.copy(alpha = 0.6f + 0.4f * lit), r * 0.022f, Offset(bx, by + r * 0.025f))
            if (detail) for (t in listOf(-1f, 1f)) drawLine(pal.emblem.copy(alpha = 0.7f), Offset(bx + t * r * 0.07f, by + r * 0.02f),
                Offset(bx + t * r * 0.13f, by - r * 0.01f), s * 0.005f)
        }
    }

    if (look.headphones) {
        for (sx in listOf(-1f, 1f)) {
            drawRoundRect(Color(0xFF263238), Offset(cx + sx * bw * 0.98f - r * 0.14f, cy - bh * 0.62f), Size(r * 0.28f, r * 0.5f), CornerRadius(r * 0.13f))
            drawRoundRect(pal.scarf, Offset(cx + sx * bw * 0.98f - r * 0.05f, cy - bh * 0.5f), Size(r * 0.1f, r * 0.26f), CornerRadius(r * 0.05f))
        }
    }

    if (!withLantern) return

    // ---- lantern, hanging from the raised wing, swinging when dragged
    withTransform({ rotate(swing, hand) }) {
        drawCircle(pal.metalDark, ringH * 0.5f, Offset(hand.x, hand.y + ringH * 0.45f), style = Stroke(s * 0.012f))
        val top = lanternC.y - lh * 0.5f
        val dome = Path().apply {
            moveTo(lanternC.x - lw * 0.55f, top + lh * 0.2f)
            quadraticTo(lanternC.x - lw * 0.4f, top, lanternC.x, top)
            quadraticTo(lanternC.x + lw * 0.4f, top, lanternC.x + lw * 0.55f, top + lh * 0.2f)
            close()
        }
        drawPath(dome, Brush.verticalGradient(listOf(lerpTo(pal.metal, Color.White, 0.25f), pal.metal), startY = top, endY = top + lh * 0.2f))
        val gTop = top + lh * 0.2f
        val gH = lh * 0.6f
        val glass = Rect(lanternC.x - lw * 0.42f, gTop, lanternC.x + lw * 0.42f, gTop + gH)
        drawRoundRect(
            Brush.verticalGradient(listOf(lerpTo(Color(0xFF4A3A20), Color(0xFFFFF4D6), lit), lerpTo(Color(0xFF33270F), P.Glow, lit)),
                startY = glass.top, endY = glass.bottom),
            glass.topLeft, glass.size, CornerRadius(lw * 0.12f),
        )
        drawOval(lerpTo(Color(0xFF8A6A30), Color.White, lit), Offset(lanternC.x - lw * 0.1f, gTop + gH * 0.3f), Size(lw * 0.2f, gH * 0.42f))
        for (t in listOf(-1f, 0f, 1f)) {
            val x = lanternC.x + t * lw * 0.42f
            drawLine(pal.metalDark, Offset(x, glass.top), Offset(x, glass.bottom), s * (if (t == 0f) 0.006f else 0.012f))
        }
        drawRoundRect(pal.metal, Offset(lanternC.x - lw * 0.55f, glass.bottom), Size(lw * 1.1f, lh * 0.16f), CornerRadius(lh * 0.05f))
        drawLine(pal.metalDark, Offset(lanternC.x - lw * 0.55f, glass.bottom), Offset(lanternC.x + lw * 0.55f, glass.bottom), s * 0.008f)
    }

    // ---- raised inward wing, over the lantern ring so the owl visibly holds it
    val wing = Path().apply {
        moveTo(cx + dir * bw * 0.72f, cy + bh * 0.4f)
        quadraticTo(cx + dir * bw * 1.12f, cy + bh * 0.2f, hand.x + dir * r * 0.1f, hand.y + r * 0.04f)
        quadraticTo(hand.x + dir * r * 0.02f, hand.y - r * 0.2f, hand.x - dir * r * 0.18f, hand.y - r * 0.1f)
        quadraticTo(cx + dir * bw * 0.9f, cy - bh * 0.1f, cx + dir * bw * 0.7f, cy - bh * 0.02f)
        close()
    }
    drawPath(wing, Brush.radialGradient(listOf(pal.body, pal.bodyDeep), center = hand, radius = r))
}

private fun lerpTo(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(a.red + (b.red - a.red) * k, a.green + (b.green - a.green) * k, a.blue + (b.blue - a.blue) * k, 1f)
}
