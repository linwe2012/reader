package com.linleon.reader.feature.reader.text

import android.content.Context
import com.generalk1ng.sokkuri.Sokkuri
import com.generalk1ng.sokkuri.SokkuriConfig
import com.generalk1ng.sokkuri.init
import com.linleon.reader.model.ChineseScriptMode
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe, non-destructive Chinese script converter backed by Sokkuri (pure-Kotlin OpenCC).
 * Initializes asset dictionaries once per process and caches immutable converter instances.
 */
object ChineseScriptConverter {
    @Volatile
    private var initialized = false

    private val converterCache = ConcurrentHashMap<ChineseScriptMode, Sokkuri>()

    /** Initializes Sokkuri asset loading on Android. Safe to call repeatedly. */
    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            runCatching { Sokkuri.init(context.applicationContext) }
            initialized = true
        }
    }

    /**
     * Converts [text] for display according to [mode] without mutating the source book.
     * Returns [text] unchanged for [ChineseScriptMode.ORIGINAL] or if conversion fails.
     */
    fun convert(
        text: String,
        mode: ChineseScriptMode,
    ): String {
        if (mode == ChineseScriptMode.ORIGINAL || text.isEmpty()) return text
        val converter =
            converterCache.getOrPut(mode) {
                val config =
                    when (mode) {
                        ChineseScriptMode.ORIGINAL -> return text
                        ChineseScriptMode.SIMPLIFIED -> SokkuriConfig.T2S
                        ChineseScriptMode.TRADITIONAL -> SokkuriConfig.S2T
                        ChineseScriptMode.TRADITIONAL_TW -> SokkuriConfig.S2TWP
                        ChineseScriptMode.TRADITIONAL_HK -> SokkuriConfig.S2HKP
                    }
                runCatching { Sokkuri.create(config) }.getOrNull() ?: return text
            }
        return runCatching { converter.convert(text) }.getOrDefault(text)
    }
}
