package com.andyread.data.local.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["title"]),
        Index(value = ["author"]),
        Index(value = ["lastOpenedAt"]),
        Index(value = ["addedAt"])
    ]
)
data class BookEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val author: String?,
    val format: String,
    val filePath: String,
    val coverPath: String?,
    val sourceUri: String?,
    val fileSizeBytes: Long,
    val totalUnits: Int,
    val addedAt: Long,
    val lastOpenedAt: Long?
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ReadingProgressEntity(
    @PrimaryKey
    val bookId: String,
    val currentUnitIndex: Int,
    val unitOffsetFraction: Float,
    val progressFraction: Float,
    val updatedAt: Long
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["bookId"])]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val unitIndex: Int,
    val offsetFraction: Float,
    val label: String,
    val createdAt: Long
)

@Entity(
    tableName = "highlights",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["bookId"])]
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val unitIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String,
    val note: String?,
    val colorHex: Long,
    val createdAt: Long
)

@Entity(
    tableName = "reading_sessions",
    primaryKeys = ["bookId", "dateEpochDay"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["dateEpochDay"])
    ]
)
data class ReadingSessionEntity(
    val bookId: String,
    val dateEpochDay: Long,
    val durationSeconds: Long,
    val unitsRead: Int,
    val updatedAt: Long
)

data class DailyReadingAggregateRow(
    val dateEpochDay: Long,
    val totalDurationSeconds: Long,
    val totalUnitsRead: Int
)

@Entity(
    tableName = "book_appearance_overrides",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class BookAppearanceOverrideEntity(
    @PrimaryKey
    val bookId: String,
    val themeName: String? = null,
    val fontFamily: String? = null,
    val fontSizeSp: Float? = null,
    val lineHeight: Float? = null,
    val paragraphSpacingDp: Float? = null,
    val horizontalMarginDp: Float? = null,
    val textAlign: String? = null,
    val warmthIntensity: Float? = null,
    val smartMarginCrop: Boolean? = null
)

data class BookWithProgress(
    @Embedded val book: BookEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "bookId"
    )
    val progress: ReadingProgressEntity?
)
