package com.linleon.reader.feature.reader

import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.ReaderSettings
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PageSnapshotSignatureTest {
    @Test
    fun skipsSignatureCreationForTextAndKeepsEpubPreview() {
        assertNull(pageSnapshotSignatureFor(BookFormat.TXT) { error("TXT requested an EPUB snapshot") })
        val signature = PageSnapshotSignature.from(ReaderSettings(), isDark = false, isLandscape = false, locator = null)
        for (format in listOf(null, BookFormat.EPUB, BookFormat.MOBI, BookFormat.AZW3)) {
            assertSame(signature, pageSnapshotSignatureFor(format) { signature })
        }
    }
}
