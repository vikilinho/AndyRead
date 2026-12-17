package com.andyread.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.LibraryFormatFilter
import com.andyread.domain.model.LibraryLayoutMode
import com.andyread.domain.model.LibrarySortOrder

private val SUPPORTED_DOCUMENT_MIME_TYPES = arrayOf(
    BookFormat.EPUB.mimeType,
    BookFormat.PDF.mimeType
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    viewModel: LibraryViewModel,
    onOpenBook: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onImportDocument(uri)
        }
    }

    val launchDocumentPicker = {
        openDocumentLauncher.launch(SUPPORTED_DOCUMENT_MIME_TYPES)
    }

    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.onMessageShown()
    }

    val showHeroAndStats = uiState.searchQuery.isBlank() &&
        (uiState.continueReadingBook != null || uiState.books.isNotEmpty())

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "AndyRead",
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (uiState.books.isNotEmpty() || uiState.searchQuery.isNotBlank()) {
                            Text(
                                text = "${uiState.books.size} ${if (uiState.books.size == 1) "book" else "books"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::onOpenStatsSheet) {
                        Icon(
                            imageVector = Icons.Rounded.Insights,
                            contentDescription = "Reading stats"
                        )
                    }

                    IconButton(onClick = viewModel::onToggleLayoutMode) {
                        val isGrid = uiState.layoutMode == LibraryLayoutMode.GRID
                        Icon(
                            imageVector = if (isGrid) {
                                Icons.AutoMirrored.Rounded.ViewList
                            } else {
                                Icons.Rounded.GridView
                            },
                            contentDescription = if (isGrid) "Switch to list view" else "Switch to grid view"
                        )
                    }

                    Box {
                        IconButton(onClick = { sortMenuExpanded = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = "Sort books"
                            )
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            LibrarySortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = { Text(order.displayLabel) },
                                    trailingIcon = if (uiState.sortOrder == order) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        sortMenuExpanded = false
                                        viewModel.onSelectSortOrder(order)
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = launchDocumentPicker,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.navigationBarsPadding()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Import EPUB or PDF"
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LibrarySearchBar(
                query = uiState.searchQuery,
                onQueryChange = viewModel::onSearchQueryChange,
                onClear = {
                    viewModel.onSearchQueryChange("")
                    focusManager.clearFocus()
                },
                onSearchDone = { focusManager.clearFocus() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            // Format Filter Chips (All / EPUB / PDF) + Quick Sort Chip
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibraryFormatFilter.entries) { filter ->
                    val selected = uiState.formatFilter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.onSelectFormatFilter(filter) },
                        label = { Text(filter.displayLabel) },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else {
                            null
                        }
                    )
                }

                item(key = "sort_chip") {
                    FilterChip(
                        selected = false,
                        onClick = { sortMenuExpanded = true },
                        label = { Text("Sort: ${uiState.sortOrder.displayLabel}") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            AnimatedVisibility(visible = uiState.isImporting) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (!uiState.isLoading && uiState.books.isEmpty()) {
                val isFiltered = uiState.searchQuery.isNotBlank() ||
                    uiState.formatFilter != LibraryFormatFilter.ALL
                EmptyBookshelfState(
                    isFiltered = isFiltered,
                    searchQuery = uiState.searchQuery.ifBlank { uiState.formatFilter.displayLabel },
                    onImportClick = launchDocumentPicker,
                    onClearSearch = {
                        viewModel.onSearchQueryChange("")
                        viewModel.onSelectFormatFilter(LibraryFormatFilter.ALL)
                    }
                )
            } else {
                when (uiState.layoutMode) {
                    LibraryLayoutMode.GRID -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 152.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 96.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (showHeroAndStats) {
                                uiState.continueReadingBook?.let { recentBook ->
                                    item(
                                        key = "continue_reading_hero",
                                        span = { GridItemSpan(maxLineSpan) }
                                    ) {
                                        ContinueReadingHeroBanner(
                                            book = recentBook,
                                            onResumeClick = {
                                                viewModel.onBookOpened(recentBook.id)
                                                onOpenBook(recentBook.id)
                                            }
                                        )
                                    }
                                }

                                item(
                                    key = "compact_reading_stats",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    CompactReadingStatsCard(
                                        stats = uiState.readingStats,
                                        onClick = viewModel::onOpenStatsSheet
                                    )
                                }
                            }

                            items(
                                items = uiState.books,
                                key = { it.id }
                            ) { book ->
                                BookGridCard(
                                    book = book,
                                    onClick = {
                                        viewModel.onBookOpened(book.id)
                                        onOpenBook(book.id)
                                    },
                                    onLongClick = { viewModel.onRequestDeleteBook(book) }
                                )
                            }
                        }
                    }

                    LibraryLayoutMode.LIST -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (showHeroAndStats) {
                                uiState.continueReadingBook?.let { recentBook ->
                                    item(key = "continue_reading_hero") {
                                        ContinueReadingHeroBanner(
                                            book = recentBook,
                                            onResumeClick = {
                                                viewModel.onBookOpened(recentBook.id)
                                                onOpenBook(recentBook.id)
                                            }
                                        )
                                    }
                                }

                                item(key = "compact_reading_stats") {
                                    CompactReadingStatsCard(
                                        stats = uiState.readingStats,
                                        onClick = viewModel::onOpenStatsSheet
                                    )
                                }
                            }

                            items(
                                items = uiState.books,
                                key = { it.id }
                            ) { book ->
                                BookListCard(
                                    book = book,
                                    onClick = {
                                        viewModel.onBookOpened(book.id)
                                        onOpenBook(book.id)
                                    },
                                    onLongClick = { viewModel.onRequestDeleteBook(book) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.isStatsSheetVisible) {
        ReadingStatsBottomSheet(
            stats = uiState.readingStats,
            totalBooksCount = uiState.books.size,
            onDismiss = viewModel::onDismissStatsSheet
        )
    }

    uiState.pendingDeleteBook?.let { bookToDelete ->
        DeleteBookConfirmationDialog(
            book = bookToDelete,
            onConfirm = viewModel::onConfirmDeleteBook,
            onDismiss = viewModel::onDismissDeleteDialog
        )
    }
}

@Composable
private fun LibrarySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearchDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier,
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        placeholder = {
            Text(
                text = "Search titles, authors, EPUB, PDF…",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search"
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearchDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedBorderColor = MaterialTheme.colorScheme.primary
        )
    )
}
