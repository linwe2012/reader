package com.linleon.reader.feature.reader.ir

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Live playback state for publisher-supplied EPUB 3 SMIL Media Overlay narration. */
data class BookNarrationState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val currentIndex: Int = 0,
    val totalSegments: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentTextHref: String = "",
    val currentAnchorId: String = "",
    val errorMessage: String? = null,
)

/**
 * Lightweight, single-player controller for EPUB 3 Media Overlay narration (`.smil` + bundled audio).
 * Lazily extracts only the active chapter's audio file via [extractAudio] and releases [MediaPlayer]
 * cleanly on stop/close.
 */
class BookNarrationController(
    private val scope: CoroutineScope,
    private val syncPoints: List<NativeBookIrSession.Companion.IrMediaOverlaySyncPoint>,
    private val extractAudio: suspend (String) -> File?,
) {
    private val _state =
        MutableStateFlow(
            BookNarrationState(totalSegments = syncPoints.size),
        )
    val state: StateFlow<BookNarrationState> = _state

    private var player: MediaPlayer? = null
    private var currentAudioHref: String? = null
    private var tickerJob: Job? = null
    private var playJob: Job? = null
    private var currentIndex: Int = 0

    fun startOrToggle(
        chapterHref: String?,
        anchorId: String?,
    ) {
        val snap = _state.value
        if (!snap.isActive) {
            val targetIdx = resolveStartIndex(chapterHref, anchorId)
            playSegment(targetIdx)
            return
        }
        if (snap.isLoading) return
        val activePlayer = player
        if (activePlayer == null) {
            playSegment(currentIndex)
            return
        }
        runCatching {
            if (activePlayer.isPlaying) {
                activePlayer.pause()
                tickerJob?.cancel()
                _state.value = _state.value.copy(isPlaying = false)
            } else {
                activePlayer.start()
                _state.value = _state.value.copy(isPlaying = true, errorMessage = null)
                startTicker()
            }
        }.onFailure {
            playSegment(currentIndex)
        }
    }

    fun skip(delta: Int) {
        if (syncPoints.isEmpty()) return
        val next = (currentIndex + delta).coerceIn(0, syncPoints.lastIndex)
        playSegment(next)
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        tickerJob?.cancel()
        tickerJob = null
        releasePlayer()
        _state.value =
            BookNarrationState(
                totalSegments = syncPoints.size,
                currentIndex = currentIndex,
            )
    }

    private fun resolveStartIndex(
        chapterHref: String?,
        anchorId: String?,
    ): Int {
        if (syncPoints.isEmpty()) return 0
        val cleanHref = chapterHref?.trim()?.substringBefore('#').orEmpty()
        val cleanAnchor = anchorId?.trim()?.removePrefix("#").orEmpty()
        if (cleanHref.isNotEmpty() && cleanAnchor.isNotEmpty()) {
            val exact =
                syncPoints.indexOfFirst { pt ->
                    hrefsMatch(pt.textHref, cleanHref) && pt.anchorId == cleanAnchor
                }
            if (exact >= 0) return exact
        }
        if (cleanHref.isNotEmpty()) {
            val chStart = syncPoints.indexOfFirst { pt -> hrefsMatch(pt.textHref, cleanHref) }
            if (chStart >= 0) return chStart
        }
        return currentIndex.coerceIn(0, syncPoints.lastIndex)
    }

    private fun hrefsMatch(
        a: String,
        b: String,
    ): Boolean {
        if (a.equals(b, ignoreCase = true)) return true
        val normA = a.substringAfterLast('/')
        val normB = b.substringAfterLast('/')
        return normA.isNotEmpty() && normA.equals(normB, ignoreCase = true)
    }

    private fun playSegment(index: Int) {
        if (syncPoints.isEmpty()) return
        val clamped = index.coerceIn(0, syncPoints.lastIndex)
        currentIndex = clamped
        val pt = syncPoints[clamped]
        playJob?.cancel()
        tickerJob?.cancel()
        _state.value =
            _state.value.copy(
                isActive = true,
                isLoading = true,
                isPlaying = false,
                currentIndex = clamped,
                totalSegments = syncPoints.size,
                currentTextHref = pt.textHref,
                currentAnchorId = pt.anchorId,
                errorMessage = null,
            )

        val reusePlayer = player != null && currentAudioHref == pt.audioHref
        if (reusePlayer) {
            val activePlayer = player!!
            runCatching {
                activePlayer.seekTo(pt.clipBeginMs.toInt().coerceAtLeast(0))
                activePlayer.start()
                _state.value =
                    _state.value.copy(
                        isActive = true,
                        isPlaying = true,
                        isLoading = false,
                        positionMs = pt.clipBeginMs,
                        durationMs = activePlayer.duration.toLong().coerceAtLeast(pt.clipEndMs),
                    )
                startTicker()
            }.onFailure {
                loadAndPlayFile(clamped, pt)
            }
            return
        }

        loadAndPlayFile(clamped, pt)
    }

    private fun loadAndPlayFile(
        index: Int,
        pt: NativeBookIrSession.Companion.IrMediaOverlaySyncPoint,
    ) {
        playJob =
            scope.launch {
                val file =
                    withContext(Dispatchers.IO) {
                        extractAudio(pt.audioHref)
                    }
                if (file == null || !file.isFile) {
                    _state.value =
                        _state.value.copy(
                            isLoading = false,
                            isPlaying = false,
                            errorMessage = pt.audioHref,
                        )
                    return@launch
                }
                releasePlayer()
                val nextPlayer = MediaPlayer()
                val prepared =
                    runCatching {
                        nextPlayer.setDataSource(file.absolutePath)
                        nextPlayer.prepare()
                        nextPlayer.setOnCompletionListener {
                            advanceAfterCurrentSegment()
                        }
                        if (pt.clipBeginMs > 0L) {
                            nextPlayer.seekTo(pt.clipBeginMs.toInt())
                        }
                        nextPlayer.start()
                        true
                    }.getOrDefault(false)
                if (!prepared) {
                    runCatching { nextPlayer.release() }
                    _state.value =
                        _state.value.copy(
                            isLoading = false,
                            isPlaying = false,
                            errorMessage = pt.audioHref,
                        )
                    return@launch
                }
                player = nextPlayer
                currentAudioHref = pt.audioHref
                currentIndex = index
                _state.value =
                    _state.value.copy(
                        isActive = true,
                        isPlaying = true,
                        isLoading = false,
                        currentIndex = index,
                        positionMs = nextPlayer.currentPosition.toLong().coerceAtLeast(0L),
                        durationMs = nextPlayer.duration.toLong().coerceAtLeast(pt.clipEndMs),
                        currentTextHref = pt.textHref,
                        currentAnchorId = pt.anchorId,
                        errorMessage = null,
                    )
                startTicker()
            }
    }

    private fun advanceAfterCurrentSegment() {
        val curPt = syncPoints.getOrNull(currentIndex) ?: return
        val nextFileIdx =
            ((currentIndex + 1) until syncPoints.size).firstOrNull { idx ->
                syncPoints[idx].audioHref != curPt.audioHref
            }
        if (nextFileIdx != null) {
            playSegment(nextFileIdx)
        } else {
            stop()
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob =
            scope.launch {
                while (isActive) {
                    val activePlayer = player ?: break
                    val playing = runCatching { activePlayer.isPlaying }.getOrDefault(false)
                    if (!playing) break
                    val posMs = runCatching { activePlayer.currentPosition.toLong() }.getOrDefault(0L)
                    val durMs = runCatching { activePlayer.duration.toLong() }.getOrDefault(0L)
                    val audioHref = currentAudioHref.orEmpty()
                    // Keep currentIndex synced with the active SMIL segment inside the same audio file.
                    var idx = currentIndex
                    while (idx + 1 < syncPoints.size &&
                        syncPoints[idx + 1].audioHref == audioHref &&
                        syncPoints[idx].clipEndMs > syncPoints[idx].clipBeginMs &&
                        posMs >= syncPoints[idx].clipEndMs
                    ) {
                        idx++
                    }
                    if (idx != currentIndex) {
                        currentIndex = idx
                    }
                    val pt = syncPoints[currentIndex]
                    _state.value =
                        _state.value.copy(
                            currentIndex = currentIndex,
                            positionMs = posMs.coerceAtLeast(0L),
                            durationMs = durMs.coerceAtLeast(pt.clipEndMs),
                            currentTextHref = pt.textHref,
                            currentAnchorId = pt.anchorId,
                        )
                    delay(150L)
                }
            }
    }

    private fun releasePlayer() {
        val existing = player
        player = null
        currentAudioHref = null
        if (existing != null) {
            runCatching { existing.setOnCompletionListener(null) }
            runCatching { existing.stop() }
            runCatching { existing.release() }
        }
    }
}
