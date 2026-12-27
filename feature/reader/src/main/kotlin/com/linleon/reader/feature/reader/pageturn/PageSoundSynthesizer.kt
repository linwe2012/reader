package com.linleon.reader.feature.reader.pageturn

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.linleon.reader.model.PageTurnStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural [AudioTrack] SFX synthesizer for tactile page turns (zero bundled audio assets).
 *
 * Synthesizes short PCM waveforms on [Dispatchers.Default] and plays them via [AudioTrack.MODE_STATIC].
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
        runCatching {
            val track =
                AudioTrack
                    .Builder()
                    .setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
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
                    .setBufferSizeInBytes(byteLen)
                    .build()

            track.write(pcm, 0, pcm.size)
            synchronized(activeLock) {
                releaseTrackLocked()
                activeTrack = track
            }
            track.play()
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

    private fun synthesizePcm(style: PageTurnStyle): ShortArray {
        val rng = Random(System.nanoTime())
        return when (style) {
            PageTurnStyle.PHYSICAL_CURL -> synthesizePaperSweep(rng, durationSec = 0.24f)
            PageTurnStyle.RIDGE_PUSH -> synthesizeRidgeBuckleSnap(rng)
            PageTurnStyle.BURN_THROUGH -> synthesizeThermalCrackle(rng)
            PageTurnStyle.FLUID_INK_WASH -> synthesizeInkWashSplash(rng)
            PageTurnStyle.SLIDE, PageTurnStyle.NONE -> ShortArray(0)
        }
    }

    private fun synthesizePaperSweep(
        rng: Random,
        durationSec: Float,
    ): ShortArray {
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        var lp = 0f
        var hp = 0f
        var prev = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat() * exp(-t * 1.4f)
            val white = rng.nextFloat() * 2f - 1f
            // Band-pass paper rustle sweep.
            val alphaLp = (0.14f + 0.28f * t).coerceIn(0.08f, 0.55f)
            lp += alphaLp * (white - lp)
            hp = 0.86f * (hp + lp - prev)
            prev = lp
            val sample = (hp * env * 0.34f).coerceIn(-1f, 1f)
            out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeRidgeBuckleSnap(rng: Random): ShortArray {
        val count = (SAMPLE_RATE * 0.28f).toInt()
        val out = ShortArray(count)
        var lp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f
            lp += 0.22f * (white - lp)
            // Soft friction followed by a crisp elastic snap transient near t = 0.55.
            val frictionEnv = sin(t * PI).toFloat() * 0.22f
            val snapDelta = (t - 0.55f)
            val snapEnv = if (snapDelta > 0f) exp(-snapDelta * 36f) * 0.42f else 0f
            val snapTone = sin(2.0 * PI * 320.0 * (i.toDouble() / SAMPLE_RATE)).toFloat()
            val sample = (lp * frictionEnv + (lp * 0.6f + snapTone * 0.4f) * snapEnv).coerceIn(-1f, 1f)
            out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeThermalCrackle(rng: Random): ShortArray {
        val count = (SAMPLE_RATE * 0.45f).toInt()
        val out = ShortArray(count)
        var rumble = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat()
            val white = rng.nextFloat() * 2f - 1f
            rumble += 0.045f * (white - rumble)
            // Sparse crisp ember crackle impulses.
            val crackle = if (rng.nextFloat() < 0.012f) (rng.nextFloat() * 2f - 1f) * 0.55f else 0f
            val sample = ((rumble * 0.38f + crackle) * env).coerceIn(-1f, 1f)
            out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeInkWashSplash(rng: Random): ShortArray {
        val count = (SAMPLE_RATE * 0.38f).toInt()
        val out = ShortArray(count)
        var pink = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat() * exp(-t * 1.1f)
            val white = rng.nextFloat() * 2f - 1f
            // Soft lowpass liquid swell + gentle drop plink at onset.
            pink += 0.09f * (white - pink)
            val dropEnv = exp(-t * 28f) * 0.25f
            val dropFreq = 520.0 + 380.0 * t
            val drop = sin(2.0 * PI * dropFreq * (i.toDouble() / SAMPLE_RATE)).toFloat() * dropEnv
            val sample = (pink * env * 0.35f + drop).coerceIn(-1f, 1f)
            out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    companion object {
        private const val SAMPLE_RATE = 22_050
    }
}
