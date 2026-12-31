package com.linleon.reader.feature.reader.gaze

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Downloads MediaPipe's lightweight `face_landmarker.task` (~3.7 MB) on demand the first time
 * the user enables Eye-Tracking Scroll, caching it in app-private storage so the APK stays lean.
 */
object GazeModelDownloader {
    private const val MODEL_URL =
        "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task"
    private const val MODEL_FILE_NAME = "face_landmarker.task"
    private const val MIN_VALID_BYTES = 500_000L

    private val client: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun modelFile(context: Context): File = File(File(context.filesDir, "models"), MODEL_FILE_NAME)

    fun isModelReady(context: Context): Boolean {
        val file = modelFile(context)
        return file.isFile && file.length() >= MIN_VALID_BYTES
    }

    suspend fun ensureModelDownloaded(
        context: Context,
        onProgress: (Float) -> Unit = {},
    ): Result<File> =
        withContext(Dispatchers.IO) {
            val target = modelFile(context)
            if (target.isFile && target.length() >= MIN_VALID_BYTES) {
                onProgress(1f)
                return@withContext Result.success(target)
            }
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "$MODEL_FILE_NAME.tmp")
                if (tmp.exists()) tmp.delete()
                val request = Request.Builder().url(MODEL_URL).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code} downloading face landmarker model")
                    }
                    val body = response.body ?: error("Empty response body downloading face landmarker model")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var copied = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                copied += read
                                if (total > 0L) {
                                    onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                                }
                            }
                            output.fd.sync()
                        }
                    }
                }
                if (tmp.length() < MIN_VALID_BYTES) {
                    tmp.delete()
                    error("Downloaded face landmarker model is unexpectedly small")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                onProgress(1f)
                target
            }
        }
}
