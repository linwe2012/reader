package com.linleon.reader.feature.library.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanFileIdentityTest {
    @Test
    fun sameNameAndSizeInDifferentFoldersStayDistinct() {
        val paths =
            ScanFileIdentity.uniquePaths(
                listOf("/storage/emulated/0/Books/A/title.epub" to "A"),
            )
        assertNull(
            ScanFileIdentity.find("new", "/storage/emulated/0/Books/B/title.epub", emptyMap(), paths),
        )
        assertEquals(
            "A",
            ScanFileIdentity.find("new", "/storage/emulated/0/Books/A/title.epub", emptyMap(), paths),
        )
    }

    @Test
    fun externalDocumentMatchesMediaStorePathAcrossRepeatedScans() {
        val root = "/storage/emulated/0"
        val path = ScanFileIdentity.externalDocumentPath("primary:Books/Essay One.epub", root)
        assertEquals("$root/Books/Essay One.epub", path)
        val paths = ScanFileIdentity.uniquePaths(listOf("$root/Books/Essay One.epub" to "original"))
        assertEquals("original", ScanFileIdentity.find("document-id", path, emptyMap(), paths))
        assertEquals("original", ScanFileIdentity.find("media-id", path, emptyMap(), paths))
    }

    @Test
    fun ambiguousPathsAndUnknownProvidersDoNotMerge() {
        val paths = ScanFileIdentity.uniquePaths(listOf("/books/a" to "first", "/books/a" to "second"))
        assertNull(ScanFileIdentity.find("new", "/books/a", emptyMap(), paths))
        assertNull(ScanFileIdentity.find("new", null, emptyMap(), paths))
        assertEquals("first", ScanFileIdentity.find("known", "/books/a", mapOf("known" to "first"), paths))
        assertNull(ScanFileIdentity.externalDocumentPath("other:Books/a", "/storage/emulated/0"))
        assertNull(ScanFileIdentity.externalDocumentPath("primary:Books/../a", "/storage/emulated/0"))
    }

    @Test
    fun pathsAreNormalizedWithoutFoldingCase() {
        assertEquals("/books/A.epub", ScanFileIdentity.absolutePath("/books/./A.epub"))
        assertNull(ScanFileIdentity.absolutePath("relative/A.epub"))
    }
}
