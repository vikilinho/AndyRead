package com.andyread.domain.model

import kotlin.math.roundToInt

data class ReadingProgress(
    val bookId: String,
    val currentUnitIndex: Int = 0,
    val unitOffsetFraction: Float = 0f,
    val progressFraction: Float = 0f,
    val updatedAt: Long = 0L
) {
    val progressPercent: Int
        get() = (progressFraction.coerceIn(0f, 1f) * 100f).roundToInt()
}

data class Book(
    val id: String,
    val title: String,
    val author: String?,
    val format: BookFormat,
    val filePath: String,
    val coverPath: String?,
    val sourceUri: String?,
    val fileSizeBytes: Long,
    val totalUnits: Int,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val progress: ReadingProgress
) {
    val unitLabel: String
        get() = when (format) {
            BookFormat.PDF -> if (totalUnits == 1) "page" else "pages"
            BookFormat.EPUB -> if (totalUnits == 1) "section" else "sections"
        }
}

data class ExtractedBookMetadata(
    val title: String,
    val author: String?,
    val totalUnits: Int,
    val coverPath: String?
)
