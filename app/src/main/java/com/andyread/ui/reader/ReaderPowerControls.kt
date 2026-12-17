package com.andyread.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andyread.data.local.datastore.ReaderPreferencesDataSource
import com.andyread.domain.model.HighlightColor
import com.andyread.ui.theme.ReaderSurfacePalette
import kotlin.math.roundToInt

/**
 * Dialog allowing the user to pick one of 4 curated highlight colors (Yellow, Mint, Coral, Lavender)
 * and attach an optional note to an EPUB passage captured from Android's text-selection ActionMode.
 */
@Composable
fun HighlightComposerDialog(
    selection: PendingHighlightSelection,
    palette: ReaderSurfacePalette,
    onSave: (HighlightColor, String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedColor by remember { mutableStateOf(HighlightColor.YELLOW) }
    var noteText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.chromeBackground,
        titleContentColor = palette.content,
        textContentColor = palette.content,
        title = {
            Text(
                text = "Save Highlight",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(selectedColor.colorHex).copy(alpha = if (palette.isDark) 0.25f else 0.45f)
                ) {
                    Text(
                        text = "\"${selection.selectedText}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.content,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                // 4 Highlight Color Swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HighlightColor.entries.forEach { color ->
                        val isSelected = selectedColor == color
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color(color.colorHex))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) palette.accent else palette.secondaryContent.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = color },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = color.displayName,
                                        tint = Color(0xFF1A1A1A),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = color.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) palette.accent else palette.secondaryContent
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Add an optional note") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selectedColor, noteText) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Floating Teleprompter Auto-Scroll Play/Pause pill with live speed slider (`10dp/s` – `150dp/s`).
 */
@Composable
fun AutoScrollTeleprompterPill(
    isPlaying: Boolean,
    speedDpPerSec: Float,
    palette: ReaderSurfacePalette,
    onTogglePlayPause: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        shape = RoundedCornerShape(28.dp),
        color = palette.chromeBackground.copy(alpha = 0.96f),
        shadowElevation = 8.dp,
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause auto-scroll" else "Play auto-scroll",
                    tint = palette.accent
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isPlaying) "Auto-Scroll" else "Paused",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.content
                    )
                    Text(
                        text = "${speedDpPerSec.roundToInt()} dp/s",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent
                    )
                }
                Slider(
                    value = speedDpPerSec.coerceIn(
                        ReaderPreferencesDataSource.MIN_AUTO_SCROLL_DP_PER_SEC,
                        ReaderPreferencesDataSource.MAX_AUTO_SCROLL_DP_PER_SEC
                    ),
                    onValueChange = onSpeedChange,
                    valueRange = ReaderPreferencesDataSource.MIN_AUTO_SCROLL_DP_PER_SEC..ReaderPreferencesDataSource.MAX_AUTO_SCROLL_DP_PER_SEC,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.secondaryContent.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.height(28.dp)
                )
            }

            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close auto-scroll",
                    tint = palette.secondaryContent
                )
            }
        }
    }
}

/**
 * Left-edge vertical drag strip for smooth in-app screen brightness adjustment,
 * accompanied by a compact translucent brightness HUD pill while dragging.
 */
@Composable
fun LeftEdgeBrightnessGestureStrip(
    currentBrightness: Float,
    isHudVisible: Boolean,
    palette: ReaderSurfacePalette,
    onDragStart: () -> Unit,
    onDragDelta: (deltaFraction: Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(34.dp)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { onDragStart() },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val heightPx = size.height.coerceAtLeast(1)
                        val deltaFraction = -dragAmount / (heightPx * 0.65f)
                        onDragDelta(deltaFraction)
                    }
                )
            }
    )

    AnimatedVisibility(
        visible = isHudVisible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .padding(start = 24.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.chromeBackground.copy(alpha = 0.94f),
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Brightness6,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(20.dp)
                )
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(100.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.secondaryContent.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(currentBrightness.coerceIn(0.02f, 1f))
                            .clip(RoundedCornerShape(3.dp))
                            .background(palette.accent)
                    )
                }
                Text(
                    text = "${(currentBrightness * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.content
                )
            }
        }
    }
}

/**
 * Lightweight inline floating definition card triggered from the EPUB ActionMode "Define" action.
 * Shows live dictionary meanings without leaving the reader, plus native System Dictionary /
 * Translate (`ACTION_DEFINE` / `ACTION_PROCESS_TEXT`) and clean web lookup fallbacks.
 */
@Composable
fun WordLookupFloatingCard(
    state: WordLookupUiState,
    palette: ReaderSurfacePalette,
    onSystemDictionaryClick: (String) -> Unit,
    onWebLookupClick: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        shape = RoundedCornerShape(18.dp),
        color = palette.chromeBackground,
        shadowElevation = 10.dp,
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = state.word,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!state.phonetic.isNullOrBlank()) {
                            Text(
                                text = state.phonetic,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryContent
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close definition",
                        tint = palette.secondaryContent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = palette.secondaryContent.copy(alpha = 0.22f)
            )

            when {
                state.isLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = palette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Looking up \"${state.word}\"…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryContent
                        )
                    }
                }

                state.entries.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.entries.take(3).forEach { entry ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.partOfSpeech,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontStyle = FontStyle.Italic,
                                    color = palette.accent
                                )
                                Text(
                                    text = entry.definition,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.content,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!entry.example.isNullOrBlank()) {
                                    Text(
                                        text = "\"${entry.example}\"",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontStyle = FontStyle.Italic,
                                        color = palette.secondaryContent,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                else -> {
                    Text(
                        text = state.fallbackMessage ?: "No definition available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryContent
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistChip(
                    onClick = { onSystemDictionaryClick(state.word) },
                    label = {
                        Text(
                            text = "Define / Translate",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.content
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                AssistChip(
                    onClick = { onWebLookupClick(state.word) },
                    label = {
                        Text(
                            text = "Web Lookup",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.content
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }
    }
}
