package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelContractTest {
    @Test
    fun bookIdentityIsDeterministicAndDeduplicatesWhitespace() {
        val first =
            BookIdentity.generateId(
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "content://com.android.externalstorage.documents/document/book.epub",
            )
        val second =
            BookIdentity.generateId(
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "  content://com.android.externalstorage.documents/document/book.epub  ",
            )
        val different =
            BookIdentity.generateId(
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "content://com.android.externalstorage.documents/document/other.epub",
            )
        assertEquals(first, second)
        assertNotEquals(first, different)
    }

    @Test
    fun bookEffectiveMetadataPrefersOverrides() {
        val book =
            Book(
                id = BookId("abc123"),
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "content://book",
                format = BookFormat.EPUB,
                title = "Original Title",
                author = "Original Author",
                coverPath = "/orig/cover.png",
                titleOverride = "Custom Title",
                authorOverride = "  ",
                coverOverridePath = "/custom/cover.png",
            )
        assertEquals("Custom Title", book.effectiveTitle)
        assertEquals("Original Author", book.effectiveAuthor)
        assertEquals("/custom/cover.png", book.effectiveCoverPath)
    }

    @Test
    fun locatorCodecRoundTripsEscapedFields() {
        val original =
            LocatorData(
                href = "/OEBPS/ch1.xhtml",
                type = "application/xhtml+xml",
                title = "Chapter 1: \"Beginnings\"",
                progression = 0.42,
                totalProgression = 0.15,
                position = 12,
                highlightText = "Line 1\nLine 2",
                textBefore = "Before\\slash",
                textAfter = "After\ttab",
            )
        val encoded = LocatorCodec.encode(original)
        val decoded = LocatorCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(original.href, decoded!!.href)
        assertEquals(original.type, decoded.type)
        assertEquals(original.title, decoded.title)
        assertEquals(original.progression, decoded.progression)
        assertEquals(original.totalProgression, decoded.totalProgression)
        assertEquals(original.position, decoded.position)
        assertEquals(original.highlightText, decoded.highlightText)
        assertEquals(original.textBefore, decoded.textBefore)
        assertEquals(original.textAfter, decoded.textAfter)
    }

    @Test
    fun locatorCodecRoundTripsDurableAnchorFields() {
        val original =
            LocatorData(
                href = "line:420",
                type = BookFormat.EPUB.mimeType,
                title = "Chapter 3",
                progression = 0.35,
                totalProgression = 0.18,
                position = 64,
                highlightText = "The fog lifted slowly",
                textBefore = "At dawn, ",
                textAfter = " over the bay.",
                chapterIndex = 2,
                blockId = "sec\"3\\p-14",
                blockIndex = 14,
                utf16Offset = 128,
                anchorVersion = LocatorData.CURRENT_ANCHOR_VERSION,
            )
        assertTrue(original.hasDurableAnchor)
        val encoded = LocatorCodec.encode(original)
        assertTrue(encoded.contains("\"locations\":{"))
        assertTrue(encoded.contains("\"chapterIndex\":2"))
        assertTrue(encoded.contains("\"blockIndex\":14"))
        assertTrue(encoded.contains("\"utf16Offset\":128"))
        assertTrue(encoded.contains("\"anchorVersion\":1"))

        val decoded = LocatorCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(original.chapterIndex, decoded!!.chapterIndex)
        assertEquals(original.blockId, decoded.blockId)
        assertEquals(original.blockIndex, decoded.blockIndex)
        assertEquals(original.utf16Offset, decoded.utf16Offset)
        assertEquals(original.anchorVersion, decoded.anchorVersion)
        assertEquals(original.position, decoded.position)
        assertEquals(original.highlightText, decoded.highlightText)
        assertEquals(original.textBefore, decoded.textBefore)
        assertEquals(original.textAfter, decoded.textAfter)
        assertTrue(decoded.hasDurableAnchor)
    }

    @Test
    fun locatorCodecDecodesLegacyJsonWithoutDurableAnchorFields() {
        val legacyJson =
            """{"href":"line:88","type":"application/epub+zip","title":"Ch 1","locations":{"progression":0.5,"totalProgression":0.25,"position":12},"text":{"highlight":"Old bookmark"}}"""
        val decoded = LocatorCodec.decode(legacyJson)
        assertNotNull(decoded)
        assertEquals("line:88", decoded!!.href)
        assertEquals(0.5, decoded.progression!!, 1e-9)
        assertEquals(0.25, decoded.totalProgression!!, 1e-9)
        assertEquals(12, decoded.position)
        assertEquals("Old bookmark", decoded.highlightText)
        assertNull(decoded.chapterIndex)
        assertNull(decoded.blockId)
        assertNull(decoded.blockIndex)
        assertNull(decoded.utf16Offset)
        assertNull(decoded.anchorVersion)
        assertFalse(decoded.hasDurableAnchor)
    }

    @Test
    fun locatorCodecIgnoresAnchorLikeTokensInsideHighlightText() {
        val encoded =
            LocatorCodec.encode(
                LocatorData(
                    href = "line:10",
                    type = BookFormat.EPUB.mimeType,
                    highlightText = """example "locations":{"chapterIndex":99,"blockId":"fake","blockIndex":77}""",
                    chapterIndex = 1,
                    blockId = "real-p2",
                    blockIndex = 2,
                    utf16Offset = 5,
                    anchorVersion = LocatorData.CURRENT_ANCHOR_VERSION,
                ),
            )
        val decoded = LocatorCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.chapterIndex)
        assertEquals("real-p2", decoded.blockId)
        assertEquals(2, decoded.blockIndex)
        assertEquals(5, decoded.utf16Offset)
    }

    @Test
    fun tapZoneResolverHandlesLtrAndRtlBoundaries() {
        assertEquals(TapZone.PREVIOUS, TapZoneResolver.resolve(0.0f))
        assertEquals(TapZone.PREVIOUS, TapZoneResolver.resolve(0.29f))
        assertEquals(TapZone.CENTER_OVERLAY, TapZoneResolver.resolve(0.30f))
        assertEquals(TapZone.CENTER_OVERLAY, TapZoneResolver.resolve(0.50f))
        assertEquals(TapZone.CENTER_OVERLAY, TapZoneResolver.resolve(0.70f))
        assertEquals(TapZone.NEXT, TapZoneResolver.resolve(0.71f))
        assertEquals(TapZone.NEXT, TapZoneResolver.resolve(1.0f))

        assertEquals(TapZone.NEXT, TapZoneResolver.resolve(0.10f, rtl = true))
        assertEquals(TapZone.CENTER_OVERLAY, TapZoneResolver.resolve(0.50f, rtl = true))
        assertEquals(TapZone.PREVIOUS, TapZoneResolver.resolve(0.90f, rtl = true))
    }

    @Test
    fun readerSettingsNormalizesAndClampsValues() {
        val settings =
            ReaderSettings(
                fontSizeScale = 10f,
                fontWeight = 50,
                lineHeight = 0.2f,
                horizontalMarginDp = -10,
                verticalMarginDp = 120,
            )
        assertEquals(ReaderSettings.MAX_FONT_SCALE, settings.sanitizedFontSizeScale)
        assertEquals(ReaderSettings.MIN_FONT_WEIGHT, settings.sanitizedFontWeight)
        assertEquals(ReaderSettings.MIN_LINE_HEIGHT, settings.sanitizedLineHeight)
        assertEquals(ReaderSettings.MIN_MARGIN_DP, settings.sanitizedHorizontalMarginDp)
        assertEquals(ReaderSettings.MAX_MARGIN_DP, settings.sanitizedVerticalMarginDp)
        assertTrue(ReaderSettings.isValidHexColor("#1a2B3c"))
        assertFalse(ReaderSettings.isValidHexColor("not-a-color"))
        assertEquals("#AABBCC", ReaderSettings.normalizeHexColor("aabbcc", "#000000"))
    }

    @Test
    fun readerOverlayBlurSettingsUseExpectedDefaults() {
        val defaults = ReaderSettings()
        assertFalse(defaults.readerOverlayBlurEnabled)
        assertEquals(TtsPlayerGlassStyle.SOLID, defaults.readerOverlayGlassStyle)
        assertFalse(defaults.floatingLibraryBottomBar)
        assertEquals(0.02f, defaults.sanitizedOverlayLiquidDispersion, 0.001f)
        assertEquals(0.02f, defaults.sanitizedOverlayLiquidLensDispersion, 0.001f)
        assertEquals(0.15f, defaults.sanitizedOverlayLiquidLensRefraction, 0.001f)
        assertEquals(2f, defaults.sanitizedOverlayLiquidBlurRadiusDp, 0.001f)
        assertEquals(0.0f, defaults.sanitizedOverlayLiquidDimLevel, 0.001f)
        assertEquals(0.65f, defaults.sanitizedOverlayLiquidTransparency, 0.001f)
        assertEquals(20f, defaults.sanitizedOverlayLiquidRefractionHeightDp, 0.001f)
        assertEquals(0.60f, defaults.sanitizedOverlayLiquidRefraction, 0.001f)
        assertEquals(0.75f, defaults.sanitizedOverlayLiquidHighlight, 0.001f)
        assertEquals(24f, defaults.sanitizedOverlayLiquidCornerRadiusDp, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_OVERLAY_GLASS_TINT_HEX, defaults.overlayGlassTintHex)
        assertEquals(18f, defaults.sanitizedOverlayLiquidPopupBlurRadiusDp, 0.001f)
        assertEquals(0.60f, defaults.sanitizedOverlayLiquidPopupTintStrength, 0.001f)
        assertEquals(10f, defaults.sanitizedOverlayLiquidPopupRefractionHeightDp, 0.001f)
        assertEquals(0.30f, defaults.sanitizedOverlayLiquidPopupRefraction, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_TINT_HEX, defaults.overlayLiquidPopupTintHex)
        assertEquals(10f, defaults.sanitizedOverlayLiquidLargeBlurRadiusDp, 0.001f)
        assertEquals(0.64f, defaults.sanitizedOverlayLiquidLargeTransparency, 0.001f)
        assertEquals(0.66f, defaults.sanitizedOverlayLiquidLargeRefraction, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_OVERLAY_FROSTED_BLUR_RADIUS_DP, defaults.sanitizedOverlayFrostedBlurRadiusDp, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_OVERLAY_LIQUID_BLUR_RADIUS_DP, defaults.sanitizedOverlayLiquidBlurRadiusDp, 0.001f)
        assertTrue(defaults.ttsOverlayBlurEnabled)
        assertEquals(TtsPlayerGlassStyle.AUTO, defaults.ttsPlayerGlassStyle)
        assertEquals(TtsPlayerGlassStyle.FROSTED, defaults.effectiveTtsPlayerGlassStyle)
        assertEquals(ReaderSettings.DEFAULT_TTS_PLAYER_DIM_LEVEL, defaults.sanitizedTtsPlayerDimLevel, 0.001f)
        assertEquals(0.50f, defaults.sanitizedTtsPlayerDimLevel, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_TTS_PLAYER_TRANSPARENCY, defaults.sanitizedTtsPlayerTransparency, 0.001f)
        assertEquals(0.60f, defaults.sanitizedTtsPlayerTransparency, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP, defaults.sanitizedTtsPlayerBlurRadiusDp, 0.001f)
        assertEquals(0f, defaults.sanitizedTtsPlayerDepth, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW, defaults.sanitizedTtsPlayerShadow, 0.001f)
        assertEquals(ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL, defaults.sanitizedTtsLiquidGlassDimLevel, 0.001f)
        assertEquals(
            ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
            defaults.sanitizedTtsLiquidGlassCornerRadiusDp,
            0.001f,
        )
        assertFalse(defaults.nightWarmthEnabled)
        assertEquals(ReaderSettings.DEFAULT_NIGHT_WARMTH_LEVEL, defaults.sanitizedNightWarmthLevel, 0.001f)

        val clamped =
            ReaderSettings(
                ttsPlayerDimLevel = 5f,
                ttsPlayerTransparency = -1f,
                ttsPlayerBlurRadiusDp = 99f,
                ttsPlayerDepth = 2f,
                ttsPlayerShadow = -2f,
                ttsLiquidGlassDimLevel = 3f,
                ttsLiquidGlassCornerRadiusDp = 99f,
            )
        assertEquals(ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL, clamped.sanitizedTtsPlayerDimLevel, 0.001f)
        assertEquals(ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY, clamped.sanitizedTtsPlayerTransparency, 0.001f)
        assertEquals(ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP, clamped.sanitizedTtsPlayerBlurRadiusDp, 0.001f)
        assertEquals(ReaderSettings.MAX_TTS_PLAYER_DEPTH, clamped.sanitizedTtsPlayerDepth, 0.001f)
        assertEquals(ReaderSettings.MIN_TTS_PLAYER_SHADOW, clamped.sanitizedTtsPlayerShadow, 0.001f)
        assertEquals(ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL, clamped.sanitizedTtsLiquidGlassDimLevel, 0.001f)
        assertEquals(
            ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
            clamped.sanitizedTtsLiquidGlassCornerRadiusDp,
            0.001f,
        )
        assertEquals(
            ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
            ReaderSettings(ttsLiquidGlassCornerRadiusDp = 1f).sanitizedTtsLiquidGlassCornerRadiusDp,
            0.001f,
        )
        assertEquals(
            ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP,
            ReaderSettings(ttsPlayerBlurRadiusDp = -5f).sanitizedTtsPlayerBlurRadiusDp,
            0.001f,
        )
        assertEquals(
            ReaderSettings.MAX_NIGHT_WARMTH_LEVEL,
            ReaderSettings(nightWarmthLevel = 2f).sanitizedNightWarmthLevel,
            0.001f,
        )
        assertEquals(
            ReaderSettings.MIN_NIGHT_WARMTH_LEVEL,
            ReaderSettings(nightWarmthLevel = -1f).sanitizedNightWarmthLevel,
            0.001f,
        )
    }

    @Test
    fun liquidGlassAvailableWithoutDeveloperOptions() {
        val devOffLiquid =
            ReaderSettings(
                developerOptionsEnabled = false,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
                ttsPlayerGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
            )
        assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, devOffLiquid.effectiveReaderOverlayGlassStyle)
        assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, devOffLiquid.effectiveTtsPlayerGlassStyle)

        val devOnLiquid =
            ReaderSettings(
                developerOptionsEnabled = true,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
                ttsPlayerGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
            )
        assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, devOnLiquid.effectiveReaderOverlayGlassStyle)
        assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, devOnLiquid.effectiveTtsPlayerGlassStyle)

        val devOffStandard =
            ReaderSettings(
                developerOptionsEnabled = false,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.SOLID,
                ttsPlayerGlassStyle = TtsPlayerGlassStyle.FROSTED,
            )
        assertEquals(TtsPlayerGlassStyle.SOLID, devOffStandard.effectiveReaderOverlayGlassStyle)
        assertEquals(TtsPlayerGlassStyle.FROSTED, devOffStandard.effectiveTtsPlayerGlassStyle)

        val autoOverSolid =
            ReaderSettings(
                developerOptionsEnabled = false,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.SOLID,
                ttsPlayerGlassStyle = TtsPlayerGlassStyle.AUTO,
            )
        assertEquals(TtsPlayerGlassStyle.FROSTED, autoOverSolid.effectiveTtsPlayerGlassStyle)

        val autoOverFrosted =
            ReaderSettings(
                developerOptionsEnabled = false,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.FROSTED,
                ttsPlayerGlassStyle = TtsPlayerGlassStyle.AUTO,
            )
        assertEquals(TtsPlayerGlassStyle.FROSTED, autoOverFrosted.effectiveTtsPlayerGlassStyle)

        val autoOverLiquid =
            ReaderSettings(
                developerOptionsEnabled = false,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
                ttsPlayerGlassStyle = TtsPlayerGlassStyle.AUTO,
            )
        assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, autoOverLiquid.effectiveTtsPlayerGlassStyle)
    }

    @Test
    fun pbrInspectorRequiresDeveloperOptionsAndVisualsToggle() {
        assertEquals(
            false,
            ReaderSettings(developerOptionsEnabled = false, developerPbrVisualsEnabled = true).showPbrInspectorControls,
        )
        assertEquals(
            false,
            ReaderSettings(developerOptionsEnabled = true, developerPbrVisualsEnabled = false).showPbrInspectorControls,
        )
        assertEquals(
            true,
            ReaderSettings(developerOptionsEnabled = true, developerPbrVisualsEnabled = true).showPbrInspectorControls,
        )
    }

    @Test
    fun deviceLoadTierDegradesShadersUnderPressure() {
        val autoSettings = ReaderSettings(pbrLibraryOpenMode = BookOpenShaderMode.AUTO)
        val fullNormal = autoSettings.resolveBookOpenEffects(fromDetailPage = false, effectiveDurationMs = 900)
        assertEquals(true, fullNormal.liveCoverPbr)

        val moderateAuto =
            autoSettings.resolveBookOpenEffects(
                fromDetailPage = false,
                effectiveDurationMs = 900,
                loadTier = DeviceLoadTier.MODERATE,
            )
        assertEquals(false, moderateAuto.liveCoverPbr)
        assertEquals(false, moderateAuto.coverPom)
        assertEquals(false, moderateAuto.pageLightingOverlay)

        // Manual FULL override stays honored under MODERATE load, but drops under SEVERE load.
        val manualFull = ReaderSettings(pbrLibraryOpenMode = BookOpenShaderMode.FULL)
        assertEquals(
            true,
            manualFull
                .resolveBookOpenEffects(
                    fromDetailPage = false,
                    effectiveDurationMs = 300,
                    loadTier = DeviceLoadTier.MODERATE,
                ).liveCoverPbr,
        )
        assertEquals(
            false,
            manualFull
                .resolveBookOpenEffects(
                    fromDetailPage = false,
                    effectiveDurationMs = 900,
                    loadTier = DeviceLoadTier.SEVERE,
                ).liveCoverPbr,
        )

        // Turning off disableAnimationUnderSystemLoad keeps animations/effects active under load.
        val loadOptOut =
            ReaderSettings(
                pbrLibraryOpenMode = BookOpenShaderMode.AUTO,
                disableAnimationUnderSystemLoad = false,
            )
        assertEquals(
            true,
            loadOptOut
                .resolveBookOpenEffects(
                    fromDetailPage = false,
                    effectiveDurationMs = 900,
                    loadTier = DeviceLoadTier.SEVERE,
                ).liveCoverPbr,
        )
        assertEquals(
            true,
            loadOptOut
                .resolveBookOpenEffects(
                    fromDetailPage = false,
                    effectiveDurationMs = 900,
                    loadTier = DeviceLoadTier.MODERATE,
                ).liveCoverPbr,
        )
    }
}
