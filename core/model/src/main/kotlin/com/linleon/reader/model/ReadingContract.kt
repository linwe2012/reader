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
) {
    fun toJson(): String = rawJson?.takeIf { it.isNotBlank() } ?: LocatorCodec.encode(this)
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
    private val highlightRegex = Regex("\"highlight\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val beforeRegex = Regex("\"before\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val afterRegex = Regex("\"after\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")

    fun encode(locator: LocatorData): String {
        val fields = mutableListOf<String>()
        fields += "\"href\":\"${escapeJson(locator.href)}\""
        fields += "\"type\":\"${escapeJson(locator.type)}\""
        locator.title?.let { fields += "\"title\":\"${escapeJson(it)}\"" }

        val locFields = mutableListOf<String>()
        locator.progression?.let { locFields += "\"progression\":$it" }
        locator.totalProgression?.let { locFields += "\"totalProgression\":$it" }
        locator.position?.let { locFields += "\"position\":$it" }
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
        val progression =
            progressionRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
        val totalProgression =
            totalProgressionRegex
                .find(json)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
        val position =
            positionRegex
                .find(json)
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
        )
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
