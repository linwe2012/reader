package com.linleon.reader.core.network.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.opds.VerifiedDownloadResult
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.EnumSet

/** Remote SMB file metadata used to validate safe resumable downloads. */
data class SmbFileMetadata(
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long = 0L,
)

private data class SmbPartMeta(
    val remotePath: String,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
) {
    fun toJson(): String =
        JSONObject()
            .put("remotePath", remotePath)
            .put("sizeBytes", sizeBytes)
            .put("lastModifiedEpochMs", lastModifiedEpochMs)
            .toString()

    companion object {
        fun read(file: File): SmbPartMeta? =
            runCatching {
                if (!file.exists()) return null
                val obj = JSONObject(file.readText())
                SmbPartMeta(
                    remotePath = obj.getString("remotePath"),
                    sizeBytes = obj.getLong("sizeBytes"),
                    lastModifiedEpochMs = obj.optLong("lastModifiedEpochMs", 0L),
                )
            }.getOrNull()
    }
}

/** Abstract SMB2/3 transport for lazy browsing and chunked reads (mockable in tests). */
interface SmbTransport {
    fun listDirectory(
        profile: SourceProfile,
        password: String?,
        relativePath: String,
    ): List<RemoteEntry>

    fun readChunk(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
        offset: Long,
        length: Int,
    ): ByteArray

    fun fileSize(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
    ): Long

    fun fileMetadata(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
    ): SmbFileMetadata = SmbFileMetadata(sizeBytes = fileSize(profile, password, remotePath))
}

/** SMBJ-backed SMB2/3 transport supporting lazy share listing and chunked reads. */
class SmbjTransport : SmbTransport {
    override fun listDirectory(
        profile: SourceProfile,
        password: String?,
        relativePath: String,
    ): List<RemoteEntry> {
        val shareName =
            profile.shareName?.takeIf { it.isNotBlank() }
                ?: throw IOException("SMB profile is missing shareName")
        return withShare(profile, password, shareName) { share ->
            val normalized = relativePath.trim('/').replace('/', '\\')
            share.list(normalized).mapNotNull { info ->
                val name = info.fileName
                if (name == "." || name == "..") return@mapNotNull null
                val childPath = if (normalized.isEmpty()) name else "$normalized/$name"
                val isDir = (info.fileAttributes and FILE_ATTRIBUTE_DIRECTORY) != 0L
                val lastModifiedMs = runCatching { info.lastWriteTime.toEpochMillis() }.getOrDefault(0L)
                if (isDir) {
                    RemoteEntry(
                        id = "${profile.id}:$childPath",
                        profileId = profile.id,
                        kind = RemoteEntryKind.DIRECTORY,
                        title = name,
                        pathOrUrl = childPath,
                        lastModifiedEpochMs = lastModifiedMs,
                    )
                } else {
                    val format = BookFormat.fromMimeOrName(null, name) ?: return@mapNotNull null
                    RemoteEntry(
                        id = "${profile.id}:$childPath",
                        profileId = profile.id,
                        kind = RemoteEntryKind.BOOK,
                        title = name.substringBeforeLast('.'),
                        pathOrUrl = childPath,
                        format = format,
                        sizeBytes = info.endOfFile,
                        lastModifiedEpochMs = lastModifiedMs,
                    )
                }
            }
        }
    }

    override fun readChunk(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
        offset: Long,
        length: Int,
    ): ByteArray {
        val shareName =
            profile.shareName?.takeIf { it.isNotBlank() }
                ?: throw IOException("SMB profile is missing shareName")
        return withShare(profile, password, shareName) { share ->
            val smbPath = remotePath.trim('/').replace('/', '\\')
            share
                .openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { smbFile ->
                    val buffer = ByteArray(length)
                    val read = smbFile.read(buffer, offset)
                    if (read <= 0) ByteArray(0) else buffer.copyOf(read)
                }
        }
    }

    override fun fileSize(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
    ): Long = fileMetadata(profile, password, remotePath).sizeBytes

    override fun fileMetadata(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
    ): SmbFileMetadata {
        val shareName =
            profile.shareName?.takeIf { it.isNotBlank() }
                ?: throw IOException("SMB profile is missing shareName")
        return withShare(profile, password, shareName) { share ->
            val smbPath = remotePath.trim('/').replace('/', '\\')
            val info = share.getFileInformation(smbPath)
            SmbFileMetadata(
                sizeBytes = info.standardInformation.endOfFile,
                lastModifiedEpochMs = info.basicInformation.lastWriteTime.toEpochMillis(),
            )
        }
    }

    private fun <T> withShare(
        profile: SourceProfile,
        password: String?,
        shareName: String,
        block: (DiskShare) -> T,
    ): T {
        val client = SMBClient()
        return client.use { smbClient ->
            smbClient.connect(profile.hostOrUrl).use { connection ->
                val auth =
                    if (profile.username.isBlank()) {
                        AuthenticationContext.anonymous()
                    } else {
                        AuthenticationContext(
                            profile.username,
                            (password ?: "").toCharArray(),
                            profile.domain,
                        )
                    }
                connection.authenticate(auth).use { session ->
                    (session.connectShare(shareName) as DiskShare).use(block)
                }
            }
        }
    }

    companion object {
        private const val FILE_ATTRIBUTE_DIRECTORY = 0x10L
    }
}

/** High-level SMB adapter with automatic reconnect retries and validator-checked resumable chunked downloads. */
class SmbClientAdapter(
    private val transport: SmbTransport = SmbjTransport(),
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val chunkSizeBytes: Int = DEFAULT_CHUNK_SIZE,
) {
    suspend fun browse(
        profile: SourceProfile,
        password: String?,
        relativePath: String,
    ): List<RemoteEntry> =
        withContext(Dispatchers.IO) {
            retryOnDisconnect {
                transport.listDirectory(profile, password, relativePath)
            }
        }

    suspend fun downloadResumable(
        profile: SourceProfile,
        password: String?,
        remotePath: String,
        destinationFile: File,
        expectedChecksumSha256: String? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): VerifiedDownloadResult =
        withContext(Dispatchers.IO) {
            destinationFile.parentFile?.mkdirs()
            val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
            val metaFile = File(destinationFile.parentFile, "${destinationFile.name}.part.meta")

            val remoteMeta = retryOnDisconnect { transport.fileMetadata(profile, password, remotePath) }
            val totalSize = remoteMeta.sizeBytes
            val savedMeta = SmbPartMeta.read(metaFile)
            val canResume =
                partFile.exists() &&
                    partFile.length() in 1L..totalSize &&
                    savedMeta != null &&
                    savedMeta.remotePath == remotePath &&
                    savedMeta.sizeBytes == totalSize &&
                    (
                        savedMeta.lastModifiedEpochMs == 0L ||
                            remoteMeta.lastModifiedEpochMs == 0L ||
                            savedMeta.lastModifiedEpochMs == remoteMeta.lastModifiedEpochMs
                    )

            var offset = if (canResume) partFile.length() else 0L
            if (!canResume) {
                if (partFile.exists()) partFile.delete()
                if (metaFile.exists()) metaFile.delete()
            }
            metaFile.writeText(
                SmbPartMeta(
                    remotePath = remotePath,
                    sizeBytes = totalSize,
                    lastModifiedEpochMs = remoteMeta.lastModifiedEpochMs,
                ).toJson(),
            )
            val resumedFrom = offset

            FileOutputStream(partFile, offset > 0L).use { output ->
                while (offset < totalSize) {
                    val remaining = (totalSize - offset).coerceAtMost(chunkSizeBytes.toLong()).toInt()
                    val chunk =
                        retryOnDisconnect {
                            transport.readChunk(profile, password, remotePath, offset, remaining)
                        }
                    if (chunk.isEmpty()) break
                    output.write(chunk)
                    offset += chunk.size
                    onProgress(offset, totalSize)
                }
                output.flush()
            }

            val actualSize = partFile.length()
            if (totalSize > 0L && actualSize != totalSize) {
                throw IOException("Incomplete SMB transfer: expected $totalSize, got $actualSize")
            }
            val sha256 = OpdsHttpClient.sha256File(partFile)
            if (!expectedChecksumSha256.isNullOrBlank() &&
                !sha256.equals(expectedChecksumSha256.trim(), ignoreCase = true)
            ) {
                partFile.delete()
                metaFile.delete()
                throw IOException("SMB download checksum mismatch")
            }
            if (destinationFile.exists()) destinationFile.delete()
            if (!partFile.renameTo(destinationFile)) {
                partFile.copyTo(destinationFile, overwrite = true)
                partFile.delete()
            }
            metaFile.delete()
            VerifiedDownloadResult(
                finalFile = destinationFile,
                bytesWritten = actualSize,
                sha256Hex = sha256,
                resumedFromBytes = resumedFrom,
            )
        }

    private fun <T> retryOnDisconnect(block: () -> T): T {
        var lastError: Exception? = null
        repeat(maxRetries) {
            try {
                return block()
            } catch (ex: IOException) {
                lastError = ex
            }
        }
        throw lastError ?: IOException("SMB operation failed after $maxRetries attempts")
    }

    companion object {
        private const val DEFAULT_MAX_RETRIES = 3
        private const val DEFAULT_CHUNK_SIZE = 64 * 1024
    }
}
