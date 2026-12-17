package com.andyread.domain.model

enum class ReaderTheme(val displayName: String) {
    LIGHT("Crisp Paper"),
    SEPIA("Warm Sepia"),
    DARK("Twilight Slate"),
    OLED_BLACK("OLED Midnight")
}

enum class ReaderFontFamily(val displayName: String) {
    SANS_SERIF("System Sans"),
    SERIF("Literata Serif"),
    MONOSPACE("Monospace"),
    OPEN_DYSLEXIC("OpenDyslexic")
}

enum class ReaderTextAlignment(val displayName: String, val cssValue: String) {
    LEFT("Left", "left"),
    JUSTIFY("Justify", "justify")
}

enum class ScrollMode {
    CONTINUOUS_VERTICAL,
    PAGED_HORIZONTAL
}

enum class LibraryLayoutMode {
    GRID,
    LIST
}

enum class LibrarySortOrder(val displayLabel: String) {
    LAST_OPENED("Recently Read"),
    TITLE("Title A–Z"),
    AUTHOR("Author"),
    PROGRESS("Progress %"),
    RECENTLY_ADDED("Recently Added")
}

enum class LibraryFormatFilter(val displayLabel: String) {
    ALL("All"),
    EPUB("EPUB"),
    PDF("PDF")
}

data class ReaderPreferences(
    val theme: ReaderTheme = ReaderTheme.LIGHT,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.SERIF,
    val fontSizeSp: Float = 18f,
    val lineHeightMultiplier: Float = 1.55f,
    val horizontalMarginDp: Int = 20,
    val paragraphSpacingDp: Int = 14,
    val textAlignment: ReaderTextAlignment = ReaderTextAlignment.LEFT,
    val warmthFilter: Float = 0f,
    val scrollMode: ScrollMode = ScrollMode.CONTINUOUS_VERTICAL,
    val libraryLayoutMode: LibraryLayoutMode = LibraryLayoutMode.GRID,
    val librarySortOrder: LibrarySortOrder = LibrarySortOrder.LAST_OPENED,
    val keepScreenOn: Boolean = true,
    val smartMarginCrop: Boolean = false,
    val volumeKeyNavigation: Boolean = false,
    val autoScrollSpeedDpPerSec: Float = 40f
)
