package com.linleon.reader.feature.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.BookFormatBadge
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietHsvColorPicker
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
import com.linleon.reader.model.BookCoverMaterial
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
    var showCustomColorPicker by remember(book.id.value) { mutableStateOf(false) }
    var showCustomTextColorPicker by remember(book.id.value) { mutableStateOf(false) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }
    var showRemoveConfirm by remember { mutableStateOf(false) }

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
                BookCoverThumbnail(
                    book = book,
                    compact = false,
                    cornerRadius = HERO_COVER_CORNER_DP.dp,
                    coverStyle = coverStyle,
                    modifier =
                        Modifier
                            .width(148.dp)
                            .aspectRatio(0.68f)
                            .shadow(10.dp, RoundedCornerShape(HERO_COVER_CORNER_DP.dp))
                            .clip(RoundedCornerShape(HERO_COVER_CORNER_DP.dp))
                            .onGloballyPositioned { coords ->
                                onRegisterLaunchAnchor(
                                    BookLaunchAnchor(
                                        bookId = book.id.value,
                                        mode = LibraryViewMode.GRID,
                                        boundsInRoot = coords.boundsInRoot(),
                                        cornerRadiusDp = HERO_COVER_CORNER_DP,
                                        slot = WeakReference(coords),
                                    ),
                                )
                            },
                )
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
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(UiR.string.book_detail_material),
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                                .background(if (selected) chrome.card else chrome.groupBg)
                                                .border(
                                                    width = if (selected) 1.5.dp else 1.dp,
                                                    color = if (selected) chrome.accent else chrome.borderSubtle,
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
                                            color = if (selected) chrome.ink else chrome.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(UiR.string.book_detail_cover_color),
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                QuietChoicePill(
                                    label = stringResource(UiR.string.book_detail_color_default),
                                    selected = coverStyle.sanitizedColorHex == null && !showCustomColorPicker,
                                    chrome = chrome,
                                    onClick = {
                                        showCustomColorPicker = false
                                        onUpdateCoverStyle(coverStyle.copy(colorHex = null))
                                    },
                                )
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
                                QuietChoicePill(
                                    label = stringResource(UiR.string.theme_studio_tab_custom),
                                    selected = showCustomColorPicker || isCustomNonPresetColor,
                                    chrome = chrome,
                                    onClick = { showCustomColorPicker = !showCustomColorPicker },
                                )
                            }
                            AnimatedVisibility(
                                visible = showCustomColorPicker,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                QuietHsvColorPicker(
                                    hexColor = activeHex,
                                    chrome = chrome,
                                    onColorChange = { nextHex ->
                                        onUpdateCoverStyle(coverStyle.copy(colorHex = nextHex))
                                    },
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(UiR.string.book_detail_text_color),
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                QuietChoicePill(
                                    label = stringResource(UiR.string.book_detail_color_default),
                                    selected = coverStyle.sanitizedTextColorHex == null && !showCustomTextColorPicker,
                                    chrome = chrome,
                                    onClick = {
                                        showCustomTextColorPicker = false
                                        onUpdateCoverStyle(coverStyle.copy(textColorHex = null))
                                    },
                                )
                                BookCoverColorPresets.textSwatches.forEach { hex ->
                                    val selected = coverStyle.sanitizedTextColorHex.equals(hex, ignoreCase = true)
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
                                                    onUpdateCoverStyle(coverStyle.copy(textColorHex = hex))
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
                                QuietChoicePill(
                                    label = stringResource(UiR.string.theme_studio_tab_custom),
                                    selected = showCustomTextColorPicker || isCustomNonPresetTextColor,
                                    chrome = chrome,
                                    onClick = { showCustomTextColorPicker = !showCustomTextColorPicker },
                                )
                            }
                            AnimatedVisibility(
                                visible = showCustomTextColorPicker,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                QuietHsvColorPicker(
                                    hexColor = activeTextHex,
                                    chrome = chrome,
                                    onColorChange = { nextHex ->
                                        onUpdateCoverStyle(coverStyle.copy(textColorHex = nextHex))
                                    },
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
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

            // Remove from library (clean flat action row)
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
