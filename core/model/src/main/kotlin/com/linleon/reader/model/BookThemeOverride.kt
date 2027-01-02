package com.linleon.reader.model

/**
 * Per-book theme override stored in [ReaderSettings.bookThemeOverrides].
 *
 * When present for a book ID, these color scheme, OLED Black, and paper texture
 * settings take precedence over the global default theme while continuing to
 * inherit the global Light/Dark/System mode ([ReaderSettings.readerThemeMode]
 * and [ReaderSettings.followSystemTheme]).
 */
data class BookThemeOverride(
    val themePreset: ReaderThemePreset = ReaderThemePreset.LIGHT,
    val customBackgroundHex: String = "#FFFFFF",
    val customTextHex: String = "#1A1A1A",
    val lightBackgroundHex: String? = null,
    val lightTextHex: String? = null,
    val darkBackgroundHex: String? = null,
    val darkTextHex: String? = null,
    val accentColorHex: String? = null,
    val activeCustomPresetId: String? = null,
    val oledPureBlack: Boolean = false,
    val backgroundTexture: BackgroundTexture = BackgroundTexture.NONE,
    val backgroundTextureIntensity: Float = ReaderSettings.DEFAULT_TEXTURE_INTENSITY,
    val backgroundTextureScale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
    val scrollBackgroundTextureWithText: Boolean = false,
    val activeCustomTextureId: String? = null,
) {
    companion object {
        fun fromSettings(settings: ReaderSettings): BookThemeOverride =
            BookThemeOverride(
                themePreset = settings.themePreset,
                customBackgroundHex = settings.customBackgroundHex,
                customTextHex = settings.customTextHex,
                lightBackgroundHex = settings.lightBackgroundHex,
                lightTextHex = settings.lightTextHex,
                darkBackgroundHex = settings.darkBackgroundHex,
                darkTextHex = settings.darkTextHex,
                accentColorHex = settings.accentColorHex,
                activeCustomPresetId = settings.activeCustomPresetId,
                oledPureBlack = settings.oledPureBlack,
                backgroundTexture = settings.backgroundTexture,
                backgroundTextureIntensity = settings.backgroundTextureIntensity,
                backgroundTextureScale = settings.backgroundTextureScale,
                scrollBackgroundTextureWithText = settings.scrollBackgroundTextureWithText,
                activeCustomTextureId = settings.activeCustomTextureId,
            )
    }
}

/**
 * Pure-Kotlin line-based serializer for [ReaderSettings.bookThemeOverrides].
 *
 * Each entry is encoded on one line as 15 tab-separated escaped fields:
 * `bookId\tthemePreset\tcustomBg\tcustomText\tlightBg\tlightText\tdarkBg\tdarkText\taccent\tactivePresetId\toled\ttexture\ttextureIntensity\tscrollTexture\tactiveTextureId`
 */
object BookThemeOverrideCodec {
    private const val FIELD_COUNT = 15
    private const val IDX_BOOK_ID = 0
    private const val IDX_THEME_PRESET = 1
    private const val IDX_CUSTOM_BG = 2
    private const val IDX_CUSTOM_TEXT = 3
    private const val IDX_LIGHT_BG = 4
    private const val IDX_LIGHT_TEXT = 5
    private const val IDX_DARK_BG = 6
    private const val IDX_DARK_TEXT = 7
    private const val IDX_ACCENT = 8
    private const val IDX_ACTIVE_PRESET_ID = 9
    private const val IDX_OLED = 10
    private const val IDX_TEXTURE = 11
    private const val IDX_TEXTURE_INTENSITY = 12
    private const val IDX_SCROLL_TEXTURE = 13
    private const val IDX_ACTIVE_TEXTURE_ID = 14
    private const val IDX_TEXTURE_SCALE = 15

    fun encodeMap(overrides: Map<String, BookThemeOverride>): String {
        if (overrides.isEmpty()) return ""
        return overrides.entries
            .filter { it.key.isNotBlank() }
            .joinToString("\n") { (bookId, override) ->
                listOf(
                    escape(bookId),
                    override.themePreset.name,
                    escape(override.customBackgroundHex),
                    escape(override.customTextHex),
                    escapeNullable(override.lightBackgroundHex),
                    escapeNullable(override.lightTextHex),
                    escapeNullable(override.darkBackgroundHex),
                    escapeNullable(override.darkTextHex),
                    escapeNullable(override.accentColorHex),
                    escapeNullable(override.activeCustomPresetId),
                    override.oledPureBlack.toString(),
                    override.backgroundTexture.name,
                    override.backgroundTextureIntensity
                        .coerceIn(
                            ReaderSettings.MIN_TEXTURE_INTENSITY,
                            ReaderSettings.MAX_TEXTURE_INTENSITY,
                        ).toString(),
                    override.scrollBackgroundTextureWithText.toString(),
                    escapeNullable(override.activeCustomTextureId),
                    override.backgroundTextureScale
                        .takeIf { it.isFinite() }
                        ?.coerceIn(
                            ReaderSettings.MIN_TEXTURE_SCALE,
                            ReaderSettings.MAX_TEXTURE_SCALE,
                        )?.toString() ?: ReaderSettings.DEFAULT_TEXTURE_SCALE.toString(),
                ).joinToString("\t")
            }
    }

    fun decodeMap(raw: String?): Map<String, BookThemeOverride> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, BookThemeOverride>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val parsed = decodeLine(line) ?: return@forEach
            result[parsed.first] = parsed.second
        }
        return result
    }

    private fun decodeLine(line: String): Pair<String, BookThemeOverride>? {
        val parts = line.split('\t')
        if (parts.size < FIELD_COUNT) return null
        val bookId = unescape(parts[IDX_BOOK_ID]).trim()
        if (bookId.isEmpty()) return null
        val preset =
            runCatching { ReaderThemePreset.valueOf(parts[IDX_THEME_PRESET]) }
                .getOrNull() ?: return null
        val texture =
            runCatching { BackgroundTexture.valueOf(parts[IDX_TEXTURE]) }
                .getOrDefault(BackgroundTexture.NONE)
        val intensity =
            parts[IDX_TEXTURE_INTENSITY]
                .toFloatOrNull()
                ?.coerceIn(
                    ReaderSettings.MIN_TEXTURE_INTENSITY,
                    ReaderSettings.MAX_TEXTURE_INTENSITY,
                ) ?: ReaderSettings.DEFAULT_TEXTURE_INTENSITY
        val textureScale =
            parts
                .getOrNull(IDX_TEXTURE_SCALE)
                ?.toFloatOrNull()
                ?.takeIf { it.isFinite() }
                ?.coerceIn(
                    ReaderSettings.MIN_TEXTURE_SCALE,
                    ReaderSettings.MAX_TEXTURE_SCALE,
                ) ?: ReaderSettings.DEFAULT_TEXTURE_SCALE
        val customBg = ReaderSettings.normalizeHexColor(unescape(parts[IDX_CUSTOM_BG]), "#FFFFFF")
        val customText = ReaderSettings.normalizeHexColor(unescape(parts[IDX_CUSTOM_TEXT]), "#1A1A1A")
        val override =
            BookThemeOverride(
                themePreset = preset,
                customBackgroundHex = customBg,
                customTextHex = customText,
                lightBackgroundHex = decodeOptionalHex(parts[IDX_LIGHT_BG]),
                lightTextHex = decodeOptionalHex(parts[IDX_LIGHT_TEXT]),
                darkBackgroundHex = decodeOptionalHex(parts[IDX_DARK_BG]),
                darkTextHex = decodeOptionalHex(parts[IDX_DARK_TEXT]),
                accentColorHex = decodeOptionalHex(parts[IDX_ACCENT]),
                activeCustomPresetId = unescapeNullable(parts[IDX_ACTIVE_PRESET_ID]),
                oledPureBlack = parts[IDX_OLED].toBooleanStrictOrNull() ?: false,
                backgroundTexture = texture,
                backgroundTextureIntensity = intensity,
                backgroundTextureScale = textureScale,
                scrollBackgroundTextureWithText = parts[IDX_SCROLL_TEXTURE].toBooleanStrictOrNull() ?: false,
                activeCustomTextureId = unescapeNullable(parts[IDX_ACTIVE_TEXTURE_ID]),
            )
        return bookId to override
    }

    private fun decodeOptionalHex(raw: String): String? {
        val value = unescapeNullable(raw) ?: return null
        return value.takeIf { ReaderSettings.isValidHexColor(it) }?.uppercase()
    }

    private fun escapeNullable(value: String?): String = if (value == null) "" else escape(value)

    private fun unescapeNullable(value: String): String? = if (value.isEmpty()) null else unescape(value).takeIf { it.isNotEmpty() }

    private fun escape(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }

    private fun unescape(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    else -> out.append(value[i + 1])
                }
                i += 2
            } else {
                out.append(ch)
                i += 1
            }
        }
        return out.toString()
    }
}
