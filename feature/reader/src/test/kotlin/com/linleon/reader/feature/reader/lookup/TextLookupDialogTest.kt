package com.linleon.reader.feature.reader.lookup

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.feature.reader.lookup.custom.CustomDictionaryStore
import kotlinx.coroutines.runBlocking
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
    fun matchedTermShowsBundledCardAndExternalFallbackWithoutOnlineAutoLookup() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Atari · 打吃").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Translate offline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Translate online (English)").assertDoesNotExist()
        composeRule.onNodeWithText("Define offline").assertDoesNotExist()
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
        composeRule.onNodeWithText("Define offline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Atari").performScrollTo().assertIsDisplayed()

        // Enable online translation consent, then tap the suggestion chip; consent must reset.
        val consentRow =
            composeRule.onNodeWithText("Allow sending only this selected text to an online translator")
        consentRow.performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Translate online (English)").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Go term: Atari").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Atari · 打吃").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionary").performScrollTo().assertIsDisplayed()
        consentRow.performScrollTo().assertIsOff()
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
        composeRule.onNodeWithText("Define offline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Go term: Capture").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Go term: Capture").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Capture · 提子").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionary").performScrollTo().assertIsDisplayed()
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
        composeRule.onNodeWithText("Define offline").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("天气很好")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Liberty · 气").assertDoesNotExist()
        composeRule.onNodeWithText("Go term: Liberty").assertDoesNotExist()
        composeRule.onNodeWithText("Define offline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionary").assertDoesNotExist()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("the ladder of success")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Go term: Ladder").assertDoesNotExist()
        composeRule.onNodeWithText("Ladder · 征子").assertDoesNotExist()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("气")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Liberty · 气").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionary").performScrollTo().assertIsDisplayed()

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

        composeRule.onNodeWithText("Clamp · 夹").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("External dictionary").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextReplacement("二间高夹")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Two-space high pincer · 二间高夹").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun resolveInterfaceLookupLanguageMapsLocaleToMatchingLanguage() {
        org.junit.Assert.assertEquals(
            LookupTargetLanguage.CHINESE,
            resolveInterfaceLookupLanguage(java.util.Locale.SIMPLIFIED_CHINESE),
        )
        org.junit.Assert.assertEquals(
            LookupTargetLanguage.JAPANESE,
            resolveInterfaceLookupLanguage(java.util.Locale.JAPANESE),
        )
        org.junit.Assert.assertEquals(
            LookupTargetLanguage.ENGLISH,
            resolveInterfaceLookupLanguage(java.util.Locale.US),
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN")
    fun chineseInterfaceDefaultsToChineseDictionaryAndLocalizedChrome() {
        composeRule.setContent {
            MaterialTheme {
                TextLookupDialog(
                    initialText = "atari",
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("词典与翻译").assertIsDisplayed()
        composeRule.onNodeWithText("打吃 · Atari").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("战术").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("外部词典").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("跟随界面").performScrollTo().assertIsDisplayed()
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
}
