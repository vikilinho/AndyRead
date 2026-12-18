package com.andyread.data.local.db

import com.andyread.domain.model.Book
import com.andyread.domain.model.BookAppearanceOverride
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.Bookmark
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.ReadingProgress

fun BookWithProgress.toDomain(): Book {
    val parsedFormat = runCatching { BookFormat.valueOf(book.format) }
        .getOrDefault(BookFormat.EPUB)

    val domainProgress = progress?.let {
        ReadingProgress(
            bookId = it.bookId,
            currentUnitIndex = it.currentUnitIndex,
            unitOffsetFraction = it.unitOffsetFraction,
            progressFraction = it.progressFraction,
            updatedAt = it.updatedAt
        )
    } ?: ReadingProgress(bookId = book.id)

    return Book(
        id = book.id,
        title = book.title,
        author = book.author,
        format = parsedFormat,
        filePath = book.filePath,
        coverPath = book.coverPath,
        sourceUri = book.sourceUri,
        fileSizeBytes = book.fileSizeBytes,
        totalUnits = book.totalUnits,
        addedAt = book.addedAt,
        lastOpenedAt = book.lastOpenedAt,
        progress = domainProgress
    )
}

fun BookmarkEntity.toDomain(): Bookmark = Bookmark(
    id = id,
    bookId = bookId,
    unitIndex = unitIndex,
    offsetFraction = offsetFraction,
    label = label,
    createdAt = createdAt
)

fun Bookmark.toEntity(): BookmarkEntity = BookmarkEntity(
    id = id,
    bookId = bookId,
    unitIndex = unitIndex,
    offsetFraction = offsetFraction,
    label = label,
    createdAt = createdAt
)

fun HighlightEntity.toDomain(): Highlight = Highlight(
    id = id,
    bookId = bookId,
    unitIndex = unitIndex,
    startOffset = startOffset,
    endOffset = endOffset,
    selectedText = selectedText,
    note = note,
    colorHex = colorHex,
    createdAt = createdAt
)

fun Highlight.toEntity(): HighlightEntity = HighlightEntity(
    id = id,
    bookId = bookId,
    unitIndex = unitIndex,
    startOffset = startOffset,
    endOffset = endOffset,
    selectedText = selectedText,
    note = note,
    colorHex = colorHex,
    createdAt = createdAt
)

fun BookAppearanceOverrideEntity.toDomain(): BookAppearanceOverride = BookAppearanceOverride(
    bookId = bookId,
    themeName = themeName,
    fontFamily = fontFamily,
    fontSizeSp = fontSizeSp,
    lineHeight = lineHeight,
    paragraphSpacingDp = paragraphSpacingDp,
    horizontalMarginDp = horizontalMarginDp,
    textAlign = textAlign,
    warmthIntensity = warmthIntensity,
    smartMarginCrop = smartMarginCrop
)

fun BookAppearanceOverride.toEntity(): BookAppearanceOverrideEntity = BookAppearanceOverrideEntity(
    bookId = bookId,
    themeName = themeName,
    fontFamily = fontFamily,
    fontSizeSp = fontSizeSp,
    lineHeight = lineHeight,
    paragraphSpacingDp = paragraphSpacingDp,
    horizontalMarginDp = horizontalMarginDp,
    textAlign = textAlign,
    warmthIntensity = warmthIntensity,
    smartMarginCrop = smartMarginCrop
)
