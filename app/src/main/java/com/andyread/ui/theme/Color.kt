package com.andyread.ui.theme

import androidx.compose.ui.graphics.Color
import com.andyread.domain.model.ReaderTheme

// Editorial Light Palette (Warm Paper + Deep Ink + Literary Navy)
val PaperBackground = Color(0xFFF8F6F1)
val PaperSurface = Color(0xFFFFFEFB)
val PaperSurfaceVariant = Color(0xFFEDE8DF)
val InkPrimary = Color(0xFF1D1B18)
val InkSecondary = Color(0xFF5D574F)

val LiteraryNavy = Color(0xFF234B7A)
val LiteraryNavyContainer = Color(0xFFD6E4F7)
val OnLiteraryNavyContainer = Color(0xFF0B2545)

val WarmAmber = Color(0xFF9A5B13)
val WarmAmberContainer = Color(0xFFFCE7C8)
val OnWarmAmberContainer = Color(0xFF3E2200)

// Low-Glare Night Reading Dark Palette (No harsh pure white text)
val NightBackground = Color(0xFF111317)
val NightSurface = Color(0xFF191C22)
val NightSurfaceVariant = Color(0xFF252A33)
val NightInkPrimary = Color(0xFFE7E2D8)
val NightInkSecondary = Color(0xFFA8A297)

val NightAccent = Color(0xFF8BB8F2)
val NightAccentContainer = Color(0xFF1B3556)
val OnNightAccentContainer = Color(0xFFD8E8FF)

val NightAmber = Color(0xFFE8B474)
val NightAmberContainer = Color(0xFF4B3010)
val OnNightAmberContainer = Color(0xFFFCE7C8)

// Format Badges
val EpubBadgeLightBg = Color(0xFFE0ECF8)
val EpubBadgeLightFg = Color(0xFF1A4B7C)
val EpubBadgeDarkBg = Color(0xFF1C3654)
val EpubBadgeDarkFg = Color(0xFFA9CCF5)

val PdfBadgeLightBg = Color(0xFFFCE5E1)
val PdfBadgeLightFg = Color(0xFF9E2A2B)
val PdfBadgeDarkBg = Color(0xFF4B1E20)
val PdfBadgeDarkFg = Color(0xFFF6ABA5)

data class ReaderSurfacePalette(
    val background: Color,
    val content: Color,
    val secondaryContent: Color,
    val chromeBackground: Color,
    val accent: Color,
    val isDark: Boolean
)

fun ReaderTheme.toSurfacePalette(): ReaderSurfacePalette = when (this) {
    ReaderTheme.LIGHT -> ReaderSurfacePalette(
        background = Color(0xFFFAFAFA),
        content = Color(0xFF1A1A1A),
        secondaryContent = Color(0xFF5E5E5E),
        chromeBackground = Color(0xF7F2F2F2),
        accent = LiteraryNavy,
        isDark = false
    )
    ReaderTheme.SEPIA -> ReaderSurfacePalette(
        background = Color(0xFFF4ECD8),
        content = Color(0xFF2C221E),
        secondaryContent = Color(0xFF6B5B51),
        chromeBackground = Color(0xF7EBE0C6),
        accent = Color(0xFF7C4D1E),
        isDark = false
    )
    ReaderTheme.DARK -> ReaderSurfacePalette(
        background = Color(0xFF1E2229),
        content = Color(0xFFD8DEE9),
        secondaryContent = Color(0xFF96A0B2),
        chromeBackground = Color(0xF7252A33),
        accent = Color(0xFF88C0D0),
        isDark = true
    )
    ReaderTheme.OLED_BLACK -> ReaderSurfacePalette(
        background = Color(0xFF000000),
        content = Color(0xFFC8C8C8),
        secondaryContent = Color(0xFF858585),
        chromeBackground = Color(0xF70D0E11),
        accent = Color(0xFF8BB8F2),
        isDark = true
    )
}
