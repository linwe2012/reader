package com.linleon.reader.feature.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsTextSanitizerTest {
    @Test
    fun normalizesChineseDecadeCohortsDigitByDigit() {
        assertEquals("我是九零后，他是零零后。", TtsTextSanitizer.normalizePunctuationForSpeech("我是90后，他是00后。"))
        assertEquals("八零后和七零后", TtsTextSanitizer.normalizePunctuationForSpeech("80后和70后"))
        assertEquals("九零年代的回忆", TtsTextSanitizer.sanitizeForSpeech("「90年代」的回忆"))
    }

    @Test
    fun normalizesFourDigitYearsWithoutBreakingDurations() {
        assertEquals("一九九八年和二零二六年", TtsTextSanitizer.normalizePunctuationForSpeech("1998年和2026年"))
        assertEquals("一九九零年代", TtsTextSanitizer.normalizePunctuationForSpeech("1990年代"))
        assertEquals("300年过去了", TtsTextSanitizer.normalizePunctuationForSpeech("300年过去了"))
        assertEquals("190后不是两位数", TtsTextSanitizer.normalizePunctuationForSpeech("190后不是两位数"))
        assertEquals("他花了1.90后才走", TtsTextSanitizer.normalizePunctuationForSpeech("他花了1.90后才走"))
    }
}
