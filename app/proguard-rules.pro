# Narrow R8 / ProGuard rules for Reader release builds (Phase 6)

# Room database & generated implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Readium Kotlin Toolkit (EPUB, PDF, Media TTS)
-keep class org.readium.** { *; }
-keep class com.shockwave.pdfium.** { *; }
-keep class com.github.barteksc.pdfviewer.** { *; }
-dontwarn org.readium.**

# SMBJ (SMB2/3 client) & BouncyCastle/ASN.1 providers
-keep class com.hierynomus.smbj.** { *; }
-keep class com.hierynomus.mssmb2.** { *; }
-keep class com.hierynomus.msdtyp.** { *; }
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
-dontwarn javax.el.**
-dontwarn net.engio.mbassy.dispatch.el.**

# WorkManager workers instantiated via reflection
-keep class com.linleon.reader.download.DownloadBookWorker { *; }

# Sherpa-ONNX JNI bindings for offline neural TTS
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**

# Google AI Edge LiteRT-LM JNI bindings for local on-device AI translation
# (litertlm-android ships no consumer proguard rules; R8 strips methods resolved via JNI GetMethodID)
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# Google MediaPipe Tasks Vision (FaceLandmarker JNI & Protobuf reflection)
# (Without these rules R8 renames protobuf fields like platform_, causing FaceLandmarker.createFromOptions to fail)
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**

# Google Flogger (used by MediaPipe Graph.<clinit> via StackBasedCallerFinder;
# R8 obfuscation/inlining breaks FluentLogger.forEnclosingClass() stack inspection)
-keep class com.google.common.flogger.** { *; }
-keepattributes EnclosingMethod,InnerClasses,Signature
-dontwarn com.google.common.flogger.**

# Keep source file and line numbers for readable crash diagnostics
-keepattributes SourceFile,LineNumberTable

# Prevent R8 class-inlining / parameter-unboxing from exploding large Compose screens
# into 100+ parameter methods, which triggers an R8 register-allocation VerifyError on ART
# ("register v3 has type Long (High Half) but expected Integer").
-keep class com.linleon.reader.feature.reader.ReaderScreenCallbacks { *; }
-keep class com.linleon.reader.feature.reader.ReaderUiState { *; }
-keep class com.linleon.reader.feature.library.LibraryScreenCallbacks { *; }
-keep class com.linleon.reader.feature.reader.ReaderScreenKt {
    public static final void ReaderScreen(...);
}
-keep class com.linleon.reader.feature.reader.text.TextBookReaderViewKt {
    public static final void TextBookReaderView(...);
}
