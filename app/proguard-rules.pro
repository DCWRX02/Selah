# ==============================================================================
# Rheme ProGuard / R8 Rules
# Enables code shrinking, resource shrinking, and DEX obfuscation for release
# builds while protecting runtime-reflected components, serialized data models,
# Firestore POJOs, and asset/persistence classes.
# ==============================================================================

# Preserve stack trace diagnostics and generic/annotation metadata needed at runtime
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations
-keepattributes *Annotation*

# ------------------------------------------------------------------------------
# 1. AndroidManifest Components & Entry Points
# ------------------------------------------------------------------------------
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.service.wallpaper.WallpaperService
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.appwidget.AppWidgetProvider

# Explicitly protect Rheme's manifest components, wallpaper engine, receivers, and subclasses
-keep class com.example.MainActivity { *; }
-keep class com.example.wallpaper.SelahWallpaperService { *; }
-keep class com.example.wallpaper.SelahWallpaperService$* { *; }
-keep class * extends com.example.wallpaper.SelahWallpaperService { *; }
-keep class com.example.scheduler.DailyRotationReceiver { *; }
-keep class * extends com.example.scheduler.DailyRotationReceiver { *; }
-keep class com.example.widget.SelahWidgetProvider { *; }
-keep class * extends com.example.widget.SelahWidgetProvider { *; }

# ------------------------------------------------------------------------------
# 2. Kotlin Metadata, Enums & @Keep Annotations
# ------------------------------------------------------------------------------
-keep class kotlin.Metadata { *; }

-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# ------------------------------------------------------------------------------
# 3. Serialized Data Models, Firestore POJOs, Verse Decks, Archive & Settings
# ------------------------------------------------------------------------------
# Protect all Rheme domain & Firestore models (UserSettings, VerseEntry,
# ActivePairing, Quiet Hours fields, bookmarks/archive, UI customization enums)
-keep class com.example.data.model.** { *; }

# Firestore annotation-driven serialization/deserialization
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName *;
    @com.google.firebase.firestore.DocumentId *;
    @com.google.firebase.firestore.ServerTimestamp *;
    @com.google.firebase.firestore.Exclude *;
}

# Kotlinx Serialization (@Serializable models & generated serializers, including Firebase AI)
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class **
-keepclasseswithmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# Gson & Moshi reflective model protection (for any current/transitive serialization)
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class * extends com.google.gson.TypeAdapter
-keep class * extends com.google.gson.TypeAdapterFactory
-keep class * extends com.google.gson.JsonSerializer
-keep class * extends com.google.gson.JsonDeserializer
-keep class * extends com.google.gson.reflect.TypeToken
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}

# Room entities, DAOs, and database classes (if enabled)
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# ------------------------------------------------------------------------------
# 4. Asset Loaders, File Persistence, Quiet Hours & Calendar Sync
# ------------------------------------------------------------------------------
# Protect classes reading assets/bible_kjv.tsv, wallpaper media, SharedPreferences,
# calendar queries, and background scheduling/archiving
-keep class com.example.data.local.FullBibleCatalog { *; }
-keep class com.example.data.local.FullBibleCatalog$* { *; }
-keep class com.example.data.local.VerseDeckStore { *; }
-keep class com.example.data.local.VerseDeckStore$* { *; }
-keep class com.example.data.local.ActiveWallpaperStore { *; }
-keep class com.example.data.local.ActiveWallpaperStore$* { *; }
-keep class com.example.data.local.QuietHoursPolicy { *; }
-keep class com.example.data.local.QuietHoursPolicy$* { *; }
-keep class com.example.data.local.ManualAiQuotaPolicy { *; }
-keep class com.example.data.local.ManualAiQuotaPolicy$* { *; }
-keep class com.example.data.local.CalendarContextReader { *; }
-keep class com.example.data.local.CalendarContextReader$* { *; }
-keep class com.example.data.local.TailorContextMatcher { *; }
-keep class com.example.data.local.TailorContextMatcher$* { *; }
-keep class com.example.scheduler.DailyRotationScheduler { *; }
-keep class com.example.scheduler.DailyRotationScheduler$* { *; }
-keep class com.example.scheduler.BackgroundCycleArchiver { *; }
-keep class com.example.scheduler.OfflineRotationVault { *; }
-keep class com.example.data.firebase.AppCheckConfigKt { *; }
-keep class com.example.wallpaper.MovingWallpaperCanvasKt { *; }
-keep class com.example.share.** { *; }
