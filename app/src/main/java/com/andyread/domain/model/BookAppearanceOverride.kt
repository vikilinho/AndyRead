package com.andyread.domain.model

import kotlin.math.roundToInt

enum class AppearanceEditScope(val displayLabel: String) {
    THIS_BOOK("This Book"),
    ALL_BOOKS("All Books (Default)")
}

/**
 * Per-book appearance overrides stored in Room. Any `null` property seamlessly inherits
 * the user's global default from Proto DataStore.
 */
data class BookAppearanceOverride(
    val bookId: String,
    val themeName: String? = null,
    val fontFamily: String? = null,
    val fontSizeSp: Float? = null,
    val lineHeight: Float? = null,
    val paragraphSpacingDp: Float? = null,
    val horizontalMarginDp: Float? = null,
    val textAlign: String? = null,
    val warmthIntensity: Float? = null,
    val smartMarginCrop: Boolean? = null
) {
    val hasAnyOverride: Boolean
        get() = themeName != null ||
            fontFamily != null ||
            fontSizeSp != null ||
            lineHeight != null ||
            paragraphSpacingDp != null ||
            horizontalMarginDp != null ||
            textAlign != null ||
            warmthIntensity != null ||
            smartMarginCrop != null
}

/**
 * Resolves the effective reading appearance by null-coalescing any active per-book override
 * on top of the global Proto DataStore defaults.
 */
fun resolveEffectiveAppearance(
    global: ReaderPreferences,
    override: BookAppearanceOverride?
): ReaderPreferences {
    if (override == null || !override.hasAnyOverride) return global

    val resolvedTheme = override.themeName
        ?.let { name -> runCatching { ReaderTheme.valueOf(name) }.getOrNull() }
        ?: global.theme

    val resolvedFontFamily = override.fontFamily
        ?.let { name -> runCatching { ReaderFontFamily.valueOf(name) }.getOrNull() }
        ?: global.fontFamily

    val resolvedTextAlign = override.textAlign
        ?.let { name -> runCatching { ReaderTextAlignment.valueOf(name) }.getOrNull() }
        ?: global.textAlignment

    return global.copy(
        theme = resolvedTheme,
        fontFamily = resolvedFontFamily,
        fontSizeSp = override.fontSizeSp?.coerceIn(14f, 32f) ?: global.fontSizeSp,
        lineHeightMultiplier = override.lineHeight?.coerceIn(1.2f, 2.2f) ?: global.lineHeightMultiplier,
        paragraphSpacingDp = override.paragraphSpacingDp?.roundToInt()?.coerceIn(8, 32)
            ?: global.paragraphSpacingDp,
        horizontalMarginDp = override.horizontalMarginDp?.roundToInt()?.coerceIn(8, 32)
            ?: global.horizontalMarginDp,
        textAlignment = resolvedTextAlign,
        warmthFilter = override.warmthIntensity?.coerceIn(0f, 0.60f) ?: global.warmthFilter,
        smartMarginCrop = override.smartMarginCrop ?: global.smartMarginCrop
    )
}
