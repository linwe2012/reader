package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DictionaryPackLanguageTest {
    @Test
    fun codecRoundTripsAndSanitizesPackLanguageMap() {
        val encoded =
            DictionaryPackLanguageCodec.encodeMap(
                mapOf(
                    "go-terminology" to "JA",
                    "yoga-poses" to " zh-CN ",
                    " " to "en",
                    "empty-val" to "   ",
                    "tab\tid" to "fr\n",
                ),
            )
        val decoded = DictionaryPackLanguageCodec.decodeMap(encoded)
        assertEquals(
            mapOf(
                "go-terminology" to "ja",
                "yoga-poses" to "zh-cn",
                "tabid" to "fr",
            ),
            decoded,
        )
        assertEquals(emptyMap<String, String>(), DictionaryPackLanguageCodec.decodeMap(null))
        assertEquals(emptyMap<String, String>(), DictionaryPackLanguageCodec.decodeMap(""))
    }

    @Test
    fun resolveUsesPerPackOverrideWhenSupported() {
        val resolved =
            resolveDictionaryPackLanguage(
                packId = "go-terminology",
                supportedLanguages = listOf("en", "zh", "ja"),
                packLanguages = mapOf("go-terminology" to "ja"),
                preferredDefinitionLanguage = "zh",
                interfaceLanguageTag = "en-US",
            )
        assertEquals("ja", resolved)
    }

    @Test
    fun resolveFallsBackToGlobalPreferredThenInterfaceWhenNoValidOverride() {
        val globalPreferred =
            resolveDictionaryPackLanguage(
                packId = "go-terminology",
                supportedLanguages = listOf("en", "zh", "ja"),
                packLanguages = mapOf("go-terminology" to "fr"),
                preferredDefinitionLanguage = "zh",
                interfaceLanguageTag = "en-US",
            )
        assertEquals("zh", globalPreferred)

        val interfaceFallback =
            resolveDictionaryPackLanguage(
                packId = "go-terminology",
                supportedLanguages = listOf("en", "zh", "ja"),
                packLanguages = emptyMap(),
                preferredDefinitionLanguage = "",
                interfaceLanguageTag = "ja-JP",
            )
        assertEquals("ja", interfaceFallback)
    }
}
