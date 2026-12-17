package com.andyread.domain.model

import java.time.LocalDate

data class DailyReadingSummary(
    val dateEpochDay: Long,
    val durationSeconds: Long,
    val unitsRead: Int
)

data class LibraryReadingStats(
    val todayReadingSeconds: Long = 0L,
    val totalReadingSeconds: Long = 0L,
    val currentStreakDays: Int = 0,
    val booksFinishedCount: Int = 0,
    val totalUnitsRead: Int = 0,
    val lastSevenDays: List<DailyReadingSummary> = emptyList()
)

/**
 * Computes daily reading totals, consecutive-day streaks, finished books, and 7-day history.
 * Pure Kotlin for deterministic JVM unit testing.
 */
object ReadingStatsCalculator {

    private const val MIN_SECONDS_FOR_STREAK_DAY = 10L
    private const val FINISHED_PROGRESS_THRESHOLD = 0.95f

    fun calculate(
        books: List<Book>,
        dailyTotals: List<DailyReadingSummary>,
        todayEpochDay: Long = LocalDate.now().toEpochDay()
    ): LibraryReadingStats {
        val byDay = dailyTotals.associateBy { it.dateEpochDay }
        val todaySeconds = byDay[todayEpochDay]?.durationSeconds ?: 0L
        val totalSeconds = dailyTotals.sumOf { it.durationSeconds.coerceAtLeast(0L) }

        val sessionUnits = dailyTotals.sumOf { it.unitsRead.coerceAtLeast(0) }
        val libraryProgressedUnits = books.sumOf { book ->
            val currentIdx = book.progress.currentUnitIndex.coerceAtLeast(0)
            if (book.progress.progressFraction >= FINISHED_PROGRESS_THRESHOLD) {
                book.totalUnits
            } else if (book.progress.progressFraction > 0.01f || currentIdx > 0) {
                currentIdx + 1
            } else {
                0
            }
        }
        val totalUnitsRead = maxOf(sessionUnits, libraryProgressedUnits)
        val booksFinished = books.count { it.progress.progressFraction >= FINISHED_PROGRESS_THRESHOLD }

        val qualifyingDays = dailyTotals
            .filter { it.durationSeconds >= MIN_SECONDS_FOR_STREAK_DAY }
            .map { it.dateEpochDay }
            .toHashSet()

        // Streak remains alive if the user read today OR yesterday (before reading today)
        var cursorDay = when {
            todayEpochDay in qualifyingDays -> todayEpochDay
            (todayEpochDay - 1L) in qualifyingDays -> todayEpochDay - 1L
            else -> Long.MIN_VALUE
        }

        var streak = 0
        if (cursorDay != Long.MIN_VALUE) {
            while (cursorDay in qualifyingDays) {
                streak++
                cursorDay--
            }
        }

        val lastSevenDays = (6L downTo 0L).map { daysAgo ->
            val day = todayEpochDay - daysAgo
            byDay[day] ?: DailyReadingSummary(
                dateEpochDay = day,
                durationSeconds = 0L,
                unitsRead = 0
            )
        }

        return LibraryReadingStats(
            todayReadingSeconds = todaySeconds,
            totalReadingSeconds = totalSeconds,
            currentStreakDays = streak,
            booksFinishedCount = booksFinished,
            totalUnitsRead = totalUnitsRead,
            lastSevenDays = lastSevenDays
        )
    }

    fun formatDuration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val totalMinutes = safe / 60L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            safe == 0L -> "0m"
            totalMinutes == 0L -> "<1m"
            hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
            hours > 0L -> "${hours}h"
            else -> "${minutes}m"
        }
    }
}
