# ProGuard / R8 rules for Stood Keyboard (Release 1.0.0)

# Keep source file and line numbers for readable crash diagnostics without hurting optimization
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# ------------------------------------------------------------------------------
# Native JNI bridge (libneutts.so & libs/neutts.aar)
# ------------------------------------------------------------------------------
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-keep class com.quantizity.stoodKeyboard.data.tts.NeuTtsNativeBridge {
    *;
}

# Keep NeuTTS AAR classes/enums/models that may be referenced from native code or reflection
-keep class com.neuphonic.** { *; }
-keep class ai.neuphonic.** { *; }

# ------------------------------------------------------------------------------
# Google ML Kit (On-Device Translation & Language Identification)
# ------------------------------------------------------------------------------
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.firebase.**
-dontwarn javax.annotation.**

# ------------------------------------------------------------------------------
# Jetpack DataStore & Kotlin Coroutines
# ------------------------------------------------------------------------------
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}
-keepclassmembers class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keepclassmembers class kotlinx.coroutines.CoroutineExceptionHandler { *; }

# ------------------------------------------------------------------------------
# Android components referenced by manifest / system framework
# ------------------------------------------------------------------------------
-keep public class com.quantizity.stoodKeyboard.StoodApplication { *; }
-keep public class com.quantizity.stoodKeyboard.MainActivity { *; }
-keep public class com.quantizity.stoodKeyboard.ime.StoodInputMethodService { *; }
-keep public class androidx.core.content.FileProvider { *; }
