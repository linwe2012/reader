package com.linleon.reader.feature.reader.lookup.mdict

import android.database.sqlite.SQLiteDatabase
import com.linleon.reader.model.CustomDictionaryRegistry
import org.json.JSONObject
import java.io.File

/** Storage backend type for an installed on-disk external dictionary. */
enum class ExternalDictionaryFormat {
    /** Clean-room MDict v2.0 `.mdx` (+ optional `.mdd`) with SQLite headword offset index. */
    MDICT,

    /** Free open-license catalog dictionary imported into a compact on-disk SQLite index. */
    CATALOG_SQLITE,
}

/** Persisted metadata for an installed external dictionary under `filesDir/dictionaries/installed/<id>/`. */
data class InstalledExternalDictionary(
    val id: String,
    val title: String,
    val subtitle: String,
    val languagePair: String,
    val license: String,
    val format: ExternalDictionaryFormat,
    val entryCount: Int,
    val fileSizeBytes: Long,
    val hasMdd: Boolean = false,
    val sourceStem: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val sourceLanguage: String = "",
    val definitionLanguage: String = "",
) {
    /** Normalized ISO-like source headword language code (e.g. `en`, `zh`, `ja`). */
    val resolvedSourceLanguage: String
        get() =
            normalizeLanguageCode(sourceLanguage).ifEmpty {
                parseLanguagePair(languagePair).first
            }

    /** Normalized ISO-like definition language code (e.g. `zh`, `en`, `ja`). */
    val resolvedDefinitionLanguage: String
        get() =
            normalizeLanguageCode(definitionLanguage).ifEmpty {
                parseLanguagePair(languagePair).second
            }

    fun toJson(): JSONObject =
        JSONObject().apply {
            put("id", id)
            put("title", title)
            put("subtitle", subtitle)
            put("languagePair", languagePair)
            put("license", license)
            put("format", format.name)
            put("entryCount", entryCount)
            put("fileSizeBytes", fileSizeBytes)
            put("hasMdd", hasMdd)
            put("sourceStem", sourceStem)
            put("createdAtEpochMs", createdAtEpochMs)
            if (sourceLanguage.isNotBlank()) put("sourceLanguage", sourceLanguage)
            if (definitionLanguage.isNotBlank()) put("definitionLanguage", definitionLanguage)
        }

    companion object {
        fun fromJson(json: JSONObject): InstalledExternalDictionary? =
            runCatching {
                InstalledExternalDictionary(
                    id = json.getString("id"),
                    title = json.getString("title"),
                    subtitle = json.optString("subtitle", ""),
                    languagePair = json.optString("languagePair", ""),
                    license = json.optString("license", ""),
                    format =
                        ExternalDictionaryFormat.entries.firstOrNull {
                            it.name == json.optString("format")
                        } ?: ExternalDictionaryFormat.CATALOG_SQLITE,
                    entryCount = json.optInt("entryCount", 0),
                    fileSizeBytes = json.optLong("fileSizeBytes", 0L),
                    hasMdd = json.optBoolean("hasMdd", false),
                    sourceStem = json.optString("sourceStem", ""),
                    createdAtEpochMs = json.optLong("createdAtEpochMs", 0L),
                    sourceLanguage = json.optString("sourceLanguage", ""),
                    definitionLanguage = json.optString("definitionLanguage", ""),
                )
            }.getOrNull()

        /** Parses strings such as `EN → ZH`, `ZH->EN`, or `YUE → EN` into `(source, definition)`. */
        fun parseLanguagePair(pair: String): Pair<String, String> {
            val cleaned = pair.trim()
            if (cleaned.isEmpty()) return "" to ""
            val parts = cleaned.split(Regex("\\s*(?:→|->|=>|/|-)\\s*"), limit = 2)
            if (parts.size != 2) return "" to ""
            return normalizeLanguageCode(parts[0]) to normalizeLanguageCode(parts[1])
        }

        fun normalizeLanguageCode(raw: String): String {
            val base =
                raw
                    .trim()
                    .lowercase()
                    .substringBefore('-')
                    .substringBefore('_')
            return when (base) {
                "en", "eng", "english" -> "en"
                "zh", "zho", "chi", "cn", "yue", "chinese" -> "zh"
                "ja", "jpn", "jp", "japanese" -> "ja"
                "es", "spa", "spanish" -> "es"
                "fr", "fra", "fre", "french" -> "fr"
                "de", "deu", "ger", "german" -> "de"
                "ru", "rus", "russian" -> "ru"
                "nl", "nld", "dut", "dutch" -> "nl"
                "hu", "hun", "hungarian" -> "hu"
                else -> base
            }
        }
    }
}

/** A single lookup result from an MDict or Free Catalog SQLite dictionary. */
data class ExternalDictionaryHit(
    val dictionaryId: String,
    val dictionaryTitle: String,
    val headword: String,
    val reading: String = "",
    val partOfSpeech: String = "",
    val definitionText: String,
    val crossReferences: List<String> = emptyList(),
    val inlineImages: List<ByteArray> = emptyList(),
    val format: ExternalDictionaryFormat,
    val isExactMatch: Boolean = true,
    val definitionLanguage: String = "",
)

/** Lightweight entry preview returned when browsing or filtering external dictionaries. */
data class ExternalEntryPreview(
    val dictionaryId: String,
    val dictionaryTitle: String,
    val headword: String,
    val reading: String = "",
    val partOfSpeech: String = "",
    val preview: String = "",
    val format: ExternalDictionaryFormat,
)

/** Raw entry tuple passed during streaming catalog import. */
data class CatalogImportEntry(
    val lookupKey: String,
    val headword: String,
    val reading: String = "",
    val partOfSpeech: String = "",
    val definition: String,
)

/**
 * Compact per-dictionary SQLite index helper.
 *
 * - For MDict packs: stores `(norm_key, raw_key, rec_offset, rec_end)` so lookups seek directly into
 *   the retained `.mdx` file without duplicating article bytes or loading keys into RAM.
 * - For Free Catalog dictionaries: stores `(norm_key, headword, reading, pos, definition)` indexed on
 *   `norm_key` for sub-millisecond offline lookups.
 */
object DictionaryIndexDb {
    const val META_FILE = "meta.json"
    const val DB_FILE = "index.sqlite"
    const val MDX_FILE = "dict.mdx"
    const val MDD_FILE = "dict.mdd"

    private const val MAX_HITS_PER_DICT = 4

    /** Builds `index.sqlite` for an MDict `.mdx` file by streaming its key blocks once. */
    fun buildMdictIndex(
        reader: MdictReader,
        dbFile: File,
        onProgress: (indexedCount: Int) -> Unit = {},
    ): Int {
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        var count = 0
        try {
            db.execSQL("PRAGMA synchronous = OFF")
            db.execSQL("PRAGMA journal_mode = MEMORY")
            db.execSQL(
                """
                CREATE TABLE mdict_entries (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    norm_key TEXT NOT NULL,
                    raw_key TEXT NOT NULL,
                    rec_offset INTEGER NOT NULL,
                    rec_end INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.beginTransaction()
            val stmt =
                db.compileStatement(
                    "INSERT INTO mdict_entries(norm_key, raw_key, rec_offset, rec_end) VALUES (?, ?, ?, ?)",
                )
            try {
                reader.forEachEntry { key, startOffset, endOffset ->
                    val norm = normalizeLookupKey(key)
                    if (norm.isNotEmpty()) {
                        stmt.clearBindings()
                        stmt.bindString(1, norm)
                        stmt.bindString(2, key)
                        stmt.bindLong(3, startOffset)
                        stmt.bindLong(4, endOffset)
                        stmt.executeInsert()
                        count += 1
                        if (count % 5000 == 0) {
                            onProgress(count)
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                stmt.close()
                db.endTransaction()
            }
            db.execSQL("CREATE INDEX idx_mdict_norm ON mdict_entries(norm_key)")
            onProgress(count)
        } finally {
            db.close()
        }
        return count
    }

    /** Builds `index.sqlite` for a free catalog dictionary by streaming parsed entries in one transaction. */
    fun buildCatalogIndex(
        dbFile: File,
        streamEntries: (emit: (CatalogImportEntry) -> Unit) -> Unit,
        onProgress: (indexedCount: Int) -> Unit = {},
    ): Int {
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        var count = 0
        try {
            db.execSQL("PRAGMA synchronous = OFF")
            db.execSQL("PRAGMA journal_mode = MEMORY")
            db.execSQL(
                """
                CREATE TABLE catalog_entries (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    norm_key TEXT NOT NULL,
                    headword TEXT NOT NULL,
                    reading TEXT NOT NULL,
                    pos TEXT NOT NULL,
                    definition TEXT NOT NULL
                )
                """.trimIndent(),
            )
            db.beginTransaction()
            val stmt =
                db.compileStatement(
                    "INSERT INTO catalog_entries(norm_key, headword, reading, pos, definition) VALUES (?, ?, ?, ?, ?)",
                )
            try {
                streamEntries { entry ->
                    val norm = normalizeLookupKey(entry.lookupKey)
                    if (norm.isNotEmpty()) {
                        stmt.clearBindings()
                        stmt.bindString(1, norm)
                        stmt.bindString(2, entry.headword)
                        stmt.bindString(3, entry.reading)
                        stmt.bindString(4, entry.partOfSpeech)
                        stmt.bindString(5, entry.definition)
                        stmt.executeInsert()
                        count += 1
                        if (count % 5000 == 0) {
                            onProgress(count)
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                stmt.close()
                db.endTransaction()
            }
            db.execSQL("CREATE INDEX idx_cat_norm ON catalog_entries(norm_key)")
            onProgress(count)
        } finally {
            db.close()
        }
        return count
    }

    /** Looks up [query] in an MDict SQLite index + random-access [MdictReader] (with `@@@LINK=` & `.mdd` support). */
    fun lookupMdict(
        meta: InstalledExternalDictionary,
        db: SQLiteDatabase,
        mdxReader: MdictReader,
        mddReader: MdictReader?,
        query: String,
    ): List<ExternalDictionaryHit> {
        val candidates = buildCandidateKeys(query)
        for ((idx, candidate) in candidates.withIndex()) {
            val hits =
                resolveMdictKey(
                    meta = meta,
                    db = db,
                    mdxReader = mdxReader,
                    mddReader = mddReader,
                    normKey = candidate,
                    isExactMatch = idx == 0,
                    visited = HashSet(),
                    depth = 0,
                )
            if (hits.isNotEmpty()) return hits
        }
        return emptyList()
    }

    private fun resolveMdictKey(
        meta: InstalledExternalDictionary,
        db: SQLiteDatabase,
        mdxReader: MdictReader,
        mddReader: MdictReader?,
        normKey: String,
        isExactMatch: Boolean,
        visited: MutableSet<String>,
        depth: Int,
    ): List<ExternalDictionaryHit> {
        if (depth > MdictReader.MAX_REDIRECT_HOPS || !visited.add(normKey)) return emptyList()
        val rows = queryMdictOffsets(db, normKey)
        if (rows.isEmpty()) return emptyList()

        val hits = mutableListOf<ExternalDictionaryHit>()
        for ((rawKey, start, end) in rows) {
            val rawText = mdxReader.readRecordText(start, end)
            if (rawText.isBlank()) continue
            val redirectTarget = MdictReader.extractRedirectTarget(rawText)
            if (redirectTarget != null) {
                val targetNorm = normalizeLookupKey(redirectTarget)
                if (targetNorm.isNotEmpty()) {
                    hits +=
                        resolveMdictKey(
                            meta = meta,
                            db = db,
                            mdxReader = mdxReader,
                            mddReader = mddReader,
                            normKey = targetNorm,
                            isExactMatch = isExactMatch,
                            visited = visited,
                            depth = depth + 1,
                        )
                }
            } else {
                val formatted = MdictArticleFormatter.format(rawText)
                val images =
                    if (mddReader != null && formatted.imagePaths.isNotEmpty()) {
                        formatted.imagePaths.take(3).mapNotNull { path ->
                            runCatching { mddReader.lookupMddResource(path) }.getOrNull()
                        }
                    } else {
                        emptyList()
                    }
                hits.add(
                    ExternalDictionaryHit(
                        dictionaryId = meta.id,
                        dictionaryTitle = meta.title,
                        headword = rawKey,
                        definitionText = formatted.plainText,
                        crossReferences = formatted.crossReferences,
                        inlineImages = images,
                        format = ExternalDictionaryFormat.MDICT,
                        isExactMatch = isExactMatch,
                        definitionLanguage = meta.resolvedDefinitionLanguage,
                    ),
                )
            }
            if (hits.size >= MAX_HITS_PER_DICT) break
        }
        return hits
    }

    private fun queryMdictOffsets(
        db: SQLiteDatabase,
        normKey: String,
    ): List<Triple<String, Long, Long>> {
        val list = mutableListOf<Triple<String, Long, Long>>()
        db
            .rawQuery(
                "SELECT raw_key, rec_offset, rec_end FROM mdict_entries WHERE norm_key = ? ORDER BY id ASC LIMIT $MAX_HITS_PER_DICT",
                arrayOf(normKey),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    list.add(Triple(cursor.getString(0), cursor.getLong(1), cursor.getLong(2)))
                }
            }
        return list
    }

    /** Looks up [query] in a Free Catalog SQLite dictionary (exact normalized match + English inflection fallback). */
    fun lookupCatalog(
        meta: InstalledExternalDictionary,
        db: SQLiteDatabase,
        query: String,
    ): List<ExternalDictionaryHit> {
        val candidates = buildCandidateKeys(query)
        for ((idx, candidate) in candidates.withIndex()) {
            val hits = mutableListOf<ExternalDictionaryHit>()
            db
                .rawQuery(
                    "SELECT headword, reading, pos, definition FROM catalog_entries WHERE norm_key = ? ORDER BY id ASC LIMIT $MAX_HITS_PER_DICT",
                    arrayOf(candidate),
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        hits.add(
                            ExternalDictionaryHit(
                                dictionaryId = meta.id,
                                dictionaryTitle = meta.title,
                                headword = cursor.getString(0),
                                reading = cursor.getString(1),
                                partOfSpeech = cursor.getString(2),
                                definitionText = cursor.getString(3),
                                format = ExternalDictionaryFormat.CATALOG_SQLITE,
                                isExactMatch = idx == 0,
                                definitionLanguage = meta.resolvedDefinitionLanguage,
                            ),
                        )
                    }
                }
            if (hits.isNotEmpty()) return hits
        }
        return emptyList()
    }

    /** Lists or filters headwords in an MDict SQLite index without decompressing article bodies. */
    fun browseMdict(
        meta: InstalledExternalDictionary,
        db: SQLiteDatabase,
        query: String,
        limit: Int = DEFAULT_BROWSE_LIMIT,
    ): List<ExternalEntryPreview> {
        if (limit <= 0) return emptyList()
        val norm = normalizeLookupKey(query)
        val list = mutableListOf<ExternalEntryPreview>()
        val cursor =
            if (norm.isEmpty()) {
                db.rawQuery(
                    "SELECT raw_key FROM mdict_entries ORDER BY id LIMIT ?",
                    arrayOf(limit.toString()),
                )
            } else {
                db.rawQuery(
                    "SELECT raw_key FROM mdict_entries WHERE norm_key LIKE ? " +
                        "ORDER BY (norm_key = ?) DESC, length(norm_key) ASC LIMIT ?",
                    arrayOf("$norm%", norm, limit.toString()),
                )
            }
        cursor.use { c ->
            while (c.moveToNext()) {
                list.add(
                    ExternalEntryPreview(
                        dictionaryId = meta.id,
                        dictionaryTitle = meta.title,
                        headword = c.getString(0),
                        format = ExternalDictionaryFormat.MDICT,
                    ),
                )
            }
        }
        if (norm.isNotEmpty() && list.size < limit) {
            val remaining = limit - list.size
            val existing = list.mapTo(HashSet()) { it.headword }
            db
                .rawQuery(
                    "SELECT raw_key FROM mdict_entries WHERE norm_key LIKE ? AND norm_key NOT LIKE ? LIMIT ?",
                    arrayOf("%$norm%", "$norm%", remaining.toString()),
                ).use { c ->
                    while (c.moveToNext()) {
                        val word = c.getString(0)
                        if (existing.add(word)) {
                            list.add(
                                ExternalEntryPreview(
                                    dictionaryId = meta.id,
                                    dictionaryTitle = meta.title,
                                    headword = word,
                                    format = ExternalDictionaryFormat.MDICT,
                                ),
                            )
                        }
                    }
                }
        }
        return list
    }

    /** Lists or filters entries in a Free Catalog SQLite dictionary with short definition previews. */
    fun browseCatalog(
        meta: InstalledExternalDictionary,
        db: SQLiteDatabase,
        query: String,
        limit: Int = DEFAULT_BROWSE_LIMIT,
    ): List<ExternalEntryPreview> {
        if (limit <= 0) return emptyList()
        val norm = normalizeLookupKey(query)
        val raw = query.trim()
        val list = mutableListOf<ExternalEntryPreview>()
        val cursor =
            if (norm.isEmpty() && raw.isEmpty()) {
                db.rawQuery(
                    "SELECT headword, reading, pos, definition FROM catalog_entries ORDER BY id LIMIT ?",
                    arrayOf(limit.toString()),
                )
            } else {
                db.rawQuery(
                    "SELECT headword, reading, pos, definition FROM catalog_entries WHERE norm_key LIKE ? " +
                        "ORDER BY (norm_key = ?) DESC, length(norm_key) ASC LIMIT ?",
                    arrayOf("$norm%", norm, limit.toString()),
                )
            }
        cursor.use { c ->
            while (c.moveToNext()) {
                list.add(
                    ExternalEntryPreview(
                        dictionaryId = meta.id,
                        dictionaryTitle = meta.title,
                        headword = c.getString(0),
                        reading = c.getString(1),
                        partOfSpeech = c.getString(2),
                        preview =
                            c
                                .getString(3)
                                .replace(MULTI_SPACE_PREVIEW_REGEX, " ")
                                .trim()
                                .take(PREVIEW_MAX_CHARS),
                        format = ExternalDictionaryFormat.CATALOG_SQLITE,
                    ),
                )
            }
        }
        if ((norm.isNotEmpty() || raw.isNotEmpty()) && list.size < limit) {
            val remaining = limit - list.size
            val existing = list.mapTo(HashSet()) { it.headword + "\u0000" + it.reading }
            val term = norm.ifEmpty { raw }
            db
                .rawQuery(
                    "SELECT headword, reading, pos, definition FROM catalog_entries " +
                        "WHERE (norm_key LIKE ? OR definition LIKE ?) AND norm_key NOT LIKE ? LIMIT ?",
                    arrayOf("%$term%", "%$raw%", "$norm%", remaining.toString()),
                ).use { c ->
                    while (c.moveToNext()) {
                        val word = c.getString(0)
                        val reading = c.getString(1)
                        if (existing.add(word + "\u0000" + reading)) {
                            list.add(
                                ExternalEntryPreview(
                                    dictionaryId = meta.id,
                                    dictionaryTitle = meta.title,
                                    headword = word,
                                    reading = reading,
                                    partOfSpeech = c.getString(2),
                                    preview =
                                        c
                                            .getString(3)
                                            .replace(MULTI_SPACE_PREVIEW_REGEX, " ")
                                            .trim()
                                            .take(PREVIEW_MAX_CHARS),
                                    format = ExternalDictionaryFormat.CATALOG_SQLITE,
                                ),
                            )
                        }
                    }
                }
        }
        return list
    }

    private const val DEFAULT_BROWSE_LIMIT = 80
    private const val PREVIEW_MAX_CHARS = 120
    private val MULTI_SPACE_PREVIEW_REGEX = Regex("\\s+")

    fun normalizeLookupKey(raw: String): String = CustomDictionaryRegistry.normalizeQuery(raw)

    /** Builds ordered lookup candidates: exact normalized form first, then simple English stem fallbacks. */
    fun buildCandidateKeys(query: String): List<String> {
        val norm = normalizeLookupKey(query)
        if (norm.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        result.add(norm)
        if (norm.all { it in 'a'..'z' } && norm.length >= 4) {
            if (norm.endsWith("ies") && norm.length > 4) result.add(norm.dropLast(3) + "y")
            if (norm.endsWith("ied") && norm.length > 4) result.add(norm.dropLast(3) + "y")
            if (norm.endsWith("es") && norm.length > 4) result.add(norm.dropLast(2))
            if (norm.endsWith("s") && !norm.endsWith("ss")) result.add(norm.dropLast(1))
            if (norm.endsWith("ed") && norm.length > 4) {
                result.add(norm.dropLast(2))
                result.add(norm.dropLast(1))
            }
            if (norm.endsWith("ing") && norm.length > 5) {
                val stem = norm.dropLast(3)
                result.add(stem)
                result.add(stem + "e")
                if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                    result.add(stem.dropLast(1))
                }
            }
        }
        return result.toList()
    }
}

/** Formatted output from an MDict HTML article. */
data class FormattedMdictArticle(
    val plainText: String,
    val imagePaths: List<String>,
    val crossReferences: List<String>,
)

/** Clean HTML-to-readable-text formatter for MDict `.mdx` articles (strips scripts/styles, extracts `.mdd` images & `entry://` links). */
object MdictArticleFormatter {
    private val SCRIPT_STYLE_REGEX = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val IMG_SRC_REGEX = Regex("""(?i)<img[^>]+src\s*=\s*["']([^"']+)["']""")
    private val ENTRY_LINK_REGEX = Regex("""(?i)href\s*=\s*["']entry://([^"'#]+)""")
    private val BLOCK_BREAK_REGEX = Regex("""(?i)</?(br|p|div|li|tr|h[1-6]|dt|dd|hr)\b[^>]*>""")
    private val TAG_REGEX = Regex("""<[^>]+>""")
    private val MULTI_NEWLINE_REGEX = Regex("""\n{3,}""")
    private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")

    fun format(rawHtml: String): FormattedMdictArticle {
        val images =
            IMG_SRC_REGEX
                .findAll(rawHtml)
                .map { it.groupValues[1].trim() }
                .filter { it.isNotEmpty() && !it.startsWith("http", ignoreCase = true) }
                .distinct()
                .toList()
        val links =
            ENTRY_LINK_REGEX
                .findAll(rawHtml)
                .map { it.groupValues[1].trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(8)
                .toList()

        val withoutScripts = SCRIPT_STYLE_REGEX.replace(rawHtml, "")
        val withBreaks = BLOCK_BREAK_REGEX.replace(withoutScripts, "\n")
        val withoutTags = TAG_REGEX.replace(withBreaks, "")
        val unescaped =
            withoutTags
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
        val cleaned =
            unescaped
                .lines()
                .map { MULTI_SPACE_REGEX.replace(it, " ").trim() }
                .joinToString("\n")
                .let { MULTI_NEWLINE_REGEX.replace(it, "\n\n").trim() }

        return FormattedMdictArticle(
            plainText = cleaned,
            imagePaths = images,
            crossReferences = links,
        )
    }
}
