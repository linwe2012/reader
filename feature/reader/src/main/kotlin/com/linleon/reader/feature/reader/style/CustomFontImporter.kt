package com.linleon.reader.feature.reader.style

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.linleon.reader.model.CustomFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Copies user-selected TTF, OTF, or WOFF2 fonts via SAF into private app storage. */
class CustomFontImporter(
    private val context: Context,
) {
    suspend fun importFontUri(uriString: String): Result<CustomFont> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = uriString.toUri()
                val originalName = resolveDisplayName(uri)
                val extension = originalName.substringAfterLast('.', "").lowercase()
                require(extension in SUPPORTED_EXTENSIONS) {
                    "Unsupported font format. Choose TTF, OTF, or WOFF2."
                }

                val id = UUID.randomUUID().toString()
                val fontsDir = File(context.filesDir, FONTS_DIR).apply { mkdirs() }
                val safeFileName = "$id.$extension"
                val destination = File(fontsDir, safeFileName)

                val input =
                    context.contentResolver.openInputStream(uri)
                        ?: error("Unable to read selected font file")
                input.use { stream ->
                    destination.outputStream().use { output ->
                        stream.copyTo(output)
                    }
                }

                val displayName =
                    originalName
                        .substringBeforeLast('.')
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?: "Custom Font"
                val isVariable =
                    displayName.contains("var", ignoreCase = true) ||
                        displayName.contains("vf", ignoreCase = true) ||
                        containsFvarTable(destination)

                CustomFont(
                    id = id,
                    displayName = displayName,
                    fileName = safeFileName,
                    filePath = destination.toURI().toString(),
                    format = extension,
                    supportsVariableWeight = isVariable,
                )
            }
        }

    private fun containsFvarTable(file: File): Boolean =
        runCatching {
            val bytes =
                file.inputStream().use { stream ->
                    val buf = ByteArray(HEADER_SCAN_BYTES)
                    val read = stream.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            String(bytes, Charsets.ISO_8859_1).contains("fvar")
        }.getOrDefault(false)

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx).orEmpty()
            }
        }
        return uri.lastPathSegment.orEmpty()
    }

    companion object {
        private const val FONTS_DIR = "fonts"
        private const val HEADER_SCAN_BYTES = 4096
        private val SUPPORTED_EXTENSIONS = setOf("ttf", "otf", "woff2")
    }
}
