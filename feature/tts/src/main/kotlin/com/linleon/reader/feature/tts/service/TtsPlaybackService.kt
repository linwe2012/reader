package com.linleon.reader.feature.tts.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.linleon.reader.model.TtsController
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Process-local bridge connecting the singleton [TtsController] with [TtsPlaybackService]. */
object TtsServiceRegistry {
    @Volatile
    var activeController: TtsController? = null
        private set

    fun attach(controller: TtsController) {
        activeController = controller
    }
}

/**
 * Media3 [SimpleBasePlayer] forwarding lock-screen, notification, and Bluetooth
 * transport commands directly to [TtsController].
 */
@OptIn(UnstableApi::class)
internal class TtsMediaPlayer(
    looper: Looper,
    private val controllerProvider: () -> TtsController?,
) : SimpleBasePlayer(looper) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var latestState: TtsUiState =
        (controllerProvider()?.state as? kotlinx.coroutines.flow.StateFlow<TtsUiState>)?.value ?: TtsUiState()

    init {
        val controller = controllerProvider()
        if (controller != null) {
            scope.launch {
                controller.state.collect { uiState ->
                    latestState = uiState
                    invalidateState()
                }
            }
        }
    }

    override fun getState(): State {
        val ui = latestState
        val mediaPlaybackState =
            when (ui.playbackState) {
                TtsPlaybackState.PLAYING, TtsPlaybackState.PAUSED -> Player.STATE_READY
                TtsPlaybackState.BUFFERING -> Player.STATE_BUFFERING
                TtsPlaybackState.IDLE, TtsPlaybackState.ERROR -> Player.STATE_IDLE
            }
        val commands =
            Player.Commands
                .Builder()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_METADATA,
                ).build()

        val metadata =
            MediaMetadata
                .Builder()
                .setTitle(
                    ui.currentSentence
                        ?.locator
                        ?.title
                        ?.takeIf { it.isNotBlank() } ?: "Reader",
                ).setSubtitle(ui.currentSentence?.text.orEmpty())
                .build()

        val item =
            MediaItemData
                .Builder("tts_${ui.bookId?.value ?: "none"}")
                .setMediaItem(
                    MediaItem
                        .Builder()
                        .setMediaId("tts_${ui.bookId?.value ?: "none"}")
                        .setMediaMetadata(metadata)
                        .build(),
                ).setMediaMetadata(metadata)
                .build()

        return State
            .Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(ui.playbackState == TtsPlaybackState.PLAYING, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(mediaPlaybackState)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val controller = controllerProvider()
        if (playWhenReady) {
            controller?.play()
        } else {
            controller?.pause()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        controllerProvider()?.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        val controller = controllerProvider()
        if (seekCommand == Player.COMMAND_SEEK_TO_NEXT || seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
            controller?.skipNext()
        } else if (
            seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS ||
            seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        ) {
            controller?.skipPrevious()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        scope.cancel()
        return Futures.immediateVoidFuture()
    }
}

/**
 * Media3 MediaSessionService backing lock-screen, notification, and Bluetooth
 * play/pause/skip controls directly connected to [ReaderTtsController].
 */
class TtsPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = TtsMediaPlayer(Looper.getMainLooper()) { TtsServiceRegistry.activeController }
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        ensureForegroundNotification()
        return super.onStartCommand(intent, flags, startId)
    }

    private fun ensureForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                val channel =
                    NotificationChannel(
                        NOTIFICATION_CHANNEL_ID,
                        "Read aloud",
                        NotificationManager.IMPORTANCE_LOW,
                    )
                manager.createNotificationChannel(channel)
            }
        }
        val activeState = (TtsServiceRegistry.activeController?.state as? kotlinx.coroutines.flow.StateFlow<TtsUiState>)?.value
        val title =
            activeState
                ?.currentSentence
                ?.locator
                ?.title
                ?.takeIf { it.isNotBlank() }
                ?: "Reader"
        val notification =
            Notification
                .Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle(title)
                .setContentText("Reading aloud")
                .setOngoing(true)
                .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "reader_tts_playback"
        private const val NOTIFICATION_ID = 4107
    }
}
