package com.andyread.engine.pdf

import com.andyread.domain.model.ReaderTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfColorMatrixFactoryTest {

    @Test
    fun `crisp paper returns null pass-through filter`() {
        assertNull(PdfColorMatrixFactory.createMatrixValues(ReaderTheme.LIGHT))
    }

    @Test
    fun `twilight slate maps white paper to #1E2229 and black text to #D8DEE9 while preserving hues`() {
        val matrix = PdfColorMatrixFactory.createMatrixValues(ReaderTheme.DARK)
        assertNotNull(matrix)
        matrix!!

        // White paper -> #1E2229 (30, 34, 41)
        val (wr, wg, wb) = PdfColorMatrixFactory.applyMatrix(matrix, 255f, 255f, 255f)
        assertEquals(30f, wr, 0.5f)
        assertEquals(34f, wg, 0.5f)
        assertEquals(41f, wb, 0.5f)

        // Black text -> #D8DEE9 (216, 222, 233)
        val (kr, kg, kb) = PdfColorMatrixFactory.applyMatrix(matrix, 0f, 0f, 0f)
        assertEquals(216f, kr, 0.5f)
        assertEquals(222f, kg, 0.5f)
        assertEquals(233f, kb, 0.5f)

        // Pure Red stays dominantly Red (NOT cyan!)
        val (rr, rg, rb) = PdfColorMatrixFactory.applyMatrix(matrix, 255f, 0f, 0f)
        assertTrue("Expected red channel ($rr) > green ($rg) and blue ($rb)", rr > rg + 40f && rr > rb + 40f)

        // Pure Green stays dominantly Green (NOT magenta!)
        val (gr, gg, gb) = PdfColorMatrixFactory.applyMatrix(matrix, 0f, 255f, 0f)
        assertTrue("Expected green channel ($gg) > red ($gr) and blue ($gb)", gg > gr + 40f && gg > gb + 40f)

        // Pure Blue stays dominantly Blue (NOT orange/yellow!)
        val (br, bg, bb) = PdfColorMatrixFactory.applyMatrix(matrix, 0f, 0f, 255f)
        assertTrue("Expected blue channel ($bb) > red ($br) and green ($bg)", bb > br + 25f && bb > bg + 25f)
    }

    @Test
    fun `oled midnight maps white paper to true #000000 and black text to #C8C8C8 while preserving hues`() {
        val matrix = PdfColorMatrixFactory.createMatrixValues(ReaderTheme.OLED_BLACK)
        assertNotNull(matrix)
        matrix!!

        // White paper -> #000000 (0, 0, 0) for zero OLED backlight bleed
        val (wr, wg, wb) = PdfColorMatrixFactory.applyMatrix(matrix, 255f, 255f, 255f)
        assertEquals(0f, wr, 0.5f)
        assertEquals(0f, wg, 0.5f)
        assertEquals(0f, wb, 0.5f)

        // Black text -> #C8C8C8 (200, 200, 200)
        val (kr, kg, kb) = PdfColorMatrixFactory.applyMatrix(matrix, 0f, 0f, 0f)
        assertEquals(200f, kr, 0.5f)
        assertEquals(200f, kg, 0.5f)
        assertEquals(200f, kb, 0.5f)

        // Pure Red stays Red
        val (rr, rg, rb) = PdfColorMatrixFactory.applyMatrix(matrix, 255f, 0f, 0f)
        assertTrue(rr > rg + 40f && rr > rb + 40f)
    }

    @Test
    fun `warm sepia remaps white paper to #F4ECD8 and black ink to #2C221E`() {
        val matrix = PdfColorMatrixFactory.createMatrixValues(ReaderTheme.SEPIA)
        assertNotNull(matrix)
        matrix!!

        val (wr, wg, wb) = PdfColorMatrixFactory.applyMatrix(matrix, 255f, 255f, 255f)
        assertEquals(244f, wr, 0.5f)
        assertEquals(236f, wg, 0.5f)
        assertEquals(216f, wb, 0.5f)

        val (kr, kg, kb) = PdfColorMatrixFactory.applyMatrix(matrix, 0f, 0f, 0f)
        assertEquals(44f, kr, 0.5f)
        assertEquals(34f, kg, 0.5f)
        assertEquals(30f, kb, 0.5f)
    }
}
