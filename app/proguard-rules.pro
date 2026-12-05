# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# The JS bridge uses WebView message listeners (WebViewManager), not @JavascriptInterface methods, so no bridge
# classes need keeping; android.webkit is part of the platform, never shrunk.

# Media3, Firebase / Play services, Play Billing and OkHttp ship their own R8 rules; the app's own classes need none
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
# No kotlin.Metadata keep: nothing uses Kotlin reflection, and keeping it kept every class's metadata.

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
# Additional Warnings to Ignore
# ============================================================================
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn edu.umd.cs.findbugs.annotations.**

# Play in-app review (review-ktx) refers to a Play services annotation that isn't in the app; annotation only
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite
