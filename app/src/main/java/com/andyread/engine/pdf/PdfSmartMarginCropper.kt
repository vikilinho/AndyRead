package com.andyread.engine.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Normalized bounding box (`0f..1f` in page coordinates) representing the non-white content area
 * of a PDF page for Smart Margin Crop.
 */
data class PdfCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val widthFraction: Float get() = (right - left).coerceIn(0.05f, 1f)
    val heightFraction: Float get() = (bottom - top).coerceIn(0.05f, 1f)
    val isFullPage: Boolean
        get() = left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f

    companion object {
        val FULL = PdfCropRect(0f, 0f, 1f, 1f)
    }
}

/**
 * Detects non-white content bounds on a PDF page using a fast low-resolution probe bitmap
 * so excessive outer margins can be cropped cleanly without allocating extra full-res bitmaps.
 */
object PdfSmartMarginCropper {

    private const val PROBE_WIDTH_PX = 160
    private const val DEFAULT_WHITE_THRESHOLD = 244

    fun detectForPage(page: PdfRenderer.Page): PdfCropRect {
        val pageWidth = max(page.width, 1)
        val pageHeight = max(page.height, 1)
        val scale = PROBE_WIDTH_PX.toFloat() / pageWidth.toFloat()
        val probeW = PROBE_WIDTH_PX
        val probeH = max((pageHeight * scale).roundToInt(), 1).coerceAtMost(480)

        val probeBitmap = Bitmap.createBitmap(probeW, probeH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(probeBitmap)
            canvas.drawColor(Color.WHITE)
            page.render(probeBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val pixels = IntArray(probeW * probeH)
            probeBitmap.getPixels(pixels, 0, probeW, 0, 0, probeW, probeH)
            return detectContentBounds(pixels = pixels, width = probeW, height = probeH)
        } finally {
            probeBitmap.recycle()
        }
    }

    /**
     * Pure pixel-array content bounding box detector (JVM unit-testable).
     */
    fun detectContentBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        whiteThreshold: Int = DEFAULT_WHITE_THRESHOLD,
        paddingFractionX: Float = 0.025f,
        paddingFractionY: Float = 0.02f
    ): PdfCropRect {
        if (width <= 0 || height <= 0 || pixels.size < width * height) {
            return PdfCropRect.FULL
        }

        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val pixel = pixels[rowOffset + x]
                val alpha = (pixel ushr 24) and 0xFF
                if (alpha < 16) continue
                val r = (pixel ushr 16) and 0xFF
                val g = (pixel ushr 8) and 0xFF
                val b = pixel and 0xFF

                if (r < whiteThreshold || g < whiteThreshold || b < whiteThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        // Page is blank/all-white
        if (maxX < minX || maxY < minY) {
            return PdfCropRect.FULL
        }

        val rawLeft = minX.toFloat() / width.toFloat()
        val rawRight = (maxX + 1).toFloat() / width.toFloat()
        val rawTop = minY.toFloat() / height.toFloat()
        val rawBottom = (maxY + 1).toFloat() / height.toFloat()

        // Guard against pages that only have a tiny lone page number or decorative dot
        val rawW = rawRight - rawLeft
        val rawH = rawBottom - rawTop
        if (rawW < 0.14f && rawH < 0.10f) {
            return PdfCropRect.FULL
        }

        val paddedLeft = max(0f, rawLeft - paddingFractionX)
        val paddedRight = min(1f, rawRight + paddingFractionX)
        val paddedTop = max(0f, rawTop - paddingFractionY)
        val paddedBottom = min(1f, rawBottom + paddingFractionY)

        // Skip negligible crops (< 3% total margin removed horizontally and vertically)
        val trimmedX = paddedLeft + (1f - paddedRight)
        val trimmedY = paddedTop + (1f - paddedBottom)
        if (trimmedX < 0.03f && trimmedY < 0.03f) {
            return PdfCropRect.FULL
        }

        return PdfCropRect(
            left = paddedLeft,
            top = paddedTop,
            right = paddedRight,
            bottom = paddedBottom
        )
    }
}
