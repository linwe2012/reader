package com.linleon.reader.feature.reader

import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.ReaderSettings
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PageSnapshotSignatureTest {
    @Test
    fun createsSignatureForEpubAndTextAndSkipsComics() {
        assertNull(pageSnapshotSignatureFor(BookFormat.CBZ) { error("CBZ requested a page snapshot") })
        val signature = PageSnapshotSignature.from(ReaderSettings(), isDark = false, isLandscape = false, locator = null)
        for (format in listOf(null, BookFormat.EPUB, BookFormat.MOBI, BookFormat.AZW3, BookFormat.TXT, BookFormat.MARKDOWN)) {
            assertSame(signature, pageSnapshotSignatureFor(format) { signature })
        }
    }
}
