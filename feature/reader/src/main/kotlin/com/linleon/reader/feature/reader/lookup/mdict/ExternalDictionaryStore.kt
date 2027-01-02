package com.linleon.reader.feature.reader.lookup.mdict

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** Snapshot of installed external (MDict + Free Catalog) dictionaries and active downloads. */
data class ExternalDictionaryStoreState(
    val isLoaded: Boolean = false,
    val installed: List<InstalledExternalDictionary> = emptyList(),
    val activeDownloads: Map<String, CatalogDownloadProgress> = emptyMap(),
    val disabledIds: Set<String> = emptySet(),
)

/**
 * Runtime store managing on-disk MDict (`.mdx` / `.mdd`) and Free Catalog SQLite dictionaries.
 *
 * Keeps file handles pooled and closed cleanly on delete, never loads full dictionaries into RAM,
 * and supports cancellable background downloads with live progress updates.
 */
object ExternalDictionaryStore {
    private const val ROOT_SUBDIR = "dictionaries/installed"
    private const val TMP_SUBDIR = "dictionaries/tmp"
    private val SAFE_ID_REGEX = Regex("[^A-Za-z0-9._-]")

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()
    private val handleLock = Any()

    private val openDbs = HashMap<String, SQLiteDatabase>()
    private val openMdx = HashMap<String, MdictReader>()
    private val openMdd = HashMap<String, MdictReader>()
    private val downloadJobs = ConcurrentHashMap<String, Job>()

    private val stateFlow = MutableStateFlow(ExternalDictionaryStoreState())
    val state: StateFlow<ExternalDictionaryStoreState> = stateFlow.asStateFlow()

    /** Scans `filesDir/dictionaries/installed/` once on [Dispatchers.IO]. */
    suspend fun preload(context: Context) {
        if (stateFlow.value.isLoaded) return
        val appContext = context.applicationContext
        loadMutex.withLock {
            if (stateFlow.value.isLoaded) return
            val list =
                withContext(Dispatchers.IO) {
                    scanInstalled(appContext)
                }
            stateFlow.update { it.copy(isLoaded = true, installed = list) }
        }
    }

    /** Updates disabled dictionary IDs live (shared with `ReaderSettings.disabledDictionaryPackIds`). */
    fun setDisabledIds(ids: Set<String>) {
        if (stateFlow.value.disabledIds == ids) return
        stateFlow.update { it.copy(disabledIds = ids) }
    }

    /**
     * Imports a user-selected `.mdx` file (copies to private storage, validates v2.0 header, and builds
     * a compact SQLite headword offset index) or attaches a companion `.mdd` file to a matching `.mdx`.
     */
    suspend fun importMdictFromStream(
        context: Context,
        displayName: String,
        input: InputStream,
    ): Result<InstalledExternalDictionary> =
        withContext(Dispatchers.IO) {
            runCatching {
                preload(context)
                val appContext = context.applicationContext
                val lowerName = displayName.lowercase()
                val stem = displayName.substringBeforeLast('.').trim().ifBlank { "mdict" }

                if (lowerName.endsWith(".mdd")) {
                    return@runCatching attachCompanionMdd(appContext, stem, input)
                }
                require(lowerName.endsWith(".mdx")) {
                    "Unsupported file '$displayName' (expected .mdx or .mdd)"
                }

                val dictId = "mdict_${stem.lowercase().replace(SAFE_ID_REGEX, "_")}"
                val tmpDir =
                    File(appContext.filesDir, "$TMP_SUBDIR/$dictId").apply {
                        deleteRecursively()
                        mkdirs()
                    }
                try {
                    val tmpMdx = File(tmpDir, DictionaryIndexDb.MDX_FILE)
                    tmpMdx.outputStream().use { out -> input.copyTo(out) }

                    val reader = MdictReader.open(tmpMdx)
                    val title = reader.header.title.ifBlank { stem }
                    val subtitle =
                        reader.header.description
                            .replace(Regex("<[^>]+>"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                            .take(120)
                    val tmpDb = File(tmpDir, DictionaryIndexDb.DB_FILE)
                    val indexedCount =
                        try {
                            DictionaryIndexDb.buildMdictIndex(reader, tmpDb)
                        } finally {
                            reader.close()
                        }

                    val targetDir = File(appContext.filesDir, "$ROOT_SUBDIR/$dictId")
                    val existingMdd = File(targetDir, DictionaryIndexDb.MDD_FILE).takeIf { it.exists() }
                    closeHandles(dictId)

                    // Preserve any previously attached companion .mdd if updating an existing .mdx
                    val preservedMdd =
                        if (existingMdd != null) {
                            val backup = File(tmpDir, DictionaryIndexDb.MDD_FILE)
                            existingMdd.copyTo(backup, overwrite = true)
                            backup
                        } else {
                            null
                        }

                    targetDir.deleteRecursively()
                    targetDir.mkdirs()
                    tmpMdx.renameTo(File(targetDir, DictionaryIndexDb.MDX_FILE))
                    tmpDb.renameTo(File(targetDir, DictionaryIndexDb.DB_FILE))
                    preservedMdd?.renameTo(File(targetDir, DictionaryIndexDb.MDD_FILE))

                    val totalSize =
                        File(targetDir, DictionaryIndexDb.MDX_FILE).length() +
                            File(targetDir, DictionaryIndexDb.DB_FILE).length() +
                            (File(targetDir, DictionaryIndexDb.MDD_FILE).takeIf { it.exists() }?.length() ?: 0L)

                    val meta =
                        InstalledExternalDictionary(
                            id = dictId,
                            title = title,
                            subtitle = subtitle,
                            languagePair = "MDict",
                            license = "User-imported .mdx",
                            format = ExternalDictionaryFormat.MDICT,
                            entryCount = indexedCount,
                            fileSizeBytes = totalSize,
                            hasMdd = File(targetDir, DictionaryIndexDb.MDD_FILE).exists(),
                            sourceStem = stem.lowercase(),
                        )
                    File(targetDir, DictionaryIndexDb.META_FILE).writeText(meta.toJson().toString(2))
                    refreshInstalled(appContext)
                    meta
                } finally {
                    tmpDir.deleteRecursively()
                }
            }
        }

    private fun attachCompanionMdd(
        appContext: Context,
        stem: String,
        input: InputStream,
    ): InstalledExternalDictionary {
        val mdictPacks = stateFlow.value.installed.filter { it.format == ExternalDictionaryFormat.MDICT }
        val normalizedStem = stem.lowercase().replace(Regex("\\.\\d+$"), "")
        val match =
            mdictPacks.firstOrNull { it.sourceStem.equals(normalizedStem, ignoreCase = true) }
                ?: mdictPacks.singleOrNull()
                ?: throw MdictFormatException(
                    "Import the matching .mdx dictionary first before attaching $stem.mdd",
                )

        val targetDir = File(appContext.filesDir, "$ROOT_SUBDIR/${match.id}")
        val tmpMdd =
            File(appContext.filesDir, "$TMP_SUBDIR/${match.id}.mdd").apply {
                parentFile?.mkdirs()
                delete()
            }
        try {
            tmpMdd.outputStream().use { out -> input.copyTo(out) }
            // Validate .mdd archive before installing
            MdictReader.open(tmpMdd).use { /* validated */ }

            closeHandles(match.id)
            val destMdd = File(targetDir, DictionaryIndexDb.MDD_FILE)
            destMdd.delete()
            tmpMdd.renameTo(destMdd)

            val totalSize =
                File(targetDir, DictionaryIndexDb.MDX_FILE).length() +
                    File(targetDir, DictionaryIndexDb.DB_FILE).length() +
                    destMdd.length()
            val updated = match.copy(hasMdd = true, fileSizeBytes = totalSize)
            File(targetDir, DictionaryIndexDb.META_FILE).writeText(updated.toJson().toString(2))
            refreshInstalled(appContext)
            return updated
        } finally {
            tmpMdd.delete()
        }
    }

    /** Starts a cancellable background download + streaming SQLite import for a catalog item. */
    fun downloadCatalogDictionary(
        context: Context,
        item: CatalogDictionaryItem,
        onComplete: (Result<InstalledExternalDictionary>) -> Unit = {},
    ) {
        if (downloadJobs.containsKey(item.id)) return
        val appContext = context.applicationContext
        val job =
            storeScope.launch {
                val tmpDir =
                    File(appContext.filesDir, "$TMP_SUBDIR/${item.id}").apply {
                        deleteRecursively()
                        mkdirs()
                    }
                try {
                    updateDownload(
                        CatalogDownloadProgress(
                            dictionaryId = item.id,
                            phase = CatalogDownloadPhase.DOWNLOADING,
                            fraction = 0f,
                            detail = item.approximateSizeLabel,
                        ),
                    )
                    val archiveFile = File(tmpDir, "download.bin")
                    var lastEmitMs = 0L
                    FreeDictionaryCatalog.downloadFile(item.downloadUrl, archiveFile) { downloaded, total ->
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 150L || (total > 0 && downloaded >= total)) {
                            lastEmitMs = now
                            val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                            val mb = downloaded / (1024f * 1024f)
                            val detail =
                                if (total > 0L) {
                                    "%.1f / %.1f MB".format(mb, total / (1024f * 1024f))
                                } else {
                                    "%.1f MB".format(mb)
                                }
                            updateDownload(
                                CatalogDownloadProgress(
                                    dictionaryId = item.id,
                                    phase = CatalogDownloadPhase.DOWNLOADING,
                                    fraction = frac,
                                    detail = detail,
                                ),
                            )
                        }
                    }

                    updateDownload(
                        CatalogDownloadProgress(
                            dictionaryId = item.id,
                            phase = CatalogDownloadPhase.INDEXING,
                            fraction = 0f,
                            detail = "Indexing…",
                        ),
                    )
                    val tmpDb = File(tmpDir, DictionaryIndexDb.DB_FILE)
                    val entryCount =
                        DictionaryIndexDb.buildCatalogIndex(
                            dbFile = tmpDb,
                            streamEntries = { emit ->
                                when (item.sourceFormat) {
                                    CatalogSourceFormat.CC_CEDICT_GZ ->
                                        archiveFile.inputStream().use { input ->
                                            FreeDictionaryCatalog.parseCedictStream(input, isGzipped = true, emit = emit)
                                        }
                                    CatalogSourceFormat.CC_CEDICT_ZIP ->
                                        FreeDictionaryCatalog.parseCedictZip(archiveFile, emit = emit)
                                    CatalogSourceFormat.WORDNET_WNDB_ZIP ->
                                        FreeDictionaryCatalog.parseWordNetZip(archiveFile, emit = emit)
                                    CatalogSourceFormat.JMDICT_SIMPLIFIED_JSON_ZIP ->
                                        FreeDictionaryCatalog.parseJmdictJsonZip(archiveFile, emit = emit)
                                    CatalogSourceFormat.KANJIDIC2_JSON_ZIP ->
                                        FreeDictionaryCatalog.parseKanjidic2JsonZip(archiveFile, emit = emit)
                                    CatalogSourceFormat.WIKTEXTRACT_JSONL_GZ ->
                                        archiveFile.inputStream().use { input ->
                                            FreeDictionaryCatalog.parseWiktextractJsonlGz(input, emit = emit)
                                        }
                                    CatalogSourceFormat.ECDICT_CSV ->
                                        archiveFile.inputStream().use { input ->
                                            FreeDictionaryCatalog.parseEcdictCsvStream(input, emit = emit)
                                        }
                                    CatalogSourceFormat.READER_JSONL_GZ ->
                                        archiveFile.inputStream().use { input ->
                                            FreeDictionaryCatalog.parseReaderJsonlGz(input, emit = emit)
                                        }
                                }
                            },
                            onProgress = { count ->
                                updateDownload(
                                    CatalogDownloadProgress(
                                        dictionaryId = item.id,
                                        phase = CatalogDownloadPhase.INDEXING,
                                        fraction = 0.5f,
                                        detail = "$count entries",
                                    ),
                                )
                            },
                        )

                    val targetDir = File(appContext.filesDir, "$ROOT_SUBDIR/${item.id}")
                    closeHandles(item.id)
                    targetDir.deleteRecursively()
                    targetDir.mkdirs()
                    val finalDb = File(targetDir, DictionaryIndexDb.DB_FILE)
                    tmpDb.renameTo(finalDb)

                    val meta =
                        InstalledExternalDictionary(
                            id = item.id,
                            title = item.title,
                            subtitle = item.subtitle,
                            languagePair = item.languagePair,
                            license = item.license,
                            format = ExternalDictionaryFormat.CATALOG_SQLITE,
                            entryCount = entryCount,
                            fileSizeBytes = finalDb.length(),
                            hasMdd = false,
                            sourceStem = item.id,
                        )
                    File(targetDir, DictionaryIndexDb.META_FILE).writeText(meta.toJson().toString(2))
                    refreshInstalled(appContext)
                    clearDownload(item.id)
                    onComplete(Result.success(meta))
                } catch (e: CancellationException) {
                    clearDownload(item.id)
                    throw e
                } catch (e: Exception) {
                    clearDownload(item.id)
                    onComplete(Result.failure(e))
                } finally {
                    downloadJobs.remove(item.id)
                    tmpDir.deleteRecursively()
                }
            }
        downloadJobs[item.id] = job
    }

    /** Cancels an in-progress catalog dictionary download. */
    fun cancelDownload(dictionaryId: String) {
        downloadJobs.remove(dictionaryId)?.cancel()
        clearDownload(dictionaryId)
    }

    /** Deletes an installed external dictionary and closes its pooled handles. */
    suspend fun deleteDictionary(
        context: Context,
        dictionaryId: String,
    ) {
        withContext(Dispatchers.IO) {
            cancelDownload(dictionaryId)
            closeHandles(dictionaryId)
            File(context.applicationContext.filesDir, "$ROOT_SUBDIR/$dictionaryId").deleteRecursively()
            refreshInstalled(context.applicationContext)
        }
    }

    /**
     * Queries all enabled installed MDict and Free Catalog dictionaries off the main thread,
     * ranking literal matches ahead of inflections and preferring dictionaries whose definition
     * language matches [preferredDefinitionLanguage].
     */
    suspend fun lookupAll(
        context: Context,
        query: String,
        preferredDefinitionLanguage: String? = null,
    ): List<ExternalDictionaryHit> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()
            preload(context)
            val appContext = context.applicationContext
            val snapshot = stateFlow.value
            val enabled = snapshot.installed.filterNot { it.id in snapshot.disabledIds }
            if (enabled.isEmpty()) return@withContext emptyList()

            val hits = mutableListOf<ExternalDictionaryHit>()
            for (dict in enabled) {
                runCatching {
                    val db = getOrOpenDb(appContext, dict.id) ?: return@runCatching
                    when (dict.format) {
                        ExternalDictionaryFormat.MDICT -> {
                            val mdx = getOrOpenMdx(appContext, dict.id) ?: return@runCatching
                            val mdd = if (dict.hasMdd) getOrOpenMdd(appContext, dict.id) else null
                            hits += DictionaryIndexDb.lookupMdict(dict, db, mdx, mdd, trimmed)
                        }
                        ExternalDictionaryFormat.CATALOG_SQLITE -> {
                            hits += DictionaryIndexDb.lookupCatalog(dict, db, trimmed)
                        }
                    }
                }
            }
            rankAndDeduplicateHits(hits, preferredDefinitionLanguage)
        }

    /**
     * Ranks hits by: (1) preferred definition language match, (2) literal/exact match over
     * inflection fallback, (3) deterministic source order; deduplicating identical glosses.
     */
    internal fun rankAndDeduplicateHits(
        hits: List<ExternalDictionaryHit>,
        preferredDefinitionLanguage: String?,
    ): List<ExternalDictionaryHit> {
        if (hits.size <= 1) return hits
        val prefLang =
            preferredDefinitionLanguage
                ?.let(InstalledExternalDictionary::normalizeLanguageCode)
                ?.takeIf { it.isNotEmpty() }
        val ranked =
            hits.sortedWith(
                compareByDescending<ExternalDictionaryHit> {
                    prefLang != null && it.definitionLanguage == prefLang
                }.thenByDescending { it.isExactMatch }
                    .thenBy { it.dictionaryTitle.lowercase() },
            )
        val seen = HashSet<String>()
        val deduped = ArrayList<ExternalDictionaryHit>(ranked.size)
        for (hit in ranked) {
            val normDef =
                hit.definitionText
                    .trim()
                    .replace(Regex("\\s+"), " ")
                    .lowercase()
            val key = "${hit.headword.trim().lowercase()}|$normDef"
            if (seen.add(key)) {
                deduped.add(hit)
            }
        }
        return deduped
    }

    /**
     * Lists or filters entry previews across active external dictionaries (or a single [dictionaryId]
     * when specified, including disabled dictionaries) off the main thread.
     */
    suspend fun browseEntries(
        context: Context,
        dictionaryId: String? = null,
        query: String = "",
        limit: Int = 80,
    ): List<ExternalEntryPreview> =
        withContext(Dispatchers.IO) {
            if (limit <= 0) return@withContext emptyList()
            preload(context)
            val appContext = context.applicationContext
            val snapshot = stateFlow.value
            val targets =
                if (dictionaryId != null) {
                    snapshot.installed.filter { it.id == dictionaryId }
                } else {
                    snapshot.installed.filterNot { it.id in snapshot.disabledIds }
                }
            if (targets.isEmpty()) return@withContext emptyList()

            val results = mutableListOf<ExternalEntryPreview>()
            for (dict in targets) {
                val remaining = limit - results.size
                if (remaining <= 0) break
                runCatching {
                    val db = getOrOpenDb(appContext, dict.id) ?: return@runCatching
                    when (dict.format) {
                        ExternalDictionaryFormat.MDICT -> {
                            results += DictionaryIndexDb.browseMdict(dict, db, query, remaining)
                        }
                        ExternalDictionaryFormat.CATALOG_SQLITE -> {
                            results += DictionaryIndexDb.browseCatalog(dict, db, query, remaining)
                        }
                    }
                }
            }
            results
        }

    /** Looks up a single [headword] inside one specific installed external dictionary. */
    suspend fun lookupInDictionary(
        context: Context,
        dictionaryId: String,
        headword: String,
    ): List<ExternalDictionaryHit> =
        withContext(Dispatchers.IO) {
            val trimmed = headword.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()
            preload(context)
            val appContext = context.applicationContext
            val dict = stateFlow.value.installed.firstOrNull { it.id == dictionaryId } ?: return@withContext emptyList()
            runCatching {
                val db = getOrOpenDb(appContext, dict.id) ?: return@runCatching emptyList()
                when (dict.format) {
                    ExternalDictionaryFormat.MDICT -> {
                        val mdx = getOrOpenMdx(appContext, dict.id) ?: return@runCatching emptyList()
                        val mdd = if (dict.hasMdd) getOrOpenMdd(appContext, dict.id) else null
                        DictionaryIndexDb.lookupMdict(dict, db, mdx, mdd, trimmed)
                    }
                    ExternalDictionaryFormat.CATALOG_SQLITE -> {
                        DictionaryIndexDb.lookupCatalog(dict, db, trimmed)
                    }
                }
            }.getOrDefault(emptyList())
        }

    private fun getOrOpenDb(
        appContext: Context,
        dictId: String,
    ): SQLiteDatabase? =
        synchronized(handleLock) {
            openDbs[dictId]?.takeIf { it.isOpen }?.let { return it }
            val dbFile = File(appContext.filesDir, "$ROOT_SUBDIR/$dictId/${DictionaryIndexDb.DB_FILE}")
            if (!dbFile.exists()) return null
            val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            openDbs[dictId] = db
            db
        }

    private fun getOrOpenMdx(
        appContext: Context,
        dictId: String,
    ): MdictReader? =
        synchronized(handleLock) {
            openMdx[dictId]?.let { return it }
            val mdxFile = File(appContext.filesDir, "$ROOT_SUBDIR/$dictId/${DictionaryIndexDb.MDX_FILE}")
            if (!mdxFile.exists()) return null
            val reader = MdictReader.open(mdxFile)
            openMdx[dictId] = reader
            reader
        }

    private fun getOrOpenMdd(
        appContext: Context,
        dictId: String,
    ): MdictReader? =
        synchronized(handleLock) {
            openMdd[dictId]?.let { return it }
            val mddFile = File(appContext.filesDir, "$ROOT_SUBDIR/$dictId/${DictionaryIndexDb.MDD_FILE}")
            if (!mddFile.exists()) return null
            val reader = MdictReader.open(mddFile)
            openMdd[dictId] = reader
            reader
        }

    private fun closeHandles(dictId: String) {
        synchronized(handleLock) {
            openDbs.remove(dictId)?.let { runCatching { it.close() } }
            openMdx.remove(dictId)?.let { runCatching { it.close() } }
            openMdd.remove(dictId)?.let { runCatching { it.close() } }
        }
    }

    private fun scanInstalled(appContext: Context): List<InstalledExternalDictionary> {
        val root = File(appContext.filesDir, ROOT_SUBDIR)
        if (!root.exists() || !root.isDirectory) return emptyList()
        return root
            .listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val metaFile = File(dir, DictionaryIndexDb.META_FILE)
                val dbFile = File(dir, DictionaryIndexDb.DB_FILE)
                if (!metaFile.exists() || !dbFile.exists()) return@mapNotNull null
                runCatching {
                    InstalledExternalDictionary.fromJson(JSONObject(metaFile.readText()))
                }.getOrNull()
            }?.sortedBy { it.title.lowercase() }
            .orEmpty()
    }

    private fun refreshInstalled(appContext: Context) {
        val list = scanInstalled(appContext)
        stateFlow.update { it.copy(isLoaded = true, installed = list) }
    }

    private fun updateDownload(progress: CatalogDownloadProgress) {
        stateFlow.update { current ->
            current.copy(activeDownloads = current.activeDownloads + (progress.dictionaryId to progress))
        }
    }

    private fun clearDownload(dictionaryId: String) {
        stateFlow.update { current ->
            current.copy(activeDownloads = current.activeDownloads - dictionaryId)
        }
    }
}
