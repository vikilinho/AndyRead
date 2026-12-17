package com.andyread.domain.model

data class InBookSearchResult(
    val id: String,
    val unitIndex: Int,
    val chapterOrPageTitle: String,
    val snippet: String,
    val matchQuery: String,
    val matchOffsetInUnit: Int = 0,
    val matchOccurrenceInUnit: Int = 0
)

enum class ReaderErrorKind {
    PASSWORD_PROTECTED,
    CORRUPTED_FILE,
    MISSING_FILE,
    UNKNOWN
}
