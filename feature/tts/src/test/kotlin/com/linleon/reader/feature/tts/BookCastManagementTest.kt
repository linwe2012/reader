package com.linleon.reader.feature.tts

import com.linleon.reader.feature.tts.engine.SpeechSynthesisEngine
import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.BookId
import com.linleon.reader.model.DialogueBatchItem
import com.linleon.reader.model.DialogueBatchQuote
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueQuoteAttribution
import com.linleon.reader.model.DialogueTone
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TtsAndroidEngineInfo
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceSlot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class BookCastManagementTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun updateCharacterPersistsAndUpdatesCachedSentenceAttributions() {
        val dir = tempFolder.newFolder("cast-store")
        val bookId = BookId("book-cast-1")
        val store = BookDialogueStore(dir)
        val sentenceHash = DialogueSegmenter.sentenceHash("\"Hello,\" Alice said.")

        store.mergeCastProfiles(
            bookId,
            listOf(
                BookCharacterVoice(
                    canonicalName = "Alice",
                    gender = DialogueGender.FEMALE,
                    slot = TtsVoiceSlot.FEMALE_1,
                    aliases = listOf("Ali"),
                ),
            ),
        )
        store.recordBatchResults(
            bookId = bookId,
            items =
                listOf(
                    DialogueBatchItem(
                        sentenceHash = sentenceHash,
                        text = "\"Hello,\" Alice said.",
                        quotes = listOf(DialogueBatchQuote(quoteId = "Q1", quoteIndex = 0, text = "Hello,")),
                    ),
                ),
            attributions =
                listOf(
                    DialogueQuoteAttribution(
                        quoteId = "Q1",
                        speakerName = "Alice",
                        gender = DialogueGender.FEMALE,
                        tone = DialogueTone.CALM,
                    ),
                ),
        )

        val updated =
            store.updateCharacter(
                bookId = bookId,
                character =
                    BookCharacterVoice(
                        canonicalName = "Alice",
                        gender = DialogueGender.MALE,
                        slot = TtsVoiceSlot.MALE_2,
                        pitchBias = 0.5f, // clamped to 0.2f
                        assignedVoiceId = "voice-custom-1",
                        aliases = listOf("Ali"),
                    ),
            )

        assertEquals(1, updated.size)
        assertEquals("voice-custom-1", updated.first().assignedVoiceId)
        assertEquals(TtsVoiceSlot.MALE_2, updated.first().slot)
        assertEquals(0.2f, updated.first().pitchBias, 0.0001f)

        val storedCast = store.getCast(bookId)
        assertEquals(1, storedCast.size)
        assertEquals("voice-custom-1", storedCast.first().assignedVoiceId)
        assertEquals(TtsVoiceSlot.MALE_2, storedCast.first().slot)

        val cached = store.getCachedAttributions(bookId, sentenceHash)
        assertEquals(1, cached?.size)
        assertEquals(TtsVoiceSlot.MALE_2, cached?.first()?.slot)
        assertEquals(DialogueGender.MALE, cached?.first()?.gender)
    }

    @Test
    fun removeCharacterDeletesEntry() {
        val dir = tempFolder.newFolder("cast-remove")
        val bookId = BookId("book-cast-2")
        val store = BookDialogueStore(dir)
        store.mergeCastProfiles(
            bookId,
            listOf(
                BookCharacterVoice(canonicalName = "Bob", gender = DialogueGender.MALE, slot = TtsVoiceSlot.MALE_1),
                BookCharacterVoice(canonicalName = "Carol", gender = DialogueGender.FEMALE, slot = TtsVoiceSlot.FEMALE_1),
            ),
        )

        val remaining = store.removeCharacter(bookId, "Bob")
        assertEquals(listOf("Carol"), remaining.map { it.canonicalName })
        assertEquals(listOf("Carol"), store.getCast(bookId).map { it.canonicalName })
        assertNull(store.lookupCharacter(bookId, "Bob"))
    }

    @Test
    fun controllerExposesAndMutatesBookCastInState() {
        val dir = tempFolder.newFolder("cast-controller")
        val store = BookDialogueStore(dir)
        val bookId = BookId("book-cast-3")
        store.mergeCastProfiles(
            bookId,
            listOf(
                BookCharacterVoice(canonicalName = "Elena", gender = DialogueGender.FEMALE, slot = TtsVoiceSlot.FEMALE_1),
            ),
        )
        val scope = TestScope(StandardTestDispatcher())
        val controller =
            ReaderTtsController(
                androidEngine = NoOpSpeechEngine(),
                offlineEngine = NoOpSpeechEngine(),
                scope = scope,
                dialogueStore = store,
            )

        controller.loadSentences(
            bookId = bookId,
            sentences = listOf(TtsSentence(index = 0, text = "Hello", locator = LocatorData(href = "ch1"))),
        )
        assertEquals(
            listOf("Elena"),
            controller.state.value.bookCast
                .map { it.canonicalName },
        )

        controller.updateBookCharacter(
            bookId = bookId,
            character =
                BookCharacterVoice(
                    canonicalName = "Elena",
                    gender = DialogueGender.FEMALE,
                    slot = TtsVoiceSlot.FEMALE_2,
                    assignedVoiceId = "v-elena",
                ),
        )
        assertEquals(
            "v-elena",
            controller.state.value.bookCast
                .first()
                .assignedVoiceId,
        )
        assertEquals(
            TtsVoiceSlot.FEMALE_2,
            controller.state.value.bookCast
                .first()
                .slot,
        )

        controller.removeBookCharacter(bookId, "Elena")
        assertTrue(
            controller.state.value.bookCast
                .isEmpty(),
        )
    }

    private class NoOpSpeechEngine : SpeechSynthesisEngine {
        override val engineType: com.linleon.reader.model.TtsEngineType =
            com.linleon.reader.model.TtsEngineType.ANDROID_TTS

        override fun isReady(): Boolean = true

        override fun availableVoices(): List<TtsVoice> = emptyList()

        override fun availableAndroidEngines(): List<TtsAndroidEngineInfo> = emptyList()

        override fun selectedAndroidEnginePackage(): String? = null

        override fun speak(
            sentence: TtsSentence,
            voiceId: String?,
            rate: Float,
            pitch: Float,
            onFinished: () -> Unit,
            onError: (String) -> Unit,
        ) {
            onFinished()
        }

        override fun stop() = Unit

        override fun release() = Unit
    }
}
