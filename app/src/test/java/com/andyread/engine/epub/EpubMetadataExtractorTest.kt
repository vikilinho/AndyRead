package com.andyread.engine.epub

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubMetadataExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `extract parses EPUB 3 title, authors, spine count, and cover-image`() = runTest {
        val fakeCoverBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        var writtenBytes: ByteArray? = null

        val extractor = EpubMetadataExtractor { bytes, destination ->
            writtenBytes = bytes
            destination.parentFile?.mkdirs()
            destination.writeBytes(bytes)
            destination.absolutePath
        }

        val epubFile = createZipArchive(
            "sample_v3.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/package.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "OEBPS/package.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>The Art of Typography</dc:title>
                        <dc:creator>Ada Lovelace</dc:creator>
                        <dc:creator>Alan Turing</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="cover" href="images/front%20cover.png" media-type="image/png" properties="cover-image"/>
                        <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch3" href="text/ch3.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                        <itemref idref="ch3"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "OEBPS/images/front cover.png" to fakeCoverBytes
            )
        )

        val coverDest = File(tempFolder.root, "covers/book1.png")
        val metadata = extractor.extract(epubFile, "fallback_name.epub", coverDest)

        assertEquals("The Art of Typography", metadata.title)
        assertEquals("Ada Lovelace, Alan Turing", metadata.author)
        assertEquals(3, metadata.totalUnits)
        assertEquals(coverDest.absolutePath, metadata.coverPath)
        assertNotNull(writtenBytes)
        assertArrayEquals(fakeCoverBytes, writtenBytes)
    }

    @Test
    fun `extract parses EPUB 2 meta cover tag`() = runTest {
        val fakeCoverBytes = byteArrayOf(1, 2, 3, 4)
        val extractor = EpubMetadataExtractor { bytes, destination ->
            destination.parentFile?.mkdirs()
            destination.writeBytes(bytes)
            destination.absolutePath
        }

        val epubFile = createZipArchive(
            "sample_v2.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version="1.0"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "content.opf" to """
                    <?xml version="1.0"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Moby-Dick</dc:title>
                        <dc:creator>Herman Melville</dc:creator>
                        <meta name="cover" content="cover-img"/>
                      </metadata>
                      <manifest>
                        <item id="cover-img" href="cover.jpg" media-type="image/jpeg"/>
                        <item id="p1" href="p1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="p1"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "cover.jpg" to fakeCoverBytes
            )
        )

        val coverDest = File(tempFolder.root, "covers/book2.png")
        val metadata = extractor.extract(epubFile, "moby.epub", coverDest)

        assertEquals("Moby-Dick", metadata.title)
        assertEquals("Herman Melville", metadata.author)
        assertEquals(1, metadata.totalUnits)
        assertEquals(coverDest.absolutePath, metadata.coverPath)
    }

    @Test
    fun `extract falls back to cleaned filename when title and cover are absent`() = runTest {
        val extractor = EpubMetadataExtractor { _, _ -> null }

        val epubFile = createZipArchive(
            "minimal.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="book.opf"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "book.opf" to """
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"/>
                      <manifest/>
                      <spine/>
                    </package>
                """.trimIndent().toByteArray()
            )
        )

        val metadata = extractor.extract(
            epubFile = epubFile,
            fallbackDisplayName = "My_Draft_Novel.epub",
            coverDestination = File(tempFolder.root, "covers/none.png")
        )

        assertEquals("My Draft Novel", metadata.title)
        assertNull(metadata.author)
        assertEquals(1, metadata.totalUnits)
        assertNull(metadata.coverPath)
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
