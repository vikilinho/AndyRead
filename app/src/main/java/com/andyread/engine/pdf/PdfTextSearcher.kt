package com.andyread.engine.pdf

import com.andyread.domain.model.InBookSearchResult
import com.andyread.engine.epub.EpubTextSearcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater

data class PdfSearchResponse(
    val results: List<InBookSearchResult>,
    val isScannedOrImageOnly: Boolean
)

/**
 * Lightweight, crash-safe asynchronous PDF page text indexer and searcher.
 *
 * Extracts text streams (`FlateDecode` and raw `BT ... ET` `Tj`/`TJ` operators) on `Dispatchers.Default`
 * without blocking the main thread or crashing on scanned image-only / malformed PDFs.
 * Also supports direct page-number jump queries (e.g. `"42"` or `"page 42"`).
 */
class PdfTextSearcher {

    private data class CachedPdfIndex(
        val pageTexts: List<String>,
        val hasExtractableText: Boolean
    )

    private val indexCache = ConcurrentHashMap<String, CachedPdfIndex>()

    suspend fun search(
        bookId: String,
        pdfFile: File,
        pageCount: Int,
        rawQuery: String,
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): PdfSearchResponse = withContext(Dispatchers.Default) {
        val query = rawQuery.trim()
        if (query.isEmpty() || pageCount <= 0) {
            return@withContext PdfSearchResponse(emptyList(), isScannedOrImageOnly = false)
        }

        val results = mutableListOf<InBookSearchResult>()

        // 1. Direct page number match (works instantaneously even on scanned image-only PDFs)
        val parsedPageNum = parseDirectPageQuery(query)
        if (parsedPageNum != null && parsedPageNum in 1..pageCount) {
            val idx = parsedPageNum - 1
            results += InBookSearchResult(
                id = "pdf_direct_page_$idx",
                unitIndex = idx,
                chapterOrPageTitle = "Page $parsedPageNum of $pageCount",
                snippet = "Jump directly to page $parsedPageNum",
                matchQuery = query
            )
        }

        if (query.length < 2 && parsedPageNum != null) {
            return@withContext PdfSearchResponse(results, isScannedOrImageOnly = false)
        }

        // 2. Lazily build/read cached per-page text index
        val index = indexCache[bookId] ?: run {
            val built = buildPdfTextIndexSafely(pdfFile, pageCount)
            indexCache[bookId] = built
            built
        }

        if (!index.hasExtractableText) {
            return@withContext PdfSearchResponse(
                results = results,
                isScannedOrImageOnly = true
            )
        }

        val lowerQuery = query.lowercase()
        for ((pageIndex, pageText) in index.pageTexts.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (results.size >= maxResults) break
            if (pageText.isEmpty()) continue

            val lowerText = pageText.lowercase()
            val matchIdx = lowerText.indexOf(lowerQuery)
            if (matchIdx >= 0) {
                val snippet = EpubTextSearcher.buildSnippet(pageText, matchIdx, query.length)
                results += InBookSearchResult(
                    id = "pdf_match_${pageIndex}_$matchIdx",
                    unitIndex = pageIndex,
                    chapterOrPageTitle = "Page ${pageIndex + 1} of $pageCount",
                    snippet = snippet,
                    matchQuery = query,
                    matchOffsetInUnit = matchIdx
                )
            }
        }

        PdfSearchResponse(
            results = results,
            isScannedOrImageOnly = false
        )
    }

    fun clearCacheForBook(bookId: String) {
        indexCache.remove(bookId)
    }

    private suspend fun buildPdfTextIndexSafely(
        pdfFile: File,
        pageCount: Int
    ): CachedPdfIndex {
        return try {
            if (!pdfFile.exists() || pdfFile.length() == 0L || pdfFile.length() > MAX_INDEXABLE_FILE_BYTES) {
                return CachedPdfIndex(emptyList(), hasExtractableText = false)
            }

            val bytes = withContext(Dispatchers.IO) { pdfFile.readBytes() }
            currentCoroutineContext().ensureActive()

            val pageTexts = extractPageTextsFromPdfBytes(bytes, pageCount)
            val hasText = pageTexts.any { it.length >= 3 }
            CachedPdfIndex(pageTexts = pageTexts, hasExtractableText = hasText)
        } catch (_: Throwable) {
            // Gracefully handle corrupted/encrypted/image-only PDFs without crashing
            CachedPdfIndex(emptyList(), hasExtractableText = false)
        }
    }

    internal fun extractPageTextsFromPdfBytes(bytes: ByteArray, pageCount: Int): List<String> {
        val rawLatin = String(bytes, Charsets.ISO_8859_1)

        // Parse indirect objects: "<objNum> <gen> obj ... endobj"
        val objectsByNum = HashMap<Int, Pair<Int, Int>>()
        OBJ_HEADER_REGEX.findAll(rawLatin).forEach { match ->
            val objNum = match.groupValues[1].toIntOrNull() ?: return@forEach
            val bodyStart = match.range.last + 1
            val endIdx = rawLatin.indexOf("endobj", startIndex = bodyStart)
            if (endIdx > bodyStart) {
                objectsByNum[objNum] = bodyStart to endIdx
            }
        }

        // Identify /Type /Page objects and map their /Contents stream refs
        val pageContentRefs = mutableListOf<List<Int>>()
        for ((_, range) in objectsByNum.entries.sortedBy { it.key }) {
            val dictText = rawLatin.substring(range.first, range.second.coerceAtMost(range.first + 4096))
            if (!PAGE_TYPE_REGEX.containsMatchIn(dictText)) continue
            if (PAGES_TYPE_REGEX.containsMatchIn(dictText)) continue

            val refs = parseContentsRefs(dictText)
            pageContentRefs += refs
        }

        if (pageContentRefs.isEmpty()) {
            // Fallback: scan all streams sequentially if page tree uses object streams (PDF 1.5+ ObjStm)
            val streamTexts = mutableListOf<String>()
            for ((_, range) in objectsByNum.entries.sortedBy { it.key }) {
                val extracted = extractTextFromObjectStream(bytes, rawLatin, range.first, range.second)
                if (extracted.isNotBlank()) {
                    streamTexts += extracted
                }
            }
            if (streamTexts.isEmpty()) return emptyList()
            val normalized = MutableList(pageCount) { "" }
            for (i in streamTexts.indices) {
                if (i < pageCount) {
                    normalized[i] = streamTexts[i]
                }
            }
            return normalized
        }

        val results = MutableList(pageCount) { "" }
        for (pageIdx in 0 until minOf(pageContentRefs.size, pageCount)) {
            val refs = pageContentRefs[pageIdx]
            val pageBuilder = StringBuilder()
            for (refObjNum in refs) {
                val objRange = objectsByNum[refObjNum] ?: continue
                val extracted = extractTextFromObjectStream(bytes, rawLatin, objRange.first, objRange.second)
                if (extracted.isNotBlank()) {
                    if (pageBuilder.isNotEmpty()) pageBuilder.append(' ')
                    pageBuilder.append(extracted)
                }
            }
            results[pageIdx] = WHITESPACE_REGEX.replace(pageBuilder.toString(), " ").trim()
        }
        return results
    }

    private fun parseContentsRefs(dictText: String): List<Int> {
        val arrayMatch = CONTENTS_ARRAY_REGEX.find(dictText)
        if (arrayMatch != null) {
            return OBJ_REF_REGEX.findAll(arrayMatch.groupValues[1])
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .toList()
        }
        val singleMatch = CONTENTS_SINGLE_REGEX.find(dictText)
        if (singleMatch != null) {
            val ref = singleMatch.groupValues[1].toIntOrNull()
            if (ref != null) return listOf(ref)
        }
        return emptyList()
    }

    private fun extractTextFromObjectStream(
        rawBytes: ByteArray,
        rawLatin: String,
        objStart: Int,
        objEnd: Int
    ): String {
        val streamKeywordIdx = rawLatin.indexOf("stream", startIndex = objStart)
        if (streamKeywordIdx < 0 || streamKeywordIdx >= objEnd) return ""

        val headerSlice = rawLatin.substring(objStart, streamKeywordIdx)
        val isFlate = headerSlice.contains("/FlateDecode")
        // Skip image XObjects immediately for speed
        if (headerSlice.contains("/Subtype") && headerSlice.contains("/Image")) return ""

        var dataStart = streamKeywordIdx + "stream".length
        if (dataStart < objEnd && rawBytes[dataStart] == '\r'.code.toByte()) dataStart++
        if (dataStart < objEnd && rawBytes[dataStart] == '\n'.code.toByte()) dataStart++

        val endStreamIdx = rawLatin.indexOf("endstream", startIndex = dataStart)
        if (endStreamIdx <= dataStart || endStreamIdx > objEnd) return ""

        var dataEnd = endStreamIdx
        while (dataEnd > dataStart && (rawBytes[dataEnd - 1] == '\n'.code.toByte() || rawBytes[dataEnd - 1] == '\r'.code.toByte())) {
            dataEnd--
        }
        val streamLength = dataEnd - dataStart
        if (streamLength <= 0 || streamLength > MAX_SINGLE_STREAM_BYTES) return ""

        val decodedStreamText = if (isFlate) {
            inflateSafely(rawBytes, dataStart, streamLength) ?: return ""
        } else {
            String(rawBytes, dataStart, streamLength, Charsets.ISO_8859_1)
        }

        if (!decodedStreamText.contains("BT") && !decodedStreamText.contains("Tj") && !decodedStreamText.contains("TJ")) {
            return ""
        }
        return extractPdfTextOperators(decodedStreamText)
    }

    private fun inflateSafely(source: ByteArray, offset: Int, length: Int): String? {
        val inflater = Inflater()
        return try {
            inflater.setInput(source, offset, length)
            val out = ByteArrayOutputStream(minOf(length * 2, 32 * 1024))
            val buffer = ByteArray(4096)
            var totalOut = 0
            while (!inflater.finished() && totalOut < MAX_INFLATED_STREAM_BYTES) {
                val count = inflater.inflate(buffer)
                if (count <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                    break
                }
                out.write(buffer, 0, count)
                totalOut += count
            }
            out.toString(Charsets.ISO_8859_1.name())
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    internal fun extractPdfTextOperators(contentStream: String): String {
        val sb = StringBuilder()
        var i = 0
        val n = contentStream.length

        while (i < n) {
            val btIdx = contentStream.indexOf("BT", startIndex = i)
            if (btIdx < 0) break
            val etIdx = contentStream.indexOf("ET", startIndex = btIdx + 2)
            val blockEnd = if (etIdx > btIdx) etIdx else n

            var pos = btIdx + 2
            while (pos < blockEnd) {
                val ch = contentStream[pos]
                if (ch == '(') {
                    val (decoded, nextPos) = readPdfLiteralString(contentStream, pos, blockEnd)
                    if (decoded.isNotEmpty()) {
                        sb.append(decoded)
                    }
                    pos = nextPos
                } else if (ch == 'T' && pos + 1 < blockEnd && (contentStream[pos + 1] == 'd' || contentStream[pos + 1] == 'D' || contentStream[pos + 1] == '*')) {
                    if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                    pos += 2
                } else if (ch == 'T' && pos + 1 < blockEnd && (contentStream[pos + 1] == 'j' || contentStream[pos + 1] == 'J')) {
                    if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                    pos += 2
                } else {
                    pos++
                }
            }
            if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
            i = blockEnd + 2
        }

        // Filter out non-printable garbage bytes while keeping standard readable text
        val filtered = buildString(sb.length) {
            for (c in sb) {
                if (c == ' ' || c == '\t' || c == '\n' || c.code in 32..126 || c.code in 160..255) {
                    append(c)
                }
            }
        }
        return WHITESPACE_REGEX.replace(filtered, " ").trim()
    }

    private fun readPdfLiteralString(src: String, startParen: Int, limit: Int): Pair<String, Int> {
        val out = StringBuilder()
        var depth = 0
        var i = startParen
        while (i < limit) {
            val c = src[i]
            if (c == '\\' && i + 1 < limit) {
                val next = src[i + 1]
                when (next) {
                    'n' -> { out.append(' '); i += 2 }
                    'r' -> { out.append(' '); i += 2 }
                    't' -> { out.append(' '); i += 2 }
                    'b', 'f' -> { i += 2 }
                    '(', ')', '\\' -> { out.append(next); i += 2 }
                    in '0'..'7' -> {
                        var octEnd = i + 2
                        while (octEnd < limit && octEnd < i + 4 && src[octEnd] in '0'..'7') octEnd++
                        val code = src.substring(i + 1, octEnd).toIntOrNull(8)
                        if (code != null && code in 32..255) out.append(code.toChar())
                        i = octEnd
                    }
                    else -> { out.append(next); i += 2 }
                }
                continue
            }
            if (c == '(') {
                if (depth > 0) out.append('(')
                depth++
            } else if (c == ')') {
                depth--
                if (depth == 0) return out.toString() to (i + 1)
                out.append(')')
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString() to limit
    }

    companion object {
        private const val DEFAULT_MAX_RESULTS = 100
        private const val MAX_INDEXABLE_FILE_BYTES = 48L * 1024L * 1024L // 48 MB guard
        private const val MAX_SINGLE_STREAM_BYTES = 4 * 1024 * 1024
        private const val MAX_INFLATED_STREAM_BYTES = 2 * 1024 * 1024

        private val PAGE_QUERY_REGEX = Regex("^(?:(?:page|p\\.?)\\s*)?(\\d{1,5})$", RegexOption.IGNORE_CASE)
        private val OBJ_HEADER_REGEX = Regex("(\\d+)\\s+\\d+\\s+obj\\b")
        private val PAGE_TYPE_REGEX = Regex("/Type\\s*/Page\\b")
        private val PAGES_TYPE_REGEX = Regex("/Type\\s*/Pages\\b")
        private val CONTENTS_ARRAY_REGEX = Regex("/Contents\\s*\\[([^\\]]+)]")
        private val CONTENTS_SINGLE_REGEX = Regex("/Contents\\s+(\\d+)\\s+\\d+\\s+R\\b")
        private val OBJ_REF_REGEX = Regex("(\\d+)\\s+\\d+\\s+R\\b")
        private val WHITESPACE_REGEX = Regex("\\s+")

        internal fun parseDirectPageQuery(query: String): Int? =
            PAGE_QUERY_REGEX.matchEntire(query.trim())?.groupValues?.get(1)?.toIntOrNull()
    }
}
