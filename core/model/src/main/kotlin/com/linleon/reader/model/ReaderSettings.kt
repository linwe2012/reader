package com.linleon.reader.model

/** Global app chrome theme mode. */
enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Clock format displayed in the reader bottom status bar. */
enum class FooterTimeFormat {
    OFF,
    HOUR,
    HOUR_MINUTE,
}

/** Border/background framing mode for book cards in the Library grid and list. */
enum class LibraryCardFrameMode {
    AUTO,
    FRAMELESS,
    CARD,
}

/** Content density preset for Library book cards and list rows. */
enum class LibraryCardDisplayMode {
    CUSTOM,
    TITLE_ONLY,
    COVER_ONLY,
}

/** Cover aspect ratio preset for Library book cards. */
enum class LibraryCoverRatio(
    val ratio: Float,
) {
    STANDARD(0.68f),
    TALL(0.60f),
    SQUARE(0.85f),
}

/** Drop-shadow depth preset for book covers in the Library grid and list. */
enum class LibraryBookShadow(
    val elevationDp: Float,
    val ambientAlpha: Float,
    val spotAlpha: Float,
) {
    OFF(elevationDp = 0f, ambientAlpha = 0f, spotAlpha = 0f),
    SUBTLE(elevationDp = 5f, ambientAlpha = 0.22f, spotAlpha = 0.36f),
    MEDIUM(elevationDp = 10f, ambientAlpha = 0.34f, spotAlpha = 0.56f),
    DEEP(elevationDp = 18f, ambientAlpha = 0.48f, spotAlpha = 0.78f),
}

/** Reading progress indicator style for Library book cards and list rows. */
enum class LibraryProgressStyle {
    BADGE,
    BAR,
    BOTH,
}

/** Spine width density preset for the Bookshelf Spine library view. */
enum class LibrarySpineWidth(
    val widthMultiplier: Float,
) {
    COMPACT(0.82f),
    MEDIUM(1.0f),
    WIDE(1.22f),
}

/** Display row layout mode for the Library screen top title bar. */
enum class LibraryTitleBarMode {
    TWO_ROW,
    ONE_ROW,
}

/** Cover texture quality used during the 3D book-open transition. */
enum class BookOpenRenderQuality {
    AUTO,
    STANDARD,
    HIGH,
    ;

    fun useHighResCover(effectiveDurationMs: Int): Boolean =
        when (this) {
            AUTO -> effectiveDurationMs >= HIGH_RES_MIN_DURATION_MS
            STANDARD -> false
            HIGH -> true
        }

    companion object {
        /** Auto skips fetching the 720px cover bundle when the transition is faster than 780 ms. */
        const val HIGH_RES_MIN_DURATION_MS = 780
    }
}

/** Shader Level-of-Detail preset for the 3D book-open transition from Library. */
enum class BookOpenShaderMode {
    AUTO,
    FULL,
    FAST,
    OFF,
}

/** Coarse runtime device load signal used to degrade shaders or skip 3D motion under pressure. */
enum class DeviceLoadTier {
    NORMAL,
    MODERATE,
    SEVERE,
}

/** Resolved per-open rendering feature flags derived from surface, animation speed, and developer settings. */
data class ResolvedBookOpenEffects(
    val liveCoverPbr: Boolean,
    val coverPom: Boolean,
    val pageLightingOverlay: Boolean,
    val maxCoverRenderHeightPx: Float,
)

/** Global motion speed preset driving all 3D book-open/close and page-flip durations. */
enum class BookAnimationSpeed(
    val baseDurationMs: Int,
    val label: String,
) {
    BRISK(520, "Brisk"),
    STANDARD(760, "Standard"),
    SLOW_MO(1650, "Slow-Mo"),
    ;

    val spineOpenDurationMs: Int
        get() = (baseDurationMs * SPINE_OPEN_MULTIPLIER).toInt()

    val spineCloseDurationMs: Int
        get() = (baseDurationMs * SPINE_CLOSE_MULTIPLIER).toInt()

    val gridListOpenDurationMs: Int
        get() = baseDurationMs

    val gridListCloseDurationMs: Int
        get() = (baseDurationMs * GRID_LIST_CLOSE_MULTIPLIER).toInt()

    val pageFlipDurationMs: Int
        get() = minOf(MAX_PAGE_FLIP_MS, (baseDurationMs * PAGE_FLIP_MULTIPLIER).toInt())

    companion object {
        private const val SPINE_OPEN_MULTIPLIER = 1.25f
        private const val SPINE_CLOSE_MULTIPLIER = 0.88f
        private const val GRID_LIST_CLOSE_MULTIPLIER = 0.65f
        private const val PAGE_FLIP_MULTIPLIER = 0.65f
        private const val MAX_PAGE_FLIP_MS = 540

        fun forMultiplier(multiplier: Float): BookAnimationSpeed =
            when {
                multiplier >= 1.3f -> BRISK
                multiplier <= 0.7f -> SLOW_MO
                else -> STANDARD
            }

        fun defaultMultiplierFor(speed: BookAnimationSpeed): Float =
            when (speed) {
                BRISK -> 1.5f
                STANDARD -> 1.0f
                SLOW_MO -> 0.5f
            }

        fun spineDurationFor(baseMs: Int): Int = (baseMs * SPINE_OPEN_MULTIPLIER).toInt()

        fun spineCloseDurationFor(baseMs: Int): Int = (baseMs * SPINE_CLOSE_MULTIPLIER).toInt()

        fun gridListCloseDurationFor(baseMs: Int): Int = (baseMs * GRID_LIST_CLOSE_MULTIPLIER).toInt()

        fun pageFlipDurationFor(baseMs: Int): Int = minOf(MAX_PAGE_FLIP_MS, (baseMs * PAGE_FLIP_MULTIPLIER).toInt())
    }
}

/** Procedural tactile background textures for distraction-free reading surfaces. */
enum class BackgroundTexture(
    val label: String,
) {
    NONE("Solid"),
    PAPER_GRAIN("Fine paper"),
    WASHI("Rice paper"),
    COTTON("Cotton"),
    LAID("Laid"),
    NEWSPRINT("Newsprint"),
    KRAFT("Kraft"),
    LINEN("Linen"),
    PARCHMENT_VIGNETTE("Parchment"),
    RULED("Ruled"),
    DOT_GRID("Dot grid"),
    CUSTOM("Custom"),
}

/** Non-destructive Chinese script conversion display mode for text reading. */
enum class ChineseScriptMode(
    val shortLabel: String,
) {
    ORIGINAL("Orig"),
    SIMPLIFIED("简"),
    TRADITIONAL("繁"),
    TRADITIONAL_TW("台"),
    TRADITIONAL_HK("港"),
}

/** Surface glass style for the TTS player, voice drawer, and voice popover. */
enum class TtsPlayerGlassStyle {
    AUTO,
    SOLID,
    FROSTED,
    LIQUID_GLASS,
}

/** Reader surface theme presets. */
enum class ReaderThemePreset {
    LIGHT,
    WARM_SEPIA,
    DARK_GRAY,
    OLED_TRUE_BLACK,
    CUSTOM,
}

/** Paragraph alignment options for reflowable publications. */
enum class TextAlignment {
    START,
    JUSTIFIED,
    CENTER,
    END,
}

/** Column layout options for wide/landscape screens. */
enum class ColumnMode {
    AUTO,
    ONE_COLUMN,
    TWO_COLUMNS,
}

/** How publisher-specified CSS/HTML text and container colors are rendered. */
enum class PublisherColorMode {
    OFF,
    ADAPT_TO_THEME,
    ORIGINAL,
}

/** User-imported custom font stored in private app storage. */
data class CustomFont(
    val id: String,
    val displayName: String,
    val fileName: String,
    val filePath: String,
    val format: String,
    val supportsVariableWeight: Boolean = false,
)

/** User-saved custom color theme preset persisted in DataStore (with optional paired dark variant). */
data class CustomThemePreset(
    val id: String,
    val name: String,
    val backgroundHex: String,
    val textHex: String,
    val illustrationId: String? = null,
    val darkBackgroundHex: String? = null,
    val darkTextHex: String? = null,
) {
    val hasPairedDarkVariant: Boolean
        get() =
            darkBackgroundHex?.let { ReaderSettings.isValidHexColor(it) } == true &&
                darkTextHex?.let { ReaderSettings.isValidHexColor(it) } == true

    fun backgroundHexFor(dark: Boolean): String =
        if (dark) {
            darkBackgroundHex?.takeIf { ReaderSettings.isValidHexColor(it) } ?: backgroundHex
        } else {
            backgroundHex
        }

    fun textHexFor(dark: Boolean): String =
        if (dark) {
            darkTextHex?.takeIf { ReaderSettings.isValidHexColor(it) } ?: textHex
        } else {
            textHex
        }
}

/** User-imported background texture paired with automatically generated light and dark variants. */
data class CustomBackgroundTexture(
    val id: String,
    val name: String,
    val lightFilePath: String,
    val darkFilePath: String,
    val tileRepeat: Boolean = true,
)

/** Bundled fine-tuning options for procedural paper textures (keeps ReaderSettings under JVM's 255-arg limit). */
data class PaperTextureOptions(
    val scale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
    val scrollWithText: Boolean = false,
)

/** Configurable 3D reading-lamp point light used by PBR book covers across shelf, detail, and 3D open/close. */
data class CoverLightConfig(
    val x: Float = DEFAULT_X,
    val y: Float = DEFAULT_Y,
    val z: Float = DEFAULT_Z,
    val intensity: Float = DEFAULT_INTENSITY,
    val warmth: Float = DEFAULT_WARMTH,
) {
    fun sanitized(): CoverLightConfig =
        CoverLightConfig(
            x = if (x.isFinite()) x.coerceIn(MIN_XY, MAX_XY) else DEFAULT_X,
            y = if (y.isFinite()) y.coerceIn(MIN_XY, MAX_XY) else DEFAULT_Y,
            z = if (z.isFinite()) z.coerceIn(MIN_Z, MAX_Z) else DEFAULT_Z,
            intensity = if (intensity.isFinite()) intensity.coerceIn(MIN_INTENSITY, MAX_INTENSITY) else DEFAULT_INTENSITY,
            warmth = if (warmth.isFinite()) warmth.coerceIn(0f, 1f) else DEFAULT_WARMTH,
        )

    companion object {
        const val MIN_XY = -1.2f
        const val MAX_XY = 1.2f
        const val MIN_Z = 0.45f
        const val MAX_Z = 3.0f
        const val MIN_INTENSITY = 0.0f
        const val MAX_INTENSITY = 5.0f

        const val DEFAULT_X = -0.5f
        const val DEFAULT_Y = 0.0f
        const val DEFAULT_Z = 2.5f
        const val DEFAULT_INTENSITY = 0.7f
        const val DEFAULT_WARMTH = 0.35f

        val DEFAULT = CoverLightConfig()
    }
}

/** Typed typography, theme, layout and navigation preferences persisted in DataStore. */
data class ReaderSettings(
    val themePreset: ReaderThemePreset = ReaderThemePreset.LIGHT,
    val followSystemTheme: Boolean = true,
    val readerThemeMode: AppThemeMode? = null,
    val customBackgroundHex: String = "#FFFFFF",
    val customTextHex: String = "#1A1A1A",
    val lightBackgroundHex: String? = null,
    val lightTextHex: String? = null,
    val darkBackgroundHex: String? = null,
    val darkTextHex: String? = null,
    val oledPureBlack: Boolean = false,
    val backgroundTexture: BackgroundTexture = BackgroundTexture.NONE,
    val backgroundTextureIntensity: Float = DEFAULT_TEXTURE_INTENSITY,
    val paperTextureOptions: PaperTextureOptions = PaperTextureOptions(),
    val customBackgroundTextures: List<CustomBackgroundTexture> = emptyList(),
    val activeCustomTextureId: String? = null,
    val savedThemePresets: List<CustomThemePreset> = emptyList(),
    val activeCustomPresetId: String? = null,
    val brightnessOverride: Float? = null,
    val extraDimEnabled: Boolean = false,
    val extraDimLevel: Float = DEFAULT_EXTRA_DIM_LEVEL,
    val nightWarmthEnabled: Boolean = false,
    val nightWarmthLevel: Float = DEFAULT_NIGHT_WARMTH_LEVEL,
    val publisherStyles: Boolean = true,
    val epubPublisherStyles: Boolean = true,
    val azw3PublisherStyles: Boolean = true,
    val publisherColorMode: PublisherColorMode = PublisherColorMode.ADAPT_TO_THEME,
    val fontFamily: String = "System Serif",
    val customFontId: String? = null,
    val curatedFontFamilies: List<String> = DEFAULT_CURATED_FONTS,
    val fontSizeScale: Float = DEFAULT_FONT_SCALE,
    val fontWeight: Int = DEFAULT_FONT_WEIGHT,
    val headingBold: Boolean = true,
    val headingSizeScale: Float = DEFAULT_HEADING_SIZE_SCALE,
    val chapterTitleTopMarginLines: Float = DEFAULT_CHAPTER_TITLE_TOP_MARGIN_LINES,
    val chapterTitleBottomMarginLines: Float = DEFAULT_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
    val lineHeight: Float = DEFAULT_LINE_HEIGHT,
    val paragraphSpacingEm: Float = DEFAULT_PARAGRAPH_SPACING,
    val letterSpacingEm: Float = 0f,
    val horizontalMarginDp: Int = DEFAULT_HORIZONTAL_MARGIN_DP,
    val verticalMarginDp: Int = DEFAULT_VERTICAL_MARGIN_DP,
    val textAlignment: TextAlignment = TextAlignment.JUSTIFIED,
    val hyphenation: Boolean = true,
    val wrapCodeBlocks: Boolean = false,
    val chineseScriptMode: ChineseScriptMode = ChineseScriptMode.ORIGINAL,
    val textReplacementRules: List<TextReplacementRule> = emptyList(),
    val txtAutoReflowHardWraps: Boolean = DEFAULT_TXT_AUTO_REFLOW_HARD_WRAPS,
    val txtFirstLineIndentCjk: Boolean = DEFAULT_TXT_FIRST_LINE_INDENT_CJK,
    val txtFullWidthPunctuation: Boolean = DEFAULT_TXT_FULL_WIDTH_PUNCTUATION,
    val txtSmartQuotes: Boolean = DEFAULT_TXT_SMART_QUOTES,
    val txtCjkLatinSpacing: Boolean = DEFAULT_TXT_CJK_LATIN_SPACING,
    val txtChapterPageBreak: Boolean = DEFAULT_TXT_CHAPTER_PAGE_BREAK,
    val txtFootnotePeekEnabled: Boolean = DEFAULT_TXT_FOOTNOTE_PEEK_ENABLED,
    val txtCharsetOverrides: Map<String, String> = emptyMap(),
    val txtTocOverrides: Map<String, String> = emptyMap(),
    val columnMode: ColumnMode = ColumnMode.AUTO,
    val readingMode: ReadingMode = ReadingMode.PAGINATED_HORIZONTAL,
    val comicReadingMode: ReadingMode = ReadingMode.PAGINATED_HORIZONTAL,
    val comicReadingDirectionRtl: Boolean = true,
    val volumeKeyNavigation: Boolean = true,
    val rememberJumpPosition: Boolean = true,
    val gestureConfig: ReaderGestureConfig = ReaderGestureConfig(),
    val verticalGestureConfig: ReaderGestureConfig? = null,
    val animatePageTurns: Boolean = true,
    val pageTurnStyle: PageTurnStyle = PageTurnStyle.PALM_PUSH,
    val pageTurnSoundEnabled: Boolean = false,
    val pageTurnSoundVolume: Float = DEFAULT_PAGE_TURN_SOUND_VOLUME,
    val pageTurnBackFaceTextEnabled: Boolean = true,
    val pageTurnSpeedMultiplier: Float = DEFAULT_PAGE_TURN_SPEED_MULTIPLIER,
    val animateBookOpenTransition: Boolean = true,
    val disableAnimationUnderSystemLoad: Boolean = true,
    val bookAnimationSpeed: BookAnimationSpeed = BookAnimationSpeed.STANDARD,
    val bookAnimationSpeedMultiplier: Float = DEFAULT_BOOK_ANIMATION_SPEED_MULTIPLIER,
    val bookDepthEffectEnabled: Boolean = true,
    val bookOpenRenderQuality: BookOpenRenderQuality = BookOpenRenderQuality.AUTO,
    val pbrLibraryOpenMode: BookOpenShaderMode = BookOpenShaderMode.AUTO,
    val pbrDetailFullEnabled: Boolean = true,
    val pbrPomEnabled: Boolean = true,
    val pageLightingOverlayEnabled: Boolean = true,
    val pbrFullMinDurationMs: Int = DEFAULT_PBR_FULL_MIN_DURATION_MS,
    val fullScreenMode: Boolean = true,
    val hideReaderStatusBar: Boolean = false,
    val hideReaderNavigationBar: Boolean = true,
    val openLastBookOnLaunch: Boolean = false,
    val keepScreenOnWhileReading: Boolean = false,
    val keepScreenOnMinutes: Int = 0,
    val autoScrollSpeedDpPerSec: Float = DEFAULT_AUTO_SCROLL_SPEED_DP_PER_SEC,
    val autoScrollPageIntervalSec: Float = DEFAULT_AUTO_SCROLL_PAGE_INTERVAL_SEC,
    val autoScrollPauseOnTouch: Boolean = true,
    val autoScrollKeepScreenOn: Boolean = true,
    val epubBackgroundPreloadEnabled: Boolean = true,
    val epubLastPageSnapshotEnabled: Boolean = true,
    val showLibraryBottomBar: Boolean = true,
    val libraryTitleOnly: Boolean = false,
    val showLibraryReadProgress: Boolean = false,
    val libraryCardDisplayMode: LibraryCardDisplayMode = LibraryCardDisplayMode.COVER_ONLY,
    val libraryCardFrameMode: LibraryCardFrameMode = LibraryCardFrameMode.FRAMELESS,
    val libraryCardItems: Set<String> = DEFAULT_LIBRARY_CARD_ITEMS,
    val libraryListDisplayMode: LibraryCardDisplayMode? = LibraryCardDisplayMode.CUSTOM,
    val libraryListFrameMode: LibraryCardFrameMode? = LibraryCardFrameMode.FRAMELESS,
    val libraryListItems: Set<String>? = ALL_LIBRARY_CARD_ITEMS,
    val libraryGridColumns: Int = 0,
    val libraryCoverRatio: LibraryCoverRatio = LibraryCoverRatio.STANDARD,
    val libraryCoverRadiusDp: Int = DEFAULT_LIBRARY_COVER_RADIUS_DP,
    val libraryBookShadow: LibraryBookShadow = LibraryBookShadow.MEDIUM,
    val libraryProgressStyle: LibraryProgressStyle = LibraryProgressStyle.BADGE,
    val librarySpineWidth: LibrarySpineWidth = LibrarySpineWidth.MEDIUM,
    val librarySpineShowRibbons: Boolean = true,
    val librarySpineShowFormat: Boolean = true,
    val librarySpineShowProgress: Boolean = true,
    val libraryTitleBarMode: LibraryTitleBarMode = LibraryTitleBarMode.TWO_ROW,
    val libraryBarItems: Set<String> = DEFAULT_LIBRARY_BAR_ITEMS,
    val lastLibraryCollectionId: String? = null,
    val showReaderBottomTabBar: Boolean = true,
    val showFloatingLightingControl: Boolean = true,
    val floatingLightingXFraction: Float = DEFAULT_FLOATING_LIGHTING_X_FRACTION,
    val floatingLightingYFraction: Float = DEFAULT_FLOATING_LIGHTING_Y_FRACTION,
    val readerOverlayBlurEnabled: Boolean = false,
    val readerOverlayGlassStyle: TtsPlayerGlassStyle = TtsPlayerGlassStyle.SOLID,
    val floatingLibraryBottomBar: Boolean = false,
    val overlayFrostedBlurRadiusDp: Float = DEFAULT_OVERLAY_FROSTED_BLUR_RADIUS_DP,
    val overlayFrostedDimLevel: Float = DEFAULT_OVERLAY_FROSTED_DIM_LEVEL,
    val overlayFrostedTransparency: Float = DEFAULT_OVERLAY_FROSTED_TRANSPARENCY,
    val overlayLiquidBlurRadiusDp: Float = DEFAULT_OVERLAY_LIQUID_BLUR_RADIUS_DP,
    val overlayLiquidDimLevel: Float = DEFAULT_OVERLAY_LIQUID_DIM_LEVEL,
    val overlayLiquidTransparency: Float = DEFAULT_OVERLAY_LIQUID_TRANSPARENCY,
    val overlayLiquidRefractionHeightDp: Float = DEFAULT_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
    val overlayLiquidRefraction: Float = DEFAULT_OVERLAY_LIQUID_REFRACTION,
    val overlayLiquidDispersion: Float = DEFAULT_OVERLAY_LIQUID_DISPERSION,
    val overlayLiquidHighlight: Float = DEFAULT_OVERLAY_LIQUID_HIGHLIGHT,
    val overlayLiquidLensRefractionHeightDp: Float = DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP,
    val overlayLiquidLensRefraction: Float = DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION,
    val overlayLiquidLensDispersion: Float = DEFAULT_OVERLAY_LIQUID_LENS_DISPERSION,
    val overlayLiquidLensHighlight: Float = DEFAULT_OVERLAY_LIQUID_LENS_HIGHLIGHT,
    val overlayLiquidWiggle: Float = DEFAULT_OVERLAY_LIQUID_WIGGLE,
    val overlayLiquidCornerRadiusDp: Float = DEFAULT_OVERLAY_LIQUID_CORNER_RADIUS_DP,
    val overlayLiquidLargeBlurRadiusDp: Float = DEFAULT_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP,
    val overlayLiquidLargeDimLevel: Float = DEFAULT_OVERLAY_LIQUID_LARGE_DIM_LEVEL,
    val overlayLiquidLargeTransparency: Float = DEFAULT_OVERLAY_LIQUID_LARGE_TRANSPARENCY,
    val overlayLiquidLargeRefractionHeightDp: Float = DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP,
    val overlayLiquidLargeRefraction: Float = DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION,
    val overlayLiquidLargeDispersion: Float = DEFAULT_OVERLAY_LIQUID_LARGE_DISPERSION,
    val overlayLiquidLargeHighlight: Float = DEFAULT_OVERLAY_LIQUID_LARGE_HIGHLIGHT,
    val overlayLiquidLargeCornerRadiusDp: Float = DEFAULT_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP,
    val overlayLiquidPopupBlurRadiusDp: Float = DEFAULT_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP,
    val overlayLiquidPopupTintStrength: Float = DEFAULT_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
    val overlayLiquidPopupDimLevel: Float = DEFAULT_OVERLAY_LIQUID_POPUP_DIM_LEVEL,
    val overlayLiquidPopupRefractionHeightDp: Float = DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP,
    val overlayLiquidPopupRefraction: Float = DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION,
    val overlayLiquidPopupDispersion: Float = DEFAULT_OVERLAY_LIQUID_POPUP_DISPERSION,
    val overlayLiquidPopupHighlight: Float = DEFAULT_OVERLAY_LIQUID_POPUP_HIGHLIGHT,
    val overlayLiquidPopupCornerRadiusDp: Float = DEFAULT_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP,
    val overlayLiquidPopupTintHex: String? = DEFAULT_OVERLAY_LIQUID_POPUP_TINT_HEX,
    val overlayGlassTintHex: String? = DEFAULT_OVERLAY_GLASS_TINT_HEX,
    val ttsOverlayBlurEnabled: Boolean = true,
    val ttsPlayerGlassStyle: TtsPlayerGlassStyle = TtsPlayerGlassStyle.AUTO,
    val ttsPlayerDimLevel: Float = DEFAULT_TTS_PLAYER_DIM_LEVEL,
    val ttsPlayerTransparency: Float = DEFAULT_TTS_PLAYER_TRANSPARENCY,
    val ttsPlayerBlurRadiusDp: Float = DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP,
    val ttsPlayerDepth: Float = DEFAULT_TTS_PLAYER_DEPTH,
    val ttsPlayerShadow: Float = DEFAULT_TTS_PLAYER_SHADOW,
    val ttsLiquidGlassDimLevel: Float = DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL,
    val ttsLiquidGlassCornerRadiusDp: Float = DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
    val readerBottomBarItems: List<String> = DEFAULT_READER_BOTTOM_BAR_ITEMS,
    val readerTopBarItems: List<String> = DEFAULT_READER_TOP_BAR_ITEMS,
    val readerMenuOrder: List<String> = emptyList(),
    val readerHiddenControls: Set<String> = DEFAULT_READER_HIDDEN_CONTROLS,
    val ttsEngineType: TtsEngineType = TtsEngineType.ANDROID_TTS,
    val ttsEnginePackage: String? = null,
    val ttsGeminiModel: String = TtsCloudConfig.DEFAULT_GEMINI_MODEL,
    val ttsGeminiStylePrompt: String = "",
    val ttsGeminiAutoFallbackModel: Boolean = true,
    val ttsGeminiAutoFallbackOffline: Boolean = true,
    val ttsOpenAiBaseUrl: String = TtsCloudConfig.DEFAULT_OPENAI_BASE_URL,
    val ttsOpenAiModel: String = TtsCloudConfig.DEFAULT_OPENAI_MODEL,
    val ttsOpenAiCustomVoice: String = "",
    val ttsMultilingualMode: Boolean = true,
    val ttsStripQuotesAndSymbols: Boolean = true,
    val ttsDoubleTapToJumpSentence: Boolean = true,
    val ttsLanguageTag: String = "",
    val ttsVoiceId: String? = null,
    val ttsSpeechRate: Float = TtsUiState.DEFAULT_SPEECH_RATE,
    val ttsPitch: Float = TtsUiState.DEFAULT_PITCH,
    val ttsAiDialogueEnabled: Boolean = false,
    val ttsAiToneModulationEnabled: Boolean = true,
    val ttsAiBackend: LocalAiBackend = LocalAiBackend.AUTO,
    val ttsAiModelId: String? = null,
    val ttsVoiceMale1Id: String? = null,
    val ttsVoiceMale2Id: String? = null,
    val ttsVoiceFemale1Id: String? = null,
    val ttsVoiceFemale2Id: String? = null,
    val showFooterBar: Boolean = true,
    val showFooterChapter: Boolean = true,
    val showFooterProgress: Boolean = true,
    val showFooterChapterProgress: Boolean = false,
    val showFooterPageNumber: Boolean = true,
    val showFooterChapterPageNumber: Boolean = false,
    val showFooterProgressBar: Boolean = false,
    val showFooterChapterProgressBar: Boolean = false,
    val showFooterBattery: Boolean = false,
    val footerTimeFormat: FooterTimeFormat = FooterTimeFormat.OFF,
    val showFooterSeparator: Boolean = false,
    val localAiBackend: LocalAiBackend = LocalAiBackend.AUTO,
    val selectedLocalAiModelId: String? = null,
    val aiApiBaseUrl: String = LocalAiCatalog.DEFAULT_AI_API_BASE_URL,
    val aiApiModel: String = LocalAiCatalog.DEFAULT_AI_API_MODEL,
    val disabledDictionaryPackIds: Set<String> = emptySet(),
    val pinnedExternalDictionaryAppIds: Set<String> = emptySet(),
    val externalDictionaryAppsConfigured: Boolean = false,
    val externalDictionaryAppPlacements: Map<String, ExternalDictionaryPlacement> = emptyMap(),
    val preferredDefinitionLanguage: String = "",
    /** Per-pack display language override for multi-language built-in/custom dictionaries (packId -> langCode). */
    val dictionaryPackLanguages: Map<String, String> = emptyMap(),
    val bookCoverStyles: Map<String, BookCoverStyle> = emptyMap(),
    val epubRenderEngineMode: BookRenderEngineMode = BookRenderEngineMode.AUTO,
    val bookRenderEngineModes: Map<String, BookRenderEngineMode> = emptyMap(),
    val bookThemeOverrides: Map<String, BookThemeOverride> = emptyMap(),
    val bookPublisherStyleOverrides: Map<String, Boolean> = emptyMap(),
    val irNativeMathEnabled: Boolean = true,
    val customFonts: List<CustomFont> = emptyList(),
    val appLanguageTag: String = "",
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val accentColorHex: String? = null,
    val autoCheckUpdates: Boolean = false,
    val includeBetaUpdates: Boolean = false,
    val developerOptionsEnabled: Boolean = false,
    val developerPbrVisualsEnabled: Boolean = true,
    val rustRenderEngineEnabled: Boolean = DEFAULT_RUST_RENDER_ENGINE_ENABLED,
    val coverLightX: Float = CoverLightConfig.DEFAULT_X,
    val coverLightY: Float = CoverLightConfig.DEFAULT_Y,
    val coverLightZ: Float = CoverLightConfig.DEFAULT_Z,
    val coverLightIntensity: Float = CoverLightConfig.DEFAULT_INTENSITY,
    val coverLightWarmth: Float = CoverLightConfig.DEFAULT_WARMTH,
    val trackReadingStats: Boolean = true,
    val readingStatsIdleTimeoutMinutes: Int = DEFAULT_READING_STATS_IDLE_TIMEOUT_MINUTES,
    val scanAutostart: Boolean = false,
    val scanEverywhereOnDevice: Boolean = false,
    val scanInDownloads: Boolean = true,
    val scanInSelectedFolders: Boolean = true,
    val scanDiscoverTxt: Boolean = true,
    val scanMinTxtSizeBytes: Long = 0L,
    val scanIncludeHidden: Boolean = false,
    val scanEnabledFormats: Set<BookFormat> = BookFormat.entries.toSet(),
    val scanExcludedPaths: Set<String> = emptySet(),
    val scanExcludedPatterns: List<String> = emptyList(),
    val recentSearches: List<String> = emptyList(),
) {
    val sanitizedFontSizeScale: Float
        get() = fontSizeScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)

    val sanitizedFontWeight: Int
        get() = fontWeight.coerceIn(MIN_FONT_WEIGHT, MAX_FONT_WEIGHT)

    val sanitizedHeadingSizeScale: Float
        get() = headingSizeScale.coerceIn(MIN_HEADING_SIZE_SCALE, MAX_HEADING_SIZE_SCALE)

    val sanitizedChapterTitleTopMarginLines: Float
        get() = chapterTitleTopMarginLines.coerceIn(0f, MAX_CHAPTER_TITLE_TOP_MARGIN_LINES)

    val sanitizedChapterTitleBottomMarginLines: Float
        get() = chapterTitleBottomMarginLines.coerceIn(0f, MAX_CHAPTER_TITLE_BOTTOM_MARGIN_LINES)

    val sanitizedLineHeight: Float
        get() = lineHeight.coerceIn(MIN_LINE_HEIGHT, MAX_LINE_HEIGHT)

    val sanitizedParagraphSpacingEm: Float
        get() = paragraphSpacingEm.coerceIn(0f, MAX_PARAGRAPH_SPACING)

    val sanitizedLetterSpacingEm: Float
        get() = letterSpacingEm.coerceIn(MIN_LETTER_SPACING, MAX_LETTER_SPACING)

    val sanitizedHorizontalMarginDp: Int
        get() = horizontalMarginDp.coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)

    val sanitizedVerticalMarginDp: Int
        get() = verticalMarginDp.coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)

    val sanitizedTextureIntensity: Float
        get() = backgroundTextureIntensity.coerceIn(MIN_TEXTURE_INTENSITY, MAX_TEXTURE_INTENSITY)

    val backgroundTextureScale: Float
        get() = paperTextureOptions.scale

    val scrollBackgroundTextureWithText: Boolean
        get() = paperTextureOptions.scrollWithText

    val sanitizedTextureScale: Float
        get() =
            paperTextureOptions.scale
                .takeIf { it.isFinite() }
                ?.coerceIn(MIN_TEXTURE_SCALE, MAX_TEXTURE_SCALE)
                ?: DEFAULT_TEXTURE_SCALE

    val activeCustomTexture: CustomBackgroundTexture?
        get() =
            activeCustomTextureId?.let { id ->
                customBackgroundTextures.firstOrNull { it.id == id }
            }

    val sanitizedExtraDimLevel: Float
        get() = extraDimLevel.coerceIn(MIN_EXTRA_DIM_LEVEL, MAX_EXTRA_DIM_LEVEL)

    val sanitizedNightWarmthLevel: Float
        get() = nightWarmthLevel.coerceIn(MIN_NIGHT_WARMTH_LEVEL, MAX_NIGHT_WARMTH_LEVEL)

    val sanitizedFloatingLightingXFraction: Float
        get() = floatingLightingXFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: DEFAULT_FLOATING_LIGHTING_X_FRACTION

    val sanitizedFloatingLightingYFraction: Float
        get() = floatingLightingYFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: DEFAULT_FLOATING_LIGHTING_Y_FRACTION

    val sanitizedTtsPlayerDimLevel: Float
        get() = ttsPlayerDimLevel.coerceIn(MIN_TTS_PLAYER_DIM_LEVEL, MAX_TTS_PLAYER_DIM_LEVEL)

    val sanitizedTtsPlayerTransparency: Float
        get() = ttsPlayerTransparency.coerceIn(MIN_TTS_PLAYER_TRANSPARENCY, MAX_TTS_PLAYER_TRANSPARENCY)

    val sanitizedTtsPlayerBlurRadiusDp: Float
        get() = ttsPlayerBlurRadiusDp.coerceIn(MIN_TTS_PLAYER_BLUR_RADIUS_DP, MAX_TTS_PLAYER_BLUR_RADIUS_DP)

    val sanitizedTtsPlayerDepth: Float
        get() = ttsPlayerDepth.coerceIn(MIN_TTS_PLAYER_DEPTH, MAX_TTS_PLAYER_DEPTH)

    val sanitizedTtsPlayerShadow: Float
        get() = ttsPlayerShadow.coerceIn(MIN_TTS_PLAYER_SHADOW, MAX_TTS_PLAYER_SHADOW)

    val sanitizedTtsLiquidGlassDimLevel: Float
        get() = ttsLiquidGlassDimLevel.coerceIn(MIN_TTS_LIQUID_GLASS_DIM_LEVEL, MAX_TTS_LIQUID_GLASS_DIM_LEVEL)

    val sanitizedTtsLiquidGlassCornerRadiusDp: Float
        get() = ttsLiquidGlassCornerRadiusDp.coerceIn(MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP, MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP)

    val sanitizedOverlayFrostedBlurRadiusDp: Float
        get() = overlayFrostedBlurRadiusDp.coerceIn(MIN_OVERLAY_FROSTED_BLUR_RADIUS_DP, MAX_OVERLAY_FROSTED_BLUR_RADIUS_DP)

    val sanitizedOverlayFrostedDimLevel: Float
        get() = overlayFrostedDimLevel.coerceIn(MIN_OVERLAY_GLASS_DIM_LEVEL, MAX_OVERLAY_GLASS_DIM_LEVEL)

    val sanitizedOverlayFrostedTransparency: Float
        get() = overlayFrostedTransparency.coerceIn(MIN_OVERLAY_FROSTED_TRANSPARENCY, MAX_OVERLAY_FROSTED_TRANSPARENCY)

    val sanitizedOverlayLiquidBlurRadiusDp: Float
        get() = overlayLiquidBlurRadiusDp.coerceIn(MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, MAX_OVERLAY_LIQUID_BLUR_RADIUS_DP)

    val sanitizedOverlayLiquidDimLevel: Float
        get() = overlayLiquidDimLevel.coerceIn(MIN_OVERLAY_GLASS_DIM_LEVEL, MAX_OVERLAY_GLASS_DIM_LEVEL)

    val sanitizedOverlayLiquidTransparency: Float
        get() = overlayLiquidTransparency.coerceIn(MIN_OVERLAY_LIQUID_TRANSPARENCY, MAX_OVERLAY_LIQUID_TRANSPARENCY)

    val sanitizedOverlayLiquidRefractionHeightDp: Float
        get() =
            overlayLiquidRefractionHeightDp.coerceIn(
                MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
            )

    val sanitizedOverlayLiquidRefraction: Float
        get() = overlayLiquidRefraction.coerceIn(MIN_OVERLAY_LIQUID_REFRACTION, MAX_OVERLAY_LIQUID_REFRACTION)

    val sanitizedOverlayLiquidDispersion: Float
        get() = overlayLiquidDispersion.coerceIn(MIN_OVERLAY_LIQUID_DISPERSION, MAX_OVERLAY_LIQUID_DISPERSION)

    val sanitizedOverlayLiquidHighlight: Float
        get() = overlayLiquidHighlight.coerceIn(MIN_OVERLAY_LIQUID_HIGHLIGHT, MAX_OVERLAY_LIQUID_HIGHLIGHT)

    val sanitizedOverlayLiquidLensRefractionHeightDp: Float
        get() =
            overlayLiquidLensRefractionHeightDp.coerceIn(
                MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
            )

    val sanitizedOverlayLiquidLensRefraction: Float
        get() = overlayLiquidLensRefraction.coerceIn(MIN_OVERLAY_LIQUID_REFRACTION, MAX_OVERLAY_LIQUID_REFRACTION)

    val sanitizedOverlayLiquidLensDispersion: Float
        get() = overlayLiquidLensDispersion.coerceIn(MIN_OVERLAY_LIQUID_DISPERSION, MAX_OVERLAY_LIQUID_DISPERSION)

    val sanitizedOverlayLiquidLensHighlight: Float
        get() = overlayLiquidLensHighlight.coerceIn(MIN_OVERLAY_LIQUID_HIGHLIGHT, MAX_OVERLAY_LIQUID_HIGHLIGHT)

    val sanitizedOverlayLiquidWiggle: Float
        get() = overlayLiquidWiggle.coerceIn(MIN_OVERLAY_LIQUID_WIGGLE, MAX_OVERLAY_LIQUID_WIGGLE)

    val sanitizedOverlayLiquidCornerRadiusDp: Float
        get() = overlayLiquidCornerRadiusDp.coerceIn(MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP)

    val sanitizedOverlayLiquidLargeBlurRadiusDp: Float
        get() = overlayLiquidLargeBlurRadiusDp.coerceIn(MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP)

    val sanitizedOverlayLiquidLargeDimLevel: Float
        get() = overlayLiquidLargeDimLevel.coerceIn(MIN_OVERLAY_GLASS_DIM_LEVEL, MAX_OVERLAY_GLASS_DIM_LEVEL)

    val sanitizedOverlayLiquidLargeTransparency: Float
        get() = overlayLiquidLargeTransparency.coerceIn(MIN_OVERLAY_LIQUID_TRANSPARENCY, MAX_OVERLAY_LIQUID_TRANSPARENCY)

    val sanitizedOverlayLiquidLargeRefractionHeightDp: Float
        get() =
            overlayLiquidLargeRefractionHeightDp.coerceIn(
                MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
            )

    val sanitizedOverlayLiquidLargeRefraction: Float
        get() = overlayLiquidLargeRefraction.coerceIn(MIN_OVERLAY_LIQUID_REFRACTION, MAX_OVERLAY_LIQUID_REFRACTION)

    val sanitizedOverlayLiquidLargeDispersion: Float
        get() = overlayLiquidLargeDispersion.coerceIn(MIN_OVERLAY_LIQUID_DISPERSION, MAX_OVERLAY_LIQUID_DISPERSION)

    val sanitizedOverlayLiquidLargeHighlight: Float
        get() = overlayLiquidLargeHighlight.coerceIn(MIN_OVERLAY_LIQUID_HIGHLIGHT, MAX_OVERLAY_LIQUID_HIGHLIGHT)

    val sanitizedOverlayLiquidLargeCornerRadiusDp: Float
        get() = overlayLiquidLargeCornerRadiusDp.coerceIn(MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP)

    val sanitizedOverlayLiquidPopupBlurRadiusDp: Float
        get() = overlayLiquidPopupBlurRadiusDp.coerceIn(MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP)

    val sanitizedOverlayLiquidPopupTintStrength: Float
        get() = overlayLiquidPopupTintStrength.coerceIn(MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH, MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH)

    val sanitizedOverlayLiquidPopupDimLevel: Float
        get() = overlayLiquidPopupDimLevel.coerceIn(MIN_OVERLAY_GLASS_DIM_LEVEL, MAX_OVERLAY_GLASS_DIM_LEVEL)

    val sanitizedOverlayLiquidPopupRefractionHeightDp: Float
        get() =
            overlayLiquidPopupRefractionHeightDp.coerceIn(
                MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
            )

    val sanitizedOverlayLiquidPopupRefraction: Float
        get() = overlayLiquidPopupRefraction.coerceIn(MIN_OVERLAY_LIQUID_REFRACTION, MAX_OVERLAY_LIQUID_REFRACTION)

    val sanitizedOverlayLiquidPopupDispersion: Float
        get() = overlayLiquidPopupDispersion.coerceIn(MIN_OVERLAY_LIQUID_DISPERSION, MAX_OVERLAY_LIQUID_DISPERSION)

    val sanitizedOverlayLiquidPopupHighlight: Float
        get() = overlayLiquidPopupHighlight.coerceIn(MIN_OVERLAY_LIQUID_HIGHLIGHT, MAX_OVERLAY_LIQUID_HIGHLIGHT)

    val sanitizedOverlayLiquidPopupCornerRadiusDp: Float
        get() = overlayLiquidPopupCornerRadiusDp.coerceIn(MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP)

    val sanitizedPbrFullMinDurationMs: Int
        get() = pbrFullMinDurationMs.coerceIn(MIN_PBR_FULL_MIN_DURATION_MS, MAX_PBR_FULL_MIN_DURATION_MS)

    /** Resolves which live PBR/POM/AGSL effects run for a given book-open transition. */
    fun resolveBookOpenEffects(
        fromDetailPage: Boolean,
        effectiveDurationMs: Int,
        loadTier: DeviceLoadTier = DeviceLoadTier.NORMAL,
    ): ResolvedBookOpenEffects {
        if (disableAnimationUnderSystemLoad &&
            (
                loadTier == DeviceLoadTier.SEVERE ||
                    (loadTier == DeviceLoadTier.MODERATE && pbrLibraryOpenMode == BookOpenShaderMode.AUTO)
            )
        ) {
            return ResolvedBookOpenEffects(
                liveCoverPbr = false,
                coverPom = false,
                pageLightingOverlay = false,
                maxCoverRenderHeightPx = FAST_COVER_RENDER_HEIGHT_PX,
            )
        }
        if (fromDetailPage && pbrDetailFullEnabled) {
            return ResolvedBookOpenEffects(
                liveCoverPbr = true,
                coverPom = pbrPomEnabled,
                pageLightingOverlay = pageLightingOverlayEnabled,
                maxCoverRenderHeightPx = FULL_COVER_RENDER_HEIGHT_PX,
            )
        }
        val mode =
            when (pbrLibraryOpenMode) {
                BookOpenShaderMode.AUTO ->
                    if (effectiveDurationMs >= sanitizedPbrFullMinDurationMs) BookOpenShaderMode.FULL else BookOpenShaderMode.FAST
                else -> pbrLibraryOpenMode
            }
        return when (mode) {
            BookOpenShaderMode.FULL ->
                ResolvedBookOpenEffects(
                    liveCoverPbr = true,
                    coverPom = pbrPomEnabled,
                    pageLightingOverlay = pageLightingOverlayEnabled,
                    maxCoverRenderHeightPx = FULL_COVER_RENDER_HEIGHT_PX,
                )
            BookOpenShaderMode.FAST ->
                ResolvedBookOpenEffects(
                    liveCoverPbr = true,
                    coverPom = false,
                    pageLightingOverlay = false,
                    maxCoverRenderHeightPx = FAST_COVER_RENDER_HEIGHT_PX,
                )
            BookOpenShaderMode.OFF, BookOpenShaderMode.AUTO ->
                ResolvedBookOpenEffects(
                    liveCoverPbr = false,
                    coverPom = false,
                    pageLightingOverlay = false,
                    maxCoverRenderHeightPx = FAST_COVER_RENDER_HEIGHT_PX,
                )
        }
    }

    val showPbrInspectorControls: Boolean
        get() = developerOptionsEnabled && developerPbrVisualsEnabled

    val effectiveReaderOverlayGlassStyle: TtsPlayerGlassStyle
        get() =
            when (readerOverlayGlassStyle) {
                TtsPlayerGlassStyle.AUTO -> TtsPlayerGlassStyle.FROSTED
                else -> readerOverlayGlassStyle
            }

    val effectiveTtsPlayerGlassStyle: TtsPlayerGlassStyle
        get() =
            when (ttsPlayerGlassStyle) {
                TtsPlayerGlassStyle.AUTO ->
                    if (effectiveReaderOverlayGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS) {
                        TtsPlayerGlassStyle.LIQUID_GLASS
                    } else {
                        TtsPlayerGlassStyle.FROSTED
                    }
                TtsPlayerGlassStyle.LIQUID_GLASS,
                TtsPlayerGlassStyle.SOLID,
                TtsPlayerGlassStyle.FROSTED,
                -> ttsPlayerGlassStyle
            }

    fun toTtsDialogueConfig(): TtsDialogueConfig =
        TtsDialogueConfig(
            enabled = ttsAiDialogueEnabled,
            toneModulationEnabled = ttsAiToneModulationEnabled,
            backend = ttsAiBackend,
            modelId = ttsAiModelId,
            male1VoiceId = ttsVoiceMale1Id,
            male2VoiceId = ttsVoiceMale2Id,
            female1VoiceId = ttsVoiceFemale1Id,
            female2VoiceId = ttsVoiceFemale2Id,
        )

    val sanitizedLibraryGridColumns: Int
        get() = if (libraryGridColumns in MIN_LIBRARY_GRID_COLUMNS..MAX_LIBRARY_GRID_COLUMNS) libraryGridColumns else 0

    val sanitizedLibraryCoverRadiusDp: Int
        get() = libraryCoverRadiusDp.coerceIn(0, MAX_LIBRARY_COVER_RADIUS_DP)

    val sanitizedReadingStatsIdleTimeoutMinutes: Int
        get() =
            readingStatsIdleTimeoutMinutes.coerceIn(
                MIN_READING_STATS_IDLE_TIMEOUT_MINUTES,
                MAX_READING_STATS_IDLE_TIMEOUT_MINUTES,
            )

    val sanitizedReadingStatsIdleTimeoutMs: Long
        get() = sanitizedReadingStatsIdleTimeoutMinutes * 60_000L

    val sanitizedKeepScreenOnMinutes: Int
        get() = keepScreenOnMinutes.coerceAtLeast(0)

    val sanitizedAutoScrollSpeedDpPerSec: Float
        get() =
            autoScrollSpeedDpPerSec
                .takeIf { it.isFinite() }
                ?.coerceIn(MIN_AUTO_SCROLL_SPEED_DP_PER_SEC, MAX_AUTO_SCROLL_SPEED_DP_PER_SEC)
                ?: DEFAULT_AUTO_SCROLL_SPEED_DP_PER_SEC

    val sanitizedAutoScrollPageIntervalSec: Float
        get() =
            autoScrollPageIntervalSec
                .takeIf { it.isFinite() }
                ?.coerceIn(MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC, MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC)
                ?: DEFAULT_AUTO_SCROLL_PAGE_INTERVAL_SEC

    /** Returns the gesture config active for [mode] (vertical scroll defaults to all-menu). */
    fun effectiveGestureConfig(mode: ReadingMode): ReaderGestureConfig =
        if (mode == ReadingMode.CONTINUOUS_VERTICAL) {
            (verticalGestureConfig ?: ReaderGestureConfig.defaultVerticalScroll()).sanitized()
        } else {
            gestureConfig.sanitized()
        }

    fun effectiveLibraryDisplayMode(isList: Boolean): LibraryCardDisplayMode {
        val raw =
            if (isList) {
                libraryListDisplayMode ?: libraryCardDisplayMode
            } else {
                libraryCardDisplayMode
            }
        return if (raw == LibraryCardDisplayMode.CUSTOM && libraryTitleOnly && !(isList && libraryListDisplayMode != null)) {
            LibraryCardDisplayMode.TITLE_ONLY
        } else {
            raw
        }
    }

    fun effectiveLibraryItems(isList: Boolean): Set<String> =
        if (isList) {
            libraryListItems ?: libraryCardItems
        } else {
            libraryCardItems
        }

    fun activeReplacementRulesForBook(bookId: String?): List<TextReplacementRule> = textReplacementRules.filter { it.appliesToBook(bookId) }

    fun txtCharsetOverrideFor(bookId: String?): String? {
        val cleanId = bookId?.takeIf { it.isNotBlank() } ?: return null
        return txtCharsetOverrides[cleanId]?.takeIf { it.isNotBlank() }
    }

    fun withTxtCharsetOverride(
        bookId: String,
        charsetName: String?,
    ): ReaderSettings {
        val cleanId = bookId.trim()
        if (cleanId.isEmpty()) return this
        val cleanCharset = charsetName?.trim()?.takeIf { it.isNotEmpty() }
        return if (cleanCharset == null) {
            if (txtCharsetOverrides.containsKey(cleanId)) {
                copy(txtCharsetOverrides = txtCharsetOverrides - cleanId)
            } else {
                this
            }
        } else {
            copy(txtCharsetOverrides = txtCharsetOverrides + (cleanId to cleanCharset))
        }
    }

    fun withResetTxtDefaults(): ReaderSettings =
        copy(
            txtAutoReflowHardWraps = DEFAULT_TXT_AUTO_REFLOW_HARD_WRAPS,
            txtFirstLineIndentCjk = DEFAULT_TXT_FIRST_LINE_INDENT_CJK,
            txtFullWidthPunctuation = DEFAULT_TXT_FULL_WIDTH_PUNCTUATION,
            txtSmartQuotes = DEFAULT_TXT_SMART_QUOTES,
            txtCjkLatinSpacing = DEFAULT_TXT_CJK_LATIN_SPACING,
            txtChapterPageBreak = DEFAULT_TXT_CHAPTER_PAGE_BREAK,
            txtFootnotePeekEnabled = DEFAULT_TXT_FOOTNOTE_PEEK_ENABLED,
        )

    fun coverStyleFor(bookId: String): BookCoverStyle = bookCoverStyles[bookId] ?: BookCoverStyle()

    fun renderEngineModeFor(bookId: String): BookRenderEngineMode {
        val raw = bookRenderEngineModes[bookId] ?: epubRenderEngineMode
        return if (raw == BookRenderEngineMode.RUST_RENDER && !rustRenderEngineEnabled) {
            BookRenderEngineMode.AUTO
        } else {
            raw
        }
    }

    fun hasBookThemeOverride(bookId: String?): Boolean = !bookId.isNullOrBlank() && bookThemeOverrides.containsKey(bookId)

    /**
     * Resolves the effective theme settings for [bookId].
     *
     * When [bookId] has a per-book override, its color scheme, OLED Black, and paper texture
     * replace the global defaults while continuing to inherit the global Light/Dark/System mode
     * ([readerThemeMode] and [followSystemTheme]).
     */
    fun effectiveThemeForBook(bookId: String?): ReaderSettings {
        val override = bookId?.takeIf { it.isNotBlank() }?.let { bookThemeOverrides[it] } ?: return this
        return copy(
            themePreset = override.themePreset,
            customBackgroundHex = override.customBackgroundHex,
            customTextHex = override.customTextHex,
            lightBackgroundHex = override.lightBackgroundHex,
            lightTextHex = override.lightTextHex,
            darkBackgroundHex = override.darkBackgroundHex,
            darkTextHex = override.darkTextHex,
            accentColorHex = override.accentColorHex,
            activeCustomPresetId = override.activeCustomPresetId,
            oledPureBlack = override.oledPureBlack,
            backgroundTexture = override.backgroundTexture,
            backgroundTextureIntensity = override.backgroundTextureIntensity,
            paperTextureOptions =
                PaperTextureOptions(
                    scale = override.backgroundTextureScale,
                    scrollWithText = override.scrollBackgroundTextureWithText,
                ),
            activeCustomTextureId = override.activeCustomTextureId,
        )
    }

    fun withBookThemeOverride(
        bookId: String,
        override: BookThemeOverride,
    ): ReaderSettings =
        if (bookId.isBlank()) {
            this
        } else {
            copy(bookThemeOverrides = bookThemeOverrides + (bookId to override))
        }

    fun withoutBookThemeOverride(bookId: String): ReaderSettings =
        if (bookId.isBlank() || !bookThemeOverrides.containsKey(bookId)) {
            this
        } else {
            copy(bookThemeOverrides = bookThemeOverrides - bookId)
        }

    /**
     * Returns the default "Respect publisher styles" setting for [format],
     * applying per-format overrides for EPUB and AZW3 and falling back to
     * the global [publisherStyles] setting for other formats.
     */
    fun defaultPublisherStylesForFormat(format: BookFormat?): Boolean =
        when (format) {
            BookFormat.EPUB -> epubPublisherStyles
            BookFormat.AZW3 -> azw3PublisherStyles
            else -> publisherStyles
        }

    fun hasBookPublisherStyleOverride(bookId: String?): Boolean = !bookId.isNullOrBlank() && bookPublisherStyleOverrides.containsKey(bookId)

    /**
     * Resolves the effective "Respect publisher styles" setting for [bookId] and [format]:
     * per-book override if present, otherwise [defaultPublisherStylesForFormat].
     */
    fun publisherStylesFor(
        bookId: String?,
        format: BookFormat?,
    ): Boolean {
        val override = bookId?.takeIf { it.isNotBlank() }?.let { bookPublisherStyleOverrides[it] }
        return override ?: defaultPublisherStylesForFormat(format)
    }

    /**
     * Updates "Respect publisher styles" for a specific book (or globally when [bookId] is null/blank).
     *
     * When [enabled] matches [defaultPublisherStylesForFormat] for [format], any per-book override
     * is removed (stored as absent/`null`) so the book returns to inheriting the default.
     */
    fun withPublisherStylesForBook(
        bookId: String?,
        format: BookFormat?,
        enabled: Boolean,
    ): ReaderSettings {
        val cleanId = bookId?.takeIf { it.isNotBlank() }
        if (cleanId == null) {
            return copy(publisherStyles = enabled)
        }
        val defaultForFormat = defaultPublisherStylesForFormat(format)
        return if (enabled == defaultForFormat) {
            if (bookPublisherStyleOverrides.containsKey(cleanId)) {
                copy(bookPublisherStyleOverrides = bookPublisherStyleOverrides - cleanId)
            } else {
                this
            }
        } else {
            copy(bookPublisherStyleOverrides = bookPublisherStyleOverrides + (cleanId to enabled))
        }
    }

    /**
     * Resolves all effective per-book settings (theme overrides + publisher style override/format default).
     */
    fun effectiveSettingsForBook(
        bookId: String?,
        format: BookFormat?,
    ): ReaderSettings =
        effectiveThemeForBook(bookId).copy(
            publisherStyles = publisherStylesFor(bookId, format),
        )

    val coverLightConfig: CoverLightConfig
        get() =
            CoverLightConfig(
                x = coverLightX,
                y = coverLightY,
                z = coverLightZ,
                intensity = coverLightIntensity,
                warmth = coverLightWarmth,
            ).sanitized()

    fun effectiveLibraryFrameMode(isList: Boolean): LibraryCardFrameMode =
        if (isList) {
            libraryListFrameMode ?: libraryCardFrameMode
        } else {
            libraryCardFrameMode
        }

    val sanitizedPageTurnSoundVolume: Float
        get() =
            pageTurnSoundVolume
                .takeIf { it.isFinite() }
                ?.coerceIn(MIN_PAGE_TURN_SOUND_VOLUME, MAX_PAGE_TURN_SOUND_VOLUME)
                ?: DEFAULT_PAGE_TURN_SOUND_VOLUME

    val sanitizedPageTurnSpeedMultiplier: Float
        get() =
            pageTurnSpeedMultiplier
                .takeIf { it.isFinite() }
                ?.coerceIn(MIN_PAGE_TURN_SPEED_MULTIPLIER, MAX_PAGE_TURN_SPEED_MULTIPLIER)
                ?: DEFAULT_PAGE_TURN_SPEED_MULTIPLIER

    val sanitizedBookAnimationSpeedMultiplier: Float
        get() = snapBookAnimationSpeedMultiplier(bookAnimationSpeedMultiplier)

    val bookGridListDurationMs: Int
        get() = kotlin.math.round(BookAnimationSpeed.STANDARD.baseDurationMs / sanitizedBookAnimationSpeedMultiplier).toInt()

    val bookSpineDurationMs: Int
        get() = BookAnimationSpeed.spineDurationFor(bookGridListDurationMs)

    val bookPageFlipDurationMs: Int
        get() = BookAnimationSpeed.pageFlipDurationFor(bookGridListDurationMs)

    val useHighResBookOpenCover: Boolean
        get() = bookOpenRenderQuality.useHighResCover(bookGridListDurationMs)

    companion object {
        const val MIN_PAGE_TURN_SOUND_VOLUME = 0.05f
        const val MAX_PAGE_TURN_SOUND_VOLUME = 1.0f
        const val DEFAULT_PAGE_TURN_SOUND_VOLUME = 0.50f

        const val MIN_PAGE_TURN_SPEED_MULTIPLIER = 0.1f
        const val MAX_PAGE_TURN_SPEED_MULTIPLIER = 2.5f
        const val DEFAULT_PAGE_TURN_SPEED_MULTIPLIER = 1.0f

        const val MIN_BOOK_ANIMATION_SPEED_MULTIPLIER = 0.4f
        const val MAX_BOOK_ANIMATION_SPEED_MULTIPLIER = 2.5f
        const val DEFAULT_BOOK_ANIMATION_SPEED_MULTIPLIER = 1.0f
        const val MIN_PBR_FULL_MIN_DURATION_MS = 300
        const val MAX_PBR_FULL_MIN_DURATION_MS = 1500
        const val DEFAULT_PBR_FULL_MIN_DURATION_MS = 650
        const val FULL_COVER_RENDER_HEIGHT_PX = 1920f
        const val FAST_COVER_RENDER_HEIGHT_PX = 1080f
        const val POM_MIN_WEIGHT = 0.35f
        val BOOK_ANIMATION_SPEED_STOPS: List<Float> =
            listOf(0.4f, 0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f)
        val BOOK_ANIMATION_SPEED_DEFAULT_INDEX: Int =
            BOOK_ANIMATION_SPEED_STOPS.indexOf(DEFAULT_BOOK_ANIMATION_SPEED_MULTIPLIER)
        val BOOK_ANIMATION_SPEED_STEPS: Int = BOOK_ANIMATION_SPEED_STOPS.size - 2

        fun bookAnimationSpeedStopIndex(multiplier: Float): Int {
            val safe = multiplier.takeIf { it.isFinite() } ?: DEFAULT_BOOK_ANIMATION_SPEED_MULTIPLIER
            var bestIndex = BOOK_ANIMATION_SPEED_DEFAULT_INDEX
            var bestDist = Float.POSITIVE_INFINITY
            BOOK_ANIMATION_SPEED_STOPS.forEachIndexed { index, stop ->
                val dist = kotlin.math.abs(safe - stop)
                if (dist < bestDist) {
                    bestDist = dist
                    bestIndex = index
                }
            }
            return bestIndex
        }

        fun snapBookAnimationSpeedMultiplier(multiplier: Float): Float = BOOK_ANIMATION_SPEED_STOPS[bookAnimationSpeedStopIndex(multiplier)]

        const val MIN_TEXTURE_INTENSITY = 0.05f
        const val MAX_TEXTURE_INTENSITY = 1.0f
        const val DEFAULT_TEXTURE_INTENSITY = 0.35f

        const val MIN_TEXTURE_SCALE = 0.4f
        const val MAX_TEXTURE_SCALE = 1.8f
        const val DEFAULT_TEXTURE_SCALE = 0.75f

        const val MIN_EXTRA_DIM_LEVEL = 0.05f
        const val MAX_EXTRA_DIM_LEVEL = 0.80f
        const val DEFAULT_EXTRA_DIM_LEVEL = 0.35f

        const val MIN_NIGHT_WARMTH_LEVEL = 0.05f
        const val MAX_NIGHT_WARMTH_LEVEL = 0.80f
        const val DEFAULT_NIGHT_WARMTH_LEVEL = 0.40f

        const val DEFAULT_FLOATING_LIGHTING_X_FRACTION = 0f
        const val DEFAULT_FLOATING_LIGHTING_Y_FRACTION = 0.5f

        const val MIN_TTS_PLAYER_DIM_LEVEL = 0.0f
        const val MAX_TTS_PLAYER_DIM_LEVEL = 0.75f
        const val DEFAULT_TTS_PLAYER_DIM_LEVEL = 0.50f

        const val MIN_TTS_PLAYER_TRANSPARENCY = 0.0f
        const val MAX_TTS_PLAYER_TRANSPARENCY = 0.80f
        const val DEFAULT_TTS_PLAYER_TRANSPARENCY = 0.60f

        const val MIN_TTS_PLAYER_BLUR_RADIUS_DP = 0f
        const val MAX_TTS_PLAYER_BLUR_RADIUS_DP = 40f
        const val DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP = 22f

        const val MIN_TTS_PLAYER_DEPTH = 0.0f
        const val MAX_TTS_PLAYER_DEPTH = 1.0f
        const val DEFAULT_TTS_PLAYER_DEPTH = 0.0f

        const val MIN_TTS_PLAYER_SHADOW = 0.0f
        const val MAX_TTS_PLAYER_SHADOW = 1.0f
        const val DEFAULT_TTS_PLAYER_SHADOW = 0.35f

        const val MIN_TTS_LIQUID_GLASS_DIM_LEVEL = 0.0f
        const val MAX_TTS_LIQUID_GLASS_DIM_LEVEL = 0.75f
        const val DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL = 0.35f

        const val MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP = 8f
        const val MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP = 32f
        const val DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP = 24f

        const val MIN_OVERLAY_GLASS_DIM_LEVEL = 0.0f
        const val MAX_OVERLAY_GLASS_DIM_LEVEL = 0.75f

        const val MIN_OVERLAY_FROSTED_BLUR_RADIUS_DP = 8f
        const val MAX_OVERLAY_FROSTED_BLUR_RADIUS_DP = 40f
        const val DEFAULT_OVERLAY_FROSTED_BLUR_RADIUS_DP = 22f
        const val DEFAULT_OVERLAY_FROSTED_DIM_LEVEL = 0.12f
        const val MIN_OVERLAY_FROSTED_TRANSPARENCY = 0.0f
        const val MAX_OVERLAY_FROSTED_TRANSPARENCY = 1.0f
        const val DEFAULT_OVERLAY_FROSTED_TRANSPARENCY = 0.28f

        const val DEFAULT_OVERLAY_GLASS_TINT_HEX = "THEME"
        const val DEFAULT_OVERLAY_LIQUID_POPUP_TINT_HEX = "THEME"

        const val MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP = 0f
        const val MAX_OVERLAY_LIQUID_BLUR_RADIUS_DP = 32f
        const val DEFAULT_OVERLAY_LIQUID_BLUR_RADIUS_DP = 2f
        const val DEFAULT_OVERLAY_LIQUID_DIM_LEVEL = 0.0f
        const val MIN_OVERLAY_LIQUID_TRANSPARENCY = 0.0f
        const val MAX_OVERLAY_LIQUID_TRANSPARENCY = 1.0f
        const val DEFAULT_OVERLAY_LIQUID_TRANSPARENCY = 0.65f
        const val MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP = 0f
        const val MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP = 32f
        const val DEFAULT_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP = 20f
        const val MIN_OVERLAY_LIQUID_REFRACTION = 0.0f
        const val MAX_OVERLAY_LIQUID_REFRACTION = 1.0f
        const val DEFAULT_OVERLAY_LIQUID_REFRACTION = 0.60f
        const val MIN_OVERLAY_LIQUID_DISPERSION = 0.0f
        const val MAX_OVERLAY_LIQUID_DISPERSION = 1.0f
        const val DEFAULT_OVERLAY_LIQUID_DISPERSION = 0.02f
        const val MIN_OVERLAY_LIQUID_HIGHLIGHT = 0.0f
        const val MAX_OVERLAY_LIQUID_HIGHLIGHT = 1.5f
        const val DEFAULT_OVERLAY_LIQUID_HIGHLIGHT = 0.75f
        const val DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP = 20f
        const val DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION = 0.15f
        const val DEFAULT_OVERLAY_LIQUID_LENS_DISPERSION = 0.02f
        const val DEFAULT_OVERLAY_LIQUID_LENS_HIGHLIGHT = 0.85f
        const val MIN_OVERLAY_LIQUID_WIGGLE = 0.0f
        const val MAX_OVERLAY_LIQUID_WIGGLE = 1.0f
        const val DEFAULT_OVERLAY_LIQUID_WIGGLE = 0.55f
        const val MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP = 8f
        const val MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP = 32f
        const val DEFAULT_OVERLAY_LIQUID_CORNER_RADIUS_DP = 24f
        const val MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP = 40f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP = 10f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_DIM_LEVEL = 0.18f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_TRANSPARENCY = 0.64f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP = 10f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION = 0.66f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_DISPERSION = 0.0f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_HIGHLIGHT = 0.65f
        const val DEFAULT_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP = 24f
        const val MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH = 0.0f
        const val MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH = 0.95f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP = 18f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_TINT_STRENGTH = 0.60f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_DIM_LEVEL = 0.0f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP = 10f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION = 0.30f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_DISPERSION = 0.0f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_HIGHLIGHT = 0.75f
        const val DEFAULT_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP = 24f

        const val MIN_LIBRARY_GRID_COLUMNS = 2
        const val MAX_LIBRARY_GRID_COLUMNS = 4
        const val DEFAULT_LIBRARY_COVER_RADIUS_DP = 10
        const val MAX_LIBRARY_COVER_RADIUS_DP = 20

        val DEFAULT_LIBRARY_CARD_ITEMS: Set<String> =
            setOf("title", "author", "format", "status")
        val ALL_LIBRARY_CARD_ITEMS: Set<String> =
            setOf("title", "author", "format", "status", "progress", "read_time")
        val DEFAULT_LIBRARY_BAR_ITEMS: Set<String> =
            setOf("collections", "sources", "settings")
        val DEFAULT_READER_BOTTOM_BAR_ITEMS: List<String> =
            listOf("chapters", "style", "lighting", "voice")
        val DEFAULT_READER_TOP_BAR_ITEMS: List<String> =
            listOf("search", "bookmark")
        val DEFAULT_READER_HIDDEN_CONTROLS: Set<String> = emptySet()
        val DEFAULT_CURATED_FONTS: List<String> =
            listOf("System Serif", "System Sans", "Literata", "Monospace")
        const val MIN_FONT_SCALE = 0.6f
        const val MAX_FONT_SCALE = 2.5f
        const val DEFAULT_FONT_SCALE = 1.0f

        const val MIN_FONT_WEIGHT = 100
        const val MAX_FONT_WEIGHT = 900
        const val DEFAULT_FONT_WEIGHT = 400

        const val MIN_HEADING_SIZE_SCALE = 1.0f
        const val MAX_HEADING_SIZE_SCALE = 2.0f
        const val DEFAULT_HEADING_SIZE_SCALE = 1.28f

        const val MAX_CHAPTER_TITLE_TOP_MARGIN_LINES = 6.0f
        const val DEFAULT_CHAPTER_TITLE_TOP_MARGIN_LINES = 2.0f
        const val MAX_CHAPTER_TITLE_BOTTOM_MARGIN_LINES = 4.0f
        const val DEFAULT_CHAPTER_TITLE_BOTTOM_MARGIN_LINES = 0.5f

        const val MIN_LINE_HEIGHT = 1.0f
        const val MAX_LINE_HEIGHT = 2.5f
        const val DEFAULT_LINE_HEIGHT = 1.5f

        const val MAX_PARAGRAPH_SPACING = 2.5f
        const val DEFAULT_PARAGRAPH_SPACING = 0.5f

        const val MIN_LETTER_SPACING = -0.05f
        const val MAX_LETTER_SPACING = 0.25f

        const val MIN_MARGIN_DP = 0
        const val MAX_MARGIN_DP = 64
        const val DEFAULT_HORIZONTAL_MARGIN_DP = 20
        const val DEFAULT_VERTICAL_MARGIN_DP = 16

        const val DEFAULT_TXT_AUTO_REFLOW_HARD_WRAPS = true
        const val DEFAULT_TXT_FIRST_LINE_INDENT_CJK = false
        const val DEFAULT_TXT_FULL_WIDTH_PUNCTUATION = false
        const val DEFAULT_TXT_SMART_QUOTES = false
        const val DEFAULT_TXT_CJK_LATIN_SPACING = true
        const val DEFAULT_TXT_CHAPTER_PAGE_BREAK = true
        const val DEFAULT_TXT_FOOTNOTE_PEEK_ENABLED = true
        const val DEFAULT_RUST_RENDER_ENGINE_ENABLED = false
        const val MIN_AUTO_SCROLL_SPEED_DP_PER_SEC = 10f
        const val MAX_AUTO_SCROLL_SPEED_DP_PER_SEC = 200f
        const val DEFAULT_AUTO_SCROLL_SPEED_DP_PER_SEC = 40f

        const val MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC = 2f
        const val MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC = 60f
        const val DEFAULT_AUTO_SCROLL_PAGE_INTERVAL_SEC = 12f

        const val MIN_READING_STATS_IDLE_TIMEOUT_MINUTES = 1
        const val MAX_READING_STATS_IDLE_TIMEOUT_MINUTES = 30
        const val DEFAULT_READING_STATS_IDLE_TIMEOUT_MINUTES = 5
        val READING_STATS_IDLE_TIMEOUT_OPTIONS: List<Int> = listOf(2, 5, 10, 15)

        private val hexRegex = Regex("^#[0-9A-Fa-f]{6}$")

        fun isValidHexColor(value: String): Boolean = hexRegex.matches(value.trim())

        fun normalizeHexColor(
            value: String,
            fallback: String,
        ): String {
            val trimmed = value.trim()
            val candidate = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
            return if (hexRegex.matches(candidate)) candidate.uppercase() else fallback
        }
    }
}

/** Where an enabled external `ACTION_PROCESS_TEXT` dictionary app should appear in the reader. */
enum class ExternalDictionaryPlacement {
    BOTH,
    POPUP_ONLY,
    DEFINE_ONLY,
    ;

    val showInPopup: Boolean
        get() = this == BOTH || this == POPUP_ONLY

    val showInDefine: Boolean
        get() = this == BOTH || this == DEFINE_ONLY
}

object ExternalDictionaryPlacementCodec {
    private const val RECORD_SEP = "\n"
    private const val FIELD_SEP = "\t"

    fun encodeMap(map: Map<String, ExternalDictionaryPlacement>): String =
        map.entries
            .filter { (k, _) -> k.isNotBlank() }
            .joinToString(RECORD_SEP) { (appId, placement) ->
                "${appId.replace(FIELD_SEP, "").replace(RECORD_SEP, "")}$FIELD_SEP${placement.name}"
            }

    fun decodeMap(raw: String?): Map<String, ExternalDictionaryPlacement> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, ExternalDictionaryPlacement>()
        for (line in raw.split(RECORD_SEP)) {
            val parts = line.split(FIELD_SEP)
            if (parts.size < 2) continue
            val appId = parts[0].trim()
            if (appId.isEmpty()) continue
            val placement = runCatching { ExternalDictionaryPlacement.valueOf(parts[1].trim()) }.getOrNull() ?: continue
            out[appId] = placement
        }
        return out
    }
}

object DictionaryPackLanguageCodec {
    private const val RECORD_SEP = "\n"
    private const val FIELD_SEP = "\t"

    fun encodeMap(map: Map<String, String>): String =
        map.entries
            .mapNotNull { (packId, lang) ->
                val cleanId = packId.replace(FIELD_SEP, "").replace(RECORD_SEP, "").trim()
                val cleanLang =
                    lang
                        .replace(FIELD_SEP, "")
                        .replace(RECORD_SEP, "")
                        .trim()
                        .lowercase()
                if (cleanId.isEmpty() || cleanLang.isEmpty()) null else "$cleanId$FIELD_SEP$cleanLang"
            }.joinToString(RECORD_SEP)

    fun decodeMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (line in raw.split(RECORD_SEP)) {
            val parts = line.split(FIELD_SEP)
            if (parts.size < 2) continue
            val packId = parts[0].trim()
            val lang = parts[1].trim().lowercase()
            if (packId.isEmpty() || lang.isEmpty()) continue
            out[packId] = lang
        }
        return out
    }
}

/**
 * Compact, lossless serialization for `Map<String, String>` per-book TXT overrides
 * (such as charset overrides and serialized manual TOC overrides).
 *
 * Format: newline-delimited `escapedKey\tescapedValue` entries.
 */
object TxtStringMapCodec {
    fun encodeMap(overrides: Map<String, String>): String {
        if (overrides.isEmpty()) return ""
        return overrides.entries
            .filter { it.key.isNotBlank() }
            .sortedBy { it.key }
            .joinToString("\n") { (key, value) ->
                "${escape(key)}\t${escape(value)}"
            }
    }

    fun decodeMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val tabIndex = line.indexOf('\t')
            if (tabIndex <= 0) continue
            val key = unescape(line.substring(0, tabIndex))
            if (key.isBlank()) continue
            val value = unescape(line.substring(tabIndex + 1))
            result[key] = value
        }
        return result
    }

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
                i++
            }
        }
        return out.toString()
    }
}

/**
 * Resolves the effective display language code for a built-in/custom dictionary pack.
 *
 * Precedence: per-pack override -> global preferred definition language -> interface language
 * -> first language supported by the pack.
 */
fun resolveDictionaryPackLanguage(
    packId: String,
    supportedLanguages: List<String>,
    packLanguages: Map<String, String>,
    preferredDefinitionLanguage: String,
    interfaceLanguageTag: String,
): String {
    fun baseSubtag(raw: String): String =
        raw
            .trim()
            .lowercase()
            .substringBefore('-')
            .substringBefore('_')

    fun matchSupported(candidate: String?): String? {
        val clean = candidate?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val candidateBase = baseSubtag(clean)
        if (supportedLanguages.isEmpty()) return candidateBase
        return supportedLanguages.firstOrNull { it.equals(clean, ignoreCase = true) }
            ?: supportedLanguages.firstOrNull { baseSubtag(it) == candidateBase }
    }

    return matchSupported(packLanguages[packId])
        ?: matchSupported(preferredDefinitionLanguage)
        ?: matchSupported(interfaceLanguageTag)
        ?: supportedLanguages.firstOrNull()
        ?: preferredDefinitionLanguage.trim().ifBlank {
            interfaceLanguageTag.trim().ifBlank { "en" }
        }
}
