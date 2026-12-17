package com.andyread.engine.epub

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubPackageParserAndAssemblerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `prepare parses EPUB 3 spine, nested nav TOC, and assembles continuous HTML with rewritten assets`() = runTest {
        val epubFile = createZipArchive(
            "book_v3.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Continuous Reading</dc:title>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="css" href="Styles/book.css" media-type="text/css"/>
                        <item id="img1" href="Images/diagram.png" media-type="image/png"/>
                        <item id="ch1" href="Text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="Text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "OEBPS/nav.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                      <body>
                        <nav epub:type="toc">
                          <ol>
                            <li>
                              <a href="Text/ch1.xhtml">Chapter One</a>
                              <ol>
                                <li><a href="Text/ch1.xhtml#sub1">Subsection 1.1</a></li>
                              </ol>
                            </li>
                            <li><a href="Text/ch2.xhtml#top">Chapter Two</a></li>
                          </ol>
                        </nav>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "OEBPS/Styles/book.css" to "body { font-family: serif; }".toByteArray(),
                "OEBPS/Images/diagram.png" to byteArrayOf(1, 2, 3, 4),
                "OEBPS/Text/ch1.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml">
                      <head>
                        <link rel="stylesheet" href="../Styles/book.css"/>
                      </head>
                      <body>
                        <h1 id="sub1">Chapter One</h1>
                        <p>Hello world <a href="ch2.xhtml#top">jump to ch2</a></p>
                        <img src="../Images/diagram.png" alt="Diagram"/>
                        <script>alert('xss')</script>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "OEBPS/Text/ch2.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml">
                      <body>
                        <h1 id="top">Chapter Two</h1>
                        <p>Second chapter content.</p>
                      </body>
                    </html>
                """.trimIndent().toByteArray()
            )
        )

        val cacheDir = tempFolder.newFolder("epub_cache")
        val parser = EpubPackageParser()
        val prepared = parser.prepare(
            bookId = "book-123",
            epubFile = epubFile,
            epubCacheBaseDir = cacheDir
        )

        assertEquals(2, prepared.spineItems.size)
        assertEquals("Chapter One", prepared.spineItems[0].title)
        assertEquals("Chapter Two", prepared.spineItems[1].title)

        assertEquals(3, prepared.tocItems.size)
        assertEquals(0, prepared.tocItems[0].depth)
        assertEquals(1, prepared.tocItems[1].depth)
        assertEquals("sub1", prepared.tocItems[1].anchor)
        assertEquals(1, prepared.tocItems[2].unitIndex)
        assertEquals("top", prepared.tocItems[2].anchor)

        assertTrue(prepared.continuousHtmlFile.exists())
        val html = prepared.continuousHtmlFile.readText(Charsets.UTF_8)

        assertTrue(html.contains("https://appassets.androidplatform.net/epub/book-123/OEBPS/Styles/book.css"))
        assertTrue(html.contains("https://appassets.androidplatform.net/epub/book-123/OEBPS/Images/diagram.png"))
        assertTrue(html.contains("data-ar-chapter=\"1\""))
        assertTrue(html.contains("data-ar-anchor=\"top\""))
        assertTrue(html.contains("max-width: 100% !important;"))
        assertTrue(html.contains("window.AndyReadBridge"))
        assertTrue(html.contains("--ar-text-align"))
        assertTrue(html.contains("captureReadingAnchor"))
        assertTrue(html.contains("OpenDyslexic"))
        assertTrue(html.contains("inCenterThird"))
        assertTrue(html.contains("captureCurrentSelection"))
        assertTrue(html.contains("renderHighlights"))
        assertTrue(html.contains("scrollToHighlight"))
        assertTrue(html.contains("scrollViewport"))
        assertFalse(html.contains("alert('xss')"))
    }

    @Test
    fun `prepare parses EPUB 2 NCX table of contents`() = runTest {
        val epubFile = createZipArchive(
            "book_v2.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="content.opf"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "content.opf" to """
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="p1" href="part1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="p1"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "toc.ncx" to """
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="np1" playOrder="1">
                          <navLabel><text>Prologue</text></navLabel>
                          <content src="part1.xhtml#start"/>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent().toByteArray(),
                "part1.xhtml" to "<html><body><p id='start'>Beginning</p></body></html>".toByteArray()
            )
        )

        val cacheDir = tempFolder.newFolder("epub_cache_v2")
        val prepared = EpubPackageParser().prepare("book-v2", epubFile, cacheDir)

        assertEquals(1, prepared.tocItems.size)
        assertEquals("Prologue", prepared.tocItems[0].title)
        assertEquals(0, prepared.tocItems[0].unitIndex)
        assertEquals("start", prepared.tocItems[0].anchor)
    }

    private fun createZipArchive(name: String, entries: Map<String, ByteArray>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            entries.forEach { (path, data) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return file
    }
}
