package io.github.iamth3doctor.drift

import kotlin.math.max

/**
 * Which part of the video is on screen: videoUv = offset + screenUv * scale (both axes 0..1, y down).
 * Always a uniform "cover" fit — the video fills the view and is cropped, never stretched.
 */
data class CropWindow(val scaleX: Float, val scaleY: Float, val offX: Float, val offY: Float)

object Crop {
    /** Extra zoom so there is always a little slack to pan into, even when aspects match exactly. */
    const val OVERSCAN = 1.08f

    /**
     * @param shiftX horizontal pan in video-width units (e.g. 0.03 = 3% of the video); clamped to the slack.
     * @param shiftY vertical pan in video-height units; clamped to the slack.
     */
    fun cover(
        viewW: Int, viewH: Int, videoW: Int, videoH: Int,
        shiftX: Float = 0f, shiftY: Float = 0f, overscan: Float = OVERSCAN,
    ): CropWindow {
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return CropWindow(1f, 1f, 0f, 0f)
        // Pixels on screen per video pixel; the same on both axes, so no stretching.
        val s = max(viewW.toFloat() / videoW, viewH.toFloat() / videoH) * overscan
        val fx = (viewW / (videoW * s)).coerceAtMost(1f)
        val fy = (viewH / (videoH * s)).coerceAtMost(1f)
        val sx = (1f - fx) / 2f
        val sy = (1f - fy) / 2f
        return CropWindow(fx, fy, sx + shiftX.coerceIn(-sx, sx), sy + shiftY.coerceIn(-sy, sy))
    }
}
