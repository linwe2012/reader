package com.linleon.reader.feature.reader.lookup.custom

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.model.DictionaryMatch
import com.linleon.reader.model.DictionaryVisual
import com.linleon.reader.model.GoBoardSnapshot
import com.linleon.reader.model.GoMarker
import com.linleon.reader.model.GoMarkerType
import com.linleon.reader.model.GoPoint
import com.linleon.reader.model.StoneColor
import kotlinx.coroutines.delay
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

/**
 * Self-contained custom dictionary card that renders any matched [DictionaryMatch]
 * (interactive animated Go board, future SVG frame sequences, or text-only entries).
 */
@Composable
fun DictionaryEntryCard(
    match: DictionaryMatch,
    languageTag: String = "en",
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    onSelectLanguage: ((String) -> Unit)? = null,
) {
    val entry = match.entry
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.displayTitle(languageTag),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.reading.isNotBlank()) {
                        Text(
                            text = entry.reading,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (entry.category.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = match.pack.resolveCategory(entry.category, languageTag),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (onSelectLanguage != null && match.pack.supportedLanguages().size > 1) {
                val activeLang = languageTag.trim().lowercase(Locale.ROOT).substringBefore('-')
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    match.pack.supportedLanguages().forEach { rawCode ->
                        val code = rawCode.trim().lowercase(Locale.ROOT).substringBefore('-')
                        val selected = code == activeLang
                        Surface(
                            shape = RoundedCornerShape(50),
                            color =
                                if (selected) {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                } else {
                                    Color.Transparent
                                },
                            border =
                                BorderStroke(
                                    width = 1.dp,
                                    color =
                                        if (selected) {
                                            MaterialTheme.colorScheme.outlineVariant
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                        },
                                ),
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { onSelectLanguage(code) },
                        ) {
                            Text(
                                text = formatDictionaryLanguageShortLabel(code),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Text(
                text = entry.summary.resolve(languageTag),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            when (val visual = entry.visual) {
                is DictionaryVisual.GoBoard -> {
                    val snapshots =
                        remember(entry.packId, entry.id, visual) {
                            CustomDictionaryStore.getGoSnapshots(entry, visual)
                        }
                    AnimatedGoBoardSection(
                        snapshots = snapshots,
                        languageTag = languageTag,
                        autoPlay = autoPlay,
                    )
                }
                is DictionaryVisual.SvgFrames -> {
                    AnimatedSvgFramesSection(
                        visual = visual,
                        languageTag = languageTag,
                        autoPlay = autoPlay,
                    )
                }
                DictionaryVisual.None -> Unit
            }
        }
    }
}

internal fun formatDictionaryLanguageShortLabel(code: String): String =
    when (code.trim().lowercase(Locale.ROOT).substringBefore('-')) {
        "en" -> "EN" // i18n-ignore
        "zh" -> "中文" // i18n-ignore
        "ja" -> "日本語" // i18n-ignore
        "fr" -> "FR" // i18n-ignore
        "es" -> "ES" // i18n-ignore
        "de" -> "DE" // i18n-ignore
        "ko" -> "한국어" // i18n-ignore
        else -> code.trim().uppercase(Locale.ROOT)
    }

@Composable
private fun AnimatedGoBoardSection(
    snapshots: List<GoBoardSnapshot>,
    languageTag: String,
    autoPlay: Boolean,
) {
    if (snapshots.isEmpty()) return
    var stepIndex by remember(snapshots) { mutableIntStateOf(0) }
    var isPlaying by remember(snapshots, autoPlay) { mutableStateOf(autoPlay && snapshots.size > 1) }
    var showMoveNumbers by remember { mutableStateOf(true) }

    val safeIndex = stepIndex.coerceIn(0, snapshots.lastIndex)
    val snapshot = snapshots[safeIndex]

    LaunchedEffect(isPlaying, safeIndex, snapshots.size) {
        if (!isPlaying || snapshots.size <= 1) return@LaunchedEffect
        val waitMs = if (safeIndex == snapshots.lastIndex) END_HOLD_MS else STEP_DELAY_MS
        delay(waitMs)
        stepIndex = if (safeIndex >= snapshots.lastIndex) 0 else safeIndex + 1
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedGoBoardCanvas(
            snapshot = snapshot,
            showMoveNumbers = showMoveNumbers,
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = BOARD_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp)),
        )

        snapshot.note?.resolve(languageTag)?.let { noteText ->
            Text(
                text = noteText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (snapshots.size > 1) {
            GoPlaybackControls(
                currentStep = safeIndex,
                totalSteps = snapshots.lastIndex,
                isPlaying = isPlaying,
                showMoveNumbers = showMoveNumbers,
                onTogglePlay = { isPlaying = !isPlaying },
                onPrevious = {
                    isPlaying = false
                    stepIndex = (safeIndex - 1).coerceAtLeast(0)
                },
                onNext = {
                    isPlaying = false
                    stepIndex = (safeIndex + 1).coerceAtMost(snapshots.lastIndex)
                },
                onReplay = {
                    stepIndex = 0
                    isPlaying = true
                },
                onToggleNumbers = { showMoveNumbers = !showMoveNumbers },
            )
        }
    }
}

@Composable
private fun GoPlaybackControls(
    currentStep: Int,
    totalSteps: Int,
    isPlaying: Boolean,
    showMoveNumbers: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReplay: () -> Unit,
    onToggleNumbers: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onPrevious,
                enabled = currentStep > 0,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Lucide.SkipBack,
                    contentDescription = stringResource(UiR.string.dictionary_previous_step),
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(
                    imageVector = if (isPlaying) Lucide.Pause else Lucide.Play,
                    contentDescription =
                        if (isPlaying) {
                            stringResource(UiR.string.dictionary_pause_animation)
                        } else {
                            stringResource(UiR.string.dictionary_play_animation)
                        },
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onNext,
                enabled = currentStep < totalSteps,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Lucide.SkipForward,
                    contentDescription = stringResource(UiR.string.dictionary_next_step),
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onReplay,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Lucide.RefreshCw,
                    contentDescription = stringResource(UiR.string.dictionary_replay_animation),
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "$currentStep / $totalSteps",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color =
                    if (showMoveNumbers) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleNumbers),
            ) {
                Text(
                    text = "#",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color =
                        if (showMoveNumbers) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AnimatedGoBoardCanvas(
    snapshot: GoBoardSnapshot,
    showMoveNumbers: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalReaderIsDark.current
    val boardColors = remember(isDark) { resolveBoardColors(isDark) }
    val accentColor = MaterialTheme.colorScheme.primary
    val dangerColor = MaterialTheme.colorScheme.error

    val dropScale = remember { Animatable(1f) }
    val captureFade = remember { Animatable(0f) }

    LaunchedEffect(snapshot.stepIndex, snapshot.lastMove) {
        if (snapshot.lastMove != null) {
            dropScale.snapTo(STONE_DROP_START_SCALE)
            dropScale.animateTo(
                targetValue = 1f,
                animationSpec =
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
            )
        } else {
            dropScale.snapTo(1f)
        }
    }
    LaunchedEffect(snapshot.stepIndex, snapshot.capturedLastMove) {
        if (snapshot.capturedLastMove.isNotEmpty()) {
            captureFade.snapTo(1f)
            captureFade.animateTo(targetValue = 0f, animationSpec = tween(durationMillis = CAPTURE_FADE_MS))
        } else {
            captureFade.snapTo(0f)
        }
    }
    val lastMoveScale = dropScale.value
    val captureAlpha = captureFade.value

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawBoardSurface(boardColors)
            val gridInset = size.minDimension * GRID_PADDING_FRACTION
            val gridSpan = size.minDimension - gridInset * 2f
            val cellSize = gridSpan / (snapshot.boardSize - 1).coerceAtLeast(1)

            drawGridAndStars(snapshot.boardSize, gridInset, cellSize, boardColors)

            // Briefly show faint fading ghost rings where stones were just captured.
            if (captureAlpha > MIN_VISIBLE_ALPHA && snapshot.capturedLastMove.isNotEmpty()) {
                for (pt in snapshot.capturedLastMove) {
                    val center = pointToOffset(pt, gridInset, cellSize)
                    drawCircle(
                        color = dangerColor.copy(alpha = captureAlpha * CAPTURE_RING_ALPHA),
                        radius = cellSize * STONE_RADIUS_FRACTION * CAPTURE_RING_SCALE,
                        center = center,
                        style = Stroke(width = cellSize * MARKER_STROKE_FRACTION),
                    )
                }
            }

            for ((pt, color) in snapshot.stones) {
                val center = pointToOffset(pt, gridInset, cellSize)
                val isLast = pt == snapshot.lastMove
                val radius = cellSize * STONE_RADIUS_FRACTION * if (isLast) lastMoveScale else 1f
                drawGoStone(center, radius, color, boardColors)
                if (showMoveNumbers) {
                    val moveNum = snapshot.moveNumbers[pt]
                    if (moveNum != null) {
                        drawMoveNumber(center, radius, moveNum, color, boardColors)
                    }
                } else if (isLast) {
                    drawCircle(
                        color = if (color == StoneColor.BLACK) boardColors.whiteStone else boardColors.blackStone,
                        radius = radius * LAST_MOVE_RING_FRACTION,
                        center = center,
                        style = Stroke(width = radius * LAST_MOVE_STROKE_FRACTION),
                    )
                }
            }

            for (marker in snapshot.markers) {
                val hasStone = marker.point in snapshot.stones
                drawGoMarker(marker, gridInset, cellSize, hasStone, accentColor, dangerColor)
            }
        }
    }
}

@Composable
private fun AnimatedSvgFramesSection(
    visual: DictionaryVisual.SvgFrames,
    languageTag: String,
    autoPlay: Boolean,
) {
    if (visual.frames.isEmpty()) return
    var frameIndex by remember(visual) { mutableIntStateOf(0) }
    var isPlaying by remember(visual, autoPlay) { mutableStateOf(autoPlay && visual.frames.size > 1) }
    val safeIndex = frameIndex.coerceIn(0, visual.frames.lastIndex)
    val frame = visual.frames[safeIndex]
    val aspect = (visual.width.toFloat() / visual.height.coerceAtLeast(1).toFloat()).coerceIn(0.65f, 1.8f)

    LaunchedEffect(visual, isPlaying, safeIndex) {
        if (!isPlaying || visual.frames.size <= 1) return@LaunchedEffect
        val waitMs =
            if (safeIndex == visual.frames.lastIndex) {
                maxOf(frame.durationMs.toLong(), END_HOLD_MS)
            } else {
                frame.durationMs.toLong().coerceAtLeast(MIN_FRAME_MS)
            }
        delay(waitMs)
        frameIndex = (safeIndex + 1) % visual.frames.size
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SvgFrameCanvas(
            svgMarkup = frame.svg,
            fallbackWidth = visual.width,
            fallbackHeight = visual.height,
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = SVG_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .clip(RoundedCornerShape(10.dp)),
        )

        frame.note?.resolve(languageTag)?.let { noteText ->
            Text(
                text = noteText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (visual.frames.size > 1) {
            SvgPlaybackControls(
                currentStep = safeIndex + 1,
                totalSteps = visual.frames.size,
                isPlaying = isPlaying,
                onTogglePlay = { isPlaying = !isPlaying },
                onPrevious = {
                    isPlaying = false
                    frameIndex = (safeIndex - 1).coerceAtLeast(0)
                },
                onNext = {
                    isPlaying = false
                    frameIndex = (safeIndex + 1).coerceAtMost(visual.frames.lastIndex)
                },
                onReplay = {
                    frameIndex = 0
                    isPlaying = true
                },
            )
        }
    }
}

@Composable
private fun SvgPlaybackControls(
    currentStep: Int,
    totalSteps: Int,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReplay: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onPrevious,
                enabled = currentStep > 1,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Lucide.SkipBack,
                    contentDescription = stringResource(UiR.string.dictionary_previous_step),
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(
                    imageVector = if (isPlaying) Lucide.Pause else Lucide.Play,
                    contentDescription =
                        if (isPlaying) {
                            stringResource(UiR.string.dictionary_pause_animation)
                        } else {
                            stringResource(UiR.string.dictionary_play_animation)
                        },
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onNext,
                enabled = currentStep < totalSteps,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Lucide.SkipForward,
                    contentDescription = stringResource(UiR.string.dictionary_next_step),
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onReplay,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Lucide.RefreshCw,
                    contentDescription = stringResource(UiR.string.dictionary_replay_animation),
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Text(
            text = "$currentStep / $totalSteps",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class GoBoardColors(
    val boardLight: Color,
    val boardDark: Color,
    val gridLine: Color,
    val blackStone: Color,
    val blackHighlight: Color,
    val whiteStone: Color,
    val whiteShade: Color,
    val shadow: Color,
)

private fun resolveBoardColors(isDark: Boolean): GoBoardColors =
    if (isDark) {
        GoBoardColors(
            boardLight = Color(0xFF4B4338),
            boardDark = Color(0xFF3E372E),
            gridLine = Color(0xFFCBBBA4).copy(alpha = 0.45f),
            blackStone = Color(0xFF1D1B18),
            blackHighlight = Color(0xFF4A453F),
            whiteStone = Color(0xFFEAE3D6),
            whiteShade = Color(0xFFC4B9A6),
            shadow = Color.Black.copy(alpha = 0.45f),
        )
    } else {
        GoBoardColors(
            boardLight = Color(0xFFE0C89F),
            boardDark = Color(0xFFCDB080),
            gridLine = Color(0xFF4A3F32).copy(alpha = 0.62f),
            blackStone = Color(0xFF282420),
            blackHighlight = Color(0xFF565049),
            whiteStone = Color(0xFFF8F4EC),
            whiteShade = Color(0xFFD5CAB8),
            shadow = Color(0xFF2C231A).copy(alpha = 0.28f),
        )
    }

private fun DrawScope.drawBoardSurface(colors: GoBoardColors) {
    drawRoundRect(
        brush =
            Brush.linearGradient(
                colors = listOf(colors.boardLight, colors.boardDark),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        size = size,
        cornerRadius = CornerRadius(BOARD_CORNER_PX, BOARD_CORNER_PX),
    )
}

private fun DrawScope.drawGridAndStars(
    boardSize: Int,
    inset: Float,
    cellSize: Float,
    colors: GoBoardColors,
) {
    val end = inset + cellSize * (boardSize - 1)
    val strokeWidth = (cellSize * GRID_LINE_FRACTION).coerceAtLeast(1.2f)
    for (i in 0 until boardSize) {
        val pos = inset + cellSize * i
        drawLine(colors.gridLine, Offset(inset, pos), Offset(end, pos), strokeWidth)
        drawLine(colors.gridLine, Offset(pos, inset), Offset(pos, end), strokeWidth)
    }
    val stars =
        when (boardSize) {
            5 -> listOf(GoPoint(2, 2))
            7 -> listOf(GoPoint(3, 3))
            9 -> listOf(GoPoint(2, 2), GoPoint(6, 2), GoPoint(4, 4), GoPoint(2, 6), GoPoint(6, 6))
            13 -> listOf(GoPoint(3, 3), GoPoint(9, 3), GoPoint(6, 6), GoPoint(3, 9), GoPoint(9, 9))
            19 ->
                listOf(
                    GoPoint(3, 3),
                    GoPoint(9, 3),
                    GoPoint(15, 3),
                    GoPoint(3, 9),
                    GoPoint(9, 9),
                    GoPoint(15, 9),
                    GoPoint(3, 15),
                    GoPoint(9, 15),
                    GoPoint(15, 15),
                )
            else -> emptyList()
        }
    for (star in stars) {
        drawCircle(
            color = colors.gridLine,
            radius = cellSize * STAR_RADIUS_FRACTION,
            center = pointToOffset(star, inset, cellSize),
        )
    }
}

private fun DrawScope.drawGoStone(
    center: Offset,
    radius: Float,
    color: StoneColor,
    colors: GoBoardColors,
) {
    drawCircle(
        color = colors.shadow,
        radius = radius * STONE_SHADOW_SCALE,
        center = Offset(center.x + radius * STONE_SHADOW_OFFSET_X, center.y + radius * STONE_SHADOW_OFFSET_Y),
    )
    val highlightCenter = Offset(center.x - radius * STONE_LIGHT_OFFSET, center.y - radius * STONE_LIGHT_OFFSET)
    val brush =
        if (color == StoneColor.BLACK) {
            Brush.radialGradient(
                colors = listOf(colors.blackHighlight, colors.blackStone),
                center = highlightCenter,
                radius = radius * STONE_GRADIENT_RADIUS,
            )
        } else {
            Brush.radialGradient(
                colors = listOf(colors.whiteStone, colors.whiteShade),
                center = highlightCenter,
                radius = radius * STONE_GRADIENT_RADIUS,
            )
        }
    drawCircle(brush = brush, radius = radius, center = center)
}

private fun DrawScope.drawMoveNumber(
    center: Offset,
    radius: Float,
    moveNum: Int,
    color: StoneColor,
    colors: GoBoardColors,
) {
    val ink = if (color == StoneColor.BLACK) colors.whiteStone else colors.blackStone
    val argb =
        android.graphics.Color.argb(
            (ink.alpha * 255).toInt(),
            (ink.red * 255).toInt(),
            (ink.green * 255).toInt(),
            (ink.blue * 255).toInt(),
        )
    drawIntoCanvas { canvas ->
        val paint =
            android.graphics.Paint().apply {
                this.color = argb
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = radius * MOVE_TEXT_SIZE_FACTOR
                isAntiAlias = true
                isFakeBoldText = true
            }
        val baseline = center.y - (paint.descent() + paint.ascent()) / 2f
        canvas.nativeCanvas.drawText(moveNum.toString(), center.x, baseline, paint)
    }
}

private fun DrawScope.drawGoMarker(
    marker: GoMarker,
    inset: Float,
    cellSize: Float,
    hasStone: Boolean,
    accent: Color,
    danger: Color,
) {
    val center = pointToOffset(marker.point, inset, cellSize)
    val stroke = cellSize * MARKER_STROKE_FRACTION
    when (marker.type) {
        GoMarkerType.LIBERTY -> {
            drawCircle(
                color = accent.copy(alpha = LIBERTY_ALPHA),
                radius = cellSize * LIBERTY_DOT_FRACTION,
                center = center,
            )
        }
        GoMarkerType.DANGER -> {
            drawCircle(
                color = danger.copy(alpha = DANGER_FILL_ALPHA),
                radius = cellSize * MARKER_RADIUS_FRACTION,
                center = center,
            )
            drawCircle(
                color = danger,
                radius = cellSize * MARKER_RADIUS_FRACTION,
                center = center,
                style = Stroke(width = stroke),
            )
        }
        GoMarkerType.FORBIDDEN_KO -> {
            val d = cellSize * KO_CROSS_FRACTION
            drawLine(danger, Offset(center.x - d, center.y - d), Offset(center.x + d, center.y + d), stroke * 1.4f)
            drawLine(danger, Offset(center.x + d, center.y - d), Offset(center.x - d, center.y + d), stroke * 1.4f)
        }
        GoMarkerType.CIRCLE -> {
            drawCircle(
                color = if (hasStone) accent else accent.copy(alpha = 0.85f),
                radius = cellSize * MARKER_RADIUS_FRACTION,
                center = center,
                style = Stroke(width = stroke),
            )
        }
        GoMarkerType.TRIANGLE -> {
            val r = cellSize * MARKER_RADIUS_FRACTION
            val path =
                Path().apply {
                    moveTo(center.x, center.y - r)
                    lineTo(center.x - r * TRIANGLE_HALF_WIDTH, center.y + r * TRIANGLE_BASE_Y)
                    lineTo(center.x + r * TRIANGLE_HALF_WIDTH, center.y + r * TRIANGLE_BASE_Y)
                    close()
                }
            drawPath(path = path, color = danger, style = Stroke(width = stroke))
        }
    }
}

private fun pointToOffset(
    point: GoPoint,
    inset: Float,
    cellSize: Float,
): Offset = Offset(inset + point.x * cellSize, inset + point.y * cellSize)

private const val STEP_DELAY_MS = 1250L
private const val END_HOLD_MS = 2200L
private const val CAPTURE_FADE_MS = 550
private const val MIN_FRAME_MS = 300L
private const val GRID_PADDING_FRACTION = 0.11f
private const val GRID_LINE_FRACTION = 0.032f
private val ZH_CATEGORIES =
    mapOf(
        "Basics" to "基础",
        "Endgame" to "官子",
        "Life & Death" to "死活",
        "Opening & Strategy" to "布局与战略",
        "Opening (Fuseki)" to "布局",
        "Rules & Scoring" to "规则与胜负",
        "Rules & Tactics" to "规则与战术",
        "Shapes & Moves" to "棋形与手筋",
        "Strategy & Commentary" to "战略与解说",
        "Tactics" to "战术",
    )

private fun localizedCategory(
    category: String,
    languageTag: String,
): String =
    if (languageTag.startsWith("zh", ignoreCase = true)) {
        ZH_CATEGORIES[category] ?: category
    } else {
        category
    }

private const val STAR_RADIUS_FRACTION = 0.075f
private const val STONE_RADIUS_FRACTION = 0.44f
private const val STONE_SHADOW_SCALE = 1.02f
private const val STONE_SHADOW_OFFSET_X = 0.07f
private const val STONE_SHADOW_OFFSET_Y = 0.11f
private const val STONE_LIGHT_OFFSET = 0.30f
private const val STONE_GRADIENT_RADIUS = 1.35f
private const val LAST_MOVE_RING_FRACTION = 0.44f
private const val LAST_MOVE_STROKE_FRACTION = 0.14f
private const val MOVE_TEXT_SIZE_FACTOR = 0.92f
private const val LIBERTY_DOT_FRACTION = 0.13f
private const val LIBERTY_ALPHA = 0.85f
private const val DANGER_FILL_ALPHA = 0.18f
private const val MARKER_RADIUS_FRACTION = 0.24f
private const val MARKER_STROKE_FRACTION = 0.055f
private const val KO_CROSS_FRACTION = 0.18f
private const val TRIANGLE_HALF_WIDTH = 0.92f
private const val TRIANGLE_BASE_Y = 0.72f
private const val CAPTURE_RING_ALPHA = 0.65f
private const val CAPTURE_RING_SCALE = 1.1f
private const val STONE_DROP_START_SCALE = 0.62f
private const val MIN_VISIBLE_ALPHA = 0.02f
private const val BOARD_CORNER_PX = 18f

private const val BOARD_MAX_WIDTH_DP = 260
private const val SVG_MAX_WIDTH_DP = 280
