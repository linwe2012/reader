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

# Sherpa-ONNX JNI (optional offline TTS native runtime)
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**

# WorkManager workers instantiated via reflection
-keep class com.linleon.reader.download.DownloadBookWorker { *; }

# Keep source file and line numbers for readable crash diagnostics
-keepattributes SourceFile,LineNumberTable
