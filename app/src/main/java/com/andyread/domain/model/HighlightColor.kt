package com.andyread.domain.model

enum class HighlightColor(
    val displayName: String,
    val colorHex: Long,
    val cssRgbaLight: String,
    val cssRgbaDark: String
) {
    YELLOW(
        displayName = "Yellow",
        colorHex = 0xFFFFE57FL,
        cssRgbaLight = "rgba(255, 224, 102, 0.50)",
        cssRgbaDark = "rgba(255, 213, 79, 0.32)"
    ),
    MINT(
        displayName = "Mint",
        colorHex = 0xFFA5F3C4L,
        cssRgbaLight = "rgba(128, 235, 173, 0.45)",
        cssRgbaDark = "rgba(105, 240, 174, 0.28)"
    ),
    CORAL(
        displayName = "Coral",
        colorHex = 0xFFFFAB91L,
        cssRgbaLight = "rgba(255, 158, 128, 0.48)",
        cssRgbaDark = "rgba(255, 138, 101, 0.32)"
    ),
    LAVENDER(
        displayName = "Lavender",
        colorHex = 0xFFD1C4E9L,
        cssRgbaLight = "rgba(196, 174, 238, 0.50)",
        cssRgbaDark = "rgba(179, 157, 219, 0.34)"
    );

    companion object {
        fun fromHex(hex: Long): HighlightColor =
            entries.firstOrNull { it.colorHex == hex } ?: YELLOW
    }
}
