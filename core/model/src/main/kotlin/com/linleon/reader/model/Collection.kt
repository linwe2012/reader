package com.linleon.reader.model

/** User-defined collection (shelf/tag) that books can belong to in a many-to-many relation. */
data class BookCollection(
    val id: String,
    val name: String,
    val createdAtEpochMs: Long = 0L,
    val bookCount: Int = 0,
)

/** Sorting modes available in the library view. */
enum class LibrarySortOrder {
    LAST_OPENED,
    TITLE_ASC,
    AUTHOR_ASC,
    RECENTLY_ADDED,
}

/** Display layout options for the library screen. */
enum class LibraryViewMode {
    GRID,
    LIST,
    SPINE_SHELF,
}

/** Filter and search query applied to the library catalog. */
data class LibraryQuery(
    val searchText: String = "",
    val selectedCollectionId: String? = null,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.LAST_OPENED,
    val localOnly: Boolean = false,
)

/** Active phase of a device or folder scan. */
enum class ScanPhase {
    DISCOVERING,
    IMPORTING,
    HYDRATING,
}

/** Live progress snapshot emitted during device or folder scanning. */
data class ScanProgress(
    val phase: ScanPhase = ScanPhase.DISCOVERING,
    val sourceName: String = "",
    val discoveredCount: Int = 0,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val importedCount: Int = 0,
    val updatedCount: Int = 0,
    val skippedCount: Int = 0,
    val currentFileName: String = "",
) {
    val fraction: Float?
        get() =
            if (phase != ScanPhase.DISCOVERING && totalCount > 0) {
                (processedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
}

/** Result of importing one or more books via SAF or remote sync. */
data class ImportResult(
    val importedCount: Int = 0,
    val updatedCount: Int = 0,
    val skippedCount: Int = 0,
    val errors: List<String> = emptyList(),
)
