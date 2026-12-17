package com.andyread.domain.model

/**
 * Unified Table of Contents entry for both EPUB chapters/headings and PDF pages/sections.
 */
data class TocItem(
    val id: String,
    val title: String,
    val unitIndex: Int,
    val anchor: String? = null,
    val depth: Int = 0
)
