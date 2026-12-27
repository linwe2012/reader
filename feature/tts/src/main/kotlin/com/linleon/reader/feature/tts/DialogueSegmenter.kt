package com.linleon.reader.feature.tts

import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueTone
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TtsVoiceSlot
import java.security.MessageDigest
import java.util.Locale

/** A contiguous narration or quoted-dialogue span extracted from a single [TtsSentence]. */
data class DialogueSegment(
    val text: String,
    val isQuote: Boolean,
    val quoteIndex: Int,
)

/**
 * Pure-Kotlin utilities for splitting sentences into narration + quoted dialogue segments,
 * computing stable sentence hashes for caching, assigning balanced voice slots, and mapping tones.
 */
object DialogueSegmenter {
    private val quotePairs: Map<Char, Char> =
        mapOf(
            '\u201C' to '\u201D', // “...”
            '\u300C' to '\u300D', // 「...」
            '\u300E' to '\u300F', // 『...』
            '\u00AB' to '\u00BB', // «...»
            '"' to '"',
        )

    private val whitespaceRegex = Regex("\\s+")
    private val unknownSpeakerTokens =
        setOf("", "unknown", "none", "n/a", "?", "narrator", "unidentified", "未知", "旁白", "无")

    /** Splits [text] into alternating narration and quoted segments while preserving order. */
    fun splitIntoSegments(text: String): List<DialogueSegment> {
        if (text.isBlank()) return emptyList()
        val segments = mutableListOf<DialogueSegment>()
        var cursor = 0
        var quoteIdx = 0
        val len = text.length

        while (cursor < len) {
            var openPos = -1
            var closeChar = '\u0000'
            for (i in cursor until len) {
                val expectedClose = quotePairs[text[i]]
                if (expectedClose != null) {
                    val foundClose = text.indexOf(expectedClose, startIndex = i + 1)
                    if (foundClose > i + 1) {
                        openPos = i
                        closeChar = expectedClose
                        break
                    }
                }
            }
            if (openPos < 0) {
                val tail = text.substring(cursor).trim()
                if (tail.isNotEmpty()) {
                    segments += DialogueSegment(text = tail, isQuote = false, quoteIndex = -1)
                }
                break
            }
            if (openPos > cursor) {
                val narration = text.substring(cursor, openPos).trim()
                if (narration.isNotEmpty()) {
                    segments += DialogueSegment(text = narration, isQuote = false, quoteIndex = -1)
                }
            }
            val closePos = text.indexOf(closeChar, startIndex = openPos + 1)
            val quoted = text.substring(openPos + 1, closePos).trim()
            if (quoted.isNotEmpty()) {
                segments += DialogueSegment(text = quoted, isQuote = true, quoteIndex = quoteIdx++)
            }
            cursor = closePos + 1
        }
        return segments
    }

    /** Returns true if [text] contains at least one balanced quoted dialogue span. */
    fun hasQuotedDialogue(text: String): Boolean = splitIntoSegments(text).any { it.isQuote }

    /** Computes a deterministic 16-hex-char hash of normalized [text] for per-book caching. */
    fun sentenceHash(text: String): String {
        val normalized = text.trim().replace(whitespaceRegex, " ")
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) {
                val b = digest[i].toInt() and 0xFF
                append(HEX_CHARS[b ushr 4])
                append(HEX_CHARS[b and 0x0F])
            }
        }
    }

    /** Normalizes a speaker label returned by the LLM; returns empty string for unknown/narrator. */
    fun normalizeSpeakerName(raw: String): String {
        val cleaned =
            raw
                .trim()
                .trim('"', '\'', '“', '”', '「', '」', '[', ']', '(', ')', '：', ':')
                .replace(whitespaceRegex, " ")
        if (cleaned.lowercase(Locale.ROOT) in unknownSpeakerTokens) return ""
        return cleaned.take(40)
    }

    /**
     * Resolves a stabilized voice slot for [canonicalName] within a book's cast,
     * balancing Male 1/2 and Female 1/2 when assigning a newly discovered character.
     */
    fun assignSlotForSpeaker(
        canonicalName: String,
        gender: DialogueGender,
        existingCast: Map<String, BookCharacterVoice>,
    ): TtsVoiceSlot {
        val key = canonicalName.lowercase(Locale.ROOT)
        if (key.isNotEmpty()) {
            existingCast[key]?.let { return it.slot }
        }
        return when (gender) {
            DialogueGender.MALE -> {
                val m1Count = existingCast.values.count { it.slot == TtsVoiceSlot.MALE_1 }
                val m2Count = existingCast.values.count { it.slot == TtsVoiceSlot.MALE_2 }
                if (m1Count <= m2Count) TtsVoiceSlot.MALE_1 else TtsVoiceSlot.MALE_2
            }
            DialogueGender.FEMALE -> {
                val f1Count = existingCast.values.count { it.slot == TtsVoiceSlot.FEMALE_1 }
                val f2Count = existingCast.values.count { it.slot == TtsVoiceSlot.FEMALE_2 }
                if (f1Count <= f2Count) TtsVoiceSlot.FEMALE_1 else TtsVoiceSlot.FEMALE_2
            }
            DialogueGender.UNKNOWN -> TtsVoiceSlot.NARRATOR
        }
    }

    /** Computes effective (rate, pitch) after applying optional tone modulation. */
    fun applyTone(
        baseRate: Float,
        basePitch: Float,
        tone: DialogueTone,
        toneModulationEnabled: Boolean,
    ): Pair<Float, Float> {
        if (!toneModulationEnabled || tone == DialogueTone.NEUTRAL) {
            return baseRate to basePitch
        }
        val modulatedRate = (baseRate * tone.rateMultiplier).coerceIn(TtsUiState.MIN_RATE, TtsUiState.MAX_RATE)
        val modulatedPitch = (basePitch + tone.pitchDelta).coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH)
        return modulatedRate to modulatedPitch
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
