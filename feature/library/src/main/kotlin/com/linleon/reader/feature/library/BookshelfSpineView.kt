package com.linleon.reader.feature.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.Book
import kotlin.math.abs

/**
 * Upright physical bookshelf view displaying books by their spines resting on wooden ledges.
 * Books with saved bookmarks render silk swallowtail ribbon(s) peeking out from the top edge.
 */
@Composable
fun BookshelfSpineView(
    books: List<Book>,
    bookProgressMap: Map<String, Double>,
    bookmarkCounts: Map<String, Int>,
    onBookClick: (Book) -> Unit,
    onBookLongPress: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val isDark = LocalReaderIsDark.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableWidthDp = (maxWidth - spacing.md * 2).value.coerceAtLeast(180f)
        val shelves =
            remember(books, availableWidthDp) {
                packBooksIntoShelves(books, availableWidthDp)
            }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            itemsIndexed(
                items = shelves,
                key = { idx, row -> "shelf_${idx}_${row.firstOrNull()?.book?.id?.value}" },
            ) { _, row ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.md)
                                .height(SHELF_ROW_HEIGHT_DP.dp),
                        horizontalArrangement = Arrangement.spacedBy(SPINE_GAP_DP.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        row.forEach { slot ->
                            BookSpineItem(
                                book = slot.book,
                                width = slot.widthDp.dp,
                                height = slot.heightDp.dp,
                                progress = bookProgressMap[slot.book.id.value] ?: 0.0,
                                bookmarkCount = bookmarkCounts[slot.book.id.value] ?: 0,
                                isDark = isDark,
                                onClick = { onBookClick(slot.book) },
                                onLongClick = { onBookLongPress(slot.book) },
                            )
                        }
                    }
                    ShelfPlank(isDark = isDark)
                }
            }
        }
    }
}

private data class SpineSlot(
    val book: Book,
    val widthDp: Float,
    val heightDp: Float,
)

private fun packBooksIntoShelves(
    books: List<Book>,
    maxRowWidthDp: Float,
): List<List<SpineSlot>> {
    val shelves = mutableListOf<List<SpineSlot>>()
    var currentRow = mutableListOf<SpineSlot>()
    var usedWidth = 0f

    for (book in books) {
        val h = abs(book.id.value.hashCode())
        val sizeBoost =
            when {
                book.fileSizeBytes >= 8_000_000L -> 12f
                book.fileSizeBytes >= 2_000_000L -> 8f
                book.fileSizeBytes >= 500_000L -> 4f
                else -> 0f
            }
        val rawWidth = BASE_SPINE_WIDTH_DP + (h % 5) * 1.5f + sizeBoost
        val widthDp = rawWidth.coerceIn(MIN_SPINE_WIDTH_DP, MAX_SPINE_WIDTH_DP)
        val heightDp = MIN_SPINE_HEIGHT_DP + ((h / 7) % 9) * 5f
        val slotWidth = if (currentRow.isEmpty()) widthDp else widthDp + SPINE_GAP_DP

        if (currentRow.isNotEmpty() && usedWidth + slotWidth > maxRowWidthDp) {
            shelves.add(currentRow)
            currentRow = mutableListOf()
            usedWidth = 0f
        }
        currentRow.add(SpineSlot(book = book, widthDp = widthDp, heightDp = heightDp))
        usedWidth += if (currentRow.size == 1) widthDp else widthDp + SPINE_GAP_DP
    }
    if (currentRow.isNotEmpty()) shelves.add(currentRow)
    return shelves
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookSpineItem(
    book: Book,
    width: Dp,
    height: Dp,
    progress: Double,
    bookmarkCount: Int,
    isDark: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val palette = remember(book.id.value, isDark) { spinePaletteFor(book.id.value, isDark) }
    val title = book.effectiveTitle
    val isCjk = remember(title) { title.any { it.code in 0x2E80..0x9FFF || it.code in 0x3040..0x30FF } }

    Box(
        modifier =
            Modifier
                .width(width)
                .height(height + RIBBON_PEEK_HEIGHT_DP.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Silk bookmark ribbon(s) sticking out above the top edge when bookmarks exist.
        if (bookmarkCount > 0) {
            val primaryRibbon = if (isDark) Color(0xFFC05E4E) else Color(0xFFA84234)
            BookmarkRibbonTip(
                color = primaryRibbon,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(x = if (bookmarkCount >= 3) (-5).dp else 0.dp, y = 2.dp),
            )
            if (bookmarkCount >= 3) {
                BookmarkRibbonTip(
                    color = if (isDark) Color(0xFFC4A15A) else Color(0xFFAE863B),
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .offset(x = 6.dp, y = 7.dp),
                )
            }
        }

        // Upright curved spine body.
        Box(
            modifier =
                Modifier
                    .width(width)
                    .height(height)
                    .shadow(
                        elevation = 4.dp,
                        shape =
                            RoundedCornerShape(
                                topStart = 4.dp,
                                topEnd = 4.dp,
                                bottomStart = 1.dp,
                                bottomEnd = 1.dp,
                            ),
                    ).clip(
                        RoundedCornerShape(
                            topStart = 4.dp,
                            topEnd = 4.dp,
                            bottomStart = 1.dp,
                            bottomEnd = 1.dp,
                        ),
                    )
                    .background(palette.base)
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    ),
        ) {
            // Subtle cylindrical lighting sheen & edge shadow so the spine feels rounded.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = 0.22f),
                                0.18f to Color.White.copy(alpha = 0.10f),
                                0.45f to Color.Transparent,
                                0.85f to Color.Black.copy(alpha = 0.10f),
                                1f to Color.Black.copy(alpha = 0.28f),
                            ),
                        ),
            )

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(vertical = 8.dp, horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top decorative cloth band.
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(palette.accent.copy(alpha = 0.55f)),
                )

                // Spine title (vertical characters for CJK, rotated 90° for Latin).
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCjk) {
                        val compactTitle = title.replace(Regex("\\s+"), "").take(10)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            compactTitle.forEach { ch ->
                                Text(
                                    text = ch.toString(),
                                    color = palette.ink,
                                    fontSize = 11.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = title,
                            color = palette.ink,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .width(height - 54.dp)
                                    .graphicsLayer { rotationZ = 90f },
                        )
                    }
                }

                // Bottom format micro-label + decorative band.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = book.format.extension.uppercase(),
                        color = palette.ink.copy(alpha = 0.65f),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(palette.accent.copy(alpha = 0.55f)),
                    )
                }
            }

            // Delicate reading progress thread along the bottom spine edge.
            if (progress > 0.01) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(progress.toFloat().coerceIn(0.05f, 1f))
                            .height(2.5.dp)
                            .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun BookmarkRibbonTip(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.width(10.dp).height((RIBBON_PEEK_HEIGHT_DP + 6).dp)) {
        val w = size.width
        val h = size.height
        val path =
            Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * 0.22f)
                lineTo(w * 0.5f, 0f)
                lineTo(w, h * 0.22f)
                lineTo(w, h)
                close()
            }
        drawPath(path = path, color = color)
        // Subtle silk sheen line down the center of the ribbon.
        drawLine(
            color = Color.White.copy(alpha = 0.22f),
            start = Offset(w * 0.5f, 2f),
            end = Offset(w * 0.5f, h),
            strokeWidth = 1.2f,
        )
    }
}

@Composable
private fun ShelfPlank(isDark: Boolean) {
    val topColor = if (isDark) Color(0xFF39322C) else Color(0xFFCBBBA4)
    val frontColor = if (isDark) Color(0xFF28221D) else Color(0xFFB39F86)
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(topColor),
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(frontColor),
        )
        Spacer(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = if (isDark) 0.42f else 0.16f),
                            1f to Color.Transparent,
                        ),
                    ),
        )
    }
}

private data class SpinePalette(
    val base: Color,
    val ink: Color,
    val accent: Color,
)

private fun spinePaletteFor(
    id: String,
    isDark: Boolean,
): SpinePalette {
    val lightSwatches =
        listOf(
            SpinePalette(Color(0xFF4A5862), Color(0xFFF3EFE6), Color(0xFFD6C7AE)), // Slate blue
            SpinePalette(Color(0xFF6B4F43), Color(0xFFF5EFE6), Color(0xFFE0C8AE)), // Warm walnut
            SpinePalette(Color(0xFF4F5D51), Color(0xFFF2F0E8), Color(0xFFD2CBB8)), // Muted sage
            SpinePalette(Color(0xFF8C7D6B), Color(0xFFFAF6EE), Color(0xFF4A4037)), // Oat linen
            SpinePalette(Color(0xFF5A4C58), Color(0xFFF4EEF0), Color(0xFFD8C6C8)), // Dusty plum
            SpinePalette(Color(0xFF3E3B37), Color(0xFFEDE6DA), Color(0xFFB59F7D)), // Deep charcoal
            SpinePalette(Color(0xFF7D5A47), Color(0xFFF8F1E7), Color(0xFFE6CFB3)), // Clay terracotta
            SpinePalette(Color(0xFF556664), Color(0xFFF1EFE9), Color(0xFFD1CCC0)), // Mist teal
        )
    val darkSwatches =
        listOf(
            SpinePalette(Color(0xFF323E46), Color(0xFFE8E2D6), Color(0xFF98A8B3)),
            SpinePalette(Color(0xFF47352D), Color(0xFFECE4D8), Color(0xFFC2A387)),
            SpinePalette(Color(0xFF344036), Color(0xFFE6E4DA), Color(0xFF9BAE9D)),
            SpinePalette(Color(0xFF4D453B), Color(0xFFF0E8DC), Color(0xFFC2B29C)),
            SpinePalette(Color(0xFF3D333C), Color(0xFFEBE3E5), Color(0xFFB69EA8)),
            SpinePalette(Color(0xFF2B2825), Color(0xFFE2DACD), Color(0xFFAD9674)),
            SpinePalette(Color(0xFF523B2F), Color(0xFFF0E6D8), Color(0xFFCBA98C)),
            SpinePalette(Color(0xFF31403F), Color(0xFFE5E3DC), Color(0xFF94ADA9)),
        )
    val list = if (isDark) darkSwatches else lightSwatches
    return list[abs(id.hashCode()) % list.size]
}

private const val BASE_SPINE_WIDTH_DP = 38f
private const val MIN_SPINE_WIDTH_DP = 36f
private const val MAX_SPINE_WIDTH_DP = 56f
private const val MIN_SPINE_HEIGHT_DP = 156f
private const val SHELF_ROW_HEIGHT_DP = 216
private const val SPINE_GAP_DP = 3f
private const val RIBBON_PEEK_HEIGHT_DP = 16
