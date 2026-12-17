package com.andyread.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import com.andyread.data.local.datastore.proto.LibraryLayoutModeProto
import com.andyread.data.local.datastore.proto.LibrarySortOrderProto
import com.andyread.data.local.datastore.proto.ReaderFontFamilyProto
import com.andyread.data.local.datastore.proto.ReaderPreferencesProto
import com.andyread.data.local.datastore.proto.ReaderThemeProto
import com.andyread.data.local.datastore.proto.ScrollModeProto
import com.andyread.data.local.datastore.proto.TextAlignmentProto
import com.andyread.domain.model.LibraryLayoutMode
import com.andyread.domain.model.LibrarySortOrder
import com.andyread.domain.model.ReaderFontFamily
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.model.ReaderTextAlignment
import com.andyread.domain.model.ReaderTheme
import com.andyread.domain.model.ScrollMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.readerPreferencesDataStore: DataStore<ReaderPreferencesProto> by dataStore(
    fileName = "reader_preferences.pb",
    serializer = ReaderPreferencesSerializer
)

class ReaderPreferencesDataSource(
    context: Context
) {
    private val dataStore: DataStore<ReaderPreferencesProto> = context.applicationContext.readerPreferencesDataStore

    val preferencesFlow: Flow<ReaderPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(ReaderPreferencesSerializer.defaultValue)
            } else {
                throw exception
            }
        }
        .map { proto -> proto.toDomain() }

    suspend fun setLibraryLayoutMode(mode: LibraryLayoutMode) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setLibraryLayoutMode(mode.toProto())
                .build()
        }
    }

    suspend fun setLibrarySortOrder(order: LibrarySortOrder) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setLibrarySortOrder(order.toProto())
                .build()
        }
    }

    suspend fun setReaderTheme(theme: ReaderTheme) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setTheme(theme.toProto())
                .build()
        }
    }

    suspend fun setScrollMode(mode: ScrollMode) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setScrollMode(mode.toProto())
                .build()
        }
    }

    suspend fun setSmartMarginCrop(enabled: Boolean) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setSmartMarginCrop(enabled)
                .build()
        }
    }

    suspend fun setWarmthFilter(intensity: Float) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setWarmthFilter(intensity.coerceIn(0f, MAX_WARMTH_FILTER))
                .build()
        }
    }

    suspend fun setVolumeKeyNavigation(enabled: Boolean) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setVolumeKeyNavigation(enabled)
                .build()
        }
    }

    suspend fun setAutoScrollSpeed(dpPerSec: Float) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setAutoScrollSpeedDpPerSec(dpPerSec.coerceIn(MIN_AUTO_SCROLL_DP_PER_SEC, MAX_AUTO_SCROLL_DP_PER_SEC))
                .build()
        }
    }

    suspend fun updateTypography(
        fontFamily: ReaderFontFamily? = null,
        fontSizeSp: Float? = null,
        lineHeightMultiplier: Float? = null,
        horizontalMarginDp: Int? = null,
        paragraphSpacingDp: Int? = null,
        textAlignment: ReaderTextAlignment? = null
    ) {
        dataStore.updateData { current ->
            val builder = current.toBuilder()
            fontFamily?.let { builder.setFontFamily(it.toProto()) }
            fontSizeSp?.let { builder.setFontSizeSp(it.coerceIn(14f, 32f)) }
            lineHeightMultiplier?.let { builder.setLineHeightMultiplier(it.coerceIn(1.2f, 2.2f)) }
            horizontalMarginDp?.let { builder.setHorizontalMarginDp(it.coerceIn(8, 32)) }
            paragraphSpacingDp?.let { builder.setParagraphSpacingDp(it.coerceIn(8, 32)) }
            textAlignment?.let { builder.setTextAlignment(it.toProto()) }
            builder.build()
        }
    }

    suspend fun resetReaderAppearance() {
        dataStore.updateData { current ->
            val defaults = ReaderPreferencesSerializer.defaultValue
            current.toBuilder()
                .setTheme(defaults.theme)
                .setFontFamily(defaults.fontFamily)
                .setFontSizeSp(defaults.fontSizeSp)
                .setLineHeightMultiplier(defaults.lineHeightMultiplier)
                .setHorizontalMarginDp(defaults.horizontalMarginDp)
                .setParagraphSpacingDp(defaults.paragraphSpacingDp)
                .setTextAlignment(defaults.textAlignment)
                .setWarmthFilter(defaults.warmthFilter)
                .setSmartMarginCrop(defaults.smartMarginCrop)
                .build()
        }
    }

    private fun ReaderPreferencesProto.toDomain(): ReaderPreferences = ReaderPreferences(
        theme = when (theme) {
            ReaderThemeProto.READER_THEME_SEPIA -> ReaderTheme.SEPIA
            ReaderThemeProto.READER_THEME_DARK -> ReaderTheme.DARK
            ReaderThemeProto.READER_THEME_OLED_BLACK -> ReaderTheme.OLED_BLACK
            ReaderThemeProto.READER_THEME_LIGHT,
            ReaderThemeProto.READER_THEME_UNSPECIFIED,
            ReaderThemeProto.UNRECOGNIZED -> ReaderTheme.LIGHT
        },
        fontFamily = when (fontFamily) {
            ReaderFontFamilyProto.READER_FONT_SANS_SERIF -> ReaderFontFamily.SANS_SERIF
            ReaderFontFamilyProto.READER_FONT_MONOSPACE -> ReaderFontFamily.MONOSPACE
            ReaderFontFamilyProto.READER_FONT_OPEN_DYSLEXIC -> ReaderFontFamily.OPEN_DYSLEXIC
            ReaderFontFamilyProto.READER_FONT_SERIF,
            ReaderFontFamilyProto.READER_FONT_UNSPECIFIED,
            ReaderFontFamilyProto.UNRECOGNIZED -> ReaderFontFamily.SERIF
        },
        fontSizeSp = if (fontSizeSp > 0f) fontSizeSp.coerceIn(14f, 32f) else 18f,
        lineHeightMultiplier = if (lineHeightMultiplier > 0f) lineHeightMultiplier.coerceIn(1.2f, 2.2f) else 1.55f,
        horizontalMarginDp = if (horizontalMarginDp > 0) horizontalMarginDp.coerceIn(8, 32) else 20,
        paragraphSpacingDp = if (paragraphSpacingDp > 0) paragraphSpacingDp.coerceIn(8, 32) else 14,
        textAlignment = when (textAlignment) {
            TextAlignmentProto.TEXT_ALIGNMENT_JUSTIFY -> ReaderTextAlignment.JUSTIFY
            TextAlignmentProto.TEXT_ALIGNMENT_LEFT,
            TextAlignmentProto.TEXT_ALIGNMENT_UNSPECIFIED,
            TextAlignmentProto.UNRECOGNIZED -> ReaderTextAlignment.LEFT
        },
        warmthFilter = warmthFilter.coerceIn(0f, MAX_WARMTH_FILTER),
        scrollMode = when (scrollMode) {
            ScrollModeProto.SCROLL_MODE_PAGED_HORIZONTAL -> ScrollMode.PAGED_HORIZONTAL
            ScrollModeProto.SCROLL_MODE_CONTINUOUS_VERTICAL,
            ScrollModeProto.SCROLL_MODE_UNSPECIFIED,
            ScrollModeProto.UNRECOGNIZED -> ScrollMode.CONTINUOUS_VERTICAL
        },
        libraryLayoutMode = when (libraryLayoutMode) {
            LibraryLayoutModeProto.LIBRARY_LAYOUT_LIST -> LibraryLayoutMode.LIST
            LibraryLayoutModeProto.LIBRARY_LAYOUT_GRID,
            LibraryLayoutModeProto.LIBRARY_LAYOUT_UNSPECIFIED,
            LibraryLayoutModeProto.UNRECOGNIZED -> LibraryLayoutMode.GRID
        },
        librarySortOrder = when (librarySortOrder) {
            LibrarySortOrderProto.LIBRARY_SORT_TITLE -> LibrarySortOrder.TITLE
            LibrarySortOrderProto.LIBRARY_SORT_AUTHOR -> LibrarySortOrder.AUTHOR
            LibrarySortOrderProto.LIBRARY_SORT_PROGRESS -> LibrarySortOrder.PROGRESS
            LibrarySortOrderProto.LIBRARY_SORT_RECENTLY_ADDED -> LibrarySortOrder.RECENTLY_ADDED
            LibrarySortOrderProto.LIBRARY_SORT_LAST_OPENED,
            LibrarySortOrderProto.LIBRARY_SORT_UNSPECIFIED,
            LibrarySortOrderProto.UNRECOGNIZED -> LibrarySortOrder.LAST_OPENED
        },
        keepScreenOn = keepScreenOn,
        smartMarginCrop = smartMarginCrop,
        volumeKeyNavigation = volumeKeyNavigation,
        autoScrollSpeedDpPerSec = if (autoScrollSpeedDpPerSec > 0f) {
            autoScrollSpeedDpPerSec.coerceIn(MIN_AUTO_SCROLL_DP_PER_SEC, MAX_AUTO_SCROLL_DP_PER_SEC)
        } else {
            40f
        }
    )

    private fun LibraryLayoutMode.toProto(): LibraryLayoutModeProto = when (this) {
        LibraryLayoutMode.GRID -> LibraryLayoutModeProto.LIBRARY_LAYOUT_GRID
        LibraryLayoutMode.LIST -> LibraryLayoutModeProto.LIBRARY_LAYOUT_LIST
    }

    private fun LibrarySortOrder.toProto(): LibrarySortOrderProto = when (this) {
        LibrarySortOrder.LAST_OPENED -> LibrarySortOrderProto.LIBRARY_SORT_LAST_OPENED
        LibrarySortOrder.TITLE -> LibrarySortOrderProto.LIBRARY_SORT_TITLE
        LibrarySortOrder.AUTHOR -> LibrarySortOrderProto.LIBRARY_SORT_AUTHOR
        LibrarySortOrder.PROGRESS -> LibrarySortOrderProto.LIBRARY_SORT_PROGRESS
        LibrarySortOrder.RECENTLY_ADDED -> LibrarySortOrderProto.LIBRARY_SORT_RECENTLY_ADDED
    }

    private fun ReaderTheme.toProto(): ReaderThemeProto = when (this) {
        ReaderTheme.LIGHT -> ReaderThemeProto.READER_THEME_LIGHT
        ReaderTheme.SEPIA -> ReaderThemeProto.READER_THEME_SEPIA
        ReaderTheme.DARK -> ReaderThemeProto.READER_THEME_DARK
        ReaderTheme.OLED_BLACK -> ReaderThemeProto.READER_THEME_OLED_BLACK
    }

    private fun ScrollMode.toProto(): ScrollModeProto = when (this) {
        ScrollMode.CONTINUOUS_VERTICAL -> ScrollModeProto.SCROLL_MODE_CONTINUOUS_VERTICAL
        ScrollMode.PAGED_HORIZONTAL -> ScrollModeProto.SCROLL_MODE_PAGED_HORIZONTAL
    }

    private fun ReaderFontFamily.toProto(): ReaderFontFamilyProto = when (this) {
        ReaderFontFamily.SERIF -> ReaderFontFamilyProto.READER_FONT_SERIF
        ReaderFontFamily.SANS_SERIF -> ReaderFontFamilyProto.READER_FONT_SANS_SERIF
        ReaderFontFamily.MONOSPACE -> ReaderFontFamilyProto.READER_FONT_MONOSPACE
        ReaderFontFamily.OPEN_DYSLEXIC -> ReaderFontFamilyProto.READER_FONT_OPEN_DYSLEXIC
    }

    private fun ReaderTextAlignment.toProto(): TextAlignmentProto = when (this) {
        ReaderTextAlignment.LEFT -> TextAlignmentProto.TEXT_ALIGNMENT_LEFT
        ReaderTextAlignment.JUSTIFY -> TextAlignmentProto.TEXT_ALIGNMENT_JUSTIFY
    }

    companion object {
        const val MAX_WARMTH_FILTER = 0.60f
        const val MIN_AUTO_SCROLL_DP_PER_SEC = 10f
        const val MAX_AUTO_SCROLL_DP_PER_SEC = 150f
    }
}
