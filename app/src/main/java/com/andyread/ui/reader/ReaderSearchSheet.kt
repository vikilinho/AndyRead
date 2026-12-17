package com.andyread.ui.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.InBookSearchResult
import com.andyread.domain.model.ReaderTheme
import com.andyread.engine.pdf.PdfColorMatrixFactory
import com.andyread.engine.pdf.PdfPageRendererEngine
import com.andyread.engine.pdf.RefCountedBitmap
import com.andyread.ui.theme.ReaderSurfacePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderInBookSearchSheet(
    bookFormat: BookFormat,
    query: String,
    results: List<InBookSearchResult>,
    isSearching: Boolean,
    isPdfScannedImageOnly: Boolean,
    pdfEngine: PdfPageRendererEngine?,
    readerTheme: ReaderTheme,
    palette: ReaderSurfacePalette,
    onQueryChange: (String) -> Unit,
    onSelectResult: (InBookSearchResult) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        scrimColor = Color.Black.copy(alpha = 0.22f),
        containerColor = palette.chromeBackground,
        contentColor = palette.content
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                placeholder = {
                    Text(
                        text = if (bookFormat == BookFormat.PDF) {
                            "Search text or enter page number…"
                        } else {
                            "Search inside this book…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryContent
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = palette.accent
                    )
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = palette.secondaryContent
                            )
                        }
                    }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.content,
                    unfocusedTextColor = palette.content,
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.secondaryContent.copy(alpha = 0.35f),
                    focusedContainerColor = palette.background.copy(alpha = 0.65f),
                    unfocusedContainerColor = palette.background.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (isSearching) {
                LinearProgressIndicator(
                    color = palette.accent,
                    trackColor = palette.secondaryContent.copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (isPdfScannedImageOnly && bookFormat == BookFormat.PDF) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accent.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "This PDF appears to be scanned or image-only. Enter a page number (e.g. 12) to jump directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.content,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (!isSearching && query.trim().length >= 2 && results.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No matches found for \"${query.trim()}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryContent
                    )
                }
            } else if (results.isNotEmpty()) {
                Text(
                    text = "${results.size} ${if (results.size == 1) "match" else "matches"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryContent,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = palette.secondaryContent.copy(alpha = 0.2f)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = results,
                        key = { it.id }
                    ) { result ->
                        SearchResultCard(
                            result = result,
                            bookFormat = bookFormat,
                            pdfEngine = pdfEngine,
                            readerTheme = readerTheme,
                            palette = palette,
                            onClick = { onSelectResult(result) }
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    result: InBookSearchResult,
    bookFormat: BookFormat,
    pdfEngine: PdfPageRendererEngine?,
    readerTheme: ReaderTheme,
    palette: ReaderSurfacePalette,
    onClick: () -> Unit
) {
    val highlightedSnippet = remember(result.snippet, result.matchQuery, palette.accent) {
        buildHighlightedSnippet(
            snippet = result.snippet,
            query = result.matchQuery,
            accentColor = palette.accent
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = palette.content.copy(alpha = 0.05f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (bookFormat == BookFormat.PDF && pdfEngine != null) {
                PdfPageMiniPreview(
                    engine = pdfEngine,
                    pageIndex = result.unitIndex,
                    readerTheme = readerTheme,
                    placeholderColor = palette.secondaryContent.copy(alpha = 0.15f),
                    modifier = Modifier
                        .width(42.dp)
                        .aspectRatio(0.72f)
                        .clip(RoundedCornerShape(4.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = result.chapterOrPageTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = highlightedSnippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.content,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PdfPageMiniPreview(
    engine: PdfPageRendererEngine,
    pageIndex: Int,
    readerTheme: ReaderTheme,
    placeholderColor: Color,
    modifier: Modifier = Modifier
) {
    var handle by remember(engine, pageIndex) { mutableStateOf<RefCountedBitmap?>(null) }
    val colorFilter = remember(readerTheme) { PdfColorMatrixFactory.createColorFilter(readerTheme) }

    LaunchedEffect(engine, pageIndex) {
        val acquired = engine.acquirePageBitmap(
            pageIndex = pageIndex,
            targetWidthPx = 140,
            smartCrop = false
        )
        handle?.release()
        handle = acquired
    }

    DisposableEffect(engine, pageIndex) {
        onDispose {
            handle?.release()
            handle = null
        }
    }

    val imageBitmap = remember(handle) {
        handle?.takeIf { !it.isRecycled }?.bitmap?.asImageBitmap()
    }

    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Page ${pageIndex + 1} preview",
            contentScale = ContentScale.Crop,
            colorFilter = colorFilter,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier.background(placeholderColor))
    }
}

private fun buildHighlightedSnippet(
    snippet: String,
    query: String,
    accentColor: Color
) = buildAnnotatedString {
    if (query.isBlank()) {
        append(snippet)
        return@buildAnnotatedString
    }
    val lowerSnippet = snippet.lowercase()
    val lowerQuery = query.lowercase()
    var cursor = 0
    while (cursor < snippet.length) {
        val idx = lowerSnippet.indexOf(lowerQuery, startIndex = cursor)
        if (idx < 0) {
            append(snippet.substring(cursor))
            break
        }
        if (idx > cursor) {
            append(snippet.substring(cursor, idx))
        }
        withStyle(
            SpanStyle(
                color = accentColor,
                fontWeight = FontWeight.Bold,
                background = accentColor.copy(alpha = 0.18f)
            )
        ) {
            append(snippet.substring(idx, (idx + query.length).coerceAtMost(snippet.length)))
        }
        cursor = idx + query.length.coerceAtLeast(1)
    }
}
