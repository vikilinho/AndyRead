package com.andyread.domain.model

data class Bookmark(
    val id: Long = 0L,
    val bookId: String,
    val unitIndex: Int,
    val offsetFraction: Float = 0f,
    val label: String,
    val createdAt: Long
)

data class Highlight(
    val id: Long = 0L,
    val bookId: String,
    val unitIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String,
    val note: String? = null,
    val colorHex: Long = 0xFFFFE082L,
    val createdAt: Long
)
