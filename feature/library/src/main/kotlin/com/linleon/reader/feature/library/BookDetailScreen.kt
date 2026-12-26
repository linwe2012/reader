package com.linleon.reader.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.BookFormatBadge
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.SourceStateBadge
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverMaterial
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookId
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.core.ui.R as UiR

/**
 * Dedicated per-book control page opened on long-press from Library (Grid, List, or Bookshelf Spine).
 * Lets users configure cover rendering mode, cover material, custom cover color, edit metadata,
 * assign collections, refresh metadata, download/open the book, or remove it from the library.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreen(
    book: Book,
    collections: List<BookCollection>,
    coverStyle: BookCoverStyle,
    onBack: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onDownloadBook: (Book) -> Unit,
    onUpdateCoverStyle: (BookCoverStyle) -> Unit,
    onSaveMetadata: (BookId, String?, String?) -> Unit,
    onSetCollections: (BookId, Set<String>) -> Unit,
    onCreateCollection: (String) -> Unit,
    onRefreshBook: (BookId) -> Unit,
    onRemoveBook: (BookId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val palette = LocalReaderSemanticColors.current.coverPalette
    val defaultCoverColor =
        remember(book.id.value, palette) {
            if (palette.isEmpty()) {
                Color(0xFF354552)
            } else {
                val idx =
                    book.id.value
                        .hashCode()
                        .mod(palette.size)
                palette[idx].first
            }
        }
    val activeSwatchColor =
        remember(coverStyle.sanitizedColorHex, defaultCoverColor) {
            coverStyle.sanitizedColorHex?.let(QuietReaderPalettes::parseHexColor) ?: defaultCoverColor
        }

    var titleInput by remember(book.id.value, book.titleOverride, book.title) {
        mutableStateOf(book.effectiveTitle)
    }
    var authorInput by remember(book.id.value, book.authorOverride, book.author) {
        mutableStateOf(book.effectiveAuthor)
    }
    var customHexInput by remember(book.id.value, coverStyle.sanitizedColorHex) {
        mutableStateOf(coverStyle.sanitizedColorHex.orEmpty())
    }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }
    var showRemoveConfirm by remember { mutableStateOf(false) }

    val metadataDirty =
        titleInput.trim() != book.effectiveTitle.trim() ||
            authorInput.trim() != book.effectiveAuthor.trim()
    val hasArtwork = !book.effectiveCoverPath.isNullOrBlank() || book.format.name == "PDF"

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.book_detail_title),
                onTitleClick = onBack,
                navigationIcon = {
                    ReaderBackButton(onClick = onBack) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Hero live cover preview + Open/Download action
            QuietGroupCard(chrome = chrome) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BookCoverThumbnail(
                        book = book,
                        compact = false,
                        cornerRadius = 10.dp,
                        coverStyle = coverStyle,
                        modifier =
                            Modifier
                                .width(148.dp)
                                .aspectRatio(0.68f)
                                .clip(RoundedCornerShape(10.dp)),
                    )
                    Text(
                        text = book.effectiveTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BookFormatBadge(book.format)
                        SourceStateBadge(book.downloadState, book.accessRevoked)
                        book.formattedReadingTime?.let { readTime ->
                            Text(
                                text = readTime,
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (book.isLocallyReadable) {
                                onOpenBook(book)
                            } else if (book.isRemote) {
                                onDownloadBook(book)
                            }
                        },
                        enabled = book.isLocallyReadable || book.isRemote,
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = chrome.accent,
                                contentColor = Color.White,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = if (book.isLocallyReadable) Lucide.BookOpen else Lucide.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(
                                if (book.isLocallyReadable) {
                                    UiR.string.book_detail_open
                                } else {
                                    UiR.string.library_download
                                },
                            ),
                        )
                    }
                }
            }

            // Cover rendering mode
            BookDetailSectionLabel(stringResource(UiR.string.book_detail_cover_section), chrome)
            QuietGroupCard(chrome = chrome) {
                Text(
                    text = stringResource(UiR.string.book_detail_render_mode),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                val renderModes =
                    listOf(
                        BookCoverRenderMode.AUTO,
                        BookCoverRenderMode.GENERATED,
                        BookCoverRenderMode.ARTWORK,
                    )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.book_detail_render_auto),
                            stringResource(UiR.string.book_detail_render_generated),
                            stringResource(UiR.string.book_detail_render_artwork),
                        ),
                    selectedIndex = renderModes.indexOf(coverStyle.renderMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        onUpdateCoverStyle(coverStyle.copy(renderMode = renderModes[idx]))
                    },
                    chrome = chrome,
                )
                if (coverStyle.renderMode == BookCoverRenderMode.ARTWORK && !hasArtwork) {
                    Text(
                        text = stringResource(UiR.string.book_detail_no_artwork_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }

                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.book_detail_material),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                if (hasArtwork && coverStyle.renderMode != BookCoverRenderMode.GENERATED) {
                    Text(
                        text = stringResource(UiR.string.book_detail_material_artwork_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val materials =
                        listOf(
                            BookCoverMaterial.BOOK_CLOTH to UiR.string.book_detail_material_cloth,
                            BookCoverMaterial.BINDERY_WEAVE to UiR.string.book_detail_material_weave,
                            BookCoverMaterial.MATTE_BOARD to UiR.string.book_detail_material_board,
                        )
                    materials.forEach { (material, labelRes) ->
                        val selected = coverStyle.material == material
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(if (selected) chrome.accentSoft else chrome.groupBg)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) chrome.accent else chrome.border,
                                        shape = shape,
                                    ).clickable {
                                        onUpdateCoverStyle(coverStyle.copy(material = material))
                                    }.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            MaterialSwatchPreview(
                                material = material,
                                color = activeSwatchColor,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(7.dp)),
                            )
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) chrome.accent else chrome.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.book_detail_cover_color),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val isDefaultColor = coverStyle.sanitizedColorHex == null
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isDefaultColor) chrome.accentSoft else chrome.groupBg,
                        border =
                            BorderStroke(
                                width = 1.dp,
                                color = if (isDefaultColor) chrome.accent else chrome.border,
                            ),
                        modifier =
                            Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    customHexInput = ""
                                    onUpdateCoverStyle(coverStyle.copy(colorHex = null))
                                },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.book_detail_color_default),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isDefaultColor) chrome.accent else chrome.inkMuted,
                                fontWeight = if (isDefaultColor) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                    BookCoverColorPresets.swatches.forEach { hex ->
                        val selected = coverStyle.sanitizedColorHex.equals(hex, ignoreCase = true)
                        val swatchColor = QuietReaderPalettes.parseHexColor(hex)
                        val checkColor =
                            QuietReaderPalettes.parseHexColor(BookCoverColorPresets.contrastInkHex(hex))
                        Box(
                            modifier =
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) chrome.accent else chrome.border,
                                        shape = CircleShape,
                                    ).clickable {
                                        customHexInput = hex
                                        onUpdateCoverStyle(coverStyle.copy(colorHex = hex))
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = null,
                                    tint = checkColor,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
                val isHexValid =
                    customHexInput.isBlank() || ReaderSettings.isValidHexColor(customHexInput.trim())
                OutlinedTextField(
                    value = customHexInput,
                    onValueChange = { next ->
                        val cleaned = next.trim().take(7)
                        customHexInput = cleaned
                        if (cleaned.isEmpty()) {
                            onUpdateCoverStyle(coverStyle.copy(colorHex = null))
                        } else if (ReaderSettings.isValidHexColor(cleaned)) {
                            onUpdateCoverStyle(coverStyle.copy(colorHex = cleaned.uppercase()))
                        }
                    },
                    label = { Text(stringResource(UiR.string.book_detail_custom_hex), color = chrome.inkMuted) },
                    placeholder = { Text("#354552", color = chrome.inkMuted.copy(alpha = 0.6f)) },
                    isError = !isHexValid,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = chrome.accent,
                            unfocusedBorderColor = chrome.inkMuted.copy(alpha = 0.36f),
                            focusedTextColor = chrome.ink,
                            unfocusedTextColor = chrome.ink,
                            cursorColor = chrome.accent,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Metadata editing + Refresh metadata
            BookDetailSectionLabel(stringResource(UiR.string.book_detail_metadata_section), chrome)
            QuietGroupCard(chrome = chrome) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text(stringResource(UiR.string.settings_library_item_title), color = chrome.inkMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = chrome.accent,
                            unfocusedBorderColor = chrome.inkMuted.copy(alpha = 0.36f),
                            focusedTextColor = chrome.ink,
                            unfocusedTextColor = chrome.ink,
                            cursorColor = chrome.accent,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = authorInput,
                    onValueChange = { authorInput = it },
                    label = { Text(stringResource(UiR.string.settings_library_item_author), color = chrome.inkMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = chrome.accent,
                            unfocusedBorderColor = chrome.inkMuted.copy(alpha = 0.36f),
                            focusedTextColor = chrome.ink,
                            unfocusedTextColor = chrome.ink,
                            cursorColor = chrome.accent,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onRefreshBook(book.id) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(UiR.string.book_detail_refresh),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = chrome.ink,
                        )
                    }
                    Button(
                        onClick = {
                            onSaveMetadata(
                                book.id,
                                titleInput.trim().ifBlank { null },
                                authorInput.trim().ifBlank { null },
                            )
                        },
                        enabled = metadataDirty,
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = chrome.accent,
                                contentColor = Color.White,
                            ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(UiR.string.action_save))
                    }
                }
            }

            // Collections assignment
            BookDetailSectionLabel(stringResource(UiR.string.nav_collections), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    collections.forEach { collection ->
                        val selected = collection.id in book.collectionIds
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) chrome.accentSoft else chrome.groupBg,
                            border =
                                BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) chrome.accent else chrome.border,
                                ),
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        val next =
                                            if (selected) {
                                                book.collectionIds - collection.id
                                            } else {
                                                book.collectionIds + collection.id
                                            }
                                        onSetCollections(book.id, next)
                                    },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (selected) {
                                    Icon(
                                        Lucide.Check,
                                        contentDescription = null,
                                        tint = chrome.accent,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = collection.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) chrome.accent else chrome.ink,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, chrome.border),
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showCreateCollectionDialog = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Lucide.Plus,
                                contentDescription = null,
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = stringResource(UiR.string.new_collection),
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                            )
                        }
                    }
                }
            }

            // Remove from library
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showRemoveConfirm = true }
                            .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Lucide.Trash2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(UiR.string.library_remove_action),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer(Modifier.height(spacing.md))
        }
    }

    if (showCreateCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showCreateCollectionDialog = false },
            containerColor = chrome.surface,
            title = { Text(stringResource(UiR.string.new_collection), color = chrome.ink) },
            text = {
                OutlinedTextField(
                    value = newCollectionName,
                    onValueChange = { newCollectionName = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(UiR.string.library_collection_name), color = chrome.inkMuted) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newCollectionName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateCollection(trimmed)
                        }
                        newCollectionName = ""
                        showCreateCollectionDialog = false
                    },
                ) {
                    Text(stringResource(UiR.string.action_create), color = chrome.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateCollectionDialog = false }) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                }
            },
        )
    }

    if (showRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            containerColor = chrome.surface,
            title = { Text(stringResource(UiR.string.library_remove_confirm_title), color = chrome.ink) },
            text = {
                Text(
                    stringResource(UiR.string.library_remove_confirm_body, book.effectiveTitle),
                    color = chrome.inkMuted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRemoveConfirm = false
                        onRemoveBook(book.id)
                        onBack()
                    },
                ) {
                    Text(stringResource(UiR.string.action_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun BookDetailSectionLabel(
    text: String,
    chrome: QuietChromeTokens,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = chrome.inkMuted,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}
