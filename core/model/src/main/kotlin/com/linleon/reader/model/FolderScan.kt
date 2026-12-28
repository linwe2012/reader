package com.linleon.reader.model

import kotlinx.coroutines.flow.Flow

/** Saved local discovery rules for a user-selected SAF folder. */
data class FolderScanConfig(
    val treeUri: String,
    val displayName: String,
    val includeSubfolders: Boolean = true,
    val enabledFormats: Set<BookFormat> = BookFormat.entries.toSet(),
    val discoverTxt: Boolean = true,
    val minTxtSizeBytes: Long = 0L,
    val includeHiddenFiles: Boolean = false,
    val includeHiddenFolders: Boolean = false,
    val excludedPaths: Set<String> = emptySet(),
    val excludedPatterns: List<String> = emptyList(),
    val lastScannedAtEpochMs: Long? = null,
    val isEnabled: Boolean = true,
)

/** Single file evaluated during a folder scan preview. */
data class ScanCandidate(
    val uriString: String,
    val relativePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val format: BookFormat?,
    val included: Boolean,
    val skipReason: String? = null,
    val modifiedAtEpochMs: Long = 0L,
)

/** Preview summary returned before applying or updating a folder import. */
data class FolderScanPreview(
    val candidates: List<ScanCandidate>,
    val providerMayHideDotEntries: Boolean = false,
) {
    val includedCount: Int
        get() = candidates.count { it.included }

    val skippedCount: Int
        get() = candidates.count { !it.included }
}

/** Pure-Kotlin folder scan rule evaluator used by both preview and actual imports. */
object FolderScanEvaluator {
    fun evaluateFile(
        config: FolderScanConfig,
        relativePath: String,
        fileName: String,
        mimeType: String?,
        sizeBytes: Long,
    ): ScanCandidate {
        val normalizedPath = relativePath.replace('\\', '/').trimStart('/')
        val segments = normalizedPath.split('/').filter { it.isNotEmpty() }
        val folderSegments = if (segments.size > 1) segments.dropLast(1) else emptyList()
        val format = BookFormat.fromMimeOrName(mimeType, fileName)

        // 1. Explicit exclusions always take highest priority.
        val isExcludedFolder =
            folderSegments.indices.any { idx ->
                val folderPrefix = folderSegments.subList(0, idx + 1).joinToString("/")
                folderPrefix in config.excludedPaths || "$folderPrefix/" in config.excludedPaths
            }
        if (normalizedPath in config.excludedPaths || isExcludedFolder) {
            return skip(normalizedPath, fileName, sizeBytes, format, "Excluded path")
        }
        if (config.excludedPatterns.any { matchesGlob(fileName, it) || matchesGlob(normalizedPath, it) }) {
            return skip(normalizedPath, fileName, sizeBytes, format, "Matches exclusion pattern")
        }

        // 2. Subfolder rule.
        if (!config.includeSubfolders && folderSegments.isNotEmpty()) {
            return skip(normalizedPath, fileName, sizeBytes, format, "Subfolders skipped")
        }

        // 3. Hidden folder / hidden file switches (off by default).
        if (!config.includeHiddenFolders && folderSegments.any { it.startsWith('.') }) {
            return skip(normalizedPath, fileName, sizeBytes, format, "Hidden folder")
        }
        if (!config.includeHiddenFiles && fileName.startsWith('.')) {
            return skip(normalizedPath, fileName, sizeBytes, format, "Hidden file")
        }

        // 4. Format rules (TXT has its own discovery switch + minimum size).
        if (format == null) {
            return skip(normalizedPath, fileName, sizeBytes, null, "Unsupported format")
        }
        if (format == BookFormat.TXT) {
            if (!config.discoverTxt || BookFormat.TXT !in config.enabledFormats) {
                return skip(normalizedPath, fileName, sizeBytes, format, "TXT discovery disabled")
            }
            if (config.minTxtSizeBytes > 0L && sizeBytes < config.minTxtSizeBytes) {
                return skip(normalizedPath, fileName, sizeBytes, format, "Below minimum TXT size")
            }
        } else if (format !in config.enabledFormats) {
            return skip(normalizedPath, fileName, sizeBytes, format, "${format.name} disabled")
        }

        return ScanCandidate(
            uriString = "",
            relativePath = normalizedPath,
            fileName = fileName,
            sizeBytes = sizeBytes,
            format = format,
            included = true,
        )
    }

    fun matchesGlob(
        value: String,
        rawPattern: String,
    ): Boolean {
        val pattern = rawPattern.trim()
        if (pattern.isEmpty()) return false
        val regexBody =
            buildString(pattern.length * 2) {
                for (ch in pattern) {
                    when (ch) {
                        '*' -> append(".*")
                        '?' -> append('.')
                        '.', '+', '^', '$', '{', '}', '(', ')', '|', '[', ']', '\\' -> append('\\').append(ch)
                        else -> append(ch)
                    }
                }
            }
        return Regex("^$regexBody$", RegexOption.IGNORE_CASE).matches(value)
    }

    private fun skip(
        relativePath: String,
        fileName: String,
        sizeBytes: Long,
        format: BookFormat?,
        reason: String,
    ): ScanCandidate =
        ScanCandidate(
            uriString = "",
            relativePath = relativePath,
            fileName = fileName,
            sizeBytes = sizeBytes,
            format = format,
            included = false,
            skipReason = reason,
        )
}

/** Persists per-folder scan rules so users can tweak and rescan cleanly. */
interface FolderScanRepository {
    fun observeConfigs(): Flow<List<FolderScanConfig>>

    suspend fun getConfig(treeUri: String): FolderScanConfig?

    suspend fun saveConfig(config: FolderScanConfig)

    /** Updates an existing enabled rule without recreating or changing its settings. */
    suspend fun markScanned(
        treeUri: String,
        scannedAtEpochMs: Long,
    )

    suspend fun setEnabled(
        treeUri: String,
        enabled: Boolean,
    )

    suspend fun deleteConfig(treeUri: String)
}
