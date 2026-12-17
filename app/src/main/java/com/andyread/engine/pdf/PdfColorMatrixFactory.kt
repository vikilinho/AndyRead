package com.andyread.engine.pdf

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.andyread.domain.model.ReaderTheme

/**
 * Produces calibrated 4x5 Android/Compose ColorMatrix filters for ergonomic PDF reading:
 *
 * - **Twilight Slate & OLED Midnight**: Composes RGB inversion with a luminance-preserving
 *   180-degree hue rotation (`M_hue180 * M_invert`) followed by exact per-channel calibration
 *   to the active theme's background and ink colors. Pure white paper maps cleanly to `#1E2229`
 *   (Twilight Slate) or `#000000` (OLED Midnight) and black text maps to `#D8DEE9` or `#C8C8C8`,
 *   while photos, charts, and diagrams preserve their natural hues instead of turning into
 *   color-inverted negatives.
 * - **Warm Sepia**: Remaps white paper to `#F4ECD8` and black ink to `#2C221E` with a smooth
 *   archival warm tint.
 * - **Crisp Paper**: Native pass-through (`null`) for 1:1 color fidelity.
 */
object PdfColorMatrixFactory {

    // ITU-R BT.709 sRGB luminance weights
    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    fun createColorFilter(theme: ReaderTheme): ColorFilter? {
        val values = createMatrixValues(theme) ?: return null
        return ColorFilter.colorMatrix(ColorMatrix(values))
    }

    /**
     * Returns the raw 20-element 4x5 ColorMatrix array (or `null` for pass-through),
     * exposed for deterministic JVM verification of RGB transformations.
     */
    fun createMatrixValues(theme: ReaderTheme): FloatArray? = when (theme) {
        ReaderTheme.LIGHT -> null

        // Warm Sepia: White (255,255,255) -> #F4ECD8 (244,236,216), Black (0,0,0) -> #2C221E (44,34,30)
        ReaderTheme.SEPIA -> buildWarmTintMatrix(
            bgR = 244f, bgG = 236f, bgB = 216f,
            inkR = 44f, inkG = 34f, inkB = 30f
        )

        // Twilight Slate: White -> #1E2229 (30,34,41), Black -> #D8DEE9 (216,222,233)
        ReaderTheme.DARK -> buildSmartDarkMatrix(
            bgR = 30f, bgG = 34f, bgB = 41f,
            inkR = 216f, inkG = 222f, inkB = 233f
        )

        // OLED Midnight: White -> #000000 (0,0,0), Black -> #C8C8C8 (200,200,200)
        ReaderTheme.OLED_BLACK -> buildSmartDarkMatrix(
            bgR = 0f, bgG = 0f, bgB = 0f,
            inkR = 200f, inkG = 200f, inkB = 200f
        )
    }

    /**
     * Luminance inversion + 180-degree hue rotation calibrated to `[bg, ink]`:
     *
     * Let `v_smart = (255 - 2 * Y) * 1 + v_in`, where `Y = 0.2126*R + 0.7152*G + 0.0722*B`.
     * Then `v_out_c = bg_c + ((ink_c - bg_c) / 255) * v_smart_c`.
     */
    private fun buildSmartDarkMatrix(
        bgR: Float, bgG: Float, bgB: Float,
        inkR: Float, inkG: Float, inkB: Float
    ): FloatArray {
        val sr = (inkR - bgR) / 255f
        val sg = (inkG - bgG) / 255f
        val sb = (inkB - bgB) / 255f

        return floatArrayOf(
            sr * (1f - 2f * LUMA_R), sr * (-2f * LUMA_G),      sr * (-2f * LUMA_B),      0f, inkR,
            sg * (-2f * LUMA_R),     sg * (1f - 2f * LUMA_G),  sg * (-2f * LUMA_B),      0f, inkG,
            sb * (-2f * LUMA_R),     sb * (-2f * LUMA_G),      sb * (1f - 2f * LUMA_B),  0f, inkB,
            0f,                      0f,                       0f,                       1f, 0f
        )
    }

    /**
     * Linear archival paper remap: `v_out_c = ink_c + ((bg_c - ink_c) / 255) * v_in_c`.
     */
    private fun buildWarmTintMatrix(
        bgR: Float, bgG: Float, bgB: Float,
        inkR: Float, inkG: Float, inkB: Float
    ): FloatArray {
        val sr = (bgR - inkR) / 255f
        val sg = (bgG - inkG) / 255f
        val sb = (bgB - inkB) / 255f

        return floatArrayOf(
            sr, 0f, 0f, 0f, inkR,
            0f, sg, 0f, 0f, inkG,
            0f, 0f, sb, 0f, inkB,
            0f, 0f, 0f, 1f, 0f
        )
    }

    /**
     * Evaluates a 4x5 ColorMatrix on an input RGB triplet `[0..255]`, clamped to `[0..255]`.
     */
    internal fun applyMatrix(matrix: FloatArray, r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val outR = (matrix[0] * r + matrix[1] * g + matrix[2] * b + matrix[4]).coerceIn(0f, 255f)
        val outG = (matrix[5] * r + matrix[6] * g + matrix[7] * b + matrix[9]).coerceIn(0f, 255f)
        val outB = (matrix[10] * r + matrix[11] * g + matrix[12] * b + matrix[14]).coerceIn(0f, 255f)
        return Triple(outR, outG, outB)
    }
}
