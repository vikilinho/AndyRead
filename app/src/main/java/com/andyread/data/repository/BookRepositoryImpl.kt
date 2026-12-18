package com.andyread.data.repository

import android.net.Uri
import com.andyread.data.local.db.BookAppearanceOverrideDao
import com.andyread.data.local.db.BookDao
import com.andyread.data.local.db.BookEntity
import com.andyread.data.local.db.BookmarkDao
import com.andyread.data.local.db.HighlightDao
import com.andyread.data.local.db.ReadingProgressEntity
import com.andyread.data.local.db.ReadingSessionDao
import com.andyread.data.local.db.toDomain
import com.andyread.data.local.db.toEntity
import com.andyread.data.local.storage.BookFileManager
import com.andyread.domain.model.Book
import com.andyread.domain.model.BookAppearanceOverride
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.Bookmark
import com.andyread.domain.model.DailyReadingSummary
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.LibraryFormatFilter
import com.andyread.domain.model.LibraryReadingStats
import com.andyread.domain.model.LibrarySortOrder
import com.andyread.domain.model.ReadingProgress
import com.andyread.domain.model.ReadingStatsCalculator
import com.andyread.domain.repository.BookRepository
import com.andyread.engine.epub.EpubMetadataExtractor
import com.andyread.engine.pdf.PdfMetadataExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

class BookRepositoryImpl(
    private val bookDao: BookDao,
    private val bookmarkDao: BookmarkDao,
    private val highlightDao: HighlightDao,
    private val readingSessionDao: ReadingSessionDao,
    private val appearanceOverrideDao: BookAppearanceOverrideDao,
    private val fileManager: BookFileManager,
    private val pdfMetadataExtractor: PdfMetadataExtractor,
    private val epubMetadataExtractor: EpubMetadataExtractor
) : BookRepository {

    override fun observeBooks(
        query: String,
        sortOrder: LibrarySortOrder,
        formatFilter: LibraryFormatFilter
    ): Flow<List<Book>> {
        val trimmedQuery = query.trim().lowercase()
        return bookDao.observeAllBooksWithProgress().map { items ->
            val filtered = items.map { it.toDomain() }
                .filter { book ->
                    when (formatFilter) {
                        LibraryFormatFilter.ALL -> true
                        LibraryFormatFilter.EPUB -> book.format == BookFormat.EPUB
                        LibraryFormatFilter.PDF -> book.format == BookFormat.PDF
                    }
                }
                .let { books ->
                    if (trimmedQuery.isEmpty()) {
                        books
                    } else {
                        books.filter { book ->
                            book.title.lowercase().contains(trimmedQuery) ||
                                (book.author?.lowercase()?.contains(trimmedQuery) == true) ||
                                book.format.badgeLabel.lowercase().contains(trimmedQuery)
                        }
                    }
                }

            when (sortOrder) {
                LibrarySortOrder.LAST_OPENED -> filtered.sortedWith(
                    compareByDescending<Book> { it.lastOpenedAt ?: Long.MIN_VALUE }
                        .thenByDescending { it.addedAt }
                )
                LibrarySortOrder.TITLE -> filtered.sortedBy { it.title.lowercase() }
                LibrarySortOrder.AUTHOR -> filtered.sortedWith(
                    compareBy<Book> { (it.author ?: "\uFFFF").lowercase() }
                        .thenBy { it.title.lowercase() }
                )
                LibrarySortOrder.PROGRESS -> filtered.sortedWith(
                    compareByDescending<Book> { it.progress.progressFraction }
                        .thenByDescending { it.lastOpenedAt ?: Long.MIN_VALUE }
                )
                LibrarySortOrder.RECENTLY_ADDED -> filtered.sortedByDescending { it.addedAt }
            }
        }
    }

    override fun observeMostRecentlyOpenedBook(): Flow<Book?> =
        bookDao.observeAllBooksWithProgress().map { items ->
            items.map { it.toDomain() }
                .filter { it.lastOpenedAt != null }
                .maxByOrNull { it.lastOpenedAt ?: Long.MIN_VALUE }
        }

    override fun observeBook(bookId: String): Flow<Book?> =
        bookDao.observeBookWithProgress(bookId).map { it?.toDomain() }

    override suspend fun importBook(sourceUri: String): Result<Book> = withContext(Dispatchers.IO) {
        val bookId = UUID.randomUUID().toString()
        var copiedFilePath: String? = null
        var extractedCoverPath: String? = null

        runCatching {
            val uri = Uri.parse(sourceUri)
            val copied = fileManager.copyDocumentToInternalStorage(uri = uri, bookId = bookId)
            copiedFilePath = copied.file.absolutePath

            val coverDestination = fileManager.coverFileFor(bookId)
            val metadata = when (copied.format) {
                BookFormat.PDF -> pdfMetadataExtractor.extract(
                    pdfFile = copied.file,
                    fallbackDisplayName = copied.originalDisplayName,
                    coverDestination = coverDestination
                )
                BookFormat.EPUB -> epubMetadataExtractor.extract(
                    epubFile = copied.file,
                    fallbackDisplayName = copied.originalDisplayName,
                    coverDestination = coverDestination
                )
            }
            extractedCoverPath = metadata.coverPath

            val now = System.currentTimeMillis()
            val bookEntity = BookEntity(
                id = bookId,
                title = metadata.title,
                author = metadata.author,
                format = copied.format.name,
                filePath = copied.file.absolutePath,
                coverPath = metadata.coverPath,
                sourceUri = sourceUri,
                fileSizeBytes = copied.fileSizeBytes,
                totalUnits = metadata.totalUnits,
                addedAt = now,
                lastOpenedAt = null
            )
            val initialProgress = ReadingProgressEntity(
                bookId = bookId,
                currentUnitIndex = 0,
                unitOffsetFraction = 0f,
                progressFraction = 0f,
                updatedAt = now
            )

            bookDao.insertBookWithInitialProgress(bookEntity, initialProgress)

            Book(
                id = bookEntity.id,
                title = bookEntity.title,
                author = bookEntity.author,
                format = copied.format,
                filePath = bookEntity.filePath,
                coverPath = bookEntity.coverPath,
                sourceUri = bookEntity.sourceUri,
                fileSizeBytes = bookEntity.fileSizeBytes,
                totalUnits = bookEntity.totalUnits,
                addedAt = bookEntity.addedAt,
                lastOpenedAt = bookEntity.lastOpenedAt,
                progress = ReadingProgress(
                    bookId = bookId,
                    currentUnitIndex = 0,
                    unitOffsetFraction = 0f,
                    progressFraction = 0f,
                    updatedAt = now
                )
            )
        }.onFailure {
            fileManager.deleteBookFiles(
                filePath = copiedFilePath,
                coverPath = extractedCoverPath
            )
        }
    }

    override suspend fun markBookOpened(bookId: String, timestamp: Long) =
        withContext(Dispatchers.IO) {
            bookDao.updateLastOpenedAt(bookId = bookId, timestamp = timestamp)
        }

    override suspend fun updateReadingProgress(
        bookId: String,
        currentUnitIndex: Int,
        unitOffsetFraction: Float,
        progressFraction: Float
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        bookDao.upsertProgress(
            ReadingProgressEntity(
                bookId = bookId,
                currentUnitIndex = currentUnitIndex.coerceAtLeast(0),
                unitOffsetFraction = unitOffsetFraction.coerceIn(0f, 1f),
                progressFraction = progressFraction.coerceIn(0f, 1f),
                updatedAt = now
            )
        )
        bookDao.updateLastOpenedAt(bookId = bookId, timestamp = now)
    }

    override suspend fun deleteBook(bookId: String) = withContext(Dispatchers.IO) {
        val existing = bookDao.getBookById(bookId)
        bookDao.deleteBookById(bookId)
        if (existing != null) {
            fileManager.deleteBookFiles(
                bookId = bookId,
                filePath = existing.filePath,
                coverPath = existing.coverPath
            )
        }
    }

    override fun observeBookmarks(bookId: String): Flow<List<Bookmark>> =
        bookmarkDao.observeBookmarksForBook(bookId).map { list -> list.map { it.toDomain() } }

    override suspend fun addBookmark(bookmark: Bookmark): Long = withContext(Dispatchers.IO) {
        bookmarkDao.insertBookmark(bookmark.toEntity())
    }

    override suspend fun deleteBookmark(bookmarkId: Long) = withContext(Dispatchers.IO) {
        bookmarkDao.deleteBookmarkById(bookmarkId)
    }

    override fun observeHighlights(bookId: String): Flow<List<Highlight>> =
        highlightDao.observeHighlightsForBook(bookId).map { list -> list.map { it.toDomain() } }

    override suspend fun addHighlight(highlight: Highlight): Long = withContext(Dispatchers.IO) {
        highlightDao.insertHighlight(highlight.toEntity())
    }

    override suspend fun deleteHighlight(highlightId: Long) = withContext(Dispatchers.IO) {
        highlightDao.deleteHighlightById(highlightId)
    }

    override fun observeLibraryReadingStats(): Flow<LibraryReadingStats> = combine(
        bookDao.observeAllBooksWithProgress(),
        readingSessionDao.observeDailyAggregates()
    ) { booksWithProgress, dailyRows ->
        val books = booksWithProgress.map { it.toDomain() }
        val dailySummaries = dailyRows.map { row ->
            DailyReadingSummary(
                dateEpochDay = row.dateEpochDay,
                durationSeconds = row.totalDurationSeconds,
                unitsRead = row.totalUnitsRead
            )
        }
        ReadingStatsCalculator.calculate(
            books = books,
            dailyTotals = dailySummaries
        )
    }

    override suspend fun recordReadingSessionDelta(
        bookId: String,
        addedSeconds: Long,
        addedUnits: Int
    ) = withContext(Dispatchers.IO) {
        if (addedSeconds <= 0L && addedUnits <= 0) return@withContext
        readingSessionDao.recordReadingDelta(
            bookId = bookId,
            dateEpochDay = LocalDate.now().toEpochDay(),
            addedSeconds = addedSeconds.coerceAtLeast(0L),
            addedUnits = addedUnits.coerceAtLeast(0),
            timestamp = System.currentTimeMillis()
        )
    }

    override fun observeAppearanceOverride(bookId: String): Flow<BookAppearanceOverride?> =
        appearanceOverrideDao.observeOverrideForBook(bookId).map { it?.toDomain() }

    override suspend fun upsertAppearanceOverride(override: BookAppearanceOverride) =
        withContext(Dispatchers.IO) {
            if (override.hasAnyOverride) {
                appearanceOverrideDao.upsertOverride(override.toEntity())
            } else {
                appearanceOverrideDao.deleteOverrideForBook(override.bookId)
            }
        }

    override suspend fun clearAppearanceOverride(bookId: String) =
        withContext(Dispatchers.IO) {
            appearanceOverrideDao.deleteOverrideForBook(bookId)
        }
}
