package com.andyread.engine.epub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.andyread.domain.model.ExtractedBookMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Decodes raw image bytes from an EPUB archive and writes a downscaled PNG thumbnail.
 * Abstracted to enable deterministic JVM unit testing without Android graphics bindings.
 */
fun interface CoverImageWriter {
    fun writePngCover(imageBytes: ByteArray, destination: File): String?
}

class AndroidCoverImageWriter : CoverImageWriter {
    override fun writePngCover(imageBytes: ByteArray, destination: File): String? {
        return runCatching {
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, boundsOptions)

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
                return null
            }

            val sampleSize = computeInSampleSize(
                width = boundsOptions.outWidth,
                height = boundsOptions.outHeight,
                reqWidth = MAX_COVER_WIDTH_PX,
                reqHeight = MAX_COVER_HEIGHT_PX
            )

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, decodeOptions)
                ?: return null

            val scaled = scaleDownIfNeeded(decoded)
            try {
                destination.parentFile?.mkdirs()
                val tempFile = File(destination.parentFile, "${destination.name}.tmp")
                FileOutputStream(tempFile).use { output ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, output)
                    output.fd.sync()
                }
                if (destination.exists()) {
                    destination.delete()
                }
                if (!tempFile.renameTo(destination)) {
                    tempFile.copyTo(destination, overwrite = true)
                    tempFile.delete()
                }
                destination.absolutePath
            } finally {
                if (scaled !== decoded) {
                    scaled.recycle()
                }
                decoded.recycle()
            }
        }.getOrNull()
    }

    private fun computeInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (
                (halfHeight / inSampleSize) >= reqHeight &&
                (halfWidth / inSampleSize) >= reqWidth
            ) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun scaleDownIfNeeded(source: Bitmap): Bitmap {
        if (source.width <= MAX_COVER_WIDTH_PX && source.height <= MAX_COVER_HEIGHT_PX) {
            return source
        }
        val scale = min(
            MAX_COVER_WIDTH_PX.toFloat() / source.width.toFloat(),
            MAX_COVER_HEIGHT_PX.toFloat() / source.height.toFloat()
        )
        val targetW = max((source.width * scale).roundToInt(), 1)
        val targetH = max((source.height * scale).roundToInt(), 1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    companion object {
        private const val MAX_COVER_WIDTH_PX = 540
        private const val MAX_COVER_HEIGHT_PX = 810
    }
}

/**
 * Parses an EPUB ZIP container (`META-INF/container.xml` -> `.opf` package document)
 * to extract title, author, spine item count, and cover artwork.
 */
class EpubMetadataExtractor(
    private val coverImageWriter: CoverImageWriter = AndroidCoverImageWriter()
) {
    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: Set<String>
    )

    suspend fun extract(
        epubFile: File,
        fallbackDisplayName: String,
        coverDestination: File
    ): ExtractedBookMetadata = withContext(Dispatchers.IO) {
        val fallbackTitle = cleanFilenameToTitle(fallbackDisplayName)

        ZipFile(epubFile).use { zip ->
            val opfPath = findOpfPath(zip)
                ?: return@withContext ExtractedBookMetadata(
                    title = fallbackTitle,
                    author = null,
                    totalUnits = 1,
                    coverPath = null
                )

            val opfEntry = findZipEntry(zip, opfPath)
                ?: return@withContext ExtractedBookMetadata(
                    title = fallbackTitle,
                    author = null,
                    totalUnits = 1,
                    coverPath = null
                )

            val opfBytes = zip.getInputStream(opfEntry).use { it.readBytes() }
            val opfDoc = parseXml(opfBytes)

            val title = extractFirstText(opfDoc, "title")?.takeIf { it.isNotBlank() }
                ?: fallbackTitle
            val authors = extractAllTexts(opfDoc, "creator")
            val author = authors.takeIf { it.isNotEmpty() }?.joinToString(", ")

            val manifestItems = parseManifest(opfDoc)
            val spineCount = countSpineItems(opfDoc)

            val coverHref = resolveCoverHref(opfDoc, manifestItems)
            val savedCoverPath = coverHref?.let { href ->
                val resolvedCoverPath = resolveRelativeZipPath(opfEntry.name, href)
                val coverEntry = findZipEntry(zip, resolvedCoverPath)
                if (coverEntry != null && coverEntry.size <= MAX_COVER_BYTES) {
                    val coverBytes = zip.getInputStream(coverEntry).use { it.readBytes() }
                    coverImageWriter.writePngCover(coverBytes, coverDestination)
                } else {
                    null
                }
            }

            ExtractedBookMetadata(
                title = title,
                author = author,
                totalUnits = max(spineCount, 1),
                coverPath = savedCoverPath
            )
        }
    }

    private fun findOpfPath(zip: ZipFile): String? {
        val containerEntry = findZipEntry(zip, CONTAINER_XML_PATH)
        if (containerEntry != null) {
            val containerBytes = zip.getInputStream(containerEntry).use { it.readBytes() }
            val doc = runCatching { parseXml(containerBytes) }.getOrNull()
            if (doc != null) {
                val rootFiles = doc.getElementsByTagNameNS("*", "rootfile")
                for (i in 0 until rootFiles.length) {
                    val element = rootFiles.item(i) as? Element ?: continue
                    val fullPath = element.getAttribute("full-path").trim()
                    if (fullPath.isNotEmpty()) {
                        return decodeAndNormalizePath(fullPath)
                    }
                }
            }
        }

        // Fallback: locate the first .opf entry in the archive if container.xml is malformed.
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory && entry.name.endsWith(".opf", ignoreCase = true)) {
                return entry.name
            }
        }
        return null
    }

    private fun parseManifest(opfDoc: Document): List<ManifestItem> {
        val items = mutableListOf<ManifestItem>()
        val manifestNodes = opfDoc.getElementsByTagNameNS("*", "item")
        for (i in 0 until manifestNodes.length) {
            val element = manifestNodes.item(i) as? Element ?: continue
            val id = element.getAttribute("id").trim()
            val href = element.getAttribute("href").trim()
            val mediaType = element.getAttribute("media-type").trim().lowercase()
            val properties = element.getAttribute("properties")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .toSet()
            if (href.isNotEmpty()) {
                items += ManifestItem(
                    id = id,
                    href = href,
                    mediaType = mediaType,
                    properties = properties
                )
            }
        }
        return items
    }

    private fun countSpineItems(opfDoc: Document): Int {
        val spineNodes = opfDoc.getElementsByTagNameNS("*", "spine")
        if (spineNodes.length == 0) return 0
        val spineElement = spineNodes.item(0) as? Element ?: return 0
        val itemRefs = spineElement.getElementsByTagNameNS("*", "itemref")
        return itemRefs.length
    }

    private fun resolveCoverHref(
        opfDoc: Document,
        manifestItems: List<ManifestItem>
    ): String? {
        // 1. EPUB 3 standard: properties="cover-image"
        manifestItems.firstOrNull { item ->
            "cover-image" in item.properties && item.mediaType.startsWith("image/")
        }?.let { return it.href }

        // 2. EPUB 2 standard: <meta name="cover" content="item-id" />
        val metaNodes = opfDoc.getElementsByTagNameNS("*", "meta")
        val manifestById = manifestItems.associateBy { it.id }
        for (i in 0 until metaNodes.length) {
            val element = metaNodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name").trim()
            if (name.equals("cover", ignoreCase = true)) {
                val content = element.getAttribute("content").trim()
                if (content.isNotEmpty()) {
                    val matchedById = manifestById[content]
                    if (matchedById != null && matchedById.mediaType.startsWith("image/")) {
                        return matchedById.href
                    }
                    val matchedByHref = manifestItems.firstOrNull {
                        it.href.equals(content, ignoreCase = true) && it.mediaType.startsWith("image/")
                    }
                    if (matchedByHref != null) {
                        return matchedByHref.href
                    }
                }
            }
        }

        // 3. Heuristic fallback: image item with "cover" in id or href
        return manifestItems.firstOrNull { item ->
            item.mediaType.startsWith("image/") &&
                (item.id.contains("cover", ignoreCase = true) ||
                    item.href.contains("cover", ignoreCase = true))
        }?.href
    }

    private fun extractFirstText(doc: Document, localName: String): String? {
        val nodes = doc.getElementsByTagNameNS("*", localName)
        for (i in 0 until nodes.length) {
            val text = nodes.item(i)?.textContent?.trim()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private fun extractAllTexts(doc: Document, localName: String): List<String> {
        val results = mutableListOf<String>()
        val nodes = doc.getElementsByTagNameNS("*", localName)
        for (i in 0 until nodes.length) {
            val text = nodes.item(i)?.textContent?.trim()
            if (!text.isNullOrBlank()) {
                results += text
            }
        }
        return results
    }

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", false)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun resolveRelativeZipPath(baseEntryPath: String, relativeHref: String): String {
        val cleanedHref = decodeAndNormalizePath(relativeHref.substringBefore('#').substringBefore('?'))
        val baseDir = baseEntryPath.substringBeforeLast('/', missingDelimiterValue = "")
        val combined = if (baseDir.isEmpty() || cleanedHref.startsWith("/")) {
            cleanedHref.trimStart('/')
        } else {
            "$baseDir/$cleanedHref"
        }
        return normalizePathSegments(combined)
    }

    private fun decodeAndNormalizePath(rawPath: String): String {
        val decoded = runCatching {
            URLDecoder.decode(rawPath.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrDefault(rawPath)
        return decoded.replace('\\', '/')
    }

    private fun normalizePathSegments(path: String): String {
        val stack = ArrayDeque<String>()
        for (segment in path.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(segment)
            }
        }
        return stack.joinToString("/")
    }

    private fun findZipEntry(zip: ZipFile, path: String): ZipEntry? {
        zip.getEntry(path)?.let { return it }
        val normalizedTarget = normalizePathSegments(decodeAndNormalizePath(path))
        zip.getEntry(normalizedTarget)?.let { return it }

        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.name.equals(normalizedTarget, ignoreCase = true)) {
                return entry
            }
        }
        return null
    }

    private fun cleanFilenameToTitle(rawName: String): String {
        val withoutExt = rawName
            .substringAfterLast('/')
            .replace(Regex("\\.epub$", RegexOption.IGNORE_CASE), "")
            .trim()
        if (withoutExt.isBlank()) return "Untitled EPUB"
        return if (!withoutExt.contains(' ') && withoutExt.contains('_')) {
            withoutExt.replace('_', ' ').trim()
        } else {
            withoutExt
        }
    }

    companion object {
        private const val CONTAINER_XML_PATH = "META-INF/container.xml"
        private const val MAX_COVER_BYTES = 15L * 1024L * 1024L // 15 MB safety guard
    }
}
