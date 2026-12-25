package com.linleon.reader.feature.reader.lookup.custom

import android.content.Context
import com.linleon.reader.model.CustomDictionaryRegistry
import com.linleon.reader.model.DictionaryEntry
import com.linleon.reader.model.DictionaryMatch
import com.linleon.reader.model.DictionaryPack
import com.linleon.reader.model.DictionaryRegistryState
import com.linleon.reader.model.DictionaryVisual
import com.linleon.reader.model.GoBoardSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.InputStream

/**
 * Shared runtime store managing background loading and caching of bundled and imported
 * custom dictionary packs stored under `assets/dictionaries/` (`.json` or `.json.gz`).
 */
object CustomDictionaryStore {
    private const val ASSETS_DIR = "dictionaries"
    private val SUPPORTED_EXTENSIONS = listOf(".json.gz", ".json")

    private val registry = CustomDictionaryRegistry()

    val state: StateFlow<DictionaryRegistryState> = registry.state

    /**
     * Discovers, decompresses, validates, and indexes every bundled dictionary pack in
     * `assets/dictionaries/` on [Dispatchers.IO]. Safe to call repeatedly; loads only once.
     */
    suspend fun preload(context: Context) {
        val appContext = context.applicationContext
        registry.ensureLoaded {
            withContext(Dispatchers.IO) {
                loadBundledPacks(appContext)
            }
        }
    }

    /** Imports a user-supplied `.json` or `.json.gz` pack off the main thread and indexes it. */
    suspend fun importPack(input: InputStream): DictionaryPack {
        val pack =
            withContext(Dispatchers.IO) {
                DictionaryPackParser.parseStream(input)
            }
        registry.registerPack(pack)
        return pack
    }

    /** Removes a previously imported or bundled pack from the in-memory index and cache. */
    suspend fun removePack(packId: String) {
        registry.unregisterPack(packId)
    }

    /** Performs an O(1) exact alias lookup with short-passage substring fallback. */
    fun lookup(query: String): DictionaryMatch? = registry.lookup(query)

    /** Returns non-overlapping longest-first dictionary matches inside a phrase or sentence. */
    fun findAllMatches(
        query: String,
        maxMatches: Int = 8,
        allowAlias: (String) -> Boolean = { true },
    ): List<DictionaryMatch> = registry.findAllMatches(query, maxMatches, allowAlias)

    /** Returns cached Go board snapshots for [entry], simulating once on first access. */
    fun getGoSnapshots(
        entry: DictionaryEntry,
        visual: DictionaryVisual.GoBoard,
    ): List<GoBoardSnapshot> = registry.getOrSimulateGoBoard(entry, visual)

    private fun loadBundledPacks(context: Context): List<DictionaryPack> {
        val names =
            runCatching {
                context.assets
                    .list(ASSETS_DIR)
                    ?.toList()
                    .orEmpty()
            }.getOrDefault(emptyList())
        return names
            .filter { name -> SUPPORTED_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) } }
            .sorted()
            .mapNotNull { fileName ->
                runCatching {
                    context.assets.open("$ASSETS_DIR/$fileName").use(DictionaryPackParser::parseStream)
                }.getOrNull()
            }
    }
}
