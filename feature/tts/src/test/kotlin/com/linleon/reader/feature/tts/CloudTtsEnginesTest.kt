package com.linleon.reader.feature.tts

import com.linleon.reader.feature.tts.engine.CloudAudioDecoder
import com.linleon.reader.feature.tts.engine.CloudHttpResponse
import com.linleon.reader.feature.tts.engine.CloudTtsAudioCache
import com.linleon.reader.feature.tts.engine.CloudTtsHttpTransport
import com.linleon.reader.feature.tts.engine.GeminiTtsEngine
import com.linleon.reader.feature.tts.engine.OpenAiCompatibleTtsEngine
import com.linleon.reader.feature.tts.engine.PcmAudioPlayer
import com.linleon.reader.feature.tts.engine.SpeechSynthesisEngine
import com.linleon.reader.feature.tts.engine.SynthesizedAudio
import com.linleon.reader.model.BookId
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TtsCloudConfig
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class CloudTtsEnginesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cloudAudioDecoderDecodesRawPcmAndWavMonoAndStereo() {
        val pcmBytes = pcm16Bytes(shortArrayOf(16384, -16384, 0, 32767))
        val raw = CloudAudioDecoder.decodePcmOrWav(pcmBytes, "audio/L16;codec=pcm;rate=24000")
        assertEquals(24_000, raw.sampleRate)
        assertEquals(4, raw.samples.size)
        assertTrue(raw.samples[0] > 0.49f && raw.samples[0] < 0.51f)
        assertTrue(raw.samples[1] < -0.49f && raw.samples[1] > -0.51f)

        val monoWav = buildWav16(sampleRate = 22_050, channels = 1, samples = shortArrayOf(10_000, -10_000))
        val decodedMono = CloudAudioDecoder.decodePcmOrWav(monoWav, "audio/wav")
        assertEquals(22_050, decodedMono.sampleRate)
        assertEquals(2, decodedMono.samples.size)

        val stereoWav = buildWav16(sampleRate = 16_000, channels = 2, samples = shortArrayOf(16384, 0, -16384, 0))
        val decodedStereo = CloudAudioDecoder.decodePcmOrWav(stereoWav, "audio/wav")
        assertEquals(16_000, decodedStereo.sampleRate)
        assertEquals(2, decodedStereo.samples.size)
        assertTrue(decodedStereo.samples[0] > 0.24f && decodedStereo.samples[0] < 0.26f)
    }

    @Test
    fun cloudTtsAudioCachePersistsToDiskEvictsAndClears() {
        val cacheDir = tempFolder.newFolder("tts_cache")
        val cache1 = CloudTtsAudioCache(cacheDir = cacheDir, maxDiskBytes = 1024L)
        val audioA = SynthesizedAudio(FloatArray(80) { 0.25f }, 24_000)
        val audioB = SynthesizedAudio(FloatArray(80) { -0.25f }, 24_000)

        cache1.put("key-a", audioA)
        assertTrue(cache1.totalSizeBytes() > 0L)

        // New instance should read back from disk.
        val cache2 = CloudTtsAudioCache(cacheDir = cacheDir, maxDiskBytes = 1024L)
        val restored = cache2.get("key-a")
        assertNotNull(restored)
        assertEquals(24_000, restored!!.sampleRate)
        assertEquals(80, restored.samples.size)

        // Eviction respects maxDiskBytes.
        val tinyCache = CloudTtsAudioCache(cacheDir = tempFolder.newFolder("tiny_cache"), maxDiskBytes = 400L)
        tinyCache.put("first", audioA)
        Thread.sleep(15)
        tinyCache.put("second", audioB)
        assertTrue(tinyCache.totalSizeBytes() <= 400L)

        cache2.clear()
        assertEquals(0L, cache2.totalSizeBytes())
        assertNull(cache2.get("key-a"))
    }

    @Test
    fun geminiTtsEngineSynthesizesCachesAndCascadesOn429() {
        val requests = mutableListOf<RecordedRequest>()
        val pcmBase64 = Base64.getEncoder().encodeToString(pcm16Bytes(shortArrayOf(8192, -8192, 4096, -4096)))
        val okJson =
            """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;codec=pcm;rate=24000","data":"$pcmBase64"}}]}}]}"""
        var failPrimary = false

        val transport =
            object : CloudTtsHttpTransport {
                override fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    jsonBody: String,
                    connectTimeoutMs: Int,
                    readTimeoutMs: Int,
                ): CloudHttpResponse {
                    requests += RecordedRequest(url, headers, jsonBody)
                    return if (failPrimary && url.contains(TtsCloudConfig.DEFAULT_GEMINI_MODEL)) {
                        CloudHttpResponse(429, "application/json", """{"error":{"message":"Quota exceeded"}}""".toByteArray())
                    } else {
                        CloudHttpResponse(200, "application/json", okJson.toByteArray())
                    }
                }
            }

        val played = mutableListOf<SynthesizedAudio>()
        val player = RecordingPcmPlayer(played)
        val notices = mutableListOf<String?>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ch0 = LocatorData(href = "ch0.xhtml", type = "application/xhtml+xml")
        try {
            val cache = CloudTtsAudioCache(tempFolder.newFolder("gemini_cache"))
            val engine =
                GeminiTtsEngine(
                    audioCache = cache,
                    httpTransport = transport,
                    pcmPlayer = player,
                    scope = scope,
                    onStatusNotice = { notices += it },
                )
            engine.updateConfig(
                TtsCloudConfig(
                    geminiApiKey = "test-gemini-key",
                    geminiModel = TtsCloudConfig.DEFAULT_GEMINI_MODEL,
                    geminiStylePrompt = "Read calmly",
                    geminiAutoFallbackModel = true,
                ),
            )
            assertTrue(engine.isReady())
            assertTrue(engine.availableVoices().size >= 30)

            // First call hits network and caches.
            val done1 = CountDownLatch(1)
            engine.speak(
                sentence = TtsSentence(0, "Hello world.", ch0),
                voiceId = "Kore",
                rate = 1.25f,
                pitch = 1.0f,
                onFinished = { done1.countDown() },
                onError = { throw AssertionError("Unexpected error: $it") },
            )
            assertTrue(done1.await(5, TimeUnit.SECONDS))
            assertEquals(1, requests.size)
            assertEquals("test-gemini-key", requests[0].headers["x-goog-api-key"])
            assertTrue(requests[0].jsonBody.contains("Kore"))
            assertTrue(requests[0].jsonBody.contains("Read calmly"))
            assertEquals(1, played.size)

            // Second call with identical text & voice hits cache (still 1 HTTP request).
            val done2 = CountDownLatch(1)
            engine.speak(
                sentence = TtsSentence(0, "Hello world.", ch0),
                voiceId = "Kore",
                rate = 1.5f,
                pitch = 1.0f,
                onFinished = { done2.countDown() },
                onError = { throw AssertionError("Unexpected error: $it") },
            )
            assertTrue(done2.await(5, TimeUnit.SECONDS))
            assertEquals(1, requests.size)
            assertEquals(2, played.size)

            // Primary 429 cascades automatically to Flash Lite.
            failPrimary = true
            val done3 = CountDownLatch(1)
            engine.speak(
                sentence = TtsSentence(1, "Second paragraph triggers cascade.", ch0),
                voiceId = "Kore",
                rate = 1.0f,
                pitch = 1.0f,
                onFinished = { done3.countDown() },
                onError = { throw AssertionError("Unexpected error: $it") },
            )
            assertTrue(done3.await(5, TimeUnit.SECONDS))
            assertEquals(3, requests.size)
            assertTrue(requests[1].url.contains(TtsCloudConfig.DEFAULT_GEMINI_MODEL))
            assertTrue(requests[2].url.contains(TtsCloudConfig.FALLBACK_GEMINI_MODEL))
            assertTrue(notices.any { it?.contains(TtsCloudConfig.FALLBACK_GEMINI_MODEL) == true })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun geminiTtsEngineInvokesQuotaExhaustedCallbackWhenAllModels429() {
        val transport =
            object : CloudTtsHttpTransport {
                override fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    jsonBody: String,
                    connectTimeoutMs: Int,
                    readTimeoutMs: Int,
                ): CloudHttpResponse =
                    CloudHttpResponse(429, "application/json", """{"error":{"message":"Quota exceeded"}}""".toByteArray())
            }
        val fallbackTriggered = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val engine =
                GeminiTtsEngine(
                    audioCache = CloudTtsAudioCache(tempFolder.newFolder("gemini_429")),
                    httpTransport = transport,
                    pcmPlayer = RecordingPcmPlayer(mutableListOf()),
                    scope = scope,
                    onQuotaExhausted = {
                        fallbackTriggered.set(true)
                        latch.countDown()
                        true
                    },
                )
            engine.updateConfig(
                TtsCloudConfig(
                    geminiApiKey = "test-key",
                    geminiAutoFallbackModel = true,
                    geminiAutoFallbackOffline = true,
                ),
            )
            engine.speak(
                sentence = TtsSentence(0, "Quota test.", LocatorData(href = "ch0.xhtml", type = "application/xhtml+xml")),
                voiceId = "Kore",
                rate = 1.0f,
                pitch = 1.0f,
                onFinished = {},
                onError = {},
            )
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertTrue(fallbackTriggered.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun openAiCompatibleEngineSupportsAuthFreeLocalServerAndWavRetry() {
        val requests = mutableListOf<RecordedRequest>()
        val wavBytes = buildWav16(sampleRate = 24_000, channels = 1, samples = shortArrayOf(12_000, -12_000))
        val transport =
            object : CloudTtsHttpTransport {
                override fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    jsonBody: String,
                    connectTimeoutMs: Int,
                    readTimeoutMs: Int,
                ): CloudHttpResponse {
                    requests += RecordedRequest(url, headers, jsonBody)
                    return if (jsonBody.contains("\"pcm\"")) {
                        CloudHttpResponse(400, "application/json", """{"error":"pcm not supported"}""".toByteArray())
                    } else {
                        CloudHttpResponse(200, "audio/wav", wavBytes)
                    }
                }
            }
        val played = mutableListOf<SynthesizedAudio>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val engine =
                OpenAiCompatibleTtsEngine(
                    audioCache = CloudTtsAudioCache(tempFolder.newFolder("openai_cache")),
                    httpTransport = transport,
                    pcmPlayer = RecordingPcmPlayer(played),
                    scope = scope,
                )
            val localBase = "http://" + "localhost:8880"
            engine.updateConfig(
                TtsCloudConfig(
                    openAiBaseUrl = localBase,
                    openAiApiKey = "",
                    openAiModel = "kokoro",
                    openAiCustomVoice = "af_heart",
                ),
            )
            assertTrue(engine.isReady())

            val done = CountDownLatch(1)
            engine.speak(
                sentence = TtsSentence(0, "Testing local OpenAI bridge.", LocatorData(href = "ch0.xhtml", type = "application/xhtml+xml")),
                voiceId = "af_heart",
                rate = 1.0f,
                pitch = 1.0f,
                onFinished = { done.countDown() },
                onError = { throw AssertionError("Unexpected error: $it") },
            )
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(2, requests.size)
            assertTrue(requests[0].url.endsWith("/v1/audio/speech"))
            assertFalse(requests[0].headers.containsKey("Authorization"))
            assertTrue(requests[0].jsonBody.contains("\"af_heart\""))
            assertTrue(requests[1].jsonBody.contains("\"wav\""))
            assertEquals(1, played.size)
        } finally {
            scope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun controllerBatchesMultipleSentencesInSameChapterForCloudEngine() =
        runTest {
            val speakCalls = AtomicInteger(0)
            val spokenTexts = mutableListOf<String>()

            val fakeCloudEngine =
                object : SpeechSynthesisEngine {
                    override val engineType: TtsEngineType = TtsEngineType.GEMINI_TTS

                    override fun isReady(): Boolean = true

                    override fun availableVoices(): List<TtsVoice> =
                        listOf(TtsVoice(id = "Kore", name = "Kore", locale = "en-US", engine = TtsEngineType.GEMINI_TTS))

                    override fun maxBatchChars(): Int = 1800

                    override fun speak(
                        sentence: TtsSentence,
                        voiceId: String?,
                        rate: Float,
                        pitch: Float,
                        onFinished: () -> Unit,
                        onError: (String) -> Unit,
                    ) {
                        speakCalls.incrementAndGet()
                        spokenTexts += sentence.text
                        onFinished()
                    }

                    override fun stop() = Unit

                    override fun release() = Unit
                }

            val fakeLocalEngine =
                object : SpeechSynthesisEngine {
                    override val engineType: TtsEngineType = TtsEngineType.ANDROID_TTS

                    override fun isReady(): Boolean = true

                    override fun availableVoices(): List<TtsVoice> = emptyList()

                    override fun speak(
                        sentence: TtsSentence,
                        voiceId: String?,
                        rate: Float,
                        pitch: Float,
                        onFinished: () -> Unit,
                        onError: (String) -> Unit,
                    ) = onFinished()

                    override fun stop() = Unit

                    override fun release() = Unit
                }

            val controller =
                ReaderTtsController(
                    androidEngine = fakeLocalEngine,
                    offlineEngine = fakeLocalEngine,
                    geminiEngine = fakeCloudEngine,
                    scope = this,
                )
            val ch0 = LocatorData(href = "ch0.xhtml", type = "application/xhtml+xml")
            val ch1 = LocatorData(href = "ch1.xhtml", type = "application/xhtml+xml")
            try {
                controller.setEngine(TtsEngineType.GEMINI_TTS)
                controller.loadSentences(
                    bookId = BookId("test-book"),
                    sentences =
                        listOf(
                            TtsSentence(index = 0, text = "First sentence.", locator = ch0),
                            TtsSentence(index = 1, text = "Second sentence.", locator = ch0),
                            TtsSentence(index = 2, text = "Next chapter sentence.", locator = ch1),
                        ),
                    startIndex = 0,
                )
                controller.play()
                runCurrent()
                // Sentences 0 & 1 batched together; sentence 2 is in chapter 1 so sent as second batch.
                assertEquals(2, speakCalls.get())
                assertTrue(spokenTexts[0].contains("First sentence."))
                assertTrue(spokenTexts[0].contains("Second sentence."))
                assertEquals("Next chapter sentence.", spokenTexts[1])
            } finally {
                controller.stop()
            }
        }

    private data class RecordedRequest(
        val url: String,
        val headers: Map<String, String>,
        val jsonBody: String,
    )

    private class RecordingPcmPlayer(
        private val played: MutableList<SynthesizedAudio>,
    ) : PcmAudioPlayer {
        override fun play(
            audio: SynthesizedAudio,
            isCancelled: () -> Boolean,
        ) {
            if (!isCancelled()) {
                played += audio
            }
        }

        override fun play(
            audio: SynthesizedAudio,
            speed: Float,
            isCancelled: () -> Boolean,
        ) {
            if (!isCancelled()) {
                played += audio
            }
        }

        override fun stop() = Unit
    }

    private fun pcm16Bytes(samples: ShortArray): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) buf.putShort(s)
        return buf.array()
    }

    private fun buildWav16(
        sampleRate: Int,
        channels: Int,
        samples: ShortArray,
    ): ByteArray {
        val dataBytes = pcm16Bytes(samples)
        val byteRate = sampleRate * channels * 2
        val blockAlign = channels * 2
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(intLe(36 + dataBytes.size))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        out.write(intLe(16))
        out.write(shortLe(1))
        out.write(shortLe(channels))
        out.write(intLe(sampleRate))
        out.write(intLe(byteRate))
        out.write(shortLe(blockAlign))
        out.write(shortLe(16))
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(intLe(dataBytes.size))
        out.write(dataBytes)
        return out.toByteArray()
    }

    private fun intLe(v: Int): ByteArray =
        ByteBuffer
            .allocate(4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(v)
            .array()

    private fun shortLe(v: Int): ByteArray =
        ByteBuffer
            .allocate(2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort(v.toShort())
            .array()
}
