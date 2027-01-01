package com.linleon.reader.feature.reader.pageturn

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.util.Log
import com.linleon.reader.feature.reader.R
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Hybrid [SoundPool] + procedural [AudioTrack] SFX player for tactile page turns.
 *
 * Uses real CC0 Foley clips for paper turning ([R.raw.sfx_page_turn]), deeper paper tearing
 * ([R.raw.sfx_paper_tear]), and sand-garden bubbling ([R.raw.sfx_sand_bubbles]), while keeping
 * procedural synthesis for thermal burn-through crackle, ink wash, tear-strip drag micro-ticks,
 * and paper-board stacking settle. Forward ([PageTurnDirection.NEXT]) and backward
 * ([PageTurnDirection.PREVIOUS]) turns use distinct pitch/timbre contours and subtle stereo cues
 * so advancing feels crisp and returning feels warmer and more settled. All playback uses
 * [AudioAttributes.USAGE_MEDIA] scaled by the user's relative sound volume (50% of Media volume
 * by default).
 */
class PageSoundSynthesizer(
    context: Context? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val activeLock = Any()
    private var activeTrack: AudioTrack? = null
    private var activeTickTrack: AudioTrack? = null

    private val soundPool: SoundPool?
    private val loadedSoundIds = ConcurrentHashMap.newKeySet<Int>()
    private val pageTurnClipId: Int
    private val paperTearClipId: Int
    private val sandBubblesClipId: Int

    @Volatile
    private var lastTickPlayMs: Long = 0L

    init {
        if (context != null) {
            val pool =
                runCatching {
                    SoundPool
                        .Builder()
                        .setMaxStreams(MAX_SOUND_POOL_STREAMS)
                        .setAudioAttributes(
                            AudioAttributes
                                .Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        ).build()
                }.onFailure { err ->
                    Log.w(TAG, "Failed to initialize SoundPool; falling back to procedural SFX", err)
                }.getOrNull()
            soundPool = pool
            if (pool != null) {
                pool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        loadedSoundIds.add(sampleId)
                    }
                }
                pageTurnClipId = runCatching { pool.load(context, R.raw.sfx_page_turn, 1) }.getOrDefault(0)
                paperTearClipId = runCatching { pool.load(context, R.raw.sfx_paper_tear, 1) }.getOrDefault(0)
                sandBubblesClipId = runCatching { pool.load(context, R.raw.sfx_sand_bubbles, 1) }.getOrDefault(0)
            } else {
                pageTurnClipId = 0
                paperTearClipId = 0
                sandBubblesClipId = 0
            }
        } else {
            soundPool = null
            pageTurnClipId = 0
            paperTearClipId = 0
            sandBubblesClipId = 0
        }
    }

    fun play(
        style: PageTurnStyle,
        direction: PageTurnDirection = PageTurnDirection.NEXT,
        volume: Float = ReaderSettings.DEFAULT_PAGE_TURN_SOUND_VOLUME,
    ) {
        if (!style.isProcedural) return
        val clampedVolume = clampVolume(volume)
        if (clampedVolume <= 0f) return
        if (tryPlayClip(style, direction, clampedVolume)) return
        scope.launch {
            val pcm = synthesizePcm(style, direction = direction)
            playPcm(pcm, volume = clampedVolume, isTick = false)
        }
    }

    /** Plays a short perforated paper-fiber micro-rip while the user drags a tear strip. */
    fun playTearTick(
        progress: Float,
        volume: Float = ReaderSettings.DEFAULT_PAGE_TURN_SOUND_VOLUME,
    ) {
        val clampedVolume = clampVolume(volume)
        if (clampedVolume <= 0f) return
        val now = System.currentTimeMillis()
        if (now - lastTickPlayMs < TEAR_TICK_MIN_INTERVAL_MS) return
        lastTickPlayMs = now
        scope.launch {
            val pcm = synthesizeTearTickPcm(progress)
            playPcm(pcm, volume = clampedVolume, isTick = true)
        }
    }

    fun release() {
        scope.cancel()
        synchronized(activeLock) {
            releaseTrackLocked()
            releaseTickTrackLocked()
        }
        loadedSoundIds.clear()
        runCatching { soundPool?.release() }
    }

    private fun tryPlayClip(
        style: PageTurnStyle,
        direction: PageTurnDirection,
        volume: Float,
    ): Boolean {
        val pool = soundPool ?: return false
        val clipId =
            when (style) {
                PageTurnStyle.PHYSICAL_CURL, PageTurnStyle.RIDGE_PUSH, PageTurnStyle.PALM_PUSH ->
                    pageTurnClipId
                PageTurnStyle.TEAR_STRIP ->
                    if (direction == PageTurnDirection.NEXT) {
                        paperTearClipId
                    } else {
                        return false
                    }
                PageTurnStyle.SAND_GARDEN ->
                    sandBubblesClipId
                PageTurnStyle.BURN_THROUGH, PageTurnStyle.FLUID_INK_WASH, PageTurnStyle.SLIDE, PageTurnStyle.NONE ->
                    return false
            }
        if (clipId == 0 || clipId !in loadedSoundIds) return false
        val spec = computeClipPlaybackSpec(style, direction, volume, jitterUnit = Random.nextFloat())
        val streamId =
            runCatching {
                pool.play(clipId, spec.leftVolume, spec.rightVolume, 1, 0, spec.rate)
            }.getOrDefault(0)
        return streamId != 0
    }

    private fun playPcm(
        pcm: ShortArray,
        volume: Float,
        isTick: Boolean = false,
    ) {
        if (pcm.isEmpty()) return
        val minBuf =
            AudioTrack
                .getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(0)
        val minSamples = (minBuf + 1) / 2
        val payload = if (pcm.size < minSamples) pcm.copyOf(minSamples) else pcm
        val bufferSize = payload.size * 2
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

            // MODE_STATIC tracks start in STATE_NO_STATIC_DATA (2) and transition to
            // STATE_INITIALIZED (1) only after write() loads the PCM buffer.
            if (!isStaticTrackReadyForWrite(track.state)) {
                Log.w(TAG, "AudioTrack failed to initialize (state=${track.state}, bytes=$bufferSize)")
                track.release()
                return
            }

            val written = track.write(payload, 0, payload.size)
            if (written <= 0 || track.state != AudioTrack.STATE_INITIALIZED) {
                Log.w(
                    TAG,
                    "AudioTrack.write failed (written=$written, state=${track.state}, samples=${payload.size})",
                )
                track.release()
                return
            }
            val scaledGain = if (isTick) volume * TEAR_TICK_VOLUME_SCALE else volume
            track.setVolume(AudioTrack.getMaxVolume() * scaledGain)
            synchronized(activeLock) {
                if (isTick) {
                    releaseTickTrackLocked()
                    activeTickTrack = track
                } else {
                    releaseTrackLocked()
                    activeTrack = track
                }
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

    private fun releaseTickTrackLocked() {
        activeTickTrack?.let { old ->
            runCatching {
                if (old.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    old.stop()
                }
                old.release()
            }
        }
        activeTickTrack = null
    }

    internal fun synthesizePcm(
        style: PageTurnStyle,
        seed: Long = System.nanoTime(),
        direction: PageTurnDirection = PageTurnDirection.NEXT,
    ): ShortArray {
        val rng = Random(seed)
        return when (style) {
            PageTurnStyle.PHYSICAL_CURL -> synthesizePaperSweep(rng, direction = direction)
            PageTurnStyle.RIDGE_PUSH, PageTurnStyle.PALM_PUSH -> synthesizeRidgeBuckleSnap(rng, direction = direction)
            PageTurnStyle.BURN_THROUGH -> synthesizeThermalCrackle(rng, direction = direction)
            PageTurnStyle.FLUID_INK_WASH, PageTurnStyle.SAND_GARDEN -> synthesizeInkWashSplash(rng, direction = direction)
            PageTurnStyle.TEAR_STRIP ->
                if (direction == PageTurnDirection.PREVIOUS) {
                    synthesizePaperBoardSettle(rng)
                } else {
                    synthesizePaperTear(rng)
                }
            PageTurnStyle.SLIDE, PageTurnStyle.NONE -> ShortArray(0)
        }
    }

    /**
     * Synthesizes a crisp 48ms perforated micro-rip grain for live drag scrubbing.
     */
    internal fun synthesizeTearTickPcm(
        progress: Float,
        seed: Long = System.nanoTime(),
    ): ShortArray {
        val rng = Random(seed)
        val count = (SAMPLE_RATE * 0.048f).toInt()
        val raw = FloatArray(count)
        val clamped = progress.coerceIn(0f, 1f)
        val lpAlpha = (0.24f + 0.16f * clamped).coerceIn(0.22f, 0.42f)
        var lp = 0f
        var hp = 0f
        var prevLp = 0f
        var grainEnv = 1f
        val bridge1 = (count * 0.18f).toInt()
        val bridge2 = (count * 0.56f).toInt()
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            if (i % 140 == 0) {
                grainEnv = 0.55f + rng.nextFloat() * 0.75f
            }
            val white = rng.nextFloat() * 2f - 1f
            lp += lpAlpha * (white - lp)
            hp = 0.78f * (hp + lp - prevLp)
            prevLp = lp
            val env = sin(t * PI).toFloat() * exp(-t * 1.4f)
            val snap1 = if (i >= bridge1) exp(-(i - bridge1) / 38f) * 0.85f else 0f
            val snap2 = if (i >= bridge2) exp(-(i - bridge2) / 34f) * 0.70f else 0f
            raw[i] = hp * (env * grainEnv + snap1 + snap2)
        }
        return normalizeToPcm16(raw, targetPeak = 0.76f, targetRms = 0.20f)
    }

    private fun synthesizePaperSweep(
        rng: Random,
        direction: PageTurnDirection,
    ): ShortArray {
        val isPrevious = direction == PageTurnDirection.PREVIOUS
        val durationSec = if (isPrevious) 0.29f else 0.25f
        val count = (SAMPLE_RATE * durationSec).toInt()
        val raw = FloatArray(count)
        var bodyLp = 0f
        var crispLp = 0f
        var crispHp = 0f
        var prevCrispLp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f
            // Forward turns rise in brightness as the sheet lifts; backward turns sweep warmer
            // and settle onto the stack with a soft low-mid landing cushion.
            val bodyAlpha =
                if (isPrevious) {
                    (0.14f - 0.08f * t).coerceIn(0.04f, 0.16f)
                } else {
                    (0.07f + 0.15f * t).coerceIn(0.06f, 0.26f)
                }
            bodyLp += bodyAlpha * (white - bodyLp)
            val liftEnv = sin(t * PI).toFloat() * exp(-t * if (isPrevious) 0.95f else 1.20f)

            val crispAlpha =
                if (isPrevious) {
                    (0.32f - 0.18f * t).coerceIn(0.10f, 0.36f)
                } else {
                    (0.20f + 0.28f * t).coerceIn(0.16f, 0.56f)
                }
            crispLp += crispAlpha * (white - crispLp)
            crispHp = 0.84f * (crispHp + crispLp - prevCrispLp)
            prevCrispLp = crispLp

            val settleDelta = t - 0.70f
            val settleEnv =
                if (settleDelta > 0f) {
                    sin((settleDelta / 0.30f).coerceAtMost(1f) * PI).toFloat() * if (isPrevious) 0.52f else 0.42f
                } else {
                    0f
                }
            val backCushion =
                if (isPrevious && t > 0.64f) {
                    val dt = t - 0.64f
                    exp(-dt * 18f) * sin(2.0 * PI * 145.0 * (i.toDouble() / SAMPLE_RATE)).toFloat() * 0.24f
                } else {
                    0f
                }
            val bodyMix = if (isPrevious) 0.78f else 0.62f
            val crispMix = if (isPrevious) 0.54f else 0.80f
            raw[i] = bodyLp * liftEnv * bodyMix + crispHp * (liftEnv * crispMix + settleEnv) + backCushion
        }
        return normalizeToPcm16(raw, targetPeak = if (isPrevious) 0.78f else 0.82f)
    }

    private fun synthesizeRidgeBuckleSnap(
        rng: Random,
        direction: PageTurnDirection,
    ): ShortArray {
        val isPrevious = direction == PageTurnDirection.PREVIOUS
        val count = (SAMPLE_RATE * if (isPrevious) 0.30f else 0.27f).toInt()
        val raw = FloatArray(count)
        var lp = 0f
        val lpAlpha = if (isPrevious) 0.11f else 0.18f
        val snapStart = if (isPrevious) 0.58f else 0.52f
        val snapFreqHz = if (isPrevious) 245.0 else 355.0
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f
            lp += lpAlpha * (white - lp)
            val frictionEnv = sin(t * PI).toFloat() * if (isPrevious) 0.48f else 0.44f
            val snapDelta = t - snapStart
            val snapEnv = if (snapDelta > 0f) exp(-snapDelta * if (isPrevious) 26f else 34f) * 0.85f else 0f
            val snapTone = sin(2.0 * PI * snapFreqHz * (i.toDouble() / SAMPLE_RATE)).toFloat()
            raw[i] = lp * frictionEnv + (lp * 0.6f + snapTone * 0.4f) * snapEnv
        }
        return normalizeToPcm16(raw, targetPeak = if (isPrevious) 0.76f else 0.80f)
    }

    private fun synthesizeThermalCrackle(
        rng: Random,
        direction: PageTurnDirection,
    ): ShortArray {
        val isPrevious = direction == PageTurnDirection.PREVIOUS
        val count = (SAMPLE_RATE * if (isPrevious) 0.48f else 0.44f).toInt()
        val raw = FloatArray(count)
        var rumble = 0f
        val rumbleAlpha = if (isPrevious) 0.022f else 0.036f
        val crackleProb = if (isPrevious) 0.005f else 0.0095f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat() * if (isPrevious) (1.05f - 0.35f * t) else (0.75f + 0.35f * t)
            val white = rng.nextFloat() * 2f - 1f
            rumble += rumbleAlpha * (white - rumble)
            // Forward burn crackles crisply; backward turn recedes into a warmer ash sweep.
            val crackle =
                if (rng.nextFloat() < crackleProb) {
                    (rng.nextFloat() * 2f - 1f) * if (isPrevious) 0.42f else 0.58f
                } else {
                    0f
                }
            raw[i] = (rumble * 0.68f + crackle) * env
        }
        return normalizeToPcm16(raw, targetPeak = if (isPrevious) 0.74f else 0.78f)
    }

    private fun synthesizeInkWashSplash(
        rng: Random,
        direction: PageTurnDirection,
    ): ShortArray {
        val isPrevious = direction == PageTurnDirection.PREVIOUS
        val count = (SAMPLE_RATE * if (isPrevious) 0.40f else 0.37f).toInt()
        val raw = FloatArray(count)
        var pink = 0f
        val pinkAlpha = if (isPrevious) 0.044f else 0.068f
        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val env = sin(t * PI).toFloat() * exp(-t * 1.1f)
            val white = rng.nextFloat() * 2f - 1f
            // Forward ink wash rises into a bright droplet; backward wash recedes downward.
            pink += pinkAlpha * (white - pink)
            val dropEnv = exp(-t * if (isPrevious) 24f else 28f) * 0.35f
            val dropFreq = if (isPrevious) 620.0 - 240.0 * t else 540.0 + 380.0 * t
            val drop = sin(2.0 * PI * dropFreq * (i.toDouble() / SAMPLE_RATE)).toFloat() * dropEnv
            raw[i] = pink * env * 0.7f + drop
        }
        return normalizeToPcm16(raw, targetPeak = if (isPrevious) 0.76f else 0.80f)
    }

    /**
     * Multi-layered perforated paper tear sound:
     * 1. Rapid cellulose perforation-bridge micro-snaps accelerating across the seam.
     * 2. Bright, rough fibrous paper-tear noise band (~1.6kHz-6.2kHz).
     * 3. Crisp final separation snap as the strip tears free from the far edge.
     * 4. Warm low-mid paper-sheet flutter tail as the two halves part and fall.
     */
    private fun synthesizePaperTear(rng: Random): ShortArray {
        val durationSec = 0.38f
        val count = (SAMPLE_RATE * durationSec).toInt()
        val raw = FloatArray(count)
        var tearLp = 0f
        var tearHp = 0f
        var prevTearLp = 0f
        var bodyLp = 0f
        var grainMod = 1f
        var nextBridgeSample = (SAMPLE_RATE * 0.008f).toInt()
        var bridgeImpulse = 0f
        val finalSnapSample = (count * 0.74f).toInt()

        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f

            // Organic cellulose fiber roughness (~200 Hz modulation).
            if (i % 210 == 0) {
                grainMod = 0.45f + rng.nextFloat() * 0.95f
            }

            // Accelerating perforated bridge snaps up to the final separation point.
            if (i >= nextBridgeSample && i < finalSnapSample) {
                bridgeImpulse = 0.75f + rng.nextFloat() * 0.55f
                val baseSpacing = (SAMPLE_RATE / (42f + 38f * t)).toInt()
                val jitter = (baseSpacing * (0.72f + rng.nextFloat() * 0.56f)).toInt()
                nextBridgeSample = i + jitter.coerceAtLeast(180)
            } else {
                bridgeImpulse *= 0.972f
            }

            // Bright fibrous tear bandpass that rises slightly in pitch as the rip zips.
            val tearAlpha = (0.30f + 0.28f * t).coerceIn(0.24f, 0.62f)
            tearLp += tearAlpha * (white - tearLp)
            tearHp = 0.79f * (tearHp + tearLp - prevTearLp)
            prevTearLp = tearLp

            // Main rip envelope peaks through the zip and cuts cleanly after separation.
            val ripEnv =
                if (t < 0.76f) {
                    val rise = (t / 0.06f).coerceIn(0f, 1f)
                    val sustain = 0.72f + 0.42f * sin((t / 0.76f) * PI).toFloat()
                    rise * sustain
                } else {
                    exp(-(t - 0.76f) * 26f) * 0.75f
                }

            // Crisp final separation pop right as the last bridge snaps free.
            val finalSnap =
                if (i >= finalSnapSample) {
                    val dtSnap = (i - finalSnapSample) / (SAMPLE_RATE * 0.012f)
                    exp(-dtSnap) * 1.15f
                } else {
                    0f
                }

            // Warm paper-body flutter as the two severed halves part and fall.
            bodyLp += 0.075f * (white - bodyLp)
            val flutterEnv =
                if (t > 0.62f) {
                    val ft = ((t - 0.62f) / 0.38f).coerceIn(0f, 1f)
                    sin(ft * PI).toFloat() * 0.60f
                } else {
                    sin(t * PI).toFloat() * 0.16f
                }
            val membrane = sin(2.0 * PI * (270.0 + 90.0 * t) * (i.toDouble() / SAMPLE_RATE)).toFloat()

            val fiberLayer = tearHp * (ripEnv * grainMod + bridgeImpulse * 0.85f + finalSnap)
            val bodyLayer = (bodyLp * 0.85f + membrane * 0.15f) * flutterEnv
            raw[i] = fiberLayer * 0.85f + bodyLayer * 0.55f
        }
        return normalizeToPcm16(raw, targetPeak = 0.86f, targetRms = 0.25f)
    }

    /**
     * Soft paper-board settle sound for placing the previous sheet back onto the stack:
     * 1. Gentle air glide as the stiff sheet moves over the page.
     * 2. Muted low-mid paper-on-paper landing thud as the board settles flush.
     * 3. Brief dry paper-fiber brush tail as the edges align.
     */
    private fun synthesizePaperBoardSettle(rng: Random): ShortArray {
        val durationSec = 0.24f
        val count = (SAMPLE_RATE * durationSec).toInt()
        val raw = FloatArray(count)
        var glideLp = 0f
        var thudLp = 0f
        var brushLp = 0f
        var brushHp = 0f
        var prevBrushLp = 0f
        val landT = 0.58f

        for (i in 0 until count) {
            val t = i.toFloat() / count.toFloat()
            val white = rng.nextFloat() * 2f - 1f

            // Soft air glide leading up to landing.
            glideLp += 0.065f * (white - glideLp)
            val glideEnv =
                if (t < landT + 0.12f) {
                    sin((t / (landT + 0.12f)).coerceIn(0f, 1f) * PI).toFloat() * 0.48f
                } else {
                    0f
                }

            // Warm low-mid paper-board thud right as the sheet lands flush.
            thudLp += 0.045f * (white - thudLp)
            val dtLand = t - landT
            val thudEnv = if (dtLand >= 0f) exp(-dtLand * 24f) else 0f
            val thudTone =
                sin(2.0 * PI * (155.0 - 45.0 * dtLand.coerceAtLeast(0f)) * (i.toDouble() / SAMPLE_RATE)).toFloat()
            val thudLayer = (thudLp * 0.72f + thudTone * 0.28f) * thudEnv * 1.15f

            // Brief dry paper-fiber brush as the sheet settles onto the stack.
            brushLp += 0.22f * (white - brushLp)
            brushHp = 0.80f * (brushHp + brushLp - prevBrushLp)
            prevBrushLp = brushLp
            val brushEnv =
                if (dtLand >= -0.04f) {
                    val bt = ((dtLand + 0.04f) / 0.36f).coerceIn(0f, 1f)
                    sin(bt * PI).toFloat() * exp(-bt * 2.2f) * 0.42f
                } else {
                    0f
                }

            raw[i] = glideLp * glideEnv + thudLayer + brushHp * brushEnv
        }
        return normalizeToPcm16(raw, targetPeak = 0.76f, targetRms = 0.21f)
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

    internal data class ClipPlaybackSpec(
        val rate: Float,
        val leftVolume: Float,
        val rightVolume: Float,
    )

    companion object {
        private const val TAG = "PageSoundSynth"
        internal const val SAMPLE_RATE = 44_100
        private const val TEAR_TICK_MIN_INTERVAL_MS = 52L
        private const val MAX_SOUND_POOL_STREAMS = 4
        private const val TEAR_TICK_VOLUME_SCALE = 0.72f
        private const val PREVIOUS_GAIN_SCALE = 0.92f
        private const val STEREO_SECONDARY_CHANNEL_GAIN = 0.86f

        internal fun clampVolume(volume: Float): Float =
            if (volume.isFinite()) volume.coerceIn(0f, 1f) else ReaderSettings.DEFAULT_PAGE_TURN_SOUND_VOLUME

        internal fun isStaticTrackReadyForWrite(state: Int): Boolean =
            state == AudioTrack.STATE_NO_STATIC_DATA || state == AudioTrack.STATE_INITIALIZED

        /**
         * Computes subtle directional pitch and stereo-pan parameters for SoundPool Foley clips:
         * - [PageTurnDirection.NEXT]: slightly crisper pitch (~1.03–1.08x) and subtle right-side lean.
         * - [PageTurnDirection.PREVIOUS]: slightly warmer/deeper pitch (~0.87–0.92x), slightly softer gain,
         *   and subtle left-side lean.
         */
        internal fun computeClipPlaybackSpec(
            style: PageTurnStyle,
            direction: PageTurnDirection,
            volume: Float,
            jitterUnit: Float,
        ): ClipPlaybackSpec {
            val jitter = jitterUnit.coerceIn(0f, 1f)
            val baseVolume = clampVolume(volume)
            val isPrevious = direction == PageTurnDirection.PREVIOUS
            val rate =
                when (style) {
                    PageTurnStyle.PHYSICAL_CURL, PageTurnStyle.RIDGE_PUSH, PageTurnStyle.PALM_PUSH ->
                        if (isPrevious) 0.87f + jitter * 0.05f else 1.02f + jitter * 0.05f
                    PageTurnStyle.TEAR_STRIP ->
                        0.98f + jitter * 0.04f
                    PageTurnStyle.SAND_GARDEN ->
                        if (isPrevious) 0.88f + jitter * 0.05f else 1.03f + jitter * 0.05f
                    PageTurnStyle.BURN_THROUGH, PageTurnStyle.FLUID_INK_WASH, PageTurnStyle.SLIDE, PageTurnStyle.NONE ->
                        1.0f
                }
            val effectiveVolume = if (isPrevious) baseVolume * PREVIOUS_GAIN_SCALE else baseVolume
            val leftVolume =
                if (isPrevious) effectiveVolume else effectiveVolume * STEREO_SECONDARY_CHANNEL_GAIN
            val rightVolume =
                if (isPrevious) effectiveVolume * STEREO_SECONDARY_CHANNEL_GAIN else effectiveVolume
            return ClipPlaybackSpec(
                rate = rate,
                leftVolume = leftVolume,
                rightVolume = rightVolume,
            )
        }
    }
}
