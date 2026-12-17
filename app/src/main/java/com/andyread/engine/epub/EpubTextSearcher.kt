package com.andyread.engine.epub

import com.andyread.domain.model.InBookSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Full-text in-book searcher for EPUBs.
 * Strips HTML tags and decodes entities cleanly on `Dispatchers.Default`, caches normalized
 * per-chapter text in memory for instant subsequent queries, and returns contextual snippets
 * with exact per-chapter occurrence indices so the WebView can jump and temporarily highlight
 * the exact matched phrase.
 */
class EpubTextSearcher {

    private val chapterTextCache = ConcurrentHashMap<String, String>()

    suspend fun search(
        preparedBook: PreparedEpubBook,
        rawQuery: String,
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): List<InBookSearchResult> = withContext(Dispatchers.Default) {
        val query = rawQuery.trim()
        if (query.length < MIN_QUERY_LENGTH) return@withContext emptyList()

        val results = mutableListOf<InBookSearchResult>()
        val lowerQuery = query.lowercase()

        for (spine in preparedBook.spineItems) {
            currentCoroutineContext().ensureActive()
            if (results.size >= maxResults) break

            val cacheKey = "${preparedBook.bookId}:${spine.index}"
            val plainText = chapterTextCache[cacheKey] ?: run {
                val chapterFile = EpubPackageParser.resolveSafeChildFile(
                    preparedBook.extractedRoot,
                    spine.relativePath
                )
                val extracted = extractPlainTextFromHtmlFile(chapterFile)
                chapterTextCache[cacheKey] = extracted
                extracted
            }

            if (plainText.isEmpty()) continue
            val lowerText = plainText.lowercase()

            var searchFrom = 0
            var occurrenceInChapter = 0
            while (results.size < maxResults) {
                currentCoroutineContext().ensureActive()
                val matchIdx = lowerText.indexOf(lowerQuery, startIndex = searchFrom)
                if (matchIdx < 0) break

                val snippet = buildSnippet(plainText, matchIdx, query.length)
                results += InBookSearchResult(
                    id = "epub_${spine.index}_${matchIdx}_$occurrenceInChapter",
                    unitIndex = spine.index,
                    chapterOrPageTitle = spine.title,
                    snippet = snippet,
                    matchQuery = query,
                    matchOffsetInUnit = matchIdx,
                    matchOccurrenceInUnit = occurrenceInChapter
                )

                occurrenceInChapter++
                searchFrom = matchIdx + query.length.coerceAtLeast(1)
            }
        }

        results
    }

    fun clearCacheForBook(bookId: String) {
        val prefix = "$bookId:"
        chapterTextCache.keys.removeAll { it.startsWith(prefix) }
    }

    companion object {
        private const val MIN_QUERY_LENGTH = 2
        private const val DEFAULT_MAX_RESULTS = 150
        private const val SNIPPET_BEFORE = 42
        private const val SNIPPET_AFTER = 68

        private val HEAD_REGEX = Regex("<head[^>]*>.*?</head>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val SCRIPT_REGEX = Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val STYLE_REGEX = Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val BLOCK_TAG_REGEX = Regex("</?(?:p|div|br|li|h[1-6]|tr|td|th|blockquote|section|article|hr)[^>]*>", RegexOption.IGNORE_CASE)
        private val ANY_TAG_REGEX = Regex("<[^>]+>")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")

        fun extractPlainTextFromHtmlFile(file: File?): String {
            if (file == null || !file.exists()) return ""
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return ""
            return stripHtmlToPlainText(raw)
        }

        fun stripHtmlToPlainText(html: String): String {
            if (html.isBlank()) return ""
            val cleaned = html
                .replace(HEAD_REGEX, " ")
                .replace(SCRIPT_REGEX, " ")
                .replace(STYLE_REGEX, " ")
                .replace(BLOCK_TAG_REGEX, " ")
                .replace(ANY_TAG_REGEX, "")

            val decoded = decodeHtmlEntities(cleaned)
            return WHITESPACE_REGEX.replace(decoded, " ").trim()
        }

        internal fun buildSnippet(text: String, matchStart: Int, matchLength: Int): String {
            val rawStart = (matchStart - SNIPPET_BEFORE).coerceAtLeast(0)
            val rawEnd = (matchStart + matchLength + SNIPPET_AFTER).coerceAtMost(text.length)

            val alignedStart = if (rawStart > 0) {
                val nextSpace = text.indexOf(' ', rawStart)
                if (nextSpace in (rawStart + 1) until matchStart) nextSpace + 1 else rawStart
            } else {
                0
            }

            val alignedEnd = if (rawEnd < text.length) {
                val prevSpace = text.lastIndexOf(' ', rawEnd)
                if (prevSpace > matchStart + matchLength) prevSpace else rawEnd
            } else {
                text.length
            }

            return buildString {
                if (alignedStart > 0) append("…")
                append(text.substring(alignedStart, alignedEnd).trim())
                if (alignedEnd < text.length) append("…")
            }
        }

        private fun decodeHtmlEntities(input: String): String {
            val named = input
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–")
                .replace("&rsquo;", "’")
                .replace("&lsquo;", "‘")
                .replace("&rdquo;", "”")
                .replace("&ldquo;", "“")
                .replace("&hellip;", "…")

            return NUMERIC_ENTITY_REGEX.replace(named) { match ->
                val raw = match.groupValues[1]
                val codePoint = runCatching {
                    if (raw.startsWith("x", ignoreCase = true)) {
                        raw.substring(1).toInt(16)
                    } else {
                        raw.toInt(10)
                    }
                }.getOrNull()
                if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                    String(Character.toChars(codePoint))
                } else {
                    ""
                }
            }
        }
    }
}
