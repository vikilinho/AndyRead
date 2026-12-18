package com.andyread.di

import android.content.Context
import com.andyread.data.local.datastore.ReaderPreferencesDataSource
import com.andyread.data.local.db.AndyReadDatabase
import com.andyread.data.local.storage.BookFileManager
import com.andyread.data.repository.BookRepositoryImpl
import com.andyread.data.repository.ReaderPreferencesRepositoryImpl
import com.andyread.domain.repository.BookRepository
import com.andyread.domain.repository.ReaderPreferencesRepository
import com.andyread.domain.usecase.DeleteBookUseCase
import com.andyread.domain.usecase.ImportBookUseCase
import com.andyread.domain.usecase.MarkBookOpenedUseCase
import com.andyread.domain.usecase.ObserveBookUseCase
import com.andyread.domain.usecase.ObserveContinueReadingBookUseCase
import com.andyread.domain.usecase.ObserveLibraryStatsUseCase
import com.andyread.domain.usecase.ObserveLibraryUseCase
import com.andyread.domain.usecase.UpdateReadingProgressUseCase
import com.andyread.engine.epub.EpubMetadataExtractor
import com.andyread.engine.epub.EpubPackageParser
import com.andyread.engine.epub.EpubTextSearcher
import com.andyread.engine.pdf.PdfMetadataExtractor
import com.andyread.engine.pdf.PdfTextSearcher
import com.andyread.ui.reader.VolumeKeyController
import com.andyread.ui.reader.WordLookupService
import java.io.File

interface AppContainer {
    val bookRepository: BookRepository
    val readerPreferencesRepository: ReaderPreferencesRepository
    val observeLibraryUseCase: ObserveLibraryUseCase
    val observeContinueReadingBookUseCase: ObserveContinueReadingBookUseCase
    val observeLibraryStatsUseCase: ObserveLibraryStatsUseCase
    val observeBookUseCase: ObserveBookUseCase
    val importBookUseCase: ImportBookUseCase
    val deleteBookUseCase: DeleteBookUseCase
    val markBookOpenedUseCase: MarkBookOpenedUseCase
    val updateReadingProgressUseCase: UpdateReadingProgressUseCase
    val epubPackageParser: EpubPackageParser
    val epubTextSearcher: EpubTextSearcher
    val pdfTextSearcher: PdfTextSearcher
    val wordLookupService: WordLookupService
    val epubCacheBaseDir: File
    val volumeKeyController: VolumeKeyController
}

class DefaultAppContainer(context: Context) : AppContainer {
    private val appContext = context.applicationContext

    private val database: AndyReadDatabase by lazy {
        AndyReadDatabase.create(appContext)
    }

    private val preferencesDataSource: ReaderPreferencesDataSource by lazy {
        ReaderPreferencesDataSource(appContext)
    }

    private val bookFileManager: BookFileManager by lazy {
        BookFileManager(appContext)
    }

    private val pdfMetadataExtractor: PdfMetadataExtractor by lazy {
        PdfMetadataExtractor()
    }

    private val epubMetadataExtractor: EpubMetadataExtractor by lazy {
        EpubMetadataExtractor()
    }

    override val bookRepository: BookRepository by lazy {
        BookRepositoryImpl(
            bookDao = database.bookDao(),
            bookmarkDao = database.bookmarkDao(),
            highlightDao = database.highlightDao(),
            readingSessionDao = database.readingSessionDao(),
            appearanceOverrideDao = database.bookAppearanceOverrideDao(),
            fileManager = bookFileManager,
            pdfMetadataExtractor = pdfMetadataExtractor,
            epubMetadataExtractor = epubMetadataExtractor
        )
    }

    override val readerPreferencesRepository: ReaderPreferencesRepository by lazy {
        ReaderPreferencesRepositoryImpl(preferencesDataSource)
    }

    override val observeLibraryUseCase: ObserveLibraryUseCase by lazy {
        ObserveLibraryUseCase(bookRepository)
    }

    override val observeContinueReadingBookUseCase: ObserveContinueReadingBookUseCase by lazy {
        ObserveContinueReadingBookUseCase(bookRepository)
    }

    override val observeLibraryStatsUseCase: ObserveLibraryStatsUseCase by lazy {
        ObserveLibraryStatsUseCase(bookRepository)
    }

    override val observeBookUseCase: ObserveBookUseCase by lazy {
        ObserveBookUseCase(bookRepository)
    }

    override val importBookUseCase: ImportBookUseCase by lazy {
        ImportBookUseCase(bookRepository)
    }

    override val deleteBookUseCase: DeleteBookUseCase by lazy {
        DeleteBookUseCase(bookRepository)
    }

    override val markBookOpenedUseCase: MarkBookOpenedUseCase by lazy {
        MarkBookOpenedUseCase(bookRepository)
    }

    override val updateReadingProgressUseCase: UpdateReadingProgressUseCase by lazy {
        UpdateReadingProgressUseCase(bookRepository)
    }

    override val epubPackageParser: EpubPackageParser by lazy {
        EpubPackageParser()
    }

    override val epubTextSearcher: EpubTextSearcher by lazy {
        EpubTextSearcher()
    }

    override val pdfTextSearcher: PdfTextSearcher by lazy {
        PdfTextSearcher()
    }

    override val wordLookupService: WordLookupService by lazy {
        WordLookupService()
    }

    override val epubCacheBaseDir: File
        get() = bookFileManager.epubCacheBaseDir

    override val volumeKeyController: VolumeKeyController by lazy {
        VolumeKeyController()
    }
}
