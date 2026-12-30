package com.linleon.reader.feature.reader.text

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeSelectionToolbarTest {
    @Test
    fun formatSelectedTextsJoinsNonEmptySegmentsAndTrims() {
        assertEquals("", formatSelectedTexts(emptyList()))
        assertEquals("", formatSelectedTexts(listOf(AnnotatedString(""), AnnotatedString("   "))))
        assertEquals(
            "hello world",
            formatSelectedTexts(listOf(AnnotatedString("  hello world  "))),
        )
        assertEquals(
            "First paragraph\nSecond paragraph",
            formatSelectedTexts(
                listOf(
                    AnnotatedString("First paragraph"),
                    AnnotatedString(""),
                    AnnotatedString("Second paragraph"),
                ),
            ),
        )
    }
}
