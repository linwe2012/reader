package com.linleon.reader.model

/** Reading layout mode for reflowable and fixed-layout publications. */
enum class ReadingMode {
    PAGINATED_HORIZONTAL,
    CONTINUOUS_VERTICAL,
}

/** Page turn transition style in horizontal paginated reading mode. */
enum class PageTurnStyle {
    PHYSICAL_CURL,
    RIDGE_PUSH,
    PALM_PUSH,
    BURN_THROUGH,
    FLUID_INK_WASH,
    SLIDE,
    NONE,
    SAND_GARDEN,
    TEAR_STRIP,
    ;

    val isProcedural: Boolean
        get() =
            when (this) {
                PHYSICAL_CURL,
                RIDGE_PUSH,
                PALM_PUSH,
                BURN_THROUGH,
                FLUID_INK_WASH,
                SAND_GARDEN,
                TEAR_STRIP,
                -> true
                SLIDE, NONE -> false
            }
}

/** Tap regions for reader navigation and overlay toggling. */
enum class TapZone {
    PREVIOUS,
    CENTER_OVERLAY,
    NEXT,
}

/** Table of contents entry exposed to the reader navigation drawer. */
data class TocItem(
    val href: String,
    val title: String,
    val level: Int = 0,
)

/** Pure-Kotlin Readium-compatible locator model. */
data class LocatorData(
    val href: String,
    val type: String = BookFormat.EPUB.mimeType,
    val title: String? = null,
    val progression: Double? = null,
    val totalProgression: Double? = null,
    val position: Int? = null,
    val highlightText: String? = null,
    val textBefore: String? = null,
    val textAfter: String? = null,
    val rawJson: String? = null,
    val chapterIndex: Int? = null,
    val blockId: String? = null,
    val blockIndex: Int? = null,
    val utf16Offset: Int? = null,
    val anchorVersion: Int? = null,
) {
    fun toJson(): String = rawJson?.takeIf { it.isNotBlank() } ?: LocatorCodec.encode(this)

    /** True when this locator carries a durable IR source-block address. */
    val hasDurableAnchor: Boolean
        get() =
            chapterIndex != null &&
                chapterIndex >= 0 &&
                (!blockId.isNullOrBlank() || (blockIndex != null && blockIndex >= 0))

    companion object {
        const val CURRENT_ANCHOR_VERSION = 1
    }
}

/** Saved bookmark anchored to a Readium locator JSON payload. */
data class Bookmark(
    val id: String,
    val bookId: BookId,
    val locatorJson: String,
    val chapterTitle: String = "",
    val excerpt: String = "",
    val progression: Double = 0.0,
    val createdAtEpochMs: Long = 0L,
)

/** Latest reading position persisted for a book. */
data class ReadingProgress(
    val bookId: BookId,
    val locatorJson: String,
    val progression: Double = 0.0,
    val updatedAtEpochMs: Long = 0L,
)

/** Tap-zone boundary resolver shared across UI and unit tests. */
object TapZoneResolver {
    private const val LEFT_THRESHOLD = 0.30f
    private const val RIGHT_THRESHOLD = 0.70f

    fun resolve(
        normalizedX: Float,
        rtl: Boolean = false,
    ): TapZone {
        val clamped = normalizedX.coerceIn(0f, 1f)
        val raw =
            when {
                clamped < LEFT_THRESHOLD -> TapZone.PREVIOUS
                clamped > RIGHT_THRESHOLD -> TapZone.NEXT
                else -> TapZone.CENTER_OVERLAY
            }
        if (!rtl || raw == TapZone.CENTER_OVERLAY) return raw
        return if (raw == TapZone.PREVIOUS) TapZone.NEXT else TapZone.PREVIOUS
    }
}

/** Zero-dependency deterministic JSON codec for Readium Locator payloads. */
object LocatorCodec {
    private val hrefRegex = Regex("\"href\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val typeRegex = Regex("\"type\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val titleRegex = Regex("\"title\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private const val JSON_NUMBER = """(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)"""
    private val progressionRegex = Regex("\"progression\"\\s*:\\s*$JSON_NUMBER")
    private val totalProgressionRegex = Regex("\"totalProgression\"\\s*:\\s*$JSON_NUMBER")
    private val positionRegex = Regex("\"position\"\\s*:\\s*(\\d+)")
    private val chapterIndexRegex = Regex("\"chapterIndex\"\\s*:\\s*(\\d+)")
    private val blockIdRegex = Regex("\"blockId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val blockIndexRegex = Regex("\"blockIndex\"\\s*:\\s*(\\d+)")
    private val utf16OffsetRegex = Regex("\"utf16Offset\"\\s*:\\s*(\\d+)")
    private val anchorVersionRegex = Regex("\"anchorVersion\"\\s*:\\s*(\\d+)")
    private val highlightRegex = Regex("\"highlight\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val beforeRegex = Regex("\"before\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val afterRegex = Regex("\"after\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val locationsKeyRegex = Regex("\"locations\"\\s*:\\s*\\{")

    fun encode(locator: LocatorData): String {
        val fields = mutableListOf<String>()
        fields += "\"href\":\"${escapeJson(locator.href)}\""
        fields += "\"type\":\"${escapeJson(locator.type)}\""
        locator.title?.let { fields += "\"title\":\"${escapeJson(it)}\"" }

        val locFields = mutableListOf<String>()
        locator.progression?.let { locFields += "\"progression\":$it" }
        locator.totalProgression?.let { locFields += "\"totalProgression\":$it" }
        locator.position?.let { locFields += "\"position\":$it" }
        locator.chapterIndex?.let { locFields += "\"chapterIndex\":$it" }
        locator.blockId?.takeIf { it.isNotBlank() }?.let { locFields += "\"blockId\":\"${escapeJson(it)}\"" }
        locator.blockIndex?.let { locFields += "\"blockIndex\":$it" }
        locator.utf16Offset?.let { locFields += "\"utf16Offset\":$it" }
        locator.anchorVersion?.let { locFields += "\"anchorVersion\":$it" }
        if (locFields.isNotEmpty()) {
            fields += "\"locations\":{${locFields.joinToString(",")}}"
        }

        val textFields = mutableListOf<String>()
        locator.highlightText?.let { textFields += "\"highlight\":\"${escapeJson(it)}\"" }
        locator.textBefore?.let { textFields += "\"before\":\"${escapeJson(it)}\"" }
        locator.textAfter?.let { textFields += "\"after\":\"${escapeJson(it)}\"" }
        if (textFields.isNotEmpty()) {
            fields += "\"text\":{${textFields.joinToString(",")}}"
        }

        return "{${fields.joinToString(",")}}"
    }

    fun decode(json: String): LocatorData? {
        val href =
            hrefRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson) ?: return null
        val type =
            typeRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson) ?: BookFormat.EPUB.mimeType
        val title =
            titleRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson)
        val locationsJson = extractLocationsObject(json) ?: json
        val progression =
            progressionRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
        val totalProgression =
            totalProgressionRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
        val position =
            positionRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        val chapterIndex =
            chapterIndexRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        val blockId =
            blockIdRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson)
                ?.takeIf { it.isNotBlank() }
        val blockIndex =
            blockIndexRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        val utf16Offset =
            utf16OffsetRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        val anchorVersion =
            anchorVersionRegex
                .find(locationsJson)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        val highlight =
            highlightRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson)
        val before =
            beforeRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson)
        val after =
            afterRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeJson)
        return LocatorData(
            href = href,
            type = type,
            title = title,
            progression = progression,
            totalProgression = totalProgression,
            position = position,
            highlightText = highlight,
            textBefore = before,
            textAfter = after,
            rawJson = json,
            chapterIndex = chapterIndex,
            blockId = blockId,
            blockIndex = blockIndex,
            utf16Offset = utf16Offset,
            anchorVersion = anchorVersion,
        )
    }

    private fun extractLocationsObject(json: String): String? {
        var searchFrom = 0
        while (searchFrom < json.length) {
            val match = locationsKeyRegex.find(json, searchFrom) ?: return null
            val openBraceIdx = match.range.last
            if (!isInsideJsonString(json, match.range.first)) {
                var depth = 0
                var inString = false
                var escaped = false
                for (i in openBraceIdx until json.length) {
                    val ch = json[i]
                    if (inString) {
                        if (escaped) {
                            escaped = false
                        } else if (ch == '\\') {
                            escaped = true
                        } else if (ch == '"') {
                            inString = false
                        }
                    } else {
                        when (ch) {
                            '"' -> inString = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    return json.substring(openBraceIdx, i + 1)
                                }
                            }
                        }
                    }
                }
                return null
            }
            searchFrom = openBraceIdx + 1
        }
        return null
    }

    private fun isInsideJsonString(
        json: String,
        targetIndex: Int,
    ): Boolean {
        var inString = false
        var escaped = false
        for (i in 0 until targetIndex) {
            val ch = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else if (ch == '"') {
                inString = true
            }
        }
        return inString
    }

    internal fun escapeJson(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

    internal fun unescapeJson(value: String): String =
        buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val ch = value[i]
                if (ch == '\\' && i + 1 < value.length) {
                    when (value[i + 1]) {
                        '\\' -> append('\\')
                        '"' -> append('"')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        't' -> append('\t')
                        else -> append(value[i + 1])
                    }
                    i += 2
                } else {
                    append(ch)
                    i += 1
                }
            }
        }
}
