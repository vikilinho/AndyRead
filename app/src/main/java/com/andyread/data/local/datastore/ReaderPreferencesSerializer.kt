package com.andyread.data.local.datastore

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.andyread.data.local.datastore.proto.LibraryLayoutModeProto
import com.andyread.data.local.datastore.proto.LibrarySortOrderProto
import com.andyread.data.local.datastore.proto.ReaderFontFamilyProto
import com.andyread.data.local.datastore.proto.ReaderPreferencesProto
import com.andyread.data.local.datastore.proto.ReaderThemeProto
import com.andyread.data.local.datastore.proto.ScrollModeProto
import com.andyread.data.local.datastore.proto.TextAlignmentProto
import com.google.protobuf.InvalidProtocolBufferException
import java.io.InputStream
import java.io.OutputStream

object ReaderPreferencesSerializer : Serializer<ReaderPreferencesProto> {

    override val defaultValue: ReaderPreferencesProto =
        ReaderPreferencesProto.newBuilder()
            .setTheme(ReaderThemeProto.READER_THEME_LIGHT)
            .setFontFamily(ReaderFontFamilyProto.READER_FONT_SERIF)
            .setFontSizeSp(18f)
            .setLineHeightMultiplier(1.55f)
            .setHorizontalMarginDp(20)
            .setParagraphSpacingDp(14)
            .setWarmthFilter(0f)
            .setScrollMode(ScrollModeProto.SCROLL_MODE_CONTINUOUS_VERTICAL)
            .setLibraryLayoutMode(LibraryLayoutModeProto.LIBRARY_LAYOUT_GRID)
            .setLibrarySortOrder(LibrarySortOrderProto.LIBRARY_SORT_LAST_OPENED)
            .setKeepScreenOn(true)
            .setSmartMarginCrop(false)
            .setTextAlignment(TextAlignmentProto.TEXT_ALIGNMENT_LEFT)
            .setVolumeKeyNavigation(false)
            .setAutoScrollSpeedDpPerSec(40f)
            .build()

    override suspend fun readFrom(input: InputStream): ReaderPreferencesProto {
        try {
            return ReaderPreferencesProto.parseFrom(input)
        } catch (exception: InvalidProtocolBufferException) {
            throw CorruptionException("Cannot read ReaderPreferences proto.", exception)
        }
    }

    override suspend fun writeTo(t: ReaderPreferencesProto, output: OutputStream) {
        t.writeTo(output)
    }
}
