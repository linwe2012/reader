package com.linleon.reader.feature.reader.lookup

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.feature.reader.lookup.custom.CustomDictionaryStore
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryFormat
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryHit
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryStore
import com.linleon.reader.feature.reader.lookup.mdict.InstalledExternalDictionary
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiTranslationResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TextLookupDialogTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun preloadBundledDictionary() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        runBlocking {
            CustomDictionaryStore.preload(context)
        }
    }

    @Test
    fun matchedTermOpensFullTabbedCardDirectlyWithoutSeparateBoardGate() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Opens directly into the full tabbed view — no compact "View board" / "More" gate.
        composeRule.onNodeWithText("Local Dict").assertIsDisplayed()
        composeRule.onNodeWithText("AI Translate").assertIsDisplayed()
        composeRule.onNodeWithText("Web Search").assertIsDisplayed()
        composeRule.onNodeWithText("View board").assertDoesNotExist()
        composeRule.onNodeWithText("More").assertDoesNotExist()
        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Atari · 打吃"),
            )[0]
            .assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()
        composeRule.onNodeWithText("Translate online (English)").assertDoesNotExist()
    }

    @Test
    fun unavailableAiShowsSetupPromptOnAiTab() {
        var openedAiSettings = false
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "unmatched phrase",
                    onDismiss = {},
                    aiAvailability = LocalAiAvailability(isAvailable = false, activeBackend = LocalAiBackend.OFF),
                    onTranslateWithLocalAi = { _, _, _ -> LocalAiTranslationResult(success = true, translatedText = "ok") },
                    onOpenLocalAiSettings = { openedAiSettings = true },
                    onOpenDictionarySettings = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Local Dict tab shows suggested offline dictionaries or download prompt.
        composeRule.onNodeWithText("Local Dict").assertIsDisplayed()
        // Switch to AI Translate tab.
        composeRule.onNodeWithText("AI Translate").performClick()
        composeRule.waitForIdle()

        composeRule
            .onNodeWithText("Set up AI")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(openedAiSettings)
    }

    @Test
    fun availableAiShowsTranslateActionOnAiTab() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "unmatched phrase",
                    onDismiss = {},
                    aiAvailability = LocalAiAvailability(isAvailable = true, activeBackend = LocalAiBackend.CLOUD_API),
                    onTranslateWithLocalAi = { _, _, _ -> LocalAiTranslationResult(success = true, translatedText = "ok") },
                    onOpenLocalAiSettings = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("AI Translate").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Set up AI").assertDoesNotExist()
        composeRule.onNodeWithText("Translate with Local AI (English)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun suggestionChipAppearsForGoTermInSentenceAndResetsTranslationConsent() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "That move is atari.",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Does not auto-open the card or replace the sentence before the user taps the chip.
        composeRule.onNodeWithText("Atari · 打吃").assertDoesNotExist()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Atari").performScrollTo().assertIsDisplayed()

        // Switch to Web Search tab, enable online consent, then switch back and tap suggestion chip; consent resets.
        composeRule.onNodeWithText("Web Search").performClick()
        composeRule.waitForIdle()

        val consentRow =
            composeRule.onNodeWithText("Allow sending only this selected text to an online translator")
        consentRow.performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Translate online (English)").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Local Dict").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Go term: Atari").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Atari · 打吃"),
            )[0]
            .assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()
    }

    @Test
    fun captureFollowsAtariSuggestsCaptureAndOpensCard() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "Capture follows atari.",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Capture · 提子").assertDoesNotExist()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Capture").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Go term: Capture").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Capture · 提子"),
            )[0]
            .assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()
    }

    @Test
    fun exactAliasMatchesAndLanguagePickerUpdatesInternalDictionaryLanguage() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "bookkeeping and komodo",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Go term: Ko").assertDoesNotExist()
        composeRule.onNodeWithText("Ko · 劫").assertDoesNotExist()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()

        // Open search box via Search icon and replace text.
        composeRule.onNodeWithContentDescription("Search term or phrase").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("天气很好")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Liberty · 气").assertDoesNotExist()
        composeRule.onNodeWithText("Go term: Liberty").assertDoesNotExist()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("the ladder of success")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Go term: Ladder").assertDoesNotExist()
        composeRule.onNodeWithText("Ladder · 征子").assertDoesNotExist()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("气")
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Liberty · 气"),
            )[0]
            .assertIsDisplayed()

        // Add Japanese via "+ Lang" menu; internal Go card switches to Japanese immediately.
        composeRule.onNodeWithText("+ Lang").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("JA · 日本語").performClick()
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("呼吸点 · Liberty"),
            )[0]
            .assertIsDisplayed()
    }

    @Test
    fun singleCharClampAndTwoSpaceHighPincerMatchDirectly() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "夹",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Clamp · 夹"),
            )[0]
            .assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Search term or phrase").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("二间高夹")
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Two-space high pincer · 二间高夹"),
            )[0]
            .assertIsDisplayed()
    }

    @Test
    fun resolveInterfaceLookupLanguageMapsLocaleToMatchingLanguage() {
        assertEquals(
            LookupTargetLanguage.CHINESE,
            resolveInterfaceLookupLanguage(java.util.Locale.SIMPLIFIED_CHINESE),
        )
        assertEquals(
            LookupTargetLanguage.JAPANESE,
            resolveInterfaceLookupLanguage(java.util.Locale.JAPANESE),
        )
        assertEquals(
            LookupTargetLanguage.ENGLISH,
            resolveInterfaceLookupLanguage(java.util.Locale.US),
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN")
    fun chineseInterfaceOpensFullChineseTabbedCardDirectly() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("本地词典").assertIsDisplayed()
        composeRule.onNodeWithText("AI 翻译").assertIsDisplayed()
        composeRule.onNodeWithText("网页搜索").assertIsDisplayed()
        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("打吃 · Atari"),
            )[0]
            .assertIsDisplayed()
        composeRule.onNodeWithText("战术").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("外部词典").assertIsDisplayed()
    }

    @Test
    fun preferredDefinitionLanguageOverridesEnglishInterfaceLanguage() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                    preferredDefinitionLanguage = "zh",
                )
            }
        }
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("打吃 · Atari"),
            )[0]
            .assertIsDisplayed()
    }

    @Test
    fun chineseSentenceShowsMultipleGoTermChipsAndWordChips() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "白棋二间高夹后黑棋打吃",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Go term: Two-space high pincer").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Atari").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Clamp").assertDoesNotExist()
        composeRule.onNodeWithText("Go term: Two-space high pincer").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Two-space high pincer · 二间高夹"),
            )[0]
            .assertIsDisplayed()
    }

    @Test
    fun parseDefinitionForCardSeparatesSensesAndQuotedExamples() {
        val parsed =
            parseDefinitionForCard(
                "The occurrence of events by chance.\nAn aptitude for making discoveries.\n\"A fortunate stroke of serendipity.\"",
            )
        assertEquals(2, parsed.senses.size)
        assertEquals(listOf("\"A fortunate stroke of serendipity.\""), parsed.examples)
    }

    @Test
    fun extractCompactSensesDeduplicatesAndCapsAtTwoSenses() {
        val senses =
            extractCompactSenses(
                "adj. 不可避免的\nadj.  不可避免的\nn. 必然发生的事\nthird sense ignored",
                maxSenses = 2,
            )
        assertEquals(listOf("adj. 不可避免的", "n. 必然发生的事"), senses)
    }

    @Test
    fun externalDictionaryRankingPrefersDefinitionLanguageAndExactMatchesAndDeduplicates() {
        assertEquals("en" to "zh", InstalledExternalDictionary.parseLanguagePair("EN → ZH"))
        assertEquals("zh" to "en", InstalledExternalDictionary.parseLanguagePair("YUE → EN"))

        val enHit =
            ExternalDictionaryHit(
                dictionaryId = "oewn",
                dictionaryTitle = "Open English WordNet",
                headword = "inevitable",
                definitionText = "incapable of being avoided",
                format = ExternalDictionaryFormat.CATALOG_SQLITE,
                isExactMatch = true,
                definitionLanguage = "en",
            )
        val zhInflectionHit =
            ExternalDictionaryHit(
                dictionaryId = "ecdict_inf",
                dictionaryTitle = "ECDICT Inflection",
                headword = "inevitable",
                definitionText = "不可避免的",
                format = ExternalDictionaryFormat.MDICT,
                isExactMatch = false,
                definitionLanguage = "zh",
            )
        val zhExactHit =
            ExternalDictionaryHit(
                dictionaryId = "ecdict",
                dictionaryTitle = "ECDICT",
                headword = "inevitable",
                definitionText = "不可避免的",
                format = ExternalDictionaryFormat.MDICT,
                isExactMatch = true,
                definitionLanguage = "zh",
            )

        val ranked = ExternalDictionaryStore.rankAndDeduplicateHits(listOf(enHit, zhInflectionHit, zhExactHit), "zh")
        assertEquals(listOf("ecdict", "oewn"), ranked.map { it.dictionaryId })
    }

    @Test
    fun suggestsEcdictInlineWhenLookingUpEnglishWithChineseTargetLanguage() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "serendipity",
                    onDismiss = {},
                    preferredDefinitionLanguage = "zh",
                    sourceLanguage = "en",
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("ECDICT (English–Chinese)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("EN → ZH").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun perPackLanguageOverridesInterfaceAndGlobalPreferredInDefineCard() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                    preferredDefinitionLanguage = "zh",
                    dictionaryPackLanguages = mapOf("builtin-go" to "ja"),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("アタリ · Atari")[0].assertIsDisplayed()
    }

    @Test
    fun tappingLanguagePillInDefineCardSwitchesLanguageAndPersistsChoice() {
        val savedChoices = mutableListOf<Pair<String, String>>()
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                    onSetDictionaryPackLanguage = { packId, langCode ->
                        savedChoices.add(packId to langCode)
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("中文").performClick()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("打吃 · Atari")[0].assertIsDisplayed()
        assertEquals(listOf("builtin-go" to "zh"), savedChoices)
    }

    @Test
    fun sourceAutoSelectorLivesInSecondaryPanelsNotLocalDict() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                    sourceLanguage = "en",
                )
            }
        }
        composeRule.waitForIdle()

        // Local Dict tab keeps target language pills ("+ Lang") next to the local dictionary,
        // without cluttering the top chrome with the "EN (Auto)" source dropdown.
        composeRule.onNodeWithText("EN (Auto)").assertDoesNotExist()
        composeRule.onNodeWithText("+ Lang").assertIsDisplayed()

        // Secondary panels (AI Translate and Web Search) expose the source language selector.
        composeRule.onNodeWithText("AI Translate").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("EN (Auto)").assertIsDisplayed()

        composeRule.onNodeWithText("Web Search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("EN (Auto)").assertIsDisplayed()
    }
}
