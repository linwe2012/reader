package com.linleon.reader.model

/** Physically based rendering parameters defining how a cover material reacts to 3D lighting. */
data class BookCoverPbrParams(
    val roughness: Float,
    val metallic: Float,
    val clearcoat: Float,
    val clearcoatRoughness: Float,
    val sheen: Float,
    val normalStrength: Float,
    val aoStrength: Float,
    val foilRoughness: Float,
    val foilMetallic: Float,
    val foilClearcoat: Float,
)

/** Surface material finish used when rendering generated hardcover book covers. */
enum class BookCoverMaterial(
    val pbrParams: BookCoverPbrParams,
) {
    BOOK_CLOTH(
        BookCoverPbrParams(
            roughness = 0.82f,
            metallic = 0.0f,
            clearcoat = 0.0f,
            clearcoatRoughness = 0.45f,
            sheen = 0.34f,
            normalStrength = 0.94f,
            aoStrength = 0.85f,
            foilRoughness = 0.16f,
            foilMetallic = 0.96f,
            foilClearcoat = 0.24f,
        ),
    ),
    BINDERY_WEAVE(
        BookCoverPbrParams(
            roughness = 0.72f,
            metallic = 0.0f,
            clearcoat = 0.04f,
            clearcoatRoughness = 0.38f,
            sheen = 0.24f,
            normalStrength = 0.86f,
            aoStrength = 0.75f,
            foilRoughness = 0.18f,
            foilMetallic = 0.96f,
            foilClearcoat = 0.22f,
        ),
    ),
    MATTE_BOARD(
        BookCoverPbrParams(
            roughness = 0.92f,
            metallic = 0.0f,
            clearcoat = 0.0f,
            clearcoatRoughness = 0.55f,
            sheen = 0.16f,
            normalStrength = 0.42f,
            aoStrength = 0.45f,
            foilRoughness = 0.20f,
            foilMetallic = 0.94f,
            foilClearcoat = 0.20f,
        ),
    ),
    GLOSSY_JACKET(
        BookCoverPbrParams(
            roughness = 0.22f,
            metallic = 0.0f,
            clearcoat = 0.72f,
            clearcoatRoughness = 0.14f,
            sheen = 0.04f,
            normalStrength = 0.18f,
            aoStrength = 0.22f,
            foilRoughness = 0.06f,
            foilMetallic = 0.98f,
            foilClearcoat = 0.42f,
        ),
    ),
    BURNISHED_LEATHER(
        BookCoverPbrParams(
            roughness = 0.46f,
            metallic = 0.0f,
            clearcoat = 0.44f,
            clearcoatRoughness = 0.26f,
            sheen = 0.12f,
            normalStrength = 1.0f,
            aoStrength = 0.85f,
            foilRoughness = 0.15f,
            foilMetallic = 0.97f,
            foilClearcoat = 0.28f,
        ),
    ),
    MULBERRY_PAPER(
        BookCoverPbrParams(
            roughness = 0.94f,
            metallic = 0.0f,
            clearcoat = 0.0f,
            clearcoatRoughness = 0.65f,
            sheen = 0.28f,
            normalStrength = 0.78f,
            aoStrength = 0.62f,
            foilRoughness = 0.20f,
            foilMetallic = 0.94f,
            foilClearcoat = 0.18f,
        ),
    ),
}

/** Per-book rule controlling whether embedded artwork or a generated hardcover cover is shown. */
enum class BookCoverRenderMode {
    AUTO,
    GENERATED,
    ARTWORK,
}

/** Per-book rule controlling how artwork images fit their cover frame. */
enum class BookCoverFitMode {
    AUTO,
    FIT,
    COVER,
    EDGE_FILL,
    BLUR_FILL,
}

/** Pure-Kotlin geometry helpers for smart image fitting. */
object SmartImageFitMath {
    const val DEFAULT_AUTO_COVER_MAX_CROP_FRACTION = 0.10f

    /**
     * Returns the fraction of the image area that would be cropped out by `ContentScale.Crop`
     * when placing an image of size ([imageWidth], [imageHeight]) into a container of size
     * ([containerWidth], [containerHeight]). Returns `1f` for invalid dimensions.
     */
    fun computeCroppedAreaFraction(
        imageWidth: Float,
        imageHeight: Float,
        containerWidth: Float,
        containerHeight: Float,
    ): Float {
        if (imageWidth <= 0f || imageHeight <= 0f || containerWidth <= 0f || containerHeight <= 0f) {
            return 1f
        }
        val imageAspect = imageWidth / imageHeight
        val containerAspect = containerWidth / containerHeight
        val minAspect = minOf(imageAspect, containerAspect)
        val maxAspect = maxOf(imageAspect, containerAspect)
        return (1f - (minAspect / maxAspect)).coerceIn(0f, 1f)
    }

    /** Returns true when `ContentScale.Crop` stays within [maxCropFraction] of the image area. */
    fun shouldAutoCrop(
        imageWidth: Float,
        imageHeight: Float,
        containerWidth: Float,
        containerHeight: Float,
        maxCropFraction: Float = DEFAULT_AUTO_COVER_MAX_CROP_FRACTION,
    ): Boolean {
        if (maxCropFraction <= 0f) return false
        return computeCroppedAreaFraction(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            containerWidth = containerWidth,
            containerHeight = containerHeight,
        ) <= maxCropFraction
    }
}

/** Physical binding silhouette drawn along the left edge of a generated cover. */
enum class BookCoverBinding {
    FLAT,
    HARDCOVER,
    STITCHED,
}

/** Decorative frame or surface finish layered over the base cover color and material. */
enum class BookCoverFrame {
    CLEAN,
    ACCENT_BAR,
    ORNATE,
    LINEN,
    LEATHER,
    TRIBAND,
    BAUHAUS,
    GLASS,
    HAIRLINE,
    RULE_ACCENT,
    RISING_SUN,
}

/** Repeating procedural vector pattern rendered beneath frame, binding, and typography. */
enum class BookCoverPattern {
    NONE,
    SEIGAIHA,
    ART_DECO,
    CLOUD,
    BOTANICAL,
    FRETWORK,
    CELESTIAL,
    HERRINGBONE,
}

/** Opacity strength for [BookCoverPattern] overlays. */
enum class BookCoverPatternIntensity(
    val alpha: Float,
) {
    SUBTLE(0.08f),
    BALANCED(0.16f),
    BOLD(0.28f),
}

/** Spatial mask controlling where [BookCoverPattern] appears on the cover. */
enum class BookCoverPatternPlacement {
    FULL,
    BORDER,
    BAND,
}

/** Spot illustration / emblem layered on generated book covers. */
enum class BookCoverMotif {
    NONE,
    FLORAL,
    PENCIL_PEAK,
    CRIMSON_SUN,
    QUILL,
    MOON_STARS,
    BAMBOO,
    SHANSHUI,
    COMPASS,
    OPEN_BOOK,
    ARCH_LAMP,
    CRANE,
    EIGHT_POINT_STAR,
}

/** Vertical placement for [BookCoverMotif]. */
enum class BookCoverMotifPosition {
    TOP,
    CENTER,
    BOTTOM,
}

/** Relative scale of [BookCoverMotif]. */
enum class BookCoverMotifSize {
    SMALL,
    MEDIUM,
    LARGE,
}

/** Color treatment applied to [BookCoverMotif] artwork. */
enum class BookCoverMotifTint {
    AUTO,
    GOLD,
    DUOTONE,
}

/** Title and author arrangement on generated covers. */
enum class BookCoverTextLayout {
    CLASSIC,
    CENTERED,
    TOP_SPLIT,
    VERTICAL_SLIP,
    PLAQUE,
    EDITORIAL,
    OBI,
}

/** Font family preference for generated cover typography. */
enum class BookCoverFontStyle {
    AUTO,
    SERIF,
    SANS,
}

/** Per-book cover appearance preferences persisted in [ReaderSettings.bookCoverStyles]. */
data class BookCoverStyle(
    val renderMode: BookCoverRenderMode = BookCoverRenderMode.AUTO,
    val material: BookCoverMaterial = BookCoverMaterial.BOOK_CLOTH,
    val colorHex: String? = null,
    val textColorHex: String? = null,
    val spineColorHex: String? = null,
    val binding: BookCoverBinding = BookCoverBinding.HARDCOVER,
    val frame: BookCoverFrame = BookCoverFrame.CLEAN,
    val pattern: BookCoverPattern = BookCoverPattern.NONE,
    val patternIntensity: BookCoverPatternIntensity = BookCoverPatternIntensity.BALANCED,
    val patternPlacement: BookCoverPatternPlacement = BookCoverPatternPlacement.FULL,
    val motif: BookCoverMotif = BookCoverMotif.NONE,
    val motifPosition: BookCoverMotifPosition = BookCoverMotifPosition.CENTER,
    val motifSize: BookCoverMotifSize = BookCoverMotifSize.MEDIUM,
    val motifTint: BookCoverMotifTint = BookCoverMotifTint.AUTO,
    val textLayout: BookCoverTextLayout = BookCoverTextLayout.CLASSIC,
    val fontStyle: BookCoverFontStyle = BookCoverFontStyle.AUTO,
    val showRibbon: Boolean = false,
    val materialAuto: Boolean = false,
    val goldFoilEnabled: Boolean = true,
    val spotUvTitle: Boolean = false,
    val blindEmbossPattern: Boolean = false,
    val artworkFitMode: BookCoverFitMode = BookCoverFitMode.AUTO,
) {
    val sanitizedColorHex: String?
        get() = sanitizeHex(colorHex)

    val sanitizedTextColorHex: String?
        get() = sanitizeHex(textColorHex)

    val sanitizedSpineColorHex: String?
        get() = sanitizeHex(spineColorHex)

    /** Resolves smart binding/frame material defaults when [materialAuto] is enabled. */
    fun resolveMaterial(): BookCoverMaterial {
        if (!materialAuto) return material
        return when (binding) {
            BookCoverBinding.STITCHED -> BookCoverMaterial.MULBERRY_PAPER
            BookCoverBinding.HARDCOVER ->
                when (frame) {
                    BookCoverFrame.LEATHER, BookCoverFrame.HAIRLINE -> BookCoverMaterial.BURNISHED_LEATHER
                    BookCoverFrame.LINEN -> BookCoverMaterial.BINDERY_WEAVE
                    else -> BookCoverMaterial.BOOK_CLOTH
                }
            BookCoverBinding.FLAT ->
                when (frame) {
                    BookCoverFrame.GLASS -> BookCoverMaterial.GLOSSY_JACKET
                    else -> BookCoverMaterial.MATTE_BOARD
                }
        }
    }

    val hasDefaultDesign: Boolean
        get() =
            sanitizedSpineColorHex == null &&
                binding == BookCoverBinding.HARDCOVER &&
                frame == BookCoverFrame.CLEAN &&
                pattern == BookCoverPattern.NONE &&
                patternIntensity == BookCoverPatternIntensity.BALANCED &&
                patternPlacement == BookCoverPatternPlacement.FULL &&
                motif == BookCoverMotif.NONE &&
                motifPosition == BookCoverMotifPosition.CENTER &&
                motifSize == BookCoverMotifSize.MEDIUM &&
                motifTint == BookCoverMotifTint.AUTO &&
                textLayout == BookCoverTextLayout.CLASSIC &&
                fontStyle == BookCoverFontStyle.AUTO &&
                !showRibbon &&
                !materialAuto &&
                goldFoilEnabled &&
                !spotUvTitle &&
                !blindEmbossPattern

    val isDefault: Boolean
        get() =
            renderMode == BookCoverRenderMode.AUTO &&
                artworkFitMode == BookCoverFitMode.AUTO &&
                material == BookCoverMaterial.BOOK_CLOTH &&
                sanitizedColorHex == null &&
                sanitizedTextColorHex == null &&
                hasDefaultDesign

    /**
     * Applies a complete, self-contained [preset] recipe, resetting all appearance fields so prior
     * custom toggles never leak into the next preset while preserving [renderMode].
     */
    fun applyPreset(preset: BookCoverPreset): BookCoverStyle =
        BookCoverStyle(
            renderMode = renderMode,
            material = preset.material ?: BookCoverMaterial.BOOK_CLOTH,
            colorHex = preset.defaultColorHex,
            textColorHex = preset.defaultTextColorHex,
            binding = preset.binding,
            frame = preset.frame,
            pattern = preset.pattern,
            patternIntensity = preset.patternIntensity,
            patternPlacement = preset.patternPlacement,
            motif = preset.motif,
            motifPosition = preset.motifPosition,
            motifSize = preset.motifSize,
            motifTint = preset.motifTint,
            textLayout = preset.textLayout,
            fontStyle = preset.fontStyle,
            showRibbon = preset.showRibbon,
            materialAuto = preset.material == null,
            goldFoilEnabled = preset.goldFoilEnabled,
            spotUvTitle = preset.spotUvTitle,
            blindEmbossPattern = preset.blindEmbossPattern,
            artworkFitMode = artworkFitMode,
        )

    /** Compares full resolved cover appearance (ignoring [renderMode] and [materialAuto] flag). */
    fun resolvedAppearanceEquals(other: BookCoverStyle): Boolean =
        resolveMaterial() == other.resolveMaterial() &&
            sanitizedColorHex == other.sanitizedColorHex &&
            sanitizedTextColorHex == other.sanitizedTextColorHex &&
            sanitizedSpineColorHex == other.sanitizedSpineColorHex &&
            binding == other.binding &&
            frame == other.frame &&
            pattern == other.pattern &&
            patternIntensity == other.patternIntensity &&
            patternPlacement == other.patternPlacement &&
            motif == other.motif &&
            motifPosition == other.motifPosition &&
            motifSize == other.motifSize &&
            motifTint == other.motifTint &&
            textLayout == other.textLayout &&
            fontStyle == other.fontStyle &&
            showRibbon == other.showRibbon &&
            goldFoilEnabled == other.goldFoilEnabled &&
            spotUvTitle == other.spotUvTitle &&
            blindEmbossPattern == other.blindEmbossPattern

    /** True only when this style's full resolved appearance matches [preset] exactly. */
    fun matchesPreset(preset: BookCoverPreset): Boolean = resolvedAppearanceEquals(applyPreset(preset))

    private fun sanitizeHex(rawValue: String?): String? =
        rawValue
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                val trimmed = raw.trim()
                val normalized = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
                if (ReaderSettings.isValidHexColor(normalized)) normalized.uppercase() else null
            }
}

/** One-tap curated composition combining binding, frame, pattern, motif, and typography. */
data class BookCoverPreset(
    val id: String,
    val defaultColorHex: String,
    val defaultTextColorHex: String? = null,
    val material: BookCoverMaterial? = null,
    val binding: BookCoverBinding,
    val frame: BookCoverFrame,
    val pattern: BookCoverPattern = BookCoverPattern.NONE,
    val patternIntensity: BookCoverPatternIntensity = BookCoverPatternIntensity.BALANCED,
    val patternPlacement: BookCoverPatternPlacement = BookCoverPatternPlacement.FULL,
    val motif: BookCoverMotif = BookCoverMotif.NONE,
    val motifPosition: BookCoverMotifPosition = BookCoverMotifPosition.CENTER,
    val motifSize: BookCoverMotifSize = BookCoverMotifSize.MEDIUM,
    val motifTint: BookCoverMotifTint = BookCoverMotifTint.AUTO,
    val textLayout: BookCoverTextLayout,
    val fontStyle: BookCoverFontStyle = BookCoverFontStyle.AUTO,
    val showRibbon: Boolean = false,
    val goldFoilEnabled: Boolean =
        frame == BookCoverFrame.ORNATE ||
            frame == BookCoverFrame.LEATHER ||
            frame == BookCoverFrame.HAIRLINE ||
            motifTint == BookCoverMotifTint.GOLD,
    val spotUvTitle: Boolean = false,
    val blindEmbossPattern: Boolean = false,
    val featured: Boolean = false,
)

/** Curated cover presets inspired by classic bindings and modern editorial editions. */
object BookCoverPresets {
    /** Five primary cover presets led in the customizer: distinct silhouettes and restrained ornament. */
    val featured: List<BookCoverPreset> =
        listOf(
            BookCoverPreset(
                id = "oxblood", // i18n-ignore
                defaultColorHex = "#57232B",
                defaultTextColorHex = "#E2BE79",
                material = BookCoverMaterial.BURNISHED_LEATHER,
                binding = BookCoverBinding.HARDCOVER,
                frame = BookCoverFrame.HAIRLINE,
                textLayout = BookCoverTextLayout.CENTERED,
                fontStyle = BookCoverFontStyle.SERIF,
                goldFoilEnabled = true,
                featured = true,
            ),
            BookCoverPreset(
                id = "midnight", // i18n-ignore
                defaultColorHex = "#192D41",
                defaultTextColorHex = "#F1E4CB",
                material = BookCoverMaterial.BOOK_CLOTH,
                binding = BookCoverBinding.HARDCOVER,
                frame = BookCoverFrame.CLEAN,
                motif = BookCoverMotif.EIGHT_POINT_STAR,
                motifPosition = BookCoverMotifPosition.CENTER,
                motifSize = BookCoverMotifSize.SMALL,
                motifTint = BookCoverMotifTint.GOLD,
                textLayout = BookCoverTextLayout.CENTERED,
                fontStyle = BookCoverFontStyle.SERIF,
                goldFoilEnabled = true,
                featured = true,
            ),
            BookCoverPreset(
                id = "field_notes", // i18n-ignore
                defaultColorHex = "#EAE1CB",
                defaultTextColorHex = "#252621",
                material = BookCoverMaterial.MATTE_BOARD,
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.RULE_ACCENT,
                textLayout = BookCoverTextLayout.EDITORIAL,
                fontStyle = BookCoverFontStyle.SERIF,
                goldFoilEnabled = false,
                featured = true,
            ),
            BookCoverPreset(
                id = "ink_wash", // i18n-ignore
                defaultColorHex = "#D9DFD2",
                defaultTextColorHex = "#253B36",
                material = BookCoverMaterial.MULBERRY_PAPER,
                binding = BookCoverBinding.STITCHED,
                frame = BookCoverFrame.CLEAN,
                motif = BookCoverMotif.SHANSHUI,
                motifPosition = BookCoverMotifPosition.BOTTOM,
                motifSize = BookCoverMotifSize.LARGE,
                motifTint = BookCoverMotifTint.AUTO,
                textLayout = BookCoverTextLayout.VERTICAL_SLIP,
                fontStyle = BookCoverFontStyle.SERIF,
                goldFoilEnabled = false,
                featured = true,
            ),
            BookCoverPreset(
                id = "signal", // i18n-ignore
                defaultColorHex = "#B44732",
                defaultTextColorHex = "#FFF1D7",
                material = BookCoverMaterial.MATTE_BOARD,
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.RISING_SUN,
                textLayout = BookCoverTextLayout.TOP_SPLIT,
                fontStyle = BookCoverFontStyle.SANS,
                goldFoilEnabled = false,
                featured = true,
            ),
        )

    /** Existing 12 classic presets preserved under More so saved styles remain intact. */
    val legacy: List<BookCoverPreset> =
        listOf(
            BookCoverPreset(
                id = "kingdom", // i18n-ignore
                defaultColorHex = "#272A30",
                binding = BookCoverBinding.HARDCOVER,
                frame = BookCoverFrame.ORNATE,
                motif = BookCoverMotif.FLORAL,
                motifPosition = BookCoverMotifPosition.CENTER,
                motifSize = BookCoverMotifSize.LARGE,
                motifTint = BookCoverMotifTint.GOLD,
                textLayout = BookCoverTextLayout.CENTERED,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "memoir", // i18n-ignore
                defaultColorHex = "#EFE8D8",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.CLEAN,
                motif = BookCoverMotif.PENCIL_PEAK,
                motifPosition = BookCoverMotifPosition.CENTER,
                motifSize = BookCoverMotifSize.LARGE,
                motifTint = BookCoverMotifTint.DUOTONE,
                textLayout = BookCoverTextLayout.TOP_SPLIT,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "modern", // i18n-ignore
                defaultColorHex = "#1E293B",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.ACCENT_BAR,
                textLayout = BookCoverTextLayout.TOP_SPLIT,
                fontStyle = BookCoverFontStyle.SANS,
            ),
            BookCoverPreset(
                id = "ornate", // i18n-ignore
                defaultColorHex = "#272A30",
                binding = BookCoverBinding.HARDCOVER,
                frame = BookCoverFrame.ORNATE,
                pattern = BookCoverPattern.BOTANICAL,
                motif = BookCoverMotif.FLORAL,
                motifPosition = BookCoverMotifPosition.CENTER,
                motifTint = BookCoverMotifTint.GOLD,
                textLayout = BookCoverTextLayout.CENTERED,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "ancient", // i18n-ignore
                defaultColorHex = "#173A5E",
                binding = BookCoverBinding.STITCHED,
                frame = BookCoverFrame.CLEAN,
                pattern = BookCoverPattern.CLOUD,
                motif = BookCoverMotif.SHANSHUI,
                motifPosition = BookCoverMotifPosition.BOTTOM,
                textLayout = BookCoverTextLayout.VERTICAL_SLIP,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "linen", // i18n-ignore
                defaultColorHex = "#2A473C",
                binding = BookCoverBinding.HARDCOVER,
                frame = BookCoverFrame.LINEN,
                pattern = BookCoverPattern.HERRINGBONE,
                motifPosition = BookCoverMotifPosition.TOP,
                textLayout = BookCoverTextLayout.PLAQUE,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "leather", // i18n-ignore
                defaultColorHex = "#5B232E",
                binding = BookCoverBinding.HARDCOVER,
                frame = BookCoverFrame.LEATHER,
                pattern = BookCoverPattern.FRETWORK,
                motif = BookCoverMotif.COMPASS,
                motifPosition = BookCoverMotifPosition.TOP,
                motifTint = BookCoverMotifTint.GOLD,
                textLayout = BookCoverTextLayout.CENTERED,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "triband", // i18n-ignore
                defaultColorHex = "#964B3B",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.TRIBAND,
                motifPosition = BookCoverMotifPosition.BOTTOM,
                textLayout = BookCoverTextLayout.CENTERED,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "bauhaus", // i18n-ignore
                defaultColorHex = "#EFE8D8",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.BAUHAUS,
                motifTint = BookCoverMotifTint.DUOTONE,
                textLayout = BookCoverTextLayout.TOP_SPLIT,
                fontStyle = BookCoverFontStyle.SANS,
            ),
            BookCoverPreset(
                id = "obi", // i18n-ignore
                defaultColorHex = "#EFE8D8",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.CLEAN,
                pattern = BookCoverPattern.SEIGAIHA,
                motif = BookCoverMotif.BAMBOO,
                motifPosition = BookCoverMotifPosition.TOP,
                textLayout = BookCoverTextLayout.OBI,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "editorial", // i18n-ignore
                defaultColorHex = "#272A30",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.CLEAN,
                motif = BookCoverMotif.CRIMSON_SUN,
                motifPosition = BookCoverMotifPosition.BOTTOM,
                motifTint = BookCoverMotifTint.DUOTONE,
                textLayout = BookCoverTextLayout.EDITORIAL,
                fontStyle = BookCoverFontStyle.SERIF,
            ),
            BookCoverPreset(
                id = "glass", // i18n-ignore
                defaultColorHex = "#1E293B",
                binding = BookCoverBinding.FLAT,
                frame = BookCoverFrame.GLASS,
                pattern = BookCoverPattern.CELESTIAL,
                motif = BookCoverMotif.MOON_STARS,
                motifPosition = BookCoverMotifPosition.TOP,
                textLayout = BookCoverTextLayout.PLAQUE,
                fontStyle = BookCoverFontStyle.SANS,
            ),
        )

    val items: List<BookCoverPreset> = featured + legacy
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
            "#57232B",
            "#192D41",
            "#EAE1CB",
            "#D9DFD2",
            "#B44732",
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
            "#1E293B",
            "#964B3B",
            "#2A473C",
            "#EFE8D8",
            "#5B232E",
            "#272A30",
            "#173A5E",
        )

    val textSwatches: List<String> =
        listOf(
            "#E2BE79",
            "#F1E4CB",
            "#FFF1D7",
            "#252621",
            "#253B36",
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

    private const val IDX_RENDER_MODE = 0
    private const val IDX_MATERIAL = 1
    private const val IDX_COLOR_HEX = 2
    private const val IDX_TEXT_COLOR_HEX = 3
    private const val IDX_BINDING = 4
    private const val IDX_FRAME = 5
    private const val IDX_PATTERN = 6
    private const val IDX_PATTERN_INTENSITY = 7
    private const val IDX_PATTERN_PLACEMENT = 8
    private const val IDX_MOTIF = 9
    private const val IDX_MOTIF_POSITION = 10
    private const val IDX_MOTIF_SIZE = 11
    private const val IDX_MOTIF_TINT = 12
    private const val IDX_TEXT_LAYOUT = 13
    private const val IDX_FONT_STYLE = 14
    private const val IDX_SHOW_RIBBON = 15
    private const val IDX_MATERIAL_AUTO = 16
    private const val IDX_GOLD_FOIL = 17
    private const val IDX_SPOT_UV_TITLE = 18
    private const val IDX_BLIND_EMBOSS = 19
    private const val IDX_SPINE_COLOR_HEX = 20
    private const val IDX_ARTWORK_FIT_MODE = 21

    fun encodeStyle(style: BookCoverStyle): String {
        if (style.hasDefaultDesign && style.artworkFitMode == BookCoverFitMode.AUTO) {
            return listOfNotNull(
                style.renderMode.name,
                style.material.name,
                style.sanitizedColorHex.orEmpty(),
                style.sanitizedTextColorHex,
            ).joinToString(FIELD_SEPARATOR)
        }
        return listOf(
            style.renderMode.name,
            style.material.name,
            style.sanitizedColorHex.orEmpty(),
            style.sanitizedTextColorHex.orEmpty(),
            style.binding.name,
            style.frame.name,
            style.pattern.name,
            style.patternIntensity.name,
            style.patternPlacement.name,
            style.motif.name,
            style.motifPosition.name,
            style.motifSize.name,
            style.motifTint.name,
            style.textLayout.name,
            style.fontStyle.name,
            if (style.showRibbon) "1" else "0",
            if (style.materialAuto) "1" else "0",
            if (style.goldFoilEnabled) "1" else "0",
            if (style.spotUvTitle) "1" else "0",
            if (style.blindEmbossPattern) "1" else "0",
            style.sanitizedSpineColorHex.orEmpty(),
            style.artworkFitMode.name,
        ).joinToString(FIELD_SEPARATOR)
    }

    fun decodeStyle(raw: String): BookCoverStyle? {
        val parts = raw.split(FIELD_SEPARATOR)
        if (parts.isEmpty()) return null
        val colorHex = parts.getOrNull(IDX_COLOR_HEX)?.let(::parseValidHex)
        val textColorHex = parts.getOrNull(IDX_TEXT_COLOR_HEX)?.let(::parseValidHex)
        val spineColorHex = parts.getOrNull(IDX_SPINE_COLOR_HEX)?.let(::parseValidHex)
        return BookCoverStyle(
            renderMode = parseEnum(parts.getOrNull(IDX_RENDER_MODE), BookCoverRenderMode.AUTO),
            material = parseEnum(parts.getOrNull(IDX_MATERIAL), BookCoverMaterial.BOOK_CLOTH),
            colorHex = colorHex,
            textColorHex = textColorHex,
            spineColorHex = spineColorHex,
            binding = parseEnum(parts.getOrNull(IDX_BINDING), BookCoverBinding.HARDCOVER),
            frame = parseEnum(parts.getOrNull(IDX_FRAME), BookCoverFrame.CLEAN),
            pattern = parseEnum(parts.getOrNull(IDX_PATTERN), BookCoverPattern.NONE),
            patternIntensity =
                parseEnum(
                    parts.getOrNull(IDX_PATTERN_INTENSITY),
                    BookCoverPatternIntensity.BALANCED,
                ),
            patternPlacement =
                parseEnum(
                    parts.getOrNull(IDX_PATTERN_PLACEMENT),
                    BookCoverPatternPlacement.FULL,
                ),
            motif = parseEnum(parts.getOrNull(IDX_MOTIF), BookCoverMotif.NONE),
            motifPosition = parseEnum(parts.getOrNull(IDX_MOTIF_POSITION), BookCoverMotifPosition.CENTER),
            motifSize = parseEnum(parts.getOrNull(IDX_MOTIF_SIZE), BookCoverMotifSize.MEDIUM),
            motifTint = parseEnum(parts.getOrNull(IDX_MOTIF_TINT), BookCoverMotifTint.AUTO),
            textLayout = parseEnum(parts.getOrNull(IDX_TEXT_LAYOUT), BookCoverTextLayout.CLASSIC),
            fontStyle = parseEnum(parts.getOrNull(IDX_FONT_STYLE), BookCoverFontStyle.AUTO),
            showRibbon = parts.getOrNull(IDX_SHOW_RIBBON) == "1",
            materialAuto = parts.getOrNull(IDX_MATERIAL_AUTO) == "1",
            goldFoilEnabled = parts.getOrNull(IDX_GOLD_FOIL) != "0",
            spotUvTitle = parts.getOrNull(IDX_SPOT_UV_TITLE) == "1",
            blindEmbossPattern = parts.getOrNull(IDX_BLIND_EMBOSS) == "1",
            artworkFitMode = parseEnum(parts.getOrNull(IDX_ARTWORK_FIT_MODE), BookCoverFitMode.AUTO),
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

    private fun parseValidHex(raw: String): String? =
        raw
            .takeIf { it.isNotBlank() && ReaderSettings.isValidHexColor(it) }
            ?.uppercase()

    private inline fun <reified T : Enum<T>> parseEnum(
        raw: String?,
        fallback: T,
    ): T {
        val candidate = raw?.takeIf { it.isNotBlank() } ?: return fallback
        return runCatching { enumValueOf<T>(candidate) }.getOrDefault(fallback)
    }
}
