package com.andyread.domain.repository

import com.andyread.domain.model.LibraryLayoutMode
import com.andyread.domain.model.LibrarySortOrder
import com.andyread.domain.model.ReaderFontFamily
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.model.ReaderTextAlignment
import com.andyread.domain.model.ReaderTheme
import com.andyread.domain.model.ScrollMode
import kotlinx.coroutines.flow.Flow

interface ReaderPreferencesRepository {
    val preferences: Flow<ReaderPreferences>

    suspend fun setLibraryLayoutMode(mode: LibraryLayoutMode)
    suspend fun setLibrarySortOrder(order: LibrarySortOrder)
    suspend fun setReaderTheme(theme: ReaderTheme)
    suspend fun setScrollMode(mode: ScrollMode)
    suspend fun setSmartMarginCrop(enabled: Boolean)
    suspend fun setWarmthFilter(intensity: Float)
    suspend fun setVolumeKeyNavigation(enabled: Boolean)
    suspend fun setAutoScrollSpeed(dpPerSec: Float)
    suspend fun updateTypography(
        fontFamily: ReaderFontFamily? = null,
        fontSizeSp: Float? = null,
        lineHeightMultiplier: Float? = null,
        horizontalMarginDp: Int? = null,
        paragraphSpacingDp: Int? = null,
        textAlignment: ReaderTextAlignment? = null
    )
    suspend fun resetReaderAppearance()
}
