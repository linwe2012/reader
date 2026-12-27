package com.linleon.reader.feature.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.BookFormatBadge
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.SourceStateBadge
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookId
import com.linleon.reader.model.LibraryViewMode
import java.lang.ref.WeakReference
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

/**
 * Dedicated per-book detail page opened from the Library.
 * Flat, single-layer editorial layout without nested cards or floating text-field labels.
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
    onDeleteBookFromDisk: (Book) -> Unit = {},
    onRegisterLaunchAnchor: (BookLaunchAnchor) -> Unit = {},
) {
    val spacing = LocalReaderSpacing.current
    val chrome = rememberMaterialQuietChrome()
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
    val activeHex =
        remember(coverStyle.sanitizedColorHex, defaultCoverColor) {
            coverStyle.sanitizedColorHex
                ?: String.format(Locale.US, "#%06X", defaultCoverColor.toArgb() and COLOR_RGB_MASK)
        }
    val isCustomNonPresetColor =
        coverStyle.sanitizedColorHex != null &&
            BookCoverColorPresets.swatches.none { it.equals(coverStyle.sanitizedColorHex, ignoreCase = true) }
    val activeTextHex =
        remember(coverStyle.sanitizedTextColorHex, activeHex) {
            coverStyle.sanitizedTextColorHex ?: BookCoverColorPresets.contrastInkHex(activeHex)
        }
    val isCustomNonPresetTextColor =
        coverStyle.sanitizedTextColorHex != null &&
            BookCoverColorPresets.textSwatches.none { it.equals(coverStyle.sanitizedTextColorHex, ignoreCase = true) }

    var titleInput by remember(book.id.value, book.titleOverride, book.title) {
        mutableStateOf(book.effectiveTitle)
    }
    var authorInput by remember(book.id.value, book.authorOverride, book.author) {
        mutableStateOf(book.effectiveAuthor)
    }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var inspectChannel by remember(book.id.value) { mutableStateOf(PbrInspectChannel.LIT) }
    var targetTiltY by remember(book.id.value) { mutableFloatStateOf(0f) }
    var targetTiltX by remember(book.id.value) { mutableFloatStateOf(0f) }
    val tiltY by animateFloatAsState(
        targetValue = targetTiltY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cover tilt y",
    )
    val tiltX by animateFloatAsState(
        targetValue = targetTiltX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cover tilt x",
    )

    val metadataDirty =
        titleInput.trim() != book.effectiveTitle.trim() ||
            authorInput.trim() != book.effectiveAuthor.trim()
    val hasArtwork = !book.effectiveCoverPath.isNullOrBlank() || book.format.name == "PDF"
    val customCoverEnabled = !hasArtwork || coverStyle.renderMode == BookCoverRenderMode.GENERATED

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
                    .padding(horizontal = 20.dp, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Hero live cover preview + title + primary action directly on page canvas
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val heroModifier =
                    Modifier
                        .width(148.dp)
                        .aspectRatio(0.68f)
                        .graphicsLayer {
                            rotationY = tiltY
                            rotationX = tiltX
                            cameraDistance = 14f * density
                        }.shadow(10.dp, RoundedCornerShape(HERO_COVER_CORNER_DP.dp))
                        .clip(RoundedCornerShape(HERO_COVER_CORNER_DP.dp))
                        .pointerInput(customCoverEnabled) {
                            if (!customCoverEnabled) return@pointerInput
                            detectDragGestures(
                                onDragEnd = {
                                    targetTiltY = 0f
                                    targetTiltX = 0f
                                },
                                onDragCancel = {
                                    targetTiltY = 0f
                                    targetTiltX = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    targetTiltY = (targetTiltY + dragAmount.x * 0.25f).coerceIn(-28f, 28f)
                                    targetTiltX = (targetTiltX - dragAmount.y * 0.16f).coerceIn(-16f, 16f)
                                },
                            )
                        }.onGloballyPositioned { coords ->
                            onRegisterLaunchAnchor(
                                BookLaunchAnchor(
                                    bookId = book.id.value,
                                    mode = LibraryViewMode.GRID,
                                    boundsInRoot = coords.boundsInRoot(),
                                    cornerRadiusDp = HERO_COVER_CORNER_DP,
                                    slot = WeakReference(coords),
                                ),
                            )
                        }
                if (customCoverEnabled) {
                    val autoInk =
                        remember(activeHex) {
                            QuietReaderPalettes.parseHexColor(BookCoverColorPresets.contrastInkHex(activeHex))
                        }
                    val heroInk =
                        coverStyle.sanitizedTextColorHex?.let(QuietReaderPalettes::parseHexColor) ?: autoInk
                    Box(modifier = heroModifier) {
                        PbrBookCoverSurface(
                            book = book,
                            bgColor = activeSwatchColor,
                            fgColor = heroInk,
                            coverStyle = coverStyle,
                            rotationYDegProvider = { tiltY },
                            tiltXDegProvider = { tiltX },
                            inspectChannel = inspectChannel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        listOf(
                            PbrInspectChannel.LIT to UiR.string.cover_pbr_lit,
                            PbrInspectChannel.ALBEDO to UiR.string.cover_pbr_albedo,
                            PbrInspectChannel.ROUGHNESS to UiR.string.cover_pbr_roughness,
                            PbrInspectChannel.METALLIC to UiR.string.cover_pbr_metallic,
                            PbrInspectChannel.NORMAL to UiR.string.cover_pbr_normal,
                        ).forEach { (channel, labelRes) ->
                            QuietChoicePill(
                                label = stringResource(labelRes),
                                selected = inspectChannel == channel,
                                chrome = chrome,
                                onClick = { inspectChannel = channel },
                            )
                        }
                    }
                } else {
                    BookCoverThumbnail(
                        book = book,
                        compact = false,
                        cornerRadius = HERO_COVER_CORNER_DP.dp,
                        coverStyle = coverStyle,
                        modifier = heroModifier,
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                ) {
                    Text(
                        text = book.effectiveTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (book.effectiveAuthor.isNotBlank()) {
                        Text(
                            text = book.effectiveAuthor,
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.inkMuted,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
                    shape = RoundedCornerShape(14.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = chrome.accent,
                            contentColor = Color.White,
                        ),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(
                        imageVector = if (book.isLocallyReadable) Lucide.BookOpen else Lucide.Download,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text =
                            stringResource(
                                if (book.isLocallyReadable) {
                                    UiR.string.book_detail_open
                                } else {
                                    UiR.string.library_download
                                },
                            ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            QuietHairlineDivider(chrome)

            // Cover customization (flat single-layer section)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                BookDetailSectionLabel(stringResource(UiR.string.book_detail_cover_section), chrome)

                if (hasArtwork) {
                    QuietSwitchRow(
                        title = stringResource(UiR.string.book_detail_custom_cover),
                        subtitle = stringResource(UiR.string.book_detail_custom_cover_sub),
                        checked = customCoverEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateCoverStyle(
                                coverStyle.copy(
                                    renderMode =
                                        if (enabled) {
                                            BookCoverRenderMode.GENERATED
                                        } else {
                                            BookCoverRenderMode.AUTO
                                        },
                                ),
                            )
                        },
                        chrome = chrome,
                        fullBleedInCard = false,
                    )
                }

                AnimatedVisibility(
                    visible = customCoverEnabled,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    BookCoverCustomizer(
                        book = book,
                        coverStyle = coverStyle,
                        activeSwatchColor = activeSwatchColor,
                        activeHex = activeHex,
                        activeTextHex = activeTextHex,
                        isCustomNonPresetColor = isCustomNonPresetColor,
                        isCustomNonPresetTextColor = isCustomNonPresetTextColor,
                        chrome = chrome,
                        onUpdateCoverStyle = onUpdateCoverStyle,
                    )
                }
            }

            QuietHairlineDivider(chrome)

            // Metadata editing (flat section with borderless QuietTextInput and static labels above)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                BookDetailSectionLabel(stringResource(UiR.string.book_detail_metadata_section), chrome)
                QuietTextInput(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = stringResource(UiR.string.settings_library_item_title),
                    chrome = chrome,
                    modifier = Modifier.fillMaxWidth(),
                )
                QuietTextInput(
                    value = authorInput,
                    onValueChange = { authorInput = it },
                    label = stringResource(UiR.string.settings_library_item_author),
                    chrome = chrome,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onRefreshBook(book.id) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, chrome.border),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Lucide.RefreshCw,
                            contentDescription = null,
                            tint = chrome.ink,
                            modifier = Modifier.size(15.dp),
                        )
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

            QuietHairlineDivider(chrome)

            // Collections assignment (unified QuietChoicePill flow)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                BookDetailSectionLabel(stringResource(UiR.string.nav_collections), chrome)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    collections.forEach { collection ->
                        val selected = collection.id in book.collectionIds
                        QuietChoicePill(
                            label = collection.name,
                            selected = selected,
                            chrome = chrome,
                            onClick = {
                                val next =
                                    if (selected) {
                                        book.collectionIds - collection.id
                                    } else {
                                        book.collectionIds + collection.id
                                    }
                                onSetCollections(book.id, next)
                            },
                        )
                    }
                    QuietChoicePill(
                        label = "+ ${stringResource(UiR.string.new_collection)}",
                        selected = false,
                        chrome = chrome,
                        onClick = { showCreateCollectionDialog = true },
                    )
                }
            }

            QuietHairlineDivider(chrome)

            // Remove from library / delete from disk (clean flat action rows)
            var showDeleteFromDiskConfirm by remember(book.id.value) { mutableStateOf(false) }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .quietPressHighlight(
                            chrome = chrome,
                            onClick = { showRemoveConfirm = true },
                            cornerRadius = 12.dp,
                            bleedHorizontal = 8.dp,
                        ).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Lucide.Minus,
                    contentDescription = null,
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(UiR.string.library_remove_action),
                    style = MaterialTheme.typography.bodyMedium,
                    color = chrome.ink,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (!book.isRemote || !book.localFilePath.isNullOrBlank()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .quietPressHighlight(
                                chrome = chrome,
                                onClick = { showDeleteFromDiskConfirm = true },
                                cornerRadius = 12.dp,
                                bleedHorizontal = 8.dp,
                            ).padding(vertical = 8.dp),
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
                        text = stringResource(UiR.string.library_delete_from_disk),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (showDeleteFromDiskConfirm) {
                AlertDialog(
                    onDismissRequest = { showDeleteFromDiskConfirm = false },
                    containerColor = chrome.surface,
                    title = {
                        Text(
                            stringResource(UiR.string.library_delete_from_disk_confirm_title),
                            color = chrome.ink,
                        )
                    },
                    text = {
                        Text(
                            stringResource(UiR.string.library_delete_from_disk_confirm_body, book.effectiveTitle),
                            color = chrome.inkMuted,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showDeleteFromDiskConfirm = false
                                onDeleteBookFromDisk(book)
                                onBack()
                            },
                        ) {
                            Text(
                                stringResource(UiR.string.action_delete_permanently),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteFromDiskConfirm = false }) {
                            Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                        }
                    },
                )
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
                QuietTextInput(
                    value = newCollectionName,
                    onValueChange = { newCollectionName = it },
                    placeholder = stringResource(UiR.string.library_collection_name),
                    chrome = chrome,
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
        style = MaterialTheme.typography.titleSmall,
        color = chrome.ink,
        fontWeight = FontWeight.SemiBold,
    )
}

private const val HERO_COVER_CORNER_DP = 12f
private const val COLOR_RGB_MASK = 0xFFFFFF
