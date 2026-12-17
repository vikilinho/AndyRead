package com.andyread.ui.library

import com.andyread.domain.model.Book
import com.andyread.domain.model.LibraryFormatFilter
import com.andyread.domain.model.LibraryLayoutMode
import com.andyread.domain.model.LibraryReadingStats
import com.andyread.domain.model.LibrarySortOrder

data class LibraryUiState(
    val books: List<Book> = emptyList(),
    val continueReadingBook: Book? = null,
    val readingStats: LibraryReadingStats = LibraryReadingStats(),
    val searchQuery: String = "",
    val formatFilter: LibraryFormatFilter = LibraryFormatFilter.ALL,
    val layoutMode: LibraryLayoutMode = LibraryLayoutMode.GRID,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.LAST_OPENED,
    val isLoading: Boolean = true,
    val isImporting: Boolean = false,
    val isStatsSheetVisible: Boolean = false,
    val pendingDeleteBook: Book? = null,
    val userMessage: String? = null
)
