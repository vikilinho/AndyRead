package com.andyread.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Formats a book's highlights, notes, and bookmarks into a clean Markdown document
 * suitable for sharing via Android's `ShareSheet` (`Intent.ACTION_SEND`).
 */
object MarkdownNotesExporter {

    private val dateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)

    fun export(
        book: Book,
        highlights: List<Highlight>,
        bookmarks: List<Bookmark>,
        chapterTitlesByIndex: Map<Int, String> = emptyMap(),
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String = buildString {
        append("# ").append(book.title).append('\n')
        if (!book.author.isNullOrBlank()) {
            append("**Author:** ").append(book.author).append("  \n")
        }
        val formattedDate = Instant.ofEpochMilli(exportedAtMillis)
            .atZone(ZoneId.systemDefault())
            .format(dateFormatter)
        append("**Format:** ").append(book.format.badgeLabel)
            .append(" · **Exported:** ").append(formattedDate).append("\n\n")

        append("---\n\n")

        if (highlights.isNotEmpty()) {
            append("## Highlights & Notes (").append(highlights.size).append(")\n\n")
            highlights.forEach { highlight ->
                val color = HighlightColor.fromHex(highlight.colorHex)
                val locationLabel = formatLocation(book.format, highlight.unitIndex, chapterTitlesByIndex)
                append("### ").append(locationLabel)
                    .append(" · _").append(color.displayName).append("_\n")
                val quotedLines = highlight.selectedText.trim()
                    .lines()
                    .joinToString("\n") { line -> "> $line" }
                append(quotedLines).append("\n\n")
                if (!highlight.note.isNullOrBlank()) {
                    append("**Note:** ").append(highlight.note.trim()).append("\n\n")
                }
            }
        }

        if (bookmarks.isNotEmpty()) {
            append("## Bookmarks (").append(bookmarks.size).append(")\n\n")
            bookmarks.forEach { bookmark ->
                val locationLabel = formatLocation(book.format, bookmark.unitIndex, chapterTitlesByIndex)
                append("- **").append(bookmark.label).append("** (").append(locationLabel).append(")\n")
            }
            append('\n')
        }

        if (highlights.isEmpty() && bookmarks.isEmpty()) {
            append("_No highlights or bookmarks recorded yet._\n")
        }
    }

    private fun formatLocation(
        format: BookFormat,
        unitIndex: Int,
        chapterTitlesByIndex: Map<Int, String>
    ): String {
        chapterTitlesByIndex[unitIndex]?.takeIf { it.isNotBlank() }?.let { return it }
        return when (format) {
            BookFormat.PDF -> "Page ${unitIndex + 1}"
            BookFormat.EPUB -> "Section ${unitIndex + 1}"
        }
    }
}
