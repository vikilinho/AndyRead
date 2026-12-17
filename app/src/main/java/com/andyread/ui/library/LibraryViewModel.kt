package com.andyread.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.andyread.di.AppContainer
import com.andyread.domain.model.Book
import com.andyread.domain.model.LibraryFormatFilter
import com.andyread.domain.model.LibraryLayoutMode
import com.andyread.domain.model.LibraryReadingStats
import com.andyread.domain.model.LibrarySortOrder
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.repository.ReaderPreferencesRepository
import com.andyread.domain.usecase.DeleteBookUseCase
import com.andyread.domain.usecase.ImportBookUseCase
import com.andyread.domain.usecase.MarkBookOpenedUseCase
import com.andyread.domain.usecase.ObserveContinueReadingBookUseCase
import com.andyread.domain.usecase.ObserveLibraryStatsUseCase
import com.andyread.domain.usecase.ObserveLibraryUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val observeLibraryUseCase: ObserveLibraryUseCase,
    observeContinueReadingBookUseCase: ObserveContinueReadingBookUseCase,
    observeLibraryStatsUseCase: ObserveLibraryStatsUseCase,
    private val importBookUseCase: ImportBookUseCase,
    private val deleteBookUseCase: DeleteBookUseCase,
    private val markBookOpenedUseCase: MarkBookOpenedUseCase,
    private val preferencesRepository: ReaderPreferencesRepository
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val formatFilterFlow = MutableStateFlow(LibraryFormatFilter.ALL)
    private val isImportingFlow = MutableStateFlow(false)
    private val isStatsSheetVisibleFlow = MutableStateFlow(false)
    private val pendingDeleteBookFlow = MutableStateFlow<Book?>(null)
    private val userMessageFlow = MutableStateFlow<String?>(null)

    private val booksFlow = combine(
        searchQueryFlow,
        preferencesRepository.preferences.map { it.librarySortOrder },
        formatFilterFlow
    ) { query, sortOrder, formatFilter ->
        Triple(query, sortOrder, formatFilter)
    }.flatMapLatest { (query, sortOrder, formatFilter) ->
        observeLibraryUseCase(
            query = query,
            sortOrder = sortOrder,
            formatFilter = formatFilter
        )
    }

    private val libraryDataFlow = combine(
        booksFlow,
        observeContinueReadingBookUseCase(),
        observeLibraryStatsUseCase(),
        preferencesRepository.preferences
    ) { books, continueBook, stats, prefs ->
        LibraryDataBundle(books, continueBook, stats, prefs)
    }

    private val uiControlsFlow = combine(
        searchQueryFlow,
        formatFilterFlow,
        isImportingFlow,
        isStatsSheetVisibleFlow,
        pendingDeleteBookFlow,
        userMessageFlow
    ) { values ->
        LibraryControlsBundle(
            searchQuery = values[0] as String,
            formatFilter = values[1] as LibraryFormatFilter,
            isImporting = values[2] as Boolean,
            isStatsSheetVisible = values[3] as Boolean,
            pendingDeleteBook = values[4] as Book?,
            userMessage = values[5] as String?
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryDataFlow,
        uiControlsFlow
    ) { data, controls ->
        LibraryUiState(
            books = data.books,
            continueReadingBook = data.continueBook,
            readingStats = data.stats,
            searchQuery = controls.searchQuery,
            formatFilter = controls.formatFilter,
            layoutMode = data.preferences.libraryLayoutMode,
            sortOrder = data.preferences.librarySortOrder,
            isLoading = false,
            isImporting = controls.isImporting,
            isStatsSheetVisible = controls.isStatsSheetVisible,
            pendingDeleteBook = controls.pendingDeleteBook,
            userMessage = controls.userMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState()
    )

    fun onSearchQueryChange(query: String) {
        searchQueryFlow.value = query
    }

    fun onSelectFormatFilter(filter: LibraryFormatFilter) {
        formatFilterFlow.value = filter
    }

    fun onToggleLayoutMode() {
        val nextMode = when (uiState.value.layoutMode) {
            LibraryLayoutMode.GRID -> LibraryLayoutMode.LIST
            LibraryLayoutMode.LIST -> LibraryLayoutMode.GRID
        }
        viewModelScope.launch {
            preferencesRepository.setLibraryLayoutMode(nextMode)
        }
    }

    fun onSelectSortOrder(order: LibrarySortOrder) {
        viewModelScope.launch {
            preferencesRepository.setLibrarySortOrder(order)
        }
    }

    fun onOpenStatsSheet() {
        isStatsSheetVisibleFlow.value = true
    }

    fun onDismissStatsSheet() {
        isStatsSheetVisibleFlow.value = false
    }

    fun onImportDocument(uri: Uri) {
        if (isImportingFlow.value) return
        viewModelScope.launch {
            isImportingFlow.value = true
            try {
                importBookUseCase(uri.toString())
                    .onSuccess { book ->
                        userMessageFlow.value = "Imported \"${book.title}\""
                    }
                    .onFailure { error ->
                        userMessageFlow.value = error.message
                            ?.takeIf { it.isNotBlank() }
                            ?: "Unable to import selected file."
                    }
            } finally {
                isImportingFlow.value = false
            }
        }
    }

    fun onBookOpened(bookId: String) {
        viewModelScope.launch {
            markBookOpenedUseCase(bookId)
        }
    }

    fun onRequestDeleteBook(book: Book) {
        pendingDeleteBookFlow.value = book
    }

    fun onDismissDeleteDialog() {
        pendingDeleteBookFlow.value = null
    }

    fun onConfirmDeleteBook() {
        val target = pendingDeleteBookFlow.value ?: return
        pendingDeleteBookFlow.value = null
        viewModelScope.launch {
            runCatching {
                deleteBookUseCase(target.id)
            }.onSuccess {
                userMessageFlow.value = "Removed \"${target.title}\""
            }.onFailure {
                userMessageFlow.value = "Could not delete \"${target.title}\""
            }
        }
    }

    fun onMessageShown() {
        userMessageFlow.value = null
    }

    private data class LibraryDataBundle(
        val books: List<Book>,
        val continueBook: Book?,
        val stats: LibraryReadingStats,
        val preferences: ReaderPreferences
    )

    private data class LibraryControlsBundle(
        val searchQuery: String,
        val formatFilter: LibraryFormatFilter,
        val isImporting: Boolean,
        val isStatsSheetVisible: Boolean,
        val pendingDeleteBook: Book?,
        val userMessage: String?
    )

    companion object {
        fun provideFactory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LibraryViewModel(
                        observeLibraryUseCase = container.observeLibraryUseCase,
                        observeContinueReadingBookUseCase = container.observeContinueReadingBookUseCase,
                        observeLibraryStatsUseCase = container.observeLibraryStatsUseCase,
                        importBookUseCase = container.importBookUseCase,
                        deleteBookUseCase = container.deleteBookUseCase,
                        markBookOpenedUseCase = container.markBookOpenedUseCase,
                        preferencesRepository = container.readerPreferencesRepository
                    ) as T
                }
            }
    }
}
