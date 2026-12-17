package com.andyread.engine.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSmartMarginCropperTest {

    @Test
    fun `detectContentBounds tightly crops wide white margins with breathing padding`() {
        val width = 100
        val height = 100
        val white = 0xFFFFFFFF.toInt()
        val darkText = 0xFF1A1A1A.toInt()
        val pixels = IntArray(width * height) { white }

        // Paint content box spanning x=[20..79], y=[15..84]
        for (y in 15..84) {
            for (x in 20..79) {
                pixels[y * width + x] = darkText
            }
        }

        val crop = PdfSmartMarginCropper.detectContentBounds(
            pixels = pixels,
            width = width,
            height = height
        )

        assertFalse(crop.isFullPage)
        assertEquals(0.175f, crop.left, 0.01f)
        assertEquals(0.825f, crop.right, 0.01f)
        assertEquals(0.13f, crop.top, 0.01f)
        assertEquals(0.87f, crop.bottom, 0.01f)
    }

    @Test
    fun `detectContentBounds returns FULL for blank white page`() {
        val pixels = IntArray(60 * 80) { 0xFFFFFFFF.toInt() }
        val crop = PdfSmartMarginCropper.detectContentBounds(pixels, 60, 80)
        assertTrue(crop.isFullPage)
    }

    @Test
    fun `detectContentBounds returns FULL for full-bleed page`() {
        val pixels = IntArray(60 * 80) { 0xFF222222.toInt() }
        val crop = PdfSmartMarginCropper.detectContentBounds(pixels, 60, 80)
        assertTrue(crop.isFullPage)
    }
}
