package com.andyread.ui.reader

import com.andyread.domain.model.Book
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.ReaderErrorKind
import com.andyread.domain.model.ReadingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.zip.ZipException

class ReaderAndDomainModelTest {

    @Test
    fun `format detection resolves MIME types and extensions`() {
        assertEquals(BookFormat.EPUB, BookFormat.fromMimeTypeOrExtension("application/epub+zip", null))
        assertEquals(BookFormat.PDF, BookFormat.fromMimeTypeOrExtension("application/pdf", null))
        assertEquals(BookFormat.EPUB, BookFormat.fromMimeTypeOrExtension("application/octet-stream", "novel.EPUB"))
        assertEquals(BookFormat.PDF, BookFormat.fromMimeTypeOrExtension(null, "paper.pdf"))
        assertNull(BookFormat.fromMimeTypeOrExtension("text/plain", "notes.txt"))
    }

    @Test
    fun `reader state reflects scrubbed progress over live currentProgress`() {
        val book = Book(
            id = "b1",
            title = "Test",
            author = "Author",
            format = BookFormat.PDF,
            filePath = "/tmp/b1.pdf",
            coverPath = null,
            sourceUri = null,
            fileSizeBytes = 2048L,
            totalUnits = 101,
            addedAt = 1000L,
            lastOpenedAt = 2000L,
            progress = ReadingProgress(
                bookId = "b1",
                currentUnitIndex = 10,
                progressFraction = 0.10f
            )
        )

        val idleState = ReaderUiState(
            book = book,
            currentProgress = 0.10f,
            currentUnitIndex = 10,
            currentChapterOrPageTitle = "Page 11 of 101",
            isLoading = false
        )
        assertEquals(10, idleState.displayedProgressPercent)

        val scrubbingState = idleState.copy(scrubProgressFraction = 0.50f, isScrubbing = true)
        assertEquals(50, scrubbingState.displayedProgressPercent)
    }

    @Test
    fun `buildPdfPageToc scales cleanly for 1000+ page PDFs`() {
        val smallToc = ReaderViewModel.buildPdfPageToc(12)
        assertEquals(12, smallToc.size)
        assertEquals("Page 1", smallToc.first().title)
        assertEquals("Page 12", smallToc.last().title)

        val hugeToc = ReaderViewModel.buildPdfPageToc(1200)
        assertEquals(0, hugeToc.first().unitIndex)
        assertEquals(1199, hugeToc.last().unitIndex)
        assertTrue(hugeToc.size in 20..30)
    }

    @Test
    fun `error classification handles password-protected PDFs and corrupted files cleanly`() {
        val (pdfPwdKind, pdfPwdMsg) = ReaderViewModel.classifyPdfError(SecurityException("locked"))
        assertEquals(ReaderErrorKind.PASSWORD_PROTECTED, pdfPwdKind)
        assertTrue(pdfPwdMsg.contains("password-protected", ignoreCase = true))

        val (pdfCorruptKind, _) = ReaderViewModel.classifyPdfError(IOException("bad xref"))
        assertEquals(ReaderErrorKind.CORRUPTED_FILE, pdfCorruptKind)

        val (epubCorruptKind, _) = ReaderViewModel.classifyEpubError(ZipException("truncated"))
        assertEquals(ReaderErrorKind.CORRUPTED_FILE, epubCorruptKind)
    }
}
