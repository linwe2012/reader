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
}
