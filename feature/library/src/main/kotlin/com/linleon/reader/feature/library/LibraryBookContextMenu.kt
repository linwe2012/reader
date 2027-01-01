package com.linleon.reader.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietGlassLensBackdropState
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietModalSheet
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.quietClearLiquidGlassPanel
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import com.linleon.reader.core.ui.R as UiR

/** Pure selection state backing Library multi-select mode. */
internal data class LibrarySelectionState(
    val isActive: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
) {
    val count: Int get() = selectedIds.size
    val canOpenDetails: Boolean get() = selectedIds.size == 1
    val canAct: Boolean get() = selectedIds.isNotEmpty()
}

internal enum class CollectionMembership {
    NONE,
    PARTIAL,
    ALL,
}

internal fun enterMultiSelectWith(bookId: String): LibrarySelectionState =
    LibrarySelectionState(isActive = true, selectedIds = setOf(bookId))

internal fun resolveSelectedLibraryBooks(
    state: LibraryUiState,
    selectedIds: Set<String>,
): List<Book> = state.allBooks.filter { it.id.value in selectedIds }

internal fun toggleBookSelection(
    state: LibrarySelectionState,
    bookId: String,
): LibrarySelectionState {
    val next = if (bookId in state.selectedIds) state.selectedIds - bookId else state.selectedIds + bookId
    return state.copy(selectedIds = next)
}

internal fun toggleSelectAll(
    state: LibrarySelectionState,
    visibleBookIds: List<String>,
): LibrarySelectionState {
    val visibleSet = visibleBookIds.toSet()
    val allSelected = visibleSet.isNotEmpty() && visibleSet.all { it in state.selectedIds }
    val next = if (allSelected) state.selectedIds - visibleSet else state.selectedIds + visibleSet
    return state.copy(selectedIds = next)
}

internal fun collectionMembershipFor(
    books: List<Book>,
    collectionId: String,
): CollectionMembership {
    if (books.isEmpty()) return CollectionMembership.NONE
    val matched = books.count { collectionId in it.collectionIds }
    return when (matched) {
        0 -> CollectionMembership.NONE
        books.size -> CollectionMembership.ALL
        else -> CollectionMembership.PARTIAL
    }
}

internal fun computeBatchCollectionAssignment(
    currentCollectionIds: Set<String>,
    collectionId: String,
    assign: Boolean,
): Set<String> = if (assign) currentCollectionIds + collectionId else currentCollectionIds - collectionId

/** Geometry and display metadata captured when the user long-presses a book. */
internal data class BookContextMenuAnchor(
    val book: Book,
    val mode: LibraryViewMode,
    val coverBoundsInRoot: Rect,
    val rowBoundsInRoot: Rect? = null,
    val cornerRadiusDp: Float = 10f,
    val bookmarkCount: Int = 0,
    val progress: Double = 0.0,
    val showFormat: Boolean = true,
    val showRibbons: Boolean = true,
    val coverStyle: BookCoverStyle = BookCoverStyle(),
)

private data class ContextMenuPalette(
    val scrim: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val menuBg: Color,
    val menuBorder: Color,
    val divider: Color,
    val badgeBg: Color,
    val badgeFg: Color,
    val goldAccent: Color,
    val selectAccent: Color,
    val dangerAccent: Color,
    val dismissBg: Color,
    val dismissBorder: Color,
)

@Composable
private fun rememberContextMenuPalette(isDark: Boolean): ContextMenuPalette {
    val scheme = MaterialTheme.colorScheme
    return remember(isDark, scheme) {
        if (isDark) {
            ContextMenuPalette(
                scrim = Color.Black.copy(alpha = 0.64f),
                cardBg = Color(0xFF282C34),
                cardBorder = Color.White.copy(alpha = 0.11f),
                menuBg = Color(0xFF1E2229).copy(alpha = 0.94f),
                menuBorder = Color.White.copy(alpha = 0.12f),
                divider = Color.White.copy(alpha = 0.08f),
                badgeBg = Color(0xFF3A3328),
                badgeFg = Color(0xFFDFC69B),
                goldAccent = Color(0xFFC4A87B),
                selectAccent = Color(0xFF6BB8F2),
                dangerAccent = Color(0xFFE06C65),
                dismissBg = Color(0xFF282C34),
                dismissBorder = Color.White.copy(alpha = 0.14f),
            )
        } else {
            ContextMenuPalette(
                scrim = Color(0xFF1E1A16).copy(alpha = 0.42f),
                cardBg = scheme.surface,
                cardBorder = scheme.outlineVariant,
                menuBg = scheme.surface.copy(alpha = 0.97f),
                menuBorder = scheme.outlineVariant,
                divider = scheme.outlineVariant.copy(alpha = 0.7f),
                badgeBg = scheme.secondaryContainer,
                badgeFg = scheme.onSecondaryContainer,
                goldAccent = Color(0xFF8C6B3B),
                selectAccent = Color(0xFF25689D),
                dangerAccent = scheme.error,
                dismissBg = scheme.surface,
                dismissBorder = scheme.outlineVariant,
            )
        }
    }
}

/**
 * Floating long-press context menu overlay with mode-specific entrance & reverse dismiss motion:
 * - Grid: cover flies smoothly from its grid slot into the preview card cover slot.
 * - List: focused list row glides smoothly from its row bounds into the centered preview card slot.
 * - Bookshelf: standing spine pulls forward and turns 3D around Y to reveal the front cover.
 */
@Composable
internal fun LibraryBookContextMenuOverlay(
    anchor: BookContextMenuAnchor,
    collections: List<BookCollection>,
    currentCollectionIds: Set<String> = anchor.book.collectionIds,
    rootOriginInRoot: Offset,
    progress: Animatable<Float, *>,
    onDismissComplete: () -> Unit,
    onOpenDetails: (Book, Rect?) -> Unit,
    onAddToCollection: (Book) -> Unit,
    onToggleCollection: ((Book, String, Boolean) -> Unit)? = null,
    onCreateCollection: ((String) -> Unit)? = null,
    onSelectMultiple: (Book) -> Unit,
    onRemove: (Book) -> Unit,
    onDeleteFromDisk: (Book) -> Unit,
    glassBackdrop: QuietGlassLensBackdropState? = null,
) {
    val isDark = LocalReaderIsDark.current
    val palette = rememberContextMenuPalette(isDark)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val glassEnabled = LocalQuietGlassEnabled.current
    val liquidGlass = LocalQuietGlassLiquid.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val useClearLiquidGlass = glassEnabled && liquidGlass && glassPolicy.allowLiveRefraction && glassBackdrop != null

    var targetPreviewBoundsInRoot by remember(anchor) { mutableStateOf<Rect?>(null) }
    var targetCoverBoundsInRoot by remember(anchor) { mutableStateOf<Rect?>(null) }
    var isClosing by remember(anchor) { mutableStateOf(false) }
    var collectionsExpanded by remember(anchor.book.id) { mutableStateOf(false) }
    var newCollectionName by remember(anchor.book.id) { mutableStateOf("") }

    val openDurationMs = if (anchor.mode == LibraryViewMode.SPINE_SHELF) 460 else 360
    val closeDurationMs = if (anchor.mode == LibraryViewMode.SPINE_SHELF) 320 else 240
    val targetsReady = targetPreviewBoundsInRoot != null && targetCoverBoundsInRoot != null

    LaunchedEffect(anchor, targetsReady) {
        if (targetsReady && !isClosing && progress.value < 0.001f) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = openDurationMs, easing = ContextMenuEase),
            )
        }
    }

    fun dismissWithAction(afterDismiss: (() -> Unit)? = null) {
        if (isClosing) return
        isClosing = true
        scope.launch {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = closeDurationMs, easing = ContextMenuDismissEase),
            )
            onDismissComplete()
            afterDismiss?.invoke()
        }
    }

    fun openDetailsWithHeroFlight() {
        if (isClosing) return
        val coverBounds = targetCoverBoundsInRoot
        if (coverBounds == null) {
            dismissWithAction { onOpenDetails(anchor.book, null) }
            return
        }
        isClosing = true
        onOpenDetails(anchor.book, coverBounds)
        // Hold the blur & scrim solid until BookDetailScreen finishes covering Library,
        // preventing an unblurred flash before the details transition completes.
        scope.launch {
            delay(DETAILS_HANDOFF_HOLD_MS)
            onDismissComplete()
            progress.snapTo(0f)
        }
    }

    BackHandler(enabled = true) {
        dismissWithAction()
    }

    val matchedCollections =
        remember(anchor.book.collectionIds, collections) {
            collections.filter { it.id in anchor.book.collectionIds }
        }
    val filePath =
        remember(anchor.book) {
            resolveBookDisplayPath(anchor.book)
        }
    val subtitleText =
        remember(anchor.book.format, anchor.book.formattedReadingTime) {
            val fmt =
                anchor.book.format.extension
                    .uppercase()
            val time = anchor.book.formattedReadingTime
            if (time != null) "$fmt · $time" else fmt
        }

    Box(modifier = Modifier.fillMaxSize()) {
        // Dimmed backdrop scrim (when clear Liquid Glass is active, the scrim is drawn inside the
        // captured backdrop in LibraryScreen so cards refract the dimmed pixels without punching bright holes).
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                    .background(if (useClearLiquidGlass) Color.Transparent else palette.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { dismissWithAction() },
                    ),
        )

        // Centered preview card + action menu + circular dismiss button (measured for exact flight targets).
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 360.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val previewTarget = targetPreviewBoundsInRoot
                val previewOrigin = anchor.rowBoundsInRoot
                val isListMorph = anchor.mode == LibraryViewMode.LIST && previewOrigin != null && previewTarget != null

                // Preview card (measures the destination bounds for all three modes).
                val cardShape = RoundedCornerShape(PREVIEW_CARD_RADIUS_DP.dp)
                val previewCardModifier =
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInRoot()
                            // Placed before graphicsLayer so boundsInRoot() is always the true resting slot,
                            // keeping alignment exact when a non-floating bottom bar hides after Frame 0.
                            if (rect.width > 0f && rect.height > 0f && !isClosing) {
                                targetPreviewBoundsInRoot = rect
                            }
                        }.graphicsLayer {
                            shape = cardShape
                            if (!targetsReady) {
                                // Measure resting bounds with identity transform so hero flight lands exactly on slot.
                                alpha = 0f
                                translationX = 0f
                                translationY = 0f
                                scaleX = 1f
                                scaleY = 1f
                                shadowElevation = 0f
                                return@graphicsLayer
                            }
                            val p = progress.value.coerceIn(0f, 1f)
                            if (isListMorph) {
                                val src = previewOrigin
                                val dst = previewTarget
                                val srcCenter = src.center
                                val dstCenter = dst.center
                                val sx = (src.width / dst.width.coerceAtLeast(1f)).coerceIn(0.4f, 1.4f)
                                val sy = (src.height / dst.height.coerceAtLeast(1f)).coerceIn(0.4f, 1.4f)
                                translationX = lerpFloat(srcCenter.x - dstCenter.x, 0f, p)
                                translationY = lerpFloat(srcCenter.y - dstCenter.y, 0f, p)
                                scaleX = lerpFloat(sx, 1f, p)
                                scaleY = lerpFloat(sy, 1f, p)
                                alpha = (0.35f + 0.65f * p).coerceIn(0f, 1f)
                                shadowElevation = if (useClearLiquidGlass) 0f else with(density) { (18f * p).dp.toPx() }
                            } else {
                                // Keep the preview card locked at its resting slot while fading in so
                                // the shrinking book cover never sticks out above a rising/scaled card.
                                val cardAlpha = ((p - 0.08f) / 0.56f).coerceIn(0f, 1f)
                                alpha = cardAlpha
                                translationX = 0f
                                translationY = 0f
                                scaleX = 1f
                                scaleY = 1f
                                shadowElevation = if (useClearLiquidGlass) 0f else with(density) { (14f * cardAlpha).dp.toPx() }
                            }
                        }
                val previewCardContent: @Composable () -> Unit = {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Cover slot placeholder measured for pixel-accurate hero landing.
                        Box(
                            modifier =
                                Modifier
                                    .size(width = PREVIEW_COVER_WIDTH_DP.dp, height = PREVIEW_COVER_HEIGHT_DP.dp)
                                    .onGloballyPositioned { coords ->
                                        val rect = coords.boundsInRoot()
                                        // Grid/Spine previewCard stays at identity transform (translation=0, scale=1),
                                        // so updating live keeps the hero cover locked inside the card when the
                                        // non-floating bottom bar hides or inline collections expand.
                                        if (rect.width > 0f && rect.height > 0f &&
                                            !isClosing &&
                                            (!isListMorph || targetCoverBoundsInRoot == null)
                                        ) {
                                            targetCoverBoundsInRoot = rect
                                        }
                                    }.graphicsLayer {
                                        // During flight the dedicated floating hero layer renders the cover.
                                        alpha = if (isListMorph) 1f else 0f
                                    },
                        ) {
                            if (isListMorph) {
                                BookCoverThumbnail(
                                    book = anchor.book,
                                    compact = true,
                                    cornerRadius = 8.dp,
                                    coverStyle = anchor.coverStyle,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = anchor.book.effectiveTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!filePath.isNullOrBlank()) {
                                Text(
                                    text = filePath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (matchedCollections.isNotEmpty()) {
                                CollectionBadgeRow(
                                    collections = matchedCollections,
                                    badgeBg = palette.badgeBg,
                                    badgeFg = palette.badgeFg,
                                )
                            }
                        }
                    }
                }

                val largePanelDimming = if (isDark) LARGE_PANEL_DARK_DIMMING else LARGE_PANEL_LIGHT_DIMMING
                if (useClearLiquidGlass) {
                    Box(
                        modifier =
                            previewCardModifier.quietClearLiquidGlassPanel(
                                backdrop = glassBackdrop,
                                shape = cardShape,
                                isDark = isDark,
                                shadowRadius = 14.dp,
                                dimming = largePanelDimming,
                            ),
                    ) {
                        previewCardContent()
                    }
                } else {
                    Surface(
                        shape = cardShape,
                        color = palette.cardBg,
                        border = BorderStroke(1.dp, palette.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = previewCardModifier,
                    ) {
                        previewCardContent()
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Action menu card matching the quiet floating list layout.
                val menuCardModifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            shape = cardShape
                            val p = progress.value.coerceIn(0f, 1f)
                            val startAt = if (anchor.mode == LibraryViewMode.SPINE_SHELF) 0.24f else 0.16f
                            val menuP = ((p - startAt) / (1f - startAt)).coerceIn(0f, 1f)
                            val eased = ContextMenuEase.transform(menuP)
                            alpha = if (targetsReady) eased else 0f
                            translationY = with(density) { 26.dp.toPx() } * (1f - eased)
                            val s = lerpFloat(0.95f, 1f, eased)
                            scaleX = s
                            scaleY = s
                            shadowElevation = if (useClearLiquidGlass) 0f else with(density) { (18f * eased).dp.toPx() }
                        }
                val menuCardContent: @Composable () -> Unit = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ContextMenuActionRow(
                            icon = Lucide.Pencil,
                            iconTint = palette.goldAccent,
                            label = stringResource(UiR.string.context_menu_book_details),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            showChevron = true,
                            onClick = { openDetailsWithHeroFlight() },
                        )
                        HorizontalDivider(color = palette.divider, thickness = 0.8.dp)
                        ContextMenuActionRow(
                            icon = Lucide.Layers,
                            iconTint = palette.goldAccent,
                            label = stringResource(UiR.string.context_menu_add_to_collection),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            showChevron = true,
                            onClick = {
                                if (onToggleCollection != null) {
                                    collectionsExpanded = !collectionsExpanded
                                } else {
                                    dismissWithAction { onAddToCollection(anchor.book) }
                                }
                            },
                        )
                        if (onToggleCollection != null) {
                            AnimatedVisibility(
                                visible = collectionsExpanded,
                                enter = expandVertically(),
                                exit = shrinkVertically(),
                            ) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp)
                                            .padding(bottom = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (collections.isEmpty()) {
                                        Text(
                                            text = stringResource(UiR.string.library_assign_collections_empty),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                                        )
                                    } else {
                                        Column(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 180.dp)
                                                    .verticalScroll(rememberScrollState()),
                                        ) {
                                            collections.forEachIndexed { idx, collection ->
                                                val assigned = collection.id in currentCollectionIds
                                                val membership =
                                                    if (assigned) {
                                                        CollectionMembership.ALL
                                                    } else {
                                                        CollectionMembership.NONE
                                                    }
                                                Row(
                                                    modifier =
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .clickable {
                                                                onToggleCollection(
                                                                    anchor.book,
                                                                    collection.id,
                                                                    !assigned,
                                                                )
                                                            }.padding(horizontal = 6.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Lucide.Layers,
                                                        contentDescription = null,
                                                        tint =
                                                            if (assigned) {
                                                                palette.goldAccent
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = collection.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    CollectionMembershipIndicator(membership = membership)
                                                }
                                                if (idx < collections.lastIndex) {
                                                    HorizontalDivider(
                                                        color = palette.divider,
                                                        thickness = 0.6.dp,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (onCreateCollection != null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            QuietTextInput(
                                                value = newCollectionName,
                                                onValueChange = { newCollectionName = it },
                                                label = stringResource(UiR.string.library_collection_name),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Button(
                                                onClick = {
                                                    val trimmed = newCollectionName.trim()
                                                    if (trimmed.isNotEmpty()) {
                                                        onCreateCollection(trimmed)
                                                        newCollectionName = ""
                                                    }
                                                },
                                                enabled = newCollectionName.isNotBlank(),
                                                shape = RoundedCornerShape(10.dp),
                                            ) {
                                                Icon(
                                                    Lucide.Plus,
                                                    contentDescription = stringResource(UiR.string.action_create),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider, thickness = 0.8.dp)
                        ContextMenuActionRow(
                            icon = Lucide.CircleCheck,
                            iconTint = palette.selectAccent,
                            label = stringResource(UiR.string.context_menu_select_multiple),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            showChevron = false,
                            onClick = { dismissWithAction { onSelectMultiple(anchor.book) } },
                        )
                        HorizontalDivider(color = palette.divider, thickness = 0.8.dp)
                        ContextMenuActionRow(
                            icon = Lucide.Minus,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            label = stringResource(UiR.string.library_remove_from_library),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            showChevron = false,
                            onClick = { dismissWithAction { onRemove(anchor.book) } },
                        )
                        if (!anchor.book.isRemote || !anchor.book.localFilePath.isNullOrBlank()) {
                            HorizontalDivider(color = palette.divider, thickness = 0.8.dp)
                            ContextMenuActionRow(
                                icon = Lucide.Trash2,
                                iconTint = palette.dangerAccent,
                                label = stringResource(UiR.string.library_delete_from_disk),
                                labelColor = palette.dangerAccent,
                                showChevron = false,
                                onClick = { dismissWithAction { onDeleteFromDisk(anchor.book) } },
                            )
                        }
                    }
                }
                if (useClearLiquidGlass) {
                    Box(
                        modifier =
                            menuCardModifier.quietClearLiquidGlassPanel(
                                backdrop = glassBackdrop,
                                shape = cardShape,
                                isDark = isDark,
                                shadowRadius = 16.dp,
                                dimming = largePanelDimming,
                            ),
                    ) {
                        menuCardContent()
                    }
                } else {
                    Surface(
                        shape = cardShape,
                        color = palette.menuBg,
                        border = BorderStroke(1.dp, palette.menuBorder),
                        shadowElevation = 0.dp,
                        modifier = menuCardModifier,
                    ) {
                        menuCardContent()
                    }
                }

                Spacer(Modifier.height(20.dp))

                // Subtle circular dismiss button below the menu.
                val dismissButtonModifier =
                    Modifier
                        .size(48.dp)
                        .graphicsLayer {
                            shape = CircleShape
                            val p = progress.value.coerceIn(0f, 1f)
                            val btnP = ((p - 0.34f) / 0.66f).coerceIn(0f, 1f)
                            alpha = if (targetsReady) btnP else 0f
                            val s = lerpFloat(0.84f, 1f, btnP)
                            scaleX = s
                            scaleY = s
                            shadowElevation = if (useClearLiquidGlass) 0f else with(density) { (12f * btnP).dp.toPx() }
                        }
                if (useClearLiquidGlass) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            dismissButtonModifier
                                .quietClearLiquidGlassPanel(
                                    backdrop = glassBackdrop,
                                    shape = CircleShape,
                                    isDark = isDark,
                                    shadowRadius = 12.dp,
                                ).clip(CircleShape)
                                .clickable(onClick = { dismissWithAction() }),
                    ) {
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = stringResource(UiR.string.context_menu_dismiss_cd),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = palette.dismissBg,
                        border = BorderStroke(1.dp, palette.dismissBorder),
                        modifier =
                            dismissButtonModifier
                                .clip(CircleShape)
                                .clickable(onClick = { dismissWithAction() }),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Lucide.X,
                                contentDescription = stringResource(UiR.string.context_menu_dismiss_cd),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }

        // Dedicated floating hero cover for Grid (fly-to-slot) and Bookshelf (3D spine turn).
        val coverTarget = targetCoverBoundsInRoot
        if (coverTarget != null && anchor.mode != LibraryViewMode.LIST) {
            if (anchor.mode == LibraryViewMode.SPINE_SHELF) {
                ShelfSpineTurnHero(
                    anchor = anchor,
                    targetBoundsInRoot = coverTarget,
                    rootOriginInRoot = rootOriginInRoot,
                    progress = progress,
                    isDark = isDark,
                )
            } else {
                GridCoverFlyHero(
                    anchor = anchor,
                    targetBoundsInRoot = coverTarget,
                    rootOriginInRoot = rootOriginInRoot,
                    progress = progress,
                )
            }
        }
    }
}

@Composable
private fun GridCoverFlyHero(
    anchor: BookContextMenuAnchor,
    targetBoundsInRoot: Rect,
    rootOriginInRoot: Offset,
    progress: Animatable<Float, *>,
) {
    val density = LocalDensity.current
    val src = anchor.coverBoundsInRoot.translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    val dst = targetBoundsInRoot.translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    val dstWidthDp = with(density) { dst.width.toDp() }
    val dstHeightDp = with(density) { dst.height.toDp() }

    Box(
        modifier =
            Modifier
                .size(width = dstWidthDp, height = dstHeightDp)
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    val sx = (src.width / dst.width.coerceAtLeast(1f)).coerceIn(0.25f, 3.0f)
                    val sy = (src.height / dst.height.coerceAtLeast(1f)).coerceIn(0.25f, 3.0f)
                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                    translationX = lerpFloat(src.center.x, dst.center.x, p) - dst.width / 2f
                    translationY = lerpFloat(src.center.y, dst.center.y, p) - dst.height / 2f
                    scaleX = lerpFloat(sx, 1f, p)
                    scaleY = lerpFloat(sy, 1f, p)
                    shadowElevation = with(density) { (16f * sin(p * PI.toFloat())).dp.toPx() }
                    clip = true
                    shape = RoundedCornerShape(lerpFloat(anchor.cornerRadiusDp, 8f, p).dp)
                },
    ) {
        BookCoverThumbnail(
            book = anchor.book,
            compact = false,
            cornerRadius = 8.dp,
            coverStyle = anchor.coverStyle,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ShelfSpineTurnHero(
    anchor: BookContextMenuAnchor,
    targetBoundsInRoot: Rect,
    rootOriginInRoot: Offset,
    progress: Animatable<Float, *>,
    isDark: Boolean,
) {
    val density = LocalDensity.current
    val src = anchor.coverBoundsInRoot.translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    val dst = targetBoundsInRoot.translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    val spineWidthDp = with(density) { src.width.toDp() }.coerceAtLeast(28.dp)
    val spineHeightDp = with(density) { src.height.toDp() }.coerceAtLeast(100.dp)
    val spineLayoutWidthPx = with(density) { spineWidthDp.toPx() }
    val spineLayoutHeightPx = with(density) { spineHeightDp.toPx() }
    val coverWidthDp = with(density) { dst.width.toDp() }
    val coverHeightDp = with(density) { dst.height.toDp() }
    val cameraDist = 16f * density.density

    // Spine face rotates away from viewer (0 -> -90°).
    Box(
        modifier =
            Modifier
                .size(width = spineWidthDp, height = spineHeightDp)
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    val turnP = ContextMenuTurnEase.transform((p / 0.72f).coerceIn(0f, 1f))
                    val arc = sin(p * PI.toFloat())
                    val targetHeightScale = (dst.height / spineLayoutHeightPx.coerceAtLeast(1f)).coerceIn(0.45f, 1.5f)
                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                    cameraDistance = cameraDist
                    translationX = lerpFloat(src.center.x, dst.center.x, p) - spineLayoutWidthPx / 2f
                    translationY = lerpFloat(src.center.y, dst.center.y, p) - spineLayoutHeightPx / 2f
                    scaleX = 1f
                    scaleY = lerpFloat(1f, targetHeightScale, p)
                    rotationY = -90f * turnP
                    alpha = 1f - ((turnP - 0.38f) / 0.14f).coerceIn(0f, 1f)
                    shadowElevation = with(density) { (18f * arc).dp.toPx() }
                },
    ) {
        BookSpineFace(
            book = anchor.book,
            height = spineHeightDp,
            progress = anchor.progress,
            showFormat = anchor.showFormat,
            isDark = isDark,
            bookmarkCount = anchor.bookmarkCount,
            showBookmarkRibbons = anchor.showRibbons,
            spineWidth = spineWidthDp,
            coverStyle = anchor.coverStyle,
            modifier = Modifier.fillMaxSize(),
        )
        // Subtle darkening as the spine turns edge-on.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val turnP = ContextMenuTurnEase.transform((progress.value / 0.72f).coerceIn(0f, 1f))
                        alpha = turnP * 0.45f
                    }.background(Color.Black),
        )
    }

    // Front cover rotates into view (+90° -> 0°) with a subtle sheen sweep.
    Box(
        modifier =
            Modifier
                .size(width = coverWidthDp, height = coverHeightDp)
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    val turnP = ContextMenuTurnEase.transform(((p - 0.18f) / 0.68f).coerceIn(0f, 1f))
                    val arc = sin(p * PI.toFloat())
                    val startHeightScale = (src.height / dst.height.coerceAtLeast(1f)).coerceIn(0.6f, 2.4f)
                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                    cameraDistance = cameraDist
                    translationX = lerpFloat(src.center.x, dst.center.x, p) - dst.width / 2f
                    translationY = lerpFloat(src.center.y, dst.center.y, p) - dst.height / 2f
                    scaleX = lerpFloat(0.76f, 1f, turnP)
                    scaleY = lerpFloat(startHeightScale, 1f, p)
                    rotationY = 90f * (1f - turnP)
                    alpha = ((turnP - 0.04f) / 0.16f).coerceIn(0f, 1f)
                    shadowElevation = with(density) { (18f * arc).dp.toPx() }
                    clip = true
                    shape = RoundedCornerShape(8.dp)
                },
    ) {
        BookCoverThumbnail(
            book = anchor.book,
            compact = false,
            cornerRadius = 8.dp,
            coverStyle = anchor.coverStyle,
            modifier = Modifier.fillMaxSize(),
        )
        // Specular sheen gliding across the jacket as it swings toward the viewer.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        val sweepP = ((p - 0.24f) / 0.62f).coerceIn(0f, 1f)
                        alpha = sin(sweepP * PI.toFloat()) * 0.55f
                        translationX = lerpFloat(-dst.width * 0.7f, dst.width * 0.7f, sweepP)
                    }.background(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.45f to Color.White.copy(alpha = 0.28f),
                            0.7f to Color.White.copy(alpha = 0.06f),
                            1f to Color.Transparent,
                        ),
                    ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionBadgeRow(
    collections: List<BookCollection>,
    badgeBg: Color,
    badgeFg: Color,
) {
    val shown = collections.take(2)
    val overflow = collections.size - shown.size
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        shown.forEach { collection ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = badgeBg,
            ) {
                Text(
                    text = collection.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
        if (overflow > 0) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = badgeBg,
            ) {
                Text(
                    text = stringResource(UiR.string.library_more_collections_badge, overflow),
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun ContextMenuActionRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    labelColor: Color,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                    onClick = onClick,
                ).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showChevron) {
            Icon(
                imageVector = Lucide.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Circular selection indicator shown on Grid, List, and Bookshelf items during multi-select mode. */
@Composable
internal fun LibrarySelectionBadge(
    selected: Boolean,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 24.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier =
            modifier
                .size(sizeDp)
                .shadow(elevation = if (selected) 4.dp else 1.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(if (selected) scheme.primary else Color.Black.copy(alpha = 0.30f))
                .border(
                    width = if (selected) 0.dp else 1.6.dp,
                    color = if (selected) Color.Transparent else Color.White.copy(alpha = 0.85f),
                    shape = CircleShape,
                ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Lucide.Check,
                contentDescription = null,
                tint = scheme.onPrimary,
                modifier = Modifier.size(sizeDp * 0.6f),
            )
        }
    }
}

/** Top bar displayed strictly while multi-select mode is active (keeps normal top bar unchanged). */
@Composable
internal fun LibraryMultiSelectTopBar(
    selectedCount: Int,
    allVisibleSelected: Boolean,
    onExit: () -> Unit,
    onToggleSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.xs, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                IconButton(onClick = onExit, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = stringResource(UiR.string.library_exit_selection_cd),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(UiR.string.library_selected_count, selectedCount),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                QuietChoicePill(
                    label =
                        stringResource(
                            if (allVisibleSelected) {
                                UiR.string.library_deselect_all
                            } else {
                                UiR.string.library_select_all
                            },
                        ),
                    selected = allVisibleSelected,
                    onClick = onToggleSelectAll,
                    modifier = Modifier.padding(end = spacing.xs),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
    }
}

/** Bottom contextual 3-button action bar replacing bottom nav while multi-select mode is active. */
@Composable
internal fun LibraryMultiSelectActionBar(
    selection: LibrarySelectionState,
    onAddToCollection: () -> Unit,
    onOpenDetails: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val detailsHint =
        if (selection.count > 1) {
            stringResource(UiR.string.library_multi_single_only)
        } else {
            stringResource(UiR.string.library_multi_details)
        }
    Surface(
        color = scheme.surface,
        contentColor = scheme.onSurface,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = scheme.outlineVariant)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MultiSelectActionButton(
                    icon = Lucide.Layers,
                    label = stringResource(UiR.string.library_multi_collection),
                    tint = scheme.onSurface,
                    enabled = selection.canAct,
                    onClick = onAddToCollection,
                    modifier = Modifier.weight(1f),
                )
                MultiSelectActionButton(
                    icon = Lucide.Pencil,
                    label = detailsHint,
                    tint = scheme.onSurface,
                    enabled = selection.canOpenDetails,
                    onClick = onOpenDetails,
                    modifier = Modifier.weight(1f),
                )
                MultiSelectActionButton(
                    icon = Lucide.Trash2,
                    label = stringResource(UiR.string.action_remove),
                    tint = scheme.error,
                    enabled = selection.canAct,
                    onClick = onRemove,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MultiSelectActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha = if (enabled) 1f else 0.36f
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = tint.copy(alpha = 0.12f)),
                    onClick = onClick,
                ).padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint.copy(alpha = alpha),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint.copy(alpha = alpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Bottom sheet for assigning one or more books to existing collections or creating a new collection. */
@Composable
internal fun LibraryCollectionBottomSheet(
    targetBooks: List<Book>,
    collections: List<BookCollection>,
    onToggleCollection: (String, Boolean) -> Unit,
    onCreateCollection: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    val scheme = MaterialTheme.colorScheme
    val chrome = rememberMaterialQuietChrome()
    var newName by remember { mutableStateOf("") }

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(24.dp),
        maxHeight = 520.dp,
    ) {
        val adaptedChrome = chrome.adaptedForQuietGlass()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(UiR.string.context_menu_add_to_collection),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = adaptedChrome.ink,
                )
                val subtitle =
                    if (targetBooks.size == 1) {
                        targetBooks.first().effectiveTitle
                    } else {
                        stringResource(UiR.string.library_books_selected_sub, targetBooks.size)
                    }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = adaptedChrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (collections.isEmpty()) {
                Text(
                    text = stringResource(UiR.string.library_assign_collections_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = adaptedChrome.inkMuted,
                    modifier = Modifier.padding(vertical = spacing.xs),
                )
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                ) {
                    collections.forEachIndexed { index, collection ->
                        val membership = collectionMembershipFor(targetBooks, collection.id)
                        val isFullyAssigned = membership == CollectionMembership.ALL
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onToggleCollection(collection.id, !isFullyAssigned)
                                    }.padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Layers,
                                contentDescription = null,
                                tint = if (isFullyAssigned) scheme.primary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = collection.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = collection.bookCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                            CollectionMembershipIndicator(membership = membership)
                        }
                        if (index < collections.lastIndex) {
                            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }

            HorizontalDivider(color = scheme.outlineVariant)

            // Quick inline collection creator.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                QuietTextInput(
                    value = newName,
                    onValueChange = { newName = it },
                    label = stringResource(UiR.string.library_collection_name),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateCollection(trimmed)
                            newName = ""
                        }
                    },
                    enabled = newName.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Lucide.Plus, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(UiR.string.action_create))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(UiR.string.action_done))
                }
            }
        }
    }
}

@Composable
private fun CollectionMembershipIndicator(membership: CollectionMembership) {
    val scheme = MaterialTheme.colorScheme
    when (membership) {
        CollectionMembership.ALL -> {
            Icon(
                imageVector = Lucide.CircleCheck,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        CollectionMembership.PARTIAL -> {
            Box(
                modifier =
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .border(1.8.dp, scheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 9.dp, height = 2.dp)
                            .background(scheme.primary, RoundedCornerShape(1.dp)),
                )
            }
        }
        CollectionMembership.NONE -> {
            Box(
                modifier =
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .border(1.6.dp, scheme.outlineVariant, CircleShape),
            )
        }
    }
}

/**
 * Confirmation bottom sheet for removing books from the library or permanently deleting files from disk.
 */
@Composable
internal fun LibraryDeleteConfirmSheet(
    targetBooks: List<Book>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    deleteFromDisk: Boolean = false,
) {
    val spacing = LocalReaderSpacing.current
    val scheme = MaterialTheme.colorScheme
    val chrome = rememberMaterialQuietChrome()
    val isSingle = targetBooks.size == 1

    QuietModalSheet(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md)
                    .padding(bottom = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(scheme.error.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Lucide.Trash2,
                        contentDescription = null,
                        tint = scheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text =
                        when {
                            deleteFromDisk -> stringResource(UiR.string.library_delete_from_disk_confirm_title)
                            isSingle -> stringResource(UiR.string.library_remove_confirm_title)
                            else -> stringResource(UiR.string.library_multi_remove_title, targetBooks.size)
                        },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text =
                    when {
                        deleteFromDisk ->
                            stringResource(
                                UiR.string.library_delete_from_disk_confirm_body,
                                targetBooks.first().effectiveTitle,
                            )
                        isSingle ->
                            stringResource(
                                UiR.string.library_remove_confirm_body,
                                targetBooks.first().effectiveTitle,
                            )
                        else -> stringResource(UiR.string.library_multi_remove_body, targetBooks.size)
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(UiR.string.action_cancel))
                }
                Button(
                    onClick = onConfirm,
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = scheme.error,
                            contentColor = scheme.onError,
                        ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(
                            if (deleteFromDisk) {
                                UiR.string.action_delete_permanently
                            } else {
                                UiR.string.action_remove
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** State describing a book cover flying from the context menu card into the BookDetailScreen hero slot. */
data class BookDetailHeroFlight(
    val book: Book,
    val coverStyle: BookCoverStyle,
    val sourceBoundsInRoot: Rect,
    val sourceCornerRadiusDp: Float = 8f,
)

/**
 * Floating hero cover overlay that glides the book cover from [BookDetailHeroFlight.sourceBoundsInRoot]
 * directly into [BookDetailScreen]'s measured hero cover slot while the real hero cover stays hidden.
 */
@Composable
fun BookDetailHeroFlightOverlay(
    flight: BookDetailHeroFlight,
    targetBoundsInRoot: Rect?,
    rootOriginInRoot: Offset,
    onFlightComplete: () -> Unit,
    modifier: Modifier = Modifier,
    targetCornerRadiusDp: Float = 12f,
) {
    val density = LocalDensity.current
    val progress = remember(flight) { Animatable(0f) }
    val hasTarget = targetBoundsInRoot != null && targetBoundsInRoot.width > 0f && targetBoundsInRoot.height > 0f

    LaunchedEffect(flight, hasTarget) {
        if (hasTarget) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = DETAIL_HERO_FLIGHT_MS, easing = DetailHeroFlightEase),
            )
            onFlightComplete()
        } else {
            delay(DETAIL_HERO_TARGET_TIMEOUT_MS)
            onFlightComplete()
        }
    }

    val src = flight.sourceBoundsInRoot.translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    val dst = (targetBoundsInRoot ?: flight.sourceBoundsInRoot).translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    val dstWidthDp = with(density) { dst.width.toDp() }.coerceAtLeast(1.dp)
    val dstHeightDp = with(density) { dst.height.toDp() }.coerceAtLeast(1.dp)

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .size(width = dstWidthDp, height = dstHeightDp)
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        val sx = (src.width / dst.width.coerceAtLeast(1f)).coerceIn(0.2f, 3.0f)
                        val sy = (src.height / dst.height.coerceAtLeast(1f)).coerceIn(0.2f, 3.0f)
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        translationX = lerpFloat(src.center.x, dst.center.x, p) - dst.width / 2f
                        translationY = lerpFloat(src.center.y, dst.center.y, p) - dst.height / 2f
                        scaleX = lerpFloat(sx, 1f, p)
                        scaleY = lerpFloat(sy, 1f, p)
                        shadowElevation = with(density) { (18f * sin(p * PI.toFloat())).dp.toPx() }
                        clip = true
                        shape = RoundedCornerShape(lerpFloat(flight.sourceCornerRadiusDp, targetCornerRadiusDp, p).dp)
                    },
        ) {
            BookCoverThumbnail(
                book = flight.book,
                compact = false,
                cornerRadius = targetCornerRadiusDp.dp,
                coverStyle = flight.coverStyle,
                maxDimPxOverride = DETAIL_COVER_MAX_DIM_PX,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun lerpFloat(
    start: Float,
    stop: Float,
    fraction: Float,
): Float = start + (stop - start) * fraction

private const val PREVIEW_CARD_RADIUS_DP = 20
private const val LARGE_PANEL_DARK_DIMMING = 0.28f
private const val LARGE_PANEL_LIGHT_DIMMING = 0.14f
private const val PREVIEW_COVER_WIDTH_DP = 72
private const val PREVIEW_COVER_HEIGHT_DP = 104
private const val DETAIL_HERO_FLIGHT_MS = 340
private const val DETAIL_HERO_TARGET_TIMEOUT_MS = 280L
private const val DETAILS_HANDOFF_HOLD_MS = 340L
private val ContextMenuEase = CubicBezierEasing(0.22f, 0.90f, 0.28f, 1.0f)
private val ContextMenuTurnEase = CubicBezierEasing(0.26f, 0.85f, 0.24f, 1.0f)
private val ContextMenuDismissEase = CubicBezierEasing(0.32f, 0.0f, 0.67f, 0.0f)
private val DetailHeroFlightEase = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
