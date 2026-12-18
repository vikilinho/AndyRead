package com.andyread.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import java.net.URLEncoder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFormat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.ReaderErrorKind
import com.andyread.engine.epub.EpubContinuousReaderView
import com.andyread.engine.pdf.PdfContinuousReaderView
import com.andyread.ui.theme.ReaderSurfacePalette
import com.andyread.ui.theme.toSurfacePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val CHROME_AUTO_HIDE_DELAY_MS = 4_000L
private const val BRIGHTNESS_HUD_HIDE_DELAY_MS = 1_200L

@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val effectiveAppearance by viewModel.effectiveAppearance.collectAsStateWithLifecycle()
    val palette = effectiveAppearance.theme.toSurfacePalette()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Scroll consumer registered by active EPUB or PDF engine for frame-synced Teleprompter Auto-Scroll
    var autoScrollConsumer by remember { mutableStateOf<((Int) -> Boolean)?>(null) }

    // Left-edge screen brightness gesture state
    var inAppBrightness by remember { mutableFloatStateOf(readCurrentBrightness(context)) }
    var isAdjustingBrightness by remember { mutableStateOf(false) }
    var isBrightnessHudVisible by remember { mutableStateOf(false) }

    // Forward physical Volume Up/Down keys strictly while ReaderScreen is active & enabled
    DisposableEffect(uiState.preferences.volumeKeyNavigation) {
        viewModel.volumeKeyController.setInterceptionEnabled(uiState.preferences.volumeKeyNavigation)
        onDispose {
            viewModel.volumeKeyController.setInterceptionEnabled(false)
        }
    }

    // Restore system brightness override when exiting ReaderScreen
    DisposableEffect(Unit) {
        onDispose {
            val window = context.findActivity()?.window ?: return@onDispose
            val attrs = window.attributes
            if (attrs.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = attrs
            }
        }
    }

    // Track active reading sessions on ON_RESUME and flush exact position + stats on ON_PAUSE
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onLifecycleResume()
                Lifecycle.Event.ON_PAUSE -> viewModel.onLifecyclePause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.onLifecycleResume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onLifecyclePause()
        }
    }

    // Smooth hardware-synced Teleprompter Auto-Scroll loop using Compose's withFrameNanos
    LaunchedEffect(
        uiState.isAutoScrollPlaying,
        uiState.preferences.autoScrollSpeedDpPerSec,
        autoScrollConsumer
    ) {
        val consumer = autoScrollConsumer ?: return@LaunchedEffect
        if (!uiState.isAutoScrollPlaying) return@LaunchedEffect

        var lastFrameNanos = 0L
        var fractionalPx = 0f
        val pxPerSecond = with(density) {
            uiState.preferences.autoScrollSpeedDpPerSec.dp.toPx()
        }

        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dtSeconds = ((frameNanos - lastFrameNanos) / 1_000_000_000f)
                        .coerceIn(0f, 0.1f)
                    fractionalPx += pxPerSecond * dtSeconds
                    val wholePx = fractionalPx.toInt()
                    if (wholePx >= 1) {
                        fractionalPx -= wholePx
                        val moved = consumer(wholePx)
                        if (!moved) {
                            viewModel.onPauseAutoScrollFromTouch()
                        }
                    }
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    // Auto-hide brightness HUD shortly after left-edge drag finishes
    LaunchedEffect(isAdjustingBrightness, isBrightnessHudVisible) {
        if (!isAdjustingBrightness && isBrightnessHudVisible) {
            delay(BRIGHTNESS_HUD_HIDE_DELAY_MS)
            isBrightnessHudVisible = false
        }
    }

    // Show transient bookmark/highlight confirmation messages
    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.onStatusMessageShown()
    }

    // Auto-hide toolbars after inactivity while the user is not scrubbing or interacting with sheets
    LaunchedEffect(
        uiState.isChromeVisible,
        uiState.isScrubbing,
        uiState.isTocSheetVisible,
        uiState.isAppearanceSheetVisible,
        uiState.isSearchSheetVisible,
        uiState.pendingHighlightSelection
    ) {
        if (
            uiState.isChromeVisible &&
            !uiState.isScrubbing &&
            !uiState.isTocSheetVisible &&
            !uiState.isAppearanceSheetVisible &&
            !uiState.isSearchSheetVisible &&
            uiState.pendingHighlightSelection == null
        ) {
            delay(CHROME_AUTO_HIDE_DELAY_MS)
            viewModel.onHideChrome()
        }
    }

    ReaderSystemBarsController(
        isChromeVisible = uiState.isChromeVisible,
        isDarkSurface = palette.isDark
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        when {
            uiState.isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(color = palette.accent)
                    Text(
                        text = "Preparing document…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryContent
                    )
                }
            }

            uiState.errorMessage != null -> {
                ReaderErrorRecoveryView(
                    errorKind = uiState.errorKind,
                    errorMessage = uiState.errorMessage.orEmpty(),
                    palette = palette,
                    onRetry = viewModel::onRetryLoad,
                    onRemoveFromLibrary = {
                        viewModel.onRemoveCorruptedBook(onRemoved = onNavigateBack)
                    },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(28.dp)
                )
            }

            uiState.book?.format == BookFormat.EPUB && uiState.preparedEpub != null -> {
                EpubContinuousReaderView(
                    preparedBook = uiState.preparedEpub!!,
                    epubCacheBaseDir = viewModel.epubCacheBaseDir,
                    preferences = effectiveAppearance,
                    highlights = uiState.highlights,
                    initialChapterIndex = uiState.currentUnitIndex,
                    initialChapterOffsetFraction = uiState.currentUnitOffsetFraction,
                    navigationCommand = uiState.navigationCommand,
                    onCommandHandled = viewModel::onNavigationCommandHandled,
                    onPositionChanged = { progress, chapterIdx, chapterOffset, chapterTitle ->
                        viewModel.onEnginePositionChanged(
                            overallProgress = progress,
                            unitIndex = chapterIdx,
                            unitOffsetFraction = chapterOffset,
                            chapterOrPageTitle = chapterTitle
                        )
                    },
                    onContentTap = {
                        viewModel.onUserInteraction()
                        viewModel.onToggleChrome()
                    },
                    onUserTouchDown = {
                        viewModel.onUserInteraction()
                        viewModel.onPauseAutoScrollFromTouch()
                    },
                    onHighlightRequested = viewModel::onHighlightSelectionCaptured,
                    onWordDefineRequested = viewModel::onWordDefineRequested,
                    onRegisterAutoScrollConsumer = { consumer -> autoScrollConsumer = consumer },
                    modifier = Modifier.fillMaxSize()
                )
            }

            uiState.book?.format == BookFormat.PDF && uiState.pdfEngine != null -> {
                PdfContinuousReaderView(
                    engine = uiState.pdfEngine!!,
                    pageCount = uiState.pdfPageCount,
                    readerTheme = effectiveAppearance.theme,
                    smartMarginCrop = effectiveAppearance.smartMarginCrop,
                    initialPageIndex = uiState.currentUnitIndex,
                    initialOffsetFraction = uiState.currentUnitOffsetFraction,
                    navigationCommand = uiState.navigationCommand,
                    onCommandHandled = viewModel::onNavigationCommandHandled,
                    onPositionChanged = { progress, pageIndex, pageOffset, pageTitle ->
                        viewModel.onEnginePositionChanged(
                            overallProgress = progress,
                            unitIndex = pageIndex,
                            unitOffsetFraction = pageOffset,
                            chapterOrPageTitle = pageTitle
                        )
                    },
                    onContentTap = {
                        viewModel.onUserInteraction()
                        viewModel.onToggleChrome()
                    },
                    onUserTouchDown = {
                        viewModel.onUserInteraction()
                        viewModel.onPauseAutoScrollFromTouch()
                    },
                    onRegisterAutoScrollConsumer = { consumer -> autoScrollConsumer = consumer },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Left-edge vertical swipe gesture for smooth in-app screen brightness adjustment
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxSize(),
            contentAlignment = Alignment.CenterStart
        ) {
            LeftEdgeBrightnessGestureStrip(
                currentBrightness = inAppBrightness,
                isHudVisible = isBrightnessHudVisible,
                palette = palette,
                onDragStart = {
                    inAppBrightness = readCurrentBrightness(context)
                    isAdjustingBrightness = true
                    isBrightnessHudVisible = true
                },
                onDragDelta = { deltaFraction ->
                    val updated = (inAppBrightness + deltaFraction).coerceIn(0.02f, 1f)
                    inAppBrightness = updated
                    applyWindowBrightness(context, updated)
                },
                onDragEnd = {
                    isAdjustingBrightness = false
                }
            )
        }

        // Auto-hiding Top Toolbar
        AnimatedVisibility(
            visible = uiState.isChromeVisible,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            ReaderTopToolbar(
                bookTitle = uiState.book?.title ?: "Reader",
                subtitle = uiState.currentChapterOrPageTitle.ifBlank { uiState.book?.author.orEmpty() },
                isPdf = uiState.book?.format == BookFormat.PDF,
                smartMarginCropEnabled = effectiveAppearance.smartMarginCrop,
                isBookmarked = uiState.isCurrentPositionBookmarked,
                isAutoScrollActive = uiState.isAutoScrollActive,
                hasCustomBookAppearance = uiState.hasCustomBookAppearance,
                palette = palette,
                onNavigateBack = {
                    viewModel.onLifecyclePause()
                    onNavigateBack()
                },
                onOpenSearch = viewModel::onOpenSearchSheet,
                onToggleBookmark = viewModel::onToggleBookmarkAtCurrentPosition,
                onToggleAutoScroll = viewModel::onToggleAutoScrollMode,
                onOpenNavigationSheet = viewModel::onOpenTocSheet,
                onToggleSmartMarginCrop = viewModel::onToggleSmartMarginCrop,
                onOpenAppearanceStudio = viewModel::onOpenAppearanceSheet
            )
        }

        // Floating Teleprompter Auto-Scroll Play/Pause pill (shown when Teleprompter Mode is active)
        AnimatedVisibility(
            visible = uiState.isAutoScrollActive && !uiState.isChromeVisible,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            AutoScrollTeleprompterPill(
                isPlaying = uiState.isAutoScrollPlaying,
                speedDpPerSec = uiState.preferences.autoScrollSpeedDpPerSec,
                palette = palette,
                onTogglePlayPause = viewModel::onToggleAutoScrollPlayPause,
                onSpeedChange = viewModel::onAutoScrollSpeedChange,
                onClose = viewModel::onCloseAutoScroll
            )
        }

        // Floating Inline Word Lookup / Definition Card (without leaving the reader)
        AnimatedVisibility(
            visible = uiState.wordLookupState != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            uiState.wordLookupState?.let { lookup ->
                WordLookupFloatingCard(
                    state = lookup,
                    palette = palette,
                    onSystemDictionaryClick = { word ->
                        launchSystemDictionaryOrTranslate(context, word)
                    },
                    onWebLookupClick = { word ->
                        launchWebWordLookup(context, word)
                    },
                    onDismiss = viewModel::onDismissWordLookup
                )
            }
        }

        // Auto-hiding Bottom Progress Scrubber
        AnimatedVisibility(
            visible = uiState.isChromeVisible && uiState.book != null && !uiState.isLoading && uiState.errorMessage == null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ReaderBottomProgressBar(
                chapterOrPageTitle = uiState.currentChapterOrPageTitle,
                progressFraction = uiState.displayedProgressFraction,
                progressPercent = uiState.displayedProgressPercent,
                palette = palette,
                onScrubProgress = viewModel::onScrubProgress,
                onScrubFinished = viewModel::onScrubFinished
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (uiState.isChromeVisible || uiState.isAutoScrollActive) 84.dp else 16.dp)
        )

        // Hardware-accelerated, non-intercepting Blue-Light Warmth amber overlay (0% - 60%)
        val warmthIntensity = effectiveAppearance.warmthFilter.coerceIn(0f, 0.60f)
        if (warmthIntensity > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer()
                    .background(Color(0xFFFF8C1A).copy(alpha = (warmthIntensity * 0.55f).coerceIn(0f, 0.35f)))
            )
        }
    }

    // In-Book Full-Text Search Sheet
    if (uiState.isSearchSheetVisible && uiState.book != null) {
        ReaderInBookSearchSheet(
            bookFormat = uiState.book!!.format,
            query = uiState.searchQuery,
            results = uiState.searchResults,
            isSearching = uiState.isSearching,
            isPdfScannedImageOnly = uiState.isPdfScannedImageOnly,
            pdfEngine = uiState.pdfEngine,
            readerTheme = effectiveAppearance.theme,
            palette = palette,
            onQueryChange = viewModel::onSearchQueryChange,
            onSelectResult = viewModel::onSelectSearchResult,
            onDismiss = viewModel::onDismissSearchSheet
        )
    }

    // 2-Tab Navigation & Annotations ModalBottomSheet (Contents + Bookmarks/Highlights + Markdown Export)
    if (uiState.isTocSheetVisible && uiState.book != null) {
        ReaderNavigationAndAnnotationsSheet(
            bookFormat = uiState.book!!.format,
            tocItems = uiState.tocItems,
            bookmarks = uiState.bookmarks,
            highlights = uiState.highlights,
            activeUnitIndex = uiState.currentUnitIndex,
            palette = palette,
            onDismiss = viewModel::onDismissTocSheet,
            onSelectTocItem = viewModel::onSelectTocItem,
            onAddOrToggleBookmark = viewModel::onToggleBookmarkAtCurrentPosition,
            onJumpToBookmark = viewModel::onJumpToBookmark,
            onDeleteBookmark = viewModel::onDeleteBookmark,
            onJumpToHighlight = viewModel::onJumpToHighlight,
            onDeleteHighlight = viewModel::onDeleteHighlight,
            onExportMarkdown = {
                val payload = viewModel.buildMarkdownNotesExport() ?: return@ReaderNavigationAndAnnotationsSheet
                shareMarkdownNotes(
                    context = context,
                    subject = payload.first,
                    markdown = payload.second
                )
            }
        )
    }

    // Reading Appearance & Comfort Studio ModalBottomSheet
    if (uiState.isAppearanceSheetVisible && uiState.book != null) {
        ReaderAppearanceStudioSheet(
            bookFormat = uiState.book!!.format,
            preferences = uiState.studioDisplayedPreferences,
            editScope = uiState.appearanceEditScope,
            hasCustomBookAppearance = uiState.hasCustomBookAppearance,
            palette = palette,
            onDismiss = viewModel::onDismissAppearanceSheet,
            onSelectEditScope = viewModel::onSelectAppearanceEditScope,
            onSelectTheme = viewModel::onSelectReaderTheme,
            onWarmthChange = viewModel::onWarmthFilterChange,
            onSelectFontFamily = viewModel::onSelectFontFamily,
            onFontSizeChange = viewModel::onFontSizeChange,
            onLineHeightChange = viewModel::onLineHeightChange,
            onParagraphSpacingChange = viewModel::onParagraphSpacingChange,
            onHorizontalMarginChange = viewModel::onHorizontalMarginChange,
            onSelectTextAlignment = viewModel::onSelectTextAlignment,
            onToggleSmartMarginCrop = viewModel::onToggleSmartMarginCrop,
            onToggleVolumeKeyNavigation = viewModel::onToggleVolumeKeyNavigation,
            onResetAppearance = viewModel::onResetAppearance,
            onResetBookOverridesToGlobal = viewModel::onResetBookOverridesToGlobal
        )
    }

    // EPUB Highlight Color & Note Composer Dialog
    uiState.pendingHighlightSelection?.let { selection ->
        HighlightComposerDialog(
            selection = selection,
            palette = palette,
            onSave = viewModel::onSaveHighlight,
            onDismiss = viewModel::onDismissHighlightDialog
        )
    }
}

@Composable
private fun ReaderErrorRecoveryView(
    errorKind: ReaderErrorKind?,
    errorMessage: String,
    palette: ReaderSurfacePalette,
    onRetry: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon = when (errorKind) {
        ReaderErrorKind.PASSWORD_PROTECTED -> Icons.Rounded.Lock
        else -> Icons.Rounded.ErrorOutline
    }
    val heading = when (errorKind) {
        ReaderErrorKind.PASSWORD_PROTECTED -> "Password-Protected PDF"
        ReaderErrorKind.CORRUPTED_FILE -> "Corrupted or Malformed Book"
        ReaderErrorKind.MISSING_FILE -> "Book File Unavailable"
        else -> "Unable to Open Book"
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(48.dp)
        )
        Text(
            text = heading,
            style = MaterialTheme.typography.titleLarge,
            color = palette.content,
            textAlign = TextAlign.Center
        )
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondaryContent,
            textAlign = TextAlign.Center
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 8.dp)
        ) {
            OutlinedButton(onClick = onRetry) {
                Text(text = "Retry", color = palette.content)
            }
            Button(
                onClick = onRemoveFromLibrary,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(text = "Remove from Library")
            }
        }
    }
}

@Composable
private fun ReaderTopToolbar(
    bookTitle: String,
    subtitle: String,
    isPdf: Boolean,
    smartMarginCropEnabled: Boolean,
    isBookmarked: Boolean,
    isAutoScrollActive: Boolean,
    hasCustomBookAppearance: Boolean,
    palette: ReaderSurfacePalette,
    onNavigateBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleAutoScroll: () -> Unit,
    onOpenNavigationSheet: () -> Unit,
    onToggleSmartMarginCrop: () -> Unit,
    onOpenAppearanceStudio: () -> Unit
) {
    Surface(
        color = palette.chromeBackground,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to library",
                        tint = palette.content
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp)
                ) {
                    Text(
                        text = bookTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search inside book",
                        tint = palette.content
                    )
                }

                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark current position",
                        tint = if (isBookmarked) palette.accent else palette.content
                    )
                }

                IconButton(
                    onClick = onToggleAutoScroll,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (isAutoScrollActive) {
                            palette.accent.copy(alpha = 0.16f)
                        } else {
                            Color.Transparent
                        }
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayCircleOutline,
                        contentDescription = "Hands-free auto-scroll",
                        tint = if (isAutoScrollActive) palette.accent else palette.content
                    )
                }

                if (isPdf) {
                    IconButton(
                        onClick = onToggleSmartMarginCrop,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = if (smartMarginCropEnabled) {
                                palette.accent.copy(alpha = 0.16f)
                            } else {
                                Color.Transparent
                            }
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Crop,
                            contentDescription = if (smartMarginCropEnabled) {
                                "Disable Smart Margin Crop"
                            } else {
                                "Enable Smart Margin Crop"
                            },
                            tint = if (smartMarginCropEnabled) palette.accent else palette.content
                        )
                    }
                }

                IconButton(onClick = onOpenNavigationSheet) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = "Contents, bookmarks & highlights",
                        tint = palette.content
                    )
                }

                if (hasCustomBookAppearance) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.accent.copy(alpha = 0.16f),
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenAppearanceStudio)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TextFormat,
                                contentDescription = "Reading Appearance & Comfort Studio (Custom overrides active)",
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Custom",
                                fontSize = 10.sp,
                                color = palette.accent,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                } else {
                    IconButton(onClick = onOpenAppearanceStudio) {
                        Icon(
                            imageVector = Icons.Rounded.TextFormat,
                            contentDescription = "Reading Appearance & Comfort Studio",
                            tint = palette.content
                        )
                    }
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = palette.secondaryContent.copy(alpha = 0.2f)
            )
        }
    }
}

@Composable
private fun ReaderBottomProgressBar(
    chapterOrPageTitle: String,
    progressFraction: Float,
    progressPercent: Int,
    palette: ReaderSurfacePalette,
    onScrubProgress: (Float) -> Unit,
    onScrubFinished: () -> Unit
) {
    Surface(
        color = palette.chromeBackground,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = chapterOrPageTitle.ifBlank { "Reading" },
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "$progressPercent%",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
            }

            Slider(
                value = progressFraction.coerceIn(0f, 1f),
                onValueChange = onScrubProgress,
                onValueChangeFinished = onScrubFinished,
                colors = SliderDefaults.colors(
                    thumbColor = palette.accent,
                    activeTrackColor = palette.accent,
                    inactiveTrackColor = palette.secondaryContent.copy(alpha = 0.28f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ReaderSystemBarsController(
    isChromeVisible: Boolean,
    isDarkSurface: Boolean
) {
    val view = LocalView.current
    val context = LocalContext.current

    DisposableEffect(view, isChromeVisible, isDarkSurface) {
        val window = context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.let {
            it.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.isAppearanceLightStatusBars = !isDarkSurface
            it.isAppearanceLightNavigationBars = !isDarkSurface
            if (isChromeVisible) {
                it.show(WindowInsetsCompat.Type.systemBars())
            } else {
                it.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private fun readCurrentBrightness(context: Context): Float {
    val windowBrightness = context.findActivity()?.window?.attributes?.screenBrightness
    if (windowBrightness != null && windowBrightness in 0f..1f) {
        return windowBrightness
    }
    return runCatching {
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        (raw / 255f).coerceIn(0.05f, 1f)
    }.getOrDefault(0.5f)
}

private fun applyWindowBrightness(context: Context, brightness: Float) {
    val window = context.findActivity()?.window ?: return
    val attrs = window.attributes
    attrs.screenBrightness = brightness.coerceIn(0.02f, 1f)
    window.attributes = attrs
}

private fun launchSystemDictionaryOrTranslate(context: Context, word: String) {
    val defineIntent = Intent("android.intent.action.DEFINE").apply {
        putExtra(Intent.EXTRA_TEXT, word)
    }
    if (defineIntent.resolveActivity(context.packageManager) != null) {
        context.startActivity(defineIntent)
        return
    }

    val processTextIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_PROCESS_TEXT, word)
        putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
    }
    if (processTextIntent.resolveActivity(context.packageManager) != null) {
        context.startActivity(Intent.createChooser(processTextIntent, "Define or Translate \"$word\""))
        return
    }

    launchWebWordLookup(context, word)
}

private fun launchWebWordLookup(context: Context, word: String) {
    val encoded = runCatching { URLEncoder.encode(word, Charsets.UTF_8.name()) }.getOrDefault(word)
    val uri = Uri.parse("https://en.wiktionary.org/wiki/$encoded")
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    }
}

private fun shareMarkdownNotes(
    context: Context,
    subject: String,
    markdown: String
) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/markdown"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, markdown)
    }
    val chooser = Intent.createChooser(sendIntent, "Export Notes as Markdown")
    context.startActivity(chooser)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
