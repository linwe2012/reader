package com.linleon.reader.feature.reader.style

import com.linleon.reader.core.ui.theme.ReaderSurfacePalette
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.navigator.preferences.Color as ReadiumColor

/** Maps typed ReaderSettings to Readium EpubPreferences and scoped fallback CSS. */
@OptIn(ExperimentalReadiumApi::class)
object ReaderStyleMapper {
    private const val MARGIN_SCALE_DIVISOR = 20.0
    private const val DEFAULT_WEIGHT = 400
    private const val HEX_RADIX = 16
    private const val ALPHA_MASK = 0xFF000000L
    private const val STYLE_ELEMENT_ID = "reader-scoped-style"

    fun toEpubPreferences(
        settings: ReaderSettings,
        isLandscape: Boolean = false,
        systemIsDark: Boolean = false,
    ): EpubPreferences {
        val palette = ReaderThemeResolver.resolve(settings, systemIsDark = systemIsDark)
        val selectedCustomFont = settings.customFonts.firstOrNull { it.id == settings.customFontId }
        val fontFamily =
            if (settings.publisherStyles) {
                null
            } else {
                val name = selectedCustomFont?.displayName ?: settings.fontFamily
                FontFamily(name)
            }
        val columnCount =
            when {
                settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL -> ColumnCount.ONE
                settings.columnMode == ColumnMode.ONE_COLUMN -> ColumnCount.ONE
                settings.columnMode == ColumnMode.TWO_COLUMNS -> ColumnCount.TWO
                isLandscape -> ColumnCount.TWO
                else -> ColumnCount.AUTO
            }
        val textAlign =
            if (settings.publisherStyles) {
                null
            } else {
                when (settings.textAlignment) {
                    TextAlignment.START -> TextAlign.START
                    TextAlignment.JUSTIFIED -> TextAlign.JUSTIFY
                    TextAlignment.CENTER -> TextAlign.CENTER
                    TextAlignment.END -> TextAlign.END
                }
            }
        return EpubPreferences(
            backgroundColor = parseReadiumColor(palette.backgroundHex),
            textColor = parseReadiumColor(palette.textHex),
            theme = if (palette.isDark) Theme.DARK else Theme.LIGHT,
            scroll = settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL,
            publisherStyles = settings.publisherStyles,
            fontFamily = fontFamily,
            fontSize = settings.sanitizedFontSizeScale.toDouble(),
            lineHeight = if (settings.publisherStyles) null else settings.sanitizedLineHeight.toDouble(),
            paragraphSpacing = if (settings.publisherStyles) null else settings.sanitizedParagraphSpacingEm.toDouble(),
            letterSpacing = if (settings.publisherStyles) null else settings.sanitizedLetterSpacingEm.toDouble(),
            pageMargins = settings.sanitizedHorizontalMarginDp.toDouble() / MARGIN_SCALE_DIVISOR,
            textAlign = textAlign,
            hyphens = if (settings.publisherStyles) null else settings.hyphenation,
            columnCount = columnCount,
        )
    }

    /** Generates scoped CSS for settings not natively represented in Readium EpubPreferences. */
    fun generateScopedCss(
        settings: ReaderSettings,
        isFixedLayout: Boolean = false,
        isLandscape: Boolean = false,
        systemIsDark: Boolean = false,
        inlineFontDataUriProvider: (CustomFont) -> String? = { null },
    ): String {
        val palette = ReaderThemeResolver.resolve(settings, systemIsDark = systemIsDark)
        if (isFixedLayout) {
            return buildFixedLayoutCss(palette)
        }
        val texture = settings.backgroundTexture
        val activeCustomTexture =
            if (texture == com.linleon.reader.model.BackgroundTexture.CUSTOM) {
                settings.activeCustomTexture
            } else {
                null
            }
        val customDataUri = activeCustomTexture?.let { customTextureDataUri(it, palette.isDark) }
        val overlayAlpha = (1f - settings.sanitizedTextureIntensity).coerceIn(0f, 0.92f)
        val bgRgb = hexToRgbTriplet(palette.backgroundHex)
        val textureLayer =
            when {
                customDataUri != null ->
                    "linear-gradient(rgba($bgRgb, $overlayAlpha), rgba($bgRgb, $overlayAlpha)), " +
                        "url(\"$customDataUri\")"
                texture == com.linleon.reader.model.BackgroundTexture.NONE ||
                    texture == com.linleon.reader.model.BackgroundTexture.CUSTOM -> "none"
                else -> "url(\"${textureDataUri(texture, settings.sanitizedTextureIntensity, palette.isDark)}\")"
            }
        val isVerticalScroll = settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL
        val scrollTextureWithText = isVerticalScroll && settings.scrollBackgroundTextureWithText
        val nonRepeatingCustom = activeCustomTexture != null && !activeCustomTexture.tileRepeat
        val bgRepeat =
            when {
                nonRepeatingCustom && scrollTextureWithText -> "repeat-y"
                nonRepeatingCustom -> "no-repeat"
                else -> "repeat"
            }
        val proceduralTilePx = (512f * settings.sanitizedTextureScale).toInt().coerceIn(192, 1024)
        val bgSize =
            when {
                nonRepeatingCustom && scrollTextureWithText -> "100% auto"
                nonRepeatingCustom -> "cover"
                activeCustomTexture != null -> "512px 512px"
                else -> "${proceduralTilePx}px ${proceduralTilePx}px"
            }
        val hasTexture = texture != com.linleon.reader.model.BackgroundTexture.NONE
        val selectedFont = settings.customFonts.firstOrNull { it.id == settings.customFontId }
        return buildString {
            if (!settings.publisherStyles && selectedFont != null) {
                appendLine(buildFontFaceRule(selectedFont, inlineFontDataUriProvider(selectedFont)))
            }
            appendLine(":root {")
            appendLine("  --reader-bg: ${palette.backgroundHex};")
            appendLine("  --reader-fg: ${palette.textHex};")
            appendLine("  --reader-pad-x: ${settings.sanitizedHorizontalMarginDp}px;")
            appendLine("  --reader-pad-y: ${settings.sanitizedVerticalMarginDp}px;")
            appendLine("}")
            appendLine("html, body {")
            appendLine("  background-color: var(--reader-bg) !important;")
            appendLine("  background-image: $textureLayer !important;")
            appendLine("  background-repeat: $bgRepeat !important;")
            appendLine("  background-size: $bgSize !important;")
            if (nonRepeatingCustom) {
                appendLine("  background-position: ${if (scrollTextureWithText) "center top" else "center"} !important;")
                appendLine("  background-attachment: ${if (scrollTextureWithText) "local" else "fixed"} !important;")
            } else if (hasTexture && isVerticalScroll) {
                appendLine("  background-attachment: ${if (scrollTextureWithText) "local" else "fixed"} !important;")
            }
            appendLine("  color: var(--reader-fg) !important;")
            if (isVerticalScroll) {
                appendLine("  padding-left: var(--reader-pad-x) !important;")
                appendLine("  padding-right: var(--reader-pad-x) !important;")
                appendLine("  padding-top: var(--reader-pad-y) !important;")
                appendLine("  padding-bottom: var(--reader-pad-y) !important;")
            }
            if (!settings.publisherStyles) {
                val activeFamily = escapeCssString(selectedFont?.displayName ?: settings.fontFamily)
                val fallbackGeneric = SystemFontCatalog.cssFallbackGeneric(activeFamily)
                appendLine("  font-family: \"$activeFamily\", $fallbackGeneric !important;")
                appendLine("  font-weight: ${resolveFontWeight(settings, selectedFont)} !important;")
                appendLine("  line-height: ${settings.sanitizedLineHeight} !important;")
                appendLine("  letter-spacing: ${settings.sanitizedLetterSpacingEm}em !important;")
                appendLine("  text-align: ${cssTextAlign(settings.textAlignment)} !important;")
                appendLine("  hyphens: ${if (settings.hyphenation) "auto" else "none"} !important;")
                appendLine("  -webkit-hyphens: ${if (settings.hyphenation) "auto" else "none"} !important;")
            }
            if (isLandscape &&
                settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL &&
                settings.columnMode != ColumnMode.ONE_COLUMN
            ) {
                appendLine("  column-count: 2;")
                appendLine("  column-gap: 32px;")
            }
            appendLine("}")
            if (!settings.publisherStyles) {
                appendLine("p { margin-bottom: ${settings.sanitizedParagraphSpacingEm}em !important; }")
            }
            if (settings.wrapCodeBlocks) {
                appendLine("pre, pre code { white-space: pre-wrap !important; overflow-wrap: anywhere !important; }")
            } else {
                appendLine("pre, pre code { white-space: pre !important; overflow-x: auto !important; }")
            }
            val topMarginEm = settings.sanitizedChapterTitleTopMarginLines * settings.sanitizedLineHeight
            val bottomMarginEm = settings.sanitizedChapterTitleBottomMarginLines * settings.sanitizedLineHeight
            appendLine(
                "h1, h2, h3 { " +
                    "margin-top: ${topMarginEm}em !important; " +
                    "margin-bottom: ${bottomMarginEm}em !important; " +
                    "}",
            )
        }
    }

    /** Builds a self-contained JS snippet that upserts the scoped `<style>` element in the active document. */
    fun buildStyleInjectionScript(css: String): String {
        val quotedCss = JSONObject.quote(css)
        return "(function(){" +
            "var id='$STYLE_ELEMENT_ID';" +
            "var next=$quotedCss;" +
            "var el=document.getElementById(id);" +
            "if(!el){el=document.createElement('style');el.id=id;(document.head||document.documentElement).appendChild(el);}" +
            "if(el.textContent!==next){el.textContent=next;}" +
            "})();"
    }

    internal fun buildFontFaceRule(
        font: CustomFont,
        inlineDataUri: String? = null,
    ): String {
        val escapedName = escapeCssString(font.displayName)
        val escapedUrl = inlineDataUri ?: escapeCssUrl(font.filePath)
        val cssFormat =
            when (font.format.lowercase()) {
                "woff2" -> "woff2"
                "otf" -> "opentype"
                else -> "truetype"
            }
        val weightDeclaration =
            if (font.supportsVariableWeight) {
                "font-weight: 100 900;"
            } else {
                "font-weight: normal;"
            }
        return "@font-face { font-family: \"$escapedName\"; " +
            "src: url(\"$escapedUrl\") format(\"$cssFormat\"); " +
            "$weightDeclaration font-display: swap; }"
    }

    internal fun resolveFontWeight(
        settings: ReaderSettings,
        customFont: CustomFont?,
    ): Int {
        val requested = settings.sanitizedFontWeight
        if (customFont != null && !customFont.supportsVariableWeight) {
            return DEFAULT_WEIGHT
        }
        return requested
    }

    internal fun escapeCssString(raw: String): String =
        buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\'' -> append("\\'")
                    '\n', '\r' -> append(' ')
                    else -> append(ch)
                }
            }
        }

    internal fun escapeCssUrl(raw: String): String =
        raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("'", "\\'")
            .replace(" ", "%20")
            .replace(")", "\\)")
            .replace("(", "\\(")

    private fun buildFixedLayoutCss(palette: ReaderSurfacePalette): String =
        "html, body { background-color: ${palette.backgroundHex} !important; }"

    private fun cssTextAlign(alignment: TextAlignment): String =
        when (alignment) {
            TextAlignment.START -> "start"
            TextAlignment.JUSTIFIED -> "justify"
            TextAlignment.CENTER -> "center"
            TextAlignment.END -> "end"
        }

    private fun parseReadiumColor(hex: String): ReadiumColor {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLongOrNull(HEX_RADIX) ?: 0L
        return ReadiumColor((ALPHA_MASK or rgb).toInt())
    }

    private fun hexToRgbTriplet(hex: String): String {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLongOrNull(HEX_RADIX) ?: 0xFFFFFFL
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return "$r, $g, $b"
    }
}
