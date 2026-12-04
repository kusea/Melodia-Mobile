# Preserve Crashlytics stack trace line numbers and source file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin Serialization (@Serializable)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.melodia.app.**$$serializer { *; }
-keepclassmembers class com.melodia.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.melodia.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Domain models & local JSON stores
-keep class com.melodia.app.domain.model.** { *; }
-keep class com.melodia.app.data.local.downloads.DownloadedSongRecord { *; }
-keep class com.melodia.app.data.local.downloads.PausedDownloadRecord { *; }
-keep class com.melodia.app.data.local.preferences.PersistedPlaybackQueue { *; }
-keep class com.melodia.app.data.local.preferences.PersistedSong { *; }

# Firebase & Play Integrity / App Check
-keep class com.google.firebase.** { *; }
-keep class com.google.android.play.core.integrity.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# EncryptedSharedPreferences / Tink
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { *; }

# ML Kit On-Device Translation & Language ID
-dontwarn com.google.mlkit.**
-keep class com.google.mlkit.** { *; }
