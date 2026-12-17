package com.andyread.data.repository

import com.andyread.data.local.datastore.ReaderPreferencesDataSource
import com.andyread.domain.model.LibraryLayoutMode
import com.andyread.domain.model.LibrarySortOrder
import com.andyread.domain.model.ReaderFontFamily
import com.andyread.domain.model.ReaderPreferences
import com.andyread.domain.model.ReaderTextAlignment
import com.andyread.domain.model.ReaderTheme
import com.andyread.domain.model.ScrollMode
import com.andyread.domain.repository.ReaderPreferencesRepository
import kotlinx.coroutines.flow.Flow

class ReaderPreferencesRepositoryImpl(
    private val dataSource: ReaderPreferencesDataSource
) : ReaderPreferencesRepository {

    override val preferences: Flow<ReaderPreferences> = dataSource.preferencesFlow

    override suspend fun setLibraryLayoutMode(mode: LibraryLayoutMode) {
        dataSource.setLibraryLayoutMode(mode)
    }

    override suspend fun setLibrarySortOrder(order: LibrarySortOrder) {
        dataSource.setLibrarySortOrder(order)
    }

    override suspend fun setReaderTheme(theme: ReaderTheme) {
        dataSource.setReaderTheme(theme)
    }

    override suspend fun setScrollMode(mode: ScrollMode) {
        dataSource.setScrollMode(mode)
    }

    override suspend fun setSmartMarginCrop(enabled: Boolean) {
        dataSource.setSmartMarginCrop(enabled)
    }

    override suspend fun setWarmthFilter(intensity: Float) {
        dataSource.setWarmthFilter(intensity)
    }

    override suspend fun setVolumeKeyNavigation(enabled: Boolean) {
        dataSource.setVolumeKeyNavigation(enabled)
    }

    override suspend fun setAutoScrollSpeed(dpPerSec: Float) {
        dataSource.setAutoScrollSpeed(dpPerSec)
    }

    override suspend fun updateTypography(
        fontFamily: ReaderFontFamily?,
        fontSizeSp: Float?,
        lineHeightMultiplier: Float?,
        horizontalMarginDp: Int?,
        paragraphSpacingDp: Int?,
        textAlignment: ReaderTextAlignment?
    ) {
        dataSource.updateTypography(
            fontFamily = fontFamily,
            fontSizeSp = fontSizeSp,
            lineHeightMultiplier = lineHeightMultiplier,
            horizontalMarginDp = horizontalMarginDp,
            paragraphSpacingDp = paragraphSpacingDp,
            textAlignment = textAlignment
        )
    }

    override suspend fun resetReaderAppearance() {
        dataSource.resetReaderAppearance()
    }
}
