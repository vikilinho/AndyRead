package com.andyread.ui.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class WordDefinitionEntry(
    val partOfSpeech: String,
    val definition: String,
    val example: String?
)

data class WordLookupUiState(
    val word: String,
    val phonetic: String? = null,
    val entries: List<WordDefinitionEntry> = emptyList(),
    val isLoading: Boolean = true,
    val fallbackMessage: String? = null
)

/**
 * Lightweight, dependency-free dictionary lookup service with strict timeouts and graceful
 * offline fallback for AndyRead's inline floating Word Lookup card.
 */
class WordLookupService {

    suspend fun lookup(rawWord: String): WordLookupUiState = withContext(Dispatchers.IO) {
        val word = normalizeLookupWord(rawWord)
        if (word.isEmpty()) {
            return@withContext WordLookupUiState(
                word = rawWord.trim(),
                isLoading = false,
                fallbackMessage = "Select a single word to look up its definition."
            )
        }

        val result = runCatching {
            val encoded = URLEncoder.encode(word.lowercase(), Charsets.UTF_8.name())
            val url = URL("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 4_000
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (connection.responseCode !in 200..299) {
                    return@runCatching WordLookupUiState(
                        word = word,
                        isLoading = false,
                        fallbackMessage = "No instant dictionary entry found for \"$word\". Use Define / Translate or Web Lookup below."
                    )
                }
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseDictionaryApiJson(word, body)
            } finally {
                connection.disconnect()
            }
        }

        result.getOrElse {
            WordLookupUiState(
                word = word,
                isLoading = false,
                fallbackMessage = "Offline or lookup unavailable. Use Define / Translate or Web Lookup below."
            )
        }
    }

    companion object {
        private val EDGE_PUNCTUATION_REGEX = Regex("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$")

        fun normalizeLookupWord(raw: String): String {
            val trimmed = raw.trim().replace(EDGE_PUNCTUATION_REGEX, "")
            return trimmed.split(Regex("\\s+")).firstOrNull()?.take(48).orEmpty()
        }

        @Suppress("UNCHECKED_CAST")
        internal fun parseDictionaryApiJson(word: String, json: String): WordLookupUiState {
            val parsed = MinimalJsonParser(json).parseValue() as? List<*>
                ?: return WordLookupUiState(
                    word = word,
                    isLoading = false,
                    fallbackMessage = "No definition found for \"$word\"."
                )

            val firstObj = parsed.firstOrNull() as? Map<String, Any?>
                ?: return WordLookupUiState(
                    word = word,
                    isLoading = false,
                    fallbackMessage = "No definition found for \"$word\"."
                )

            val resolvedWord = (firstObj["word"] as? String)?.takeIf { it.isNotBlank() } ?: word
            var phonetic = (firstObj["phonetic"] as? String)?.takeIf { it.isNotBlank() }
            if (phonetic == null) {
                val phonetics = firstObj["phonetics"] as? List<*>
                phonetic = phonetics?.firstNotNullOfOrNull { item ->
                    ((item as? Map<*, *>)?.get("text") as? String)?.takeIf { it.isNotBlank() }
                }
            }

            val entries = mutableListOf<WordDefinitionEntry>()
            val meanings = firstObj["meanings"] as? List<*>
            if (meanings != null) {
                for (meaningRaw in meanings) {
                    val meaning = meaningRaw as? Map<*, *> ?: continue
                    val pos = (meaning["partOfSpeech"] as? String)?.takeIf { it.isNotBlank() } ?: "definition"
                    val defs = meaning["definitions"] as? List<*> ?: continue
                    for (defRaw in defs.take(2)) {
                        val defObj = defRaw as? Map<*, *> ?: continue
                        val defText = (defObj["definition"] as? String)?.trim().orEmpty()
                        val example = (defObj["example"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        if (defText.isNotEmpty()) {
                            entries += WordDefinitionEntry(
                                partOfSpeech = pos,
                                definition = defText,
                                example = example
                            )
                        }
                        if (entries.size >= 4) break
                    }
                    if (entries.size >= 4) break
                }
            }

            return if (entries.isNotEmpty()) {
                WordLookupUiState(
                    word = resolvedWord,
                    phonetic = phonetic,
                    entries = entries,
                    isLoading = false,
                    fallbackMessage = null
                )
            } else {
                WordLookupUiState(
                    word = resolvedWord,
                    phonetic = phonetic,
                    isLoading = false,
                    fallbackMessage = "No definition found for \"$resolvedWord\"."
                )
            }
        }
    }
}

/**
 * Minimal pure-Kotlin RFC 8259 JSON parser (zero external dependencies, JVM unit-testable
 * without Android `org.json` stubs).
 */
private class MinimalJsonParser(private val src: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= src.length) return null
        return when (src[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> consumeLiteral("true", true)
            'f' -> consumeLiteral("false", false)
            'n' -> consumeLiteral("null", null)
            else -> parseNumber()
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (pos < src.length && src[pos] == '}') {
            pos++
            return map
        }
        while (pos < src.length) {
            skipWhitespace()
            if (pos >= src.length || src[pos] != '"') break
            val key = parseString()
            skipWhitespace()
            if (pos < src.length && src[pos] == ':') pos++
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            if (pos < src.length && src[pos] == ',') {
                pos++
            } else if (pos < src.length && src[pos] == '}') {
                pos++
                break
            } else {
                break
            }
        }
        return map
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val list = mutableListOf<Any?>()
        skipWhitespace()
        if (pos < src.length && src[pos] == ']') {
            pos++
            return list
        }
        while (pos < src.length) {
            list += parseValue()
            skipWhitespace()
            if (pos < src.length && src[pos] == ',') {
                pos++
            } else if (pos < src.length && src[pos] == ']') {
                pos++
                break
            } else {
                break
            }
        }
        return list
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < src.length) {
            val ch = src[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= src.length) break
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= src.length) {
                                val hex = src.substring(pos, pos + 4)
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun parseNumber(): Number {
        val start = pos
        while (pos < src.length && src[pos] in "-+0123456789.eE") pos++
        val token = src.substring(start, pos)
        return token.toLongOrNull() ?: token.toDoubleOrNull() ?: 0
    }

    private fun consumeLiteral(expected: String, result: Any?): Any? {
        if (src.startsWith(expected, pos)) {
            pos += expected.length
            return result
        }
        pos++
        return null
    }

    private fun skipWhitespace() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }
}
