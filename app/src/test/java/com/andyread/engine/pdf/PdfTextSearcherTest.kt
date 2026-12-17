package com.andyread.engine.pdf

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class PdfTextSearcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parseDirectPageQuery parses plain numbers and page prefixes`() {
        assertEquals(42, PdfTextSearcher.parseDirectPageQuery("42"))
        assertEquals(7, PdfTextSearcher.parseDirectPageQuery("page 7"))
        assertEquals(12, PdfTextSearcher.parseDirectPageQuery("p. 12"))
        assertNull(PdfTextSearcher.parseDirectPageQuery("typography"))
    }

    @Test
    fun `search indexes FlateDecode PDF streams and returns matching page snippet`() = runTest {
        val streamContent = "BT /F1 12 Tf 72 720 Td (Ergonomic night reading on Android) Tj ET"
        val compressed = deflate(streamContent.toByteArray(Charsets.ISO_8859_1))

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
        out.write("1 0 obj << /Type /Page /Contents 2 0 R >> endobj\n".toByteArray(Charsets.ISO_8859_1))
        out.write("2 0 obj << /Filter /FlateDecode /Length ${compressed.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(compressed)
        out.write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))

        val pdfFile = tempFolder.newFile("text.pdf").apply { writeBytes(out.toByteArray()) }
        val searcher = PdfTextSearcher()

        val response = searcher.search(
            bookId = "pdf-1",
            pdfFile = pdfFile,
            pageCount = 1,
            rawQuery = "Ergonomic"
        )

        assertFalse(response.isScannedOrImageOnly)
        assertEquals(1, response.results.size)
        assertEquals(0, response.results[0].unitIndex)
        assertTrue(response.results[0].snippet.contains("Ergonomic night reading"))
    }

    @Test
    fun `search gracefully handles scanned image-only PDF without crashing and supports page jump`() = runTest {
        val scannedBytes = "%PDF-1.4\n1 0 obj << /Type /Page /Contents 2 0 R >> endobj\n2 0 obj << /Subtype /Image >> stream\n\u0000\u0001\u0002\nendstream\nendobj\n%%EOF"
            .toByteArray(Charsets.ISO_8859_1)
        val pdfFile = tempFolder.newFile("scanned.pdf").apply { writeBytes(scannedBytes) }
        val searcher = PdfTextSearcher()

        val textResponse = searcher.search("pdf-scan", pdfFile, pageCount = 10, rawQuery = "chapter")
        assertTrue(textResponse.isScannedOrImageOnly)
        assertTrue(textResponse.results.isEmpty())

        val pageJumpResponse = searcher.search("pdf-scan", pdfFile, pageCount = 10, rawQuery = "5")
        assertEquals(1, pageJumpResponse.results.size)
        assertEquals(4, pageJumpResponse.results[0].unitIndex)
        assertEquals("Page 5 of 10", pageJumpResponse.results[0].chapterOrPageTitle)
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }
}
