package com.linleon.reader.feature.tts

import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.CastCharacterProfile
import com.linleon.reader.model.CastEvidenceCandidate
import com.linleon.reader.model.DialogueAgeGroup
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueVoiceTimbre
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceGender
import com.linleon.reader.model.TtsVoiceSlot
import java.util.Locale

/** Harvested dialogue windows and per-character trait evidence ready for on-device AI cast profiling. */
data class HarvestedBookCastEvidence(
    val languageHint: String,
    val dialogueSnippets: List<String>,
    val candidates: List<CastEvidenceCandidate>,
)

/**
 * Fast, language-aware local harvester for Auto-Cast profiling and deterministic voice matching.
 *
 * Strategy:
 * 1. Quote-first dialogue windowing (works across EN/ZH/JA/FR/ES/etc. without verb dictionaries).
 * 2. Script-appropriate candidate name extraction (Latin proper nouns, CJK speech-marker prefixes).
 * 3. Two-pass "Names -> Evidence" retrieval grabbing first appearance, richest descriptive narration,
 *    and sample spoken lines per character.
 * 4. Deterministic voice matching against curated [TtsVoice] metadata with distinctness & pitch bias.
 */
object BookCastHarvester {
    private val cjkSpeechMarkerRegex =
        Regex(
            "([\\p{IsHan}]{2,3})(?:冷笑|微笑|轻声|低声|大声|沉声|笑着|怒|淡然|连忙|急忙|开口)?" +
                "(?:说道|问道|笑道|喊道|回道|答道|叹道|喝道|叫道|道[：:])",
        )
    private val latinSpeechAfterQuoteRegex =
        Regex(
            "[\u201D\u00BB\"][,.!?]?\\s+" +
                "(?:said|asked|replied|whispered|shouted|murmured|exclaimed|answered|" +
                "dit|demanda|répondit|dijo|preguntó|respondió)\\s+" +
                "([A-Z][a-z]{2,18}(?:\\s+[A-Z][a-z]{2,18})?)",
        )
    private val latinSpeechBeforeQuoteRegex =
        Regex(
            "\\b([A-Z][a-z]{2,18}(?:\\s+[A-Z][a-z]{2,18})?)\\s+" +
                "(?:said|asked|replied|whispered|shouted|murmured|exclaimed|answered|" +
                "dit|demanda|répondit|dijo|preguntó|respondió)[,:]?\\s*[\u201C\u00AB\"]",
        )
    private val jaSpeakerRegex =
        Regex(
            "([\\p{IsHan}\\p{IsKatakana}]{2,5})(?:さん|くん|ちゃん|様|殿)?(?:は|が)" +
                "(?:[^「『。]{0,16})(?:と言った|と答えた|と尋ねた|と叫んだ|と呟いた|と笑った|「|『)",
        )

    private val latinStopWords =
        setOf(
            "the",
            "and",
            "but",
            "for",
            "that",
            "this",
            "with",
            "from",
            "they",
            "them",
            "their",
            "she",
            "her",
            "his",
            "him",
            "you",
            "your",
            "when",
            "then",
            "there",
            "here",
            "what",
            "where",
            "who",
            "why",
            "how",
            "one",
            "two",
            "chapter",
            "part",
            "book",
            "page",
            "yes",
            "no",
            "well",
            "now",
            "just",
            "only",
            "still",
            "even",
            "after",
            "before",
            "les",
            "des",
            "une",
            "mais",
            "dans",
            "pour",
            "avec",
            "los",
            "las",
            "una",
            "pero",
        )
    private val cjkStopWords =
        setOf(
            "但是",
            "可是",
            "然而",
            "于是",
            "突然",
            "忽然",
            "不过",
            "只是",
            "因为",
            "所以",
            "如果",
            "虽然",
            "已经",
            "还是",
            "没有",
            "不是",
            "什么",
            "怎么",
            "为什么",
            "大家",
            "众人",
            "有人",
            "那人",
            "此人",
            "男子",
            "女子",
            "少年",
            "少女",
            "老人",
            "老者",
            "自己",
            "他们",
            "她们",
            "我们",
            "你们",
            "这时",
            "此时",
            "片刻",
            "随后",
            "接着",
        )

    private val descriptorCuesEn =
        listOf(
            "voice",
            "tone",
            "whisper",
            "booming",
            "raspy",
            "soft",
            "deep",
            "gentle",
            "young",
            "old",
            "elder",
            "boy",
            "girl",
            "man",
            "woman",
            "child",
            "years old",
            "hair",
            "eyes",
            "he ",
            "she ",
            "his ",
            "her ",
        )
    private val descriptorCuesZh =
        listOf(
            "声音",
            "嗓音",
            "低沉",
            "清脆",
            "沙哑",
            "温柔",
            "稚嫩",
            "苍老",
            "少年",
            "少女",
            "老者",
            "老人",
            "中年",
            "孩童",
            "姑娘",
            "青年",
            "男子",
            "女子",
            "岁",
            "他",
            "她",
        )
    private val descriptorCuesJa =
        listOf(
            "声",
            "少年",
            "少女",
            "老人",
            "青年",
            "子供",
            "男",
            "女",
            "歳",
            "彼",
            "彼女",
            "優しい",
            "低い",
            "高い",
            "若い",
        )

    /** Detects coarse primary language tag (`zh`, `ja`, `ko`, `en`) from a sample of sentences. */
    fun detectBookLanguage(
        sentences: List<TtsSentence>,
        fallbackTag: String = "",
    ): String {
        var han = 0
        var kana = 0
        var hangul = 0
        var latin = 0
        val sample = sentences.take(60)
        for (s in sample) {
            for (ch in s.text) {
                when {
                    ch in '\u3040'..'\u30FF' -> kana++
                    ch in '\uAC00'..'\uD7AF' -> hangul++
                    ch in '\u4E00'..'\u9FFF' -> han++
                    ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
                }
            }
        }
        val total = han + kana + hangul + latin
        if (total < 12) return normalizeLanguageGroupTag(fallbackTag).ifBlank { "en" }
        return when {
            kana >= 8 && kana + han > latin -> "ja"
            hangul >= 8 && hangul > latin -> "ko"
            han >= 12 && han * 2 >= latin -> "zh"
            else -> normalizeLanguageGroupTag(fallbackTag).ifBlank { "en" }
        }
    }

    /**
     * Harvests dialogue-dense snippets plus two-pass per-character evidence (first appearance,
     * richest descriptive narration, and sample spoken quotes) from [sentences].
     */
    fun harvestCastEvidence(
        sentences: List<TtsSentence>,
        fallbackLanguageTag: String = "",
        maxDialogueSnippets: Int = 20,
        maxCandidates: Int = 8,
    ): HarvestedBookCastEvidence {
        if (sentences.isEmpty()) {
            return HarvestedBookCastEvidence(
                languageHint = normalizeLanguageGroupTag(fallbackLanguageTag).ifBlank { "en" },
                dialogueSnippets = emptyList(),
                candidates = emptyList(),
            )
        }
        val lang = detectBookLanguage(sentences, fallbackLanguageTag)
        val scanLimit = minOf(sentences.size, 450)
        val scanned = sentences.subList(0, scanLimit)

        // Pass 1: Quote-first dialogue window harvest (works in every language).
        val dialogueSnippets = mutableListOf<String>()
        val nameCounts = linkedMapOf<String, Int>()
        val seenIndices = mutableSetOf<Int>()

        for (i in scanned.indices) {
            val text = scanned[i].text.trim()
            if (text.isEmpty()) continue
            val hasQuote = DialogueSegmenter.hasQuotedDialogue(text) || startsWithDialogueDash(text)
            if (!hasQuote) continue

            extractCandidateNames(text, lang).forEach { name ->
                nameCounts[name] = (nameCounts[name] ?: 0) + 1
            }

            if (dialogueSnippets.size < maxDialogueSnippets && i !in seenIndices) {
                val window =
                    buildString {
                        if (i > 0 && (i - 1) !in seenIndices) {
                            val prev = scanned[i - 1].text.trim()
                            if (prev.length in 6..180) {
                                append(prev).append(' ')
                                seenIndices += (i - 1)
                            }
                        }
                        append(text.take(260))
                        seenIndices += i
                        if (i + 1 < scanned.size && (i + 1) !in seenIndices) {
                            val next = scanned[i + 1].text.trim()
                            if (next.length in 6..140 && !DialogueSegmenter.hasQuotedDialogue(next)) {
                                append(' ').append(next)
                                seenIndices += (i + 1)
                            }
                        }
                    }.trim()
                if (window.isNotEmpty()) {
                    dialogueSnippets += window.take(360)
                }
            }
        }

        // Pass 2: Names -> Evidence (first mention + richest descriptive narration + spoken sample).
        val topNames =
            nameCounts.entries
                .sortedByDescending { it.value }
                .take(maxCandidates)
                .map { it.key }

        val candidates =
            topNames.map { name ->
                val snippets = gatherEvidenceForName(name, scanned, lang)
                CastEvidenceCandidate(name = name, snippets = snippets)
            }

        return HarvestedBookCastEvidence(
            languageHint = lang,
            dialogueSnippets = dialogueSnippets,
            candidates = candidates,
        )
    }

    /**
     * Deterministically matches AI-inferred [profiles] to the best distinct installed [availableVoices]
     * using curated gender, locale, and timbre metadata, plus subtle pitch bias when voices overlap.
     */
    fun matchVoicesForCast(
        profiles: List<CastCharacterProfile>,
        availableVoices: List<TtsVoice>,
        preferredLanguageTag: String,
        narratorVoiceId: String?,
        existingCast: Map<String, BookCharacterVoice>,
    ): List<BookCharacterVoice> {
        if (profiles.isEmpty()) return emptyList()
        val langGroup = normalizeLanguageGroupTag(preferredLanguageTag)
        val langVoices =
            if (langGroup.isNotBlank()) {
                availableVoices.filter { normalizeLanguageGroupTag(it.locale) == langGroup }
            } else {
                emptyList()
            }
        val pool = langVoices.ifEmpty { availableVoices }

        val usedVoiceIds =
            existingCast.values
                .mapNotNull { it.assignedVoiceId }
                .toMutableSet()
        if (!narratorVoiceId.isNullOrBlank()) {
            usedVoiceIds += narratorVoiceId
        }
        val workingCast = existingCast.toMutableMap()
        val results = mutableListOf<BookCharacterVoice>()

        for (profile in profiles) {
            val canonical = DialogueSegmenter.normalizeSpeakerName(profile.canonicalName)
            if (canonical.isEmpty()) continue
            val key = canonical.lowercase(Locale.ROOT)
            val existing = workingCast[key]
            val effectiveGender =
                if (existing != null && existing.gender != DialogueGender.UNKNOWN) {
                    existing.gender
                } else {
                    profile.gender
                }
            val slot =
                existing?.slot
                    ?: DialogueSegmenter.assignSlotForSpeaker(canonical, effectiveGender, workingCast)
            val targetVoiceGender =
                when (effectiveGender) {
                    DialogueGender.MALE -> TtsVoiceGender.MALE
                    DialogueGender.FEMALE -> TtsVoiceGender.FEMALE
                    DialogueGender.UNKNOWN -> TtsVoiceGender.UNKNOWN
                }

            val existingVoiceValid =
                existing?.assignedVoiceId?.takeIf { id -> availableVoices.any { it.id == id } }
            val chosenVoice =
                if (existingVoiceValid != null) {
                    availableVoices.firstOrNull { it.id == existingVoiceValid }
                } else {
                    pickBestVoice(
                        pool = pool,
                        targetGender = targetVoiceGender,
                        ageGroup = profile.ageGroup,
                        timbre = profile.timbre,
                        usedVoiceIds = usedVoiceIds,
                    )
                }
            if (chosenVoice != null) {
                usedVoiceIds += chosenVoice.id
            }

            val basePitchBias =
                if (profile.pitchBias != 0f) {
                    profile.pitchBias.coerceIn(-0.18f, 0.18f)
                } else {
                    defaultPitchBias(profile.ageGroup, profile.timbre)
                }

            val mergedAliases =
                (existing?.aliases.orEmpty() + profile.aliases)
                    .map { DialogueSegmenter.normalizeSpeakerName(it) }
                    .filter { it.isNotBlank() && !it.equals(canonical, ignoreCase = true) }
                    .distinctBy { it.lowercase(Locale.ROOT) }

            val entry =
                BookCharacterVoice(
                    canonicalName = existing?.canonicalName ?: canonical,
                    gender = effectiveGender,
                    slot = slot,
                    ageGroup =
                        if (profile.ageGroup != DialogueAgeGroup.UNKNOWN) {
                            profile.ageGroup
                        } else {
                            existing?.ageGroup ?: DialogueAgeGroup.UNKNOWN
                        },
                    timbre =
                        if (profile.timbre != DialogueVoiceTimbre.NEUTRAL) {
                            profile.timbre
                        } else {
                            existing?.timbre ?: DialogueVoiceTimbre.NEUTRAL
                        },
                    pitchBias = basePitchBias,
                    assignedVoiceId = chosenVoice?.id ?: existing?.assignedVoiceId,
                    aliases = mergedAliases,
                )
            workingCast[key] = entry
            results += entry
        }
        return results
    }

    private fun pickBestVoice(
        pool: List<TtsVoice>,
        targetGender: TtsVoiceGender,
        ageGroup: DialogueAgeGroup,
        timbre: DialogueVoiceTimbre,
        usedVoiceIds: Set<String>,
    ): TtsVoice? {
        if (pool.isEmpty()) return null
        val desiredTraits =
            buildSet {
                when (ageGroup) {
                    DialogueAgeGroup.CHILD -> add("young")
                    DialogueAgeGroup.YOUNG -> add("young")
                    DialogueAgeGroup.ADULT -> add("adult")
                    DialogueAgeGroup.ELDER -> add("elder")
                    DialogueAgeGroup.UNKNOWN -> Unit
                }
                when (timbre) {
                    DialogueVoiceTimbre.WARM -> add("warm")
                    DialogueVoiceTimbre.BRIGHT -> add("bright")
                    DialogueVoiceTimbre.DEEP -> add("deep")
                    DialogueVoiceTimbre.SOFT -> add("soft")
                    DialogueVoiceTimbre.CRISP -> add("crisp")
                    DialogueVoiceTimbre.NEUTRAL -> Unit
                }
            }
        return pool.maxByOrNull { voice ->
            var score = 0
            if (targetGender != TtsVoiceGender.UNKNOWN) {
                score +=
                    when (voice.gender) {
                        targetGender -> 100
                        TtsVoiceGender.UNKNOWN -> 10
                        else -> -80
                    }
            }
            if (voice.id !in usedVoiceIds) {
                score += 40
            }
            score += voice.traits.count { it in desiredTraits } * 15
            score
        }
    }

    private fun defaultPitchBias(
        ageGroup: DialogueAgeGroup,
        timbre: DialogueVoiceTimbre,
    ): Float {
        val ageDelta =
            when (ageGroup) {
                DialogueAgeGroup.CHILD -> 0.12f
                DialogueAgeGroup.YOUNG -> 0.04f
                DialogueAgeGroup.ADULT -> 0f
                DialogueAgeGroup.ELDER -> -0.07f
                DialogueAgeGroup.UNKNOWN -> 0f
            }
        val timbreDelta =
            when (timbre) {
                DialogueVoiceTimbre.BRIGHT -> 0.04f
                DialogueVoiceTimbre.DEEP -> -0.06f
                DialogueVoiceTimbre.SOFT -> 0.02f
                DialogueVoiceTimbre.WARM, DialogueVoiceTimbre.CRISP, DialogueVoiceTimbre.NEUTRAL -> 0f
            }
        return (ageDelta + timbreDelta).coerceIn(-0.15f, 0.15f)
    }

    private fun gatherEvidenceForName(
        name: String,
        sentences: List<TtsSentence>,
        lang: String,
    ): List<String> {
        val hits = mutableListOf<Int>()
        for (i in sentences.indices) {
            if (sentences[i].text.contains(name, ignoreCase = lang == "en")) {
                hits += i
            }
        }
        if (hits.isEmpty()) return emptyList()

        val result = linkedSetOf<String>()

        // 1. First-appearance window (±1 sentence around the very first mention).
        val firstIdx = hits.first()
        val introWindow =
            buildString {
                if (firstIdx > 0) append(sentences[firstIdx - 1].text.trim().take(120)).append(' ')
                append(sentences[firstIdx].text.trim().take(200))
                if (firstIdx + 1 < sentences.size) {
                    append(' ').append(sentences[firstIdx + 1].text.trim().take(140))
                }
            }.trim()
        if (introWindow.isNotEmpty()) result += introWindow.take(360)

        // 2. Richest descriptive narration paragraph mentioning the character.
        val cues =
            when (lang) {
                "zh" -> descriptorCuesZh
                "ja" -> descriptorCuesJa
                else -> descriptorCuesEn
            }
        val bestDescriptorIdx =
            hits
                .filter { it != firstIdx }
                .maxByOrNull { idx ->
                    val text = sentences[idx].text
                    val lower = text.lowercase(Locale.ROOT)
                    val cueHits = cues.count { lower.contains(it) }
                    val isNarrationBonus = if (!DialogueSegmenter.hasQuotedDialogue(text)) 30 else 0
                    cueHits * 25 + isNarrationBonus + minOf(text.length, 180) / 4
                }
        if (bestDescriptorIdx != null) {
            result += sentences[bestDescriptorIdx].text.trim().take(280)
        }

        // 3. One spoken sample mentioning the character.
        val spokenIdx = hits.firstOrNull { it != firstIdx && DialogueSegmenter.hasQuotedDialogue(sentences[it].text) }
        if (spokenIdx != null) {
            result += sentences[spokenIdx].text.trim().take(220)
        }

        return result.take(3)
    }

    private fun extractCandidateNames(
        text: String,
        lang: String,
    ): List<String> =
        when (lang) {
            "zh" ->
                cjkSpeechMarkerRegex
                    .findAll(text)
                    .map { it.groupValues[1].trim() }
                    .filter { it.length in 2..3 && it !in cjkStopWords }
                    .toList()
            "ja" ->
                jaSpeakerRegex
                    .findAll(text)
                    .map { it.groupValues[1].trim() }
                    .filter { it.length in 2..5 }
                    .toList()
            else ->
                (latinSpeechAfterQuoteRegex.findAll(text) + latinSpeechBeforeQuoteRegex.findAll(text))
                    .map { it.groupValues[1].trim() }
                    .filter { name ->
                        val lower = name.lowercase(Locale.ROOT)
                        name.length in 2..24 && lower !in latinStopWords
                    }.toList()
        }

    private fun startsWithDialogueDash(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.startsWith("—") || trimmed.startsWith("–") || trimmed.startsWith("―")
    }
}
