package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtTocOverrideTest {
    @Test
    fun emptyOverridesAndJsonRoundTrip() {
        val empty = TxtTocOverrides()
        assertTrue(empty.isEmpty)
        assertEquals(empty, TxtTocOverrides.fromJsonString(empty.toJsonString()))
        assertEquals(empty, TxtTocOverrides.fromJsonString(""))
        assertEquals(empty, TxtTocOverrides.fromJsonString("{not valid json"))

        val populated =
            TxtTocOverrides()
                .rename(10, "Chapter 1: \"Dawn\"\nRevised")
                .delete(20)
                .mergeIntoPrevious(30)
                .add(45, "Interlude\tOne")
        assertFalse(populated.isEmpty)

        val json = populated.toJsonString()
        val decoded = TxtTocOverrides.fromJsonString(json)
        assertEquals(populated, decoded)
    }

    @Test
    fun applyOverridesRenamesDeletesMergesAndInsertsSorted() {
        val detected =
            listOf(
                TextHeading(lineIndex = 0, title = "Ch 1", level = 2, progression = 0.0),
                TextHeading(lineIndex = 20, title = "Noise line", level = 2, progression = 0.2),
                TextHeading(lineIndex = 40, title = "Part to merge", level = 2, progression = 0.4),
                TextHeading(lineIndex = 100, title = "Ch 3", level = 2, progression = 1.0),
            )
        val overrides =
            TxtTocOverrides()
                .rename(0, "Chapter 1: Dawn")
                .delete(20)
                .mergeIntoPrevious(40)
                .add(50, "Chapter 2: Noon")

        val result = applyTxtTocOverrides(detected, overrides)
        assertEquals(3, result.size)
        assertEquals(TextHeading(0, "Chapter 1: Dawn", 2, 0.0), result[0])
        assertEquals(50, result[1].lineIndex)
        assertEquals("Chapter 2: Noon", result[1].title)
        assertEquals(2, result[1].level)
        assertEquals(0.5, result[1].progression, 0.0001)
        assertEquals(TextHeading(100, "Ch 3", 2, 1.0), result[2])
    }

    @Test
    fun deleteAndAddOnSameLineKeepLatestOperation() {
        val overrides =
            TxtTocOverrides()
                .rename(12, "Old Rename")
                .delete(12)
                .add(12, "Restored Heading")
        assertFalse(12 in overrides.deletedLines)
        assertEquals("Restored Heading", overrides.addedHeadings[12])
        assertEquals(null, overrides.renamed[12])

        val renamedAdded = overrides.rename(12, "Renamed Restored")
        assertEquals("Renamed Restored", renamedAdded.addedHeadings[12])
    }
}
