package com.linleon.reader.model

/** Summary of records restored from an exported JSON backup file. */
data class BackupImportSummary(
    val settingsRestored: Boolean,
    val collectionsRestored: Int,
    val booksRestored: Int,
    val progressRestored: Int,
    val bookmarksRestored: Int,
    val foldersRestored: Int,
    val sourceProfilesRestored: Int,
    val headingConfigsRestored: Int,
) {
    fun toUserMessage(): String =
        buildString {
            append("Restored ")
            append("$booksRestored books, ")
            append("$collectionsRestored collections, ")
            append("$progressRestored positions, ")
            append("$bookmarksRestored bookmarks")
            if (foldersRestored > 0) append(", $foldersRestored folders")
            if (settingsRestored) append(", and settings")
        }
}

/** Exports and restores user library metadata, progress, bookmarks, and settings as portable JSON. */
interface AppDataBackupManager {
    suspend fun exportToJson(appVersion: String): String

    suspend fun importFromJson(json: String): BackupImportSummary
}
