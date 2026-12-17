package com.andyread.engine.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.andyread.domain.model.ExtractedBookMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Extracts PDF metadata (page count, normalized title) and renders page 0
 * into a cached PNG thumbnail inside internal storage.
 */
class PdfMetadataExtractor {

    suspend fun extract(
        pdfFile: File,
        fallbackDisplayName: String,
        coverDestination: File
    ): ExtractedBookMetadata = withContext(Dispatchers.IO) {
        val cleanedTitle = cleanFilenameToTitle(fallbackDisplayName)

        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount
                    var savedCoverPath: String? = null

                    if (pageCount > 0) {
                        savedCoverPath = renderFirstPageThumbnail(renderer, coverDestination)
                    }

                    ExtractedBookMetadata(
                        title = cleanedTitle,
                        author = null,
                        totalUnits = max(pageCount, 1),
                        coverPath = savedCoverPath
                    )
                }
            }
        } catch (se: SecurityException) {
            throw IllegalStateException("This PDF is password-protected and cannot be opened.", se)
        } catch (ioe: java.io.IOException) {
            throw IllegalStateException("This PDF file appears to be corrupted or unreadable.", ioe)
        }
    }

    private fun renderFirstPageThumbnail(
        renderer: PdfRenderer,
        coverDestination: File
    ): String? {
        return runCatching {
            renderer.openPage(0).use { page ->
                val sourceWidth = max(page.width, 1)
                val sourceHeight = max(page.height, 1)

                val widthScale = MAX_COVER_WIDTH_PX.toFloat() / sourceWidth.toFloat()
                val heightScale = MAX_COVER_HEIGHT_PX.toFloat() / sourceHeight.toFloat()
                val scale = min(widthScale, heightScale).coerceIn(0.1f, 3.0f)

                val targetWidth = max((sourceWidth * scale).roundToInt(), 1)
                val targetHeight = max((sourceHeight * scale).roundToInt(), 1)

                val bitmap = Bitmap.createBitmap(
                    targetWidth,
                    targetHeight,
                    Bitmap.Config.ARGB_8888
                )
                try {
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(
                        bitmap,
                        null,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )

                    coverDestination.parentFile?.mkdirs()
                    val tempFile = File(coverDestination.parentFile, "${coverDestination.name}.tmp")
                    FileOutputStream(tempFile).use { output ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                        output.fd.sync()
                    }
                    if (coverDestination.exists()) {
                        coverDestination.delete()
                    }
                    if (!tempFile.renameTo(coverDestination)) {
                        tempFile.copyTo(coverDestination, overwrite = true)
                        tempFile.delete()
                    }
                    coverDestination.absolutePath
                } finally {
                    bitmap.recycle()
                }
            }
        }.getOrNull()
    }

    private fun cleanFilenameToTitle(rawName: String): String {
        val withoutExt = rawName
            .substringAfterLast('/')
            .replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
            .trim()
        if (withoutExt.isBlank()) return "Untitled PDF"
        return if (!withoutExt.contains(' ') && withoutExt.contains('_')) {
            withoutExt.replace('_', ' ').trim()
        } else {
            withoutExt
        }
    }

    companion object {
        private const val MAX_COVER_WIDTH_PX = 480
        private const val MAX_COVER_HEIGHT_PX = 720
    }
}
