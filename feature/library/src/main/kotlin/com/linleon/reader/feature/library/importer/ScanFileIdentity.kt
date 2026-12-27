package com.linleon.reader.feature.library.importer

import java.io.File

/** Exact physical paths can link MediaStore and external-storage documents.
 * Names and sizes alone cannot identify a file.
 */
internal object ScanFileIdentity {
    fun absolutePath(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        return file.takeIf { it.isAbsolute }?.normalize()?.path
    }

    fun <T> uniquePaths(entries: List<Pair<String, T>>): Map<String, T> =
        entries
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size == 1 }
            .mapValues { it.value.single() }

    fun <K, T> find(
        id: K,
        path: String?,
        byId: Map<K, T>,
        byPath: Map<String, T>,
    ): T? = byId[id] ?: path?.let(byPath::get)

    fun externalDocumentPath(
        documentId: String?,
        primaryRoot: String,
    ): String? {
        if (documentId == null || !documentId.startsWith("primary:", ignoreCase = true)) return null
        val relative = documentId.substringAfter(':')
        if (relative.isEmpty() || relative.startsWith('/') ||
            relative.split('/').any { it.isEmpty() || it == "." || it == ".." }
        ) {
            return null
        }
        val root = absolutePath(primaryRoot) ?: return null
        return absolutePath(File(root, relative).path)
    }
}
