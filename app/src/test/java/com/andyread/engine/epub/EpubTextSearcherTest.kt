package com.andyread.engine.epub

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EpubTextSearcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `stripHtmlToPlainText strips tags, scripts, styles, and decodes entities`() {
        val html = """
            <html>
              <head><title>Hidden</title><style>body{color:red}</style></head>
              <body>
                <h1>Chapter One</h1>
                <p>Typography &amp; rhythm &mdash; it&#39;s essential.</p>
                <script>var ignored = 'Typography';</script>
              </body>
            </html>
        """.trimIndent()

        val plain = EpubTextSearcher.stripHtmlToPlainText(html)
        assertEquals("Chapter One Typography & rhythm — it's essential.", plain)
    }

    @Test
    fun `search finds multiple occurrences across chapters with snippets and occurrence indices`() = runTest {
        val root = tempFolder.newFolder("epub_search")
        val ch1 = File(root, "ch1.xhtml").apply {
            writeText("<html><body><p>Alpha typography leads to calm reading. Good typography matters.</p></body></html>")
        }
        val ch2 = File(root, "ch2.xhtml").apply {
            writeText("<html><body><p>Night mode pairs cleanly with crisp typography on OLED screens.</p></body></html>")
        }

        val prepared = PreparedEpubBook(
            bookId = "search-book",
            extractedRoot = root,
            continuousHtmlFile = File(root, "__andyread_continuous.html"),
            continuousDocumentUrl = "https://appassets.androidplatform.net/epub/search-book/__andyread_continuous.html",
            spineItems = listOf(
                EpubSpineItem(0, "c1", ch1.name, "Chapter 1"),
                EpubSpineItem(1, "c2", ch2.name, "Chapter 2")
            ),
            tocItems = emptyList()
        )

        val searcher = EpubTextSearcher()
        val results = searcher.search(prepared, "typography")

        assertEquals(3, results.size)
        assertEquals(0, results[0].unitIndex)
        assertEquals("Chapter 1", results[0].chapterOrPageTitle)
        assertEquals(0, results[0].matchOccurrenceInUnit)

        assertEquals(0, results[1].unitIndex)
        assertEquals(1, results[1].matchOccurrenceInUnit)

        assertEquals(1, results[2].unitIndex)
        assertEquals("Chapter 2", results[2].chapterOrPageTitle)
        assertEquals(0, results[2].matchOccurrenceInUnit)
        assertTrue(results[2].snippet.contains("typography", ignoreCase = true))
    }
}
