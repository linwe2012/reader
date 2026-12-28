package com.linleon.reader.feature.library

import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.ConvertToUtf8Dialog
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.WhyConvertUtf8Dialog
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookEncodingInfo
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.DuplicateBookCandidate
import com.linleon.reader.model.DuplicateBookFinder
import com.linleon.reader.model.DuplicateBookGroup
import com.linleon.reader.model.DuplicateMatchReason
import com.linleon.reader.model.EpubConversionResult
import com.linleon.reader.model.TextEncodingConverter
import com.linleon.reader.model.TxtToEpubConverter
import com.linleon.reader.model.Utf8ConversionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.linleon.reader.core.ui.R as UiR

/**
 * Utility Toolbox screen reachable from both Settings and the optional bottom navigation tab.
 * Includes:
 * 1. Text encoding checker & UTF-8 converter
 * 2. TXT -> EPUB 3 converter (preserves original TXT, imports new EPUB into Library)
 * 3. Duplicate book finder (SHA-256 or normalized title + format)
 */
@Composable
fun ToolboxScreen(
    books: List<Book>,
    onBack: () -> Unit,
    onBookConverted: suspend (bookId: BookId, utf8LocalPath: String, fileSizeBytes: Long) -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
    bookProgressMap: Map<String, Double> = emptyMap(),
    onImportConvertedEpub: suspend (Book) -> Unit = {},
    onRemoveDuplicateBook: suspend (BookId) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val spacing = LocalReaderSpacing.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var isScanning by remember { mutableStateOf(false) }
    var scanResults by remember { mutableStateOf<List<BookEncodingInfo>>(emptyList()) }
    var duplicateGroups by remember { mutableStateOf<List<DuplicateBookGroup>>(emptyList()) }
    var pendingConfirm by remember { mutableStateOf<BookEncodingInfo?>(null) }
    var showWhyDialog by remember { mutableStateOf(false) }
    var convertingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var epubConvertingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scanTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(books, bookProgressMap, scanTrigger) {
        isScanning = true
        val (encodingList, dups) =
            withContext(Dispatchers.IO) {
                val encodings = scanBookEncodings(context, books)
                val candidates =
                    books.map { book ->
                        val localFile =
                            book.localFilePath
                                ?.takeIf { it.isNotBlank() }
                                ?.let(::File)
                                ?.takeIf { it.exists() }
                        val sha =
                            book.checksumSha256?.takeIf { it.isNotBlank() }
                                ?: localFile
                                    ?.takeIf { it.length() in 1L..MAX_HASH_FILE_BYTES }
                                    ?.let { runCatching { DuplicateBookFinder.sha256(it) }.getOrNull() }
                        DuplicateBookCandidate(
                            book = book,
                            contentSha256 = sha,
                            fileSizeBytes = localFile?.length() ?: book.fileSizeBytes,
                            readingProgression = bookProgressMap[book.id.value] ?: 0.0,
                        )
                    }
                encodings to DuplicateBookFinder.findDuplicates(candidates)
            }
        scanResults = encodingList
        duplicateGroups = dups
        isScanning = false
    }

    val nonUtf8Books = scanResults.filter { !it.isUtf8 && !it.isBinary }
    val utf8Count = scanResults.count { it.isUtf8 }
    val txtBooks =
        remember(books) {
            books.filter { it.format == BookFormat.TXT && it.downloadState == DownloadState.LOCAL }
        }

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
                            resources.getString(UiR.string.toolbox_invalid_bytes_replaced, conv.replacementCount)
                        } else {
                            ""
                        }
                    snackbarHostState.showSnackbar(
                        resources.getString(UiR.string.toolbox_converted_snackbar, info.book.effectiveTitle, suffix),
                    )
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: resources.getString(UiR.string.toolbox_convert_failed))
                }
            convertingIds = convertingIds - idKey
        }
    }

    fun launchTxtToEpub(book: Book) {
        val idKey = book.id.value
        if (idKey in epubConvertingIds) return
        epubConvertingIds = epubConvertingIds + idKey
        scope.launch {
            val outcome =
                withContext(Dispatchers.IO) {
                    convertTxtBookToEpub(context, book)
                }
            outcome
                .onSuccess { (epubFile, result) ->
                    val epubUri = epubFile.toURI().toString()
                    val newBook =
                        Book(
                            id = BookIdentity.generateId(BookSourceType.LOCAL_DOWNLOADED, epubUri),
                            sourceType = BookSourceType.LOCAL_DOWNLOADED,
                            sourceUri = epubUri,
                            format = BookFormat.EPUB,
                            title = result.title,
                            author = result.author.orEmpty(),
                            downloadState = DownloadState.LOCAL,
                            localFilePath = epubFile.absolutePath,
                            fileSizeBytes = result.bytesWritten,
                            addedAtEpochMs = System.currentTimeMillis(),
                            collectionIds = book.collectionIds,
                        )
                    onImportConvertedEpub(newBook)
                    scanTrigger += 1
                    snackbarHostState.showSnackbar(
                        resources.getString(UiR.string.toolbox_epub_created_snackbar, result.title, result.chapterCount),
                    )
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: resources.getString(UiR.string.toolbox_epub_convert_failed))
                }
            epubConvertingIds = epubConvertingIds - idKey
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.nav_toolbox),
                onTitleClick = if (showBackButton) onBack else null,
                navigationIcon = {
                    if (showBackButton) {
                        ReaderBackButton(onClick = onBack) {
                            Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back))
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showWhyDialog = true }) {
                        Icon(Lucide.Info, contentDescription = stringResource(UiR.string.utf8_why_title))
                    }
                    IconButton(
                        onClick = { scanTrigger += 1 },
                        enabled = !isScanning,
                    ) {
                        Icon(Lucide.RefreshCw, contentDescription = stringResource(UiR.string.toolbox_rescan_library))
                    }
                },
            )
        },
    ) { innerPadding ->
        val floatingBarClearance = LocalFloatingBottomBarClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding =
                PaddingValues(
                    start = spacing.md,
                    top = spacing.md,
                    end = spacing.md,
                    bottom = spacing.md + floatingBarClearance,
                ),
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
                    onConvertAll = { nonUtf8Books.forEach(::launchConvert) },
                )
            }

            if (nonUtf8Books.isNotEmpty()) {
                items(nonUtf8Books, key = { "enc_${it.book.id.value}" }) { info ->
                    NonUtf8BookRow(
                        info = info,
                        isConverting = info.book.id.value in convertingIds,
                        onConvertClick = { pendingConfirm = info },
                        onWhyClick = { showWhyDialog = true },
                    )
                }
            }

            item(key = "txt_to_epub_header") {
                ToolboxSectionTitle(stringResource(UiR.string.toolbox_epub_converter_title))
            }
            if (txtBooks.isEmpty()) {
                item(key = "txt_to_epub_empty") {
                    QuietInfoCard(stringResource(UiR.string.toolbox_epub_no_txt_books))
                }
            } else {
                items(txtBooks, key = { "epub_${it.id.value}" }) { book ->
                    TxtToEpubRow(
                        book = book,
                        isConverting = book.id.value in epubConvertingIds,
                        onConvertClick = { launchTxtToEpub(book) },
                    )
                }
            }

            item(key = "duplicates_header") {
                ToolboxSectionTitle(stringResource(UiR.string.toolbox_duplicates_title))
            }
            if (duplicateGroups.isEmpty()) {
                item(key = "duplicates_empty") {
                    QuietInfoCard(
                        if (isScanning) {
                            stringResource(UiR.string.toolbox_duplicates_checking)
                        } else {
                            stringResource(UiR.string.toolbox_duplicates_none)
                        },
                    )
                }
            } else {
                items(duplicateGroups, key = { it.groupKey }) { group ->
                    DuplicateGroupCard(
                        group = group,
                        onRemoveCopy = { bookId ->
                            scope.launch {
                                onRemoveDuplicateBook(bookId)
                                scanTrigger += 1
                                snackbarHostState.showSnackbar(resources.getString(UiR.string.toolbox_duplicates_removed_snackbar))
                            }
                        },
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
private fun ToolboxSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, start = 2.dp),
    )
}

@Composable
private fun QuietInfoCard(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp),
        )
    }
}

@Composable
private fun TxtToEpubRow(
    book: Book,
    isConverting: Boolean,
    onConvertClick: () -> Unit,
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
            Text(
                text = book.effectiveTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    stringResource(UiR.string.toolbox_epub_desc, formatByteSize(book.fileSizeBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onConvertClick,
                enabled = !isConverting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isConverting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(UiR.string.toolbox_epub_converting))
                } else {
                    Text(stringResource(UiR.string.toolbox_epub_convert_action))
                }
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateBookGroup,
    onRemoveCopy: (BookId) -> Unit,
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
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = group.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text =
                        if (group.reason == DuplicateMatchReason.IDENTICAL_CONTENT) {
                            stringResource(UiR.string.toolbox_duplicates_exact_match)
                        } else {
                            stringResource(UiR.string.toolbox_duplicates_same_title)
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            group.candidates.forEachIndexed { idx, candidate ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val pct = "%.0f%%".format(candidate.readingProgression * 100.0)
                        Text(
                            text =
                                "${candidate.book.format.name} · " +
                                    "${formatByteSize(
                                        candidate.fileSizeBytes,
                                    )} · ${stringResource(UiR.string.toolbox_duplicates_progress_read, pct)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = candidate.book.effectiveAuthor.ifBlank { candidate.book.downloadState.name },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (idx == 0) {
                        Text(
                            text = stringResource(UiR.string.toolbox_duplicates_keep),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    } else {
                        TextButton(onClick = { onRemoveCopy(candidate.book.id) }) {
                            Icon(
                                Lucide.Trash2,
                                contentDescription = stringResource(UiR.string.toolbox_duplicates_remove_cd),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(UiR.string.action_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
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
                    text = stringResource(UiR.string.toolbox_encoding_checker_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = onWhyClick,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Info,
                        contentDescription = stringResource(UiR.string.utf8_why_title),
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
                            text = stringResource(UiR.string.toolbox_scanning_files),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                totalTextBooks == 0 -> {
                    Text(
                        text = stringResource(UiR.string.toolbox_no_text_books),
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
                            text = stringResource(UiR.string.toolbox_all_utf8, utf8Count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                else -> {
                    Text(
                        text = stringResource(UiR.string.toolbox_non_utf8_summary, nonUtf8Count, totalTextBooks),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (nonUtf8Count > 1) {
                        Button(
                            onClick = onConvertAll,
                            enabled = !isConvertingAny,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(if (isConvertingAny) UiR.string.utf8_converting else UiR.string.toolbox_convert_all))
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
                        text = "${info.detectedCharsetName} → UTF-8 · ${formatByteSize(info.fileSizeBytes)}", // i18n-ignore // i18n-ignore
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
                        contentDescription = stringResource(UiR.string.utf8_why_title),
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
                Text(stringResource(if (isConverting) UiR.string.utf8_converting else UiR.string.toolbox_convert_to_utf8))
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
                else -> book.fileSizeBytes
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
): Result<Pair<File, Utf8ConversionResult>> =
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
                        ?: error(context.getString(UiR.string.toolbox_open_source_failed))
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

private fun convertTxtBookToEpub(
    context: Context,
    book: Book,
): Result<Pair<File, EpubConversionResult>> =
    runCatching {
        val epubDir = File(context.filesDir, "epubs").apply { mkdirs() }
        val existingLocal =
            book.localFilePath
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
        val rawBytes =
            when {
                existingLocal != null && existingLocal.exists() -> existingLocal.readBytes()
                else ->
                    context.contentResolver.openInputStream(book.sourceUri.toUri())?.use { it.readBytes() }
                        ?: error(context.getString(UiR.string.toolbox_open_txt_failed))
            }
        val tempSrc = File(epubDir, ".${book.id.value}.src.tmp")
        val outFile = File(epubDir, "${book.id.value}.epub")
        try {
            tempSrc.writeBytes(rawBytes)
            val result =
                TxtToEpubConverter.convertFile(
                    sourceFile = tempSrc,
                    outputFile = outFile,
                    fallbackTitle = book.effectiveTitle,
                    fallbackAuthor = book.effectiveAuthor.takeIf { it.isNotBlank() },
                )
            outFile to result
        } finally {
            tempSrc.delete()
        }
    }

private fun formatByteSize(bytes: Long): String =
    when {
        bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
        else -> "$bytes B"
    }

private const val STREAM_SAMPLE_BYTES = 65_536L
private const val MAX_HASH_FILE_BYTES = 50L * 1024L * 1024L
