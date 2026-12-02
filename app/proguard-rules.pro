# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# ============================================================================
# WebView JavaScript Interface - CRITICAL for app functionality
# ============================================================================
# Keep all JavaScript interface methods (exposed to WebView)
-keepclassmembers class com.murari.careerpolitics.util.AndroidWebViewBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep all classes with JavascriptInterface annotations
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep WebView related classes
-keep public class android.webkit.WebView
-keepclassmembers class android.webkit.WebView {
    <methods>;
}

# Media3, Firebase / Play services and OkHttp ship their own R8 rules; the app's own classes need none
# (no reflection), so nothing else is kept whole here.

# ============================================================================
# Logging - Completely strip debug logs in release builds
# ============================================================================
# This removes ALL debug/verbose/info logging code at compile time (zero overhead)
# Warning and error logs are preserved for crash reporting
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}

# Strip custom Logger debug/info/verbose logs (Logger is a Kotlin object: instance methods, not static)
-assumenosideeffects class com.murari.careerpolitics.util.Logger {
    public *** d(...);
    public *** v(...);
    public *** i(...);
}

# ============================================================================
# R8 Optimization Configuration
# ============================================================================
# Enable full mode for maximum optimization
# (R8 full mode is enabled by default in AGP 8.0+)
-allowaccessmodification
-repackageclasses ''

# ============================================================================
# Debugging - Keep line numbers and source file for crash reporting
# ============================================================================
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep generic signature information for reflection
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Remove unused code
-dontwarn android.support.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Parcelable classes
-keep class * implements android.os.Parcelable {
  public static final android.os.Parcelable$Creator *;
}

# Keep Serializable classes
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
# ============================================================================
# Kotlin Specific
# ============================================================================
# Keep Kotlin metadata for reflection
-keep class kotlin.Metadata { *; }

# Keep Kotlin coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# ============================================================================
# OkHttp
# ============================================================================
-dontwarn okhttp3.**
-dontwarn okio.**

# ============================================================================
# Configuration Object - Keep for BuildConfig access
# ============================================================================
-keep class com.murari.careerpolitics.BuildConfig { *; }
-keep class com.murari.careerpolitics.config.AppConfig { *; }

# ============================================================================
# Additional Warnings to Ignore
# ============================================================================
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn edu.umd.cs.findbugs.annotations.**
