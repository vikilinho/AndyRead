package com.andyread.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownNotesExporterTest {

    private fun sampleBook(format: BookFormat = BookFormat.EPUB): Book = Book(
        id = "book-1",
        title = "Designing Data-Intensive Applications",
        author = "Martin Kleppmann",
        format = format,
        filePath = "/tmp/book.epub",
        coverPath = null,
        sourceUri = null,
        fileSizeBytes = 1024L,
        totalUnits = 12,
        addedAt = 1000L,
        lastOpenedAt = 2000L,
        progress = ReadingProgress(bookId = "book-1")
    )

    @Test
    fun `export formats title, author, highlights with colors and notes, and bookmarks`() {
        val highlights = listOf(
            Highlight(
                id = 1L,
                bookId = "book-1",
                unitIndex = 0,
                startOffset = 10,
                endOffset = 55,
                selectedText = "Reliability means continuing to work correctly,\neven when things go wrong.",
                note = "Key definition for Chapter 1.",
                colorHex = HighlightColor.MINT.colorHex,
                createdAt = 1_700_000_000_000L
            ),
            Highlight(
                id = 2L,
                bookId = "book-1",
                unitIndex = 2,
                startOffset = 5,
                endOffset = 30,
                selectedText = "Storage engines matter.",
                note = null,
                colorHex = HighlightColor.LAVENDER.colorHex,
                createdAt = 1_700_000_005_000L
            )
        )
        val bookmarks = listOf(
            Bookmark(
                id = 10L,
                bookId = "book-1",
                unitIndex = 2,
                offsetFraction = 0.4f,
                label = "LSM-Trees",
                createdAt = 1_700_000_010_000L
            )
        )

        val md = MarkdownNotesExporter.export(
            book = sampleBook(),
            highlights = highlights,
            bookmarks = bookmarks,
            chapterTitlesByIndex = mapOf(0 to "Chapter 1: Reliable Systems", 2 to "Chapter 3: Storage"),
            exportedAtMillis = 1_700_000_000_000L
        )

        assertTrue(md.contains("# Designing Data-Intensive Applications"))
        assertTrue(md.contains("**Author:** Martin Kleppmann"))
        assertTrue(md.contains("## Highlights & Notes (2)"))
        assertTrue(md.contains("### Chapter 1: Reliable Systems · _Mint_"))
        assertTrue(md.contains("> Reliability means continuing to work correctly,\n> even when things go wrong."))
        assertTrue(md.contains("**Note:** Key definition for Chapter 1."))
        assertTrue(md.contains("### Chapter 3: Storage · _Lavender_"))
        assertTrue(md.contains("## Bookmarks (1)"))
        assertTrue(md.contains("- **LSM-Trees** (Chapter 3: Storage)"))
    }

    @Test
    fun `export renders graceful message when no highlights or bookmarks exist`() {
        val md = MarkdownNotesExporter.export(
            book = sampleBook(BookFormat.PDF),
            highlights = emptyList(),
            bookmarks = emptyList()
        )
        assertTrue(md.contains("_No highlights or bookmarks recorded yet._"))
        assertFalse(md.contains("## Highlights & Notes"))
    }
}
