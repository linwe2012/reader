package com.linleon.reader.feature.reader.lookup

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
    fun matchedTermOpensCompactDefinitionFirstAndExpandsOnMore() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Compact first view: headword, board action, and More — no search box or online consent clutter.
        composeRule.onNodeWithText("Atari · 打吃").assertIsDisplayed()
        composeRule.onNodeWithText("View board").assertIsDisplayed()
        composeRule.onNodeWithText("More").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.onNodeWithText("Translate online (English)").assertDoesNotExist()
        composeRule.onNodeWithText("External dictionaries").assertDoesNotExist()

        // Expanding via More reveals full card, External dictionaries bar, and ... overflow menu.
        composeRule.onNodeWithText("More").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Atari · 打吃").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("More options").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Translate offline").assertDoesNotExist()
        composeRule.onNodeWithText("Translate online (English)").assertDoesNotExist()
    }

    @Test
    fun unavailableAiShowsSetupPromptAndAvailableAiShowsTranslateButton() {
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

        composeRule.onNodeWithText("Download dictionary").performScrollTo().assertIsDisplayed()
        composeRule
            .onNodeWithText("Set up AI")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(openedAiSettings)
    }

    @Test
    fun availableAiShowsTranslateActionInsteadOfSetupPrompt() {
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
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Atari").performScrollTo().assertIsDisplayed()

        // Open ... overflow menu, tap Translate online, enable consent, then tap suggestion chip; consent must reset.
        composeRule.onNodeWithContentDescription("More options").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Translate online (English)").performClick()
        composeRule.waitForIdle()

        val consentRow =
            composeRule.onNodeWithText("Allow sending only this selected text to an online translator")
        consentRow.performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Translate online (English)").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Go term: Atari").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Atari · 打吃").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Translate online (English)").assertDoesNotExist()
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
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Capture").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Go term: Capture").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Capture · 提子").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun exactAliasMatchesButSubstringProseFallsBackToExternalDictionary() {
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
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("天气很好")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Liberty · 气").assertDoesNotExist()
        composeRule.onNodeWithText("Go term: Liberty").assertDoesNotExist()
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("the ladder of success")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Go term: Ladder").assertDoesNotExist()
        composeRule.onNodeWithText("Ladder · 征子").assertDoesNotExist()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("气")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Liberty · 气").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("日本語").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("呼吸点 · Liberty").performScrollTo().assertIsDisplayed()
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

        composeRule.onNodeWithText("Clamp · 夹").assertIsDisplayed()
        composeRule.onNodeWithText("More").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("External dictionaries").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("二间高夹")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Two-space high pincer · 二间高夹").performScrollTo().assertIsDisplayed()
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
    fun chineseInterfaceDefaultsToChineseCompactCardAndExpandsToLocalizedChrome() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("打吃 · Atari").assertIsDisplayed()
        composeRule.onNodeWithText("查看棋盘").assertIsDisplayed()
        composeRule.onNodeWithText("更多").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("词典与翻译").assertIsDisplayed()
        composeRule.onNodeWithText("打吃 · Atari").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("战术").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("外部词典").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("跟随界面").performScrollTo().assertIsDisplayed()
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

        composeRule.onNodeWithText("打吃 · Atari").assertIsDisplayed()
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

        composeRule.onNodeWithText("Two-space high pincer · 二间高夹").performScrollTo().assertIsDisplayed()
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
}
