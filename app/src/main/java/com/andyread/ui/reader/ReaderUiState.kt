package com.andyread.ui.reader

import com.andyread.domain.model.AppearanceEditScope
import com.andyread.domain.model.Book
import com.andyread.domain.model.BookAppearanceOverride
import com.andyread.domain.model.Bookmark
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.InBookSearchResult
import com.andyread.domain.model.ReaderErrorKind
import com.andyread.domain.model.ReaderNavigationCommand
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.model.TocItem
import com.andyread.engine.epub.PreparedEpubBook
import com.andyread.engine.pdf.PdfPageRendererEngine
import kotlin.math.roundToInt

data class PendingHighlightSelection(
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String
)

/**
 * Unified UI state driving both the EPUB continuous-scroll WebView engine
 * and the virtualized PDF LazyColumn rendering engine.
 */
data class ReaderUiState(
    val book: Book? = null,
    val preferences: ReaderPreferences = ReaderPreferences(),
    val globalPreferences: ReaderPreferences = ReaderPreferences(),
    val bookAppearanceOverride: BookAppearanceOverride? = null,
    val appearanceEditScope: AppearanceEditScope = AppearanceEditScope.ALL_BOOKS,
    val currentProgress: Float = 0f,
    val currentChapterOrPageTitle: String = "",
    val currentUnitIndex: Int = 0,
    val currentUnitOffsetFraction: Float = 0f,
    val tocItems: List<TocItem> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val errorKind: ReaderErrorKind? = null,
    val statusMessage: String? = null,
    val isChromeVisible: Boolean = true,
    val isTocSheetVisible: Boolean = false,
    val isAppearanceSheetVisible: Boolean = false,
    val isSearchSheetVisible: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<InBookSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val isPdfScannedImageOnly: Boolean = false,
    val isAutoScrollActive: Boolean = false,
    val isAutoScrollPlaying: Boolean = false,
    val pendingHighlightSelection: PendingHighlightSelection? = null,
    val wordLookupState: WordLookupUiState? = null,
    val scrubProgressFraction: Float? = null,
    val isScrubbing: Boolean = false,
    val preparedEpub: PreparedEpubBook? = null,
    val pdfEngine: PdfPageRendererEngine? = null,
    val pdfPageCount: Int = 0,
    val navigationCommand: ReaderNavigationCommand? = null
) {
    val displayedProgressFraction: Float
        get() = (scrubProgressFraction ?: currentProgress).coerceIn(0f, 1f)

    val displayedProgressPercent: Int
        get() = (displayedProgressFraction * 100f).roundToInt()

    val smartMarginCropEnabled: Boolean
        get() = preferences.smartMarginCrop

    val isCurrentPositionBookmarked: Boolean
        get() = bookmarks.any { it.unitIndex == currentUnitIndex }

    val hasCustomBookAppearance: Boolean
        get() = bookAppearanceOverride?.hasAnyOverride == true

    /**
     * Settings displayed in the Appearance Studio sheet:
     * - When editing "This Book", reflects the effective appearance for this book.
     * - When editing "All Books (Default)", reflects global Proto DataStore defaults.
     */
    val studioDisplayedPreferences: ReaderPreferences
        get() = when (appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> preferences
            AppearanceEditScope.ALL_BOOKS -> globalPreferences
        }
}
