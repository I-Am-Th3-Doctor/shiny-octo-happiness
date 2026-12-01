package io.github.iamth3doctor.ashen

/**
 * Which part of the portrait is on screen: [offsetX], [offsetY] and [scaleX], [scaleY] map screen
 * uv (0..1) to image uv (image = offset + screen * scale).
 */
data class Crop(val offsetX: Float, val offsetY: Float, val scaleX: Float, val scaleY: Float) {
    /** Image uv -> screen uv. */
    fun toScreenX(u: Float) = (u - offsetX) / scaleX
    fun toScreenY(v: Float) = (v - offsetY) / scaleY
    fun containsImage(u: Float, v: Float, pad: Float = 0f): Boolean {
        val x = toScreenX(u)
        val y = toScreenY(v)
        return x > -pad && x < 1f + pad && y > -pad && y < 1f + pad
    }
}

object Cover {
    /**
     * "Cover" fit: the portrait fills the whole screen, uniformly scaled (never stretched), cropped on
     * whichever axis overflows. The crop is centred on the focus point (the face) where the image
     * allows. [margin] zooms in a touch further so parallax shifts of up to margin/2 of the screen
     * in any direction never reveal the image's edge.
     */
    fun compute(
        screenW: Int, screenH: Int, imageW: Int, imageH: Int,
        focusX: Float, focusY: Float, margin: Float,
    ): Crop {
        val sw = screenW.coerceAtLeast(1).toFloat()
        val sh = screenH.coerceAtLeast(1).toFloat()
        val screenAspect = sw / sh
        val imageAspect = imageW.toFloat() / imageH
        // Fraction of the image visible on each axis before the parallax margin.
        var sx: Float
        var sy: Float
        if (screenAspect > imageAspect) {
            sx = 1f
            sy = imageAspect / screenAspect
        } else {
            sx = screenAspect / imageAspect
            sy = 1f
        }
        val zoom = 1f / (1f + margin.coerceAtLeast(0f))
        sx *= zoom
        sy *= zoom
        // Keep half the margin free on each side for the parallax displacement.
        val padX = sx * margin / 2f
        val padY = sy * margin / 2f
        val ox = (focusX - sx / 2f).coerceIn(padX, (1f - sx - padX).coerceAtLeast(padX))
        val oy = (focusY - sy / 2f).coerceIn(padY, (1f - sy - padY).coerceAtLeast(padY))
        return Crop(ox, oy, sx, sy)
    }
}
