package com.andyread.engine.pdf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andyread.domain.model.ReaderNavigationCommand
import com.andyread.domain.model.ReaderTheme
import com.andyread.domain.model.ViewportScrollDirection
import com.andyread.ui.theme.toSurfacePalette
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Virtualized continuous vertical PDF reader powered by `LazyColumn`, [PdfPageRendererEngine],
 * a 2-page prefetch buffer, Smart Margin Crop, night-reading color inversion, and pinch-to-zoom.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfContinuousReaderView(
    engine: PdfPageRendererEngine,
    pageCount: Int,
    readerTheme: ReaderTheme,
    smartMarginCrop: Boolean,
    initialPageIndex: Int,
    initialOffsetFraction: Float,
    navigationCommand: ReaderNavigationCommand?,
    onCommandHandled: (Long) -> Unit,
    onPositionChanged: (overallProgress: Float, pageIndex: Int, pageOffsetFraction: Float, pageTitle: String) -> Unit,
    onContentTap: () -> Unit,
    onUserTouchDown: () -> Unit,
    onRegisterAutoScrollConsumer: (((Int) -> Boolean)?) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = readerTheme.toSurfacePalette()
    val currentOnPositionChanged by rememberUpdatedState(onPositionChanged)
    val currentOnContentTap by rememberUpdatedState(onContentTap)
    val currentOnUserTouchDown by rememberUpdatedState(onUserTouchDown)
    val currentOnCommandHandled by rememberUpdatedState(onCommandHandled)

    val safeInitialPage = initialPageIndex.coerceIn(0, max(pageCount - 1, 0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitialPage)

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    // Restore exact sub-page vertical offset once viewport dimensions are available
    // (including smoothly preserving exact spot after screen rotation)
    val capturedRestorePage = remember(engine) { safeInitialPage }
    val capturedRestoreOffset = remember(engine) { initialOffsetFraction.coerceIn(0f, 1f) }
    var lastViewportWidthPx by remember(engine) { mutableStateOf(0) }

    val pageColorFilter = remember(readerTheme) {
        PdfColorMatrixFactory.createColorFilter(readerTheme)
    }

    // Register smooth pixel-delta scroll consumer for Teleprompter Auto-Scroll
    DisposableEffect(listState) {
        onRegisterAutoScrollConsumer { deltaPx ->
            val consumed = listState.dispatchRawDelta(deltaPx.toFloat())
            consumed != 0f
        }
        onDispose {
            onRegisterAutoScrollConsumer(null)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .clipToBounds()
    ) {
        val viewportWidthPx = constraints.maxWidth.coerceAtLeast(360)
        val viewportHeightPx = constraints.maxHeight.coerceAtLeast(480)
        val renderWidthPx = (viewportWidthPx * 1.15f).roundToInt().coerceIn(480, 1600)

        val transformableState = rememberTransformableState { zoomChange, offsetChange, _ ->
            val newScale = (zoomScale * zoomChange).coerceIn(1f, 3.5f)
            val maxPanX = ((newScale - 1f) * viewportWidthPx) / 2f
            val maxPanY = ((newScale - 1f) * viewportHeightPx) / 2f

            val updatedOffset = if (newScale <= 1.01f) {
                Offset.Zero
            } else {
                Offset(
                    x = (panOffset.x + offsetChange.x).coerceIn(-maxPanX, maxPanX),
                    y = (panOffset.y + offsetChange.y).coerceIn(-maxPanY, maxPanY)
                )
            }
            zoomScale = newScale
            panOffset = updatedOffset
        }

        // Restore exact sub-page vertical offset on open and maintain ratio on portrait/landscape rotation
        LaunchedEffect(engine, pageCount, viewportWidthPx) {
            if (pageCount <= 0) return@LaunchedEffect
            if (lastViewportWidthPx == 0) {
                lastViewportWidthPx = viewportWidthPx
                val aspect = engine.getCachedAspectRatio(capturedRestorePage, smartMarginCrop)
                val estimatedPageHeightPx = (viewportWidthPx / aspect).roundToInt().coerceAtLeast(1)
                val scrollOffsetPx = (capturedRestoreOffset * estimatedPageHeightPx).roundToInt()
                listState.scrollToItem(
                    index = capturedRestorePage,
                    scrollOffset = scrollOffsetPx
                )
            } else if (lastViewportWidthPx != viewportWidthPx) {
                // Viewport width changed (rotation): preserve exact page & fractional offset
                val prevWidth = lastViewportWidthPx
                lastViewportWidthPx = viewportWidthPx
                val activePage = listState.firstVisibleItemIndex.coerceIn(0, pageCount - 1)
                val aspect = engine.getCachedAspectRatio(activePage, smartMarginCrop)
                val oldPageHeight = (prevWidth / aspect).coerceAtLeast(1f)
                val offsetFrac = (listState.firstVisibleItemScrollOffset / oldPageHeight).coerceIn(0f, 1f)
                val newPageHeight = (viewportWidthPx / aspect).roundToInt().coerceAtLeast(1)
                zoomScale = 1f
                panOffset = Offset.Zero
                listState.scrollToItem(
                    index = activePage,
                    scrollOffset = (offsetFrac * newPageHeight).roundToInt()
                )
            }
        }

        // Handle scrubber seek, TOC jump, highlight jump, or Volume Key smooth scroll
        LaunchedEffect(navigationCommand?.commandId, pageCount) {
            val cmd = navigationCommand ?: return@LaunchedEffect
            if (pageCount <= 0) {
                currentOnCommandHandled(cmd.commandId)
                return@LaunchedEffect
            }

            when (cmd) {
                is ReaderNavigationCommand.SeekToProgress -> {
                    zoomScale = 1f
                    panOffset = Offset.Zero
                    val fraction = cmd.progressFraction.coerceIn(0f, 1f)
                    val targetPage = if (pageCount == 1) {
                        0
                    } else {
                        (fraction * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                    }
                    listState.scrollToItem(index = targetPage, scrollOffset = 0)
                }
                is ReaderNavigationCommand.JumpToUnit -> {
                    zoomScale = 1f
                    panOffset = Offset.Zero
                    val targetPage = cmd.unitIndex.coerceIn(0, pageCount - 1)
                    val aspect = engine.getCachedAspectRatio(targetPage, smartMarginCrop)
                    val estimatedPageHeightPx = (viewportWidthPx / aspect).roundToInt().coerceAtLeast(1)
                    val offsetPx = (cmd.offsetFraction.coerceIn(0f, 1f) * estimatedPageHeightPx).roundToInt()
                    listState.scrollToItem(index = targetPage, scrollOffset = offsetPx)
                }
                is ReaderNavigationCommand.JumpToHighlight -> {
                    zoomScale = 1f
                    panOffset = Offset.Zero
                    val targetPage = cmd.unitIndex.coerceIn(0, pageCount - 1)
                    listState.scrollToItem(index = targetPage, scrollOffset = 0)
                }
                is ReaderNavigationCommand.JumpToSearchMatch -> {
                    zoomScale = 1f
                    panOffset = Offset.Zero
                    val targetPage = cmd.unitIndex.coerceIn(0, pageCount - 1)
                    listState.scrollToItem(index = targetPage, scrollOffset = 0)
                }
                is ReaderNavigationCommand.ScrollViewport -> {
                    val step = viewportHeightPx * 0.82f
                    val delta = when (cmd.direction) {
                        ViewportScrollDirection.UP -> -step
                        ViewportScrollDirection.DOWN -> step
                    }
                    listState.animateScrollBy(delta)
                }
            }
            currentOnCommandHandled(cmd.commandId)
        }

        // Prefetch 2 pages ahead & behind the visible viewport
        LaunchedEffect(engine, listState, renderWidthPx, smartMarginCrop, pageCount) {
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                if (visible.isEmpty()) {
                    null
                } else {
                    visible.first().index..visible.last().index
                }
            }
                .distinctUntilChanged()
                .collect { visibleRange ->
                    if (visibleRange != null) {
                        engine.prefetchAround(
                            visibleRange = visibleRange,
                            targetWidthPx = renderWidthPx,
                            smartCrop = smartMarginCrop
                        )
                    }
                }
        }

        // Report exact page index, sub-page offset ratio, and overall progress
        LaunchedEffect(listState, pageCount) {
            snapshotFlow {
                val firstIndex = listState.firstVisibleItemIndex
                val firstOffset = listState.firstVisibleItemScrollOffset
                val firstItemSize = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == firstIndex }
                    ?.size ?: 0
                Triple(firstIndex, firstOffset, firstItemSize)
            }
                .distinctUntilChanged()
                .collect { (pageIndex, offsetPx, itemHeightPx) ->
                    if (pageCount <= 0) return@collect
                    val clampedPage = pageIndex.coerceIn(0, pageCount - 1)
                    val offsetFraction = if (itemHeightPx > 0) {
                        (offsetPx.toFloat() / itemHeightPx.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val overallProgress = if (pageCount <= 1) {
                        offsetFraction
                    } else {
                        ((clampedPage + offsetFraction) / (pageCount - 1).toFloat()).coerceIn(0f, 1f)
                    }
                    currentOnPositionChanged(
                        overallProgress,
                        clampedPage,
                        offsetFraction,
                        "Page ${clampedPage + 1} of $pageCount"
                    )
                }
        }

        LazyColumn(
            state = listState,
            userScrollEnabled = zoomScale <= 1.02f,
            contentPadding = PaddingValues(
                top = 68.dp,
                bottom = 96.dp,
                start = if (smartMarginCrop) 2.dp else 6.dp,
                end = if (smartMarginCrop) 2.dp else 6.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Observe initial touch-down without consuming so Auto-Scroll pauses immediately
                    awaitEachGesture {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            currentOnUserTouchDown()
                        }
                    }
                }
                .pointerInput(viewportWidthPx) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            val leftThird = viewportWidthPx / 3f
                            val rightThird = viewportWidthPx * (2f / 3f)
                            if (tapOffset.x in leftThird..rightThird) {
                                currentOnContentTap()
                            }
                        },
                        onDoubleTap = {
                            if (zoomScale > 1.15f) {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            } else {
                                zoomScale = 2.15f
                                panOffset = Offset.Zero
                            }
                        }
                    )
                }
                .transformable(
                    state = transformableState,
                    canPan = { zoomScale > 1.02f }
                )
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        ) {
            items(
                count = pageCount,
                key = { pageIndex -> pageIndex }
            ) { pageIndex ->
                PdfVirtualizedPageItem(
                    engine = engine,
                    pageIndex = pageIndex,
                    totalPages = pageCount,
                    renderWidthPx = renderWidthPx,
                    smartMarginCrop = smartMarginCrop,
                    colorFilter = pageColorFilter,
                    placeholderColor = palette.chromeBackground,
                    accentColor = palette.accent,
                    secondaryColor = palette.secondaryContent
                )
            }
        }
    }
}

@Composable
private fun PdfVirtualizedPageItem(
    engine: PdfPageRendererEngine,
    pageIndex: Int,
    totalPages: Int,
    renderWidthPx: Int,
    smartMarginCrop: Boolean,
    colorFilter: ColorFilter?,
    placeholderColor: Color,
    accentColor: Color,
    secondaryColor: Color
) {
    var bitmapHandle by remember(engine, pageIndex, renderWidthPx, smartMarginCrop) {
        mutableStateOf<RefCountedBitmap?>(null)
    }

    LaunchedEffect(engine, pageIndex, renderWidthPx, smartMarginCrop) {
        val acquired = engine.acquirePageBitmap(
            pageIndex = pageIndex,
            targetWidthPx = renderWidthPx,
            smartCrop = smartMarginCrop
        )
        bitmapHandle?.release()
        bitmapHandle = acquired
    }

    DisposableEffect(engine, pageIndex, renderWidthPx, smartMarginCrop) {
        onDispose {
            bitmapHandle?.release()
            bitmapHandle = null
        }
    }

    val currentHandle = bitmapHandle
    val imageBitmap = remember(currentHandle) {
        currentHandle?.takeIf { !it.isRecycled }?.bitmap?.asImageBitmap()
    }
    val aspectRatio = remember(currentHandle, smartMarginCrop) {
        if (currentHandle != null && !currentHandle.isRecycled && currentHandle.bitmap.height > 0) {
            (currentHandle.bitmap.width.toFloat() / currentHandle.bitmap.height.toFloat())
                .coerceIn(0.35f, 2.5f)
        } else {
            engine.getCachedAspectRatio(pageIndex, smartMarginCrop)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio),
        shape = RoundedCornerShape(4.dp),
        color = placeholderColor,
        shadowElevation = 1.dp
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Page ${pageIndex + 1} of $totalPages",
                contentScale = ContentScale.FillWidth,
                colorFilter = colorFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(4.dp))
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = accentColor.copy(alpha = 0.65f),
                    strokeWidth = 2.dp
                )
                Text(
                    text = "${pageIndex + 1}",
                    fontSize = 11.sp,
                    color = secondaryColor,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                )
            }
        }
    }
}
