package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPublisherStyleOverrideTest {
    @Test
    fun `defaultPublisherStylesForFormat resolves EPUB, AZW3, and fallback`() {
        val settings =
            ReaderSettings(
                publisherStyles = false,
                epubPublisherStyles = true,
                azw3PublisherStyles = true,
            )

        assertTrue(settings.defaultPublisherStylesForFormat(BookFormat.EPUB))
        assertTrue(settings.defaultPublisherStylesForFormat(BookFormat.AZW3))
        assertFalse(settings.defaultPublisherStylesForFormat(BookFormat.TXT))
        assertFalse(settings.defaultPublisherStylesForFormat(BookFormat.MOBI))
        assertFalse(settings.defaultPublisherStylesForFormat(null))
    }

    @Test
    fun `withPublisherStylesForBook stores override when diverging and collapses to null when matching default`() {
        val initial =
            ReaderSettings(
                publisherStyles = false,
                epubPublisherStyles = true,
                azw3PublisherStyles = true,
            )

        // Turning off for an EPUB book creates an explicit false override without changing defaults.
        val turnedOff = initial.withPublisherStylesForBook("book-1", BookFormat.EPUB, false)
        assertTrue(turnedOff.hasBookPublisherStyleOverride("book-1"))
        assertEquals(mapOf("book-1" to false), turnedOff.bookPublisherStyleOverrides)
        assertFalse(turnedOff.publisherStylesFor("book-1", BookFormat.EPUB))
        assertTrue(turnedOff.epubPublisherStyles)
        assertFalse(turnedOff.publisherStyles)

        // Flipping back to true matches EPUB default -> collapses to null (removed from map).
        val collapsed = turnedOff.withPublisherStylesForBook("book-1", BookFormat.EPUB, true)
        assertFalse(collapsed.hasBookPublisherStyleOverride("book-1"))
        assertTrue(collapsed.bookPublisherStyleOverrides.isEmpty())
        assertTrue(collapsed.publisherStylesFor("book-1", BookFormat.EPUB))
    }

    @Test
    fun `withPublisherStylesForBook updates global default when bookId is null or blank`() {
        val initial = ReaderSettings(publisherStyles = true)

        val updated = initial.withPublisherStylesForBook(null, BookFormat.EPUB, false)
        assertFalse(updated.publisherStyles)
        assertTrue(updated.bookPublisherStyleOverrides.isEmpty())
        assertTrue(updated.epubPublisherStyles)

        val updatedBlank = initial.withPublisherStylesForBook("  ", BookFormat.AZW3, false)
        assertFalse(updatedBlank.publisherStyles)
        assertTrue(updatedBlank.bookPublisherStyleOverrides.isEmpty())
    }

    @Test
    fun `effectiveSettingsForBook resolves publisherStyles per book without losing override metadata`() {
        val settings =
            ReaderSettings(
                publisherStyles = false,
                epubPublisherStyles = true,
                azw3PublisherStyles = false,
                bookPublisherStyleOverrides = mapOf("book-azw3" to true),
            )

        val epubEffective = settings.effectiveSettingsForBook("book-epub", BookFormat.EPUB)
        assertTrue(epubEffective.publisherStyles)
        assertFalse(epubEffective.hasBookPublisherStyleOverride("book-epub"))

        val azw3Effective = settings.effectiveSettingsForBook("book-azw3", BookFormat.AZW3)
        assertTrue(azw3Effective.publisherStyles)
        assertTrue(azw3Effective.hasBookPublisherStyleOverride("book-azw3"))
        assertTrue(azw3Effective.publisherStylesFor("book-azw3", BookFormat.AZW3))
    }

    @Test
    fun `codec round-trips book ids including special characters`() {
        val original =
            mapOf(
                "local://book-1" to false,
                "smb://nas/a\tb\\c\nd" to true,
            )

        val encoded = BookPublisherStyleOverrideCodec.encodeMap(original)
        val decoded = BookPublisherStyleOverrideCodec.decodeMap(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `codec ignores blank and malformed lines`() {
        val decoded =
            BookPublisherStyleOverrideCodec.decodeMap(
                "\nvalid-a\ttrue\nmalformed\nvalid-b\tfalse\ninvalid-val\tmaybe\n",
            )
        assertEquals(mapOf("valid-a" to true, "valid-b" to false), decoded)
    }
}
