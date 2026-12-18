package com.andyread.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookAppearanceOverrideTest {

    private val baseGlobal = ReaderPreferences(
        theme = ReaderTheme.SEPIA,
        fontFamily = ReaderFontFamily.SERIF,
        fontSizeSp = 18f,
        lineHeightMultiplier = 1.55f,
        horizontalMarginDp = 20,
        paragraphSpacingDp = 14,
        textAlignment = ReaderTextAlignment.LEFT,
        warmthFilter = 0.20f,
        smartMarginCrop = false,
        volumeKeyNavigation = true
    )

    @Test
    fun `null or empty override inherits global defaults cleanly`() {
        assertEquals(baseGlobal, resolveEffectiveAppearance(baseGlobal, null))

        val emptyOverride = BookAppearanceOverride(bookId = "book-1")
        assertFalse(emptyOverride.hasAnyOverride)
        assertEquals(baseGlobal, resolveEffectiveAppearance(baseGlobal, emptyOverride))
    }

    @Test
    fun `partial per-book override coalesces only set properties while preserving global defaults`() {
        val override = BookAppearanceOverride(
            bookId = "textbook-pdf",
            themeName = ReaderTheme.OLED_BLACK.name,
            fontSizeSp = 24f,
            smartMarginCrop = true
        )
        assertTrue(override.hasAnyOverride)

        val effective = resolveEffectiveAppearance(baseGlobal, override)

        // Overridden properties
        assertEquals(ReaderTheme.OLED_BLACK, effective.theme)
        assertEquals(24f, effective.fontSizeSp, 0.01f)
        assertTrue(effective.smartMarginCrop)

        // Inherited global properties
        assertEquals(ReaderFontFamily.SERIF, effective.fontFamily)
        assertEquals(1.55f, effective.lineHeightMultiplier, 0.01f)
        assertEquals(20, effective.horizontalMarginDp)
        assertEquals(14, effective.paragraphSpacingDp)
        assertEquals(ReaderTextAlignment.LEFT, effective.textAlignment)
        assertEquals(0.20f, effective.warmthFilter, 0.01f)
        assertTrue(effective.volumeKeyNavigation)
    }

    @Test
    fun `updating global defaults affects non-overridden fields without clobbering explicit book overrides`() {
        val override = BookAppearanceOverride(
            bookId = "old-epub",
            horizontalMarginDp = 12f,
            textAlign = ReaderTextAlignment.JUSTIFY.name
        )

        val updatedGlobal = baseGlobal.copy(
            theme = ReaderTheme.DARK,
            fontSizeSp = 22f,
            horizontalMarginDp = 28,
            textAlignment = ReaderTextAlignment.LEFT
        )

        val effective = resolveEffectiveAppearance(updatedGlobal, override)

        // Global changes flow through to unset fields
        assertEquals(ReaderTheme.DARK, effective.theme)
        assertEquals(22f, effective.fontSizeSp, 0.01f)

        // Book overrides stay intact
        assertEquals(12, effective.horizontalMarginDp)
        assertEquals(ReaderTextAlignment.JUSTIFY, effective.textAlignment)
    }

    @Test
    fun `invalid enum names fall back safely to global defaults`() {
        val override = BookAppearanceOverride(
            bookId = "book-bad",
            themeName = "NON_EXISTENT_THEME",
            fontFamily = "UNKNOWN_FONT",
            textAlign = "CENTER_UNKNOWN",
            warmthIntensity = 0.99f // should clamp to 0.60f
        )

        val effective = resolveEffectiveAppearance(baseGlobal, override)
        assertEquals(baseGlobal.theme, effective.theme)
        assertEquals(baseGlobal.fontFamily, effective.fontFamily)
        assertEquals(baseGlobal.textAlignment, effective.textAlignment)
        assertEquals(0.60f, effective.warmthFilter, 0.001f)
    }
}
