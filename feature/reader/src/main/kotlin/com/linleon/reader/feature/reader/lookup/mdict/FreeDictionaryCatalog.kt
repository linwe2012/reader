package com.linleon.reader.feature.reader.lookup.mdict

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/** Parser format used to stream-import a free open-license catalog dictionary into SQLite. */
enum class CatalogSourceFormat {
    /** Gzipped UTF-8 CC-CEDICT line format (`Trad Simp [pinyin] /gloss1/gloss2/`). */
    CC_CEDICT_GZ,

    /** Zipped UTF-8 CC-CEDICT / CC-Canto line format (supports optional `{jyutping}`). */
    CC_CEDICT_ZIP,

    /** Open English WordNet WNDB zip (`data.noun`, `data.verb`, `data.adj`, `data.adv`). */
    WORDNET_WNDB_ZIP,

    /** `jmdict-simplified` JSON archive (`.json.zip`). */
    JMDICT_SIMPLIFIED_JSON_ZIP,

    /** `kanjidic2` simplified JSON archive (`.json.zip`). */
    KANJIDIC2_JSON_ZIP,

    /** Kaikki / Wiktextract gzipped JSON Lines dump (`.jsonl.gz`). */
    WIKTEXTRACT_JSONL_GZ,

    /** ECDICT UTF-8 CSV (`word,phonetic,definition,translation,...`). */
    ECDICT_CSV,

    /** Reader curated gzipped JSON Lines (`{"word","pos","reading","definition","aliases"}`). */
    READER_JSONL_GZ,
}

/** A curated, freely redistributable open-license dictionary available for in-app download. */
data class CatalogDictionaryItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val languagePair: String,
    val sourceLanguageCode: String,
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
    private const val JMDICT_TAG = "3.6.2+20261221203755"
    private const val JMDICT_BASE =
        "https://github.com/scriptin/jmdict-simplified/releases/download/3.6.2%2B20261221203755"
    private const val READER_GITHUB_HOST = "github.com/linwe2012/reader"
    private const val MEDICAL_DICT_RELEASE_TAG = "dict-medical"
    private const val MEDICAL_DICT_ASSET_NAME = "medical_prescriptions_dictionary.jsonl.gz"
    private const val MEDICAL_DICT_DOWNLOAD_URL =
        "https://$READER_GITHUB_HOST/releases/download/$MEDICAL_DICT_RELEASE_TAG/$MEDICAL_DICT_ASSET_NAME"

    val items: List<CatalogDictionaryItem> =
        listOf(
            // English
            CatalogDictionaryItem(
                id = "catalog_oewn_2026",
                title = "Open English WordNet 2026", // i18n-ignore
                subtitle = "Comprehensive English lexical database with definitions and usage examples", // i18n-ignore
                languagePair = "EN → EN",
                sourceLanguageCode = "en",
                approximateSizeLabel = "~9.2 MB",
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
                sourceLanguageCode = "en",
                approximateSizeLabel = "~10.5 MB",
                approximateEntriesLabel = "165k+ words",
                license = "CC BY 4.0 · Global WordNet",
                downloadUrl = "https://en-word.net/static/english-wordnet-2026-plus.zip",
                sourceFormat = CatalogSourceFormat.WORDNET_WNDB_ZIP,
            ),
            CatalogDictionaryItem(
                id = "catalog_medical_prescriptions",
                title = "Medical & Prescriptions (MeSH + FDA)", // i18n-ignore
                subtitle = "Offline diseases, anatomy, clinical terms, and FDA prescription drugs with brand aliases", // i18n-ignore
                languagePair = "EN → EN",
                sourceLanguageCode = "en",
                approximateSizeLabel = "~6–10 MB",
                approximateEntriesLabel = "35k+ terms & Rx",
                license = "Public Domain · NLM MeSH + openFDA",
                downloadUrl = MEDICAL_DICT_DOWNLOAD_URL,
                sourceFormat = CatalogSourceFormat.READER_JSONL_GZ,
            ),
            CatalogDictionaryItem(
                id = "catalog_ecdict_full",
                title = "ECDICT (English–Chinese)", // i18n-ignore
                subtitle = "Open-source English–Chinese dictionary with IPA, exam tags, and inflections", // i18n-ignore
                languagePair = "EN → ZH",
                sourceLanguageCode = "en",
                approximateSizeLabel = "~66 MB",
                approximateEntriesLabel = "770k+ entries",
                license = "MIT · ECDICT",
                downloadUrl = "https://raw.githubusercontent.com/skywind3000/ECDICT/master/ecdict.csv",
                sourceFormat = CatalogSourceFormat.ECDICT_CSV,
            ),
            // Chinese (Mandarin + Cantonese)
            CatalogDictionaryItem(
                id = "catalog_cc_cedict",
                title = "CC-CEDICT", // i18n-ignore
                subtitle = "Chinese (Simplified & Traditional) with Pinyin and English definitions", // i18n-ignore
                languagePair = "ZH → EN",
                sourceLanguageCode = "zh",
                approximateSizeLabel = "~3.8 MB",
                approximateEntriesLabel = "125k+ entries",
                license = "CC BY-SA 4.0 · MDBG",
                downloadUrl = "https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz",
                sourceFormat = CatalogSourceFormat.CC_CEDICT_GZ,
            ),
            CatalogDictionaryItem(
                id = "catalog_cc_canto",
                title = "CC-Canto", // i18n-ignore
                subtitle = "Cantonese dictionary with Jyutping, Pinyin, and English definitions", // i18n-ignore
                languagePair = "YUE → EN",
                sourceLanguageCode = "zh",
                approximateSizeLabel = "~1.2 MB",
                approximateEntriesLabel = "34k+ entries",
                license = "CC BY-SA 3.0 · Pleco / CC-Canto",
                downloadUrl = "https://cantonese.org/cccanto-170202.zip",
                sourceFormat = CatalogSourceFormat.CC_CEDICT_ZIP,
            ),
            // Japanese (JMdict + KANJIDIC2)
            jmdictItem(
                id = "catalog_jmdict_eng",
                title = "JMdict (English)", // i18n-ignore
                subtitle = "Full Japanese–English dictionary with kanji, kana, and parts of speech", // i18n-ignore
                languagePair = "JA → EN",
                asset = "jmdict-eng-$JMDICT_TAG.json.zip",
                sizeLabel = "~11.1 MB",
                entriesLabel = "210k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_eng_common",
                title = "JMdict Common (English)", // i18n-ignore
                subtitle = "Compact everyday Japanese–English vocabulary for faster downloads", // i18n-ignore
                languagePair = "JA → EN",
                asset = "jmdict-eng-common-$JMDICT_TAG.json.zip",
                sizeLabel = "~1.4 MB",
                entriesLabel = "22k+ common",
            ),
            jmdictItem(
                id = "catalog_jmdict_examples_eng",
                title = "JMdict + Examples (English)", // i18n-ignore
                subtitle = "Full Japanese–English dictionary enriched with Tatoeba example sentences", // i18n-ignore
                languagePair = "JA → EN",
                asset = "jmdict-examples-eng-$JMDICT_TAG.json.zip",
                sizeLabel = "~14.3 MB",
                entriesLabel = "210k+ entries",
            ),
            CatalogDictionaryItem(
                id = "catalog_kanjidic2_en",
                title = "KANJIDIC2 (English)", // i18n-ignore
                subtitle = "Japanese kanji readings (on/kun), stroke counts, JLPT levels, and meanings", // i18n-ignore
                languagePair = "JA → EN",
                sourceLanguageCode = "ja",
                approximateSizeLabel = "~1.2 MB",
                approximateEntriesLabel = "10k+ kanji",
                license = "CC BY-SA 4.0 · EDRDG",
                downloadUrl = "$JMDICT_BASE/kanjidic2-en-$JMDICT_TAG.json.zip",
                sourceFormat = CatalogSourceFormat.KANJIDIC2_JSON_ZIP,
            ),
            jmdictItem(
                id = "catalog_jmdict_fre",
                title = "JMdict (Français)", // i18n-ignore
                subtitle = "Japanese–French dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → FR",
                asset = "jmdict-fre-$JMDICT_TAG.json.zip",
                sizeLabel = "~0.6 MB",
                entriesLabel = "17k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_spa",
                title = "JMdict (Español)", // i18n-ignore
                subtitle = "Japanese–Spanish dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → ES",
                asset = "jmdict-spa-$JMDICT_TAG.json.zip",
                sizeLabel = "~1.4 MB",
                entriesLabel = "28k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_ger",
                title = "JMdict (Deutsch)", // i18n-ignore
                subtitle = "Japanese–German dictionary (WaDoku / JMdict edition)", // i18n-ignore
                languagePair = "JA → DE",
                asset = "jmdict-ger-$JMDICT_TAG.json.zip",
                sizeLabel = "~6.7 MB",
                entriesLabel = "150k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_rus",
                title = "JMdict (Русский)", // i18n-ignore
                subtitle = "Japanese–Russian dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → RU",
                asset = "jmdict-rus-$JMDICT_TAG.json.zip",
                sizeLabel = "~3.7 MB",
                entriesLabel = "75k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_dut",
                title = "JMdict (Nederlands)", // i18n-ignore
                subtitle = "Japanese–Dutch dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → NL",
                asset = "jmdict-dut-$JMDICT_TAG.json.zip",
                sizeLabel = "~3.2 MB",
                entriesLabel = "60k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_hun",
                title = "JMdict (Magyar)", // i18n-ignore
                subtitle = "Japanese–Hungarian dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → HU",
                asset = "jmdict-hun-$JMDICT_TAG.json.zip",
                sizeLabel = "~2.0 MB",
                entriesLabel = "40k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_swe",
                title = "JMdict (Svenska)", // i18n-ignore
                subtitle = "Japanese–Swedish dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → SV",
                asset = "jmdict-swe-$JMDICT_TAG.json.zip",
                sizeLabel = "~0.4 MB",
                entriesLabel = "10k+ entries",
            ),
            jmdictItem(
                id = "catalog_jmdict_slv",
                title = "JMdict (Slovenščina)", // i18n-ignore
                subtitle = "Japanese–Slovenian dictionary from the EDRDG JMdict project", // i18n-ignore
                languagePair = "JA → SL",
                asset = "jmdict-slv-$JMDICT_TAG.json.zip",
                sizeLabel = "~0.4 MB",
                entriesLabel = "10k+ entries",
            ),
            // Additional languages via Kaikki / Wiktionary (CC BY-SA 4.0)
            kaikkiItem(
                id = "catalog_kaikki_ko",
                title = "Wiktionary Korean", // i18n-ignore
                languagePair = "KO → EN",
                langCode = "ko",
                kaikkiPath = "Korean",
                sizeLabel = "~20.6 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_vi",
                title = "Wiktionary Vietnamese", // i18n-ignore
                languagePair = "VI → EN",
                langCode = "vi",
                kaikkiPath = "Vietnamese",
                sizeLabel = "~12.2 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_fr",
                title = "Wiktionary French", // i18n-ignore
                languagePair = "FR → EN",
                langCode = "fr",
                kaikkiPath = "French",
                sizeLabel = "~56.5 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_pt",
                title = "Wiktionary Portuguese", // i18n-ignore
                languagePair = "PT → EN",
                langCode = "pt",
                kaikkiPath = "Portuguese",
                sizeLabel = "~57.3 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_ar",
                title = "Wiktionary Arabic", // i18n-ignore
                languagePair = "AR → EN",
                langCode = "ar",
                kaikkiPath = "Arabic",
                sizeLabel = "~69.0 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_it",
                title = "Wiktionary Italian", // i18n-ignore
                languagePair = "IT → EN",
                langCode = "it",
                kaikkiPath = "Italian",
                sizeLabel = "~73.1 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_ru",
                title = "Wiktionary Russian", // i18n-ignore
                languagePair = "RU → EN",
                langCode = "ru",
                kaikkiPath = "Russian",
                sizeLabel = "~86.6 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_de",
                title = "Wiktionary German", // i18n-ignore
                languagePair = "DE → EN",
                langCode = "de",
                kaikkiPath = "German",
                sizeLabel = "~94.7 MB",
            ),
            kaikkiItem(
                id = "catalog_kaikki_es",
                title = "Wiktionary Spanish", // i18n-ignore
                languagePair = "ES → EN",
                langCode = "es",
                kaikkiPath = "Spanish",
                sizeLabel = "~97.8 MB",
            ),
        )

    /** Distinct source language codes ordered as displayed in the catalog filter chips. */
    val availableLanguages: List<String>
        get() = items.map { it.sourceLanguageCode }.distinct()

    /** Filters catalog entries by ISO source language code (null/blank returns all items). */
    fun filterByLanguage(languageCode: String?): List<CatalogDictionaryItem> =
        if (languageCode.isNullOrBlank()) {
            items
        } else {
            items.filter { it.sourceLanguageCode.equals(languageCode, ignoreCase = true) }
        }

    private fun jmdictItem(
        id: String,
        title: String,
        subtitle: String,
        languagePair: String,
        asset: String,
        sizeLabel: String,
        entriesLabel: String,
    ): CatalogDictionaryItem =
        CatalogDictionaryItem(
            id = id,
            title = title,
            subtitle = subtitle,
            languagePair = languagePair,
            sourceLanguageCode = "ja",
            approximateSizeLabel = sizeLabel,
            approximateEntriesLabel = entriesLabel,
            license = "CC BY-SA 4.0 · EDRDG",
            downloadUrl = "$JMDICT_BASE/$asset",
            sourceFormat = CatalogSourceFormat.JMDICT_SIMPLIFIED_JSON_ZIP,
        )

    private fun kaikkiItem(
        id: String,
        title: String,
        languagePair: String,
        langCode: String,
        kaikkiPath: String,
        sizeLabel: String,
    ): CatalogDictionaryItem =
        CatalogDictionaryItem(
            id = id,
            title = title,
            subtitle = "Wiktionary $kaikkiPath definitions, readings/IPA, and parts of speech", // i18n-ignore
            languagePair = languagePair,
            sourceLanguageCode = langCode,
            approximateSizeLabel = sizeLabel,
            approximateEntriesLabel = "Full Wiktionary",
            license = "CC BY-SA 4.0 · Kaikki",
            downloadUrl = "https://kaikki.org/dictionary/$kaikkiPath/kaikki.org-dictionary-$kaikkiPath.jsonl.gz",
            sourceFormat = CatalogSourceFormat.WIKTEXTRACT_JSONL_GZ,
        )

    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 6
    private const val MAX_WIKTEXTRACT_GLOSSES = 10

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

    /** Streams a CC-CEDICT or CC-Canto UTF-8 text entry inside [zipFile] into [emit]. */
    fun parseCedictZip(
        zipFile: File,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".txt", ignoreCase = true)) {
                    zip.getInputStream(entry).use { input ->
                        parseCedictStream(input, isGzipped = false, emit = emit)
                    }
                    return
                }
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
        if (bracketStart < 0 || bracketEnd < 0) return

        val trad = line.substring(0, firstSpace).trim()
        val simp = line.substring(firstSpace + 1, secondSpace).trim()
        val pinyin = line.substring(bracketStart + 1, bracketEnd).trim()

        // Optional CC-Canto `{jyutping}` block between `]` and `/`.
        val braceStart = line.indexOf('{', bracketEnd + 1)
        val slashAfterBracket = line.indexOf('/', bracketEnd + 1)
        val braceEnd = if (braceStart in 0 until slashAfterBracket) line.indexOf('}', braceStart + 1) else -1
        val jyutping =
            if (braceStart >= 0 && braceEnd in (braceStart + 1) until slashAfterBracket) {
                line.substring(braceStart + 1, braceEnd).trim()
            } else {
                ""
            }
        val slashStart = if (braceEnd >= 0) line.indexOf('/', braceEnd + 1) else slashAfterBracket
        if (slashStart < 0) return

        val glosses =
            line
                .substring(slashStart + 1)
                .trimEnd('/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        if (glosses.isEmpty()) return

        val headword = if (simp == trad) simp else "$simp ($trad)"
        val reading = if (jyutping.isNotEmpty()) "$jyutping · $pinyin" else pinyin
        val definition = glosses.joinToString("; ")
        emit(
            CatalogImportEntry(
                lookupKey = simp,
                headword = headword,
                reading = reading,
                partOfSpeech = "",
                definition = definition,
            ),
        )
        if (trad != simp) {
            emit(
                CatalogImportEntry(
                    lookupKey = trad,
                    headword = headword,
                    reading = reading,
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

    /** Streams a `kanjidic2` `.json.zip` archive into [emit] using Android's streaming [JsonReader]. */
    fun parseKanjidic2JsonZip(
        zipFile: File,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                    zip.getInputStream(entry).use { input ->
                        parseKanjidic2JsonStream(input, emit)
                    }
                    return
                }
            }
        }
    }

    internal fun parseKanjidic2JsonStream(
        input: InputStream,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() == "characters") {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        readKanjidicCharacter(reader, emit)
                    }
                    reader.endArray()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
        }
    }

    private fun readKanjidicCharacter(
        reader: JsonReader,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        var literal = ""
        var strokes: Int? = null
        var jlpt: Int? = null
        val onReadings = mutableListOf<String>()
        val kunReadings = mutableListOf<String>()
        val meanings = mutableListOf<String>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "literal" -> literal = if (reader.peek() == JsonToken.STRING) reader.nextString() else ""
                "misc" -> {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "strokeCounts" -> {
                                reader.beginArray()
                                if (reader.hasNext() && reader.peek() == JsonToken.NUMBER) {
                                    strokes = reader.nextInt()
                                }
                                while (reader.hasNext()) reader.skipValue()
                                reader.endArray()
                            }
                            "jlptLevel" -> jlpt = if (reader.peek() == JsonToken.NUMBER) reader.nextInt() else null
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
                "readingMeaning" -> readKanjidicReadingMeaning(reader, onReadings, kunReadings, meanings)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (literal.isBlank() || meanings.isEmpty()) return
        val readingParts =
            buildList {
                if (onReadings.isNotEmpty()) add("On: ${onReadings.joinToString(", ")}")
                if (kunReadings.isNotEmpty()) add("Kun: ${kunReadings.joinToString(", ")}")
            }
        val metaParts =
            buildList {
                add("kanji")
                if (strokes != null) add("$strokes strokes")
                if (jlpt != null) add("N$jlpt")
            }
        emit(
            CatalogImportEntry(
                lookupKey = literal,
                headword = literal,
                reading = readingParts.joinToString(" · "),
                partOfSpeech = metaParts.joinToString(" · "),
                definition = meanings.joinToString("; "),
            ),
        )
    }

    private fun readKanjidicReadingMeaning(
        reader: JsonReader,
        onReadings: MutableList<String>,
        kunReadings: MutableList<String>,
        meanings: MutableList<String>,
    ) {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            return
        }
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() == "groups") {
                reader.beginArray()
                while (reader.hasNext()) {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "readings" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    var type = ""
                                    var value = ""
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "type" -> type = nextStringOrEmpty(reader)
                                            "value" -> value = nextStringOrEmpty(reader)
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()
                                    when (type) {
                                        "ja_on" -> if (value.isNotBlank()) onReadings.add(value)
                                        "ja_kun" -> if (value.isNotBlank()) kunReadings.add(value)
                                    }
                                }
                                reader.endArray()
                            }
                            "meanings" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    var lang = "en"
                                    var value = ""
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "lang" -> lang = nextStringOrEmpty(reader)
                                            "value" -> value = nextStringOrEmpty(reader)
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()
                                    if (lang == "en" && value.isNotBlank()) meanings.add(value)
                                }
                                reader.endArray()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
                reader.endArray()
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()
    }

    /**
     * Streams a Reader curated `.jsonl.gz` archive (`{"word","pos","reading","definition","aliases"}`)
     * line-by-line into [emit] with minimal memory, indexing both headwords and aliases.
     */
    fun parseReaderJsonlGz(
        input: InputStream,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        GZIPInputStream(input).use { gz ->
            BufferedReader(InputStreamReader(gz, Charsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (line.isNotBlank()) {
                        runCatching { parseReaderJsonlLine(line, emit) }
                    }
                    line = reader.readLine()
                }
            }
        }
    }

    internal fun parseReaderJsonlLine(
        line: String,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        var word = ""
        var pos = ""
        var reading = ""
        var definition = ""
        val aliases = mutableListOf<String>()

        JsonReader(StringReader(line)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "word" -> word = nextStringOrEmpty(reader)
                    "pos" -> pos = nextStringOrEmpty(reader)
                    "reading" -> reading = nextStringOrEmpty(reader)
                    "definition" -> definition = nextStringOrEmpty(reader)
                    "aliases" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val alias = nextStringOrEmpty(reader).trim()
                                if (alias.isNotEmpty()) aliases.add(alias)
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }

        val cleanWord = word.trim()
        val cleanDef = definition.trim()
        if (cleanWord.isEmpty() || cleanDef.isEmpty()) return

        val cleanReading = reading.trim()
        val cleanPos = pos.trim()
        val seenKeys = LinkedHashSet<String>()
        seenKeys.add(cleanWord.lowercase())
        emit(
            CatalogImportEntry(
                lookupKey = cleanWord,
                headword = cleanWord,
                reading = cleanReading,
                partOfSpeech = cleanPos,
                definition = cleanDef,
            ),
        )
        for (alias in aliases) {
            if (seenKeys.add(alias.lowercase())) {
                emit(
                    CatalogImportEntry(
                        lookupKey = alias,
                        headword = cleanWord,
                        reading = cleanReading,
                        partOfSpeech = cleanPos,
                        definition = cleanDef,
                    ),
                )
            }
        }
    }

    /** Streams a Kaikki / Wiktextract `.jsonl.gz` archive line-by-line into [emit] with minimal memory. */
    fun parseWiktextractJsonlGz(
        input: InputStream,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        GZIPInputStream(input).use { gz ->
            BufferedReader(InputStreamReader(gz, Charsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (line.isNotBlank()) {
                        runCatching { parseWiktextractJsonLine(line, emit) }
                    }
                    line = reader.readLine()
                }
            }
        }
    }

    internal fun parseWiktextractJsonLine(
        line: String,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        var word = ""
        var pos = ""
        var reading = ""
        val glossLines = mutableListOf<String>()

        JsonReader(StringReader(line)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "word" -> word = nextStringOrEmpty(reader)
                    "pos" -> pos = nextStringOrEmpty(reader)
                    "sounds" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    when (reader.nextName()) {
                                        "ipa" -> {
                                            val v = nextStringOrEmpty(reader)
                                            if (reading.isBlank() && v.isNotBlank()) reading = v
                                        }
                                        "roman" -> {
                                            val v = nextStringOrEmpty(reader)
                                            if (reading.isBlank() && v.isNotBlank()) reading = v
                                        }
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endObject()
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    "senses" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                readWiktextractSense(reader, glossLines)
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }

        if (word.isBlank() || glossLines.isEmpty()) return
        val capped = glossLines.distinct().take(MAX_WIKTEXTRACT_GLOSSES)
        val definition =
            if (capped.size == 1) {
                capped[0]
            } else {
                capped.mapIndexed { idx, g -> "${idx + 1}. $g" }.joinToString("\n")
            }
        emit(
            CatalogImportEntry(
                lookupKey = word,
                headword = word,
                reading = reading,
                partOfSpeech = pos,
                definition = definition,
            ),
        )
    }

    private fun readWiktextractSense(
        reader: JsonReader,
        glossLines: MutableList<String>,
    ) {
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() == "glosses" && reader.peek() == JsonToken.BEGIN_ARRAY) {
                reader.beginArray()
                val parts = mutableListOf<String>()
                while (reader.hasNext()) {
                    val g = nextStringOrEmpty(reader)
                    if (g.isNotBlank()) parts.add(g)
                }
                reader.endArray()
                if (parts.isNotEmpty()) {
                    glossLines.add(parts.joinToString(" — "))
                }
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()
    }

    private fun nextStringOrEmpty(reader: JsonReader): String =
        if (reader.peek() == JsonToken.STRING) {
            reader.nextString()
        } else {
            reader.skipValue()
            ""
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

    /** Streams an ECDICT UTF-8 CSV file (`word,phonetic,definition,translation,...`) into [emit]. */
    fun parseEcdictCsvStream(
        input: InputStream,
        emit: (CatalogImportEntry) -> Unit,
    ) {
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            var isFirstRecord = true
            val fields = ArrayList<String>(13)
            while (readCsvRecord(reader, fields)) {
                if (fields.isEmpty()) continue
                var word = fields[0]
                if (isFirstRecord) {
                    isFirstRecord = false
                    word = word.removePrefix("\uFEFF")
                    if (word.equals("word", ignoreCase = true)) continue
                }
                word = word.trim()
                if (word.isEmpty()) continue

                val phoneticRaw = fields.getOrNull(1)?.trim().orEmpty()
                val englishDef = unescapeEcdictNewlines(fields.getOrNull(2).orEmpty())
                val chineseTrans = unescapeEcdictNewlines(fields.getOrNull(3).orEmpty())
                if (chineseTrans.isEmpty() && englishDef.isEmpty()) continue

                val collins = fields.getOrNull(5)?.trim().orEmpty()
                val oxford = fields.getOrNull(6)?.trim().orEmpty()
                val tagRaw = fields.getOrNull(7)?.trim().orEmpty()
                val exchangeRaw = fields.getOrNull(10)?.trim().orEmpty()

                val reading =
                    when {
                        phoneticRaw.isEmpty() -> ""
                        (phoneticRaw.startsWith("/") && phoneticRaw.endsWith("/")) ||
                            (phoneticRaw.startsWith("[") && phoneticRaw.endsWith("]")) -> phoneticRaw
                        else -> "/$phoneticRaw/"
                    }

                val badges = formatEcdictBadges(oxford, collins, tagRaw)
                val inflections = formatEcdictExchange(exchangeRaw)

                val defParts = ArrayList<String>(3)
                if (chineseTrans.isNotEmpty()) defParts.add(chineseTrans)
                if (englishDef.isNotEmpty()) defParts.add(englishDef)
                if (inflections.isNotEmpty()) defParts.add(inflections)

                emit(
                    CatalogImportEntry(
                        lookupKey = word,
                        headword = word,
                        reading = reading,
                        partOfSpeech = badges,
                        definition = defParts.joinToString("\n\n"),
                    ),
                )
            }
        }
    }

    private fun readCsvRecord(
        reader: BufferedReader,
        outFields: MutableList<String>,
    ): Boolean {
        outFields.clear()
        var line = reader.readLine() ?: return false
        val field = StringBuilder()
        var inQuotes = false
        while (true) {
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (inQuotes) {
                    if (c == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(c)
                    }
                } else {
                    when (c) {
                        ',' -> {
                            outFields.add(field.toString())
                            field.setLength(0)
                        }
                        '"' -> {
                            if (field.isEmpty()) {
                                inQuotes = true
                            } else {
                                field.append(c)
                            }
                        }
                        else -> field.append(c)
                    }
                }
                i++
            }
            if (!inQuotes) {
                outFields.add(field.toString())
                return true
            }
            val nextLine = reader.readLine()
            if (nextLine == null) {
                outFields.add(field.toString())
                return true
            }
            field.append('\n')
            line = nextLine
        }
    }

    private fun unescapeEcdictNewlines(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.replace("\\r\\n", "\n").replace("\\n", "\n").trim()
    }

    private fun formatEcdictBadges(
        oxford: String,
        collins: String,
        tagRaw: String,
    ): String {
        val parts = ArrayList<String>(4)
        if (oxford == "1") parts.add("Oxford 3000")
        val stars = collins.toIntOrNull()
        if (stars != null && stars in 1..5) parts.add("Collins ★$stars")
        if (tagRaw.isNotEmpty()) {
            for (token in tagRaw.split(' ')) {
                val t = token.trim().lowercase()
                if (t.isEmpty()) continue
                val label =
                    when (t) {
                        "zk" -> "中考"
                        "gk" -> "高考"
                        "cet4" -> "CET-4"
                        "cet6" -> "CET-6"
                        "ky" -> "考研"
                        "toefl" -> "TOEFL"
                        "ielts" -> "IELTS"
                        "gre" -> "GRE"
                        else -> t.uppercase()
                    }
                parts.add(label)
            }
        }
        return parts.joinToString(" · ")
    }

    private fun formatEcdictExchange(exchangeRaw: String): String {
        if (exchangeRaw.isEmpty()) return ""
        val parts = ArrayList<String>(4)
        for (item in exchangeRaw.split('/')) {
            val colon = item.indexOf(':')
            if (colon <= 0 || colon >= item.lastIndex) continue
            val code = item.substring(0, colon)
            val value = item.substring(colon + 1).trim()
            if (value.isEmpty()) continue
            val label =
                when (code) {
                    "p" -> "past"
                    "d" -> "p.p."
                    "i" -> "-ing"
                    "3" -> "3rd"
                    "r" -> "comp."
                    "t" -> "sup."
                    "s" -> "pl."
                    "0" -> "lemma"
                    else -> null
                } ?: continue
            parts.add("$label $value")
        }
        return parts.joinToString(" · ")
    }
}
