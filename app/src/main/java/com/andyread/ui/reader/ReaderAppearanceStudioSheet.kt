package com.andyread.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FormatAlignJustify
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andyread.data.local.datastore.ReaderPreferencesDataSource
import com.andyread.domain.model.AppearanceEditScope
import com.andyread.domain.model.BookFormat
import com.andyread.domain.model.ReaderFontFamily
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.model.ReaderTextAlignment
import com.andyread.domain.model.ReaderTheme
import com.andyread.ui.theme.ReaderSurfacePalette
import com.andyread.ui.theme.toSurfacePalette
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderAppearanceStudioSheet(
    bookFormat: BookFormat,
    preferences: ReaderPreferences,
    editScope: AppearanceEditScope,
    hasCustomBookAppearance: Boolean,
    palette: ReaderSurfacePalette,
    onDismiss: () -> Unit,
    onSelectEditScope: (AppearanceEditScope) -> Unit,
    onSelectTheme: (ReaderTheme) -> Unit,
    onWarmthChange: (Float) -> Unit,
    onSelectFontFamily: (ReaderFontFamily) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onParagraphSpacingChange: (Int) -> Unit,
    onHorizontalMarginChange: (Int) -> Unit,
    onSelectTextAlignment: (ReaderTextAlignment) -> Unit,
    onToggleSmartMarginCrop: () -> Unit,
    onToggleVolumeKeyNavigation: () -> Unit,
    onResetAppearance: () -> Unit,
    onResetBookOverridesToGlobal: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reading Comfort Studio",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.content
                    )
                    Text(
                        text = if (bookFormat == BookFormat.EPUB) {
                            "Live typography, color themes & warmth"
                        } else {
                            "Smart night-mode, margin crop & warmth"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryContent
                    )
                }

                if (editScope == AppearanceEditScope.ALL_BOOKS) {
                    TextButton(onClick = onResetAppearance) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Reset",
                            color = palette.accent,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            // Scope Segmented Toggle: "This Book" vs "All Books (Default)"
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val scopes = AppearanceEditScope.entries
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    scopes.forEachIndexed { index, scope ->
                        val isSelected = editScope == scope
                        SegmentedButton(
                            selected = isSelected,
                            onClick = { onSelectEditScope(scope) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = scopes.size
                            ),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = palette.accent.copy(alpha = 0.18f),
                                activeContentColor = palette.accent,
                                activeBorderColor = palette.accent,
                                inactiveContainerColor = Color.Transparent,
                                inactiveContentColor = palette.content,
                                inactiveBorderColor = palette.secondaryContent.copy(alpha = 0.32f)
                            )
                        ) {
                            Text(
                                text = scope.displayLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                if (hasCustomBookAppearance) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (editScope == AppearanceEditScope.THIS_BOOK) {
                                "Custom overrides active for this book"
                            } else {
                                "Book overrides take priority over defaults"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryContent,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onResetBookOverridesToGlobal) {
                            Text(
                                text = "Reset to Global Defaults",
                                color = palette.accent,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = palette.secondaryContent.copy(alpha = 0.22f)
            )

            // 1. Four Curated Color Themes
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSectionLabel(text = "Color Theme", palette = palette)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReaderTheme.entries.forEach { theme ->
                        ThemeSwatchCard(
                            theme = theme,
                            isSelected = preferences.theme == theme,
                            accentColor = palette.accent,
                            labelColor = palette.content,
                            onClick = { onSelectTheme(theme) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 2. Blue-Light Warmth Filter (0% - 60%)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val warmthPercent = (preferences.warmthFilter * 100f).roundToInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WbTwilight,
                            contentDescription = null,
                            tint = Color(0xFFFF9800),
                            modifier = Modifier.size(18.dp)
                        )
                        StudioSectionLabel(text = "Blue-Light Warmth", palette = palette)
                    }
                    Text(
                        text = if (warmthPercent == 0) "Off" else "$warmthPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent
                    )
                }
                Slider(
                    value = preferences.warmthFilter.coerceIn(0f, ReaderPreferencesDataSource.MAX_WARMTH_FILTER),
                    onValueChange = onWarmthChange,
                    valueRange = 0f..ReaderPreferencesDataSource.MAX_WARMTH_FILTER,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFFFF9800),
                        activeTrackColor = Color(0xFFFF9800),
                        inactiveTrackColor = palette.secondaryContent.copy(alpha = 0.25f)
                    )
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = palette.secondaryContent.copy(alpha = 0.22f)
            )

            // 3. Format-Specific Ergonomics
            when (bookFormat) {
                BookFormat.EPUB -> {
                    EpubTypographySection(
                        preferences = preferences,
                        palette = palette,
                        onSelectFontFamily = onSelectFontFamily,
                        onFontSizeChange = onFontSizeChange,
                        onLineHeightChange = onLineHeightChange,
                        onParagraphSpacingChange = onParagraphSpacingChange,
                        onHorizontalMarginChange = onHorizontalMarginChange,
                        onSelectTextAlignment = onSelectTextAlignment
                    )
                }

                BookFormat.PDF -> {
                    PdfComfortSection(
                        preferences = preferences,
                        palette = palette,
                        onToggleSmartMarginCrop = onToggleSmartMarginCrop
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = palette.secondaryContent.copy(alpha = 0.22f)
            )

            // 4. Hardware Controls (Volume Key Scrolling)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.content.copy(alpha = 0.05f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleVolumeKeyNavigation)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = if (preferences.volumeKeyNavigation) palette.accent else palette.content
                        )
                        Column {
                            Text(
                                text = "Volume Key Scrolling",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.content
                            )
                            Text(
                                text = "Use Volume Up & Down buttons to scroll smoothly",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryContent
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = preferences.volumeKeyNavigation,
                        onCheckedChange = { onToggleVolumeKeyNavigation() },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = palette.accent
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatchCard(
    theme: ReaderTheme,
    isSelected: Boolean,
    accentColor: Color,
    labelColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swatchPalette = theme.toSurfacePalette()
    val borderColor = if (isSelected) accentColor else swatchPalette.secondaryContent.copy(alpha = 0.35f)
    val borderWidth = if (isSelected) 2.5.dp else 1.dp

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(swatchPalette.background)
                .border(borderWidth, borderColor, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Aa",
                color = swatchPalette.content,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp
            )
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = if (swatchPalette.isDark) Color.Black else Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }
        Text(
            text = theme.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) accentColor else labelColor,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EpubTypographySection(
    preferences: ReaderPreferences,
    palette: ReaderSurfacePalette,
    onSelectFontFamily: (ReaderFontFamily) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onParagraphSpacingChange: (Int) -> Unit,
    onHorizontalMarginChange: (Int) -> Unit,
    onSelectTextAlignment: (ReaderTextAlignment) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Font Family (2x2 grid)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioSectionLabel(text = "Typeface", palette = palette)
            val fonts = ReaderFontFamily.entries
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fonts.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { family ->
                            val isSelected = preferences.fontFamily == family
                            val previewFont = when (family) {
                                ReaderFontFamily.SANS_SERIF -> FontFamily.SansSerif
                                ReaderFontFamily.SERIF -> FontFamily.Serif
                                ReaderFontFamily.MONOSPACE -> FontFamily.Monospace
                                ReaderFontFamily.OPEN_DYSLEXIC -> FontFamily.SansSerif
                            }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectFontFamily(family) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    palette.accent.copy(alpha = 0.16f)
                                } else {
                                    palette.content.copy(alpha = 0.05f)
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 0.75.dp,
                                    color = if (isSelected) {
                                        palette.accent
                                    } else {
                                        palette.secondaryContent.copy(alpha = 0.25f)
                                    }
                                )
                            ) {
                                Text(
                                    text = family.displayName,
                                    fontFamily = previewFont,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    letterSpacing = if (family == ReaderFontFamily.OPEN_DYSLEXIC) 0.5.sp else 0.sp,
                                    color = if (isSelected) palette.accent else palette.content,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Font Size (14sp - 32sp) with fine-step +/- controls
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioSectionLabel(text = "Font Size", palette = palette)
                Text(
                    text = "${preferences.fontSizeSp.roundToInt()} sp",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onFontSizeChange((preferences.fontSizeSp - 1f).coerceAtLeast(14f)) },
                    enabled = preferences.fontSizeSp > 14f
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease font size",
                        tint = palette.content
                    )
                }
                Slider(
                    value = preferences.fontSizeSp.coerceIn(14f, 32f),
                    onValueChange = { onFontSizeChange(it.roundToInt().toFloat()) },
                    valueRange = 14f..32f,
                    steps = 17,
                    colors = studioSliderColors(palette),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onFontSizeChange((preferences.fontSizeSp + 1f).coerceAtMost(32f)) },
                    enabled = preferences.fontSizeSp < 32f
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase font size",
                        tint = palette.content
                    )
                }
            }
        }

        // Line Height (1.2 - 2.2)
        StudioSliderRow(
            label = "Line Height",
            valueText = String.format(Locale.US, "%.2f×", preferences.lineHeightMultiplier),
            value = preferences.lineHeightMultiplier.coerceIn(1.2f, 2.2f),
            valueRange = 1.2f..2.2f,
            steps = 19,
            palette = palette,
            onValueChange = { raw ->
                val snapped = (raw * 20f).roundToInt() / 20f
                onLineHeightChange(snapped)
            }
        )

        // Paragraph Spacing (8dp - 32dp)
        StudioSliderRow(
            label = "Paragraph Spacing",
            valueText = "${preferences.paragraphSpacingDp} dp",
            value = preferences.paragraphSpacingDp.coerceIn(8, 32).toFloat(),
            valueRange = 8f..32f,
            steps = 11,
            palette = palette,
            onValueChange = { raw ->
                onParagraphSpacingChange(raw.roundToInt().coerceIn(8, 32))
            }
        )

        // Horizontal Screen Margins (8dp - 32dp)
        StudioSliderRow(
            label = "Side Margins",
            valueText = "${preferences.horizontalMarginDp} dp",
            value = preferences.horizontalMarginDp.coerceIn(8, 32).toFloat(),
            valueRange = 8f..32f,
            steps = 11,
            palette = palette,
            onValueChange = { raw ->
                onHorizontalMarginChange(raw.roundToInt().coerceIn(8, 32))
            }
        )

        // Text Alignment (Left vs. Justify)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioSectionLabel(text = "Text Alignment", palette = palette)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderTextAlignment.entries.forEach { alignment ->
                    val isSelected = preferences.textAlignment == alignment
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectTextAlignment(alignment) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            palette.accent.copy(alpha = 0.16f)
                        } else {
                            palette.content.copy(alpha = 0.05f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 0.75.dp,
                            color = if (isSelected) {
                                palette.accent
                            } else {
                                palette.secondaryContent.copy(alpha = 0.25f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = when (alignment) {
                                    ReaderTextAlignment.LEFT -> Icons.AutoMirrored.Rounded.FormatAlignLeft
                                    ReaderTextAlignment.JUSTIFY -> Icons.Rounded.FormatAlignJustify
                                },
                                contentDescription = null,
                                tint = if (isSelected) palette.accent else palette.content,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = alignment.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) palette.accent else palette.content
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfComfortSection(
    preferences: ReaderPreferences,
    palette: ReaderSurfacePalette,
    onToggleSmartMarginCrop: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.content.copy(alpha = 0.05f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleSmartMarginCrop)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Crop,
                        contentDescription = null,
                        tint = if (preferences.smartMarginCrop) palette.accent else palette.content
                    )
                    Column {
                        Text(
                            text = "Smart Margin Crop",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.content
                        )
                        Text(
                            text = "Trims excess outer PDF margins so text fills the screen",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryContent
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = preferences.smartMarginCrop,
                    onCheckedChange = { onToggleSmartMarginCrop() },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = palette.accent
                    )
                )
            }
        }

        if (preferences.theme == ReaderTheme.DARK || preferences.theme == ReaderTheme.OLED_BLACK) {
            Text(
                text = "Smart Night-Mode active: luminance is inverted with 180° hue preservation so photos and charts retain natural colors.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryContent
            )
        }
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    palette: ReaderSurfacePalette,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioSectionLabel(text = label, palette = palette)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = studioSliderColors(palette),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun StudioSectionLabel(
    text: String,
    palette: ReaderSurfacePalette
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = palette.content
    )
}

@Composable
private fun studioSliderColors(palette: ReaderSurfacePalette) = SliderDefaults.colors(
    thumbColor = palette.accent,
    activeTrackColor = palette.accent,
    inactiveTrackColor = palette.secondaryContent.copy(alpha = 0.25f)
)
