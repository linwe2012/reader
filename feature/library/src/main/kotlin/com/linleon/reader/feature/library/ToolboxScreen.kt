package com.linleon.reader.feature.library

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.linleon.reader.core.ui.components.ConvertToUtf8Dialog
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.WhyConvertUtf8Dialog
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookEncodingInfo
import com.linleon.reader.model.BookId
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.TextEncodingConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.linleon.reader.core.ui.R as UiR

/**
 * Utility Toolbox screen reachable from both Settings and the optional bottom navigation tab.
 * Scans local TXT/Markdown books for non-UTF-8 encodings and converts them safely to UTF-8.
 */
@Composable
fun ToolboxScreen(
    books: List<Book>,
    onBack: () -> Unit,
    onBookConverted: suspend (bookId: BookId, utf8LocalPath: String, fileSizeBytes: Long) -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
) {
    val context = LocalContext.current
    val spacing = LocalReaderSpacing.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var isScanning by remember { mutableStateOf(false) }
    var scanResults by remember { mutableStateOf<List<BookEncodingInfo>>(emptyList()) }
    var pendingConfirm by remember { mutableStateOf<BookEncodingInfo?>(null) }
    var showWhyDialog by remember { mutableStateOf(false) }
    var convertingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scanTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(books, scanTrigger) {
        isScanning = true
        val results =
            withContext(Dispatchers.IO) {
                scanBookEncodings(context, books)
            }
        scanResults = results
        isScanning = false
    }

    val nonUtf8Books = scanResults.filter { !it.isUtf8 && !it.isBinary }
    val utf8Count = scanResults.count { it.isUtf8 }

    fun launchConvert(info: BookEncodingInfo) {
        val idKey = info.book.id.value
        if (idKey in convertingIds) return
        convertingIds = convertingIds + idKey
        scope.launch {
            val outcome =
                withContext(Dispatchers.IO) {
                    convertBookToManagedUtf8(context, info)
                }
            outcome
                .onSuccess { (targetFile, conv) ->
                    onBookConverted(info.book.id, targetFile.absolutePath, conv.bytesWritten)
                    pendingConfirm = null
                    scanTrigger += 1
                    val suffix =
                        if (conv.replacementCount > 0) {
                            " (${conv.replacementCount} invalid byte(s) replaced)"
                        } else {
                            ""
                        }
                    snackbarHostState.showSnackbar("Converted \"${info.book.effectiveTitle}\" to UTF-8$suffix")
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Failed to convert file to UTF-8")
                }
            convertingIds = convertingIds - idKey
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.nav_toolbox),
                navigationIcon =
                    if (showBackButton) {
                        {
                            IconButton(onClick = onBack) {
                                Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back))
                            }
                        }
                    } else {
                        null
                    },
                actions = {
                    IconButton(onClick = { showWhyDialog = true }) {
                        Icon(Lucide.Info, contentDescription = "Why convert to UTF-8?")
                    }
                    IconButton(
                        onClick = { scanTrigger += 1 },
                        enabled = !isScanning,
                    ) {
                        Icon(Lucide.RefreshCw, contentDescription = "Re-scan encodings")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            item(key = "encoding_summary") {
                EncodingSummaryCard(
                    isScanning = isScanning,
                    totalTextBooks = scanResults.size,
                    nonUtf8Count = nonUtf8Books.size,
                    utf8Count = utf8Count,
                    isConvertingAny = convertingIds.isNotEmpty(),
                    onWhyClick = { showWhyDialog = true },
                    onConvertAll = {
                        nonUtf8Books.forEach(::launchConvert)
                    },
                )
            }

            if (nonUtf8Books.isNotEmpty()) {
                items(nonUtf8Books, key = { it.book.id.value }) { info ->
                    NonUtf8BookRow(
                        info = info,
                        isConverting = info.book.id.value in convertingIds,
                        onConvertClick = { pendingConfirm = info },
                        onWhyClick = { showWhyDialog = true },
                    )
                }
            }
        }
    }

    pendingConfirm?.let { info ->
        ConvertToUtf8Dialog(
            bookTitle = info.book.effectiveTitle,
            sourceCharsetName = info.detectedCharsetName,
            isConverting = info.book.id.value in convertingIds,
            onDismiss = { pendingConfirm = null },
            onShowWhy = { showWhyDialog = true },
            onConfirmConvert = { launchConvert(info) },
        )
    }

    if (showWhyDialog) {
        WhyConvertUtf8Dialog(
            onDismiss = { showWhyDialog = false },
            onConvertNow =
                pendingConfirm?.let { info ->
                    {
                        showWhyDialog = false
                        launchConvert(info)
                    }
                },
        )
    }
}

@Composable
private fun EncodingSummaryCard(
    isScanning: Boolean,
    totalTextBooks: Int,
    nonUtf8Count: Int,
    utf8Count: Int,
    isConvertingAny: Boolean,
    onWhyClick: () -> Unit,
    onConvertAll: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Text encoding checker",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = onWhyClick,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Info,
                        contentDescription = "Why convert to UTF-8?",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            when {
                isScanning -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Scanning TXT and Markdown files…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                totalTextBooks == 0 -> {
                    Text(
                        text = "No local TXT or Markdown books found in your library yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                nonUtf8Count == 0 -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.CircleCheck,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "All $utf8Count text book(s) are already UTF-8.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                else -> {
                    Text(
                        text = "$nonUtf8Count of $totalTextBooks text book(s) are not encoded in UTF-8.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (nonUtf8Count > 1) {
                        Button(
                            onClick = onConvertAll,
                            enabled = !isConvertingAny,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (isConvertingAny) "Converting…" else "Convert all to UTF-8")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NonUtf8BookRow(
    info: BookEncodingInfo,
    isConverting: Boolean,
    onConvertClick: () -> Unit,
    onWhyClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = info.book.effectiveTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${info.detectedCharsetName} → UTF-8 · ${formatByteSize(info.fileSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onWhyClick,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Info,
                        contentDescription = "Why convert to UTF-8?",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            OutlinedButton(
                onClick = onConvertClick,
                enabled = !isConverting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isConverting) "Converting…" else "Convert to UTF-8")
            }
        }
    }
}

private fun scanBookEncodings(
    context: Context,
    books: List<Book>,
): List<BookEncodingInfo> {
    val textBooks =
        books.filter {
            it.format.isPlainOrMarkdown && it.downloadState == DownloadState.LOCAL
        }
    return textBooks.mapNotNull { book ->
        val localFile =
            book.localFilePath
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
        val input =
            when {
                localFile != null && localFile.exists() -> runCatching { localFile.inputStream() }.getOrNull()
                else -> runCatching { context.contentResolver.openInputStream(book.sourceUri.toUri()) }.getOrNull()
            } ?: return@mapNotNull null

        val sizeBytes =
            when {
                localFile != null && localFile.exists() -> localFile.length()
                else -> book.fileSizeBytes ?: 0L
            }
        val detected =
            runCatching {
                input.use { stream ->
                    TextEncodingConverter.detectFromStream(
                        stream,
                        hasKnownMoreBytes = sizeBytes > STREAM_SAMPLE_BYTES,
                    )
                }
            }.getOrNull() ?: return@mapNotNull null

        val charsetName = detected.charset.name()
        BookEncodingInfo(
            book = book,
            detectedCharsetName = charsetName,
            isUtf8 = !detected.isBinary && detected.bomOffset == 0 && TextEncodingConverter.isUtf8Charset(charsetName),
            isBinary = detected.isBinary,
            fileSizeBytes = sizeBytes,
        )
    }
}

private fun convertBookToManagedUtf8(
    context: Context,
    info: BookEncodingInfo,
): Result<Pair<File, com.linleon.reader.model.Utf8ConversionResult>> =
    runCatching {
        val book = info.book
        val targetDir = File(context.filesDir, "utf8_books").apply { mkdirs() }
        val targetFile = File(targetDir, "${book.id.value}.${book.format.extension}")
        val tempFile = File(targetDir, ".${book.id.value}.utf8.tmp")
        val existingLocal =
            book.localFilePath
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
        val input =
            when {
                existingLocal != null && existingLocal.exists() -> existingLocal.inputStream()
                else ->
                    context.contentResolver.openInputStream(book.sourceUri.toUri())
                        ?: error("Could not open source file for reading")
            }
        val conv =
            try {
                input.use { inp ->
                    tempFile.outputStream().use { out ->
                        TextEncodingConverter.convertStreamToUtf8(inp, out)
                    }
                }
            } catch (err: Exception) {
                tempFile.delete()
                throw err
            }
        if (targetFile.exists() && !targetFile.delete()) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        } else if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        targetFile to conv
    }

private fun formatByteSize(bytes: Long): String =
    when {
        bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
        else -> "$bytes B"
    }

private const val STREAM_SAMPLE_BYTES = 65_536L
