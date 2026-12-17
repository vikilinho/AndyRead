# =========================================================================
# AndyRead Release ProGuard / R8 Rules
# =========================================================================

# Preserve Runtime Annotations required by WebView @JavascriptInterface, Room, and Protobuf
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# -------------------------------------------------------------------------
# WebView JavaScript Bridge (CRUCIAL: keep all @JavascriptInterface methods)
# -------------------------------------------------------------------------
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.andyread.engine.epub.AndyReadJsBridge {
    *;
}
-keepclassmembers class com.andyread.engine.epub.AndyReadJsBridge {
    public *;
}

# -------------------------------------------------------------------------
# Proto DataStore & Protobuf Lite
# -------------------------------------------------------------------------
-keep class com.andyread.data.local.datastore.proto.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class com.andyread.data.local.datastore.ReaderPreferencesSerializer { *; }

# -------------------------------------------------------------------------
# Room Database, Entities, DAOs, and Aggregate POJOs
# -------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class com.andyread.data.local.db.** { *; }
-keep @androidx.room.Dao interface com.andyread.data.local.db.** { *; }
-keep class com.andyread.data.local.db.BookWithProgress { *; }
-keep class com.andyread.data.local.db.DailyReadingAggregateRow { *; }
-dontwarn androidx.room.paging.**
