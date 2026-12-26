package com.linleon.reader.model

/** Surface material finish used when rendering generated hardcover book covers. */
enum class BookCoverMaterial {
    BOOK_CLOTH,
    BINDERY_WEAVE,
    MATTE_BOARD,
}

/** Per-book rule controlling whether embedded artwork or a generated hardcover cover is shown. */
enum class BookCoverRenderMode {
    AUTO,
    GENERATED,
    ARTWORK,
}

/** Per-book cover appearance preferences persisted in [ReaderSettings.bookCoverStyles]. */
data class BookCoverStyle(
    val renderMode: BookCoverRenderMode = BookCoverRenderMode.AUTO,
    val material: BookCoverMaterial = BookCoverMaterial.BOOK_CLOTH,
    val colorHex: String? = null,
    val textColorHex: String? = null,
) {
    val sanitizedColorHex: String?
        get() = sanitizeHex(colorHex)

    val sanitizedTextColorHex: String?
        get() = sanitizeHex(textColorHex)

    val isDefault: Boolean
        get() =
            renderMode == BookCoverRenderMode.AUTO &&
                material == BookCoverMaterial.BOOK_CLOTH &&
                sanitizedColorHex == null &&
                sanitizedTextColorHex == null

    private fun sanitizeHex(rawValue: String?): String? =
        rawValue
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                val normalized = if (raw.trim().startsWith("#")) raw.trim() else "#${raw.trim()}"
                if (ReaderSettings.isValidHexColor(normalized)) normalized.uppercase() else null
            }
}

/** Curated literary cloth color swatches and WCAG luminance-based contrast ink selection. */
object BookCoverColorPresets {
    private const val HEX_RADIX = 16
    private const val CHANNEL_MAX = 255.0
    private const val SRGB_THRESHOLD = 0.03928
    private const val SRGB_LINEAR_DIV = 12.92
    private const val SRGB_OFFSET = 0.055
    private const val SRGB_SCALE = 1.055
    private const val SRGB_GAMMA = 2.4
    private const val LUMA_RED = 0.2126
    private const val LUMA_GREEN = 0.7152
    private const val LUMA_BLUE = 0.0722
    private const val LIGHT_INK_THRESHOLD = 0.36
    const val LIGHT_INK_HEX = "#EEE7D7"
    const val DARK_INK_HEX = "#2B2622"

    val swatches: List<String> =
        listOf(
            "#354552",
            "#53645F",
            "#6E3B3B",
            "#8C7248",
            "#2A3B52",
            "#3C3A37",
            "#4F3D4B",
            "#2E4A3E",
            "#9A5542",
            "#20272E",
            "#B8AD9E",
            "#DCCFBE",
        )

    val textSwatches: List<String> =
        listOf(
            "#EEE7D7",
            "#FFFFFF",
            "#E6D2A2",
            "#D4B475",
            "#2B2622",
            "#1A1816",
            "#4A3F35",
            "#2F3E46",
        )

    fun relativeLuminance(hex: String): Double {
        val clean = hex.trim().removePrefix("#")
        val value = clean.toLongOrNull(HEX_RADIX) ?: 0L
        val r = ((value shr 16) and 0xFF) / CHANNEL_MAX
        val g = ((value shr 8) and 0xFF) / CHANNEL_MAX
        val b = (value and 0xFF) / CHANNEL_MAX

        fun linear(c: Double): Double =
            if (c <= SRGB_THRESHOLD) c / SRGB_LINEAR_DIV else Math.pow((c + SRGB_OFFSET) / SRGB_SCALE, SRGB_GAMMA)
        return LUMA_RED * linear(r) + LUMA_GREEN * linear(g) + LUMA_BLUE * linear(b)
    }

    fun contrastInkHex(bgHex: String): String {
        val isDark = relativeLuminance(bgHex) < LIGHT_INK_THRESHOLD
        return if (isDark) LIGHT_INK_HEX else DARK_INK_HEX
    }
}

/** Deterministic string codec for storing `Map<String, BookCoverStyle>` without a DB migration. */
object BookCoverStyleCodec {
    private const val ENTRY_SEPARATOR = ";"
    private const val KEY_VALUE_SEPARATOR = "="
    private const val FIELD_SEPARATOR = "|"

    fun encodeStyle(style: BookCoverStyle): String =
        listOfNotNull(
            style.renderMode.name,
            style.material.name,
            style.sanitizedColorHex.orEmpty(),
            style.sanitizedTextColorHex,
        ).joinToString(FIELD_SEPARATOR)

    fun decodeStyle(raw: String): BookCoverStyle? {
        val parts = raw.split(FIELD_SEPARATOR)
        if (parts.isEmpty()) return null
        val renderMode =
            parts
                .getOrNull(0)
                ?.takeIf { it.isNotBlank() }
                ?.let { name -> runCatching { BookCoverRenderMode.valueOf(name) }.getOrNull() }
                ?: BookCoverRenderMode.AUTO
        val material =
            parts
                .getOrNull(1)
                ?.takeIf { it.isNotBlank() }
                ?.let { name -> runCatching { BookCoverMaterial.valueOf(name) }.getOrNull() }
                ?: BookCoverMaterial.BOOK_CLOTH
        val colorHex =
            parts
                .getOrNull(2)
                ?.takeIf { it.isNotBlank() && ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
        val textColorHex =
            parts
                .getOrNull(3)
                ?.takeIf { it.isNotBlank() && ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
        return BookCoverStyle(
            renderMode = renderMode,
            material = material,
            colorHex = colorHex,
            textColorHex = textColorHex,
        )
    }

    fun encodeMap(styles: Map<String, BookCoverStyle>): String =
        styles.entries
            .filter { (id, style) -> id.isNotBlank() && !style.isDefault }
            .sortedBy { it.key }
            .joinToString(ENTRY_SEPARATOR) { (id, style) ->
                "$id$KEY_VALUE_SEPARATOR${encodeStyle(style)}"
            }

    fun decodeMap(raw: String?): Map<String, BookCoverStyle> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, BookCoverStyle>()
        for (entry in raw.split(ENTRY_SEPARATOR)) {
            val sep = entry.indexOf(KEY_VALUE_SEPARATOR)
            if (sep <= 0) continue
            val bookId = entry.substring(0, sep).trim()
            val encoded = entry.substring(sep + 1).trim()
            if (bookId.isEmpty() || encoded.isEmpty()) continue
            val style = decodeStyle(encoded) ?: continue
            if (!style.isDefault) {
                result[bookId] = style
            }
        }
        return result
    }
}
