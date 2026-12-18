package com.andyread.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
        HighlightEntity::class,
        ReadingSessionEntity::class,
        BookAppearanceOverrideEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AndyReadDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightDao(): HighlightDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun bookAppearanceOverrideDao(): BookAppearanceOverrideDao

    companion object {
        private const val DATABASE_NAME = "andyread.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_sessions` (
                        `bookId` TEXT NOT NULL,
                        `dateEpochDay` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `unitsRead` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `dateEpochDay`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_sessions_bookId` ON `reading_sessions` (`bookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_sessions_dateEpochDay` ON `reading_sessions` (`dateEpochDay`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_appearance_overrides` (
                        `bookId` TEXT NOT NULL,
                        `themeName` TEXT,
                        `fontFamily` TEXT,
                        `fontSizeSp` REAL,
                        `lineHeight` REAL,
                        `paragraphSpacingDp` REAL,
                        `horizontalMarginDp` REAL,
                        `textAlign` TEXT,
                        `warmthIntensity` REAL,
                        `smartMarginCrop` INTEGER,
                        PRIMARY KEY(`bookId`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): AndyReadDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AndyReadDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
