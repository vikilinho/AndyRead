package com.andyread.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Transaction
    @Query("SELECT * FROM books")
    fun observeAllBooksWithProgress(): Flow<List<BookWithProgress>>

    @Transaction
    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    fun observeBookWithProgress(bookId: String): Flow<BookWithProgress?>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getBookById(bookId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBook(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: ReadingProgressEntity)

    @Transaction
    suspend fun insertBookWithInitialProgress(
        book: BookEntity,
        progress: ReadingProgressEntity
    ) {
        insertBook(book)
        upsertProgress(progress)
    }

    @Query("UPDATE books SET lastOpenedAt = :timestamp WHERE id = :bookId")
    suspend fun updateLastOpenedAt(bookId: String, timestamp: Long)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBookById(bookId: String)
}

@Dao
interface BookmarkDao {

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY unitIndex ASC, offsetFraction ASC")
    fun observeBookmarksForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmarkById(bookmarkId: Long)
}

@Dao
interface HighlightDao {

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY unitIndex ASC, startOffset ASC")
    fun observeHighlightsForBook(bookId: String): Flow<List<HighlightEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHighlight(highlight: HighlightEntity): Long

    @Query("DELETE FROM highlights WHERE id = :highlightId")
    suspend fun deleteHighlightById(highlightId: Long)
}

@Dao
interface ReadingSessionDao {

    @Query(
        """
        SELECT dateEpochDay,
               SUM(durationSeconds) AS totalDurationSeconds,
               SUM(unitsRead) AS totalUnitsRead
        FROM reading_sessions
        GROUP BY dateEpochDay
        ORDER BY dateEpochDay DESC
        """
    )
    fun observeDailyAggregates(): Flow<List<DailyReadingAggregateRow>>

    @Query("SELECT * FROM reading_sessions WHERE bookId = :bookId AND dateEpochDay = :dateEpochDay LIMIT 1")
    suspend fun getSession(bookId: String, dateEpochDay: Long): ReadingSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: ReadingSessionEntity)

    @Transaction
    suspend fun recordReadingDelta(
        bookId: String,
        dateEpochDay: Long,
        addedSeconds: Long,
        addedUnits: Int,
        timestamp: Long
    ) {
        val existing = getSession(bookId, dateEpochDay)
        val updated = if (existing != null) {
            existing.copy(
                durationSeconds = (existing.durationSeconds + addedSeconds).coerceAtLeast(0L),
                unitsRead = (existing.unitsRead + addedUnits).coerceAtLeast(0),
                updatedAt = timestamp
            )
        } else {
            ReadingSessionEntity(
                bookId = bookId,
                dateEpochDay = dateEpochDay,
                durationSeconds = addedSeconds.coerceAtLeast(0L),
                unitsRead = addedUnits.coerceAtLeast(0),
                updatedAt = timestamp
            )
        }
        upsertSession(updated)
    }
}

@Dao
interface BookAppearanceOverrideDao {

    @Query("SELECT * FROM book_appearance_overrides WHERE bookId = :bookId LIMIT 1")
    fun observeOverrideForBook(bookId: String): Flow<BookAppearanceOverrideEntity?>

    @Query("SELECT * FROM book_appearance_overrides WHERE bookId = :bookId LIMIT 1")
    suspend fun getOverrideForBook(bookId: String): BookAppearanceOverrideEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(override: BookAppearanceOverrideEntity)

    @Query("DELETE FROM book_appearance_overrides WHERE bookId = :bookId")
    suspend fun deleteOverrideForBook(bookId: String)
}
