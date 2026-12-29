package com.linleon.reader.feature.reader.pageturn

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.linleon.reader.model.PageTurnStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Procedural [AudioTrack] SFX synthesizer for tactile page turns (zero bundled audio assets).
 *
 * Synthesizes short PCM waveforms on [Dispatchers.Default] and plays them via [AudioTrack.MODE_STATIC]
 * on the media stream so page-turn audio follows Media volume regardless of ringer/silent mode.
 */
class PageSoundSynthesizer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val activeLock = Any()
    private var activeTrack: AudioTrack? = null

    fun play(style: PageTurnStyle) {
        if (!style.isProcedural) return
        scope.launch {
            val pcm = synthesizePcm(style)
            playPcm(pcm)
        }
    }

    fun release() {
        scope.cancel()
        synchronized(activeLock) {
            releaseTrackLocked()
        }
    }

    private fun playPcm(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        val byteLen = pcm.size * 2
        val minBuf =
            AudioTrack
                .getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(0)
        val bufferSize = maxOf(byteLen, minBuf)
        runCatching {
            val track =
                AudioTrack
                    .Builder()
                    .setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    ).setAudioFormat(
                        AudioFormat
                            .Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    ).setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(bufferSize)
                    .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                Log.w(TAG, "AudioTrack failed to initialize (state=${track.state}, bytes=$byteLen)")
                track.release()
                return
            }

            val written = track.write(pcm, 0, pcm.size)
            if (written <= 0) {
                Log.w(TAG, "AudioTrack.write returned $written for ${pcm.size} samples")
                track.release()
                return
            }
            track.setVolume(AudioTrack.getMaxVolume())
            synchronized(activeLock) {
                releaseTrackLocked()
                activeTrack = track
            }
            track.play()
        }.onFailure { err ->
            Log.w(TAG, "Failed to play page turn SFX", err)
        }
    }

    private fun releaseTrackLocked() {
        activeTrack?.let { old ->
            runCatching {
                if (old.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    old.stop()
                }
                old.release()
            }
        }
        activeTrack = null
    }

    internal fun synthesizePcm(
        style: PageTurnStyle,
        seed: Long = System.nanoTime(),
    ): ShortArray {
        val rng = Random(seed)
        return when (style) {
            PageTurnStyle.PHYSICAL_CURL -> synthesizePaperSweep(rng, durationSec = 0.26f)
            PageTurnStyle.RIDGE_PUSH -> synthesizeRidgeBuckleSnap(rng)
            PageTurnStyle.BURN_THROUGH -> synthesizeThermalCrackle(rng)
            PageTurnStyle.FLUID_INK_WASH, PageTurnStyle.SAND_GARDEN -> synthesizeInkWashSplash(rng)
            PageTurnStyle.SLIDE, PageTurnStyle.NONE -> ShortArray(0)
        }
    }

    private fun synthesizePaperSweep(
        rng: Random,
        durationSec: Float,
    ): ShortArray {
        val count = (SAMPLE_RATE * durationSec).toInt()
        val raw = FloatArray(count)
        var bodyLp = 0f
        var crispLp = 0f
        var crispHp = 0f
        var prevCrispLp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f
            // Warm paper-body swoosh (main lift & sweep through air).
            val bodyAlpha = (0.06f + 0.14f * t).coerceIn(0.05f, 0.25f)
            bodyLp += bodyAlpha * (white - bodyLp)
            val liftEnv = sin(t * PI).toFloat() * exp(-t * 1.15f)
            // Crisp high-frequency paper fiber rustle + soft settle whisper near t = 0.78.
            val crispAlpha = (0.18f + 0.26f * t).coerceIn(0.12f, 0.55f)
            crispLp += crispAlpha * (white - crispLp)
            crispHp = 0.84f * (crispHp + crispLp - prevCrispLp)
            prevCrispLp = crispLp
            val settleDelta = t - 0.72f
            val settleEnv =
                if (settleDelta > 0f) {
                    sin((settleDelta / 0.28f).coerceAtMost(1f) * PI).toFloat() * 0.45f
                } else {
                    0f
                }
            raw[i] = bodyLp * liftEnv * 0.65f + crispHp * (liftEnv * 0.75f + settleEnv)
        }
        return normalizeToPcm16(raw, targetPeak = 0.82f)
    }

    private fun synthesizeRidgeBuckleSnap(rng: Random): ShortArray {
        val count = (SAMPLE_RATE * 0.28f).toInt()
        val raw = FloatArray(count)
        var lp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f
            lp += 0.16f * (white - lp)
            // Soft friction followed by a crisp elastic snap transient near t = 0.55.
            val frictionEnv = sin(t * PI).toFloat() * 0.45f
            val snapDelta = (t - 0.55f)
            val snapEnv = if (snapDelta > 0f) exp(-snapDelta * 32f) * 0.85f else 0f
            val snapTone = sin(2.0 * PI * 320.0 * (i.toDouble() / SAMPLE_RATE)).toFloat()
            raw[i] = lp * frictionEnv + (lp * 0.6f + snapTone * 0.4f) * snapEnv
        }
        return normalizeToPcm16(raw, targetPeak = 0.80f)
    }

    private fun synthesizeThermalCrackle(rng: Random): ShortArray {
        val count = (SAMPLE_RATE * 0.45f).toInt()
        val raw = FloatArray(count)
        var rumble = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat()
            val white = rng.nextFloat() * 2f - 1f
            rumble += 0.03f * (white - rumble)
            // Sparse crisp ember crackle impulses.
            val crackle = if (rng.nextFloat() < 0.008f) (rng.nextFloat() * 2f - 1f) * 0.55f else 0f
            raw[i] = (rumble * 0.65f + crackle) * env
        }
        return normalizeToPcm16(raw, targetPeak = 0.78f)
    }

    private fun synthesizeInkWashSplash(rng: Random): ShortArray {
        val count = (SAMPLE_RATE * 0.38f).toInt()
        val raw = FloatArray(count)
        var pink = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat() * exp(-t * 1.1f)
            val white = rng.nextFloat() * 2f - 1f
            // Soft lowpass liquid swell + gentle drop plink at onset.
            pink += 0.06f * (white - pink)
            val dropEnv = exp(-t * 28f) * 0.35f
            val dropFreq = 520.0 + 380.0 * t
            val drop = sin(2.0 * PI * dropFreq * (i.toDouble() / SAMPLE_RATE)).toFloat() * dropEnv
            raw[i] = pink * env * 0.7f + drop
        }
        return normalizeToPcm16(raw, targetPeak = 0.80f)
    }

    private fun normalizeToPcm16(
        raw: FloatArray,
        targetPeak: Float,
        targetRms: Float = 0.22f,
    ): ShortArray {
        var sumSq = 0.0
        for (s in raw) {
            sumSq += s.toDouble() * s.toDouble()
        }
        val rms = sqrt(sumSq / raw.size.coerceAtLeast(1)).toFloat()
        val gain = if (rms > 1e-5f) targetRms / rms else 0f
        val fadeSamples = (SAMPLE_RATE * 0.006f).toInt().coerceAtMost(raw.size / 4)
        val out = ShortArray(raw.size)
        for (i in raw.indices) {
            var edgeFade = 1f
            if (fadeSamples > 0) {
                if (i < fadeSamples) {
                    edgeFade = i.toFloat() / fadeSamples.toFloat()
                } else if (i >= raw.size - fadeSamples) {
                    edgeFade = (raw.size - 1 - i).toFloat() / fadeSamples.toFloat()
                }
            }
            val driven = raw[i] * gain
            val softLimited = tanh((driven / targetPeak).toDouble()).toFloat() * targetPeak
            val sample = (softLimited * edgeFade).coerceIn(-1f, 1f)
            out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    companion object {
        private const val TAG = "PageSoundSynth"
        internal const val SAMPLE_RATE = 44_100
    }
}
