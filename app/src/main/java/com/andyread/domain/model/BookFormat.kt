package com.andyread.domain.model

enum class BookFormat(
    val mimeType: String,
    val extension: String,
    val badgeLabel: String
) {
    EPUB(
        mimeType = "application/epub+zip",
        extension = "epub",
        badgeLabel = "EPUB"
    ),
    PDF(
        mimeType = "application/pdf",
        extension = "pdf",
        badgeLabel = "PDF"
    );

    companion object {
        fun fromMimeTypeOrExtension(mimeType: String?, fileName: String?): BookFormat? {
            when (mimeType?.lowercase()) {
                EPUB.mimeType -> return EPUB
                PDF.mimeType -> return PDF
            }
            val lowerName = fileName?.lowercase() ?: return null
            return when {
                lowerName.endsWith(".epub") -> EPUB
                lowerName.endsWith(".pdf") -> PDF
                else -> null
            }
        }
    }
}
