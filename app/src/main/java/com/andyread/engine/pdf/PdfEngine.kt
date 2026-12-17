package com.andyread.engine.pdf

import android.graphics.Bitmap
import java.io.Closeable
import java.io.File

/**
 * Contract for the Phase 2 high-performance tiled PDF rendering engine.
 */
interface PdfEngine : Closeable {
    val pageCount: Int

    suspend fun open(file: File)

    suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int,
        invertForNightMode: Boolean = false
    ): Bitmap
}
