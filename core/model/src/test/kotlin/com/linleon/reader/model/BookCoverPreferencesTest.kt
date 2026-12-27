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
    fun presetsAreUniqueAndPreserveMaterialAndRenderMode() {
        val presets = BookCoverPresets.items
        assertEquals(12, presets.size)
        assertEquals(presets.size, presets.map { it.id }.toSet().size)

        val base =
            BookCoverStyle(
                renderMode = BookCoverRenderMode.GENERATED,
                material = BookCoverMaterial.BINDERY_WEAVE,
                showRibbon = true,
            )
        val applied = base.applyPreset(presets.first { it.id == "ancient" })
        assertEquals(BookCoverRenderMode.GENERATED, applied.renderMode)
        assertTrue(applied.materialAuto)
        assertEquals(BookCoverMaterial.MULBERRY_PAPER, applied.resolveMaterial())
        assertTrue(applied.showRibbon)
        assertEquals(BookCoverBinding.STITCHED, applied.binding)
        assertEquals(BookCoverTextLayout.VERTICAL_SLIP, applied.textLayout)
        assertEquals(BookCoverPattern.CLOUD, applied.pattern)
        assertEquals(BookCoverMotif.SHANSHUI, applied.motif)

        assertEquals(
            BookCoverMaterial.BURNISHED_LEATHER,
            applied.copy(binding = BookCoverBinding.HARDCOVER, frame = BookCoverFrame.LEATHER).resolveMaterial(),
        )
        assertEquals(
            BookCoverMaterial.GLOSSY_JACKET,
            applied.copy(binding = BookCoverBinding.FLAT, frame = BookCoverFrame.GLASS).resolveMaterial(),
        )
        assertEquals(
            BookCoverMaterial.BINDERY_WEAVE,
            applied.copy(materialAuto = false, material = BookCoverMaterial.BINDERY_WEAVE).resolveMaterial(),
        )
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
}
