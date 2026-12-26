package com.linleon.reader.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.smb.SmbClientAdapter
import com.linleon.reader.core.network.webdav.WebDavClientAdapter
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.SourceProfileRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

@EntryPoint
@InstallIn(SingletonComponent::class)
interface DownloadWorkerEntryPoint {
    fun bookRepository(): BookRepository

    fun profileRepository(): SourceProfileRepository

    fun opdsHttpClient(): OpdsHttpClient

    fun smbClientAdapter(): SmbClientAdapter

    fun webDavClientAdapter(): WebDavClientAdapter
}

/**
 * WorkManager worker executing resumable SMB/OPDS and WebDAV book downloads with live persisted progress,
 * foreground notification updates, retry semantics, and verified atomic promotion to local storage.
 */
class DownloadBookWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val rawBookId = inputData.getString(KEY_BOOK_ID) ?: return Result.failure()
        val profileId = inputData.getString(KEY_PROFILE_ID) ?: return Result.failure()
        val remotePath = inputData.getString(KEY_REMOTE_PATH) ?: return Result.failure()
        val formatName = inputData.getString(KEY_FORMAT) ?: BookFormat.EPUB.name
        val sourceTypeName = inputData.getString(KEY_SOURCE_TYPE) ?: BookSourceType.REMOTE_OPDS.name
        val title = inputData.getString(KEY_TITLE) ?: "Downloading book"
        val expectedSize = inputData.getLong(KEY_EXPECTED_SIZE, 0L)
        val expectedSha256 = inputData.getString(KEY_EXPECTED_SHA256)

        val bookId = BookId(rawBookId)
        val format = runCatching { BookFormat.valueOf(formatName) }.getOrDefault(BookFormat.EPUB)
        val sourceType = runCatching { BookSourceType.valueOf(sourceTypeName) }.getOrDefault(BookSourceType.REMOTE_OPDS)

        val entryPoint =
            EntryPointAccessors.fromApplication(
                applicationContext,
                DownloadWorkerEntryPoint::class.java,
            )
        val bookRepository = entryPoint.bookRepository()
        val profileRepository = entryPoint.profileRepository()

        val profile =
            profileRepository.getProfile(profileId)
                ?: return failDownload(bookRepository, bookId)
        val password = profileRepository.getDecryptedPassword(profileId)

        val downloadsDir = File(applicationContext.filesDir, DOWNLOADS_DIR).apply { mkdirs() }
        val destinationFile = File(downloadsDir, "${bookId.value}.${format.extension}")

        bookRepository.updateDownloadState(bookId, DownloadState.DOWNLOADING, 0f)
        runCatching { setForeground(createForegroundInfo(title, 0)) }

        var lastReportedPercent = -1
        val reportProgress: (Long, Long) -> Unit = { done, total ->
            val fraction = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
            val percent = (fraction * PROGRESS_MAX).roundToInt().coerceIn(0, PROGRESS_MAX)
            if (percent - lastReportedPercent >= PROGRESS_STEP_PERCENT || percent == PROGRESS_MAX) {
                lastReportedPercent = percent
                setProgressAsync(Data.Builder().putFloat(KEY_PROGRESS, fraction).build())
                runCatching { setForegroundAsync(createForegroundInfo(title, percent)) }
                runBlocking {
                    bookRepository.updateDownloadState(bookId, DownloadState.DOWNLOADING, fraction)
                }
            }
        }

        return try {
            val result =
                when (sourceType) {
                    BookSourceType.REMOTE_SMB ->
                        entryPoint.smbClientAdapter().downloadResumable(
                            profile = profile,
                            password = password,
                            remotePath = remotePath,
                            destinationFile = destinationFile,
                            expectedChecksumSha256 = expectedSha256,
                            onProgress = reportProgress,
                        )
                    BookSourceType.REMOTE_WEBDAV ->
                        entryPoint.webDavClientAdapter().downloadFile(
                            profile = profile,
                            password = password,
                            remoteUrlOrPath = remotePath,
                            destinationFile = destinationFile,
                            onProgress = reportProgress,
                        )
                    BookSourceType.REMOTE_OPDS,
                    BookSourceType.LOCAL_SAF,
                    BookSourceType.LOCAL_DOWNLOADED,
                    ->
                        entryPoint.opdsHttpClient().downloadResumable(
                            url = remotePath,
                            destinationFile = destinationFile,
                            username = profile.username,
                            password = password,
                            expectedSizeBytes = expectedSize,
                            expectedChecksumSha256 = expectedSha256,
                            onProgress = reportProgress,
                        )
                }

            bookRepository.updateDownloadState(
                bookId = bookId,
                state = DownloadState.LOCAL,
                progress = 1f,
                localFilePath = result.finalFile.absolutePath,
                fileSizeBytes = result.bytesWritten,
                checksumSha256 = result.sha256Hex,
            )
            Result.success()
        } catch (_: IOException) {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                bookRepository.updateDownloadState(bookId, DownloadState.QUEUED, 0f)
                Result.retry()
            } else {
                failDownload(bookRepository, bookId)
            }
        } catch (_: Exception) {
            failDownload(bookRepository, bookId)
        }
    }

    private suspend fun failDownload(
        bookRepository: BookRepository,
        bookId: BookId,
    ): Result {
        bookRepository.updateDownloadState(bookId, DownloadState.FAILED, 0f)
        return Result.failure()
    }

    private fun createForegroundInfo(
        title: String,
        progressPercent: Int,
    ): ForegroundInfo {
        ensureNotificationChannel()
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText("Downloading book ($progressPercent%)")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setProgress(PROGRESS_MAX, progressPercent.coerceIn(0, PROGRESS_MAX), progressPercent == 0)
                .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    "Book downloads",
                    NotificationManager.IMPORTANCE_LOW,
                )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_BOOK_ID = "book_id"
        const val KEY_PROFILE_ID = "profile_id"
        const val KEY_REMOTE_PATH = "remote_path"
        const val KEY_FORMAT = "format"
        const val KEY_SOURCE_TYPE = "source_type"
        const val KEY_TITLE = "title"
        const val KEY_EXPECTED_SIZE = "expected_size"
        const val KEY_EXPECTED_SHA256 = "expected_sha256"
        const val KEY_PROGRESS = "progress"

        private const val DOWNLOADS_DIR = "downloads"
        private const val CHANNEL_ID = "reader_downloads"
        private const val NOTIFICATION_ID = 4101
        private const val PROGRESS_MAX = 100
        private const val PROGRESS_STEP_PERCENT = 5
        private const val MAX_RETRY_ATTEMPTS = 3

        fun uniqueWorkName(bookId: BookId): String = "download_book_${bookId.value}"
    }
}

/** WorkManager implementation of BookDownloadManager supporting enqueue, pause, resume, and cancel. */
class WorkManagerBookDownloadManager(
    private val context: Context,
    private val bookRepository: BookRepository,
) : BookDownloadManager {
    private val workManager by lazy { WorkManager.getInstance(context) }

    override suspend fun enqueueDownload(request: DownloadRequest) {
        bookRepository.updateDownloadState(request.bookId, DownloadState.QUEUED, 0f)
        val input =
            Data
                .Builder()
                .putString(DownloadBookWorker.KEY_BOOK_ID, request.bookId.value)
                .putString(DownloadBookWorker.KEY_PROFILE_ID, request.profileId)
                .putString(DownloadBookWorker.KEY_REMOTE_PATH, request.remotePathOrUrl)
                .putString(DownloadBookWorker.KEY_FORMAT, request.format.name)
                .putString(DownloadBookWorker.KEY_SOURCE_TYPE, request.sourceType.name)
                .putString(DownloadBookWorker.KEY_TITLE, request.title)
                .putLong(DownloadBookWorker.KEY_EXPECTED_SIZE, request.expectedSizeBytes)
                .apply {
                    request.expectedChecksumSha256?.let { putString(DownloadBookWorker.KEY_EXPECTED_SHA256, it) }
                }.build()

        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

        val workRequest =
            OneTimeWorkRequestBuilder<DownloadBookWorker>()
                .setInputData(input)
                .setConstraints(constraints)
                .build()

        workManager.enqueueUniqueWork(
            DownloadBookWorker.uniqueWorkName(request.bookId),
            ExistingWorkPolicy.KEEP,
            workRequest,
        )
    }

    override suspend fun pauseDownload(bookId: BookId) {
        workManager.cancelUniqueWork(DownloadBookWorker.uniqueWorkName(bookId))
        bookRepository.updateDownloadState(bookId, DownloadState.REMOTE_ONLY, 0f)
    }

    override suspend fun resumeDownload(bookId: BookId) {
        val book = bookRepository.getBook(bookId) ?: return
        val profileId = book.sourceProfileId ?: return
        val remotePath = book.remotePath ?: book.sourceUri
        enqueueDownload(
            DownloadRequest(
                bookId = book.id,
                profileId = profileId,
                sourceType = book.sourceType,
                remotePathOrUrl = remotePath,
                format = book.format,
                title = book.effectiveTitle,
                author = book.effectiveAuthor,
                expectedSizeBytes = book.fileSizeBytes,
                expectedChecksumSha256 = book.checksumSha256,
            ),
        )
    }

    override suspend fun cancelDownload(bookId: BookId) {
        workManager.cancelUniqueWork(DownloadBookWorker.uniqueWorkName(bookId))
        val downloadsDir = File(context.filesDir, "downloads")
        for (format in BookFormat.entries) {
            File(downloadsDir, "${bookId.value}.${format.extension}.part").delete()
            File(downloadsDir, "${bookId.value}.${format.extension}.part.meta").delete()
        }
        bookRepository.updateDownloadState(bookId, DownloadState.REMOTE_ONLY, 0f)
    }
}
