package com.linleon.reader.core.network.webdav

import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.opds.VerifiedDownloadResult
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.SourceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * OkHttp-backed WebDAV client for open-standard cloud storage servers
 * (Nextcloud, ownCloud, Synology, Koofr, Alist, pCloud WebDAV, Apache, nginx).
 */
class WebDavClientAdapter(
    private val httpClient: OkHttpClient = OkHttpClient(),
) {
    suspend fun browse(
        profile: SourceProfile,
        password: String?,
        pathOrUrl: String? = null,
    ): List<RemoteEntry> =
        withContext(Dispatchers.IO) {
            val targetUrl = resolveTargetUrl(profile, pathOrUrl, trailingSlash = true)
            val request =
                buildRequest(targetUrl, profile.username, password)
                    .method(HTTP_PROPFIND, PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                    .header("Depth", "1")
                    .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("WebDAV PROPFIND failed with HTTP ${response.code}")
                }
                parseMultiStatus(profile.id, targetUrl, response.body.string())
            }
        }

    suspend fun downloadFile(
        profile: SourceProfile,
        password: String?,
        remoteUrlOrPath: String,
        destinationFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): VerifiedDownloadResult =
        withContext(Dispatchers.IO) {
            val targetUrl = resolveTargetUrl(profile, remoteUrlOrPath, trailingSlash = false)
            val request = buildRequest(targetUrl, profile.username, password).get().build()
            destinationFile.parentFile?.mkdirs()
            val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("WebDAV download failed with HTTP ${response.code}")
                    }
                    streamVerified(
                        input = response.body.byteStream(),
                        contentLength = response.body.contentLength(),
                        partFile = partFile,
                        destinationFile = destinationFile,
                        onProgress = onProgress,
                    )
                }
            } catch (ex: IOException) {
                partFile.delete()
                throw ex
            }
        }

    private fun streamVerified(
        input: InputStream,
        contentLength: Long,
        partFile: File,
        destinationFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): VerifiedDownloadResult {
        var written = 0L
        val buffer = ByteArray(BUFFER_SIZE)
        input.use { stream ->
            FileOutputStream(partFile, false).use { output ->
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    written += read
                    onProgress(written, contentLength)
                }
                output.flush()
            }
        }
        if (contentLength >= 0L && written != contentLength) {
            throw IOException("WebDAV download truncated: expected $contentLength, got $written")
        }
        val sha256 = OpdsHttpClient.sha256File(partFile)
        if (destinationFile.exists()) {
            destinationFile.delete()
        }
        if (!partFile.renameTo(destinationFile)) {
            partFile.copyTo(destinationFile, overwrite = true)
            partFile.delete()
        }
        return VerifiedDownloadResult(
            finalFile = destinationFile,
            bytesWritten = written,
            sha256Hex = sha256,
            resumedFromBytes = 0L,
        )
    }

    private fun buildRequest(
        url: String,
        username: String,
        password: String?,
    ): Request.Builder {
        val builder = Request.Builder().url(url)
        if (username.isNotBlank() && !password.isNullOrEmpty()) {
            builder.header("Authorization", Credentials.basic(username, password))
        }
        return builder
    }

    companion object {
        private const val HTTP_PROPFIND = "PROPFIND"
        private const val BUFFER_SIZE = 32 * 1024
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val PROPFIND_BODY =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:getcontentlength/>
                <d:getcontenttype/>
                <d:resourcetype/>
              </d:prop>
            </d:propfind>
            """.trimIndent()

        fun parseMultiStatus(
            profileId: String,
            requestUrl: String,
            xml: String,
        ): List<RemoteEntry> = WebDavPropfindParser.parse(profileId, requestUrl, xml)

        fun resolveTargetUrl(
            profile: SourceProfile,
            pathOrUrl: String?,
            trailingSlash: Boolean,
        ): String = WebDavUrlResolver.resolveTargetUrl(profile, pathOrUrl, trailingSlash)

        fun displayTitleForPath(
            profile: SourceProfile,
            pathOrUrl: String?,
        ): String = WebDavUrlResolver.displayTitleForPath(profile, pathOrUrl)
    }
}
