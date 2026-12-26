package com.linleon.reader.core.network.opds

import com.linleon.reader.model.RemoteCatalogPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Result of a resumable, verified HTTP download. */
data class VerifiedDownloadResult(
    val finalFile: File,
    val bytesWritten: Long,
    val sha256Hex: String,
    val resumedFromBytes: Long,
)

private data class HttpPartMeta(
    val url: String,
    val etag: String?,
    val lastModified: String?,
    val totalBytes: Long,
) {
    fun toJson(): String =
        JSONObject()
            .put("url", url)
            .put("etag", etag ?: JSONObject.NULL)
            .put("lastModified", lastModified ?: JSONObject.NULL)
            .put("totalBytes", totalBytes)
            .toString()

    companion object {
        fun read(file: File): HttpPartMeta? =
            runCatching {
                if (!file.exists()) return null
                val obj = JSONObject(file.readText())
                HttpPartMeta(
                    url = obj.getString("url"),
                    etag = obj.optString("etag").takeIf { it.isNotBlank() && !obj.isNull("etag") },
                    lastModified = obj.optString("lastModified").takeIf { it.isNotBlank() && !obj.isNull("lastModified") },
                    totalBytes = obj.optLong("totalBytes", -1L),
                )
            }.getOrNull()
    }
}

/** OkHttp client for OPDS 1.2/2.0 catalogs, Calibre search, and resumable verified downloads. */
class OpdsHttpClient(
    private val httpClient: OkHttpClient = OkHttpClient(),
) {
    suspend fun fetchCatalog(
        profileId: String,
        url: String,
        username: String = "",
        password: String? = null,
    ): RemoteCatalogPage =
        withContext(Dispatchers.IO) {
            throttleHost(url)
            val request = buildRequest(url, username, password, accept = CATALOG_ACCEPT_HEADER).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Catalog request failed with HTTP ${response.code}")
                }
                val body = response.body.string()
                val contentType = response.header("Content-Type")
                OpdsParser.parse(profileId, url, body, contentType)
            }
        }

    suspend fun searchCatalog(
        profileId: String,
        rootUrl: String,
        query: String,
        username: String = "",
        password: String? = null,
    ): RemoteCatalogPage {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val rootPage = fetchCatalog(profileId, rootUrl, username, password)
        val searchUrl =
            when {
                rootPage.searchUrlTemplate?.contains("{searchTerms}") == true ->
                    rootPage.searchUrlTemplate!!.replace("{searchTerms}", encoded)
                rootPage.searchUrlTemplate != null ->
                    "${rootPage.searchUrlTemplate}?query=$encoded"
                rootUrl.contains("?") -> "$rootUrl&query=$encoded"
                else -> "$rootUrl/search/$encoded"
            }
        return fetchCatalog(profileId, searchUrl, username, password)
    }

    /**
     * Downloads a remote file to a `.part` staging file with validator-checked HTTP Range resume
     * (`If-Range` / `ETag` / `Last-Modified` / `Content-Range`), verifies expected size and optional
     * SHA-256 checksum, and atomically promotes it to [destinationFile].
     */
    suspend fun downloadResumable(
        url: String,
        destinationFile: File,
        username: String = "",
        password: String? = null,
        expectedSizeBytes: Long = 0L,
        expectedChecksumSha256: String? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): VerifiedDownloadResult =
        downloadInternal(
            url = url,
            destinationFile = destinationFile,
            username = username,
            password = password,
            expectedSizeBytes = expectedSizeBytes,
            expectedChecksumSha256 = expectedChecksumSha256,
            onProgress = onProgress,
            allowRestart = true,
        )

    private suspend fun downloadInternal(
        url: String,
        destinationFile: File,
        username: String,
        password: String?,
        expectedSizeBytes: Long,
        expectedChecksumSha256: String?,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        allowRestart: Boolean,
    ): VerifiedDownloadResult =
        withContext(Dispatchers.IO) {
            destinationFile.parentFile?.mkdirs()
            val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
            val metaFile = File(destinationFile.parentFile, "${destinationFile.name}.part.meta")

            val savedMeta = HttpPartMeta.read(metaFile)
            val existingBytes =
                if (partFile.exists() && partFile.length() > 0L && savedMeta != null && savedMeta.url == url) {
                    partFile.length()
                } else {
                    clearStaging(partFile, metaFile)
                    0L
                }

            val reqBuilder = buildRequest(url, username, password)
            if (existingBytes > 0L && savedMeta != null) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
                val validator = savedMeta.etag ?: savedMeta.lastModified
                if (validator != null) {
                    reqBuilder.header("If-Range", validator)
                }
            }

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (response.code == HTTP_RANGE_NOT_SATISFIABLE && existingBytes > 0L && allowRestart) {
                    clearStaging(partFile, metaFile)
                    return@withContext downloadInternal(
                        url = url,
                        destinationFile = destinationFile,
                        username = username,
                        password = password,
                        expectedSizeBytes = expectedSizeBytes,
                        expectedChecksumSha256 = expectedChecksumSha256,
                        onProgress = onProgress,
                        allowRestart = false,
                    )
                }
                if (!response.isSuccessful) {
                    throw IOException("Download failed with HTTP ${response.code}")
                }

                val isPartial = response.code == HTTP_PARTIAL_CONTENT && existingBytes > 0L
                val parsedRange = if (isPartial) parseContentRange(response.header("Content-Range")) else null
                if (isPartial &&
                    !isResumeCompatible(
                        response = response,
                        savedMeta = savedMeta,
                        expectedStart = existingBytes,
                        expectedSizeBytes = expectedSizeBytes,
                        parsedRange = parsedRange,
                    )
                ) {
                    clearStaging(partFile, metaFile)
                    if (!allowRestart) {
                        throw IOException("Malformed or incompatible HTTP 206 resume response")
                    }
                    return@withContext downloadInternal(
                        url = url,
                        destinationFile = destinationFile,
                        username = username,
                        password = password,
                        expectedSizeBytes = expectedSizeBytes,
                        expectedChecksumSha256 = expectedChecksumSha256,
                        onProgress = onProgress,
                        allowRestart = false,
                    )
                }

                val resumeOffset = if (isPartial) existingBytes else 0L
                if (!isPartial) {
                    clearStaging(partFile, metaFile)
                }

                val contentLength = response.body.contentLength()
                val rangeTotal = parsedRange?.total ?: -1L
                val totalBytes =
                    when {
                        rangeTotal > 0L -> rangeTotal
                        contentLength > 0L -> resumeOffset + contentLength
                        expectedSizeBytes > 0L -> expectedSizeBytes
                        else -> -1L
                    }

                val currentMeta =
                    HttpPartMeta(
                        url = url,
                        etag = response.header("ETag") ?: savedMeta?.etag,
                        lastModified = response.header("Last-Modified") ?: savedMeta?.lastModified,
                        totalBytes = totalBytes,
                    )
                metaFile.writeText(currentMeta.toJson())

                var written = resumeOffset
                var receivedThisResponse = 0L
                val buffer = ByteArray(BUFFER_SIZE)
                response.body.byteStream().use { input ->
                    FileOutputStream(partFile, isPartial).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            receivedThisResponse += read
                            onProgress(written, totalBytes)
                        }
                        output.flush()
                    }
                }

                if (isPartial && parsedRange != null) {
                    val expectedChunkBytes = parsedRange.end - parsedRange.start + 1L
                    if (receivedThisResponse != expectedChunkBytes) {
                        clearStaging(partFile, metaFile)
                        throw IOException(
                            "Partial download length mismatch: Content-Range expected $expectedChunkBytes bytes, got $receivedThisResponse",
                        )
                    }
                    if (parsedRange.total > 0L && partFile.length() != parsedRange.total) {
                        clearStaging(partFile, metaFile)
                        throw IOException(
                            "Resumed file size mismatch: Content-Range total ${parsedRange.total}, got ${partFile.length()}",
                        )
                    }
                } else if (contentLength >= 0L && receivedThisResponse != contentLength) {
                    clearStaging(partFile, metaFile)
                    throw IOException("Download truncated: Content-Length $contentLength, got $receivedThisResponse")
                }

                val actualSize = partFile.length()
                if (expectedSizeBytes > 0L && actualSize != expectedSizeBytes) {
                    clearStaging(partFile, metaFile)
                    throw IOException("Downloaded size mismatch: expected $expectedSizeBytes, got $actualSize")
                }

                val actualSha256 = sha256File(partFile)
                if (!expectedChecksumSha256.isNullOrBlank() &&
                    !actualSha256.equals(expectedChecksumSha256.trim(), ignoreCase = true)
                ) {
                    clearStaging(partFile, metaFile)
                    throw IOException("Downloaded checksum mismatch")
                }

                if (destinationFile.exists()) {
                    destinationFile.delete()
                }
                if (!partFile.renameTo(destinationFile)) {
                    partFile.copyTo(destinationFile, overwrite = true)
                    partFile.delete()
                }
                metaFile.delete()
                VerifiedDownloadResult(
                    finalFile = destinationFile,
                    bytesWritten = actualSize,
                    sha256Hex = actualSha256,
                    resumedFromBytes = resumeOffset,
                )
            }
        }

    private data class ContentRange(
        val start: Long,
        val end: Long,
        val total: Long,
    )

    private fun isResumeCompatible(
        response: Response,
        savedMeta: HttpPartMeta?,
        expectedStart: Long,
        expectedSizeBytes: Long,
        parsedRange: ContentRange?,
    ): Boolean {
        if (savedMeta == null || parsedRange == null) return false
        if (parsedRange.start != expectedStart || parsedRange.end < parsedRange.start) return false
        if (parsedRange.total > 0L && parsedRange.end >= parsedRange.total) return false
        if (savedMeta.totalBytes > 0L && parsedRange.total > 0L && parsedRange.total != savedMeta.totalBytes) {
            return false
        }
        if (expectedSizeBytes > 0L && parsedRange.total > 0L && parsedRange.total != expectedSizeBytes) {
            return false
        }
        val expectedChunkBytes = parsedRange.end - parsedRange.start + 1L
        val contentLength = response.body.contentLength()
        if (contentLength >= 0L && contentLength != expectedChunkBytes) {
            return false
        }
        val responseEtag = response.header("ETag")
        if (savedMeta.etag != null && responseEtag != savedMeta.etag) {
            return false
        }
        val responseLastModified = response.header("Last-Modified")
        if (savedMeta.etag == null && savedMeta.lastModified != null && responseLastModified != savedMeta.lastModified) {
            return false
        }
        return true
    }

    private fun parseContentRange(header: String?): ContentRange? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: -1L
        if (start < 0L || end < start) return null
        if (total > 0L && end >= total) return null
        return ContentRange(start = start, end = end, total = total)
    }

    private fun clearStaging(
        partFile: File,
        metaFile: File,
    ) {
        if (partFile.exists()) partFile.delete()
        if (metaFile.exists()) metaFile.delete()
    }

    private suspend fun throttleHost(url: String) {
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isEmpty()) return
        val minIntervalMs =
            if (host == "openlibrary.org" || host.endsWith(".openlibrary.org")) {
                OPEN_LIBRARY_MIN_INTERVAL_MS
            } else {
                DEFAULT_MIN_INTERVAL_MS
            }
        val waitMs =
            synchronized(hostLastRequestMs) {
                val now = System.currentTimeMillis()
                val prev = hostLastRequestMs[host] ?: 0L
                val nextAllowed = prev + minIntervalMs
                if (now < nextAllowed) {
                    hostLastRequestMs[host] = nextAllowed
                    nextAllowed - now
                } else {
                    hostLastRequestMs[host] = now
                    0L
                }
            }
        if (waitMs > 0L) delay(waitMs)
    }

    private fun buildRequest(
        url: String,
        username: String,
        password: String?,
        accept: String? = null,
    ): Request.Builder {
        val builder = Request.Builder().url(url).header("User-Agent", DEFAULT_USER_AGENT)
        if (!accept.isNullOrBlank()) {
            builder.header("Accept", accept)
        }
        if (username.isNotBlank() && !password.isNullOrEmpty()) {
            builder.header("Authorization", Credentials.basic(username, password))
        }
        return builder
    }

    companion object {
        const val CATALOG_ACCEPT_HEADER = "application/opds+json, application/atom+xml;q=0.9, */*;q=0.8"
        const val DEFAULT_USER_AGENT = "ReaderApp/1.0 (Android; mailto:leon.linzw@gmail.com)"
        private const val OPEN_LIBRARY_MIN_INTERVAL_MS = 350L
        private const val DEFAULT_MIN_INTERVAL_MS = 80L
        private val hostLastRequestMs = ConcurrentHashMap<String, Long>()
        private const val BUFFER_SIZE = 32 * 1024
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HEX_MASK = 0xff
        private const val HEX_RADIX = 16
        private val CONTENT_RANGE_REGEX = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)")

        fun sha256File(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER_SIZE)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return buildString(digest.digest().size * 2) {
                for (byte in digest.digest()) {
                    val v = byte.toInt() and HEX_MASK
                    if (v < HEX_RADIX) append('0')
                    append(v.toString(HEX_RADIX))
                }
            }
        }
    }
}
