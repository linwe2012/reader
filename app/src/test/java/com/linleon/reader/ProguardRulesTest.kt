package com.linleon.reader

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProguardRulesTest {
    private fun loadProguardRules(): String {
        val candidates =
            listOf(
                File("proguard-rules.pro"),
                File("app/proguard-rules.pro"),
            )
        val file =
            candidates.firstOrNull(File::isFile)
                ?: error("Could not locate app/proguard-rules.pro from ${File(".").absolutePath}")
        return file.readText()
    }

    @Test
    fun keepsLiteRtLmJniClassesAndMethods() {
        val rules = loadProguardRules()
        assertTrue(
            "app/proguard-rules.pro must keep com.google.ai.edge.litertlm.** to prevent JNI mid==null crashes in R8 builds",
            rules.contains("-keep class com.google.ai.edge.litertlm.** { *; }"),
        )
    }

    @Test
    fun keepsSherpaOnnxAndDownloadWorker() {
        val rules = loadProguardRules()
        assertTrue(
            "app/proguard-rules.pro must keep com.k2fsa.sherpa.onnx.** for offline TTS JNI",
            rules.contains("-keep class com.k2fsa.sherpa.onnx.** { *; }"),
        )
        assertTrue(
            "app/proguard-rules.pro must keep DownloadBookWorker for WorkManager reflection",
            rules.contains("-keep class com.linleon.reader.download.DownloadBookWorker { *; }"),
        )
    }
}
