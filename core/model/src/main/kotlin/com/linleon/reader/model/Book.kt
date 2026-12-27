package com.linleon.reader.model

import java.security.MessageDigest

/** Stable book identifier derived deterministically from its canonical source key. */
@JvmInline
value class BookId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "BookId must not be blank" }
    }
}

/** Supported book file formats. */
enum class BookFormat(
    val mimeType: String,
    val extension: String,
) {
    EPUB("application/epub+zip", "epub"),
    PDF("application/pdf", "pdf"),
    TXT("text/plain", "txt"),
    MARKDOWN("text/markdown", "md"),
    MOBI("application/x-mobipocket-ebook", "mobi"),
    AZW3("application/vnd.amazon.ebook", "azw3"),
    CBZ("application/vnd.comicbook+zip", "cbz"),
    ;

    val isPlainOrMarkdown: Boolean
        get() = this == TXT || this == MARKDOWN

    val isKindleFormat: Boolean
        get() = this == MOBI || this == AZW3

    val isComic: Boolean
        get() = this == CBZ

    companion object {
        fun fromMimeOrName(
            mimeType: String?,
            fileName: String?,
        ): BookFormat? {
            val normalizedMime = mimeType?.lowercase().orEmpty()
            val normalizedName = fileName?.lowercase().orEmpty()
            return when {
                normalizedMime.contains("epub") || normalizedName.endsWith(".epub") -> EPUB
                normalizedMime.contains("pdf") || normalizedName.endsWith(".pdf") -> PDF
                normalizedName.endsWith(".azw3") || normalizedName.endsWith(".kf8") -> AZW3
                normalizedName.endsWith(".mobi") || normalizedName.endsWith(".prc") -> MOBI
                normalizedMime.contains("vnd.amazon.ebook") -> AZW3
                normalizedMime.contains("x-mobipocket-ebook") -> MOBI
                normalizedMime.contains("comicbook+zip") ||
                    normalizedMime.contains("x-cbz") ||
                    normalizedName.endsWith(".cbz") -> CBZ
                normalizedMime.contains("markdown") ||
                    normalizedName.endsWith(".md") ||
                    normalizedName.endsWith(".markdown") -> MARKDOWN
                normalizedMime.startsWith("text/plain") || normalizedName.endsWith(".txt") -> TXT
                else -> null
            }
        }
    }
}

/** Origin of a library entry. */
enum class BookSourceType {
    LOCAL_SAF,
    LOCAL_DOWNLOADED,
    REMOTE_SMB,
    REMOTE_OPDS,
    REMOTE_WEBDAV,
}

/** Download lifecycle state for remote or cached books. */
enum class DownloadState {
    REMOTE_ONLY,
    QUEUED,
    DOWNLOADING,
    LOCAL,
    FAILED,
}

/** User-edited metadata stored separately from publisher files. */
data class BookMetadataOverride(
    val title: String? = null,
    val author: String? = null,
    val coverPath: String? = null,
)

/** Domain model representing a book in the user's library. */
data class Book(
    val id: BookId,
    val sourceType: BookSourceType,
    val sourceUri: String,
    val remotePath: String? = null,
    val sourceProfileId: String? = null,
    val localFilePath: String? = null,
    val format: BookFormat,
    val title: String,
    val author: String = "",
    val coverPath: String? = null,
    val titleOverride: String? = null,
    val authorOverride: String? = null,
    val coverOverridePath: String? = null,
    val downloadState: DownloadState = DownloadState.LOCAL,
    val downloadProgress: Float = 1f,
    val fileSizeBytes: Long = 0L,
    val checksumSha256: String? = null,
    val addedAtEpochMs: Long = 0L,
    val lastOpenedAtEpochMs: Long? = null,
    val totalReadingTimeSeconds: Long = 0L,
    val accessRevoked: Boolean = false,
    val collectionIds: Set<String> = emptySet(),
) {
    val formattedReadingTime: String?
        get() =
            when {
                totalReadingTimeSeconds <= 0L -> null
                totalReadingTimeSeconds < 60L -> "<1m"
                totalReadingTimeSeconds < 3_600L -> "${totalReadingTimeSeconds / 60L}m"
                else -> {
                    val hours = totalReadingTimeSeconds / 3_600L
                    val mins = (totalReadingTimeSeconds % 3_600L) / 60L
                    if (mins == 0L) "${hours}h" else "${hours}h ${mins}m"
                }
            }
    val effectiveTitle: String
        get() = titleOverride?.takeIf { it.isNotBlank() } ?: title

    val effectiveAuthor: String
        get() = authorOverride?.takeIf { it.isNotBlank() } ?: author

    val effectiveCoverPath: String?
        get() = coverOverridePath?.takeIf { it.isNotBlank() } ?: coverPath

    val isLocallyReadable: Boolean
        get() = downloadState == DownloadState.LOCAL && !accessRevoked

    val isRemote: Boolean
        get() =
            sourceType == BookSourceType.REMOTE_SMB ||
                sourceType == BookSourceType.REMOTE_OPDS ||
                sourceType == BookSourceType.REMOTE_WEBDAV
}

/** Minimal immutable snapshot used for scan identity and unchanged-file checks. */
data class ScanLookupBook(
    val id: BookId,
    val sourceType: BookSourceType,
    val sourceUri: String,
    val localFilePath: String?,
    val format: BookFormat,
    val title: String,
    val author: String,
    val coverPath: String?,
    val fileSizeBytes: Long,
    val addedAtEpochMs: Long,
    val accessRevoked: Boolean,
) {
    /** Used only for scan upserts; the repository preserves current user data. */
    fun toBook(): Book =
        Book(
            id = id,
            sourceType = sourceType,
            sourceUri = sourceUri,
            localFilePath = localFilePath,
            format = format,
            title = title,
            author = author,
            coverPath = coverPath,
            fileSizeBytes = fileSizeBytes,
            addedAtEpochMs = addedAtEpochMs,
            accessRevoked = accessRevoked,
        )

    companion object {
        fun fromBook(book: Book): ScanLookupBook =
            ScanLookupBook(
                id = book.id,
                sourceType = book.sourceType,
                sourceUri = book.sourceUri,
                localFilePath = book.localFilePath,
                format = book.format,
                title = book.title,
                author = book.author,
                coverPath = book.coverPath,
                fileSizeBytes = book.fileSizeBytes,
                addedAtEpochMs = book.addedAtEpochMs,
                accessRevoked = book.accessRevoked,
            )
    }
}

/** A scan may write only if the row still matches the snapshot it examined. */
data class ScanBookChange(
    val book: Book,
    val expected: ScanLookupBook?,
)

/** Deterministic identity helpers for deduplicating imports across restarts. */
object BookIdentity {
    private const val HEX_MASK = 0xff
    private const val HEX_RADIX = 16
    private const val ID_HEX_LENGTH = 24

    fun canonicalKey(
        sourceType: BookSourceType,
        sourceUri: String,
        remotePath: String? = null,
        sourceProfileId: String? = null,
    ): String {
        val normalizedUri = sourceUri.trim()
        val normalizedRemote = remotePath?.trim().orEmpty()
        val normalizedProfile = sourceProfileId?.trim().orEmpty()
        return "${sourceType.name}|$normalizedProfile|$normalizedUri|$normalizedRemote"
    }

    fun generateId(
        sourceType: BookSourceType,
        sourceUri: String,
        remotePath: String? = null,
        sourceProfileId: String? = null,
    ): BookId {
        val key = canonicalKey(sourceType, sourceUri, remotePath, sourceProfileId)
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex =
            buildString(digest.size * 2) {
                for (byte in digest) {
                    val value = byte.toInt() and HEX_MASK
                    if (value < HEX_RADIX) append('0')
                    append(value.toString(HEX_RADIX))
                }
            }
        return BookId(hex.take(ID_HEX_LENGTH))
    }
}
