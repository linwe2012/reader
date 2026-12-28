package com.linleon.reader.feature.library.importer

import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.FolderScanConfig
import java.net.URLDecoder

/** Built SQL WHERE clause and bound arguments for MediaStore.Files book discovery. */
data class MediaStoreQuerySpec(
    val selection: String,
    val selectionArgs: Array<String>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaStoreQuerySpec) return false
        return selection == other.selection && selectionArgs.contentEquals(other.selectionArgs)
    }

    override fun hashCode(): Int = 31 * selection.hashCode() + selectionArgs.contentHashCode()
}

/**
 * Pure-Kotlin builder for targeted MediaStore.Files SQL queries and SAF primary-volume path resolution.
 * Pushes format, TXT size floor, relative path, and system-folder filters directly into SQLite
 * so irrelevant rows are never hydrated in Kotlin.
 */
object MediaStoreQueryBuilder {
    fun buildSelection(
        config: FolderScanConfig,
        relativePathPrefix: String?,
        nameColumn: String,
        sizeColumn: String,
        relativePathColumn: String,
    ): MediaStoreQuerySpec? {
        val formatClauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        for (format in config.enabledFormats) {
            when (format) {
                BookFormat.EPUB -> formatClauses += "LOWER($nameColumn) LIKE '%.epub'"
                BookFormat.PDF -> formatClauses += "LOWER($nameColumn) LIKE '%.pdf'"
                BookFormat.CBZ -> formatClauses += "LOWER($nameColumn) LIKE '%.cbz'"
                BookFormat.MARKDOWN -> {
                    formatClauses += "LOWER($nameColumn) LIKE '%.md'"
                    formatClauses += "LOWER($nameColumn) LIKE '%.markdown'"
                }
                BookFormat.MOBI -> {
                    formatClauses += "LOWER($nameColumn) LIKE '%.mobi'"
                    formatClauses += "LOWER($nameColumn) LIKE '%.prc'"
                }
                BookFormat.AZW3 -> {
                    formatClauses += "LOWER($nameColumn) LIKE '%.azw3'"
                    formatClauses += "LOWER($nameColumn) LIKE '%.kf8'"
                }
                BookFormat.TXT -> {
                    if (config.discoverTxt) {
                        if (config.minTxtSizeBytes > 0L) {
                            formatClauses += "(LOWER($nameColumn) LIKE '%.txt' AND $sizeColumn >= ?)"
                            args += config.minTxtSizeBytes.toString()
                        } else {
                            formatClauses += "LOWER($nameColumn) LIKE '%.txt'"
                        }
                    }
                }
            }
        }

        if (formatClauses.isEmpty()) return null

        val parts = mutableListOf<String>()
        parts += "(${formatClauses.joinToString(" OR ")})"

        val normalizedPrefix = relativePathPrefix?.trim('/')?.lowercase()
        if (!normalizedPrefix.isNullOrEmpty()) {
            val directory = "TRIM(LOWER(COALESCE($relativePathColumn, '')), '/')"
            parts += "($directory = ? OR $directory LIKE ? ESCAPE '\\')"
            args += normalizedPrefix
            val escaped = normalizedPrefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            args += "$escaped/%"
        }

        // Selected trees apply folder rules to paths relative to the grant in FolderScanEvaluator.
        // Absolute device filters would also exclude visible books beneath a hidden ancestor.
        if (!config.includeHiddenFolders && resolvePrimaryRelativePath(config.treeUri) == null) {
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE 'android/data/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE 'android/obb/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE 'android/media/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/cache/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/caches/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/tmp/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/temp/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/logs/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/node_modules/%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '.%'"
            parts += "LOWER(COALESCE($relativePathColumn, '')) NOT LIKE '%/.%'"
        }
        if (!config.includeHiddenFiles) {
            parts += "$nameColumn NOT LIKE '.%'"
        }

        return MediaStoreQuerySpec(
            selection = parts.joinToString(" AND "),
            selectionArgs = args.toTypedArray(),
        )
    }

    /** Convert a device-relative path to the selected folder's coordinate system. */
    fun relativeBookPath(
        directory: String,
        name: String,
        root: String?,
    ): String? {
        val dir = directory.trim('/')
        val prefix = root?.trim('/').orEmpty()
        val relativeDir =
            when {
                prefix.isEmpty() -> dir
                dir.equals(prefix, ignoreCase = true) -> ""
                dir.startsWith("$prefix/", ignoreCase = true) -> dir.substring(prefix.length + 1)
                else -> return null
            }
        return if (relativeDir.isEmpty()) name else "$relativeDir/$name"
    }

    /**
     * Resolves a standard Android external-storage SAF tree URI (e.g.
     * `content://com.android.externalstorage.documents/tree/primary%3ABooks%2FSciFi`)
     * to its MediaStore `RELATIVE_PATH` prefix (`Books/SciFi`), or null for SD cards / other providers.
     */
    fun resolvePrimaryRelativePath(treeUriString: String): String? {
        if (!treeUriString.contains("com.android.externalstorage.documents/tree/")) return null
        val rawTreeId = treeUriString.substringAfter("/tree/", missingDelimiterValue = "")
        if (rawTreeId.isEmpty()) return null
        val decoded = runCatching { URLDecoder.decode(rawTreeId, "UTF-8") }.getOrNull() ?: return null
        if (!decoded.startsWith("primary:", ignoreCase = true)) return null
        return decoded.substringAfter(':').trim('/')
    }
}
