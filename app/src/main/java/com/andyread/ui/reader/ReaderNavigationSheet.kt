package com.andyread.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.Bookmark
import com.andyread.domain.model.Highlight
import com.andyread.domain.model.HighlightColor
import com.andyread.domain.model.TocItem
import com.andyread.ui.theme.ReaderSurfacePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderNavigationAndAnnotationsSheet(
    bookFormat: BookFormat,
    tocItems: List<TocItem>,
    bookmarks: List<Bookmark>,
    highlights: List<Highlight>,
    activeUnitIndex: Int,
    palette: ReaderSurfacePalette,
    onDismiss: () -> Unit,
    onSelectTocItem: (TocItem) -> Unit,
    onAddOrToggleBookmark: () -> Unit,
    onJumpToBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onJumpToHighlight: (Highlight) -> Unit,
    onDeleteHighlight: (Long) -> Unit,
    onExportMarkdown: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var selectedTab by remember { mutableIntStateOf(0) }
    val annotationsCount = bookmarks.size + highlights.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.chromeBackground,
        contentColor = palette.content
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                contentColor = palette.accent,
                indicator = { tabPositions ->
                    if (selectedTab < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = palette.accent
                        )
                    }
                },
                divider = {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = palette.secondaryContent.copy(alpha = 0.22f)
                    )
                }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = {
                        Text(
                            text = "Contents",
                            color = if (selectedTab == 0) palette.accent else palette.secondaryContent
                        )
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        val badge = if (annotationsCount > 0) " ($annotationsCount)" else ""
                        Text(
                            text = "Bookmarks & Highlights$badge",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (selectedTab == 1) palette.accent else palette.secondaryContent
                        )
                    }
                )
            }

            when (selectedTab) {
                0 -> TocListContent(
                    tocItems = tocItems,
                    activeUnitIndex = activeUnitIndex,
                    palette = palette,
                    onSelectTocItem = onSelectTocItem
                )

                1 -> AnnotationsListContent(
                    bookFormat = bookFormat,
                    bookmarks = bookmarks,
                    highlights = highlights,
                    palette = palette,
                    onAddOrToggleBookmark = onAddOrToggleBookmark,
                    onJumpToBookmark = onJumpToBookmark,
                    onDeleteBookmark = onDeleteBookmark,
                    onJumpToHighlight = onJumpToHighlight,
                    onDeleteHighlight = onDeleteHighlight,
                    onExportMarkdown = onExportMarkdown
                )
            }
        }
    }
}

@Composable
private fun TocListContent(
    tocItems: List<TocItem>,
    activeUnitIndex: Int,
    palette: ReaderSurfacePalette,
    onSelectTocItem: (TocItem) -> Unit
) {
    if (tocItems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No Table of Contents entries available.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondaryContent
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(
            items = tocItems,
            key = { it.id }
        ) { item ->
            val isActive = item.unitIndex == activeUnitIndex
            val startIndent = (20 + (item.depth.coerceAtMost(4) * 18)).dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectTocItem(item) }
                    .background(
                        if (isActive) palette.accent.copy(alpha = 0.13f) else Color.Transparent
                    )
                    .padding(start = startIndent, end = 20.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isActive) palette.accent else palette.content,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AnnotationsListContent(
    bookFormat: BookFormat,
    bookmarks: List<Bookmark>,
    highlights: List<Highlight>,
    palette: ReaderSurfacePalette,
    onAddOrToggleBookmark: () -> Unit,
    onJumpToBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onJumpToHighlight: (Highlight) -> Unit,
    onDeleteHighlight: (Long) -> Unit,
    onExportMarkdown: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Quick Action Header: Bookmark Current Spot & Export Notes as Markdown
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onAddOrToggleBookmark,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BookmarkAdd,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Bookmark",
                    color = palette.content,
                    maxLines = 1
                )
            }

            OutlinedButton(
                onClick = onExportMarkdown,
                enabled = highlights.isNotEmpty() || bookmarks.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Export .md",
                    color = palette.content,
                    maxLines = 1
                )
            }
        }

        if (highlights.isEmpty() && bookmarks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "No highlights or bookmarks yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.content
                )
                Text(
                    text = if (bookFormat == BookFormat.EPUB) {
                        "Long-press any text to highlight with 4 colors and notes, or tap Bookmark to save your spot."
                    } else {
                        "Tap Bookmark to save important pages and jump back to them anytime."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryContent
                )
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (highlights.isNotEmpty()) {
                item(key = "header_highlights") {
                    Text(
                        text = "Highlights (${highlights.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryContent,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                items(
                    items = highlights,
                    key = { "highlight_${it.id}" }
                ) { highlight ->
                    HighlightListItem(
                        highlight = highlight,
                        bookFormat = bookFormat,
                        palette = palette,
                        onClick = { onJumpToHighlight(highlight) },
                        onDelete = { onDeleteHighlight(highlight.id) }
                    )
                }
            }

            if (bookmarks.isNotEmpty()) {
                item(key = "header_bookmarks") {
                    Text(
                        text = "Bookmarks (${bookmarks.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryContent,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }

                items(
                    items = bookmarks,
                    key = { "bookmark_${it.id}" }
                ) { bookmark ->
                    BookmarkListItem(
                        bookmark = bookmark,
                        palette = palette,
                        onClick = { onJumpToBookmark(bookmark) },
                        onDelete = { onDeleteBookmark(bookmark.id) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HighlightListItem(
    highlight: Highlight,
    bookFormat: BookFormat,
    palette: ReaderSurfacePalette,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val highlightColor = HighlightColor.fromHex(highlight.colorHex)
    val unitLabel = when (bookFormat) {
        BookFormat.PDF -> "Page ${highlight.unitIndex + 1}"
        BookFormat.EPUB -> "Section ${highlight.unitIndex + 1}"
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
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(highlightColor.colorHex))
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "\"${highlight.selectedText}\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.content,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (!highlight.note.isNullOrBlank()) {
                    Text(
                        text = highlight.note,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = palette.accent,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$unitLabel · ${highlightColor.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryContent
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete highlight",
                    tint = palette.secondaryContent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun BookmarkListItem(
    bookmark: Bookmark,
    palette: ReaderSurfacePalette,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Bookmark,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = bookmark.label,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete bookmark",
                    tint = palette.secondaryContent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
