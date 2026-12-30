package com.linleon.reader.model

/** Supported remote library source protocols. */
enum class SourceType {
    SMB,
    OPDS_1_2,
    OPDS_2_0,
    CALIBRE,
    WEBDAV,
    ;

    fun toBookSourceType(): BookSourceType =
        when (this) {
            SMB -> BookSourceType.REMOTE_SMB
            WEBDAV -> BookSourceType.REMOTE_WEBDAV
            OPDS_1_2, OPDS_2_0, CALIBRE -> BookSourceType.REMOTE_OPDS
        }
}

/** User-configured remote catalog or NAS share profile (secrets stored encrypted separately). */
data class SourceProfile(
    val id: String,
    val name: String,
    val type: SourceType,
    val hostOrUrl: String,
    val shareName: String? = null,
    val basePath: String = "",
    val username: String = "",
    val domain: String = "",
    val hasStoredPassword: Boolean = false,
    val createdAtEpochMs: Long = 0L,
)

/** Kind of node returned when browsing a remote share or OPDS feed. */
enum class RemoteEntryKind {
    DIRECTORY,
    OPDS_FEED,
    BOOK,
}

/** Browsable entry from an SMB share, WebDAV server, OPDS catalog, or Calibre server. */
data class RemoteEntry(
    val id: String,
    val profileId: String,
    val kind: RemoteEntryKind,
    val title: String,
    val author: String = "",
    val pathOrUrl: String,
    val format: BookFormat? = null,
    val sizeBytes: Long = 0L,
    val lastModifiedEpochMs: Long = 0L,
    val checksumSha256: String? = null,
    val coverUrl: String? = null,
    val series: String? = null,
    val tags: List<String> = emptyList(),
)

/** Paginated OPDS / Calibre feed response. */
data class RemoteCatalogPage(
    val title: String,
    val entries: List<RemoteEntry>,
    val nextPageUrl: String? = null,
    val searchUrlTemplate: String? = null,
)

/** Request to enqueue a resumable download for a remote book. */
data class DownloadRequest(
    val bookId: BookId,
    val profileId: String,
    val sourceType: BookSourceType,
    val remotePathOrUrl: String,
    val format: BookFormat,
    val title: String,
    val author: String = "",
    val expectedSizeBytes: Long = 0L,
    val expectedChecksumSha256: String? = null,
)
