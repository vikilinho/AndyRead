package com.andyread.engine.epub

import java.io.Closeable
import java.io.File

data class EpubSpineChapter(
    val index: Int,
    val title: String?,
    val href: String,
    val xhtmlContent: String
)

/**
 * Contract for the Phase 2 native EPUB pagination & typography rendering engine.
 */
interface EpubEngine : Closeable {
    val spineCount: Int

    suspend fun open(file: File)

    suspend fun loadChapter(spineIndex: Int): EpubSpineChapter
}
