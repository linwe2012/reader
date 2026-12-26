package com.linleon.reader.feature.reader.lookup.mdict

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/** Parser format used to stream-import a free open-license catalog dictionary into SQLite. */
enum class CatalogSourceFormat {
    /** Gzipped UTF-8 CC-CEDICT line format (`Trad Simp [pinyin] /gloss1/gloss2/`). */
    CC_CEDICT_GZ,

    /** Open English WordNet WNDB zip (`data.noun`, `data.verb`, `data.adj`, `data.adv`). */
    WORDNET_WNDB_ZIP,

    /** `jmdict-simplified` JSON archive (`.json.zip`). */
    JMDICT_SIMPLIFIED_JSON_ZIP,
}

/** A curated, freely redistributable open-license dictionary available for in-app download. */
data class CatalogDictionaryItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val languagePair: String,
    val approximateSizeLabel: String,
    val approximateEntriesLabel: String,
    val license: String,
    val downloadUrl: String,
    val sourceFormat: CatalogSourceFormat,
)

/** Phase of an active catalog download & indexing job. */
enum class CatalogDownloadPhase {
    DOWNLOADING,
    INDEXING,
}

/** Live progress snapshot for an in-flight catalog dictionary download/import. */
data class CatalogDownloadProgress(
    val dictionaryId: String,
    val phase: CatalogDownloadPhase,
    val fraction: Float,
    val detail: String = "",
)

/**
 * Curated catalog of verified, freely redistributable open-license dictionaries plus streaming
 * HTTP download and zero-OOM SQLite import parsers.
 */
object FreeDictionaryCatalog {
    val items: List<CatalogDictionaryItem> =
        listOf(
            CatalogDictionaryItem(
                id = "catalog_cc_cedict",
                title = "CC-CEDICT", // i18n-ignore
                subtitle = "Chinese (Simplified & Traditional) with Pinyin and English definitions", // i18n-ignore
                languagePair = "ZH → EN",
                approximateSizeLabel = "~3.9 MB",
                approximateEntriesLabel = "125k+ entries",
                license = "CC BY-SA 4.0 · MDBG",
                downloadUrl = "https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz",
                sourceFormat = CatalogSourceFormat.CC_CEDICT_GZ,
            ),
            CatalogDictionaryItem(
                id = "catalog_oewn_2026",
                title = "Open English WordNet 2026", // i18n-ignore
                subtitle = "Comprehensive English lexical database with definitions and usage examples", // i18n-ignore
                languagePair = "EN → EN",
                approximateSizeLabel = "~10.5 MB",
                approximateEntriesLabel = "150k+ words",
                license = "CC BY 4.0 · Global WordNet",
                downloadUrl = "https://en-word.net/static/english-wordnet-2026.zip",
                sourceFormat = CatalogSourceFormat.WORDNET_WNDB_ZIP,
            ),
            CatalogDictionaryItem(
                id = "catalog_oewn_2026_plus",
                title = "Open English WordNet 2026+", // i18n-ignore
                subtitle = "Full English WordNet plus validated proper nouns, places, and names", // i18n-ignore
                languagePair = "EN → EN",
                approximateSizeLabel = "~10.8 MB",
                approximateEntriesLabel = "165k+ words",
                license = "CC BY 4.0 · Global WordNet",
                downloadUrl = "https://en-word.net/static/english-wordnet-2026-plus.zip",
                sourceFormat = CatalogSourceFormat.WORDNET_WNDB_ZIP,
            ),
        )

    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 6

    /** Downloads [urlString] to [destFile] following redirects and reporting byte progress. */
    suspend fun downloadFile(
        urlString: String,
        destFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        destFile.parentFile?.mkdirs()
        var currentUrl = urlString
        var redirects = 0
        while (true) {
            coroutineContext.ensureActive()
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection)
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", "ReaderApp/1.0 (Android)")
            try {
                val code = conn.responseCode
                if (code in 301..303 || code == 307 || code == 308) {
                    val location =
                        conn.getHeaderField("Location")
                            ?: error("HTTP $code redirect without Location header")
                    if (++redirects > MAX_REDIRECTS) error("Too many HTTP redirects")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    continue
                }
                if (code !in 200..299) {
                    error("HTTP $code downloading dictionary")
                }
                val total = conn.contentLengthLong
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                conn.inputStream.use { input ->
                    destFile.outputStream().use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            onProgress(downloaded, total)
                        }
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
    }

    /** Streams a CC-CEDICT UTF-8 file (gzipped or plain) into [emit]. */
    fun parseCedictStream(
        input: InputStream,
        isGzipped: Boolean,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        val stream = if (isGzipped) GZIPInputStream(input) else input
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                parseCedictLine(line, emit)
                line = reader.readLine()
            }
        }
    }

    internal fun parseCedictLine(
        rawLine: String,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) return
        val firstSpace = line.indexOf(' ')
        if (firstSpace <= 0) return
        val secondSpace = line.indexOf(' ', firstSpace + 1)
        if (secondSpace <= firstSpace) return
        val bracketStart = line.indexOf('[', secondSpace + 1)
        val bracketEnd = line.indexOf(']', bracketStart + 1)
        val slashStart = line.indexOf('/', bracketEnd + 1)
        if (bracketStart < 0 || bracketEnd < 0 || slashStart < 0) return

        val trad = line.substring(0, firstSpace).trim()
        val simp = line.substring(firstSpace + 1, secondSpace).trim()
        val pinyin = line.substring(bracketStart + 1, bracketEnd).trim()
        val glosses =
            line
                .substring(slashStart + 1)
                .trimEnd('/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        if (glosses.isEmpty()) return

        val headword = if (simp == trad) simp else "$simp ($trad)"
        val definition = glosses.joinToString("; ")
        emit(
            CatalogImportEntry(
                lookupKey = simp,
                headword = headword,
                reading = pinyin,
                partOfSpeech = "",
                definition = definition,
            ),
        )
        if (trad != simp) {
            emit(
                CatalogImportEntry(
                    lookupKey = trad,
                    headword = headword,
                    reading = pinyin,
                    partOfSpeech = "",
                    definition = definition,
                ),
            )
        }
    }

    /** Streams Open English WordNet WNDB `data.{noun,verb,adj,adv}` files from [zipFile] into [emit]. */
    fun parseWordNetZip(
        zipFile: File,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        val posFiles =
            mapOf(
                "data.noun" to "n.",
                "data.verb" to "v.",
                "data.adj" to "adj.",
                "data.adv" to "adv.",
            )
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val baseName = entry.name.substringAfterLast('/')
                val posLabel = posFiles[baseName] ?: continue
                zip.getInputStream(entry).use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            parseWordNetDataLine(line, posLabel, emit)
                            line = reader.readLine()
                        }
                    }
                }
            }
        }
    }

    internal fun parseWordNetDataLine(
        rawLine: String,
        posLabel: String,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        if (rawLine.isEmpty() || rawLine[0] == ' ') return
        val pipeIdx = rawLine.indexOf('|')
        if (pipeIdx <= 0) return
        val gloss = rawLine.substring(pipeIdx + 1).trim()
        if (gloss.isEmpty()) return

        val headerTokens = rawLine.substring(0, pipeIdx).trim().split(' ')
        if (headerTokens.size < 6) return
        val wordCount = headerTokens[3].toIntOrNull(16) ?: return
        var idx = 4
        val seen = HashSet<String>()
        for (i in 0 until wordCount) {
            if (idx >= headerTokens.size) break
            val rawWord = headerTokens[idx]
            idx += 2 // skip word + lex_id
            val cleaned =
                rawWord
                    .substringBefore('(')
                    .replace('_', ' ')
                    .trim()
            if (cleaned.isNotEmpty() && seen.add(cleaned.lowercase())) {
                emit(
                    CatalogImportEntry(
                        lookupKey = cleaned,
                        headword = cleaned,
                        reading = "",
                        partOfSpeech = posLabel,
                        definition = gloss,
                    ),
                )
            }
        }
    }

    /** Streams a `jmdict-simplified` `.json.zip` archive into [emit] using Android's streaming [JsonReader]. */
    fun parseJmdictJsonZip(
        zipFile: File,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                    zip.getInputStream(entry).use { input ->
                        parseJmdictJsonStream(input, emit)
                    }
                    return
                }
            }
        }
    }

    internal fun parseJmdictJsonStream(
        input: InputStream,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                if (name == "words") {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        readJmdictWordObject(reader, emit)
                    }
                    reader.endArray()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
        }
    }

    private fun readJmdictWordObject(
        reader: JsonReader,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        val kanjiList = mutableListOf<String>()
        val kanaList = mutableListOf<String>()
        val posSet = LinkedHashSet<String>()
        val glossLines = mutableListOf<String>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "kanji" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        readTextFieldObject(reader)?.let { kanjiList.add(it) }
                    }
                    reader.endArray()
                }
                "kana" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        readTextFieldObject(reader)?.let { kanaList.add(it) }
                    }
                    reader.endArray()
                }
                "sense" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        readJmdictSense(reader, posSet, glossLines)
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (glossLines.isEmpty()) return
        val primaryHeadword = kanjiList.firstOrNull() ?: kanaList.firstOrNull() ?: return
        val reading = kanaList.joinToString(" · ")
        val pos = posSet.take(2).joinToString(", ")
        val definition =
            if (glossLines.size == 1) {
                glossLines[0]
            } else {
                glossLines.mapIndexed { idx, g -> "${idx + 1}. $g" }.joinToString("\n")
            }

        val keys = LinkedHashSet<String>()
        keys.addAll(kanjiList)
        keys.addAll(kanaList)
        for (k in keys) {
            emit(
                CatalogImportEntry(
                    lookupKey = k,
                    headword = primaryHeadword,
                    reading = reading,
                    partOfSpeech = pos,
                    definition = definition,
                ),
            )
        }
    }

    private fun readTextFieldObject(reader: JsonReader): String? {
        var text: String? = null
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() == "text" && reader.peek() == JsonToken.STRING) {
                text = reader.nextString()
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()
        return text?.takeIf { it.isNotBlank() }
    }

    private fun readJmdictSense(
        reader: JsonReader,
        posSet: MutableSet<String>,
        glossLines: MutableList<String>,
    ) {
        val senseGlosses = mutableListOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "partOfSpeech" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (reader.peek() == JsonToken.STRING) {
                            posSet.add(reader.nextString())
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endArray()
                }
                "gloss" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        readTextFieldObject(reader)?.let { senseGlosses.add(it) }
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        if (senseGlosses.isNotEmpty()) {
            glossLines.add(senseGlosses.joinToString("; "))
        }
    }
}
