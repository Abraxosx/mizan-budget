# SQLCipher calls back into these classes from native code.
-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

# MediaPipe LLM Inference uses JNI and protobuf reflection.
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.protobuf.**
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**
-dontwarn autovalue.shaded.**

# Tesseract calls back into these classes from native code.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# Tink refers to optional annotation and HTTP libraries that Android does not need.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.api.client.http.**
-dontwarn javax.annotation.**
-dontwarn org.joda.time.**

# WorkManager creates workers by class name.
-keep class * extends androidx.work.ListenableWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }

# No log output in release builds, so financial data can never reach Logcat.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
