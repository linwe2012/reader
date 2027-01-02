package com.linleon.reader.feature.tts

import com.linleon.reader.feature.tts.engine.OfflineVoicePackManager
import com.linleon.reader.model.CastCharacterProfile
import com.linleon.reader.model.DialogueAgeGroup
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueVoiceTimbre
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceGender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCastHarvesterTest {
    private fun sentence(
        index: Int,
        text: String,
    ) = TtsSentence(index = index, text = text, locator = LocatorData(href = "ch1"))

    @Test
    fun harvestsChineseColonPostQuoteAndTransliteratedSpeakers() {
        val sentences =
            listOf(
                sentence(0, "苏晚晴是一位清丽的少女，她站在窗前看着雨景。"),
                sentence(1, "苏晚晴：“今天恐怕走不了了。”"),
                sentence(2, "“没关系，我们等雨停。”林墨低声说道，他轻轻合上折扇。"),
                sentence(3, "艾伦·沃克笑道：“诸位，出发吧。”"),
                sentence(4, "欧阳青云皱眉道：“此事不可轻举妄动。”"),
                sentence(5, "这时，“外面传来一阵脚步声。”"),
            )

        val evidence = BookCastHarvester.harvestCastEvidence(sentences, fallbackLanguageTag = "zh")
        assertEquals("zh", evidence.languageHint)
        val names = evidence.candidates.map { it.name }.toSet()
        assertTrue("Expected 苏晚晴 in $names", "苏晚晴" in names)
        assertTrue("Expected 林墨 in $names", "林墨" in names)
        assertTrue("Expected 艾伦·沃克 in $names", "艾伦·沃克" in names)
        assertTrue("Expected 欧阳青云 in $names", "欧阳青云" in names)
        assertTrue("Stop word 这时 should not be extracted: $names", "这时" !in names)

        val provisional = BookCastHarvester.inferProvisionalCastProfiles(evidence)
        val su = provisional.first { it.canonicalName == "苏晚晴" }
        assertEquals(DialogueGender.FEMALE, su.gender)
        assertEquals(DialogueAgeGroup.YOUNG, su.ageGroup)
    }

    @Test
    fun kokoroCatalogHasMeasuredAcousticProfilesAndCoreCast() {
        val speakers = OfflineVoicePackManager.KOKORO_V1_1_SPEAKERS
        assertEquals(103, speakers.size)
        val coreSpeakers = speakers.filter { "core" in it.traits }
        // 3 English + 10 core zh_F + 10 core zh_M
        assertEquals(23, coreSpeakers.size)
        val zhSample = speakers.first { it.code == "zf_046" }
        assertTrue(
            "Expected measured Hz in description: ${zhSample.description}",
            zhSample.description?.contains("Hz") == true,
        )
    }

    @Test
    fun matchVoicesPrefersCoreVoicesAndReassignsOnGenderUpgrade() {
        val voices =
            listOf(
                TtsVoice(
                    id = "kokoro#noncore_m",
                    name = "NonCore Male",
                    locale = "zh-CN",
                    engine = TtsEngineType.SHERPA_ONNX,
                    gender = TtsVoiceGender.MALE,
                    traits = setOf("adult", "warm"),
                ),
                TtsVoice(
                    id = "kokoro#core_m",
                    name = "Core Male",
                    locale = "zh-CN",
                    engine = TtsEngineType.SHERPA_ONNX,
                    gender = TtsVoiceGender.MALE,
                    traits = setOf("adult", "warm", "core"),
                ),
                TtsVoice(
                    id = "kokoro#core_f",
                    name = "Core Female",
                    locale = "zh-CN",
                    engine = TtsEngineType.SHERPA_ONNX,
                    gender = TtsVoiceGender.FEMALE,
                    traits = setOf("young", "bright", "core"),
                ),
            )

        // First pass: provisional UNKNOWN gender gets assigned one of the core voices (say core_m).
        val provisional =
            BookCastHarvester.matchVoicesForCast(
                profiles =
                    listOf(
                        CastCharacterProfile(
                            canonicalName = "苏晚晴",
                            gender = DialogueGender.UNKNOWN,
                            ageGroup = DialogueAgeGroup.ADULT,
                            timbre = DialogueVoiceTimbre.WARM,
                        ),
                    ),
                availableVoices = voices,
                preferredLanguageTag = "zh",
                narratorVoiceId = null,
                existingCast = emptyMap(),
            )
        assertEquals("kokoro#core_m", provisional.single().assignedVoiceId)

        // Second pass: AI refines gender from UNKNOWN -> FEMALE; voice must upgrade to core_f!
        val refined =
            BookCastHarvester.matchVoicesForCast(
                profiles =
                    listOf(
                        CastCharacterProfile(
                            canonicalName = "苏晚晴",
                            gender = DialogueGender.FEMALE,
                            ageGroup = DialogueAgeGroup.YOUNG,
                            timbre = DialogueVoiceTimbre.BRIGHT,
                        ),
                    ),
                availableVoices = voices,
                preferredLanguageTag = "zh",
                narratorVoiceId = null,
                existingCast = provisional.associateBy { it.canonicalName.lowercase() },
            )
        assertEquals(DialogueGender.FEMALE, refined.single().gender)
        assertEquals("kokoro#core_f", refined.single().assignedVoiceId)
    }
}
