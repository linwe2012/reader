package com.linleon.reader.core.database.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.BookAnimationSpeed
import com.linleon.reader.model.BookCoverStyleCodec
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookOpenRenderQuality
import com.linleon.reader.model.BookOpenShaderMode
import com.linleon.reader.model.BookPublisherStyleOverrideCodec
import com.linleon.reader.model.BookRenderEngineMode
import com.linleon.reader.model.BookRenderEngineModeCodec
import com.linleon.reader.model.BookThemeOverrideCodec
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.CustomBackgroundTexture
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.CustomThemePreset
import com.linleon.reader.model.FooterTimeFormat
import com.linleon.reader.model.LibraryBookShadow
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
import com.linleon.reader.model.LibraryCoverRatio
import com.linleon.reader.model.LibraryProgressStyle
import com.linleon.reader.model.LibrarySpineWidth
import com.linleon.reader.model.LibraryTitleBarMode
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.PublisherColorMode
import com.linleon.reader.model.ReaderGestureCodec
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextReplacementRuleCodec
import com.linleon.reader.model.TtsCloudConfig
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TxtStringMapCodec
import com.linleon.reader.model.VolumeKeyAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.readerSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "reader_settings",
)

class DataStoreReaderSettingsRepository(
    private val dataStore: DataStore<Preferences>,
) : ReaderSettingsRepository {
    constructor(context: Context) : this(context.readerSettingsDataStore)

    override val settings: Flow<ReaderSettings> = dataStore.data.map(::fromPreferences)

    override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        dataStore.edit { prefs ->
            val updated = transform(fromPreferences(prefs))
            writePreferences(prefs, updated)
        }
    }

    override suspend fun registerCustomFont(font: CustomFont) {
        update { current ->
            val filtered = current.customFonts.filterNot { it.id == font.id }
            current.copy(
                customFonts = filtered + font,
                customFontId = font.id,
                fontFamily = font.displayName,
                publisherStyles = false,
            )
        }
    }

    override suspend fun removeCustomFont(fontId: String) {
        update { current ->
            val remaining = current.customFonts.filterNot { it.id == fontId }
            val nextSelected = if (current.customFontId == fontId) null else current.customFontId
            current.copy(
                customFonts = remaining,
                customFontId = nextSelected,
            )
        }
    }

    private fun fromPreferences(prefs: Preferences): ReaderSettings {
        val defaults = ReaderSettings()
        val resolvedReaderGlassStyle =
            prefs[KEY_READER_OVERLAY_GLASS_STYLE]
                ?.let { runCatching { TtsPlayerGlassStyle.valueOf(it) }.getOrNull() }
                ?: when (prefs[KEY_READER_OVERLAY_BLUR_ENABLED]) {
                    true -> TtsPlayerGlassStyle.FROSTED
                    false -> TtsPlayerGlassStyle.SOLID
                    null -> defaults.readerOverlayGlassStyle
                }
        val resolvedTtsGlassStyle =
            prefs[KEY_TTS_PLAYER_GLASS_STYLE]
                ?.let { runCatching { TtsPlayerGlassStyle.valueOf(it) }.getOrNull() }
                ?: when (prefs[KEY_TTS_OVERLAY_BLUR_ENABLED]) {
                    false -> TtsPlayerGlassStyle.SOLID
                    true -> TtsPlayerGlassStyle.FROSTED
                    null -> defaults.ttsPlayerGlassStyle
                }
        return ReaderSettings(
            themePreset =
                prefs[KEY_THEME_PRESET]
                    ?.let { runCatching { ReaderThemePreset.valueOf(it) }.getOrNull() }
                    ?: defaults.themePreset,
            followSystemTheme = prefs[KEY_FOLLOW_SYSTEM_THEME] ?: defaults.followSystemTheme,
            readerThemeMode =
                prefs[KEY_READER_THEME_MODE]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() },
            customBackgroundHex = prefs[KEY_CUSTOM_BG] ?: defaults.customBackgroundHex,
            customTextHex = prefs[KEY_CUSTOM_TEXT] ?: defaults.customTextHex,
            lightBackgroundHex = prefs[KEY_LIGHT_BG]?.takeIf { ReaderSettings.isValidHexColor(it) },
            lightTextHex = prefs[KEY_LIGHT_TEXT]?.takeIf { ReaderSettings.isValidHexColor(it) },
            darkBackgroundHex = prefs[KEY_DARK_BG]?.takeIf { ReaderSettings.isValidHexColor(it) },
            darkTextHex = prefs[KEY_DARK_TEXT]?.takeIf { ReaderSettings.isValidHexColor(it) },
            oledPureBlack = prefs[KEY_OLED_PURE_BLACK] ?: defaults.oledPureBlack,
            backgroundTexture =
                prefs[KEY_BG_TEXTURE]
                    ?.let { runCatching { BackgroundTexture.valueOf(it) }.getOrNull() }
                    ?: defaults.backgroundTexture,
            backgroundTextureIntensity = prefs[KEY_BG_TEXTURE_INTENSITY] ?: defaults.backgroundTextureIntensity,
            paperTextureOptions =
                com.linleon.reader.model.PaperTextureOptions(
                    scale = prefs[KEY_BG_TEXTURE_SCALE] ?: defaults.backgroundTextureScale,
                    scrollWithText =
                        prefs[KEY_BG_TEXTURE_SCROLL_WITH_TEXT] ?: defaults.scrollBackgroundTextureWithText,
                ),
            customBackgroundTextures = decodeCustomTextures(prefs[KEY_CUSTOM_BG_TEXTURES].orEmpty()),
            activeCustomTextureId = prefs[KEY_ACTIVE_CUSTOM_TEXTURE_ID]?.takeIf { it.isNotBlank() },
            savedThemePresets = decodeThemePresets(prefs[KEY_SAVED_THEME_PRESETS].orEmpty()),
            activeCustomPresetId = prefs[KEY_ACTIVE_CUSTOM_PRESET_ID]?.takeIf { it.isNotBlank() },
            brightnessOverride = prefs[KEY_BRIGHTNESS]?.takeIf { it >= 0f },
            extraDimEnabled = prefs[KEY_EXTRA_DIM_ENABLED] ?: defaults.extraDimEnabled,
            extraDimLevel = prefs[KEY_EXTRA_DIM_LEVEL] ?: defaults.extraDimLevel,
            nightWarmthEnabled = prefs[KEY_NIGHT_WARMTH_ENABLED] ?: defaults.nightWarmthEnabled,
            nightWarmthLevel = prefs[KEY_NIGHT_WARMTH_LEVEL] ?: defaults.nightWarmthLevel,
            publisherStyles = prefs[KEY_PUBLISHER_STYLES] ?: defaults.publisherStyles,
            epubPublisherStyles = prefs[KEY_EPUB_PUBLISHER_STYLES] ?: defaults.epubPublisherStyles,
            azw3PublisherStyles = prefs[KEY_AZW3_PUBLISHER_STYLES] ?: defaults.azw3PublisherStyles,
            publisherColorMode =
                prefs[KEY_PUBLISHER_COLOR_MODE]
                    ?.let { runCatching { PublisherColorMode.valueOf(it) }.getOrNull() }
                    ?: defaults.publisherColorMode,
            fontFamily = prefs[KEY_FONT_FAMILY] ?: defaults.fontFamily,
            customFontId = prefs[KEY_CUSTOM_FONT_ID]?.takeIf { it.isNotBlank() },
            curatedFontFamilies =
                prefs[KEY_CURATED_FONT_FAMILIES]
                    ?.split(FONT_RECORD_SEP)
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinct()
                    ?.ifEmpty { defaults.curatedFontFamilies }
                    ?: defaults.curatedFontFamilies,
            fontSizeScale = prefs[KEY_FONT_SIZE_SCALE] ?: defaults.fontSizeScale,
            fontWeight = prefs[KEY_FONT_WEIGHT] ?: defaults.fontWeight,
            headingBold = prefs[KEY_HEADING_BOLD] ?: defaults.headingBold,
            headingSizeScale = prefs[KEY_HEADING_SIZE_SCALE] ?: defaults.headingSizeScale,
            chapterTitleTopMarginLines =
                prefs[KEY_CHAPTER_TITLE_TOP_MARGIN_LINES] ?: defaults.chapterTitleTopMarginLines,
            chapterTitleBottomMarginLines =
                prefs[KEY_CHAPTER_TITLE_BOTTOM_MARGIN_LINES] ?: defaults.chapterTitleBottomMarginLines,
            lineHeight = prefs[KEY_LINE_HEIGHT] ?: defaults.lineHeight,
            paragraphSpacingEm = prefs[KEY_PARAGRAPH_SPACING] ?: defaults.paragraphSpacingEm,
            letterSpacingEm = prefs[KEY_LETTER_SPACING] ?: defaults.letterSpacingEm,
            horizontalMarginDp = prefs[KEY_HORIZONTAL_MARGIN] ?: defaults.horizontalMarginDp,
            verticalMarginDp = prefs[KEY_VERTICAL_MARGIN] ?: defaults.verticalMarginDp,
            textAlignment =
                prefs[KEY_TEXT_ALIGNMENT]
                    ?.let { runCatching { TextAlignment.valueOf(it) }.getOrNull() }
                    ?: defaults.textAlignment,
            hyphenation = prefs[KEY_HYPHENATION] ?: defaults.hyphenation,
            wrapCodeBlocks = prefs[KEY_WRAP_CODE_BLOCKS] ?: defaults.wrapCodeBlocks,
            chineseScriptMode =
                prefs[KEY_CHINESE_SCRIPT_MODE]
                    ?.let { runCatching { ChineseScriptMode.valueOf(it) }.getOrNull() }
                    ?: defaults.chineseScriptMode,
            textReplacementRules = TextReplacementRuleCodec.decode(prefs[KEY_TEXT_REPLACEMENT_RULES]),
            txtAutoReflowHardWraps = prefs[KEY_TXT_AUTO_REFLOW_HARD_WRAPS] ?: defaults.txtAutoReflowHardWraps,
            txtFirstLineIndentCjk = prefs[KEY_TXT_FIRST_LINE_INDENT_CJK] ?: defaults.txtFirstLineIndentCjk,
            txtFullWidthPunctuation = prefs[KEY_TXT_FULL_WIDTH_PUNCTUATION] ?: defaults.txtFullWidthPunctuation,
            txtSmartQuotes = prefs[KEY_TXT_SMART_QUOTES] ?: defaults.txtSmartQuotes,
            txtCjkLatinSpacing = prefs[KEY_TXT_CJK_LATIN_SPACING] ?: defaults.txtCjkLatinSpacing,
            txtChapterPageBreak = prefs[KEY_TXT_CHAPTER_PAGE_BREAK] ?: defaults.txtChapterPageBreak,
            txtFootnotePeekEnabled = prefs[KEY_TXT_FOOTNOTE_PEEK_ENABLED] ?: defaults.txtFootnotePeekEnabled,
            txtCharsetOverrides = TxtStringMapCodec.decodeMap(prefs[KEY_TXT_CHARSET_OVERRIDES]),
            txtTocOverrides = TxtStringMapCodec.decodeMap(prefs[KEY_TXT_TOC_OVERRIDES]),
            columnMode =
                prefs[KEY_COLUMN_MODE]
                    ?.let { runCatching { ColumnMode.valueOf(it) }.getOrNull() }
                    ?: defaults.columnMode,
            readingMode =
                prefs[KEY_READING_MODE]
                    ?.let { runCatching { ReadingMode.valueOf(it) }.getOrNull() }
                    ?: defaults.readingMode,
            comicReadingMode =
                prefs[KEY_COMIC_READING_MODE]
                    ?.let { runCatching { ReadingMode.valueOf(it) }.getOrNull() }
                    ?: defaults.comicReadingMode,
            comicReadingDirectionRtl =
                prefs[KEY_COMIC_READING_DIRECTION_RTL] ?: defaults.comicReadingDirectionRtl,
            volumeKeyNavigation = prefs[KEY_VOLUME_KEYS] ?: defaults.volumeKeyNavigation,
            rememberJumpPosition = prefs[KEY_REMEMBER_JUMP_POSITION] ?: defaults.rememberJumpPosition,
            gestureConfig =
                prefs[KEY_GESTURE_CONFIG]
                    ?.let(ReaderGestureCodec::decode)
                    ?: ReaderGestureConfig(
                        volumeKeyAction =
                            if (prefs[KEY_VOLUME_KEYS] ?: defaults.volumeKeyNavigation) {
                                VolumeKeyAction.PAGE_TURN
                            } else {
                                VolumeKeyAction.SYSTEM_VOLUME
                            },
                    ),
            verticalGestureConfig =
                prefs[KEY_VERTICAL_GESTURE_CONFIG]
                    ?.takeIf { it.isNotBlank() }
                    ?.let(ReaderGestureCodec::decode),
            animatePageTurns = prefs[KEY_ANIMATE_TURNS] ?: defaults.animatePageTurns,
            pageTurnStyle =
                prefs[KEY_PAGE_TURN_STYLE]
                    ?.let { runCatching { PageTurnStyle.valueOf(it) }.getOrNull() }
                    ?: if (prefs[KEY_ANIMATE_TURNS] == false) {
                        PageTurnStyle.NONE
                    } else {
                        defaults.pageTurnStyle
                    },
            pageTurnSoundEnabled =
                prefs[KEY_PAGE_TURN_SOUND_ENABLED] ?: defaults.pageTurnSoundEnabled,
            pageTurnSoundVolume =
                prefs[KEY_PAGE_TURN_SOUND_VOLUME] ?: defaults.pageTurnSoundVolume,
            pageTurnBackFaceTextEnabled =
                prefs[KEY_PAGE_TURN_BACK_FACE_TEXT_ENABLED] ?: defaults.pageTurnBackFaceTextEnabled,
            pageTurnSpeedMultiplier =
                prefs[KEY_PAGE_TURN_SPEED_MULTIPLIER] ?: defaults.pageTurnSpeedMultiplier,
            animateBookOpenTransition =
                prefs[KEY_ANIMATE_BOOK_OPEN_TRANSITION] ?: defaults.animateBookOpenTransition,
            bookAnimationSpeed =
                prefs[KEY_BOOK_ANIMATION_SPEED]
                    ?.let { runCatching { BookAnimationSpeed.valueOf(it) }.getOrNull() }
                    ?: defaults.bookAnimationSpeed,
            bookAnimationSpeedMultiplier =
                prefs[KEY_BOOK_ANIMATION_SPEED_MULTIPLIER]
                    ?: prefs[KEY_BOOK_ANIMATION_SPEED]
                        ?.let { runCatching { BookAnimationSpeed.valueOf(it) }.getOrNull() }
                        ?.let(BookAnimationSpeed::defaultMultiplierFor)
                    ?: defaults.bookAnimationSpeedMultiplier,
            bookDepthEffectEnabled =
                prefs[KEY_BOOK_DEPTH_EFFECT_ENABLED] ?: defaults.bookDepthEffectEnabled,
            bookOpenRenderQuality =
                prefs[KEY_BOOK_OPEN_RENDER_QUALITY]
                    ?.let { runCatching { BookOpenRenderQuality.valueOf(it) }.getOrNull() }
                    ?: defaults.bookOpenRenderQuality,
            pbrLibraryOpenMode =
                prefs[KEY_PBR_LIBRARY_OPEN_MODE]
                    ?.let { runCatching { BookOpenShaderMode.valueOf(it) }.getOrNull() }
                    ?: defaults.pbrLibraryOpenMode,
            pbrDetailFullEnabled = prefs[KEY_PBR_DETAIL_FULL_ENABLED] ?: defaults.pbrDetailFullEnabled,
            pbrPomEnabled = prefs[KEY_PBR_POM_ENABLED] ?: defaults.pbrPomEnabled,
            pageLightingOverlayEnabled = prefs[KEY_PAGE_LIGHTING_OVERLAY_ENABLED] ?: defaults.pageLightingOverlayEnabled,
            pbrFullMinDurationMs =
                (prefs[KEY_PBR_FULL_MIN_DURATION_MS] ?: defaults.pbrFullMinDurationMs)
                    .coerceIn(ReaderSettings.MIN_PBR_FULL_MIN_DURATION_MS, ReaderSettings.MAX_PBR_FULL_MIN_DURATION_MS),
            disableAnimationUnderSystemLoad =
                prefs[KEY_DISABLE_ANIM_UNDER_SYSTEM_LOAD] ?: defaults.disableAnimationUnderSystemLoad,
            fullScreenMode = prefs[KEY_FULL_SCREEN_MODE] ?: defaults.fullScreenMode,
            hideReaderStatusBar = prefs[KEY_HIDE_READER_STATUS_BAR] ?: defaults.hideReaderStatusBar,
            hideReaderNavigationBar = prefs[KEY_HIDE_READER_NAV_BAR] ?: defaults.hideReaderNavigationBar,
            openLastBookOnLaunch = prefs[KEY_OPEN_LAST_BOOK] ?: defaults.openLastBookOnLaunch,
            keepScreenOnWhileReading = prefs[KEY_KEEP_SCREEN_ON] ?: defaults.keepScreenOnWhileReading,
            keepScreenOnMinutes =
                (
                    prefs[KEY_KEEP_SCREEN_ON_MINUTES]
                        ?: if (prefs[KEY_KEEP_SCREEN_ON] == true) 10 else defaults.keepScreenOnMinutes
                ).coerceAtLeast(0),
            autoScrollSpeedDpPerSec =
                (prefs[KEY_AUTO_SCROLL_SPEED_DP_PER_SEC] ?: defaults.autoScrollSpeedDpPerSec)
                    .coerceIn(ReaderSettings.MIN_AUTO_SCROLL_SPEED_DP_PER_SEC, ReaderSettings.MAX_AUTO_SCROLL_SPEED_DP_PER_SEC),
            autoScrollPageIntervalSec =
                (prefs[KEY_AUTO_SCROLL_PAGE_INTERVAL_SEC] ?: defaults.autoScrollPageIntervalSec)
                    .coerceIn(ReaderSettings.MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC, ReaderSettings.MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC),
            autoScrollPauseOnTouch = prefs[KEY_AUTO_SCROLL_PAUSE_ON_TOUCH] ?: defaults.autoScrollPauseOnTouch,
            autoScrollKeepScreenOn = prefs[KEY_AUTO_SCROLL_KEEP_SCREEN_ON] ?: defaults.autoScrollKeepScreenOn,
            epubBackgroundPreloadEnabled =
                prefs[KEY_EPUB_BACKGROUND_PRELOAD_ENABLED] ?: defaults.epubBackgroundPreloadEnabled,
            epubLastPageSnapshotEnabled =
                prefs[KEY_EPUB_LAST_PAGE_SNAPSHOT_ENABLED] ?: defaults.epubLastPageSnapshotEnabled,
            showLibraryBottomBar = prefs[KEY_SHOW_LIBRARY_BOTTOM_BAR] ?: defaults.showLibraryBottomBar,
            libraryTitleOnly = prefs[KEY_LIBRARY_TITLE_ONLY] ?: defaults.libraryTitleOnly,
            showLibraryReadProgress = prefs[KEY_SHOW_LIBRARY_READ_PROGRESS] ?: defaults.showLibraryReadProgress,
            libraryCardDisplayMode =
                prefs[KEY_LIBRARY_CARD_DISPLAY_MODE]
                    ?.let { runCatching { LibraryCardDisplayMode.valueOf(it) }.getOrNull() }
                    ?: if (prefs[KEY_LIBRARY_TITLE_ONLY] == true) {
                        LibraryCardDisplayMode.TITLE_ONLY
                    } else {
                        defaults.libraryCardDisplayMode
                    },
            libraryCardFrameMode =
                prefs[KEY_LIBRARY_CARD_FRAME_MODE]
                    ?.let { runCatching { LibraryCardFrameMode.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryCardFrameMode,
            libraryCardItems =
                prefs[KEY_LIBRARY_CARD_ITEMS]
                    ?.let { raw ->
                        if (raw.isBlank()) {
                            emptySet()
                        } else {
                            raw
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .toSet()
                        }
                    } ?: defaults.libraryCardItems,
            libraryListDisplayMode =
                prefs[KEY_LIBRARY_LIST_DISPLAY_MODE]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LibraryCardDisplayMode.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryListDisplayMode,
            libraryListFrameMode =
                prefs[KEY_LIBRARY_LIST_FRAME_MODE]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LibraryCardFrameMode.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryListFrameMode,
            libraryListItems =
                prefs[KEY_LIBRARY_LIST_ITEMS]
                    ?.takeIf { it != UNSET_LIST_ITEMS }
                    ?.let { raw ->
                        if (raw.isBlank()) {
                            emptySet()
                        } else {
                            raw
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .toSet()
                        }
                    } ?: defaults.libraryListItems,
            libraryGridColumns = prefs[KEY_LIBRARY_GRID_COLUMNS] ?: defaults.libraryGridColumns,
            libraryCoverRatio =
                prefs[KEY_LIBRARY_COVER_RATIO]
                    ?.let { runCatching { LibraryCoverRatio.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryCoverRatio,
            libraryCoverRadiusDp = prefs[KEY_LIBRARY_COVER_RADIUS_DP] ?: defaults.libraryCoverRadiusDp,
            libraryBookShadow =
                prefs[KEY_LIBRARY_BOOK_SHADOW]
                    ?.let { runCatching { LibraryBookShadow.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryBookShadow,
            libraryProgressStyle =
                prefs[KEY_LIBRARY_PROGRESS_STYLE]
                    ?.let { runCatching { LibraryProgressStyle.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryProgressStyle,
            librarySpineWidth =
                prefs[KEY_LIBRARY_SPINE_WIDTH]
                    ?.let { runCatching { LibrarySpineWidth.valueOf(it) }.getOrNull() }
                    ?: defaults.librarySpineWidth,
            librarySpineShowRibbons = prefs[KEY_LIBRARY_SPINE_SHOW_RIBBONS] ?: defaults.librarySpineShowRibbons,
            librarySpineShowFormat = prefs[KEY_LIBRARY_SPINE_SHOW_FORMAT] ?: defaults.librarySpineShowFormat,
            librarySpineShowProgress = prefs[KEY_LIBRARY_SPINE_SHOW_PROGRESS] ?: defaults.librarySpineShowProgress,
            libraryTitleBarMode =
                prefs[KEY_LIBRARY_TITLE_BAR_MODE]
                    ?.let { runCatching { LibraryTitleBarMode.valueOf(it) }.getOrNull() }
                    ?: defaults.libraryTitleBarMode,
            libraryBarItems =
                prefs[KEY_LIBRARY_BAR_ITEMS]
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toSet()
                    ?: defaults.libraryBarItems,
            lastLibraryCollectionId = prefs[KEY_LAST_LIBRARY_COLLECTION_ID]?.takeIf { it.isNotBlank() },
            showReaderBottomTabBar = prefs[KEY_SHOW_READER_BOTTOM_TAB_BAR] ?: defaults.showReaderBottomTabBar,
            showFloatingLightingControl =
                prefs[KEY_SHOW_FLOATING_LIGHTING_CONTROL] ?: defaults.showFloatingLightingControl,
            floatingLightingXFraction =
                (prefs[KEY_FLOATING_LIGHTING_X_FRACTION] ?: defaults.floatingLightingXFraction)
                    .coerceIn(0f, 1f),
            floatingLightingYFraction =
                (prefs[KEY_FLOATING_LIGHTING_Y_FRACTION] ?: defaults.floatingLightingYFraction)
                    .coerceIn(0f, 1f),
            readerOverlayBlurEnabled = resolvedReaderGlassStyle != TtsPlayerGlassStyle.SOLID,
            readerOverlayGlassStyle = resolvedReaderGlassStyle,
            floatingLibraryBottomBar =
                prefs[KEY_FLOATING_LIBRARY_BOTTOM_BAR] ?: defaults.floatingLibraryBottomBar,
            overlayFrostedBlurRadiusDp =
                (prefs[KEY_OVERLAY_FROSTED_BLUR_RADIUS_DP] ?: defaults.overlayFrostedBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_FROSTED_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_FROSTED_BLUR_RADIUS_DP),
            overlayFrostedDimLevel =
                (prefs[KEY_OVERLAY_FROSTED_DIM_LEVEL] ?: defaults.overlayFrostedDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayFrostedTransparency =
                (prefs[KEY_OVERLAY_FROSTED_TRANSPARENCY] ?: defaults.overlayFrostedTransparency)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_FROSTED_TRANSPARENCY, ReaderSettings.MAX_OVERLAY_FROSTED_TRANSPARENCY),
            overlayLiquidBlurRadiusDp =
                (prefs[KEY_OVERLAY_LIQUID_BLUR_RADIUS_DP] ?: defaults.overlayLiquidBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_BLUR_RADIUS_DP),
            overlayLiquidDimLevel =
                (prefs[KEY_OVERLAY_LIQUID_DIM_LEVEL] ?: defaults.overlayLiquidDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayLiquidTransparency =
                (prefs[KEY_OVERLAY_LIQUID_TRANSPARENCY] ?: defaults.overlayLiquidTransparency)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_TRANSPARENCY, ReaderSettings.MAX_OVERLAY_LIQUID_TRANSPARENCY),
            overlayLiquidRefractionHeightDp =
                (prefs[KEY_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP] ?: defaults.overlayLiquidRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidRefraction =
                (prefs[KEY_OVERLAY_LIQUID_REFRACTION] ?: defaults.overlayLiquidRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidDispersion =
                (prefs[KEY_OVERLAY_LIQUID_DISPERSION] ?: defaults.overlayLiquidDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidHighlight =
                (prefs[KEY_OVERLAY_LIQUID_HIGHLIGHT] ?: defaults.overlayLiquidHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidLensRefractionHeightDp =
                (prefs[KEY_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP] ?: defaults.overlayLiquidLensRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidLensRefraction =
                (prefs[KEY_OVERLAY_LIQUID_LENS_REFRACTION] ?: defaults.overlayLiquidLensRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidLensDispersion =
                (prefs[KEY_OVERLAY_LIQUID_LENS_DISPERSION] ?: defaults.overlayLiquidLensDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidLensHighlight =
                (prefs[KEY_OVERLAY_LIQUID_LENS_HIGHLIGHT] ?: defaults.overlayLiquidLensHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidWiggle =
                (prefs[KEY_OVERLAY_LIQUID_WIGGLE] ?: defaults.overlayLiquidWiggle)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_WIGGLE, ReaderSettings.MAX_OVERLAY_LIQUID_WIGGLE),
            overlayLiquidCornerRadiusDp =
                (prefs[KEY_OVERLAY_LIQUID_CORNER_RADIUS_DP] ?: defaults.overlayLiquidCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP),
            overlayLiquidLargeBlurRadiusDp =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP] ?: defaults.overlayLiquidLargeBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP),
            overlayLiquidLargeDimLevel =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_DIM_LEVEL] ?: defaults.overlayLiquidLargeDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayLiquidLargeTransparency =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_TRANSPARENCY] ?: defaults.overlayLiquidLargeTransparency)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_TRANSPARENCY, ReaderSettings.MAX_OVERLAY_LIQUID_TRANSPARENCY),
            overlayLiquidLargeRefractionHeightDp =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP] ?: defaults.overlayLiquidLargeRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidLargeRefraction =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_REFRACTION] ?: defaults.overlayLiquidLargeRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidLargeDispersion =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_DISPERSION] ?: defaults.overlayLiquidLargeDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidLargeHighlight =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_HIGHLIGHT] ?: defaults.overlayLiquidLargeHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidLargeCornerRadiusDp =
                (prefs[KEY_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP] ?: defaults.overlayLiquidLargeCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP),
            overlayLiquidPopupBlurRadiusDp =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP] ?: defaults.overlayLiquidPopupBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP),
            overlayLiquidPopupTintStrength =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_TINT_STRENGTH] ?: defaults.overlayLiquidPopupTintStrength)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
                        ReaderSettings.MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
                    ),
            overlayLiquidPopupDimLevel =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_DIM_LEVEL] ?: defaults.overlayLiquidPopupDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayLiquidPopupRefractionHeightDp =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP] ?: defaults.overlayLiquidPopupRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidPopupRefraction =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_REFRACTION] ?: defaults.overlayLiquidPopupRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidPopupDispersion =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_DISPERSION] ?: defaults.overlayLiquidPopupDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidPopupHighlight =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_HIGHLIGHT] ?: defaults.overlayLiquidPopupHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidPopupCornerRadiusDp =
                (prefs[KEY_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP] ?: defaults.overlayLiquidPopupCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP),
            overlayLiquidPopupTintHex =
                if (prefs.contains(KEY_OVERLAY_LIQUID_POPUP_TINT_HEX)) {
                    prefs[KEY_OVERLAY_LIQUID_POPUP_TINT_HEX]?.takeIf { it.isNotBlank() }
                } else {
                    defaults.overlayLiquidPopupTintHex
                },
            overlayGlassTintHex =
                if (prefs.contains(KEY_OVERLAY_GLASS_TINT_HEX)) {
                    prefs[KEY_OVERLAY_GLASS_TINT_HEX]?.takeIf { it.isNotBlank() }
                } else {
                    defaults.overlayGlassTintHex
                },
            ttsOverlayBlurEnabled = resolvedTtsGlassStyle != TtsPlayerGlassStyle.SOLID,
            ttsPlayerGlassStyle = resolvedTtsGlassStyle,
            ttsPlayerDimLevel =
                (prefs[KEY_TTS_PLAYER_DIM_LEVEL] ?: defaults.ttsPlayerDimLevel)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL),
            ttsPlayerTransparency =
                (prefs[KEY_TTS_PLAYER_TRANSPARENCY] ?: defaults.ttsPlayerTransparency)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY, ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY),
            ttsPlayerBlurRadiusDp =
                (prefs[KEY_TTS_PLAYER_BLUR_RADIUS_DP] ?: defaults.ttsPlayerBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP, ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP),
            ttsPlayerDepth =
                (prefs[KEY_TTS_PLAYER_DEPTH] ?: defaults.ttsPlayerDepth)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_DEPTH, ReaderSettings.MAX_TTS_PLAYER_DEPTH),
            ttsPlayerShadow =
                (prefs[KEY_TTS_PLAYER_SHADOW] ?: defaults.ttsPlayerShadow)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_SHADOW, ReaderSettings.MAX_TTS_PLAYER_SHADOW),
            ttsLiquidGlassDimLevel =
                (prefs[KEY_TTS_LIQUID_GLASS_DIM_LEVEL] ?: defaults.ttsLiquidGlassDimLevel)
                    .coerceIn(ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL, ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL),
            ttsLiquidGlassCornerRadiusDp =
                (prefs[KEY_TTS_LIQUID_GLASS_CORNER_RADIUS_DP] ?: defaults.ttsLiquidGlassCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP, ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP),
            readerBottomBarItems =
                prefs[KEY_READER_BOTTOM_BAR_ITEMS]?.let { raw ->
                    if (raw.isBlank()) emptyList() else raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                } ?: defaults.readerBottomBarItems,
            readerTopBarItems =
                prefs[KEY_READER_TOP_BAR_ITEMS]?.let { raw ->
                    if (raw.isBlank()) emptyList() else raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                } ?: defaults.readerTopBarItems,
            readerMenuOrder =
                prefs[KEY_READER_MENU_ORDER]?.let { raw ->
                    if (raw.isBlank()) emptyList() else raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                } ?: defaults.readerMenuOrder,
            readerHiddenControls =
                prefs[KEY_READER_HIDDEN_CONTROLS]?.let { raw ->
                    if (raw.isBlank()) {
                        emptySet()
                    } else {
                        raw
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .toSet()
                    }
                } ?: defaults.readerHiddenControls,
            ttsEngineType =
                prefs[KEY_TTS_ENGINE_TYPE]
                    ?.let { runCatching { TtsEngineType.valueOf(it) }.getOrNull() }
                    ?: defaults.ttsEngineType,
            ttsEnginePackage = prefs[KEY_TTS_ENGINE_PACKAGE]?.takeIf { it.isNotBlank() },
            ttsGeminiModel = prefs[KEY_TTS_GEMINI_MODEL]?.takeIf { it.isNotBlank() } ?: defaults.ttsGeminiModel,
            ttsGeminiStylePrompt = prefs[KEY_TTS_GEMINI_STYLE_PROMPT] ?: defaults.ttsGeminiStylePrompt,
            ttsGeminiAutoFallbackModel =
                prefs[KEY_TTS_GEMINI_AUTO_FALLBACK_MODEL] ?: defaults.ttsGeminiAutoFallbackModel,
            ttsGeminiAutoFallbackOffline =
                prefs[KEY_TTS_GEMINI_AUTO_FALLBACK_OFFLINE] ?: defaults.ttsGeminiAutoFallbackOffline,
            ttsOpenAiBaseUrl =
                prefs[KEY_TTS_OPENAI_BASE_URL]?.takeIf { it.isNotBlank() } ?: defaults.ttsOpenAiBaseUrl,
            ttsOpenAiModel =
                prefs[KEY_TTS_OPENAI_MODEL]?.takeIf { it.isNotBlank() } ?: defaults.ttsOpenAiModel,
            ttsOpenAiCustomVoice = prefs[KEY_TTS_OPENAI_CUSTOM_VOICE] ?: defaults.ttsOpenAiCustomVoice,
            ttsMultilingualMode = prefs[KEY_TTS_MULTILINGUAL] ?: defaults.ttsMultilingualMode,
            ttsStripQuotesAndSymbols = prefs[KEY_TTS_STRIP_QUOTES_SYMBOLS] ?: defaults.ttsStripQuotesAndSymbols,
            ttsDoubleTapToJumpSentence = prefs[KEY_TTS_DOUBLE_TAP_JUMP] ?: defaults.ttsDoubleTapToJumpSentence,
            ttsLanguageTag = prefs[KEY_TTS_LANGUAGE_TAG] ?: defaults.ttsLanguageTag,
            ttsVoiceId = prefs[KEY_TTS_VOICE_ID]?.takeIf { it.isNotBlank() },
            ttsSpeechRate =
                (prefs[KEY_TTS_SPEECH_RATE] ?: defaults.ttsSpeechRate)
                    .coerceIn(TtsUiState.MIN_RATE, TtsUiState.MAX_RATE),
            ttsPitch =
                (prefs[KEY_TTS_PITCH] ?: defaults.ttsPitch)
                    .coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH),
            ttsAiDialogueEnabled = prefs[KEY_TTS_AI_DIALOGUE_ENABLED] ?: defaults.ttsAiDialogueEnabled,
            ttsAiToneModulationEnabled = prefs[KEY_TTS_AI_TONE_MODULATION] ?: defaults.ttsAiToneModulationEnabled,
            ttsAiBackend =
                prefs[KEY_TTS_AI_BACKEND]
                    ?.let { runCatching { LocalAiBackend.valueOf(it) }.getOrNull() }
                    ?: defaults.ttsAiBackend,
            ttsAiModelId = prefs[KEY_TTS_AI_MODEL_ID]?.takeIf { it.isNotBlank() },
            ttsVoiceMale1Id = prefs[KEY_TTS_VOICE_MALE_1]?.takeIf { it.isNotBlank() },
            ttsVoiceMale2Id = prefs[KEY_TTS_VOICE_MALE_2]?.takeIf { it.isNotBlank() },
            ttsVoiceFemale1Id = prefs[KEY_TTS_VOICE_FEMALE_1]?.takeIf { it.isNotBlank() },
            ttsVoiceFemale2Id = prefs[KEY_TTS_VOICE_FEMALE_2]?.takeIf { it.isNotBlank() },
            showFooterBar = prefs[KEY_SHOW_FOOTER_BAR] ?: defaults.showFooterBar,
            showFooterChapter = prefs[KEY_SHOW_FOOTER_CHAPTER] ?: defaults.showFooterChapter,
            showFooterProgress =
                if (prefs[KEY_SHOW_FOOTER_CHAPTER_PROGRESS] == true) {
                    false
                } else {
                    prefs[KEY_SHOW_FOOTER_PROGRESS] ?: defaults.showFooterProgress
                },
            showFooterChapterProgress =
                prefs[KEY_SHOW_FOOTER_CHAPTER_PROGRESS] ?: defaults.showFooterChapterProgress,
            showFooterPageNumber =
                if (prefs[KEY_SHOW_FOOTER_CHAPTER_PAGE_NUMBER] == true) {
                    false
                } else {
                    prefs[KEY_SHOW_FOOTER_PAGE_NUMBER] ?: defaults.showFooterPageNumber
                },
            showFooterChapterPageNumber =
                prefs[KEY_SHOW_FOOTER_CHAPTER_PAGE_NUMBER] ?: defaults.showFooterChapterPageNumber,
            showFooterProgressBar =
                if (prefs[KEY_SHOW_FOOTER_CHAPTER_PROGRESS_BAR] == true) {
                    false
                } else {
                    prefs[KEY_SHOW_FOOTER_PROGRESS_BAR] ?: defaults.showFooterProgressBar
                },
            showFooterChapterProgressBar =
                prefs[KEY_SHOW_FOOTER_CHAPTER_PROGRESS_BAR] ?: defaults.showFooterChapterProgressBar,
            showFooterBattery = prefs[KEY_SHOW_FOOTER_BATTERY] ?: defaults.showFooterBattery,
            footerTimeFormat =
                prefs[KEY_FOOTER_TIME_FORMAT]
                    ?.let { runCatching { FooterTimeFormat.valueOf(it) }.getOrNull() }
                    ?: defaults.footerTimeFormat,
            showFooterSeparator = prefs[KEY_SHOW_FOOTER_SEPARATOR] ?: defaults.showFooterSeparator,
            localAiBackend =
                prefs[KEY_LOCAL_AI_BACKEND]
                    ?.let { runCatching { LocalAiBackend.valueOf(it) }.getOrNull() }
                    ?: defaults.localAiBackend,
            selectedLocalAiModelId = prefs[KEY_SELECTED_LOCAL_AI_MODEL_ID]?.takeIf { it.isNotBlank() },
            aiApiBaseUrl = prefs[KEY_AI_API_BASE_URL]?.takeIf { it.isNotBlank() } ?: defaults.aiApiBaseUrl,
            aiApiModel = prefs[KEY_AI_API_MODEL]?.takeIf { it.isNotBlank() } ?: defaults.aiApiModel,
            disabledDictionaryPackIds =
                prefs[KEY_DISABLED_DICTIONARY_PACK_IDS]
                    ?.let { raw ->
                        if (raw.isBlank()) {
                            emptySet()
                        } else {
                            raw
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .toSet()
                        }
                    } ?: defaults.disabledDictionaryPackIds,
            pinnedExternalDictionaryAppIds =
                prefs[KEY_PINNED_EXTERNAL_DICTIONARY_APP_IDS]
                    ?.let { raw ->
                        if (raw.isBlank()) {
                            emptySet()
                        } else {
                            raw
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .toSet()
                        }
                    } ?: defaults.pinnedExternalDictionaryAppIds,
            externalDictionaryAppsConfigured =
                prefs[KEY_EXTERNAL_DICTIONARY_APPS_CONFIGURED] ?: defaults.externalDictionaryAppsConfigured,
            externalDictionaryAppPlacements =
                com.linleon.reader.model.ExternalDictionaryPlacementCodec.decodeMap(
                    prefs[KEY_EXTERNAL_DICTIONARY_APP_PLACEMENTS],
                ),
            preferredDefinitionLanguage =
                prefs[KEY_PREFERRED_DEFINITION_LANGUAGE] ?: defaults.preferredDefinitionLanguage,
            dictionaryPackLanguages =
                com.linleon.reader.model.DictionaryPackLanguageCodec
                    .decodeMap(prefs[KEY_DICTIONARY_PACK_LANGUAGES]),
            bookCoverStyles = BookCoverStyleCodec.decodeMap(prefs[KEY_BOOK_COVER_STYLES]),
            epubRenderEngineMode =
                prefs[KEY_EPUB_RENDER_ENGINE_MODE]
                    ?.let { runCatching { BookRenderEngineMode.valueOf(it) }.getOrNull() }
                    ?: defaults.epubRenderEngineMode,
            bookRenderEngineModes = BookRenderEngineModeCodec.decodeMap(prefs[KEY_BOOK_RENDER_ENGINE_MODES]),
            bookThemeOverrides = BookThemeOverrideCodec.decodeMap(prefs[KEY_BOOK_THEME_OVERRIDES]),
            bookPublisherStyleOverrides = BookPublisherStyleOverrideCodec.decodeMap(prefs[KEY_BOOK_PUBLISHER_STYLE_OVERRIDES]),
            irNativeMathEnabled = prefs[KEY_IR_NATIVE_MATH_ENABLED] ?: defaults.irNativeMathEnabled,
            customFonts = decodeCustomFonts(prefs[KEY_CUSTOM_FONTS].orEmpty()),
            appLanguageTag = prefs[KEY_APP_LANGUAGE] ?: defaults.appLanguageTag,
            appThemeMode =
                prefs[KEY_APP_THEME_MODE]
                    ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                    ?: defaults.appThemeMode,
            accentColorHex = prefs[KEY_ACCENT_COLOR_HEX]?.takeIf { ReaderSettings.isValidHexColor(it) },
            autoCheckUpdates = prefs[KEY_AUTO_CHECK_UPDATES] ?: defaults.autoCheckUpdates,
            includeBetaUpdates = prefs[KEY_INCLUDE_BETA_UPDATES] ?: defaults.includeBetaUpdates,
            developerOptionsEnabled = prefs[KEY_DEVELOPER_OPTIONS_ENABLED] ?: defaults.developerOptionsEnabled,
            developerPbrVisualsEnabled =
                prefs[KEY_DEVELOPER_PBR_VISUALS_ENABLED] ?: defaults.developerPbrVisualsEnabled,
            rustRenderEngineEnabled =
                prefs[KEY_RUST_RENDER_ENGINE_ENABLED] ?: defaults.rustRenderEngineEnabled,
            coverLightX = prefs[KEY_COVER_LIGHT_X] ?: defaults.coverLightX,
            coverLightY = prefs[KEY_COVER_LIGHT_Y] ?: defaults.coverLightY,
            coverLightZ = prefs[KEY_COVER_LIGHT_Z] ?: defaults.coverLightZ,
            coverLightIntensity = prefs[KEY_COVER_LIGHT_INTENSITY] ?: defaults.coverLightIntensity,
            coverLightWarmth = prefs[KEY_COVER_LIGHT_WARMTH] ?: defaults.coverLightWarmth,
            trackReadingStats = prefs[KEY_TRACK_READING_STATS] ?: defaults.trackReadingStats,
            readingStatsIdleTimeoutMinutes =
                prefs[KEY_READING_STATS_IDLE_TIMEOUT_MINUTES] ?: defaults.readingStatsIdleTimeoutMinutes,
            scanAutostart = prefs[KEY_SCAN_AUTOSTART] ?: defaults.scanAutostart,
            scanEverywhereOnDevice = prefs[KEY_SCAN_EVERYWHERE] ?: defaults.scanEverywhereOnDevice,
            scanInDownloads = prefs[KEY_SCAN_DOWNLOADS] ?: defaults.scanInDownloads,
            scanInSelectedFolders = prefs[KEY_SCAN_SELECTED_FOLDERS] ?: defaults.scanInSelectedFolders,
            scanDiscoverTxt = prefs[KEY_SCAN_DISCOVER_TXT] ?: defaults.scanDiscoverTxt,
            scanMinTxtSizeBytes = prefs[KEY_SCAN_MIN_TXT_BYTES] ?: defaults.scanMinTxtSizeBytes,
            scanIncludeHidden = prefs[KEY_SCAN_INCLUDE_HIDDEN] ?: defaults.scanIncludeHidden,
            scanEnabledFormats =
                prefs[KEY_SCAN_FORMATS]
                    ?.split(',')
                    ?.mapNotNull { runCatching { BookFormat.valueOf(it.trim()) }.getOrNull() }
                    ?.toSet()
                    ?.ifEmpty { BookFormat.entries.toSet() }
                    ?: defaults.scanEnabledFormats,
            scanExcludedPaths =
                prefs[KEY_SCAN_EXCLUDED_PATHS]
                    ?.split('\n')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toSet()
                    ?: defaults.scanExcludedPaths,
            scanExcludedPatterns =
                prefs[KEY_SCAN_EXCLUDED_PATTERNS]
                    ?.split('\n')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: defaults.scanExcludedPatterns,
            recentSearches =
                prefs[KEY_RECENT_SEARCHES]
                    ?.split('\n')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.take(MAX_RECENT_SEARCHES)
                    ?: defaults.recentSearches,
        )
    }

    private fun writePreferences(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        settings: ReaderSettings,
    ) {
        prefs[KEY_THEME_PRESET] = settings.themePreset.name
        prefs[KEY_FOLLOW_SYSTEM_THEME] = settings.followSystemTheme
        prefs[KEY_READER_THEME_MODE] = settings.readerThemeMode?.name.orEmpty()
        prefs[KEY_CUSTOM_BG] =
            ReaderSettings.normalizeHexColor(
                settings.customBackgroundHex,
                "#FFFFFF",
            )
        prefs[KEY_CUSTOM_TEXT] =
            ReaderSettings.normalizeHexColor(
                settings.customTextHex,
                "#1A1A1A",
            )
        prefs[KEY_LIGHT_BG] =
            settings.lightBackgroundHex
                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
                .orEmpty()
        prefs[KEY_LIGHT_TEXT] =
            settings.lightTextHex
                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
                .orEmpty()
        prefs[KEY_DARK_BG] =
            settings.darkBackgroundHex
                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
                .orEmpty()
        prefs[KEY_DARK_TEXT] =
            settings.darkTextHex
                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
                .orEmpty()
        prefs[KEY_OLED_PURE_BLACK] = settings.oledPureBlack
        prefs[KEY_BG_TEXTURE] = settings.backgroundTexture.name
        prefs[KEY_BG_TEXTURE_INTENSITY] = settings.sanitizedTextureIntensity
        prefs[KEY_BG_TEXTURE_SCALE] = settings.sanitizedTextureScale
        prefs[KEY_BG_TEXTURE_SCROLL_WITH_TEXT] = settings.scrollBackgroundTextureWithText
        prefs[KEY_CUSTOM_BG_TEXTURES] = encodeCustomTextures(settings.customBackgroundTextures)
        prefs[KEY_ACTIVE_CUSTOM_TEXTURE_ID] = settings.activeCustomTextureId.orEmpty()
        prefs[KEY_SAVED_THEME_PRESETS] = encodeThemePresets(settings.savedThemePresets)
        prefs[KEY_ACTIVE_CUSTOM_PRESET_ID] = settings.activeCustomPresetId.orEmpty()
        prefs[KEY_BRIGHTNESS] = settings.brightnessOverride ?: -1f
        prefs[KEY_EXTRA_DIM_ENABLED] = settings.extraDimEnabled
        prefs[KEY_EXTRA_DIM_LEVEL] = settings.sanitizedExtraDimLevel
        prefs[KEY_NIGHT_WARMTH_ENABLED] = settings.nightWarmthEnabled
        prefs[KEY_NIGHT_WARMTH_LEVEL] = settings.sanitizedNightWarmthLevel
        prefs[KEY_PUBLISHER_STYLES] = settings.publisherStyles
        prefs[KEY_EPUB_PUBLISHER_STYLES] = settings.epubPublisherStyles
        prefs[KEY_AZW3_PUBLISHER_STYLES] = settings.azw3PublisherStyles
        prefs[KEY_PUBLISHER_COLOR_MODE] = settings.publisherColorMode.name
        prefs[KEY_FONT_FAMILY] = settings.fontFamily
        prefs[KEY_CUSTOM_FONT_ID] = settings.customFontId.orEmpty()
        prefs[KEY_CURATED_FONT_FAMILIES] =
            settings.curatedFontFamilies
                .map { it.replace(FONT_RECORD_SEP, " ").trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .ifEmpty { ReaderSettings.DEFAULT_CURATED_FONTS }
                .joinToString(FONT_RECORD_SEP)
        prefs[KEY_FONT_SIZE_SCALE] = settings.sanitizedFontSizeScale
        prefs[KEY_FONT_WEIGHT] = settings.sanitizedFontWeight
        prefs[KEY_HEADING_BOLD] = settings.headingBold
        prefs[KEY_HEADING_SIZE_SCALE] = settings.sanitizedHeadingSizeScale
        prefs[KEY_CHAPTER_TITLE_TOP_MARGIN_LINES] = settings.sanitizedChapterTitleTopMarginLines
        prefs[KEY_CHAPTER_TITLE_BOTTOM_MARGIN_LINES] = settings.sanitizedChapterTitleBottomMarginLines
        prefs[KEY_LINE_HEIGHT] = settings.sanitizedLineHeight
        prefs[KEY_PARAGRAPH_SPACING] = settings.sanitizedParagraphSpacingEm
        prefs[KEY_LETTER_SPACING] = settings.sanitizedLetterSpacingEm
        prefs[KEY_HORIZONTAL_MARGIN] = settings.sanitizedHorizontalMarginDp
        prefs[KEY_VERTICAL_MARGIN] = settings.sanitizedVerticalMarginDp
        prefs[KEY_TEXT_ALIGNMENT] = settings.textAlignment.name
        prefs[KEY_HYPHENATION] = settings.hyphenation
        prefs[KEY_WRAP_CODE_BLOCKS] = settings.wrapCodeBlocks
        prefs[KEY_CHINESE_SCRIPT_MODE] = settings.chineseScriptMode.name
        prefs[KEY_TEXT_REPLACEMENT_RULES] = TextReplacementRuleCodec.encode(settings.textReplacementRules)
        prefs[KEY_TXT_AUTO_REFLOW_HARD_WRAPS] = settings.txtAutoReflowHardWraps
        prefs[KEY_TXT_FIRST_LINE_INDENT_CJK] = settings.txtFirstLineIndentCjk
        prefs[KEY_TXT_FULL_WIDTH_PUNCTUATION] = settings.txtFullWidthPunctuation
        prefs[KEY_TXT_SMART_QUOTES] = settings.txtSmartQuotes
        prefs[KEY_TXT_CJK_LATIN_SPACING] = settings.txtCjkLatinSpacing
        prefs[KEY_TXT_CHAPTER_PAGE_BREAK] = settings.txtChapterPageBreak
        prefs[KEY_TXT_FOOTNOTE_PEEK_ENABLED] = settings.txtFootnotePeekEnabled
        prefs[KEY_TXT_CHARSET_OVERRIDES] = TxtStringMapCodec.encodeMap(settings.txtCharsetOverrides)
        prefs[KEY_TXT_TOC_OVERRIDES] = TxtStringMapCodec.encodeMap(settings.txtTocOverrides)
        prefs[KEY_COLUMN_MODE] = settings.columnMode.name
        prefs[KEY_READING_MODE] = settings.readingMode.name
        prefs[KEY_COMIC_READING_MODE] = settings.comicReadingMode.name
        prefs[KEY_COMIC_READING_DIRECTION_RTL] = settings.comicReadingDirectionRtl
        prefs[KEY_VOLUME_KEYS] = settings.gestureConfig.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME
        prefs[KEY_REMEMBER_JUMP_POSITION] = settings.rememberJumpPosition
        prefs[KEY_GESTURE_CONFIG] = ReaderGestureCodec.encode(settings.gestureConfig)
        prefs[KEY_VERTICAL_GESTURE_CONFIG] =
            settings.verticalGestureConfig?.let(ReaderGestureCodec::encode).orEmpty()
        prefs[KEY_ANIMATE_TURNS] = settings.animatePageTurns
        prefs[KEY_PAGE_TURN_STYLE] = settings.pageTurnStyle.name
        prefs[KEY_PAGE_TURN_SOUND_ENABLED] = settings.pageTurnSoundEnabled
        prefs[KEY_PAGE_TURN_SOUND_VOLUME] = settings.sanitizedPageTurnSoundVolume
        prefs[KEY_PAGE_TURN_BACK_FACE_TEXT_ENABLED] = settings.pageTurnBackFaceTextEnabled
        prefs[KEY_PAGE_TURN_SPEED_MULTIPLIER] = settings.sanitizedPageTurnSpeedMultiplier
        prefs[KEY_ANIMATE_BOOK_OPEN_TRANSITION] = settings.animateBookOpenTransition
        prefs[KEY_DISABLE_ANIM_UNDER_SYSTEM_LOAD] = settings.disableAnimationUnderSystemLoad
        prefs[KEY_BOOK_ANIMATION_SPEED] = BookAnimationSpeed.forMultiplier(settings.sanitizedBookAnimationSpeedMultiplier).name
        prefs[KEY_BOOK_ANIMATION_SPEED_MULTIPLIER] = settings.sanitizedBookAnimationSpeedMultiplier
        prefs[KEY_BOOK_DEPTH_EFFECT_ENABLED] = settings.bookDepthEffectEnabled
        prefs[KEY_BOOK_OPEN_RENDER_QUALITY] = settings.bookOpenRenderQuality.name
        prefs[KEY_PBR_LIBRARY_OPEN_MODE] = settings.pbrLibraryOpenMode.name
        prefs[KEY_PBR_DETAIL_FULL_ENABLED] = settings.pbrDetailFullEnabled
        prefs[KEY_PBR_POM_ENABLED] = settings.pbrPomEnabled
        prefs[KEY_PAGE_LIGHTING_OVERLAY_ENABLED] = settings.pageLightingOverlayEnabled
        prefs[KEY_PBR_FULL_MIN_DURATION_MS] = settings.sanitizedPbrFullMinDurationMs
        prefs[KEY_FULL_SCREEN_MODE] = settings.fullScreenMode
        prefs[KEY_HIDE_READER_STATUS_BAR] = settings.hideReaderStatusBar
        prefs[KEY_HIDE_READER_NAV_BAR] = settings.hideReaderNavigationBar
        prefs[KEY_OPEN_LAST_BOOK] = settings.openLastBookOnLaunch
        prefs[KEY_KEEP_SCREEN_ON] = settings.keepScreenOnWhileReading
        prefs[KEY_KEEP_SCREEN_ON_MINUTES] = settings.sanitizedKeepScreenOnMinutes
        prefs[KEY_AUTO_SCROLL_SPEED_DP_PER_SEC] = settings.sanitizedAutoScrollSpeedDpPerSec
        prefs[KEY_AUTO_SCROLL_PAGE_INTERVAL_SEC] = settings.sanitizedAutoScrollPageIntervalSec
        prefs[KEY_AUTO_SCROLL_PAUSE_ON_TOUCH] = settings.autoScrollPauseOnTouch
        prefs[KEY_AUTO_SCROLL_KEEP_SCREEN_ON] = settings.autoScrollKeepScreenOn
        prefs[KEY_EPUB_BACKGROUND_PRELOAD_ENABLED] = settings.epubBackgroundPreloadEnabled
        prefs[KEY_EPUB_LAST_PAGE_SNAPSHOT_ENABLED] = settings.epubLastPageSnapshotEnabled
        prefs[KEY_SHOW_LIBRARY_BOTTOM_BAR] = settings.showLibraryBottomBar
        prefs[KEY_LIBRARY_TITLE_ONLY] = settings.libraryTitleOnly
        prefs[KEY_SHOW_LIBRARY_READ_PROGRESS] = settings.showLibraryReadProgress
        prefs[KEY_LIBRARY_CARD_DISPLAY_MODE] = settings.libraryCardDisplayMode.name
        prefs[KEY_LIBRARY_CARD_FRAME_MODE] = settings.libraryCardFrameMode.name
        prefs[KEY_LIBRARY_CARD_ITEMS] = settings.libraryCardItems.joinToString(",")
        prefs[KEY_LIBRARY_LIST_DISPLAY_MODE] = settings.libraryListDisplayMode?.name.orEmpty()
        prefs[KEY_LIBRARY_LIST_FRAME_MODE] = settings.libraryListFrameMode?.name.orEmpty()
        prefs[KEY_LIBRARY_LIST_ITEMS] = settings.libraryListItems?.joinToString(",") ?: UNSET_LIST_ITEMS
        prefs[KEY_LIBRARY_GRID_COLUMNS] = settings.sanitizedLibraryGridColumns
        prefs[KEY_LIBRARY_COVER_RATIO] = settings.libraryCoverRatio.name
        prefs[KEY_LIBRARY_COVER_RADIUS_DP] = settings.sanitizedLibraryCoverRadiusDp
        prefs[KEY_LIBRARY_BOOK_SHADOW] = settings.libraryBookShadow.name
        prefs[KEY_LIBRARY_PROGRESS_STYLE] = settings.libraryProgressStyle.name
        prefs[KEY_LIBRARY_SPINE_WIDTH] = settings.librarySpineWidth.name
        prefs[KEY_LIBRARY_SPINE_SHOW_RIBBONS] = settings.librarySpineShowRibbons
        prefs[KEY_LIBRARY_SPINE_SHOW_FORMAT] = settings.librarySpineShowFormat
        prefs[KEY_LIBRARY_SPINE_SHOW_PROGRESS] = settings.librarySpineShowProgress
        prefs[KEY_LIBRARY_TITLE_BAR_MODE] = settings.libraryTitleBarMode.name
        prefs[KEY_LIBRARY_BAR_ITEMS] = settings.libraryBarItems.joinToString(",")
        prefs[KEY_LAST_LIBRARY_COLLECTION_ID] = settings.lastLibraryCollectionId.orEmpty()
        prefs[KEY_SHOW_READER_BOTTOM_TAB_BAR] = settings.showReaderBottomTabBar
        prefs[KEY_SHOW_FLOATING_LIGHTING_CONTROL] = settings.showFloatingLightingControl
        prefs[KEY_FLOATING_LIGHTING_X_FRACTION] = settings.sanitizedFloatingLightingXFraction
        prefs[KEY_FLOATING_LIGHTING_Y_FRACTION] = settings.sanitizedFloatingLightingYFraction
        prefs[KEY_READER_OVERLAY_BLUR_ENABLED] = settings.readerOverlayGlassStyle != TtsPlayerGlassStyle.SOLID
        prefs[KEY_READER_OVERLAY_GLASS_STYLE] = settings.readerOverlayGlassStyle.name
        prefs[KEY_FLOATING_LIBRARY_BOTTOM_BAR] = settings.floatingLibraryBottomBar
        prefs[KEY_OVERLAY_FROSTED_BLUR_RADIUS_DP] = settings.sanitizedOverlayFrostedBlurRadiusDp
        prefs[KEY_OVERLAY_FROSTED_DIM_LEVEL] = settings.sanitizedOverlayFrostedDimLevel
        prefs[KEY_OVERLAY_FROSTED_TRANSPARENCY] = settings.sanitizedOverlayFrostedTransparency
        prefs[KEY_OVERLAY_LIQUID_BLUR_RADIUS_DP] = settings.sanitizedOverlayLiquidBlurRadiusDp
        prefs[KEY_OVERLAY_LIQUID_DIM_LEVEL] = settings.sanitizedOverlayLiquidDimLevel
        prefs[KEY_OVERLAY_LIQUID_TRANSPARENCY] = settings.sanitizedOverlayLiquidTransparency
        prefs[KEY_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP] = settings.sanitizedOverlayLiquidRefractionHeightDp
        prefs[KEY_OVERLAY_LIQUID_REFRACTION] = settings.sanitizedOverlayLiquidRefraction
        prefs[KEY_OVERLAY_LIQUID_DISPERSION] = settings.sanitizedOverlayLiquidDispersion
        prefs[KEY_OVERLAY_LIQUID_HIGHLIGHT] = settings.sanitizedOverlayLiquidHighlight
        prefs[KEY_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP] = settings.sanitizedOverlayLiquidLensRefractionHeightDp
        prefs[KEY_OVERLAY_LIQUID_LENS_REFRACTION] = settings.sanitizedOverlayLiquidLensRefraction
        prefs[KEY_OVERLAY_LIQUID_LENS_DISPERSION] = settings.sanitizedOverlayLiquidLensDispersion
        prefs[KEY_OVERLAY_LIQUID_LENS_HIGHLIGHT] = settings.sanitizedOverlayLiquidLensHighlight
        prefs[KEY_OVERLAY_LIQUID_WIGGLE] = settings.sanitizedOverlayLiquidWiggle
        prefs[KEY_OVERLAY_LIQUID_CORNER_RADIUS_DP] = settings.sanitizedOverlayLiquidCornerRadiusDp
        prefs[KEY_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP] = settings.sanitizedOverlayLiquidLargeBlurRadiusDp
        prefs[KEY_OVERLAY_LIQUID_LARGE_DIM_LEVEL] = settings.sanitizedOverlayLiquidLargeDimLevel
        prefs[KEY_OVERLAY_LIQUID_LARGE_TRANSPARENCY] = settings.sanitizedOverlayLiquidLargeTransparency
        prefs[KEY_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP] = settings.sanitizedOverlayLiquidLargeRefractionHeightDp
        prefs[KEY_OVERLAY_LIQUID_LARGE_REFRACTION] = settings.sanitizedOverlayLiquidLargeRefraction
        prefs[KEY_OVERLAY_LIQUID_LARGE_DISPERSION] = settings.sanitizedOverlayLiquidLargeDispersion
        prefs[KEY_OVERLAY_LIQUID_LARGE_HIGHLIGHT] = settings.sanitizedOverlayLiquidLargeHighlight
        prefs[KEY_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP] = settings.sanitizedOverlayLiquidLargeCornerRadiusDp
        prefs[KEY_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP] = settings.sanitizedOverlayLiquidPopupBlurRadiusDp
        prefs[KEY_OVERLAY_LIQUID_POPUP_TINT_STRENGTH] = settings.sanitizedOverlayLiquidPopupTintStrength
        prefs[KEY_OVERLAY_LIQUID_POPUP_DIM_LEVEL] = settings.sanitizedOverlayLiquidPopupDimLevel
        prefs[KEY_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP] = settings.sanitizedOverlayLiquidPopupRefractionHeightDp
        prefs[KEY_OVERLAY_LIQUID_POPUP_REFRACTION] = settings.sanitizedOverlayLiquidPopupRefraction
        prefs[KEY_OVERLAY_LIQUID_POPUP_DISPERSION] = settings.sanitizedOverlayLiquidPopupDispersion
        prefs[KEY_OVERLAY_LIQUID_POPUP_HIGHLIGHT] = settings.sanitizedOverlayLiquidPopupHighlight
        prefs[KEY_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP] = settings.sanitizedOverlayLiquidPopupCornerRadiusDp
        prefs[KEY_OVERLAY_LIQUID_POPUP_TINT_HEX] = settings.overlayLiquidPopupTintHex.orEmpty()
        prefs[KEY_OVERLAY_GLASS_TINT_HEX] = settings.overlayGlassTintHex.orEmpty()
        prefs[KEY_TTS_OVERLAY_BLUR_ENABLED] = settings.ttsPlayerGlassStyle != TtsPlayerGlassStyle.SOLID
        prefs[KEY_TTS_PLAYER_GLASS_STYLE] = settings.ttsPlayerGlassStyle.name
        prefs[KEY_TTS_PLAYER_DIM_LEVEL] = settings.sanitizedTtsPlayerDimLevel
        prefs[KEY_TTS_PLAYER_TRANSPARENCY] = settings.sanitizedTtsPlayerTransparency
        prefs[KEY_TTS_PLAYER_BLUR_RADIUS_DP] = settings.sanitizedTtsPlayerBlurRadiusDp
        prefs[KEY_TTS_PLAYER_DEPTH] = settings.sanitizedTtsPlayerDepth
        prefs[KEY_TTS_PLAYER_SHADOW] = settings.sanitizedTtsPlayerShadow
        prefs[KEY_TTS_LIQUID_GLASS_DIM_LEVEL] = settings.sanitizedTtsLiquidGlassDimLevel
        prefs[KEY_TTS_LIQUID_GLASS_CORNER_RADIUS_DP] = settings.sanitizedTtsLiquidGlassCornerRadiusDp
        prefs[KEY_READER_BOTTOM_BAR_ITEMS] = settings.readerBottomBarItems.joinToString(",")
        prefs[KEY_READER_TOP_BAR_ITEMS] = settings.readerTopBarItems.joinToString(",")
        prefs[KEY_READER_MENU_ORDER] = settings.readerMenuOrder.joinToString(",")
        prefs[KEY_READER_HIDDEN_CONTROLS] = settings.readerHiddenControls.joinToString(",")
        prefs[KEY_TTS_ENGINE_TYPE] = settings.ttsEngineType.name
        prefs[KEY_TTS_ENGINE_PACKAGE] = settings.ttsEnginePackage.orEmpty()
        prefs[KEY_TTS_GEMINI_MODEL] =
            settings.ttsGeminiModel.trim().ifBlank { TtsCloudConfig.DEFAULT_GEMINI_MODEL }
        prefs[KEY_TTS_GEMINI_STYLE_PROMPT] = settings.ttsGeminiStylePrompt
        prefs[KEY_TTS_GEMINI_AUTO_FALLBACK_MODEL] = settings.ttsGeminiAutoFallbackModel
        prefs[KEY_TTS_GEMINI_AUTO_FALLBACK_OFFLINE] = settings.ttsGeminiAutoFallbackOffline
        prefs[KEY_TTS_OPENAI_BASE_URL] =
            settings.ttsOpenAiBaseUrl.trim().ifBlank { TtsCloudConfig.DEFAULT_OPENAI_BASE_URL }
        prefs[KEY_TTS_OPENAI_MODEL] =
            settings.ttsOpenAiModel.trim().ifBlank { TtsCloudConfig.DEFAULT_OPENAI_MODEL }
        prefs[KEY_TTS_OPENAI_CUSTOM_VOICE] = settings.ttsOpenAiCustomVoice.trim()
        prefs[KEY_TTS_MULTILINGUAL] = settings.ttsMultilingualMode
        prefs[KEY_TTS_STRIP_QUOTES_SYMBOLS] = settings.ttsStripQuotesAndSymbols
        prefs[KEY_TTS_DOUBLE_TAP_JUMP] = settings.ttsDoubleTapToJumpSentence
        prefs[KEY_TTS_LANGUAGE_TAG] = settings.ttsLanguageTag
        prefs[KEY_TTS_VOICE_ID] = settings.ttsVoiceId.orEmpty()
        prefs[KEY_TTS_SPEECH_RATE] = settings.ttsSpeechRate.coerceIn(TtsUiState.MIN_RATE, TtsUiState.MAX_RATE)
        prefs[KEY_TTS_PITCH] = settings.ttsPitch.coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH)
        prefs[KEY_TTS_AI_DIALOGUE_ENABLED] = settings.ttsAiDialogueEnabled
        prefs[KEY_TTS_AI_TONE_MODULATION] = settings.ttsAiToneModulationEnabled
        prefs[KEY_TTS_AI_BACKEND] = settings.ttsAiBackend.name
        prefs[KEY_TTS_AI_MODEL_ID] = settings.ttsAiModelId.orEmpty()
        prefs[KEY_TTS_VOICE_MALE_1] = settings.ttsVoiceMale1Id.orEmpty()
        prefs[KEY_TTS_VOICE_MALE_2] = settings.ttsVoiceMale2Id.orEmpty()
        prefs[KEY_TTS_VOICE_FEMALE_1] = settings.ttsVoiceFemale1Id.orEmpty()
        prefs[KEY_TTS_VOICE_FEMALE_2] = settings.ttsVoiceFemale2Id.orEmpty()
        prefs[KEY_SHOW_FOOTER_BAR] = settings.showFooterBar
        prefs[KEY_SHOW_FOOTER_CHAPTER] = settings.showFooterChapter
        prefs[KEY_SHOW_FOOTER_PROGRESS] = settings.showFooterProgress && !settings.showFooterChapterProgress
        prefs[KEY_SHOW_FOOTER_CHAPTER_PROGRESS] = settings.showFooterChapterProgress
        prefs[KEY_SHOW_FOOTER_PAGE_NUMBER] = settings.showFooterPageNumber && !settings.showFooterChapterPageNumber
        prefs[KEY_SHOW_FOOTER_CHAPTER_PAGE_NUMBER] = settings.showFooterChapterPageNumber
        prefs[KEY_SHOW_FOOTER_PROGRESS_BAR] = settings.showFooterProgressBar && !settings.showFooterChapterProgressBar
        prefs[KEY_SHOW_FOOTER_CHAPTER_PROGRESS_BAR] = settings.showFooterChapterProgressBar
        prefs[KEY_SHOW_FOOTER_BATTERY] = settings.showFooterBattery
        prefs[KEY_FOOTER_TIME_FORMAT] = settings.footerTimeFormat.name
        prefs[KEY_SHOW_FOOTER_SEPARATOR] = settings.showFooterSeparator
        prefs[KEY_LOCAL_AI_BACKEND] = settings.localAiBackend.name
        prefs[KEY_SELECTED_LOCAL_AI_MODEL_ID] = settings.selectedLocalAiModelId.orEmpty()
        prefs[KEY_AI_API_BASE_URL] = settings.aiApiBaseUrl.trim().ifBlank { LocalAiCatalog.DEFAULT_AI_API_BASE_URL }
        prefs[KEY_AI_API_MODEL] = settings.aiApiModel.trim().ifBlank { LocalAiCatalog.DEFAULT_AI_API_MODEL }
        prefs[KEY_DISABLED_DICTIONARY_PACK_IDS] = settings.disabledDictionaryPackIds.joinToString(",")
        prefs[KEY_PINNED_EXTERNAL_DICTIONARY_APP_IDS] = settings.pinnedExternalDictionaryAppIds.joinToString(",")
        prefs[KEY_EXTERNAL_DICTIONARY_APPS_CONFIGURED] = settings.externalDictionaryAppsConfigured
        prefs[KEY_EXTERNAL_DICTIONARY_APP_PLACEMENTS] =
            com.linleon.reader.model.ExternalDictionaryPlacementCodec
                .encodeMap(settings.externalDictionaryAppPlacements)
        prefs[KEY_PREFERRED_DEFINITION_LANGUAGE] = settings.preferredDefinitionLanguage
        prefs[KEY_DICTIONARY_PACK_LANGUAGES] =
            com.linleon.reader.model.DictionaryPackLanguageCodec
                .encodeMap(settings.dictionaryPackLanguages)
        prefs[KEY_BOOK_COVER_STYLES] = BookCoverStyleCodec.encodeMap(settings.bookCoverStyles)
        prefs[KEY_EPUB_RENDER_ENGINE_MODE] = settings.epubRenderEngineMode.name
        prefs[KEY_BOOK_RENDER_ENGINE_MODES] = BookRenderEngineModeCodec.encodeMap(settings.bookRenderEngineModes)
        prefs[KEY_BOOK_THEME_OVERRIDES] = BookThemeOverrideCodec.encodeMap(settings.bookThemeOverrides)
        prefs[KEY_BOOK_PUBLISHER_STYLE_OVERRIDES] = BookPublisherStyleOverrideCodec.encodeMap(settings.bookPublisherStyleOverrides)
        prefs[KEY_IR_NATIVE_MATH_ENABLED] = settings.irNativeMathEnabled
        prefs[KEY_CUSTOM_FONTS] = encodeCustomFonts(settings.customFonts)
        prefs[KEY_APP_LANGUAGE] = settings.appLanguageTag
        prefs[KEY_APP_THEME_MODE] = settings.appThemeMode.name
        prefs[KEY_ACCENT_COLOR_HEX] =
            settings.accentColorHex
                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
                .orEmpty()
        val light = settings.coverLightConfig
        prefs[KEY_AUTO_CHECK_UPDATES] = settings.autoCheckUpdates
        prefs[KEY_INCLUDE_BETA_UPDATES] = settings.includeBetaUpdates
        prefs[KEY_DEVELOPER_OPTIONS_ENABLED] = settings.developerOptionsEnabled
        prefs[KEY_DEVELOPER_PBR_VISUALS_ENABLED] = settings.developerPbrVisualsEnabled
        prefs[KEY_RUST_RENDER_ENGINE_ENABLED] = settings.rustRenderEngineEnabled
        prefs[KEY_COVER_LIGHT_X] = light.x
        prefs[KEY_COVER_LIGHT_Y] = light.y
        prefs[KEY_COVER_LIGHT_Z] = light.z
        prefs[KEY_COVER_LIGHT_INTENSITY] = light.intensity
        prefs[KEY_COVER_LIGHT_WARMTH] = light.warmth
        prefs[KEY_TRACK_READING_STATS] = settings.trackReadingStats
        prefs[KEY_READING_STATS_IDLE_TIMEOUT_MINUTES] = settings.sanitizedReadingStatsIdleTimeoutMinutes
        prefs[KEY_SCAN_AUTOSTART] = settings.scanAutostart
        prefs[KEY_SCAN_EVERYWHERE] = settings.scanEverywhereOnDevice
        prefs[KEY_SCAN_DOWNLOADS] = settings.scanInDownloads
        prefs[KEY_SCAN_SELECTED_FOLDERS] = settings.scanInSelectedFolders
        prefs[KEY_SCAN_DISCOVER_TXT] = settings.scanDiscoverTxt
        prefs[KEY_SCAN_MIN_TXT_BYTES] = settings.scanMinTxtSizeBytes.coerceAtLeast(0L)
        prefs[KEY_SCAN_INCLUDE_HIDDEN] = settings.scanIncludeHidden
        prefs[KEY_SCAN_FORMATS] = settings.scanEnabledFormats.joinToString(",") { it.name }
        prefs[KEY_SCAN_EXCLUDED_PATHS] = settings.scanExcludedPaths.joinToString("\n")
        prefs[KEY_SCAN_EXCLUDED_PATTERNS] = settings.scanExcludedPatterns.joinToString("\n")
        prefs[KEY_RECENT_SEARCHES] =
            settings.recentSearches
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(MAX_RECENT_SEARCHES)
                .joinToString("\n")
    }

    companion object {
        private const val FONT_RECORD_SEP = "\n"
        private const val FONT_FIELD_SEP = "\t"
        private const val FONT_FIELD_COUNT = 6
        private const val PRESET_FIELD_COUNT = 4

        private val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
        private val KEY_FOLLOW_SYSTEM_THEME = booleanPreferencesKey("follow_system_theme")
        private val KEY_READER_THEME_MODE = stringPreferencesKey("reader_theme_mode")
        private val KEY_CUSTOM_BG = stringPreferencesKey("custom_bg")
        private val KEY_CUSTOM_TEXT = stringPreferencesKey("custom_text")
        private val KEY_LIGHT_BG = stringPreferencesKey("reader_light_bg")
        private val KEY_LIGHT_TEXT = stringPreferencesKey("reader_light_text")
        private val KEY_DARK_BG = stringPreferencesKey("reader_dark_bg")
        private val KEY_DARK_TEXT = stringPreferencesKey("reader_dark_text")
        private val KEY_OLED_PURE_BLACK = booleanPreferencesKey("reader_oled_pure_black")
        private val KEY_BG_TEXTURE = stringPreferencesKey("bg_texture")
        private val KEY_BG_TEXTURE_INTENSITY = floatPreferencesKey("bg_texture_intensity")
        private val KEY_BG_TEXTURE_SCALE = floatPreferencesKey("bg_texture_scale")
        private val KEY_BG_TEXTURE_SCROLL_WITH_TEXT = booleanPreferencesKey("bg_texture_scroll_with_text")
        private val KEY_SAVED_THEME_PRESETS = stringPreferencesKey("saved_theme_presets")
        private val KEY_ACTIVE_CUSTOM_PRESET_ID = stringPreferencesKey("active_custom_preset_id")
        private val KEY_BRIGHTNESS = floatPreferencesKey("brightness_override")
        private val KEY_EXTRA_DIM_ENABLED = booleanPreferencesKey("extra_dim_enabled")
        private val KEY_EXTRA_DIM_LEVEL = floatPreferencesKey("extra_dim_level")
        private val KEY_NIGHT_WARMTH_ENABLED = booleanPreferencesKey("night_warmth_enabled")
        private val KEY_NIGHT_WARMTH_LEVEL = floatPreferencesKey("night_warmth_level")
        private val KEY_PUBLISHER_STYLES = booleanPreferencesKey("publisher_styles")
        private val KEY_EPUB_PUBLISHER_STYLES = booleanPreferencesKey("epub_publisher_styles")
        private val KEY_AZW3_PUBLISHER_STYLES = booleanPreferencesKey("azw3_publisher_styles")
        private val KEY_PUBLISHER_COLOR_MODE = stringPreferencesKey("publisher_color_mode")
        private val KEY_FONT_FAMILY = stringPreferencesKey("font_family")
        private val KEY_CUSTOM_FONT_ID = stringPreferencesKey("custom_font_id")
        private val KEY_CURATED_FONT_FAMILIES = stringPreferencesKey("curated_font_families")
        private val KEY_FONT_SIZE_SCALE = floatPreferencesKey("font_size_scale")
        private val KEY_FONT_WEIGHT = intPreferencesKey("font_weight")
        private val KEY_HEADING_BOLD = booleanPreferencesKey("heading_bold")
        private val KEY_HEADING_SIZE_SCALE = floatPreferencesKey("heading_size_scale")
        private val KEY_CHAPTER_TITLE_TOP_MARGIN_LINES = floatPreferencesKey("chapter_title_top_margin_lines")
        private val KEY_CHAPTER_TITLE_BOTTOM_MARGIN_LINES = floatPreferencesKey("chapter_title_bottom_margin_lines")
        private val KEY_LINE_HEIGHT = floatPreferencesKey("line_height")
        private val KEY_PARAGRAPH_SPACING = floatPreferencesKey("paragraph_spacing")
        private val KEY_LETTER_SPACING = floatPreferencesKey("letter_spacing")
        private val KEY_HORIZONTAL_MARGIN = intPreferencesKey("horizontal_margin")
        private val KEY_VERTICAL_MARGIN = intPreferencesKey("vertical_margin")
        private val KEY_TEXT_ALIGNMENT = stringPreferencesKey("text_alignment")
        private val KEY_HYPHENATION = booleanPreferencesKey("hyphenation")
        private val KEY_WRAP_CODE_BLOCKS = booleanPreferencesKey("wrap_code_blocks")
        private val KEY_CHINESE_SCRIPT_MODE = stringPreferencesKey("chinese_script_mode")
        private val KEY_TEXT_REPLACEMENT_RULES = stringPreferencesKey("text_replacement_rules")
        private val KEY_TXT_AUTO_REFLOW_HARD_WRAPS = booleanPreferencesKey("txt_auto_reflow_hard_wraps")
        private val KEY_TXT_FIRST_LINE_INDENT_CJK = booleanPreferencesKey("txt_first_line_indent_cjk")
        private val KEY_TXT_FULL_WIDTH_PUNCTUATION = booleanPreferencesKey("txt_full_width_punctuation")
        private val KEY_TXT_SMART_QUOTES = booleanPreferencesKey("txt_smart_quotes")
        private val KEY_TXT_CJK_LATIN_SPACING = booleanPreferencesKey("txt_cjk_latin_spacing")
        private val KEY_TXT_CHAPTER_PAGE_BREAK = booleanPreferencesKey("txt_chapter_page_break")
        private val KEY_TXT_FOOTNOTE_PEEK_ENABLED = booleanPreferencesKey("txt_footnote_peek_enabled")
        private val KEY_TXT_CHARSET_OVERRIDES = stringPreferencesKey("txt_charset_overrides")
        private val KEY_TXT_TOC_OVERRIDES = stringPreferencesKey("txt_toc_overrides")
        private val KEY_COLUMN_MODE = stringPreferencesKey("column_mode")
        private val KEY_READING_MODE = stringPreferencesKey("reading_mode")
        private val KEY_COMIC_READING_MODE = stringPreferencesKey("comic_reading_mode")
        private val KEY_COMIC_READING_DIRECTION_RTL = booleanPreferencesKey("comic_reading_direction_rtl")
        private val KEY_VOLUME_KEYS = booleanPreferencesKey("volume_keys")
        private val KEY_REMEMBER_JUMP_POSITION = booleanPreferencesKey("remember_jump_position")
        private val KEY_GESTURE_CONFIG = stringPreferencesKey("gesture_config")
        private val KEY_VERTICAL_GESTURE_CONFIG = stringPreferencesKey("vertical_gesture_config")
        private val KEY_ANIMATE_TURNS = booleanPreferencesKey("animate_turns")
        private val KEY_PAGE_TURN_STYLE = stringPreferencesKey("page_turn_style")
        private val KEY_PAGE_TURN_SOUND_ENABLED = booleanPreferencesKey("page_turn_sound_enabled")
        private val KEY_PAGE_TURN_SOUND_VOLUME = floatPreferencesKey("page_turn_sound_volume")
        private val KEY_PAGE_TURN_BACK_FACE_TEXT_ENABLED = booleanPreferencesKey("page_turn_back_face_text_enabled")
        private val KEY_PAGE_TURN_SPEED_MULTIPLIER = floatPreferencesKey("page_turn_speed_multiplier")
        private val KEY_ANIMATE_BOOK_OPEN_TRANSITION = booleanPreferencesKey("animate_book_open_transition")
        private val KEY_DISABLE_ANIM_UNDER_SYSTEM_LOAD = booleanPreferencesKey("disable_anim_under_system_load")
        private val KEY_BOOK_ANIMATION_SPEED = stringPreferencesKey("book_animation_speed")
        private val KEY_BOOK_ANIMATION_SPEED_MULTIPLIER = floatPreferencesKey("book_animation_speed_multiplier")
        private val KEY_BOOK_DEPTH_EFFECT_ENABLED = booleanPreferencesKey("book_depth_effect_enabled")
        private val KEY_BOOK_OPEN_RENDER_QUALITY = stringPreferencesKey("book_open_render_quality")
        private val KEY_PBR_LIBRARY_OPEN_MODE = stringPreferencesKey("pbr_library_open_mode")
        private val KEY_PBR_DETAIL_FULL_ENABLED = booleanPreferencesKey("pbr_detail_full_enabled")
        private val KEY_PBR_POM_ENABLED = booleanPreferencesKey("pbr_pom_enabled")
        private val KEY_PAGE_LIGHTING_OVERLAY_ENABLED = booleanPreferencesKey("page_lighting_overlay_enabled")
        private val KEY_PBR_FULL_MIN_DURATION_MS = intPreferencesKey("pbr_full_min_duration_ms")
        private val KEY_FULL_SCREEN_MODE = booleanPreferencesKey("full_screen_mode")
        private val KEY_HIDE_READER_STATUS_BAR = booleanPreferencesKey("hide_reader_status_bar")
        private val KEY_HIDE_READER_NAV_BAR = booleanPreferencesKey("hide_reader_nav_bar")
        private val KEY_OPEN_LAST_BOOK = booleanPreferencesKey("open_last_book_on_launch")
        private val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on_reading")
        private val KEY_KEEP_SCREEN_ON_MINUTES = intPreferencesKey("keep_screen_on_minutes")
        private val KEY_AUTO_SCROLL_SPEED_DP_PER_SEC = floatPreferencesKey("auto_scroll_speed_dp_per_sec")
        private val KEY_AUTO_SCROLL_PAGE_INTERVAL_SEC = floatPreferencesKey("auto_scroll_page_interval_sec")
        private val KEY_AUTO_SCROLL_PAUSE_ON_TOUCH = booleanPreferencesKey("auto_scroll_pause_on_touch")
        private val KEY_AUTO_SCROLL_KEEP_SCREEN_ON = booleanPreferencesKey("auto_scroll_keep_screen_on")
        private val KEY_EPUB_BACKGROUND_PRELOAD_ENABLED =
            booleanPreferencesKey("epub_background_preload_enabled")
        private val KEY_EPUB_LAST_PAGE_SNAPSHOT_ENABLED =
            booleanPreferencesKey("epub_last_page_snapshot_enabled")
        private val KEY_SHOW_LIBRARY_BOTTOM_BAR = booleanPreferencesKey("show_library_bottom_bar")
        private val KEY_LIBRARY_TITLE_ONLY = booleanPreferencesKey("library_title_only")
        private val KEY_SHOW_LIBRARY_READ_PROGRESS = booleanPreferencesKey("show_library_read_progress")
        private val KEY_LIBRARY_CARD_DISPLAY_MODE = stringPreferencesKey("library_card_display_mode")
        private val KEY_LIBRARY_CARD_FRAME_MODE = stringPreferencesKey("library_card_frame_mode")
        private val KEY_LIBRARY_CARD_ITEMS = stringPreferencesKey("library_card_items_v2")
        private val KEY_LIBRARY_LIST_DISPLAY_MODE = stringPreferencesKey("library_list_display_mode")
        private val KEY_LIBRARY_LIST_FRAME_MODE = stringPreferencesKey("library_list_frame_mode")
        private val KEY_LIBRARY_LIST_ITEMS = stringPreferencesKey("library_list_items")
        private val KEY_LIBRARY_GRID_COLUMNS = intPreferencesKey("library_grid_columns")
        private val KEY_LIBRARY_COVER_RATIO = stringPreferencesKey("library_cover_ratio")
        private val KEY_LIBRARY_COVER_RADIUS_DP = intPreferencesKey("library_cover_radius_dp")
        private val KEY_LIBRARY_BOOK_SHADOW = stringPreferencesKey("library_book_shadow")
        private val KEY_LIBRARY_PROGRESS_STYLE = stringPreferencesKey("library_progress_style")
        private val KEY_LIBRARY_SPINE_WIDTH = stringPreferencesKey("library_spine_width")
        private val KEY_LIBRARY_SPINE_SHOW_RIBBONS = booleanPreferencesKey("library_spine_show_ribbons")
        private val KEY_LIBRARY_SPINE_SHOW_FORMAT = booleanPreferencesKey("library_spine_show_format")
        private val KEY_LIBRARY_SPINE_SHOW_PROGRESS = booleanPreferencesKey("library_spine_show_progress")
        private val KEY_LIBRARY_TITLE_BAR_MODE = stringPreferencesKey("library_title_bar_mode")
        private val KEY_LIBRARY_BAR_ITEMS = stringPreferencesKey("library_bar_items")
        private val KEY_LAST_LIBRARY_COLLECTION_ID = stringPreferencesKey("last_library_collection_id")
        private const val UNSET_LIST_ITEMS = "__UNSET__"
        private val KEY_SHOW_READER_BOTTOM_TAB_BAR = booleanPreferencesKey("show_reader_bottom_tab_bar")
        private val KEY_SHOW_FLOATING_LIGHTING_CONTROL = booleanPreferencesKey("show_floating_lighting_control")
        private val KEY_FLOATING_LIGHTING_X_FRACTION = floatPreferencesKey("floating_lighting_x_fraction")
        private val KEY_FLOATING_LIGHTING_Y_FRACTION = floatPreferencesKey("floating_lighting_y_fraction")
        private val KEY_READER_OVERLAY_BLUR_ENABLED = booleanPreferencesKey("reader_overlay_blur_enabled")
        private val KEY_READER_OVERLAY_GLASS_STYLE = stringPreferencesKey("reader_overlay_glass_style")
        private val KEY_FLOATING_LIBRARY_BOTTOM_BAR = booleanPreferencesKey("floating_library_bottom_bar")
        private val KEY_OVERLAY_FROSTED_BLUR_RADIUS_DP = floatPreferencesKey("overlay_frosted_blur_radius_dp")
        private val KEY_OVERLAY_FROSTED_DIM_LEVEL = floatPreferencesKey("overlay_frosted_dim_level")
        private val KEY_OVERLAY_FROSTED_TRANSPARENCY = floatPreferencesKey("overlay_frosted_transparency")
        private val KEY_OVERLAY_LIQUID_BLUR_RADIUS_DP = floatPreferencesKey("overlay_liquid_blur_radius_dp")
        private val KEY_OVERLAY_LIQUID_DIM_LEVEL = floatPreferencesKey("overlay_liquid_dim_level")
        private val KEY_OVERLAY_LIQUID_TRANSPARENCY = floatPreferencesKey("overlay_liquid_transparency")
        private val KEY_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP = floatPreferencesKey("overlay_liquid_refraction_height_dp")
        private val KEY_OVERLAY_LIQUID_REFRACTION = floatPreferencesKey("overlay_liquid_refraction")
        private val KEY_OVERLAY_LIQUID_DISPERSION = floatPreferencesKey("overlay_liquid_dispersion")
        private val KEY_OVERLAY_LIQUID_HIGHLIGHT = floatPreferencesKey("overlay_liquid_highlight")
        private val KEY_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP =
            floatPreferencesKey("overlay_liquid_lens_refraction_height_dp")
        private val KEY_OVERLAY_LIQUID_LENS_REFRACTION = floatPreferencesKey("overlay_liquid_lens_refraction")
        private val KEY_OVERLAY_LIQUID_LENS_DISPERSION = floatPreferencesKey("overlay_liquid_lens_dispersion")
        private val KEY_OVERLAY_LIQUID_LENS_HIGHLIGHT = floatPreferencesKey("overlay_liquid_lens_highlight")
        private val KEY_OVERLAY_LIQUID_WIGGLE = floatPreferencesKey("overlay_liquid_wiggle")
        private val KEY_OVERLAY_LIQUID_CORNER_RADIUS_DP = floatPreferencesKey("overlay_liquid_corner_radius_dp")
        private val KEY_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP = floatPreferencesKey("overlay_liquid_large_blur_radius_dp")
        private val KEY_OVERLAY_LIQUID_LARGE_DIM_LEVEL = floatPreferencesKey("overlay_liquid_large_dim_level")
        private val KEY_OVERLAY_LIQUID_LARGE_TRANSPARENCY = floatPreferencesKey("overlay_liquid_large_transparency")
        private val KEY_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP = floatPreferencesKey("overlay_liquid_large_refraction_height_dp")
        private val KEY_OVERLAY_LIQUID_LARGE_REFRACTION = floatPreferencesKey("overlay_liquid_large_refraction")
        private val KEY_OVERLAY_LIQUID_LARGE_DISPERSION = floatPreferencesKey("overlay_liquid_large_dispersion")
        private val KEY_OVERLAY_LIQUID_LARGE_HIGHLIGHT = floatPreferencesKey("overlay_liquid_large_highlight")
        private val KEY_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP = floatPreferencesKey("overlay_liquid_large_corner_radius_dp")
        private val KEY_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP = floatPreferencesKey("overlay_liquid_popup_blur_radius_dp")
        private val KEY_OVERLAY_LIQUID_POPUP_TINT_STRENGTH = floatPreferencesKey("overlay_liquid_popup_tint_strength")
        private val KEY_OVERLAY_LIQUID_POPUP_DIM_LEVEL = floatPreferencesKey("overlay_liquid_popup_dim_level")
        private val KEY_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP = floatPreferencesKey("overlay_liquid_popup_refraction_height_dp")
        private val KEY_OVERLAY_LIQUID_POPUP_REFRACTION = floatPreferencesKey("overlay_liquid_popup_refraction")
        private val KEY_OVERLAY_LIQUID_POPUP_DISPERSION = floatPreferencesKey("overlay_liquid_popup_dispersion")
        private val KEY_OVERLAY_LIQUID_POPUP_HIGHLIGHT = floatPreferencesKey("overlay_liquid_popup_highlight")
        private val KEY_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP = floatPreferencesKey("overlay_liquid_popup_corner_radius_dp")
        private val KEY_OVERLAY_LIQUID_POPUP_TINT_HEX = stringPreferencesKey("overlay_liquid_popup_tint_hex")
        private val KEY_OVERLAY_GLASS_TINT_HEX = stringPreferencesKey("overlay_glass_tint_hex")
        private val KEY_TTS_OVERLAY_BLUR_ENABLED = booleanPreferencesKey("tts_overlay_blur_enabled")
        private val KEY_TTS_PLAYER_GLASS_STYLE = stringPreferencesKey("tts_player_glass_style")
        private val KEY_TTS_PLAYER_DIM_LEVEL = floatPreferencesKey("tts_player_dim_level")
        private val KEY_TTS_PLAYER_TRANSPARENCY = floatPreferencesKey("tts_player_transparency")
        private val KEY_TTS_PLAYER_BLUR_RADIUS_DP = floatPreferencesKey("tts_player_blur_radius_dp")
        private val KEY_TTS_PLAYER_DEPTH = floatPreferencesKey("tts_player_depth")
        private val KEY_TTS_PLAYER_SHADOW = floatPreferencesKey("tts_player_shadow")
        private val KEY_TTS_LIQUID_GLASS_DIM_LEVEL = floatPreferencesKey("tts_liquid_glass_dim_level")
        private val KEY_TTS_LIQUID_GLASS_CORNER_RADIUS_DP = floatPreferencesKey("tts_liquid_glass_corner_radius_dp")
        private val KEY_READER_BOTTOM_BAR_ITEMS = stringPreferencesKey("reader_bottom_bar_items")
        private val KEY_READER_TOP_BAR_ITEMS = stringPreferencesKey("reader_top_bar_items")
        private val KEY_READER_MENU_ORDER = stringPreferencesKey("reader_menu_order")
        private val KEY_READER_HIDDEN_CONTROLS = stringPreferencesKey("reader_hidden_controls")
        private val KEY_TTS_ENGINE_TYPE = stringPreferencesKey("tts_engine_type")
        private val KEY_TTS_ENGINE_PACKAGE = stringPreferencesKey("tts_engine_package")
        private val KEY_TTS_GEMINI_MODEL = stringPreferencesKey("tts_gemini_model")
        private val KEY_TTS_GEMINI_STYLE_PROMPT = stringPreferencesKey("tts_gemini_style_prompt")
        private val KEY_TTS_GEMINI_AUTO_FALLBACK_MODEL = booleanPreferencesKey("tts_gemini_auto_fallback_model")
        private val KEY_TTS_GEMINI_AUTO_FALLBACK_OFFLINE = booleanPreferencesKey("tts_gemini_auto_fallback_offline")
        private val KEY_TTS_OPENAI_BASE_URL = stringPreferencesKey("tts_openai_base_url")
        private val KEY_TTS_OPENAI_MODEL = stringPreferencesKey("tts_openai_model")
        private val KEY_TTS_OPENAI_CUSTOM_VOICE = stringPreferencesKey("tts_openai_custom_voice")
        private val KEY_TTS_MULTILINGUAL = booleanPreferencesKey("tts_multilingual_mode")
        private val KEY_TTS_STRIP_QUOTES_SYMBOLS = booleanPreferencesKey("tts_strip_quotes_symbols")
        private val KEY_TTS_DOUBLE_TAP_JUMP = booleanPreferencesKey("tts_double_tap_jump_sentence")
        private val KEY_TTS_LANGUAGE_TAG = stringPreferencesKey("tts_language_tag")
        private val KEY_TTS_VOICE_ID = stringPreferencesKey("tts_voice_id")
        private val KEY_TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        private val KEY_TTS_PITCH = floatPreferencesKey("tts_pitch")
        private val KEY_TTS_AI_DIALOGUE_ENABLED = booleanPreferencesKey("tts_ai_dialogue_enabled")
        private val KEY_TTS_AI_TONE_MODULATION = booleanPreferencesKey("tts_ai_tone_modulation")
        private val KEY_TTS_AI_BACKEND = stringPreferencesKey("tts_ai_backend")
        private val KEY_TTS_AI_MODEL_ID = stringPreferencesKey("tts_ai_model_id")
        private val KEY_TTS_VOICE_MALE_1 = stringPreferencesKey("tts_voice_male_1")
        private val KEY_TTS_VOICE_MALE_2 = stringPreferencesKey("tts_voice_male_2")
        private val KEY_TTS_VOICE_FEMALE_1 = stringPreferencesKey("tts_voice_female_1")
        private val KEY_TTS_VOICE_FEMALE_2 = stringPreferencesKey("tts_voice_female_2")
        private val KEY_SHOW_FOOTER_BAR = booleanPreferencesKey("show_footer_bar")
        private val KEY_SHOW_FOOTER_CHAPTER = booleanPreferencesKey("show_footer_chapter")
        private val KEY_SHOW_FOOTER_PROGRESS = booleanPreferencesKey("show_footer_progress")
        private val KEY_SHOW_FOOTER_CHAPTER_PROGRESS = booleanPreferencesKey("show_footer_chapter_progress")
        private val KEY_SHOW_FOOTER_PAGE_NUMBER = booleanPreferencesKey("show_footer_page_number")
        private val KEY_SHOW_FOOTER_CHAPTER_PAGE_NUMBER = booleanPreferencesKey("show_footer_chapter_page_number")
        private val KEY_SHOW_FOOTER_PROGRESS_BAR = booleanPreferencesKey("show_footer_progress_bar")
        private val KEY_SHOW_FOOTER_CHAPTER_PROGRESS_BAR = booleanPreferencesKey("show_footer_chapter_progress_bar")
        private val KEY_SHOW_FOOTER_BATTERY = booleanPreferencesKey("show_footer_battery")
        private val KEY_FOOTER_TIME_FORMAT = stringPreferencesKey("footer_time_format")
        private val KEY_SHOW_FOOTER_SEPARATOR = booleanPreferencesKey("show_footer_separator")
        private val KEY_LOCAL_AI_BACKEND = stringPreferencesKey("local_ai_backend")
        private val KEY_SELECTED_LOCAL_AI_MODEL_ID = stringPreferencesKey("selected_local_ai_model_id")
        private val KEY_AI_API_BASE_URL = stringPreferencesKey("ai_api_base_url")
        private val KEY_AI_API_MODEL = stringPreferencesKey("ai_api_model")
        private val KEY_DISABLED_DICTIONARY_PACK_IDS = stringPreferencesKey("disabled_dictionary_pack_ids")
        private val KEY_PINNED_EXTERNAL_DICTIONARY_APP_IDS = stringPreferencesKey("pinned_external_dictionary_app_ids")
        private val KEY_EXTERNAL_DICTIONARY_APPS_CONFIGURED = booleanPreferencesKey("external_dictionary_apps_configured")
        private val KEY_EXTERNAL_DICTIONARY_APP_PLACEMENTS = stringPreferencesKey("external_dictionary_app_placements")
        private val KEY_PREFERRED_DEFINITION_LANGUAGE = stringPreferencesKey("preferred_definition_language")
        private val KEY_DICTIONARY_PACK_LANGUAGES = stringPreferencesKey("dictionary_pack_languages")
        private val KEY_BOOK_COVER_STYLES = stringPreferencesKey("book_cover_styles")
        private val KEY_EPUB_RENDER_ENGINE_MODE = stringPreferencesKey("epub_render_engine_mode")
        private val KEY_BOOK_RENDER_ENGINE_MODES = stringPreferencesKey("book_render_engine_modes")
        private val KEY_BOOK_THEME_OVERRIDES = stringPreferencesKey("book_theme_overrides")
        private val KEY_BOOK_PUBLISHER_STYLE_OVERRIDES = stringPreferencesKey("book_publisher_style_overrides")
        private val KEY_IR_NATIVE_MATH_ENABLED = booleanPreferencesKey("ir_native_math_enabled")
        private val KEY_CUSTOM_FONTS = stringPreferencesKey("custom_fonts")
        private val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        private val KEY_APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        private val KEY_ACCENT_COLOR_HEX = stringPreferencesKey("accent_color_hex")
        private val KEY_AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        private val KEY_INCLUDE_BETA_UPDATES = booleanPreferencesKey("include_beta_updates")
        private val KEY_DEVELOPER_OPTIONS_ENABLED = booleanPreferencesKey("developer_options_enabled")
        private val KEY_DEVELOPER_PBR_VISUALS_ENABLED =
            booleanPreferencesKey("developer_pbr_visuals_enabled")
        private val KEY_RUST_RENDER_ENGINE_ENABLED =
            booleanPreferencesKey("rust_render_engine_enabled")
        private val KEY_COVER_LIGHT_X = floatPreferencesKey("cover_light_x")
        private val KEY_COVER_LIGHT_Y = floatPreferencesKey("cover_light_y")
        private val KEY_COVER_LIGHT_Z = floatPreferencesKey("cover_light_z")
        private val KEY_COVER_LIGHT_INTENSITY = floatPreferencesKey("cover_light_intensity")
        private val KEY_COVER_LIGHT_WARMTH = floatPreferencesKey("cover_light_warmth")
        private val KEY_TRACK_READING_STATS = booleanPreferencesKey("track_reading_stats")
        private val KEY_READING_STATS_IDLE_TIMEOUT_MINUTES =
            intPreferencesKey("reading_stats_idle_timeout_minutes")
        private val KEY_SCAN_AUTOSTART = booleanPreferencesKey("scan_autostart")
        private val KEY_SCAN_EVERYWHERE = booleanPreferencesKey("scan_everywhere")
        private val KEY_SCAN_DOWNLOADS = booleanPreferencesKey("scan_downloads")
        private val KEY_SCAN_SELECTED_FOLDERS = booleanPreferencesKey("scan_selected_folders")
        private val KEY_SCAN_DISCOVER_TXT = booleanPreferencesKey("scan_discover_txt")
        private val KEY_SCAN_MIN_TXT_BYTES = longPreferencesKey("scan_min_txt_bytes")
        private val KEY_SCAN_INCLUDE_HIDDEN = booleanPreferencesKey("scan_include_hidden")
        private val KEY_SCAN_FORMATS = stringPreferencesKey("scan_formats")
        private val KEY_SCAN_EXCLUDED_PATHS = stringPreferencesKey("scan_excluded_paths")
        private val KEY_SCAN_EXCLUDED_PATTERNS = stringPreferencesKey("scan_excluded_patterns")
        private val KEY_RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        private val KEY_CUSTOM_BG_TEXTURES = stringPreferencesKey("custom_bg_textures")
        private val KEY_ACTIVE_CUSTOM_TEXTURE_ID = stringPreferencesKey("active_custom_texture_id")
        private const val CUSTOM_TEXTURE_FIELD_COUNT = 5
        private const val MAX_RECENT_SEARCHES = 8

        internal fun encodeCustomFonts(fonts: List<CustomFont>): String =
            fonts.joinToString(FONT_RECORD_SEP) { font ->
                listOf(
                    font.id,
                    font.displayName,
                    font.fileName,
                    font.filePath,
                    font.format,
                    font.supportsVariableWeight.toString(),
                ).joinToString(FONT_FIELD_SEP) { it.replace(FONT_FIELD_SEP, " ").replace(FONT_RECORD_SEP, " ") }
            }

        internal fun decodeCustomFonts(raw: String): List<CustomFont> {
            if (raw.isBlank()) return emptyList()
            return raw.split(FONT_RECORD_SEP).mapNotNull { line ->
                val parts = line.split(FONT_FIELD_SEP)
                if (parts.size < FONT_FIELD_COUNT) {
                    null
                } else {
                    CustomFont(
                        id = parts[0],
                        displayName = parts[1],
                        fileName = parts[2],
                        filePath = parts[3],
                        format = parts[4],
                        supportsVariableWeight = parts[5].toBooleanStrictOrNull() ?: false,
                    )
                }
            }
        }

        internal fun encodeThemePresets(presets: List<CustomThemePreset>): String =
            presets.joinToString(FONT_RECORD_SEP) { preset ->
                listOf(
                    preset.id,
                    preset.name,
                    ReaderSettings.normalizeHexColor(preset.backgroundHex, "#FFFFFF"),
                    ReaderSettings.normalizeHexColor(preset.textHex, "#1A1A1A"),
                    preset.illustrationId.orEmpty(),
                    preset.darkBackgroundHex
                        ?.takeIf { ReaderSettings.isValidHexColor(it) }
                        ?.uppercase()
                        .orEmpty(),
                    preset.darkTextHex
                        ?.takeIf { ReaderSettings.isValidHexColor(it) }
                        ?.uppercase()
                        .orEmpty(),
                ).joinToString(FONT_FIELD_SEP) { it.replace(FONT_FIELD_SEP, " ").replace(FONT_RECORD_SEP, " ") }
            }

        internal fun decodeThemePresets(raw: String): List<CustomThemePreset> {
            if (raw.isBlank()) return emptyList()
            return raw.split(FONT_RECORD_SEP).mapNotNull { line ->
                val parts = line.split(FONT_FIELD_SEP)
                if (parts.size < PRESET_FIELD_COUNT) {
                    null
                } else {
                    CustomThemePreset(
                        id = parts[0],
                        name = parts[1],
                        backgroundHex = ReaderSettings.normalizeHexColor(parts[2], "#FFFFFF"),
                        textHex = ReaderSettings.normalizeHexColor(parts[3], "#1A1A1A"),
                        illustrationId = parts.getOrNull(PRESET_FIELD_COUNT)?.trim()?.takeIf { it.isNotEmpty() },
                        darkBackgroundHex =
                            parts
                                .getOrNull(PRESET_FIELD_COUNT + 1)
                                ?.trim()
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase(),
                        darkTextHex =
                            parts
                                .getOrNull(PRESET_FIELD_COUNT + 2)
                                ?.trim()
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase(),
                    )
                }
            }
        }

        internal fun encodeCustomTextures(textures: List<CustomBackgroundTexture>): String =
            textures.joinToString(FONT_RECORD_SEP) { tex ->
                listOf(
                    tex.id,
                    tex.name,
                    tex.lightFilePath,
                    tex.darkFilePath,
                    tex.tileRepeat.toString(),
                ).joinToString(FONT_FIELD_SEP) { it.replace(FONT_FIELD_SEP, " ").replace(FONT_RECORD_SEP, " ") }
            }

        internal fun decodeCustomTextures(raw: String): List<CustomBackgroundTexture> {
            if (raw.isBlank()) return emptyList()
            return raw.split(FONT_RECORD_SEP).mapNotNull { line ->
                val parts = line.split(FONT_FIELD_SEP)
                if (parts.size < CUSTOM_TEXTURE_FIELD_COUNT) {
                    null
                } else {
                    CustomBackgroundTexture(
                        id = parts[0],
                        name = parts[1],
                        lightFilePath = parts[2],
                        darkFilePath = parts[3],
                        tileRepeat = parts[4].toBooleanStrictOrNull() ?: true,
                    )
                }
            }
        }
    }
}
