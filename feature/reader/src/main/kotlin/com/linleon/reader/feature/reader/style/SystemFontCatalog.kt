package com.linleon.reader.feature.reader.style

import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import com.linleon.reader.model.CustomFont
import java.io.File

/** Entry representing a device-provided or built-in logical font family available to Reader. */
data class AvailableFontFamily(
    val id: String,
    val displayName: String,
    val isCustom: Boolean = false,
    val isSystemDiscovered: Boolean = false,
    val customFontId: String? = null,
    val available: Boolean = true,
)

/**
 * Discovers font families available on the device without hardcoding machine paths.
 * Falls back cleanly to standard serif/sans/monospace families when a font is missing.
 */
object SystemFontCatalog {
    val builtInFamilies: List<String> =
        listOf(
            "System Serif",
            "System Sans",
            "Literata",
            "Monospace",
        )

    private val cachedSystemFamilies: List<String> by lazy { discoverDeviceFonts() }

    fun listAvailableFonts(customFonts: List<CustomFont>): List<AvailableFontFamily> {
        val result = mutableListOf<AvailableFontFamily>()
        val seen = mutableSetOf<String>()

        for (font in customFonts) {
            val fileExists = resolveFontFileExists(font.filePath)
            if (seen.add("custom:${font.id}")) {
                result +=
                    AvailableFontFamily(
                        id = "custom:${font.id}",
                        displayName = font.displayName,
                        isCustom = true,
                        customFontId = font.id,
                        available = fileExists,
                    )
            }
        }

        for (name in builtInFamilies) {
            if (seen.add(name.lowercase())) {
                result += AvailableFontFamily(id = name, displayName = name, isSystemDiscovered = false)
            }
        }

        for (name in cachedSystemFamilies) {
            if (seen.add(name.lowercase())) {
                result += AvailableFontFamily(id = name, displayName = name, isSystemDiscovered = true)
            }
        }
        return result
    }

    fun filterFonts(
        fonts: List<AvailableFontFamily>,
        query: String,
    ): List<AvailableFontFamily> {
        val needle = query.trim()
        if (needle.isEmpty()) return fonts
        return fonts.filter { it.displayName.contains(needle, ignoreCase = true) }
    }

    /** Resolves an Android [Typeface] matching [resolveComposeFontFamily] for direct Canvas/display-list rendering. */
    fun resolveTypeface(
        familyName: String,
        customFont: CustomFont? = null,
        style: Int = Typeface.NORMAL,
    ): Typeface {
        if (customFont != null) {
            val loaded =
                runCatching {
                    val file = toFile(customFont.filePath)
                    if (file.exists() && file.isFile) {
                        val base = Typeface.createFromFile(file)
                        if (style != Typeface.NORMAL) Typeface.create(base, style) else base
                    } else {
                        null
                    }
                }.getOrNull()
            if (loaded != null) return loaded
        }
        val base =
            when (familyName.lowercase()) {
                "system serif", "literata", "serif" -> Typeface.SERIF
                "system sans", "sans-serif", "sans" -> Typeface.SANS_SERIF
                "monospace", "mono" -> Typeface.MONOSPACE
                else -> runCatching { Typeface.create(familyName, style) }.getOrNull() ?: Typeface.SERIF
            }
        return if (base === Typeface.SERIF || base === Typeface.SANS_SERIF || base === Typeface.MONOSPACE) {
            Typeface.create(base, style)
        } else {
            base
        }
    }

    /** Resolves a Compose [FontFamily] for previews and native TXT/Markdown rendering with safe fallback. */
    fun resolveComposeFontFamily(
        familyName: String,
        customFont: CustomFont? = null,
    ): FontFamily {
        if (customFont != null) {
            val loaded =
                runCatching {
                    val file = toFile(customFont.filePath)
                    if (file.exists() && file.isFile) {
                        FontFamily(Typeface.createFromFile(file))
                    } else {
                        null
                    }
                }.getOrNull()
            if (loaded != null) return loaded
        }
        return when (familyName.lowercase()) {
            "system serif", "literata", "serif" -> FontFamily.Serif
            "system sans", "sans-serif", "sans" -> FontFamily.SansSerif
            "monospace", "mono" -> FontFamily.Monospace
            else -> {
                val systemTypeface = runCatching { Typeface.create(familyName, Typeface.NORMAL) }.getOrNull()
                if (systemTypeface != null) FontFamily(systemTypeface) else FontFamily.Serif
            }
        }
    }

    /** CSS generic fallback matching the requested family name. */
    fun cssFallbackGeneric(familyName: String): String =
        when {
            familyName.contains("mono", ignoreCase = true) ||
                familyName.contains("code", ignoreCase = true) ||
                familyName.contains("courier", ignoreCase = true) -> "monospace"
            familyName.contains("sans", ignoreCase = true) ||
                familyName.contains("roboto", ignoreCase = true) ||
                familyName.contains("inter", ignoreCase = true) -> "sans-serif"
            else -> "serif"
        }

    fun resolveFontFileExists(filePath: String): Boolean =
        runCatching {
            val file = toFile(filePath)
            file.exists() && file.isFile && file.length() > 0L
        }.getOrDefault(false)

    private fun toFile(rawPath: String): File =
        if (rawPath.startsWith("file:")) {
            File(java.net.URI(rawPath))
        } else {
            File(rawPath)
        }

    private fun discoverDeviceFonts(): List<String> {
        val names = linkedSetOf<String>()
        val fontsXml = File("/system/etc/fonts.xml")
        if (fontsXml.isFile && fontsXml.canRead()) {
            runCatching {
                val familyAttrRegex = Regex("""<family[^>]*\bname="([^"]+)"""")
                val aliasRegex = Regex("""<alias[^>]*\bname="([^"]+)"""")
                val xml = fontsXml.readText()
                for (match in familyAttrRegex.findAll(xml)) {
                    formatFontName(match.groupValues[1])?.let(names::add)
                }
                for (match in aliasRegex.findAll(xml)) {
                    formatFontName(match.groupValues[1])?.let(names::add)
                }
            }
        }
        val fontsDir = File("/system/fonts")
        if (fontsDir.isDirectory && fontsDir.canRead()) {
            runCatching {
                fontsDir
                    .listFiles()
                    .orEmpty()
                    .filter { it.isFile && (it.extension.equals("ttf", true) || it.extension.equals("otf", true)) }
                    .forEach { file ->
                        val base = file.nameWithoutExtension.substringBefore('-').substringBefore('_')
                        formatFontName(base)?.let(names::add)
                    }
            }
        }
        return names.toList().sortedBy { it.lowercase() }
    }

    private fun formatFontName(raw: String): String? {
        val clean = raw.trim()
        if (clean.length < MIN_FONT_NAME_LEN) return null
        if (clean.startsWith("fallback", ignoreCase = true)) return null
        return clean
            .replace('-', ' ')
            .replace('_', ' ')
            .trim()
            .replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
    }

    private const val MIN_FONT_NAME_LEN = 2
}
