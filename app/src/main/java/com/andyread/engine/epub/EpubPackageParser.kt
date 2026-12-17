package com.andyread.engine.epub

import com.andyread.domain.model.TocItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

data class EpubSpineItem(
    val index: Int,
    val id: String,
    val relativePath: String,
    val title: String
)

data class PreparedEpubBook(
    val bookId: String,
    val extractedRoot: File,
    val continuousHtmlFile: File,
    val continuousDocumentUrl: String,
    val spineItems: List<EpubSpineItem>,
    val tocItems: List<TocItem>
)

/**
 * Extracts an EPUB archive into an internal cache directory, parses its `.opf` spine and
 * EPUB 3 (`nav`) / EPUB 2 (`ncx`) Table of Contents, and builds a continuous single-document
 * HTML5 scroll container ready for `WebViewAssetLoader`.
 */
class EpubPackageParser(
    private val assembler: EpubDocumentAssembler = EpubDocumentAssembler()
) {
    private data class ManifestEntry(
        val id: String,
        val resolvedPath: String,
        val mediaType: String,
        val properties: Set<String>
    )

    suspend fun prepare(
        bookId: String,
        epubFile: File,
        epubCacheBaseDir: File
    ): PreparedEpubBook = withContext(Dispatchers.IO) {
        val extractedRoot = File(epubCacheBaseDir, bookId)
        val markerFile = File(extractedRoot, CACHE_MARKER_FILE)
        val expectedSignature = "${epubFile.length()}:${epubFile.lastModified()}:$ASSEMBLER_SCHEMA_VERSION"
        val continuousHtmlFile = File(extractedRoot, CONTINUOUS_HTML_FILE)

        val needsExtraction = !markerFile.exists() ||
            runCatching { markerFile.readText().trim() }.getOrNull() != expectedSignature

        if (needsExtraction) {
            if (extractedRoot.exists()) {
                extractedRoot.deleteRecursively()
            }
            extractedRoot.mkdirs()
            extractZipSafely(epubFile = epubFile, destinationDir = extractedRoot)
        }

        val opfRelativePath = findOpfRelativePath(extractedRoot)
            ?: throw IllegalStateException("Valid OPF package document not found in EPUB archive.")

        val opfFile = resolveSafeChildFile(extractedRoot, opfRelativePath)
            ?: throw IllegalStateException("OPF file missing at $opfRelativePath")

        val opfDoc = parseXml(opfFile.readBytes())
        val manifest = parseManifest(opfDoc, opfRelativePath)
        val manifestById = manifest.associateBy { it.id }

        val spinePaths = parseSpine(opfDoc, manifestById)
        if (spinePaths.isEmpty()) {
            throw IllegalStateException("EPUB spine contains no readable chapters.")
        }

        val spineIndexByNormalizedPath = spinePaths.mapIndexed { idx, entry ->
            normalizePathSegments(entry.resolvedPath).lowercase() to idx
        }.toMap()

        val rawTocItems = parseTableOfContents(
            extractedRoot = extractedRoot,
            opfDoc = opfDoc,
            manifest = manifest,
            manifestById = manifestById,
            spineIndexByPath = spineIndexByNormalizedPath
        )

        val firstTitleBySpineIndex = mutableMapOf<Int, String>()
        for (item in rawTocItems) {
            if (item.unitIndex !in firstTitleBySpineIndex && item.title.isNotBlank()) {
                firstTitleBySpineIndex[item.unitIndex] = item.title
            }
        }

        val spineItems = spinePaths.mapIndexed { index, entry ->
            val fallbackTitle = extractHtmlTitle(resolveSafeChildFile(extractedRoot, entry.resolvedPath))
                ?: "Section ${index + 1}"
            EpubSpineItem(
                index = index,
                id = entry.id,
                relativePath = entry.resolvedPath,
                title = firstTitleBySpineIndex[index] ?: fallbackTitle
            )
        }

        val finalTocItems = if (rawTocItems.isNotEmpty()) {
            rawTocItems
        } else {
            spineItems.map { spine ->
                TocItem(
                    id = "spine_${spine.index}",
                    title = spine.title,
                    unitIndex = spine.index,
                    anchor = null,
                    depth = 0
                )
            }
        }

        val assetBaseUrl = "$ASSET_HOST_PREFIX$bookId/"

        if (needsExtraction || !continuousHtmlFile.exists()) {
            assembler.assemble(
                extractedRoot = extractedRoot,
                spineItems = spineItems,
                assetBaseUrl = assetBaseUrl,
                outputFile = continuousHtmlFile
            )
            markerFile.writeText(expectedSignature)
        }

        PreparedEpubBook(
            bookId = bookId,
            extractedRoot = extractedRoot,
            continuousHtmlFile = continuousHtmlFile,
            continuousDocumentUrl = "$assetBaseUrl$CONTINUOUS_HTML_FILE",
            spineItems = spineItems,
            tocItems = finalTocItems
        )
    }

    private fun extractZipSafely(epubFile: File, destinationDir: File) {
        val destCanonical = destinationDir.canonicalPath
        ZipFile(epubFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val normalizedName = normalizePathSegments(entry.name.replace('\\', '/'))
                if (normalizedName.isEmpty()) continue

                val outFile = File(destinationDir, normalizedName)
                val outCanonical = outFile.canonicalPath
                if (!outCanonical.startsWith("$destCanonical${File.separator}")) {
                    continue // Zip Slip protection
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output, bufferSize = 16 * 1024)
                        }
                    }
                }
            }
        }
    }

    private fun findOpfRelativePath(extractedRoot: File): String? {
        val containerFile = resolveSafeChildFile(extractedRoot, "META-INF/container.xml")
        if (containerFile != null && containerFile.exists()) {
            val doc = runCatching { parseXml(containerFile.readBytes()) }.getOrNull()
            if (doc != null) {
                val rootFiles = doc.getElementsByTagNameNS("*", "rootfile")
                for (i in 0 until rootFiles.length) {
                    val el = rootFiles.item(i) as? Element ?: continue
                    val fullPath = el.getAttribute("full-path").trim()
                    if (fullPath.isNotEmpty()) {
                        return normalizePathSegments(decodeUriPath(fullPath))
                    }
                }
            }
        }
        return extractedRoot.walkTopDown()
            .firstOrNull { it.isFile && it.extension.equals("opf", ignoreCase = true) }
            ?.relativeTo(extractedRoot)
            ?.path
            ?.replace('\\', '/')
    }

    private fun parseManifest(opfDoc: Document, opfRelativePath: String): List<ManifestEntry> {
        val items = mutableListOf<ManifestEntry>()
        val nodes = opfDoc.getElementsByTagNameNS("*", "item")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val id = el.getAttribute("id").trim()
            val href = el.getAttribute("href").trim()
            if (href.isEmpty()) continue
            val mediaType = el.getAttribute("media-type").trim().lowercase()
            val properties = el.getAttribute("properties")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .toSet()

            items += ManifestEntry(
                id = id,
                resolvedPath = resolveRelativePath(opfRelativePath, href),
                mediaType = mediaType,
                properties = properties
            )
        }
        return items
    }

    private fun parseSpine(
        opfDoc: Document,
        manifestById: Map<String, ManifestEntry>
    ): List<ManifestEntry> {
        val spineNodes = opfDoc.getElementsByTagNameNS("*", "spine")
        if (spineNodes.length == 0) return emptyList()
        val spineEl = spineNodes.item(0) as? Element ?: return emptyList()
        val itemRefs = spineEl.getElementsByTagNameNS("*", "itemref")

        val results = mutableListOf<ManifestEntry>()
        for (i in 0 until itemRefs.length) {
            val itemRef = itemRefs.item(i) as? Element ?: continue
            val idref = itemRef.getAttribute("idref").trim()
            val manifestItem = manifestById[idref] ?: continue
            results += manifestItem
        }
        return results
    }

    private fun parseTableOfContents(
        extractedRoot: File,
        opfDoc: Document,
        manifest: List<ManifestEntry>,
        manifestById: Map<String, ManifestEntry>,
        spineIndexByPath: Map<String, Int>
    ): List<TocItem> {
        // 1. EPUB 3 nav document (properties="nav")
        val navItem = manifest.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navFile = resolveSafeChildFile(extractedRoot, navItem.resolvedPath)
            if (navFile != null && navFile.exists()) {
                val parsed = parseEpub3Nav(navFile, navItem.resolvedPath, spineIndexByPath)
                if (parsed.isNotEmpty()) return parsed
            }
        }

        // 2. EPUB 2 NCX document
        val spineEl = opfDoc.getElementsByTagNameNS("*", "spine").item(0) as? Element
        val tocId = spineEl?.getAttribute("toc")?.trim().orEmpty()
        val ncxItem = manifestById[tocId]
            ?: manifest.firstOrNull { it.mediaType == "application/x-dtbncx+xml" || it.resolvedPath.endsWith(".ncx", ignoreCase = true) }

        if (ncxItem != null) {
            val ncxFile = resolveSafeChildFile(extractedRoot, ncxItem.resolvedPath)
            if (ncxFile != null && ncxFile.exists()) {
                val parsed = parseEpub2Ncx(ncxFile, ncxItem.resolvedPath, spineIndexByPath)
                if (parsed.isNotEmpty()) return parsed
            }
        }

        return emptyList()
    }

    private fun parseEpub3Nav(
        navFile: File,
        navRelativePath: String,
        spineIndexByPath: Map<String, Int>
    ): List<TocItem> {
        val doc = runCatching { parseXml(navFile.readBytes()) }.getOrNull() ?: return emptyList()
        val navNodes = doc.getElementsByTagNameNS("*", "nav")
        var tocNav: Element? = null

        for (i in 0 until navNodes.length) {
            val navEl = navNodes.item(i) as? Element ?: continue
            val epubType = navEl.getAttributeNS("http://www.idpf.org/2007/ops", "type")
                .ifBlank { navEl.getAttribute("epub:type") }
                .ifBlank { navEl.getAttribute("type") }
            if (epubType.split(Regex("\\s+")).any { it.equals("toc", ignoreCase = true) }) {
                tocNav = navEl
                break
            }
            if (tocNav == null) {
                tocNav = navEl
            }
        }

        val rootNav = tocNav ?: return emptyList()
        val results = mutableListOf<TocItem>()

        fun walkList(parent: Element, depth: Int) {
            val children = parent.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i) as? Element ?: continue
                val localName = (child.localName ?: child.tagName).lowercase()
                when (localName) {
                    "ol", "ul" -> walkList(child, depth)
                    "li" -> {
                        var directAnchor: Element? = null
                        val subLists = mutableListOf<Element>()
                        val liChildren = child.childNodes
                        for (j in 0 until liChildren.length) {
                            val liChild = liChildren.item(j) as? Element ?: continue
                            val liChildName = (liChild.localName ?: liChild.tagName).lowercase()
                            when (liChildName) {
                                "a" -> if (directAnchor == null) directAnchor = liChild
                                "ol", "ul" -> subLists += liChild
                            }
                        }

                        if (directAnchor != null) {
                            val label = directAnchor.textContent?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                            val href = directAnchor.getAttribute("href").trim()
                            if (label.isNotEmpty() && href.isNotEmpty()) {
                                val (filePart, anchorPart) = splitHref(href)
                                val resolved = resolveRelativePath(navRelativePath, filePart).lowercase()
                                val spineIndex = spineIndexByPath[resolved]
                                if (spineIndex != null) {
                                    results += TocItem(
                                        id = "nav_${results.size}",
                                        title = label,
                                        unitIndex = spineIndex,
                                        anchor = anchorPart,
                                        depth = depth
                                    )
                                }
                            }
                        }

                        subLists.forEach { walkList(it, depth + 1) }
                    }
                }
            }
        }

        walkList(rootNav, 0)
        return results
    }

    private fun parseEpub2Ncx(
        ncxFile: File,
        ncxRelativePath: String,
        spineIndexByPath: Map<String, Int>
    ): List<TocItem> {
        val doc = runCatching { parseXml(ncxFile.readBytes()) }.getOrNull() ?: return emptyList()
        val navMap = doc.getElementsByTagNameNS("*", "navMap").item(0) as? Element ?: return emptyList()
        val results = mutableListOf<TocItem>()

        fun walkNavPoints(parent: Element, depth: Int) {
            val children = parent.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i) as? Element ?: continue
                val localName = (child.localName ?: child.tagName).lowercase()
                if (localName != "navpoint") continue

                val label = child.getElementsByTagNameNS("*", "text")
                    .item(0)?.textContent?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                val contentEl = child.getElementsByTagNameNS("*", "content").item(0) as? Element
                val src = contentEl?.getAttribute("src")?.trim().orEmpty()

                if (label.isNotEmpty() && src.isNotEmpty()) {
                    val (filePart, anchorPart) = splitHref(src)
                    val resolved = resolveRelativePath(ncxRelativePath, filePart).lowercase()
                    val spineIndex = spineIndexByPath[resolved]
                    if (spineIndex != null) {
                        results += TocItem(
                            id = "ncx_${results.size}",
                            title = label,
                            unitIndex = spineIndex,
                            anchor = anchorPart,
                            depth = depth
                        )
                    }
                }

                walkNavPoints(child, depth + 1)
            }
        }

        walkNavPoints(navMap, 0)
        return results
    }

    private fun extractHtmlTitle(file: File?): String? {
        if (file == null || !file.exists()) return null
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val match = TITLE_TAG_REGEX.find(content) ?: return null
        return match.groupValues[1]
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .takeIf { it.isNotEmpty() }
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

    companion object {
        const val ASSET_HOST_PREFIX = "https://appassets.androidplatform.net/epub/"
        const val CONTINUOUS_HTML_FILE = "__andyread_continuous.html"
        private const val CACHE_MARKER_FILE = ".andyread_cache_meta"
        private const val ASSEMBLER_SCHEMA_VERSION = 6

        private val TITLE_TAG_REGEX = Regex(
            "<title[^>]*>(.*?)</title>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        fun splitHref(href: String): Pair<String, String?> {
            val withoutQuery = href.substringBefore('?')
            val hashIdx = withoutQuery.indexOf('#')
            return if (hashIdx >= 0) {
                val filePart = withoutQuery.substring(0, hashIdx)
                val anchorPart = withoutQuery.substring(hashIdx + 1).takeIf { it.isNotBlank() }
                filePart to anchorPart
            } else {
                withoutQuery to null
            }
        }

        fun decodeUriPath(raw: String): String =
            runCatching {
                URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8.name())
            }.getOrDefault(raw).replace('\\', '/')

        fun resolveRelativePath(baseFilePath: String, relativeHref: String): String {
            val cleaned = decodeUriPath(relativeHref.substringBefore('#').substringBefore('?'))
            val baseDir = baseFilePath.substringBeforeLast('/', missingDelimiterValue = "")
            val combined = if (baseDir.isEmpty() || cleaned.startsWith("/")) {
                cleaned.trimStart('/')
            } else {
                "$baseDir/$cleaned"
            }
            return normalizePathSegments(combined)
        }

        fun normalizePathSegments(path: String): String {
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

        fun resolveSafeChildFile(root: File, relativePath: String): File? {
            val normalized = normalizePathSegments(relativePath)
            if (normalized.isEmpty()) return null
            val candidate = File(root, normalized)
            val rootCanonical = root.canonicalPath
            val candidateCanonical = candidate.canonicalPath
            if (!candidateCanonical.startsWith("$rootCanonical${File.separator}")) {
                return null
            }
            if (candidate.exists()) return candidate

            // Case-insensitive fallback for EPUBs authored on case-insensitive filesystems
            val lowerTarget = normalized.lowercase()
            return root.walkTopDown().firstOrNull { file ->
                file.isFile && file.relativeTo(root).path.replace('\\', '/').lowercase() == lowerTarget
            }
        }
    }
}
