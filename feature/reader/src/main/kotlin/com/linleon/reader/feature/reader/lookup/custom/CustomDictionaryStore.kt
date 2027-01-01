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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPOutputStream

/**
 * Shared runtime store managing background loading and caching of bundled (`assets/dictionaries/`)
 * and user-imported (`filesDir/dictionaries/`) custom dictionary packs (`.json` or `.json.gz`).
 */
object CustomDictionaryStore {
    private const val ASSETS_DIR = "dictionaries"
    private const val USER_DIR = "dictionaries"
    private const val GZIP_MAGIC_0 = 0x1F
    private const val GZIP_MAGIC_1 = 0x8B
    private val SUPPORTED_EXTENSIONS = listOf(".json.gz", ".json")
    private val SAFE_ID_REGEX = Regex("[^A-Za-z0-9._-]")

    private val registry = CustomDictionaryRegistry()

    @Volatile
    private var importedPackFiles: Map<String, String> = emptyMap()

    val state: StateFlow<DictionaryRegistryState> = registry.state

    /**
     * Discovers, decompresses, validates, and indexes every bundled and user-imported dictionary
     * pack on [Dispatchers.IO]. Safe to call repeatedly; loads only once.
     */
    suspend fun preload(context: Context) {
        val appContext = context.applicationContext
        val wasLoaded = registry.state.value.isLoaded
        if (wasLoaded) return
        var loadedUserPacks: List<Pair<String, DictionaryPack>> = emptyList()
        registry.ensureLoaded {
            withContext(Dispatchers.IO) {
                val bundled = loadBundledPacks(appContext)
                val bundledIds = bundled.mapTo(mutableSetOf()) { it.packId }
                loadedUserPacks =
                    loadUserPacks(appContext).filter { (_, pack) -> pack.packId !in bundledIds }
                bundled
            }
        }
        if (loadedUserPacks.isNotEmpty()) {
            val userFiles = mutableMapOf<String, String>()
            for ((fileName, pack) in loadedUserPacks) {
                userFiles[pack.packId] = fileName
                registry.registerPack(pack, isBundled = false)
            }
            importedPackFiles = userFiles
        }
    }

    /** Updates disabled pack IDs live so lookups immediately skip toggled-off dictionaries. */
    fun setDisabledPackIds(ids: Set<String>) {
        registry.setDisabledPackIds(ids)
    }

    /** Imports a user-supplied `.json` or `.json.gz` pack off the main thread and indexes it. */
    suspend fun importPack(input: InputStream): DictionaryPack {
        val pack =
            withContext(Dispatchers.IO) {
                DictionaryPackParser.parseStream(input)
            }
        registry.registerPack(pack, isBundled = false)
        return pack
    }

    /** Validates, persists into app-internal `filesDir/dictionaries/`, and registers a user dictionary pack. */
    suspend fun importPackFromStream(
        context: Context,
        input: InputStream,
    ): Result<DictionaryPack> =
        withContext(Dispatchers.IO) {
            runCatching {
                preload(context)
                val rawBytes = input.readBytes()
                require(rawBytes.isNotEmpty()) { "Selected dictionary file is empty" }
                val pack = DictionaryPackParser.parseStream(ByteArrayInputStream(rawBytes))
                val packs = registry.state.value.packs
                val isBundledConflict = packs.any { it.packId == pack.packId && it.isBundled }
                require(!isBundledConflict) {
                    "Pack ID '${pack.packId}' conflicts with a built-in dictionary"
                }
                val dir = File(context.applicationContext.filesDir, USER_DIR).apply { mkdirs() }
                val safeName = pack.packId.replace(SAFE_ID_REGEX, "_").ifBlank { "dict" }
                val targetFile = File(dir, "$safeName.json.gz")
                val isAlreadyGzip =
                    rawBytes.size >= 2 &&
                        (rawBytes[0].toInt() and 0xFF) == GZIP_MAGIC_0 &&
                        (rawBytes[1].toInt() and 0xFF) == GZIP_MAGIC_1
                if (isAlreadyGzip) {
                    targetFile.writeBytes(rawBytes)
                } else {
                    targetFile.outputStream().use { out ->
                        GZIPOutputStream(out).use { gzip -> gzip.write(rawBytes) }
                    }
                }
                importedPackFiles = importedPackFiles + (pack.packId to targetFile.name)
                registry.registerPack(pack, isBundled = false)
                pack
            }
        }

    /** Deletes a persisted user-imported pack file and removes it from the in-memory index. */
    suspend fun deleteImportedPack(
        context: Context,
        packId: String,
    ) {
        withContext(Dispatchers.IO) {
            val fileName = importedPackFiles[packId]
            if (fileName != null) {
                File(File(context.applicationContext.filesDir, USER_DIR), fileName).delete()
                importedPackFiles = importedPackFiles - packId
            }
            registry.unregisterPack(packId)
        }
    }

    /** Removes a previously imported or bundled pack from the in-memory index and cache. */
    suspend fun removePack(packId: String) {
        registry.unregisterPack(packId)
    }

    /** Performs an O(1) exact alias lookup with short-passage substring fallback. */
    fun lookup(query: String): DictionaryMatch? = registry.lookup(query)

    /** Returns all exact normalized matches across enabled packs in priority order. */
    fun lookupAllExact(query: String): List<DictionaryMatch> = registry.lookupAllExact(query)

    /** Returns the loaded [DictionaryPack] for [packId], whether enabled or disabled. */
    fun getPack(packId: String): DictionaryPack? = registry.getPack(packId)

    /** Lists or filters entries across active packs (or a single [packId] when specified). */
    fun browseEntries(
        packId: String? = null,
        query: String = "",
        languageTag: String = "en",
        limit: Int = CustomDictionaryRegistry.DEFAULT_BROWSE_LIMIT,
    ): List<DictionaryMatch> =
        registry.browseEntries(
            packId = packId,
            query = query,
            languageTag = languageTag,
            limit = limit,
        )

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

    private fun loadUserPacks(context: Context): List<Pair<String, DictionaryPack>> {
        val dir = File(context.filesDir, USER_DIR)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files =
            dir
                .listFiles()
                ?.filter { file ->
                    file.isFile && SUPPORTED_EXTENSIONS.any { file.name.endsWith(it, ignoreCase = true) }
                }?.sortedBy { it.name }
                .orEmpty()
        return files.mapNotNull { file ->
            runCatching {
                file.inputStream().use(DictionaryPackParser::parseStream)
            }.getOrNull()?.let { pack -> file.name to pack }
        }
    }
}
