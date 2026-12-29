package com.linleon.reader.feature.tts

import com.linleon.reader.feature.tts.engine.NativeSherpaOnnxRuntime
import com.linleon.reader.feature.tts.engine.OfflineVoicePackManager
import com.linleon.reader.feature.tts.engine.PcmAudioPlayer
import com.linleon.reader.feature.tts.engine.SherpaOnnxOfflineEngine
import com.linleon.reader.feature.tts.engine.SherpaOnnxRuntime
import com.linleon.reader.feature.tts.engine.SpeechSynthesisEngine
import com.linleon.reader.feature.tts.engine.SynthesizedAudio
import com.linleon.reader.feature.tts.service.TtsServiceRegistry
import com.linleon.reader.model.BookId
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoicePack
import com.linleon.reader.model.speechChapterIndices
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderTtsControllerTest {
    private class FakeSpeechEngine(
        override val engineType: TtsEngineType,
    ) : SpeechSynthesisEngine {
        var lastSpoken: TtsSentence? = null
        var onFinishedCallback: (() -> Unit)? = null
        var onStartedCallback: (() -> Unit)? = null
        var onErrorCallback: ((String) -> Unit)? = null
        var ready: Boolean = true
        var initError: String? = null
        var stopCount = 0

        override fun isReady(): Boolean = ready

        override fun lastInitError(): String? = initError

        override fun availableVoices(): List<TtsVoice> =
            listOf(
                TtsVoice("v1", "Default", "en-US", engineType),
            )

        override fun speak(
            sentence: TtsSentence,
            voiceId: String?,
            rate: Float,
            pitch: Float,
            onFinished: () -> Unit,
            onError: (String) -> Unit,
        ) {
            lastSpoken = sentence
            onFinishedCallback = onFinished
            onErrorCallback = onError
        }

        override fun speak(
            sentence: TtsSentence,
            voiceId: String?,
            languageTag: String,
            multilingualMode: Boolean,
            rate: Float,
            pitch: Float,
            onFinished: () -> Unit,
            onError: (String) -> Unit,
            onStarted: () -> Unit,
        ) {
            lastSpoken = sentence
            onFinishedCallback = onFinished
            onErrorCallback = onError
            onStartedCallback = onStarted
        }

        override fun stop() {
            stopCount += 1
            onFinishedCallback = null
            onStartedCallback = null
            onErrorCallback = null
        }

        override fun release() = stop()
    }

    @Test
    fun delayedChapterCannotRestartAfterStop() = checkDelayedChapter(stop = true)

    @Test
    fun delayedChapterCannotOverrideNewerTap() = checkDelayedChapter(stop = false)

    @Test
    fun delayedChapterCannotOverrideNewerLoad() = checkDelayedChapter(stop = false, reload = true)

    private fun checkDelayedChapter(
        stop: Boolean,
        reload: Boolean = false,
    ) = runTest {
        val engine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
        val controller = ReaderTtsController(engine, FakeSpeechEngine(TtsEngineType.SHERPA_ONNX), scope = this)
        val book = BookId("tap")
        val first = TtsSentence(0, "First.", LocatorData(href = "1.xhtml"))
        val newer = TtsSentence(1, "Newer.", first.locator)
        val stale = TtsSentence(0, "Stale.", LocatorData(href = "2.xhtml"))
        controller.loadSentences(book, listOf(first, newer))
        controller.play()
        val ready = CompletableDeferred<Unit>()
        val pending =
            launch {
                controller.loadAndPlay(book) {
                    runCatching { ready.await() }
                    listOf(stale) to 0
                }
            }
        runCurrent()
        if (stop) {
            controller.stop()
        } else if (reload) {
            controller.loadAndPlay(book) { listOf(first, newer) to 1 }
        } else {
            assertTrue(controller.jumpToTextMatch(null, "1.xhtml", "Newer."))
        }
        ready.complete(Unit)
        pending.join()
        assertEquals(if (stop) null else newer, controller.state.value.currentSentence)
        assertEquals(if (stop) first.text else newer.text, engine.lastSpoken?.text)
    }

    @Test
    fun chapterTapMatchesWrappedSentence() =
        runTest {
            val engine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
            val controller = ReaderTtsController(engine, FakeSpeechEngine(TtsEngineType.SHERPA_ONNX), scope = this)
            val locator = LocatorData(href = "1.xhtml")
            val target = TtsSentence(1, "two\n  words.", locator)
            controller.loadSentences(BookId("tap"), listOf(TtsSentence(0, "Not two words.", locator), target))
            controller.play()
            try {
                assertTrue(controller.jumpToTextMatch(null, locator.href, "two\u00a0words."))
                assertEquals("two words.", engine.lastSpoken?.text)
            } finally {
                controller.stop()
            }
        }

    @Test
    fun chapterTapPrefersExactPathOverNestedNamesake() =
        runTest {
            val engine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
            val controller = ReaderTtsController(engine, FakeSpeechEngine(TtsEngineType.SHERPA_ONNX), scope = this)
            val other = TtsSentence(0, "Echo.", LocatorData(href = "part/1.xhtml"))
            val target = TtsSentence(1, "Echo.", LocatorData(href = "/1.xhtml#start"))
            controller.loadSentences(BookId("tap"), listOf(other))
            assertFalse(controller.jumpToTextMatch(null, "part/1.xhtml", "Missing."))
            assertFalse(controller.jumpToTextMatch(null, "part/1.xhtml", "Not Echo."))
            assertFalse(controller.jumpToTextMatch(null, "1.xhtml#end", "Echo."))
            controller.loadSentences(BookId("tap"), listOf(other, target))
            controller.play()
            try {
                assertTrue(controller.jumpToTextMatch(null, "1.xhtml#end", "Echo."))
                assertEquals(target.locator, engine.lastSpoken?.locator)
                assertFalse(controller.jumpToTextMatch(null, "xhtml", "Echo."))
                assertEquals(target.locator, engine.lastSpoken?.locator)
            } finally {
                controller.stop()
            }
        }

    @Test
    fun chapterTapMatchesWholePathSegments() =
        runTest {
            val engine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
            val controller = ReaderTtsController(engine, FakeSpeechEngine(TtsEngineType.SHERPA_ONNX), scope = this)
            val other = TtsSentence(0, "Echo.", LocatorData(href = "OPS/11.xhtml"))
            val target = TtsSentence(1, "Echo.", LocatorData(href = "OPS/1.xhtml#start"))
            controller.loadSentences(BookId("tap"), listOf(other, target))
            controller.play()
            try {
                val order = listOf("OPS/11.xhtml", "OPS/1.xhtml")
                val resolved = order.speechChapterIndices("1.xhtml#end") { it }.single()
                assertTrue(controller.jumpToTextMatch(null, order[resolved], "Echo."))
                assertEquals(target.locator, engine.lastSpoken?.locator)
                assertFalse(controller.jumpToTextMatch(null, "xhtml", "Echo."))
                assertEquals(target.locator, engine.lastSpoken?.locator)
            } finally {
                controller.stop()
            }
        }

    @Test
    fun missingSentenceOnLoadedLineRequestsReload() =
        runTest {
            val engine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
            val controller = ReaderTtsController(engine, FakeSpeechEngine(TtsEngineType.SHERPA_ONNX), scope = this)
            val locator = LocatorData(href = "line:0")
            val queue = listOf(TtsSentence(0, "First.", locator), TtsSentence(1, "Second.", locator))
            controller.loadSentences(BookId("tap"), queue)
            controller.play()
            try {
                assertTrue(controller.jumpToTextMatch(0, null, "Second."))
                assertFalse(controller.jumpToTextMatch(0, null, "Late target."))
                assertFalse(controller.jumpToTextMatch(0, null, "Not First."))
                assertFalse(controller.jumpToTextMatch(0, null, "irst."))
                assertEquals("Second.", engine.lastSpoken?.text)
            } finally {
                controller.stop()
            }
        }

    @Test
    fun advancesSentencesMapsLocatorsAndExpiresSleepTimer() =
        runTest {
            val systemEngine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
            val offlineEngine = FakeSpeechEngine(TtsEngineType.SHERPA_ONNX)
            val serviceEvents = mutableListOf<Boolean>()
            val controller =
                ReaderTtsController(
                    androidEngine = systemEngine,
                    offlineEngine = offlineEngine,
                    scope = this,
                    sleepTickMs = 1_000L,
                    onServiceStateChanged = { serviceEvents += it },
                )
            assertSame(controller, TtsServiceRegistry.activeController)

            val sentences =
                listOf(
                    TtsSentence(0, "First sentence.", LocatorData(href = "/ch1.xhtml", progression = 0.1)),
                    TtsSentence(1, "Second sentence.", LocatorData(href = "/ch1.xhtml", progression = 0.2)),
                )

            controller.loadSentences(BookId("book-1"), sentences)
            controller.play()
            assertTrue(serviceEvents.last())
            assertEquals(TtsPlaybackState.PLAYING, controller.state.value.playbackState)
            assertEquals(0, controller.state.value.sentenceIndex)
            assertEquals(
                "/ch1.xhtml",
                controller.state.value.currentSentence
                    ?.locator
                    ?.href,
            )

            systemEngine.onFinishedCallback?.invoke()
            runCurrent()
            assertEquals(1, controller.state.value.sentenceIndex)
            assertEquals("Second sentence.", systemEngine.lastSpoken?.text)

            controller.setSleepTimerMinutes(2)
            assertEquals(2, controller.state.value.sleepTimerRemainingMinutes)
            advanceTimeBy(2_100L)
            runCurrent()
            assertEquals(TtsPlaybackState.PAUSED, controller.state.value.playbackState)
            assertNull(controller.state.value.sleepTimerRemainingMinutes)

            controller.play()
            controller.onAudioFocusLost(transient = true)
            assertEquals(TtsPlaybackState.PAUSED, controller.state.value.playbackState)
            controller.onAudioFocusGained()
            assertEquals(TtsPlaybackState.PLAYING, controller.state.value.playbackState)

            controller.stop()
            assertEquals(false, serviceEvents.last())
        }

    @Test
    fun surfacesErrorsAndBufferingInsteadOfGettingStuckPlaying() =
        runTest {
            val systemEngine = FakeSpeechEngine(TtsEngineType.ANDROID_TTS)
            val offlineEngine = FakeSpeechEngine(TtsEngineType.SHERPA_ONNX)
            val controller =
                ReaderTtsController(
                    androidEngine = systemEngine,
                    offlineEngine = offlineEngine,
                    scope = this,
                )

            // Playing with no loaded sentences surfaces an explicit error instead of no-oping silently.
            controller.play()
            assertEquals(TtsPlaybackState.ERROR, controller.state.value.playbackState)
            assertNotNull(controller.state.value.errorMessage)

            // Startup init error is surfaced on refreshVoices().
            systemEngine.initError = "No working Android TextToSpeech engine found"
            controller.stop()
            controller.refreshVoices()
            assertEquals(TtsPlaybackState.ERROR, controller.state.value.playbackState)
            assertEquals(systemEngine.initError, controller.state.value.errorMessage)

            // Preview while engine is still binding stays BUFFERING until onStarted fires.
            systemEngine.initError = null
            systemEngine.ready = false
            controller.refreshVoices()
            controller.previewVoice("Hello world")
            assertEquals(TtsPlaybackState.BUFFERING, controller.state.value.playbackState)
            systemEngine.onStartedCallback?.invoke()
            runCurrent()
            assertEquals(TtsPlaybackState.PLAYING, controller.state.value.playbackState)

            // Switching Android engine during preview (no sentences) returns to IDLE cleanly.
            controller.setAndroidEngine("com.google.android.tts")
            assertEquals(TtsPlaybackState.IDLE, controller.state.value.playbackState)
        }

    @Test
    fun sherpaOnnxEngineSynthesizesAndPlaysPcmAudio() =
        runTest {
            val installedPack =
                TtsVoicePack(
                    id = "piper-en-us-lessac-medium",
                    name = "Piper Lessac",
                    modelFamily = "Piper",
                    locale = "en-US",
                    downloadUrl = "http://localhost/model.onnx",
                    sizeBytes = 1024L,
                    sha256 = "",
                    isInstalled = true,
                    localDirPath = "/tmp/piper",
                )
            val packManager =
                object : OfflineVoicePackManager(context = null) {
                    override fun catalog(): List<TtsVoicePack> = listOf(installedPack)
                }
            var synthesizedText: String? = null
            var playedSamplesCount = 0
            val fakeRuntime =
                object : SherpaOnnxRuntime {
                    override fun isAvailable(): Boolean = true

                    override fun synthesize(
                        pack: TtsVoicePack,
                        text: String,
                        speed: Float,
                        speakerId: Int,
                    ): SynthesizedAudio {
                        synthesizedText = text
                        return SynthesizedAudio(floatArrayOf(0.1f, -0.1f, 0.2f), sampleRate = 22_050)
                    }

                    override fun release() = Unit
                }
            val fakePlayer =
                object : PcmAudioPlayer {
                    override fun play(
                        audio: SynthesizedAudio,
                        isCancelled: () -> Boolean,
                    ) {
                        playedSamplesCount = audio.samples.size
                    }

                    override fun stop() = Unit
                }

            val engine =
                SherpaOnnxOfflineEngine(
                    packManager = packManager,
                    runtime = fakeRuntime,
                    pcmPlayer = fakePlayer,
                    scope = this,
                )
            var finished = false
            var error: String? = null
            engine.speak(
                sentence = TtsSentence(0, "Hello neural voice.", LocatorData(href = "/ch1.xhtml")),
                voiceId = installedPack.id,
                rate = 1.25f,
                pitch = 1.0f,
                onFinished = { finished = true },
                onError = { error = it },
            )
            runCurrent()

            assertNull(error)
            assertEquals("Hello neural voice.", synthesizedText)
            assertEquals(3, playedSamplesCount)
            assertTrue(finished)
        }

    @Test
    fun sherpaOnnxEngineReportsErrorWhenNativeRuntimeIsMissing() =
        runTest {
            val installedPack =
                TtsVoicePack(
                    id = "piper-en-us-lessac-medium",
                    name = "Piper Lessac",
                    modelFamily = "Piper",
                    locale = "en-US",
                    downloadUrl = "http://localhost/model.onnx",
                    sizeBytes = 1024L,
                    sha256 = "",
                    isInstalled = true,
                    localDirPath = "/tmp/piper",
                )
            val packManager =
                object : OfflineVoicePackManager(context = null) {
                    override fun catalog(): List<TtsVoicePack> = listOf(installedPack)
                }
            val missingRuntime =
                object : SherpaOnnxRuntime {
                    override fun isAvailable(): Boolean = false

                    override fun synthesize(
                        pack: TtsVoicePack,
                        text: String,
                        speed: Float,
                        speakerId: Int,
                    ): SynthesizedAudio = error("should not be called")

                    override fun release() = Unit
                }
            val engine =
                SherpaOnnxOfflineEngine(
                    packManager = packManager,
                    runtime = missingRuntime,
                    scope = this,
                )
            var errorMessage: String? = null
            engine.speak(
                sentence = TtsSentence(0, "Hello.", LocatorData(href = "/ch1.xhtml")),
                voiceId = installedPack.id,
                rate = 1.0f,
                pitch = 1.0f,
                onFinished = {},
                onError = { errorMessage = it },
            )
            assertNotNull(errorMessage)
            assertTrue(errorMessage!!.contains("Sherpa-ONNX"))
        }

    @Test
    fun sherpaOnnxEngineExposesKokoroMultiSpeakersAndPassesSpeakerId() =
        runTest {
            val kokoroPack =
                TtsVoicePack(
                    id = "kokoro-82m-v1",
                    name = "Kokoro-82M Multi-Lang v1.1 (ZH/EN, int8)",
                    modelFamily = "Kokoro-82M",
                    locale = "zh-CN",
                    downloadUrl = "http://localhost/kokoro.tar.bz2",
                    sizeBytes = 147_100_000L,
                    sha256 = "",
                    isInstalled = true,
                    localDirPath = "/tmp/kokoro",
                )
            val packManager =
                object : OfflineVoicePackManager(context = null) {
                    override fun catalog(): List<TtsVoicePack> = listOf(kokoroPack)
                }
            var capturedSid: Int? = null
            val fakeRuntime =
                object : SherpaOnnxRuntime {
                    override fun isAvailable(): Boolean = true

                    override fun synthesize(
                        pack: TtsVoicePack,
                        text: String,
                        speed: Float,
                        speakerId: Int,
                    ): SynthesizedAudio {
                        capturedSid = speakerId
                        return SynthesizedAudio(floatArrayOf(0.1f), sampleRate = 24_000)
                    }

                    override fun release() = Unit
                }
            val fakePlayer =
                object : PcmAudioPlayer {
                    override fun play(
                        audio: SynthesizedAudio,
                        isCancelled: () -> Boolean,
                    ) = Unit

                    override fun stop() = Unit
                }
            val engine = SherpaOnnxOfflineEngine(packManager, fakeRuntime, fakePlayer, scope = this)
            val voices = engine.availableVoices()
            assertEquals(103, voices.size)
            assertEquals("kokoro-82m-v1#0", voices.first().id)
            assertEquals("en-US", voices.first().locale)
            assertEquals("kokoro-82m-v1#58", voices[58].id)
            assertEquals("zh-CN", voices[58].locale)

            var finished = false
            engine.speak(
                sentence = TtsSentence(0, "你好世界", LocatorData(href = "/ch1.xhtml")),
                voiceId = "kokoro-82m-v1#58",
                rate = 1.0f,
                pitch = 1.0f,
                onFinished = { finished = true },
                onError = { error("Unexpected error: $it") },
            )
            runCurrent()
            assertEquals(58, capturedSid)
            assertTrue(finished)
        }

    @Test
    fun sherpaOnnxNativeLibraryUnavailableInJvmUnitTest() {
        val runtime = NativeSherpaOnnxRuntime()
        assertFalse(
            "Expected JNI libsherpa-onnx-jni.so not to load in pure JVM unit tests",
            runtime.isAvailable(),
        )
    }
}
