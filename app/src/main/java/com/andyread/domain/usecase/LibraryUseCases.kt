package com.andyread.domain.usecase

import com.andyread.domain.model.Book
import com.andyread.domain.model.LibraryFormatFilter
import com.andyread.domain.model.LibraryReadingStats
import com.andyread.domain.model.LibrarySortOrder
import com.andyread.domain.repository.BookRepository
import kotlinx.coroutines.flow.Flow

class ObserveLibraryUseCase(
    private val bookRepository: BookRepository
) {
    operator fun invoke(
        query: String,
        sortOrder: LibrarySortOrder,
        formatFilter: LibraryFormatFilter = LibraryFormatFilter.ALL
    ): Flow<List<Book>> =
        bookRepository.observeBooks(
            query = query,
            sortOrder = sortOrder,
            formatFilter = formatFilter
        )
}

class ObserveContinueReadingBookUseCase(
    private val bookRepository: BookRepository
) {
    operator fun invoke(): Flow<Book?> =
        bookRepository.observeMostRecentlyOpenedBook()
}

class ObserveLibraryStatsUseCase(
    private val bookRepository: BookRepository
) {
    operator fun invoke(): Flow<LibraryReadingStats> =
        bookRepository.observeLibraryReadingStats()
}

class ObserveBookUseCase(
    private val bookRepository: BookRepository
) {
    operator fun invoke(bookId: String): Flow<Book?> =
        bookRepository.observeBook(bookId)
}

class ImportBookUseCase(
    private val bookRepository: BookRepository
) {
    suspend operator fun invoke(sourceUri: String): Result<Book> =
        bookRepository.importBook(sourceUri)
}

class DeleteBookUseCase(
    private val bookRepository: BookRepository
) {
    suspend operator fun invoke(bookId: String) =
        bookRepository.deleteBook(bookId)
}

class MarkBookOpenedUseCase(
    private val bookRepository: BookRepository
) {
    suspend operator fun invoke(bookId: String) =
        bookRepository.markBookOpened(bookId)
}

class UpdateReadingProgressUseCase(
    private val bookRepository: BookRepository
) {
    suspend operator fun invoke(
        bookId: String,
        currentUnitIndex: Int,
        unitOffsetFraction: Float,
        progressFraction: Float
    ) {
        bookRepository.updateReadingProgress(
            bookId = bookId,
            currentUnitIndex = currentUnitIndex,
            unitOffsetFraction = unitOffsetFraction.coerceIn(0f, 1f),
            progressFraction = progressFraction.coerceIn(0f, 1f)
        )
    }
}
