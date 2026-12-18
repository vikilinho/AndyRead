package com.andyread.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.andyread.di.AppContainer
import com.andyread.domain.model.AppearanceEditScope
import com.andyread.domain.model.Book
import com.andyread.domain.model.BookAppearanceOverride
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.Bookmark
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.HighlightColor
import com.andyread.domain.model.InBookSearchResult
import com.andyread.domain.model.MarkdownNotesExporter
import com.andyread.domain.model.ReaderErrorKind
import com.andyread.domain.model.ReaderFontFamily
import com.andyread.domain.model.ReaderNavigationCommand
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.model.ReaderTextAlignment
import com.andyread.domain.model.ReaderTheme
import com.andyread.domain.model.TocItem
import com.andyread.domain.model.ViewportScrollDirection
import com.andyread.domain.model.resolveEffectiveAppearance
import com.andyread.domain.repository.BookRepository
import com.andyread.domain.repository.ReaderPreferencesRepository
import com.andyread.domain.usecase.DeleteBookUseCase
import com.andyread.domain.usecase.MarkBookOpenedUseCase
import com.andyread.domain.usecase.ObserveBookUseCase
import com.andyread.domain.usecase.UpdateReadingProgressUseCase
import com.andyread.engine.epub.EpubPackageParser
import com.andyread.engine.epub.EpubTextSearcher
import com.andyread.engine.epub.PreparedEpubBook
import com.andyread.engine.pdf.PdfPageRendererEngine
import com.andyread.engine.pdf.PdfTextSearcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipException
import kotlin.math.max
import kotlin.math.roundToInt

private data class ReadingPositionSnapshot(
    val unitIndex: Int,
    val unitOffsetFraction: Float,
    val progressFraction: Float
)

@OptIn(FlowPreview::class)
class ReaderViewModel(
    private val bookId: String,
    private val bookRepository: BookRepository,
    private val observeBookUseCase: ObserveBookUseCase,
    private val markBookOpenedUseCase: MarkBookOpenedUseCase,
    private val updateReadingProgressUseCase: UpdateReadingProgressUseCase,
    private val deleteBookUseCase: DeleteBookUseCase,
    private val preferencesRepository: ReaderPreferencesRepository,
    private val epubPackageParser: EpubPackageParser,
    private val epubTextSearcher: EpubTextSearcher,
    private val pdfTextSearcher: PdfTextSearcher,
    private val wordLookupService: WordLookupService,
    val epubCacheBaseDir: File,
    val volumeKeyController: VolumeKeyController
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    /**
     * Resolved effective appearance combining global Proto DataStore preferences with any
     * per-book Room overrides using null-coalescing.
     */
    val effectiveAppearance: StateFlow<ReaderPreferences> = combine(
        preferencesRepository.preferences,
        bookRepository.observeAppearanceOverride(bookId)
    ) { global, override ->
        resolveEffectiveAppearance(global, override)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ReaderPreferences()
    )

    private val positionUpdatesFlow = MutableSharedFlow<ReadingPositionSnapshot>(
        extraBufferCapacity = 64
    )

    @Volatile
    private var latestPosition: ReadingPositionSnapshot? = null

    @Volatile
    private var lastPersistedPosition: ReadingPositionSnapshot? = null

    private var activePdfEngine: PdfPageRendererEngine? = null
    private var searchJob: Job? = null
    private var wordLookupJob: Job? = null
    private var readingTimerJob: Job? = null
    private var hasShownRestoreBanner = false

    // Idle-aware reading session tracker (auto-pauses after 2 min of inactivity or backgrounding)
    @Volatile
    private var lastInteractionTimeMs: Long = System.currentTimeMillis()
    @Volatile
    private var pendingActiveSeconds: Long = 0L
    @Volatile
    private var pendingUnitsRead: Int = 0
    private val visitedUnitsInSession = HashSet<Int>()

    init {
        observePreferences()
        observeAnnotations()
        observeDebouncedPositionSaves()
        observeVolumeKeyEvents()
        loadBookAndInitializeEngine()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            combine(
                preferencesRepository.preferences,
                bookRepository.observeAppearanceOverride(bookId)
            ) { global, override ->
                Triple(global, override, resolveEffectiveAppearance(global, override))
            }.collect { (global, override, effective) ->
                _uiState.update { current ->
                    current.copy(
                        preferences = effective,
                        globalPreferences = global,
                        bookAppearanceOverride = override
                    )
                }
            }
        }
    }

    private fun observeAnnotations() {
        viewModelScope.launch {
            bookRepository.observeBookmarks(bookId).collect { bookmarks ->
                _uiState.update { it.copy(bookmarks = bookmarks) }
            }
        }
        viewModelScope.launch {
            bookRepository.observeHighlights(bookId).collect { highlights ->
                _uiState.update { it.copy(highlights = highlights) }
            }
        }
    }

    private fun observeDebouncedPositionSaves() {
        viewModelScope.launch {
            positionUpdatesFlow
                .debounce(POSITION_SAVE_DEBOUNCE_MS)
                .collect { snapshot ->
                    persistSnapshotIfDirty(snapshot)
                }
        }
    }

    private fun observeVolumeKeyEvents() {
        viewModelScope.launch {
            volumeKeyController.events.collect { direction ->
                onVolumeKeyScroll(direction)
            }
        }
    }

    private fun loadBookAndInitializeEngine() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    errorKind = null
                )
            }

            markBookOpenedUseCase(bookId)
            val book = observeBookUseCase(bookId).first()
            if (book == null) {
                _uiState.update {
                    it.copy(
                        book = null,
                        isLoading = false,
                        errorKind = ReaderErrorKind.MISSING_FILE,
                        errorMessage = "This book could not be found in your library."
                    )
                }
                return@launch
            }

            val savedProgress = book.progress
            val initialSnapshot = ReadingPositionSnapshot(
                unitIndex = savedProgress.currentUnitIndex,
                unitOffsetFraction = savedProgress.unitOffsetFraction,
                progressFraction = savedProgress.progressFraction
            )
            latestPosition = initialSnapshot
            lastPersistedPosition = initialSnapshot

            _uiState.update {
                it.copy(
                    book = book,
                    currentProgress = savedProgress.progressFraction,
                    currentUnitIndex = savedProgress.currentUnitIndex,
                    currentUnitOffsetFraction = savedProgress.unitOffsetFraction,
                    isLoading = true,
                    errorMessage = null,
                    errorKind = null
                )
            }

            when (book.format) {
                BookFormat.EPUB -> initializeEpubEngine(book)
                BookFormat.PDF -> initializePdfEngine(book)
            }
        }
    }

    fun onRetryLoad() {
        activePdfEngine?.close()
        activePdfEngine = null
        _uiState.update {
            it.copy(
                preparedEpub = null,
                pdfEngine = null,
                pdfPageCount = 0
            )
        }
        loadBookAndInitializeEngine()
    }

    fun onRemoveCorruptedBook(onRemoved: () -> Unit) {
        viewModelScope.launch {
            activePdfEngine?.close()
            activePdfEngine = null
            runCatching { deleteBookUseCase(bookId) }
            onRemoved()
        }
    }

    private suspend fun initializeEpubEngine(book: Book) {
        val file = File(book.filePath)
        if (!file.exists() || file.length() == 0L) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorKind = ReaderErrorKind.MISSING_FILE,
                    errorMessage = "This EPUB file is missing or empty in local storage."
                )
            }
            return
        }

        runCatching {
            epubPackageParser.prepare(
                bookId = book.id,
                epubFile = file,
                epubCacheBaseDir = epubCacheBaseDir
            )
        }.onSuccess { prepared: PreparedEpubBook ->
            val savedChapter = book.progress.currentUnitIndex
                .coerceIn(0, max(prepared.spineItems.size - 1, 0))
            val initialTitle = prepared.spineItems.getOrNull(savedChapter)?.title ?: book.title
            val restoreMessage = buildRestoreStatusMessageIfMidBook(
                book = book,
                unitIndex = savedChapter,
                progressFraction = book.progress.progressFraction
            )

            _uiState.update {
                it.copy(
                    preparedEpub = prepared,
                    tocItems = prepared.tocItems,
                    currentChapterOrPageTitle = initialTitle,
                    statusMessage = restoreMessage ?: it.statusMessage,
                    isLoading = false,
                    errorMessage = null,
                    errorKind = null
                )
            }
        }.onFailure { error ->
            val (kind, message) = classifyEpubError(error)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorKind = kind,
                    errorMessage = message
                )
            }
        }
    }

    private suspend fun initializePdfEngine(book: Book) {
        val file = File(book.filePath)
        if (!file.exists() || file.length() == 0L) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorKind = ReaderErrorKind.MISSING_FILE,
                    errorMessage = "This PDF file is missing or empty in local storage."
                )
            }
            return
        }

        runCatching {
            val engine = PdfPageRendererEngine(file)
            val totalPages = try {
                engine.open()
            } catch (t: Throwable) {
                engine.close()
                throw t
            }
            if (totalPages <= 0) {
                engine.close()
                throw IOException("PDF document contains no renderable pages.")
            }
            engine to totalPages
        }.onSuccess { (engine, totalPages) ->
            activePdfEngine?.close()
            activePdfEngine = engine

            val savedPage = book.progress.currentUnitIndex.coerceIn(0, totalPages - 1)
            val pdfToc = buildPdfPageToc(totalPages)
            val restoreMessage = buildRestoreStatusMessageIfMidBook(
                book = book,
                unitIndex = savedPage,
                progressFraction = book.progress.progressFraction
            )

            _uiState.update {
                it.copy(
                    pdfEngine = engine,
                    pdfPageCount = totalPages,
                    tocItems = pdfToc,
                    currentChapterOrPageTitle = "Page ${savedPage + 1} of $totalPages",
                    statusMessage = restoreMessage ?: it.statusMessage,
                    isLoading = false,
                    errorMessage = null,
                    errorKind = null
                )
            }
        }.onFailure { error ->
            val (kind, message) = classifyPdfError(error)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorKind = kind,
                    errorMessage = message
                )
            }
        }
    }

    private fun buildRestoreStatusMessageIfMidBook(
        book: Book,
        unitIndex: Int,
        progressFraction: Float
    ): String? {
        if (hasShownRestoreBanner) return null
        val isMidBook = unitIndex > 0 || progressFraction > 0.015f
        if (!isMidBook) return null

        hasShownRestoreBanner = true
        val percent = (progressFraction.coerceIn(0f, 1f) * 100f).roundToInt()
        return when (book.format) {
            BookFormat.PDF -> "Reading position restored · Page ${unitIndex + 1} ($percent%)"
            BookFormat.EPUB -> "Reading position restored · $percent%"
        }
    }

    // --- Full-Text In-Book Search ---

    fun onOpenSearchSheet() {
        _uiState.update {
            it.copy(
                isSearchSheetVisible = true,
                isTocSheetVisible = false,
                isAppearanceSheetVisible = false,
                isAutoScrollPlaying = false,
                isChromeVisible = true
            )
        }
    }

    fun onDismissSearchSheet() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                isSearchSheetVisible = false,
                isSearching = false
            )
        }
    }

    fun onSearchQueryChange(newQuery: String) {
        _uiState.update {
            it.copy(
                searchQuery = newQuery,
                isPdfScannedImageOnly = false
            )
        }

        searchJob?.cancel()
        val trimmed = newQuery.trim()
        val state = _uiState.value
        val minLength = if (state.book?.format == BookFormat.PDF && trimmed.all { it.isDigit() }) 1 else 2
        if (trimmed.length < minLength) {
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false,
                    isPdfScannedImageOnly = false
                )
            }
            return
        }

        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            delay(SEARCH_DEBOUNCE_MS)

            val currentState = _uiState.value
            when (currentState.book?.format) {
                BookFormat.EPUB -> {
                    val prepared = currentState.preparedEpub
                    if (prepared == null) {
                        _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
                        return@launch
                    }
                    val results = runCatching {
                        epubTextSearcher.search(prepared, trimmed)
                    }.getOrDefault(emptyList())

                    _uiState.update {
                        it.copy(
                            searchResults = results,
                            isSearching = false,
                            isPdfScannedImageOnly = false
                        )
                    }
                }

                BookFormat.PDF -> {
                    val book = currentState.book
                    val response = runCatching {
                        pdfTextSearcher.search(
                            bookId = book.id,
                            pdfFile = File(book.filePath),
                            pageCount = currentState.pdfPageCount,
                            rawQuery = trimmed
                        )
                    }.getOrDefault(
                        com.andyread.engine.pdf.PdfSearchResponse(
                            results = emptyList(),
                            isScannedOrImageOnly = true
                        )
                    )

                    _uiState.update {
                        it.copy(
                            searchResults = response.results,
                            isSearching = false,
                            isPdfScannedImageOnly = response.isScannedOrImageOnly
                        )
                    }
                }

                null -> {
                    _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
                }
            }
        }
    }

    fun onSelectSearchResult(result: InBookSearchResult) {
        _uiState.update {
            it.copy(
                isSearchSheetVisible = false,
                currentUnitIndex = result.unitIndex,
                currentChapterOrPageTitle = result.chapterOrPageTitle,
                navigationCommand = ReaderNavigationCommand.JumpToSearchMatch(
                    unitIndex = result.unitIndex,
                    query = result.matchQuery,
                    occurrenceInUnit = result.matchOccurrenceInUnit
                )
            )
        }
    }

    // --- Position Updates & Chrome ---

    fun onEnginePositionChanged(
        overallProgress: Float,
        unitIndex: Int,
        unitOffsetFraction: Float,
        chapterOrPageTitle: String
    ) {
        onUserInteraction()
        val clampedProgress = overallProgress.coerceIn(0f, 1f)
        val clampedUnit = unitIndex.coerceAtLeast(0)
        val clampedOffset = unitOffsetFraction.coerceIn(0f, 1f)

        synchronized(visitedUnitsInSession) {
            if (visitedUnitsInSession.isEmpty()) {
                visitedUnitsInSession.add(clampedUnit)
            } else if (visitedUnitsInSession.add(clampedUnit)) {
                pendingUnitsRead++
            }
        }

        val snapshot = ReadingPositionSnapshot(
            unitIndex = clampedUnit,
            unitOffsetFraction = clampedOffset,
            progressFraction = clampedProgress
        )
        latestPosition = snapshot
        positionUpdatesFlow.tryEmit(snapshot)

        _uiState.update { current ->
            val resolvedTitle = chapterOrPageTitle.ifBlank { current.currentChapterOrPageTitle }
            current.copy(
                currentProgress = clampedProgress,
                currentUnitIndex = clampedUnit,
                currentUnitOffsetFraction = clampedOffset,
                currentChapterOrPageTitle = resolvedTitle
            )
        }
    }

    fun onToggleChrome() {
        _uiState.update { it.copy(isChromeVisible = !it.isChromeVisible) }
    }

    fun onHideChrome() {
        _uiState.update { it.copy(isChromeVisible = false) }
    }

    fun onOpenTocSheet() {
        _uiState.update {
            it.copy(
                isTocSheetVisible = true,
                isAppearanceSheetVisible = false,
                isSearchSheetVisible = false,
                isAutoScrollPlaying = false,
                isChromeVisible = true
            )
        }
    }

    fun onDismissTocSheet() {
        _uiState.update { it.copy(isTocSheetVisible = false) }
    }

    fun onOpenAppearanceSheet() {
        _uiState.update { current ->
            val defaultScope = if (current.hasCustomBookAppearance) {
                AppearanceEditScope.THIS_BOOK
            } else {
                AppearanceEditScope.ALL_BOOKS
            }
            current.copy(
                isAppearanceSheetVisible = true,
                appearanceEditScope = defaultScope,
                isTocSheetVisible = false,
                isSearchSheetVisible = false,
                isAutoScrollPlaying = false,
                isChromeVisible = true
            )
        }
    }

    fun onDismissAppearanceSheet() {
        _uiState.update { it.copy(isAppearanceSheetVisible = false) }
    }

    fun onSelectAppearanceEditScope(scope: AppearanceEditScope) {
        _uiState.update { it.copy(appearanceEditScope = scope) }
    }

    // --- Teleprompter Auto-Scroll ---

    fun onToggleAutoScrollMode() {
        _uiState.update { current ->
            if (current.isAutoScrollActive) {
                current.copy(
                    isAutoScrollActive = false,
                    isAutoScrollPlaying = false
                )
            } else {
                current.copy(
                    isAutoScrollActive = true,
                    isAutoScrollPlaying = true,
                    isChromeVisible = false,
                    isTocSheetVisible = false,
                    isAppearanceSheetVisible = false,
                    isSearchSheetVisible = false
                )
            }
        }
    }

    fun onToggleAutoScrollPlayPause() {
        _uiState.update { current ->
            val nextPlaying = !current.isAutoScrollPlaying
            current.copy(
                isAutoScrollActive = true,
                isAutoScrollPlaying = nextPlaying,
                isChromeVisible = if (nextPlaying) false else current.isChromeVisible
            )
        }
    }

    fun onPauseAutoScrollFromTouch() {
        if (_uiState.value.isAutoScrollPlaying) {
            _uiState.update { it.copy(isAutoScrollPlaying = false) }
        }
    }

    fun onCloseAutoScroll() {
        _uiState.update {
            it.copy(
                isAutoScrollActive = false,
                isAutoScrollPlaying = false
            )
        }
    }

    fun onAutoScrollSpeedChange(dpPerSec: Float) {
        viewModelScope.launch {
            preferencesRepository.setAutoScrollSpeed(dpPerSec)
        }
    }

    // --- Bookmarks & Highlights ---

    fun onToggleBookmarkAtCurrentPosition() {
        val state = _uiState.value
        val existingOnUnit = state.bookmarks.firstOrNull { it.unitIndex == state.currentUnitIndex }
        viewModelScope.launch {
            if (existingOnUnit != null) {
                bookRepository.deleteBookmark(existingOnUnit.id)
                _uiState.update { it.copy(statusMessage = "Bookmark removed") }
            } else {
                val label = state.currentChapterOrPageTitle.ifBlank {
                    when (state.book?.format) {
                        BookFormat.PDF -> "Page ${state.currentUnitIndex + 1}"
                        BookFormat.EPUB -> "Section ${state.currentUnitIndex + 1}"
                        null -> "Bookmark"
                    }
                }
                bookRepository.addBookmark(
                    Bookmark(
                        bookId = bookId,
                        unitIndex = state.currentUnitIndex,
                        offsetFraction = state.currentUnitOffsetFraction,
                        label = label,
                        createdAt = System.currentTimeMillis()
                    )
                )
                _uiState.update { it.copy(statusMessage = "Bookmarked \"$label\"") }
            }
        }
    }

    fun onJumpToBookmark(bookmark: Bookmark) {
        _uiState.update {
            it.copy(
                isTocSheetVisible = false,
                currentUnitIndex = bookmark.unitIndex,
                currentUnitOffsetFraction = bookmark.offsetFraction,
                navigationCommand = ReaderNavigationCommand.JumpToUnit(
                    unitIndex = bookmark.unitIndex,
                    offsetFraction = bookmark.offsetFraction,
                    anchor = null
                )
            )
        }
    }

    fun onDeleteBookmark(bookmarkId: Long) {
        viewModelScope.launch {
            bookRepository.deleteBookmark(bookmarkId)
        }
    }

    fun onHighlightSelectionCaptured(
        chapterIndex: Int,
        startOffset: Int,
        endOffset: Int,
        selectedText: String
    ) {
        _uiState.update {
            it.copy(
                isAutoScrollPlaying = false,
                pendingHighlightSelection = PendingHighlightSelection(
                    chapterIndex = chapterIndex,
                    startOffset = startOffset,
                    endOffset = endOffset,
                    selectedText = selectedText
                )
            )
        }
    }

    fun onDismissHighlightDialog() {
        _uiState.update { it.copy(pendingHighlightSelection = null) }
    }

    fun onSaveHighlight(color: HighlightColor, note: String) {
        val pending = _uiState.value.pendingHighlightSelection ?: return
        _uiState.update { it.copy(pendingHighlightSelection = null) }
        viewModelScope.launch {
            bookRepository.addHighlight(
                Highlight(
                    bookId = bookId,
                    unitIndex = pending.chapterIndex,
                    startOffset = pending.startOffset,
                    endOffset = pending.endOffset,
                    selectedText = pending.selectedText,
                    note = note.trim().takeIf { it.isNotEmpty() },
                    colorHex = color.colorHex,
                    createdAt = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(statusMessage = "Highlight saved") }
        }
    }

    fun onJumpToHighlight(highlight: Highlight) {
        _uiState.update {
            it.copy(
                isTocSheetVisible = false,
                currentUnitIndex = highlight.unitIndex,
                navigationCommand = ReaderNavigationCommand.JumpToHighlight(
                    highlightId = highlight.id,
                    unitIndex = highlight.unitIndex,
                    startOffset = highlight.startOffset
                )
            )
        }
    }

    fun onDeleteHighlight(highlightId: Long) {
        viewModelScope.launch {
            bookRepository.deleteHighlight(highlightId)
        }
    }

    fun buildMarkdownNotesExport(): Pair<String, String>? {
        val state = _uiState.value
        val book = state.book ?: return null
        val chapterTitles = state.preparedEpub?.spineItems
            ?.associate { it.index to it.title }
            .orEmpty()
        val markdown = MarkdownNotesExporter.export(
            book = book,
            highlights = state.highlights,
            bookmarks = state.bookmarks,
            chapterTitlesByIndex = chapterTitles
        )
        return "${book.title} — Reading Notes" to markdown
    }

    // --- Navigation & Scrubber ---

    fun onSelectTocItem(item: TocItem) {
        val state = _uiState.value
        val totalUnits = when (state.book?.format) {
            BookFormat.PDF -> max(state.pdfPageCount, 1)
            BookFormat.EPUB -> max(state.preparedEpub?.spineItems?.size ?: state.book.totalUnits, 1)
            null -> 1
        }
        val approxProgress = if (totalUnits <= 1) {
            0f
        } else {
            (item.unitIndex.toFloat() / (totalUnits - 1).toFloat()).coerceIn(0f, 1f)
        }

        val snapshot = ReadingPositionSnapshot(
            unitIndex = item.unitIndex,
            unitOffsetFraction = 0f,
            progressFraction = approxProgress
        )
        latestPosition = snapshot
        viewModelScope.launch { persistSnapshotIfDirty(snapshot) }

        _uiState.update {
            it.copy(
                isTocSheetVisible = false,
                currentUnitIndex = item.unitIndex,
                currentUnitOffsetFraction = 0f,
                currentProgress = approxProgress,
                currentChapterOrPageTitle = item.title,
                navigationCommand = ReaderNavigationCommand.JumpToUnit(
                    unitIndex = item.unitIndex,
                    offsetFraction = 0f,
                    anchor = item.anchor
                )
            )
        }
    }

    fun onVolumeKeyScroll(direction: ViewportScrollDirection) {
        _uiState.update {
            it.copy(
                isAutoScrollPlaying = false,
                navigationCommand = ReaderNavigationCommand.ScrollViewport(direction)
            )
        }
    }

    fun onScrubProgress(fraction: Float) {
        _uiState.update {
            it.copy(
                isScrubbing = true,
                isAutoScrollPlaying = false,
                scrubProgressFraction = fraction.coerceIn(0f, 1f)
            )
        }
    }

    fun onScrubFinished() {
        val state = _uiState.value
        val targetFraction = state.scrubProgressFraction
        if (targetFraction == null) {
            _uiState.update { it.copy(isScrubbing = false) }
            return
        }

        val totalUnits = when (state.book?.format) {
            BookFormat.PDF -> max(state.pdfPageCount, 1)
            BookFormat.EPUB -> max(state.preparedEpub?.spineItems?.size ?: state.book.totalUnits, 1)
            null -> 1
        }
        val unitIndex = if (totalUnits <= 1) {
            0
        } else {
            (targetFraction * (totalUnits - 1)).roundToInt().coerceIn(0, totalUnits - 1)
        }

        val snapshot = ReadingPositionSnapshot(
            unitIndex = unitIndex,
            unitOffsetFraction = 0f,
            progressFraction = targetFraction
        )
        latestPosition = snapshot
        viewModelScope.launch { persistSnapshotIfDirty(snapshot) }

        _uiState.update {
            it.copy(
                isScrubbing = false,
                scrubProgressFraction = null,
                currentProgress = targetFraction,
                currentUnitIndex = unitIndex,
                currentUnitOffsetFraction = 0f,
                navigationCommand = ReaderNavigationCommand.SeekToProgress(targetFraction)
            )
        }
    }

    fun onNavigationCommandHandled(commandId: Long) {
        _uiState.update { current ->
            if (current.navigationCommand?.commandId == commandId) {
                current.copy(navigationCommand = null)
            } else {
                current
            }
        }
    }

    // --- Appearance & Comfort Studio (Scoped: This Book vs. All Books) ---

    private fun updateCurrentBookOverride(
        transform: (BookAppearanceOverride) -> BookAppearanceOverride
    ) {
        val current = _uiState.value.bookAppearanceOverride ?: BookAppearanceOverride(bookId = bookId)
        val updated = transform(current)
        viewModelScope.launch {
            bookRepository.upsertAppearanceOverride(updated)
        }
    }

    fun onSelectReaderTheme(theme: ReaderTheme) {
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(themeName = theme.name) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.setReaderTheme(theme)
            }
        }
    }

    fun onWarmthFilterChange(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 0.60f)
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(warmthIntensity = clamped) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.setWarmthFilter(clamped)
            }
        }
    }

    fun onSelectFontFamily(fontFamily: ReaderFontFamily) {
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(fontFamily = fontFamily.name) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.updateTypography(fontFamily = fontFamily)
            }
        }
    }

    fun onFontSizeChange(fontSizeSp: Float) {
        val clamped = fontSizeSp.coerceIn(14f, 32f)
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(fontSizeSp = clamped) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.updateTypography(fontSizeSp = clamped)
            }
        }
    }

    fun onLineHeightChange(lineHeightMultiplier: Float) {
        val clamped = lineHeightMultiplier.coerceIn(1.2f, 2.2f)
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(lineHeight = clamped) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.updateTypography(lineHeightMultiplier = clamped)
            }
        }
    }

    fun onParagraphSpacingChange(spacingDp: Int) {
        val clamped = spacingDp.coerceIn(8, 32)
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(paragraphSpacingDp = clamped.toFloat()) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.updateTypography(paragraphSpacingDp = clamped)
            }
        }
    }

    fun onHorizontalMarginChange(marginDp: Int) {
        val clamped = marginDp.coerceIn(8, 32)
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(horizontalMarginDp = clamped.toFloat()) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.updateTypography(horizontalMarginDp = clamped)
            }
        }
    }

    fun onSelectTextAlignment(alignment: ReaderTextAlignment) {
        when (_uiState.value.appearanceEditScope) {
            AppearanceEditScope.THIS_BOOK -> updateCurrentBookOverride { it.copy(textAlign = alignment.name) }
            AppearanceEditScope.ALL_BOOKS -> viewModelScope.launch {
                preferencesRepository.updateTypography(textAlignment = alignment)
            }
        }
    }

    fun onResetAppearance() {
        viewModelScope.launch { preferencesRepository.resetReaderAppearance() }
    }

    fun onResetBookOverridesToGlobal() {
        viewModelScope.launch {
            bookRepository.clearAppearanceOverride(bookId)
            _uiState.update {
                it.copy(
                    appearanceEditScope = AppearanceEditScope.ALL_BOOKS,
                    statusMessage = "Reset to global defaults"
                )
            }
        }
    }

    fun onToggleSmartMarginCrop() {
        val state = _uiState.value
        val usePerBook = if (state.isAppearanceSheetVisible) {
            state.appearanceEditScope == AppearanceEditScope.THIS_BOOK
        } else {
            state.hasCustomBookAppearance
        }

        if (usePerBook) {
            val next = !state.preferences.smartMarginCrop
            updateCurrentBookOverride { it.copy(smartMarginCrop = next) }
        } else {
            val next = !state.globalPreferences.smartMarginCrop
            viewModelScope.launch { preferencesRepository.setSmartMarginCrop(next) }
        }
    }

    fun onToggleVolumeKeyNavigation() {
        val next = !_uiState.value.preferences.volumeKeyNavigation
        viewModelScope.launch { preferencesRepository.setVolumeKeyNavigation(next) }
    }

    fun onStatusMessageShown() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun onUserInteraction() {
        lastInteractionTimeMs = System.currentTimeMillis()
    }

    fun onWordDefineRequested(rawWord: String) {
        onUserInteraction()
        val cleaned = WordLookupService.normalizeLookupWord(rawWord)
        if (cleaned.isEmpty()) return

        wordLookupJob?.cancel()
        _uiState.update {
            it.copy(
                isAutoScrollPlaying = false,
                wordLookupState = WordLookupUiState(word = cleaned, isLoading = true)
            )
        }

        wordLookupJob = viewModelScope.launch {
            val result = wordLookupService.lookup(cleaned)
            _uiState.update { current ->
                if (current.wordLookupState != null) {
                    current.copy(wordLookupState = result)
                } else {
                    current
                }
            }
        }
    }

    fun onDismissWordLookup() {
        wordLookupJob?.cancel()
        _uiState.update { it.copy(wordLookupState = null) }
    }

    fun onLifecycleResume() {
        lastInteractionTimeMs = System.currentTimeMillis()
        if (readingTimerJob?.isActive == true) return

        readingTimerJob = viewModelScope.launch {
            var accumulatedSinceFlush = 0L
            while (true) {
                delay(SESSION_TICK_INTERVAL_MS)
                val state = _uiState.value
                if (state.isLoading || state.errorMessage != null || state.book == null) {
                    continue
                }
                val idleMs = System.currentTimeMillis() - lastInteractionTimeMs
                val isActive = idleMs <= IDLE_TIMEOUT_MS || state.isAutoScrollPlaying
                if (isActive) {
                    val tickSeconds = SESSION_TICK_INTERVAL_MS / 1_000L
                    pendingActiveSeconds += tickSeconds
                    accumulatedSinceFlush += tickSeconds
                    if (accumulatedSinceFlush >= SESSION_FLUSH_INTERVAL_SEC) {
                        accumulatedSinceFlush = 0L
                        flushReadingSessionDelta()
                    }
                }
            }
        }
    }

    /**
     * Immediately flushes exact reading position and active reading session stats to Room
     * when the Activity enters ON_PAUSE.
     */
    fun onLifecyclePause() {
        readingTimerJob?.cancel()
        readingTimerJob = null

        if (_uiState.value.isAutoScrollPlaying) {
            _uiState.update { it.copy(isAutoScrollPlaying = false) }
        }
        val snapshot = latestPosition
        viewModelScope.launch {
            withContext(NonCancellable) {
                if (snapshot != null) {
                    persistSnapshotIfDirty(snapshot)
                }
                flushReadingSessionDelta()
            }
        }
    }

    private suspend fun flushReadingSessionDelta() {
        val secondsToSave = pendingActiveSeconds
        val unitsToSave = pendingUnitsRead
        if (secondsToSave <= 0L && unitsToSave <= 0) return
        pendingActiveSeconds = 0L
        pendingUnitsRead = 0
        runCatching {
            bookRepository.recordReadingSessionDelta(
                bookId = bookId,
                addedSeconds = secondsToSave,
                addedUnits = unitsToSave
            )
        }
    }

    private suspend fun persistSnapshotIfDirty(snapshot: ReadingPositionSnapshot) {
        if (snapshot == lastPersistedPosition) return
        lastPersistedPosition = snapshot
        runCatching {
            updateReadingProgressUseCase(
                bookId = bookId,
                currentUnitIndex = snapshot.unitIndex,
                unitOffsetFraction = snapshot.unitOffsetFraction,
                progressFraction = snapshot.progressFraction
            )
        }
    }

    override fun onCleared() {
        searchJob?.cancel()
        wordLookupJob?.cancel()
        readingTimerJob?.cancel()
        epubTextSearcher.clearCacheForBook(bookId)
        pdfTextSearcher.clearCacheForBook(bookId)

        val pendingSnapshot = latestPosition
        val remainingSeconds = pendingActiveSeconds
        val remainingUnits = pendingUnitsRead
        pendingActiveSeconds = 0L
        pendingUnitsRead = 0

        if (
            (pendingSnapshot != null && pendingSnapshot != lastPersistedPosition) ||
            remainingSeconds > 0L ||
            remainingUnits > 0
        ) {
            if (pendingSnapshot != null) {
                lastPersistedPosition = pendingSnapshot
            }
            CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                if (pendingSnapshot != null) {
                    runCatching {
                        updateReadingProgressUseCase(
                            bookId = bookId,
                            currentUnitIndex = pendingSnapshot.unitIndex,
                            unitOffsetFraction = pendingSnapshot.unitOffsetFraction,
                            progressFraction = pendingSnapshot.progressFraction
                        )
                    }
                }
                if (remainingSeconds > 0L || remainingUnits > 0) {
                    runCatching {
                        bookRepository.recordReadingSessionDelta(
                            bookId = bookId,
                            addedSeconds = remainingSeconds,
                            addedUnits = remainingUnits
                        )
                    }
                }
            }
        }
        activePdfEngine?.close()
        activePdfEngine = null
        super.onCleared()
    }

    companion object {
        private const val POSITION_SAVE_DEBOUNCE_MS = 1_500L
        private const val SEARCH_DEBOUNCE_MS = 250L
        private const val SESSION_TICK_INTERVAL_MS = 10_000L
        private const val SESSION_FLUSH_INTERVAL_SEC = 30L
        private const val IDLE_TIMEOUT_MS = 120_000L // Pause tracking after 2 minutes idle

        internal fun classifyPdfError(error: Throwable): Pair<ReaderErrorKind, String> = when (error) {
            is SecurityException -> ReaderErrorKind.PASSWORD_PROTECTED to
                "This PDF is password-protected. Please unlock it before importing."
            is IOException, is IllegalArgumentException -> ReaderErrorKind.CORRUPTED_FILE to
                "This PDF file appears to be corrupted or uses an unsupported format."
            else -> ReaderErrorKind.UNKNOWN to
                (error.message?.takeIf { it.isNotBlank() } ?: "Unable to open this PDF document.")
        }

        internal fun classifyEpubError(error: Throwable): Pair<ReaderErrorKind, String> = when (error) {
            is ZipException, is IOException, is IllegalStateException -> ReaderErrorKind.CORRUPTED_FILE to
                "This EPUB archive appears to be malformed or missing required chapters."
            else -> ReaderErrorKind.UNKNOWN to
                (error.message?.takeIf { it.isNotBlank() } ?: "Unable to open this EPUB document.")
        }

        internal fun buildPdfPageToc(totalPages: Int): List<TocItem> {
            if (totalPages <= 0) return emptyList()
            val step = when {
                totalPages <= 20 -> 1
                totalPages <= 100 -> 5
                totalPages <= 500 -> 20
                else -> 50
            }
            val indices = LinkedHashSet<Int>()
            indices += 0
            var page = step
            while (page < totalPages - 1) {
                indices += page
                page += step
            }
            if (totalPages > 1) {
                indices += (totalPages - 1)
            }
            return indices.sorted().map { idx ->
                TocItem(
                    id = "pdf_page_$idx",
                    title = "Page ${idx + 1}",
                    unitIndex = idx,
                    anchor = null,
                    depth = 0
                )
            }
        }

        fun provideFactory(
            bookId: String,
            container: AppContainer
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(
                    bookId = bookId,
                    bookRepository = container.bookRepository,
                    observeBookUseCase = container.observeBookUseCase,
                    markBookOpenedUseCase = container.markBookOpenedUseCase,
                    updateReadingProgressUseCase = container.updateReadingProgressUseCase,
                    deleteBookUseCase = container.deleteBookUseCase,
                    preferencesRepository = container.readerPreferencesRepository,
                    epubPackageParser = container.epubPackageParser,
                    epubTextSearcher = container.epubTextSearcher,
                    pdfTextSearcher = container.pdfTextSearcher,
                    wordLookupService = container.wordLookupService,
                    epubCacheBaseDir = container.epubCacheBaseDir,
                    volumeKeyController = container.volumeKeyController
                ) as T
            }
        }
    }
}
