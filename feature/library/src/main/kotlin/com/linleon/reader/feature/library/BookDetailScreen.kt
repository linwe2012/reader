package com.linleon.reader.feature.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.BookFormatBadge
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.SourceStateBadge
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverFitMode
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookId
import com.linleon.reader.model.CoverLightConfig
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import com.linleon.reader.core.ui.R as UiR

/**
 * Dedicated per-book detail page opened from the Library.
 * Flat, single-layer editorial layout with a sticky book cover stage that docks to the top
 * as the title bar scrolls away, keeping live cover previews visible while editing below.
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
    developerOptionsEnabled: Boolean = false,
    showPbrVisuals: Boolean = true,
    isHeroHidden: Boolean = false,
    onRegisterLaunchAnchor: (BookLaunchAnchor) -> Unit = {},
    onBeginScrubOpen: (Book) -> Unit = {},
    onUpdateScrubOpen: (Float) -> Unit = {},
    onEndScrubOpen: (Boolean) -> Unit = {},
    bookmarkCount: Int = 0,
    bookProgress: Double = 0.0,
    spineShowFormat: Boolean = true,
    spineShowRibbons: Boolean = true,
    lightConfig: CoverLightConfig = LocalCoverLightConfig.current,
    onUpdateLightConfig: (CoverLightConfig) -> Unit = {},
    pomEnabled: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    val chrome = rememberMaterialQuietChrome()
    val bgColor = MaterialTheme.colorScheme.background
    val localDensity = LocalDensity.current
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
    val pbrInspectorVisible = developerOptionsEnabled && showPbrVisuals
    var inspectChannel by remember(book.id.value) { mutableStateOf(PbrInspectChannel.LIT) }
    var liveLightConfig by remember(lightConfig) { mutableStateOf(lightConfig) }
    LaunchedEffect(pbrInspectorVisible) {
        if (!pbrInspectorVisible) {
            inspectChannel = PbrInspectChannel.LIT
            liveLightConfig = lightConfig
        }
    }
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
    val previewBook =
        remember(book, titleInput, authorInput) {
            book.copy(
                titleOverride = titleInput.trim().ifBlank { null },
                authorOverride = authorInput.trim().ifBlank { null },
            )
        }

    val scrollState = rememberScrollState()
    val isImeVisible = WindowInsets.ime.getBottom(localDensity) > 0
    val imeFraction by animateFloatAsState(
        targetValue = if (isImeVisible) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "cover ime compact",
    )
    val topBarHeightPx = with(localDensity) { TOP_BAR_HEIGHT_DP.toPx() }
    val separatorThresholdPx = with(localDensity) { SEPARATOR_REVEAL_SCROLL_DP.toPx() }
    val scrollPx = scrollState.value.toFloat()
    val titleScrollOffsetPx = scrollPx.coerceAtMost(topBarHeightPx)
    val dockFraction = (scrollPx / topBarHeightPx).coerceIn(0f, 1f)
    val titleAlpha = (1f - dockFraction * 1.35f).coerceIn(0f, 1f)
    val separatorAlpha = (scrollPx / separatorThresholdPx).coerceIn(0f, 1f)
    val topBarSpacerDp = with(localDensity) { (topBarHeightPx - titleScrollOffsetPx).coerceAtLeast(0f).toDp() }
    val scrollDrivenCoverWidth = lerp(COVER_EXPANDED_WIDTH_DP, COVER_DOCKED_WIDTH_DP, dockFraction)
    val coverWidth = lerp(scrollDrivenCoverWidth, COVER_IME_WIDTH_DP, imeFraction)

    val defaultExpandedStagePx =
        with(localDensity) {
            (230.dp + if (customCoverEnabled && pbrInspectorVisible) 44.dp else 0.dp).roundToPx()
        }
    var expandedStageHeightPx by remember(book.id.value, customCoverEnabled, pbrInspectorVisible) {
        mutableIntStateOf(defaultExpandedStagePx)
    }
    val expandedStageHeightDp = with(localDensity) { expandedStageHeightPx.toDp() }
    val isDark = LocalReaderIsDark.current
    val scope = rememberCoroutineScope()
    val turnProgress = remember(book.id.value) { Animatable(0f) }
    val frontOverDragDeg = remember(book.id.value) { Animatable(0f) }
    val turnDragDistancePx = with(localDensity) { coverWidth.toPx() }.coerceAtLeast(1f)
    val flingVelocityPx = with(localDensity) { HERO_FLING_VELOCITY_DP_PER_SEC.dp.toPx() }
    val coverWidthPx = with(localDensity) { coverWidth.toPx() }
    val coverHeightDp = coverWidth / 0.68f
    val spineWidthDp = coverWidth * (HERO_SPINE_WIDTH_DP / HERO_COVER_WIDTH_DP)
    val spineWidthPx = with(localDensity) { spineWidthDp.toPx() }
    val spineRestHingeX = (coverWidthPx + spineWidthPx) * 0.5f

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(bgColor),
    ) {
        // Layer 1: Scrollable detail content gliding underneath the sticky cover stage
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Top clearance matching expanded title bar + cover stage, followed by title/actions
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.height(TOP_BAR_HEIGHT_DP + expandedStageHeightDp))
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

                    AnimatedVisibility(
                        visible = !customCoverEnabled,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(UiR.string.cover_fit_mode_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                listOf(
                                    BookCoverFitMode.AUTO to UiR.string.cover_fit_auto,
                                    BookCoverFitMode.FIT to UiR.string.cover_fit_fit,
                                    BookCoverFitMode.COVER to UiR.string.cover_fit_cover,
                                    BookCoverFitMode.EDGE_FILL to UiR.string.cover_fit_edge_fill,
                                    BookCoverFitMode.BLUR_FILL to UiR.string.cover_fit_blur_fill,
                                ).forEach { (mode, labelRes) ->
                                    QuietChoicePill(
                                        label = stringResource(labelRes),
                                        selected = coverStyle.artworkFitMode == mode,
                                        chrome = chrome,
                                        onClick = { onUpdateCoverStyle(coverStyle.copy(artworkFitMode = mode)) },
                                    )
                                }
                            }
                        }
                    }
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
                        onSpineTabSelectedChanged = { isSpineTab ->
                            scope.launch {
                                turnProgress.animateTo(if (isSpineTab) 1f else 0f, HERO_SNAP_SPRING)
                            }
                        },
                    )
                }

                AnimatedVisibility(
                    visible = pbrInspectorVisible && customCoverEnabled,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BookDetailSectionLabel(stringResource(UiR.string.cover_light_section), chrome)
                            if (liveLightConfig.sanitized() != CoverLightConfig.DEFAULT) {
                                TextButton(
                                    onClick = {
                                        liveLightConfig = CoverLightConfig.DEFAULT
                                        onUpdateLightConfig(CoverLightConfig.DEFAULT)
                                    },
                                ) {
                                    Text(
                                        text = stringResource(UiR.string.cover_light_reset),
                                        color = chrome.accent,
                                    )
                                }
                            }
                        }
                        CoverLightSliderRow(
                            label = stringResource(UiR.string.cover_light_x),
                            value = liveLightConfig.x,
                            valueRange = CoverLightConfig.MIN_XY..CoverLightConfig.MAX_XY,
                            formattedValue = String.format(Locale.US, "%+.2f", liveLightConfig.x),
                            chrome = chrome,
                            onValueChange = { liveLightConfig = liveLightConfig.copy(x = it) },
                            onValueChangeFinished = { onUpdateLightConfig(liveLightConfig.sanitized()) },
                        )
                        CoverLightSliderRow(
                            label = stringResource(UiR.string.cover_light_y),
                            value = liveLightConfig.y,
                            valueRange = CoverLightConfig.MIN_XY..CoverLightConfig.MAX_XY,
                            formattedValue = String.format(Locale.US, "%+.2f", liveLightConfig.y),
                            chrome = chrome,
                            onValueChange = { liveLightConfig = liveLightConfig.copy(y = it) },
                            onValueChangeFinished = { onUpdateLightConfig(liveLightConfig.sanitized()) },
                        )
                        CoverLightSliderRow(
                            label = stringResource(UiR.string.cover_light_z),
                            value = liveLightConfig.z,
                            valueRange = CoverLightConfig.MIN_Z..CoverLightConfig.MAX_Z,
                            formattedValue = String.format(Locale.US, "%.2f", liveLightConfig.z),
                            chrome = chrome,
                            onValueChange = { liveLightConfig = liveLightConfig.copy(z = it) },
                            onValueChangeFinished = { onUpdateLightConfig(liveLightConfig.sanitized()) },
                        )
                        CoverLightSliderRow(
                            label = stringResource(UiR.string.cover_light_intensity),
                            value = liveLightConfig.intensity,
                            valueRange = CoverLightConfig.MIN_INTENSITY..CoverLightConfig.MAX_INTENSITY,
                            formattedValue = String.format(Locale.US, "%.2f", liveLightConfig.intensity),
                            chrome = chrome,
                            onValueChange = { liveLightConfig = liveLightConfig.copy(intensity = it) },
                            onValueChangeFinished = { onUpdateLightConfig(liveLightConfig.sanitized()) },
                        )
                        CoverLightSliderRow(
                            label = stringResource(UiR.string.cover_light_warmth),
                            value = liveLightConfig.warmth,
                            valueRange = 0f..1f,
                            formattedValue = "${(liveLightConfig.warmth * 100).toInt()}%",
                            chrome = chrome,
                            onValueChange = { liveLightConfig = liveLightConfig.copy(warmth = it) },
                            onValueChangeFinished = { onUpdateLightConfig(liveLightConfig.sanitized()) },
                        )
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
                val displayPath = remember(book) { resolveBookDisplayPath(book) }
                if (displayPath != null) {
                    BookDetailFilePathRow(
                        path = displayPath,
                        chrome = chrome,
                    )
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
                QuietAlertDialog(
                    onDismissRequest = { showDeleteFromDiskConfirm = false },
                    chrome = chrome,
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

        // Layer 2: Sticky book cover stage + progressive hairline and downward fade transition
        Column(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.statusBarsIgnoringVisibility)
                        .background(bgColor),
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(topBarSpacerDp)
                        .background(bgColor),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(bgColor)
                        .onSizeChanged { size ->
                            if (scrollState.value == 0 && !isImeVisible && size.height > 0) {
                                expandedStageHeightPx = size.height
                            }
                        }.padding(
                            top = lerp(4.dp, 8.dp, dockFraction),
                            bottom = lerp(4.dp, 12.dp, dockFraction),
                        ).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val latestBook by rememberUpdatedState(book)
                val latestOnOpenBook by rememberUpdatedState(onOpenBook)
                val latestOnBeginScrubOpen by rememberUpdatedState(onBeginScrubOpen)
                val latestOnUpdateScrubOpen by rememberUpdatedState(onUpdateScrubOpen)
                val latestOnEndScrubOpen by rememberUpdatedState(onEndScrubOpen)
                val latestCustomCoverEnabled by rememberUpdatedState(customCoverEnabled)
                val scrubDistancePx = with(localDensity) { HERO_SCRUB_OPEN_DISTANCE_DP.toPx() }
                val spineShape =
                    RoundedCornerShape(
                        topStart = 5.dp,
                        topEnd = 5.dp,
                        bottomStart = 1.dp,
                        bottomEnd = 1.dp,
                    )
                val coverShape = RoundedCornerShape(HERO_COVER_CORNER_DP.dp)
                val latestTurnDragPx by rememberUpdatedState(turnDragDistancePx)
                val heroStageModifier =
                    Modifier
                        .size(width = coverWidth, height = coverHeightDp)
                        .graphicsLayer {
                            alpha = if (isHeroHidden) 0f else 1f
                            clip = false
                        }.pointerInput(book.id.value, scrubDistancePx, flingVelocityPx) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, down.position)
                                val dragStartTurn = turnProgress.value
                                val dragStartedAtFront = dragStartTurn <= HERO_FRONT_SETTLED_EPSILON
                                var mode = 0 // 0 = tap/undecided, 1 = scrub-open, 2 = pbr-tilt, 3 = spine-turn
                                var totalDx = 0f
                                var totalDy = 0f
                                var lastProgress = 0f
                                var completed = false

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        completed = !change.isConsumed
                                        break
                                    }
                                    val delta = change.positionChange()
                                    if (delta == Offset.Zero) continue
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    totalDx += delta.x
                                    totalDy += delta.y

                                    when (mode) {
                                        0 -> {
                                            if (hypot(totalDx, totalDy) > touchSlop) {
                                                val isHorizontal =
                                                    abs(totalDx) >= abs(totalDy) * HERO_SCRUB_HORIZONTAL_BIAS
                                                val isLeftScrubOpen =
                                                    dragStartedAtFront &&
                                                        latestBook.isLocallyReadable &&
                                                        totalDx < 0f &&
                                                        isHorizontal
                                                val isSpineTurn =
                                                    isHorizontal &&
                                                        ((dragStartedAtFront && totalDx > 0f) || !dragStartedAtFront)
                                                if (isLeftScrubOpen) {
                                                    mode = 1
                                                    targetTiltY = 0f
                                                    targetTiltX = 0f
                                                    latestOnBeginScrubOpen(latestBook)
                                                    lastProgress = (-totalDx / scrubDistancePx).coerceIn(0f, 1f)
                                                    latestOnUpdateScrubOpen(lastProgress)
                                                    change.consume()
                                                } else if (isSpineTurn) {
                                                    mode = 3
                                                    targetTiltY = 0f
                                                    targetTiltX = 0f
                                                    val rawTurn = dragStartTurn + (totalDx / latestTurnDragPx)
                                                    val clamped = rawTurn.coerceIn(0f, 1f)
                                                    scope.launch {
                                                        frontOverDragDeg.snapTo(0f)
                                                        turnProgress.snapTo(clamped)
                                                    }
                                                    change.consume()
                                                } else if (latestCustomCoverEnabled && dragStartedAtFront) {
                                                    mode = 2
                                                    targetTiltY = (targetTiltY + delta.x * 0.25f).coerceIn(-28f, 28f)
                                                    targetTiltX = (targetTiltX - delta.y * 0.16f).coerceIn(-16f, 16f)
                                                    change.consume()
                                                } else {
                                                    break
                                                }
                                            }
                                        }
                                        1 -> {
                                            lastProgress = (-totalDx / scrubDistancePx).coerceIn(0f, 1f)
                                            latestOnUpdateScrubOpen(lastProgress)
                                            change.consume()
                                        }
                                        2 -> {
                                            targetTiltY = (targetTiltY + delta.x * 0.25f).coerceIn(-28f, 28f)
                                            targetTiltX = (targetTiltX - delta.y * 0.16f).coerceIn(-16f, 16f)
                                            change.consume()
                                        }
                                        3 -> {
                                            val rawTurn = dragStartTurn + (totalDx / latestTurnDragPx)
                                            val clamped = rawTurn.coerceIn(0f, 1f)
                                            scope.launch {
                                                frontOverDragDeg.snapTo(0f)
                                                turnProgress.snapTo(clamped)
                                            }
                                            change.consume()
                                        }
                                    }
                                }

                                when (mode) {
                                    0 -> {
                                        if (completed) {
                                            if (turnProgress.value >= 0.5f) {
                                                scope.launch { turnProgress.animateTo(0f, HERO_SNAP_SPRING) }
                                            } else if (latestBook.isLocallyReadable) {
                                                latestOnOpenBook(latestBook)
                                            }
                                        }
                                    }
                                    1 -> {
                                        val velocityX = velocityTracker.calculateVelocity().x
                                        val shouldCommit =
                                            completed &&
                                                (
                                                    lastProgress >= HERO_SCRUB_COMMIT_THRESHOLD ||
                                                        velocityX <= HERO_SCRUB_FLING_VELOCITY_PX
                                                )
                                        latestOnEndScrubOpen(shouldCommit)
                                    }
                                    2 -> {
                                        targetTiltY = 0f
                                        targetTiltX = 0f
                                    }
                                    3 -> {
                                        val velocityX = velocityTracker.calculateVelocity().x
                                        val action =
                                            resolveBookHeroReleaseAction(
                                                turnProgress = turnProgress.value,
                                                startedAtFront = false,
                                                cumulativeDragX = totalDx,
                                                velocityX = velocityX,
                                                openSwipeThresholdPx = scrubDistancePx,
                                                flingVelocityPx = flingVelocityPx,
                                                canOpenBook = false,
                                            )
                                        scope.launch {
                                            frontOverDragDeg.animateTo(0f, HERO_SNAP_SPRING)
                                            val target =
                                                if (action == BookHeroReleaseAction.SNAP_SPINE) 1f else 0f
                                            turnProgress.animateTo(target, HERO_SNAP_SPRING)
                                        }
                                    }
                                }
                            }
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
                Box(modifier = heroStageModifier, contentAlignment = Alignment.TopStart) {
                    // Sibling 1: Upright book spine hinged on its right edge (rotates -90° -> 0°).
                    Box(
                        modifier =
                            Modifier
                                .size(width = spineWidthDp, height = coverHeightDp)
                                .graphicsLayer {
                                    val t = turnProgress.value.coerceIn(0f, 1f)
                                    val hingeX = spineRestHingeX * t
                                    val spineAngle = 90f * t - 90f
                                    clip = false
                                    cameraDistance = HERO_CAMERA_DIST_MULT * density
                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                    translationX = hingeX - spineWidthPx
                                    rotationY = spineAngle
                                    alpha =
                                        if (t <= 0.01f) {
                                            0f
                                        } else {
                                            ((t * 90f) / HERO_EDGE_FADE_DEG).coerceIn(0f, 1f)
                                        }
                                    shadowElevation = 0f
                                },
                    ) {
                        BookSpineFace(
                            book = book,
                            height = coverHeightDp,
                            progress = bookProgress,
                            showFormat = spineShowFormat,
                            isDark = isDark,
                            bookmarkCount = bookmarkCount,
                            showBookmarkRibbons = spineShowRibbons,
                            spineWidth = spineWidthDp,
                            coverStyle = coverStyle,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .clip(spineShape)
                                    .graphicsLayer {
                                        alpha = (1f - turnProgress.value.coerceIn(0f, 1f)) * 0.42f
                                    }.background(Color.Black),
                        )
                    }

                    // Sibling 2: Front cover hinged on its left edge (rotates 0° -> +90° on right swipe).
                    Box(
                        modifier =
                            Modifier
                                .size(width = coverWidth, height = coverHeightDp)
                                .graphicsLayer {
                                    val t = turnProgress.value.coerceIn(0f, 1f)
                                    val hingeX = spineRestHingeX * t
                                    val angle = 90f * t + frontOverDragDeg.value + tiltY
                                    cameraDistance = HERO_CAMERA_DIST_MULT * density
                                    transformOrigin = if (t > 0.001f) TransformOrigin(0f, 0.5f) else TransformOrigin.Center
                                    translationX = hingeX
                                    rotationY = angle
                                    rotationX = if (t > 0.001f) 0f else tiltX
                                    alpha =
                                        if (t >= 0.99f) {
                                            0f
                                        } else {
                                            ((90f - angle.coerceAtLeast(0f)) / HERO_EDGE_FADE_DEG).coerceIn(0f, 1f)
                                        }
                                    shadowElevation =
                                        lerp(10.dp, 7.dp, dockFraction).toPx() * (1f - (t / 0.12f)).coerceIn(0f, 1f)
                                    shape = coverShape
                                    clip = true
                                }.clip(coverShape),
                    ) {
                        if (customCoverEnabled) {
                            val autoInk =
                                remember(activeHex) {
                                    QuietReaderPalettes.parseHexColor(BookCoverColorPresets.contrastInkHex(activeHex))
                                }
                            val heroInk =
                                coverStyle.sanitizedTextColorHex?.let(QuietReaderPalettes::parseHexColor) ?: autoInk
                            PbrBookCoverSurface(
                                book = previewBook,
                                bgColor = activeSwatchColor,
                                fgColor = heroInk,
                                coverStyle = coverStyle,
                                highRes = true,
                                rotationYDegProvider = {
                                    90f * turnProgress.value.coerceIn(0f, 1f) + frontOverDragDeg.value + tiltY
                                },
                                tiltXDegProvider = { if (turnProgress.value > 0.001f) 0f else tiltX },
                                liveWeightProvider = {
                                    if (inspectChannel != PbrInspectChannel.LIT || liveLightConfig != lightConfig ||
                                        turnProgress.value > 0.001f
                                    ) {
                                        1f
                                    } else {
                                        pbrSmoothstep(0f, 8f, hypot(tiltY, tiltX))
                                    }
                                },
                                inspectChannel = inspectChannel,
                                lightConfig = lightConfig,
                                liveLightOverride = liveLightConfig,
                                pomEnabled = pomEnabled,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            BookCoverThumbnail(
                                book = previewBook,
                                compact = false,
                                cornerRadius = HERO_COVER_CORNER_DP.dp,
                                coverStyle = coverStyle,
                                maxDimPxOverride = DETAIL_COVER_MAX_DIM_PX,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                if (customCoverEnabled) {
                    AnimatedVisibility(
                        visible = pbrInspectorVisible && !isImeVisible,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                PbrInspectChannel.LIT to UiR.string.cover_pbr_lit,
                                PbrInspectChannel.ALBEDO to UiR.string.cover_pbr_albedo,
                                PbrInspectChannel.ROUGHNESS to UiR.string.cover_pbr_roughness,
                                PbrInspectChannel.METALLIC to UiR.string.cover_pbr_metallic,
                                PbrInspectChannel.NORMAL to UiR.string.cover_pbr_normal,
                                PbrInspectChannel.DEPTH to UiR.string.cover_pbr_depth,
                            ).forEach { (channel, labelRes) ->
                                QuietChoicePill(
                                    label = stringResource(labelRes),
                                    selected = inspectChannel == channel,
                                    chrome = chrome,
                                    onClick = { inspectChannel = channel },
                                )
                            }
                        }
                    }
                }
            }
            // Soft downward gradient fade separating pinned cover from scrolling body
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        bgColor.copy(alpha = 0.90f * separatorAlpha),
                                        bgColor.copy(alpha = 0f),
                                    ),
                            ),
                        ),
            )
        }

        // Layer 3: Top bar — title scrolls up & fades away while Back stays pinned in top-left
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                    .height(TOP_BAR_HEIGHT_DP),
        ) {
            if (titleAlpha > 0.01f) {
                Text(
                    text = stringResource(UiR.string.book_detail_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 60.dp, end = 20.dp)
                            .graphicsLayer {
                                translationY = -titleScrollOffsetPx
                                alpha = titleAlpha
                            }.clickable(
                                enabled = titleAlpha > 0.05f,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onBack,
                            ).padding(vertical = 10.dp),
                )
            }
            ReaderBackButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Icon(
                    Lucide.ArrowLeft,
                    contentDescription = stringResource(UiR.string.action_back),
                    tint = chrome.ink,
                )
            }
        }
    }

    if (showCreateCollectionDialog) {
        QuietAlertDialog(
            onDismissRequest = { showCreateCollectionDialog = false },
            chrome = chrome,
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
        QuietAlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            chrome = chrome,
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
private fun BookDetailFilePathRow(
    path: String,
    chrome: QuietChromeTokens,
) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(path) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500L)
            copied = false
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Text(
            text = stringResource(UiR.string.book_detail_file_path),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .quietPressHighlight(
                        chrome = chrome,
                        onClick = {
                            clipboardManager.setText(AnnotatedString(path))
                            copied = true
                        },
                        cornerRadius = 12.dp,
                        bleedHorizontal = 6.dp,
                    ).padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = path,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = chrome.ink,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (copied) Lucide.Check else Lucide.Copy,
                contentDescription =
                    stringResource(
                        if (copied) UiR.string.book_detail_path_copied else UiR.string.action_copy,
                    ),
                tint = if (copied) chrome.accent else chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

internal fun resolveBookDisplayPath(book: Book): String? {
    book.localFilePath?.takeIf { it.isNotBlank() }?.let { return it }
    if (book.isRemote) {
        book.remotePath?.takeIf { it.isNotBlank() }?.let { return it }
    }
    val rawUri = book.sourceUri.trim()
    if (rawUri.isEmpty()) return null
    if (rawUri.startsWith("file://", ignoreCase = true)) {
        val withoutScheme = rawUri.removePrefix("file://").substringBefore('?').substringBefore('#')
        return runCatching { URLDecoder.decode(withoutScheme, "UTF-8") }.getOrDefault(withoutScheme)
    }
    if (rawUri.startsWith("content://com.android.externalstorage.documents/", ignoreCase = true)) {
        val docMarker = "/document/"
        val markerIdx = rawUri.indexOf(docMarker)
        if (markerIdx >= 0) {
            val encodedDocId =
                rawUri
                    .substring(markerIdx + docMarker.length)
                    .substringBefore('?')
                    .substringBefore('#')
            val docId = runCatching { URLDecoder.decode(encodedDocId, "UTF-8") }.getOrDefault(encodedDocId)
            val colonIdx = docId.indexOf(':')
            if (colonIdx > 0) {
                val volume = docId.substring(0, colonIdx)
                val relativePath = docId.substring(colonIdx + 1).trimStart('/')
                val root =
                    if (volume.equals("primary", ignoreCase = true)) {
                        "/storage/emulated/0"
                    } else {
                        "/storage/$volume"
                    }
                return if (relativePath.isEmpty()) root else "$root/$relativePath"
            }
        }
    }
    return rawUri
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

@Composable
private fun CoverLightSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    formattedValue: String,
    chrome: QuietChromeTokens,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
            Text(
                text = formattedValue,
                style = MaterialTheme.typography.labelMedium,
                color = chrome.ink,
            )
        }
        QuietThinSlider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            chrome = chrome,
        )
    }
}

private val TOP_BAR_HEIGHT_DP = 56.dp
private val COVER_EXPANDED_WIDTH_DP = 148.dp
private val COVER_DOCKED_WIDTH_DP = 114.dp
private val COVER_IME_WIDTH_DP = 68.dp
private val SEPARATOR_REVEAL_SCROLL_DP = 28.dp
private val HERO_SCRUB_OPEN_DISTANCE_DP = 220.dp
private const val HERO_SCRUB_HORIZONTAL_BIAS = 1.15f
private const val HERO_SCRUB_COMMIT_THRESHOLD = 0.30f
private const val HERO_SCRUB_FLING_VELOCITY_PX = -750f

internal enum class BookHeroReleaseAction {
    SNAP_FRONT,
    SNAP_SPINE,
    OPEN_BOOK,
}

internal fun resolveBookHeroReleaseAction(
    turnProgress: Float,
    startedAtFront: Boolean,
    cumulativeDragX: Float,
    velocityX: Float,
    openSwipeThresholdPx: Float,
    flingVelocityPx: Float,
    canOpenBook: Boolean,
): BookHeroReleaseAction {
    if (startedAtFront && canOpenBook && (cumulativeDragX <= -openSwipeThresholdPx || velocityX <= -flingVelocityPx)) {
        return BookHeroReleaseAction.OPEN_BOOK
    }
    return when {
        velocityX >= flingVelocityPx -> BookHeroReleaseAction.SNAP_SPINE
        velocityX <= -flingVelocityPx -> BookHeroReleaseAction.SNAP_FRONT
        turnProgress >= 0.5f -> BookHeroReleaseAction.SNAP_SPINE
        else -> BookHeroReleaseAction.SNAP_FRONT
    }
}

private const val HERO_COVER_CORNER_DP = 12f
private const val HERO_COVER_WIDTH_DP = 148f
private const val HERO_SPINE_WIDTH_DP = 46f
private const val HERO_CAMERA_DIST_MULT = 16f
private const val HERO_EDGE_FADE_DEG = 12f
private const val HERO_FRONT_SETTLED_EPSILON = 0.04f
private const val HERO_FLING_VELOCITY_DP_PER_SEC = 520f
private val HERO_SNAP_SPRING = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
private const val COLOR_RGB_MASK = 0xFFFFFF
