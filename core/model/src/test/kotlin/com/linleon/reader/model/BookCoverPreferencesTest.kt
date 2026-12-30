package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCoverPreferencesTest {
    @Test
    fun styleCodecRoundTripsCustomValuesAndSkipsDefaults() {
        val styles =
            mapOf(
                "book-a" to
                    BookCoverStyle(
                        renderMode = BookCoverRenderMode.GENERATED,
                        material = BookCoverMaterial.BINDERY_WEAVE,
                        colorHex = "#6e3b3b",
                    ),
                "book-b" to
                    BookCoverStyle(
                        renderMode = BookCoverRenderMode.ARTWORK,
                        material = BookCoverMaterial.MATTE_BOARD,
                        colorHex = null,
                    ),
                "book-default" to BookCoverStyle(),
            )
        val encoded = BookCoverStyleCodec.encodeMap(styles)
        val decoded = BookCoverStyleCodec.decodeMap(encoded)

        assertEquals(2, decoded.size)
        assertNull(decoded["book-default"])
        assertEquals(BookCoverRenderMode.GENERATED, decoded["book-a"]?.renderMode)
        assertEquals(BookCoverMaterial.BINDERY_WEAVE, decoded["book-a"]?.material)
        assertEquals("#6E3B3B", decoded["book-a"]?.colorHex)
        assertEquals(BookCoverRenderMode.ARTWORK, decoded["book-b"]?.renderMode)
        assertEquals(BookCoverMaterial.MATTE_BOARD, decoded["book-b"]?.material)
        assertNull(decoded["book-b"]?.colorHex)
    }

    @Test
    fun styleCodecRoundTripsFullLayeredCustomization() {
        val custom =
            BookCoverStyle(
                renderMode = BookCoverRenderMode.GENERATED,
                material = BookCoverMaterial.MATTE_BOARD,
                colorHex = "#173a5e",
                textColorHex = "#eee7d7",
                binding = BookCoverBinding.STITCHED,
                frame = BookCoverFrame.ORNATE,
                pattern = BookCoverPattern.SEIGAIHA,
                patternIntensity = BookCoverPatternIntensity.BOLD,
                patternPlacement = BookCoverPatternPlacement.BORDER,
                motif = BookCoverMotif.SHANSHUI,
                motifPosition = BookCoverMotifPosition.BOTTOM,
                motifSize = BookCoverMotifSize.LARGE,
                motifTint = BookCoverMotifTint.GOLD,
                textLayout = BookCoverTextLayout.VERTICAL_SLIP,
                fontStyle = BookCoverFontStyle.SERIF,
                showRibbon = true,
            )
        val decoded = BookCoverStyleCodec.decodeStyle(BookCoverStyleCodec.encodeStyle(custom))
        assertEquals(custom.copy(colorHex = "#173A5E", textColorHex = "#EEE7D7"), decoded)
        assertFalse(custom.isDefault)
        assertFalse(custom.hasDefaultDesign)
    }

    @Test
    fun legacyEncodedStringsAndInvalidEnumsFallbackGracefully() {
        val legacyThree = BookCoverStyleCodec.decodeStyle("GENERATED|BINDERY_WEAVE|#6E3B3B")
        assertEquals(BookCoverRenderMode.GENERATED, legacyThree?.renderMode)
        assertEquals(BookCoverMaterial.BINDERY_WEAVE, legacyThree?.material)
        assertEquals("#6E3B3B", legacyThree?.colorHex)
        assertEquals(BookCoverBinding.HARDCOVER, legacyThree?.binding)
        assertEquals(BookCoverTextLayout.CLASSIC, legacyThree?.textLayout)
        assertFalse(legacyThree?.showRibbon == true)

        val broken =
            BookCoverStyleCodec.decodeStyle(
                "NOPE|BAD|BADHEX|BADINK|BAD|BAD|BAD|BAD|BAD|BAD|BAD|BAD|BAD|BAD|BAD|0",
            )
        assertTrue(broken?.isDefault == true)
    }

    @Test
    fun presetsAreUniqueAndSelfContainedWithoutLeakingToggles() {
        assertEquals(5, BookCoverPresets.featured.size)
        assertEquals(12, BookCoverPresets.legacy.size)
        val presets = BookCoverPresets.items
        assertEquals(17, presets.size)
        assertEquals(presets.size, presets.map { it.id }.toSet().size)

        val base =
            BookCoverStyle(
                renderMode = BookCoverRenderMode.GENERATED,
                material = BookCoverMaterial.BINDERY_WEAVE,
                materialAuto = false,
                showRibbon = true,
                spotUvTitle = true,
                blindEmbossPattern = true,
                goldFoilEnabled = false,
            )
        val ancient = presets.first { it.id == "ancient" }
        val applied = base.applyPreset(ancient)
        assertEquals(BookCoverRenderMode.GENERATED, applied.renderMode)
        assertEquals(BookCoverMaterial.MULBERRY_PAPER, applied.resolveMaterial())
        assertFalse("Preset should reset leaked showRibbon toggle", applied.showRibbon)
        assertFalse("Preset should reset leaked spotUvTitle toggle", applied.spotUvTitle)
        assertFalse("Preset should reset leaked blindEmbossPattern toggle", applied.blindEmbossPattern)
        assertEquals(BookCoverBinding.STITCHED, applied.binding)
        assertEquals(BookCoverTextLayout.VERTICAL_SLIP, applied.textLayout)
        assertEquals(BookCoverPattern.CLOUD, applied.pattern)
        assertEquals(BookCoverMotif.SHANSHUI, applied.motif)
        assertTrue(applied.matchesPreset(ancient))

        assertEquals(
            BookCoverMaterial.BURNISHED_LEATHER,
            applied.copy(binding = BookCoverBinding.HARDCOVER, frame = BookCoverFrame.LEATHER, materialAuto = true).resolveMaterial(),
        )
        assertEquals(
            BookCoverMaterial.BURNISHED_LEATHER,
            applied.copy(binding = BookCoverBinding.HARDCOVER, frame = BookCoverFrame.HAIRLINE, materialAuto = true).resolveMaterial(),
        )
        assertEquals(
            BookCoverMaterial.GLOSSY_JACKET,
            applied.copy(binding = BookCoverBinding.FLAT, frame = BookCoverFrame.GLASS, materialAuto = true).resolveMaterial(),
        )
        assertEquals(
            BookCoverMaterial.BINDERY_WEAVE,
            applied.copy(materialAuto = false, material = BookCoverMaterial.BINDERY_WEAVE).resolveMaterial(),
        )
    }

    @Test
    fun presetRoundTripAtoBtoAIsExactAndMatchesPresetDetectsAnyDifference() {
        val oxblood = BookCoverPresets.featured.first { it.id == "oxblood" }
        val signal = BookCoverPresets.featured.first { it.id == "signal" }
        val start = BookCoverStyle(renderMode = BookCoverRenderMode.GENERATED)

        val a1 = start.applyPreset(oxblood)
        val b = a1.applyPreset(signal)
        val a2 = b.applyPreset(oxblood)

        assertTrue(a1.resolvedAppearanceEquals(a2))
        assertTrue(a1.matchesPreset(oxblood))
        assertTrue(b.matchesPreset(signal))
        assertFalse(a1.matchesPreset(signal))
        assertFalse(a1.copy(showRibbon = true).matchesPreset(oxblood))
        assertFalse(a1.copy(goldFoilEnabled = false).matchesPreset(oxblood))
        assertFalse(a1.copy(spotUvTitle = true).matchesPreset(oxblood))
        assertFalse(a1.copy(colorHex = "#123456").matchesPreset(oxblood))
    }

    @Test
    fun colorValidationAndContrastInkSelectReadableForeground() {
        val bad = BookCoverStyle(colorHex = "not-a-color")
        assertNull(bad.sanitizedColorHex)
        assertTrue(bad.isDefault)

        val good = BookCoverStyle(colorHex = "354552")
        assertEquals("#354552", good.sanitizedColorHex)
        assertFalse(good.isDefault)

        assertEquals(BookCoverColorPresets.LIGHT_INK_HEX, BookCoverColorPresets.contrastInkHex("#20272E"))
        assertEquals(BookCoverColorPresets.DARK_INK_HEX, BookCoverColorPresets.contrastInkHex("#DCCFBE"))
    }

    @Test
    fun pbrMaterialParametersSeparateDielectricCoverFromMetallicGoldFoil() {
        BookCoverMaterial.entries.forEach { material ->
            val p = material.pbrParams
            assertEquals(0f, p.metallic, 0.001f)
            assertTrue("Expected glossy foil for $material", p.foilRoughness < 0.25f)
            assertTrue("Expected metal foil for $material", p.foilMetallic > 0.90f)
            assertTrue("Expected foil smoother than cover for $material", p.foilRoughness < p.roughness)
            assertTrue("Expected foil more metallic than cover for $material", p.foilMetallic > p.metallic)
        }
        assertTrue(
            BookCoverMaterial.MULBERRY_PAPER.pbrParams.roughness > BookCoverMaterial.MATTE_BOARD.pbrParams.roughness,
        )
        assertTrue(
            BookCoverMaterial.MATTE_BOARD.pbrParams.roughness > BookCoverMaterial.BOOK_CLOTH.pbrParams.roughness,
        )
        assertTrue(
            BookCoverMaterial.BOOK_CLOTH.pbrParams.roughness > BookCoverMaterial.BINDERY_WEAVE.pbrParams.roughness,
        )
        assertTrue(
            BookCoverMaterial.BURNISHED_LEATHER.pbrParams.clearcoat > BookCoverMaterial.BOOK_CLOTH.pbrParams.clearcoat,
        )
        assertTrue(
            BookCoverMaterial.GLOSSY_JACKET.pbrParams.clearcoat >
                BookCoverMaterial.BURNISHED_LEATHER.pbrParams.clearcoat,
        )
    }

    @Test
    fun styleCodecRoundTripsArtworkFitModeAndLegacyDefaultsToAuto() {
        BookCoverFitMode.entries.forEach { mode ->
            val style = BookCoverStyle(artworkFitMode = mode)
            val decoded = BookCoverStyleCodec.decodeStyle(BookCoverStyleCodec.encodeStyle(style))
            assertEquals(mode, decoded?.artworkFitMode)
            if (mode == BookCoverFitMode.AUTO) {
                assertTrue(style.isDefault)
            } else {
                assertFalse(style.isDefault)
            }
        }
        val map = mapOf("book-fit" to BookCoverStyle(artworkFitMode = BookCoverFitMode.EDGE_FILL))
        val decodedMap = BookCoverStyleCodec.decodeMap(BookCoverStyleCodec.encodeMap(map))
        assertEquals(BookCoverFitMode.EDGE_FILL, decodedMap["book-fit"]?.artworkFitMode)

        val legacy = BookCoverStyleCodec.decodeStyle("AUTO|BOOK_CLOTH|#123456")
        assertEquals(BookCoverFitMode.AUTO, legacy?.artworkFitMode)
    }

    @Test
    fun smartImageFitMathRespectsTenPercentCropThreshold() {
        // Exact match -> 0% cropped -> should crop
        assertEquals(0f, SmartImageFitMath.computeCroppedAreaFraction(680f, 1000f, 680f, 1000f), 0.0001f)
        assertTrue(SmartImageFitMath.shouldAutoCrop(680f, 1000f, 680f, 1000f))

        // Small mismatch (~5% cropped) -> should crop
        val smallMismatch = SmartImageFitMath.computeCroppedAreaFraction(720f, 1000f, 680f, 1000f)
        assertTrue("Expected <= 0.10, got $smallMismatch", smallMismatch <= 0.10f)
        assertTrue(SmartImageFitMath.shouldAutoCrop(720f, 1000f, 680f, 1000f))

        // Large mismatch (~20% cropped) -> should NOT crop
        val largeMismatch = SmartImageFitMath.computeCroppedAreaFraction(850f, 1000f, 680f, 1000f)
        assertTrue("Expected > 0.10, got $largeMismatch", largeMismatch > 0.10f)
        assertFalse(SmartImageFitMath.shouldAutoCrop(850f, 1000f, 680f, 1000f))

        // Reader pages (maxCropFraction = 0f) -> never crop
        assertFalse(SmartImageFitMath.shouldAutoCrop(680f, 1000f, 680f, 1000f, maxCropFraction = 0f))

        // Invalid dimensions -> 1f cropped, never crop
        assertEquals(1f, SmartImageFitMath.computeCroppedAreaFraction(0f, 1000f, 680f, 1000f), 0.0001f)
        assertFalse(SmartImageFitMath.shouldAutoCrop(0f, 1000f, 680f, 1000f))
    }
}
