package com.andyread.data.local.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.andyread.domain.model.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

data class CopiedBookFile(
    val file: File,
    val format: BookFormat,
    val originalDisplayName: String,
    val fileSizeBytes: Long
)

class BookFileManager(
    private val context: Context
) {
    private val booksDir: File
        get() = File(context.filesDir, BOOKS_DIR_NAME).apply { mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, COVERS_DIR_NAME).apply { mkdirs() }

    val epubCacheBaseDir: File
        get() = File(context.cacheDir, EPUB_CACHE_DIR_NAME).apply { mkdirs() }

    fun coverFileFor(bookId: String): File = File(coversDir, "$bookId.png")

    suspend fun copyDocumentToInternalStorage(
        uri: Uri,
        bookId: String
    ): CopiedBookFile = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver

        // Persist read permission when supported by the SAF document provider.
        runCatching {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val mimeType = resolver.getType(uri)
        val displayName = queryDisplayName(uri) ?: "Untitled"

        val tempFile = File(booksDir, "$bookId.tmp")
        try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            } ?: throw IOException("Unable to open input stream for URI: $uri")

            if (tempFile.length() == 0L) {
                throw IOException("Selected file is empty.")
            }

            val detectedFormat = BookFormat.fromMimeTypeOrExtension(mimeType, displayName)
                ?: detectFormatFromMagicBytes(tempFile)
                ?: throw UnsupportedOperationException(
                    "Unsupported book format. Only EPUB and PDF files are supported."
                )

            val targetFile = File(booksDir, "$bookId.${detectedFormat.extension}")
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            CopiedBookFile(
                file = targetFile,
                format = detectedFormat,
                originalDisplayName = displayName,
                fileSizeBytes = targetFile.length()
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    suspend fun deleteBookFiles(
        bookId: String? = null,
        filePath: String?,
        coverPath: String?
    ) = withContext(Dispatchers.IO) {
        filePath?.let { path ->
            runCatching { File(path).takeIf { it.exists() }?.delete() }
        }
        coverPath?.let { path ->
            runCatching { File(path).takeIf { it.exists() }?.delete() }
        }
        bookId?.let { id ->
            runCatching { File(epubCacheBaseDir, id).takeIf { it.exists() }?.deleteRecursively() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun detectFormatFromMagicBytes(file: File): BookFormat? {
        val header = ByteArray(5)
        val bytesRead = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (bytesRead < 4) return null

        val isPdf = header[0] == '%'.code.toByte() &&
            header[1] == 'P'.code.toByte() &&
            header[2] == 'D'.code.toByte() &&
            header[3] == 'F'.code.toByte()
        if (isPdf) return BookFormat.PDF

        val isZip = header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
        if (isZip) return BookFormat.EPUB

        return null
    }

    companion object {
        private const val BOOKS_DIR_NAME = "books"
        private const val COVERS_DIR_NAME = "covers"
        private const val EPUB_CACHE_DIR_NAME = "epub_cache"
        private const val DEFAULT_BUFFER_SIZE = 16 * 1024
    }
}
