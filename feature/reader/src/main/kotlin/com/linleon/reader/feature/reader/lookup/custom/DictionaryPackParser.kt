package com.linleon.reader.feature.reader.lookup.custom

import com.linleon.reader.model.DictionaryEntry
import com.linleon.reader.model.DictionaryPack
import com.linleon.reader.model.DictionaryVisual
import com.linleon.reader.model.GoBoardEngine
import com.linleon.reader.model.GoMarker
import com.linleon.reader.model.GoMarkerType
import com.linleon.reader.model.GoPoint
import com.linleon.reader.model.GoStep
import com.linleon.reader.model.LocalizedDictText
import com.linleon.reader.model.StoneColor
import com.linleon.reader.model.SvgAnimationFrame
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Parses versioned custom dictionary packs from either plain `.json` or gzip-compressed `.json.gz`.
 * Automatically detects GZIP streams using the standard `0x1F 0x8B` magic header.
 */
object DictionaryPackParser {
    private const val GZIP_MAGIC_0 = 0x1F
    private const val GZIP_MAGIC_1 = 0x8B
    private const val MAGIC_HEADER_BYTES = 2
    private const val MIN_BOARD_SIZE = 3
    private const val MAX_BOARD_SIZE = 19
    private const val DEFAULT_SVG_DIMENSION = 240
    private const val READ_BUFFER_BYTES = 8 * 1024
    const val DEFAULT_MAX_DECOMPRESSED_BYTES = 4 * 1024 * 1024

    /** Reads, transparently decompresses if gzipped, and parses a [DictionaryPack]. */
    fun parseStream(input: InputStream): DictionaryPack = parseStream(input, DEFAULT_MAX_DECOMPRESSED_BYTES)

    /** Reads up to [maxDecompressedBytes] UTF-8 bytes, decompressing if gzipped, and parses a [DictionaryPack]. */
    fun parseStream(
        input: InputStream,
        maxDecompressedBytes: Int,
    ): DictionaryPack {
        require(maxDecompressedBytes > 0) { "maxDecompressedBytes must be positive" }
        val buffered = BufferedInputStream(input)
        buffered.mark(MAGIC_HEADER_BYTES)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val isGzip = b0 == GZIP_MAGIC_0 && b1 == GZIP_MAGIC_1
        val text =
            (if (isGzip) GZIPInputStream(buffered) else buffered).use { stream ->
                readUtf8Bounded(stream, maxDecompressedBytes)
            }
        return parseJson(text)
    }

    private fun readUtf8Bounded(
        input: InputStream,
        maxBytes: Int,
    ): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0
        while (true) {
            val remaining = maxBytes - total
            val toRead = minOf(buffer.size, remaining + 1)
            val count = input.read(buffer, 0, toRead)
            if (count == -1) break
            total += count
            require(total <= maxBytes) {
                "Dictionary pack exceeds maximum decompressed size of $maxBytes bytes"
            }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    /** Parses a UTF-8 JSON dictionary pack string into a validated [DictionaryPack]. */
    fun parseJson(jsonText: String): DictionaryPack {
        val root = JSONObject(jsonText)
        val schemaVersion = root.optInt("schemaVersion", -1)
        require(schemaVersion == DictionaryPack.SUPPORTED_SCHEMA_VERSION) {
            "Unsupported dictionary schemaVersion: $schemaVersion"
        }
        val packId = root.getString("packId").trim()
        require(packId.isNotEmpty()) { "Dictionary packId must not be blank" }
        val name = parseLocalizedText(root.getJSONObject("name"))
        val domain = root.optString("domain", "general").trim()
        val priority = root.optInt("priority", 0)
        val categories = parseCategories(root.optJSONObject("categories"))
        val entriesArray = root.optJSONArray("entries") ?: JSONArray()
        val entries =
            List(entriesArray.length()) { idx ->
                parseEntry(packId, entriesArray.getJSONObject(idx))
            }
        return DictionaryPack(
            schemaVersion = schemaVersion,
            packId = packId,
            name = name,
            domain = domain,
            entries = entries,
            priority = priority,
            categories = categories,
        )
    }

    private fun parseCategories(obj: JSONObject?): Map<String, LocalizedDictText> {
        if (obj == null) return emptyMap()
        val result = LinkedHashMap<String, LocalizedDictText>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optJSONObject(key)
            if (value != null) {
                result[key] = parseLocalizedText(value)
            }
        }
        return result
    }

    private fun parseEntry(
        packId: String,
        obj: JSONObject,
    ): DictionaryEntry {
        val id = obj.getString("id").trim()
        require(id.isNotEmpty()) { "Entry id must not be blank in pack $packId" }
        val aliasesArr = obj.optJSONArray("aliases") ?: JSONArray()
        val aliases = List(aliasesArr.length()) { idx -> aliasesArr.getString(idx) }
        val visualObj = obj.optJSONObject("visual")
        val visual =
            if (visualObj == null) {
                DictionaryVisual.None
            } else {
                parseVisual(id, visualObj)
            }
        return DictionaryEntry(
            id = id,
            packId = packId,
            title = parseLocalizedText(obj.getJSONObject("title")),
            reading = obj.optString("reading", ""),
            category = obj.optString("category", ""),
            aliases = aliases,
            summary = parseLocalizedText(obj.getJSONObject("summary")),
            visual = visual,
        )
    }

    private fun parseVisual(
        entryId: String,
        obj: JSONObject,
    ): DictionaryVisual =
        when (val type = obj.optString("type", "none").trim().lowercase()) {
            "none" -> DictionaryVisual.None
            "go_board" -> parseGoBoard(entryId, obj)
            "svg_frames" -> parseSvgFrames(entryId, obj)
            else -> throw IllegalArgumentException("Unknown visual type '$type' in entry $entryId")
        }

    private fun parseGoBoard(
        entryId: String,
        obj: JSONObject,
    ): DictionaryVisual.GoBoard {
        val boardSize = obj.getInt("boardSize")
        require(boardSize in MIN_BOARD_SIZE..MAX_BOARD_SIZE) {
            "$entryId: invalid boardSize $boardSize"
        }
        val initialBlack = parsePoints(obj.optJSONArray("initialBlack"))
        val initialWhite = parsePoints(obj.optJSONArray("initialWhite"))
        val initialMarkers = parseMarkers(obj.optJSONArray("initialMarkers"))
        val initialNote = parseLocalizedText(obj.getJSONObject("initialNote"))
        val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
        val steps =
            List(stepsArr.length()) { idx ->
                val stepObj = stepsArr.getJSONObject(idx)
                val color = parseStoneColor(stepObj.getString("color"))
                val point = GoPoint(stepObj.getInt("x"), stepObj.getInt("y"))
                val note = parseLocalizedText(stepObj.getJSONObject("note"))
                val markers = parseMarkers(stepObj.optJSONArray("markers"))
                GoStep(color = color, point = point, note = note, markers = markers)
            }
        val visual =
            DictionaryVisual.GoBoard(
                boardSize = boardSize,
                initialBlack = initialBlack,
                initialWhite = initialWhite,
                initialNote = initialNote,
                initialMarkers = initialMarkers,
                steps = steps,
            )
        // Validate legality eagerly when loading a pack so bad data fails fast instead of crashing UI.
        GoBoardEngine.simulate(entryId, visual)
        return visual
    }

    private fun parseSvgFrames(
        entryId: String,
        obj: JSONObject,
    ): DictionaryVisual.SvgFrames {
        val width = obj.optInt("width", DEFAULT_SVG_DIMENSION)
        val height = obj.optInt("height", DEFAULT_SVG_DIMENSION)
        val framesArr = obj.optJSONArray("frames") ?: JSONArray()
        require(framesArr.length() > 0) { "$entryId: svg_frames must contain at least one frame" }
        val frames =
            List(framesArr.length()) { idx ->
                val frameObj = framesArr.getJSONObject(idx)
                val noteObj = frameObj.optJSONObject("note")
                SvgAnimationFrame(
                    svg = frameObj.getString("svg"),
                    durationMs = frameObj.optInt("durationMs", SvgAnimationFrame.DEFAULT_FRAME_DURATION_MS),
                    note = noteObj?.let(::parseLocalizedText),
                )
            }
        return DictionaryVisual.SvgFrames(width = width, height = height, frames = frames)
    }

    private fun parsePoints(array: JSONArray?): List<GoPoint> {
        if (array == null) return emptyList()
        return List(array.length()) { idx ->
            val pair = array.getJSONArray(idx)
            GoPoint(pair.getInt(0), pair.getInt(1))
        }
    }

    private fun parseMarkers(array: JSONArray?): List<GoMarker> {
        if (array == null) return emptyList()
        return List(array.length()) { idx ->
            val obj = array.getJSONObject(idx)
            val markerType =
                when (val raw = obj.getString("type").trim().lowercase()) {
                    "liberty" -> GoMarkerType.LIBERTY
                    "danger" -> GoMarkerType.DANGER
                    "forbidden_ko" -> GoMarkerType.FORBIDDEN_KO
                    "triangle" -> GoMarkerType.TRIANGLE
                    "circle" -> GoMarkerType.CIRCLE
                    else -> throw IllegalArgumentException("Unknown Go marker type '$raw'")
                }
            GoMarker(point = GoPoint(obj.getInt("x"), obj.getInt("y")), type = markerType)
        }
    }

    private fun parseStoneColor(raw: String): StoneColor =
        when (raw.trim().uppercase()) {
            "B", "BLACK" -> StoneColor.BLACK
            "W", "WHITE" -> StoneColor.WHITE
            else -> throw IllegalArgumentException("Unknown stone color '$raw'")
        }

    private fun parseLocalizedText(obj: JSONObject): LocalizedDictText {
        val en = obj.getString("en")
        val zh = obj.optString("zh", en)
        val ja = obj.optString("ja", en)
        val extra = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key != "en" && key != "zh" && key != "ja") {
                extra[key.lowercase()] = obj.getString(key)
            }
        }
        return LocalizedDictText(en = en, zh = zh, ja = ja, extra = extra)
    }
}
