package com.andyread.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingStatsCalculatorTest {

    private fun book(id: String, totalUnits: Int, currentUnit: Int, progress: Float): Book = Book(
        id = id,
        title = "Book $id",
        author = "Author",
        format = BookFormat.EPUB,
        filePath = "/tmp/$id.epub",
        coverPath = null,
        sourceUri = null,
        fileSizeBytes = 1000L,
        totalUnits = totalUnits,
        addedAt = 1000L,
        lastOpenedAt = 2000L,
        progress = ReadingProgress(
            bookId = id,
            currentUnitIndex = currentUnit,
            progressFraction = progress
        )
    )

    @Test
    fun `calculate computes consecutive streak, today duration, finished books, and 7-day history`() {
        val today = 20_000L
        val books = listOf(
            book("1", totalUnits = 10, currentUnit = 9, progress = 0.98f), // finished
            book("2", totalUnits = 20, currentUnit = 4, progress = 0.25f)  // in progress
        )
        val sessions = listOf(
            DailyReadingSummary(today, durationSeconds = 900L, unitsRead = 5),
            DailyReadingSummary(today - 1, durationSeconds = 1200L, unitsRead = 8),
            DailyReadingSummary(today - 2, durationSeconds = 600L, unitsRead = 4),
            // Gap at today - 3
            DailyReadingSummary(today - 4, durationSeconds = 300L, unitsRead = 2)
        )

        val stats = ReadingStatsCalculator.calculate(
            books = books,
            dailyTotals = sessions,
            todayEpochDay = today
        )

        assertEquals(900L, stats.todayReadingSeconds)
        assertEquals(3000L, stats.totalReadingSeconds)
        assertEquals(3, stats.currentStreakDays)
        assertEquals(1, stats.booksFinishedCount)
        assertEquals(19, stats.totalUnitsRead)
        assertEquals(7, stats.lastSevenDays.size)
        assertEquals(today - 6, stats.lastSevenDays.first().dateEpochDay)
        assertEquals(today, stats.lastSevenDays.last().dateEpochDay)
    }

    @Test
    fun `streak stays alive if user read yesterday but not yet today`() {
        val today = 20_000L
        val sessions = listOf(
            DailyReadingSummary(today - 1, durationSeconds = 600L, unitsRead = 3),
            DailyReadingSummary(today - 2, durationSeconds = 600L, unitsRead = 3)
        )

        val stats = ReadingStatsCalculator.calculate(emptyList(), sessions, todayEpochDay = today)
        assertEquals(0L, stats.todayReadingSeconds)
        assertEquals(2, stats.currentStreakDays)
    }

    @Test
    fun `formatDuration formats seconds into crisp human labels`() {
        assertEquals("0m", ReadingStatsCalculator.formatDuration(0L))
        assertEquals("<1m", ReadingStatsCalculator.formatDuration(25L))
        assertEquals("15m", ReadingStatsCalculator.formatDuration(900L))
        assertEquals("1h", ReadingStatsCalculator.formatDuration(3600L))
        assertEquals("2h 15m", ReadingStatsCalculator.formatDuration(8100L))
    }
}
