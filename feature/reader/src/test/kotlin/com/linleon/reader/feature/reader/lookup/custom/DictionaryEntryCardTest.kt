package com.linleon.reader.feature.reader.lookup.custom

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.core.ui.theme.ReaderTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class DictionaryEntryCardTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersSnapbackCardAndStepsThroughMoves() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        runBlocking { CustomDictionaryStore.preload(context) }
        val match = requireNotNull(CustomDictionaryStore.lookup("snapback"))

        composeRule.setContent {
            ReaderTheme(darkTheme = false) {
                DictionaryEntryCard(match = match, languageTag = "en", autoPlay = false)
            }
        }

        composeRule.onNodeWithText("Snapback · 倒扑").assertExists()
        composeRule.onNodeWithText("0 / 3").assertExists()
        composeRule.onNodeWithContentDescription("Next step").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 / 3").assertExists()
    }

    @Test
    fun rendersSvgFramesCardAndStepsThroughFrames() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        runBlocking { CustomDictionaryStore.preload(context) }
        val match = requireNotNull(CustomDictionaryStore.lookup("马后炮"))

        composeRule.setContent {
            ReaderTheme(darkTheme = false) {
                DictionaryEntryCard(match = match, languageTag = "en", autoPlay = false)
            }
        }

        composeRule.onNodeWithText("Horse-Behind-Cannon Mate · 马后炮").assertExists()
        composeRule.onNodeWithText("1 / 2").assertExists()
        composeRule.onNodeWithContentDescription("Next step").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 / 2").assertExists()
    }
}
