package com.andyread.domain.repository

import com.andyread.domain.model.Book
import com.andyread.domain.model.BookAppearanceOverride
import com.andyread.domain.model.Bookmark
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.LibraryFormatFilter
import com.andyread.domain.model.LibraryReadingStats
import com.andyread.domain.model.LibrarySortOrder
import kotlinx.coroutines.flow.Flow

interface BookRepository {
    fun observeBooks(
        query: String,
        sortOrder: LibrarySortOrder,
        formatFilter: LibraryFormatFilter = LibraryFormatFilter.ALL
    ): Flow<List<Book>>
    fun observeMostRecentlyOpenedBook(): Flow<Book?>
    fun observeBook(bookId: String): Flow<Book?>
    suspend fun importBook(sourceUri: String): Result<Book>
    suspend fun markBookOpened(bookId: String, timestamp: Long = System.currentTimeMillis())
    suspend fun updateReadingProgress(
        bookId: String,
        currentUnitIndex: Int,
        unitOffsetFraction: Float,
        progressFraction: Float
    )
    suspend fun deleteBook(bookId: String)

    fun observeBookmarks(bookId: String): Flow<List<Bookmark>>
    suspend fun addBookmark(bookmark: Bookmark): Long
    suspend fun deleteBookmark(bookmarkId: Long)

    fun observeHighlights(bookId: String): Flow<List<Highlight>>
    suspend fun addHighlight(highlight: Highlight): Long
    suspend fun deleteHighlight(highlightId: Long)

    fun observeLibraryReadingStats(): Flow<LibraryReadingStats>
    suspend fun recordReadingSessionDelta(
        bookId: String,
        addedSeconds: Long,
        addedUnits: Int
    )

    fun observeAppearanceOverride(bookId: String): Flow<BookAppearanceOverride?>
    suspend fun upsertAppearanceOverride(override: BookAppearanceOverride)
    suspend fun clearAppearanceOverride(bookId: String)
}
