package com.linleon.reader.feature.library

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.Book
import kotlin.math.abs
import kotlin.random.Random

/**
 * Generates and caches a small tileable linen cross-weave shader so every clothbound cover
 * renders woven texture in a single draw call with zero per-frame allocations.
 */
private object LinenTextureCache {
    private const val TILE_PX = 96

    @Volatile
    private var cachedLightShader: BitmapShader? = null

    @Volatile
    private var cachedDarkShader: BitmapShader? = null

    fun shaderFor(isDarkBg: Boolean): BitmapShader {
        val existing = if (isDarkBg) cachedDarkShader else cachedLightShader
        if (existing != null) return existing
        synchronized(this) {
            val recheck = if (isDarkBg) cachedDarkShader else cachedLightShader
            if (recheck != null) return recheck
            val bitmap = buildLinenTile(isDarkBg = isDarkBg)
            val shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            if (isDarkBg) cachedDarkShader = shader else cachedLightShader = shader
            return shader
        }
    }

    private fun buildLinenTile(isDarkBg: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(TILE_PX, TILE_PX, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(TILE_PX * TILE_PX)
        val rng = Random(seed = if (isDarkBg) 0x4C494E45 else 0x57454156)
        val highlightRgb = if (isDarkBg) 0x00FFFFFF else 0x00FFFDF8
        val maxAlpha = if (isDarkBg) 28 else 24

        for (y in 0 until TILE_PX) {
            val rowThread = y % 3
            val rowPulse = (y / 3) % 2
            for (x in 0 until TILE_PX) {
                val colThread = x % 3
                val colPulse = (x / 3) % 2
                val isOver = (rowPulse + colPulse) % 2 == 0
                val delta =
                    when {
                        rowThread == 0 && colThread == 0 -> -10
                        rowThread == 1 && colThread == 1 -> if (isOver) 15 else 9
                        rowThread == 1 -> if (isOver) 9 else -5
                        colThread == 1 -> if (isOver) -4 else 10
                        else -> -7
                    } + rng.nextInt(-5, 6)
                val alpha = (abs(delta) * 1.45f).toInt().coerceIn(0, maxAlpha)
                val rgb = if (delta >= 0) highlightRgb else 0
                pixels[y * TILE_PX + x] = (alpha shl 24) or rgb
            }
        }
        bitmap.setPixels(pixels, 0, TILE_PX, 0, 0, TILE_PX, TILE_PX)
        return bitmap
    }
}

/**
 * Refined, tactile clothbound literary hardcover for generated covers (no cover art, non-PDF).
 * Fills its parent container. When [compact] is true, smoothly crossfades from a centered serif
 * monogram to the full title and ornament across 72..100dp width (reversing identically on close).
 * When [compact] is false, always keeps a legible, wrapped title even on narrow covers.
 */
@Composable
internal fun ClothboundGeneratedCover(
    book: Book,
    bgColor: Color,
    fgColor: Color,
    compact: Boolean,
) {
    val isDarkBg = bgColor.luminance() < 0.45f
    val scrim = MaterialTheme.colorScheme.scrim
    val surface = MaterialTheme.colorScheme.surface
    val bindingBase = lerp(bgColor, scrim, if (isDarkBg) 0.28f else 0.18f)
    val bindingHighlight = lerp(bgColor, if (isDarkBg) fgColor else surface, if (isDarkBg) 0.12f else 0.26f)
    val bindingShadow = lerp(bgColor, scrim, if (isDarkBg) 0.56f else 0.34f)
    val grooveDark = lerp(bgColor, scrim, if (isDarkBg) 0.72f else 0.46f)
    val grooveLight = lerp(bgColor, if (isDarkBg) fgColor else surface, if (isDarkBg) 0.26f else 0.42f)
    val foilColor = lerp(fgColor, if (isDarkBg) surface else bgColor, if (isDarkBg) 0.08f else 0.12f)
    val topBevelHighlight = lerp(bgColor, if (isDarkBg) fgColor else surface, if (isDarkBg) 0.16f else 0.32f)
    val bottomBevelShadow = lerp(bgColor, scrim, if (isDarkBg) 0.48f else 0.28f)
    val linenShader = remember(isDarkBg) { LinenTextureCache.shaderFor(isDarkBg) }
    val weavePaint = remember(linenShader) { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = linenShader } }
    val motifVariant = remember(book.id.value) { abs(book.id.value.hashCode()) % 4 }
    val diamondPath = remember { Path() }
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(bgColor),
    ) {
        val coverWidthDp = maxWidth.value.coerceAtLeast(36f)
        val coverHeightDp = maxHeight.value.coerceAtLeast(48f)
        val spineFraction = if (compact) 0.14f else 0.105f
        val spineWidthDp = (coverWidthDp * spineFraction).coerceIn(if (compact) 5f else 10f, 34f).dp
        val fullTitleBlend =
            if (!compact) {
                1f
            } else {
                val t =
                    ((coverWidthDp - MONOGRAM_BLEND_START_DP) / (MONOGRAM_BLEND_END_DP - MONOGRAM_BLEND_START_DP))
                        .coerceIn(0f, 1f)
                t * t * (3f - 2f * t)
            }
        val showMonogram = compact && fullTitleBlend < 0.999f
        val showFullFace = !compact || fullTitleBlend > 0.001f
        val isMini = compact && coverWidthDp < MONOGRAM_BLEND_START_DP
        val isTightBoard = coverWidthDp < 96f || coverHeightDp < 116f

        val boardStartDp = spineWidthDp + (if (isMini) 4.dp else 10.dp)
        val boardEndDp = if (isMini) 4.dp else 10.dp
        val boardVertDp = if (isMini) 5.dp else 11.dp
        val spinePx = with(density) { spineWidthDp.toPx() }

        // Single Canvas pass: cloth sheen, cached linen cross-weave, bevels, binding wrap,
        // French-joint hinge groove, and double-rule foil inset frame with corner diamonds.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawRect(
                brush =
                    Brush.linearGradient(
                        0f to topBevelHighlight.copy(alpha = if (isDarkBg) 0.18f else 0.22f),
                        0.48f to Color.Transparent,
                        1f to bottomBevelShadow.copy(alpha = if (isDarkBg) 0.28f else 0.16f),
                        start = Offset.Zero,
                        end = Offset(w, h),
                    ),
            )
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, weavePaint)
            }

            // Pressed board bevel hairlines.
            val bevel = 1.dp.toPx()
            drawLine(
                color = topBevelHighlight.copy(alpha = 0.36f),
                start = Offset(0f, bevel * 0.5f),
                end = Offset(w, bevel * 0.5f),
                strokeWidth = bevel,
            )
            drawLine(
                color = bottomBevelShadow.copy(alpha = 0.38f),
                start = Offset(0f, h - bevel * 0.5f),
                end = Offset(w, h - bevel * 0.5f),
                strokeWidth = bevel,
            )
            drawLine(
                color = bottomBevelShadow.copy(alpha = 0.30f),
                start = Offset(w - bevel * 0.5f, 0f),
                end = Offset(w - bevel * 0.5f, h),
                strokeWidth = bevel,
            )

            // Rounded contrasting cloth binding strip.
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        0f to bindingShadow.copy(alpha = 0.74f),
                        0.28f to bindingHighlight.copy(alpha = 0.88f),
                        0.72f to bindingBase.copy(alpha = 0.94f),
                        1f to bindingShadow.copy(alpha = 0.82f),
                        startX = 0f,
                        endX = spinePx,
                    ),
                topLeft = Offset.Zero,
                size = Size(spinePx, h),
            )

            // True recessed hinge groove (dark channel + lit shoulder + ridge shadow).
            val grooveW = (if (isMini) 1.dp else 1.8.dp).toPx()
            drawRect(
                color = grooveDark.copy(alpha = 0.80f),
                topLeft = Offset(spinePx, 0f),
                size = Size(grooveW, h),
            )
            drawRect(
                color = grooveLight.copy(alpha = if (isDarkBg) 0.42f else 0.56f),
                topLeft = Offset(spinePx + grooveW, 0f),
                size = Size(grooveW * 0.85f, h),
            )
            val ridgeShadowStart = spinePx + grooveW * 1.85f
            val ridgeShadowW = (if (isMini) 4.dp else 10.dp).toPx()
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        colors =
                            listOf(
                                grooveDark.copy(alpha = if (isDarkBg) 0.24f else 0.14f),
                                Color.Transparent,
                            ),
                        startX = ridgeShadowStart,
                        endX = ridgeShadowStart + ridgeShadowW,
                    ),
                topLeft = Offset(ridgeShadowStart, 0f),
                size = Size(ridgeShadowW, h),
            )

            // Inset pressed/foil rules.
            val left = boardStartDp.toPx()
            val right = (w - boardEndDp.toPx()).coerceAtLeast(left + 4f)
            val top = boardVertDp.toPx()
            val bottom = (h - boardVertDp.toPx()).coerceAtLeast(top + 4f)
            val cornerR = (if (isMini) 1.5.dp else 2.5.dp).toPx()
            drawRoundRect(
                color = foilColor.copy(alpha = if (isMini) 0.24f else 0.30f),
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                cornerRadius = CornerRadius(cornerR, cornerR),
                style = Stroke(width = (if (isMini) 0.75.dp else 1.dp).toPx()),
            )

            if (!isMini && fullTitleBlend > 0.01f) {
                val inset = 3.5.dp.toPx()
                val inL = left + inset
                val inR = right - inset
                val inT = top + inset
                val inB = bottom - inset
                if (inR > inL + 8f && inB > inT + 8f) {
                    drawRoundRect(
                        color = foilColor.copy(alpha = 0.16f * fullTitleBlend),
                        topLeft = Offset(inL, inT),
                        size = Size(inR - inL, inB - inT),
                        cornerRadius = CornerRadius(cornerR * 0.6f, cornerR * 0.6f),
                        style = Stroke(width = 0.65.dp.toPx()),
                    )
                    val d = 2.4.dp.toPx()
                    val diamondColor = foilColor.copy(alpha = 0.24f * fullTitleBlend)
                    val halfD = d * 0.5f
                    drawDiamond(diamondPath, inL + halfD, inT + halfD, d, diamondColor)
                    drawDiamond(diamondPath, inR - halfD, inT + halfD, d, diamondColor)
                    drawDiamond(diamondPath, inL + halfD, inB - halfD, d, diamondColor)
                    drawDiamond(diamondPath, inR - halfD, inB - halfD, d, diamondColor)
                }
            }
        }

        val titleText = book.effectiveTitle
        val authorText = book.effectiveAuthor.trim()
        val showOrnament = !isTightBoard
        val showAuthor = !isTightBoard && authorText.isNotEmpty()
        val isCjk =
            remember(titleText) {
                titleText.any { it.code in 0x2E80..0x9FFF || it.code in 0x3040..0x30FF }
            }
        val pressShadow =
            remember(isDarkBg, scrim, surface, density) {
                val offsetPx = with(density) { 0.8.dp.toPx() }
                Shadow(
                    color = if (isDarkBg) scrim.copy(alpha = 0.55f) else surface.copy(alpha = 0.55f),
                    offset = Offset(0f, offsetPx),
                    blurRadius = offsetPx,
                )
            }

        val innerPadStart = boardStartDp + (if (isTightBoard) 3.dp else 7.dp)
        val innerPadEnd = boardEndDp + (if (isTightBoard) 3.dp else 7.dp)
        val innerPadVert = boardVertDp + (if (isTightBoard) 3.dp else 12.dp)

        if (showMonogram) {
            val glyph =
                remember(titleText, isCjk) {
                    val trimmed = titleText.trim()
                    when {
                        trimmed.isEmpty() -> "•"
                        isCjk -> trimmed.take(2)
                        else -> trimmed.take(1).uppercase()
                    }
                }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 1f - fullTitleBlend }
                        .padding(start = innerPadStart, end = innerPadEnd, top = innerPadVert, bottom = innerPadVert),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = glyph,
                    color = foilColor.copy(alpha = 0.90f),
                    style =
                        TextStyle(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = (coverWidthDp * 0.30f).coerceIn(11f, 22f).sp,
                            shadow = pressShadow,
                        ),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }

        if (showFullFace) {
            val lenFactor =
                when {
                    titleText.length <= 10 -> 1.0f
                    titleText.length <= 20 -> 0.88f
                    titleText.length <= 36 -> 0.76f
                    else -> 0.66f
                }
            val innerTextWidthDp = (coverWidthDp - innerPadStart.value - innerPadEnd.value).coerceAtLeast(24f)
            val longestWordLen =
                remember(titleText, isCjk) {
                    if (isCjk) {
                        1
                    } else {
                        titleText
                            .trim()
                            .split(WHITESPACE_REGEX)
                            .maxOfOrNull { it.length }
                            ?.coerceAtLeast(1) ?: 1
                    }
                }
            val baseTitleSizeSp = (coverWidthDp * 0.145f) * lenFactor
            val maxWordFitSp = if (isCjk) baseTitleSizeSp else innerTextWidthDp / (longestWordLen * 0.64f)
            val minSp = if (isTightBoard) 7.5f else 11f
            val titleSizeSp = minOf(baseTitleSizeSp, maxWordFitSp).coerceIn(minSp, 24f)
            val authorSizeSp = (coverWidthDp * 0.068f).coerceIn(9.5f, 13.5f)
            val ornamentWidthDp = (coverWidthDp * 0.38f).coerceIn(38f, 96f).dp

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fullTitleBlend }
                        .padding(start = innerPadStart, end = innerPadEnd, top = innerPadVert, bottom = innerPadVert),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (showOrnament) {
                    Box(
                        modifier =
                            Modifier
                                .width((coverWidthDp * 0.16f).coerceIn(18f, 44f).dp)
                                .height(1.dp)
                                .background(foilColor.copy(alpha = 0.38f)),
                    )
                    Spacer(Modifier.height((coverHeightDp * 0.045f).coerceIn(8f, 18f).dp))
                }

                Text(
                    text = titleText,
                    color = foilColor.copy(alpha = 0.96f),
                    style =
                        TextStyle(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = titleSizeSp.sp,
                            lineHeight = (titleSizeSp * 1.18f).sp,
                            letterSpacing = if (isCjk) 0.04.em else (-0.01).em,
                            shadow = pressShadow,
                        ),
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )

                if (showOrnament) {
                    Spacer(Modifier.height((coverHeightDp * 0.05f).coerceIn(10f, 20f).dp))
                    TypesetterOrnament(
                        variant = motifVariant,
                        color = foilColor.copy(alpha = 0.56f),
                        modifier = Modifier.size(width = ornamentWidthDp, height = 14.dp),
                    )
                }

                if (showAuthor) {
                    Spacer(Modifier.height((coverHeightDp * 0.04f).coerceIn(8f, 16f).dp))
                    Text(
                        text = authorText,
                        color = foilColor.copy(alpha = 0.78f),
                        style =
                            TextStyle(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Normal,
                                fontSize = authorSizeSp.sp,
                                lineHeight = (authorSizeSp * 1.25f).sp,
                                letterSpacing = 0.06.em,
                            ),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDiamond(
    path: Path,
    cx: Float,
    cy: Float,
    r: Float,
    color: Color,
) {
    path.reset()
    path.moveTo(cx, cy - r)
    path.lineTo(cx + r, cy)
    path.lineTo(cx, cy + r)
    path.lineTo(cx - r, cy)
    path.close()
    drawPath(path = path, color = color)
}

/** Four restrained pressed/foil typesetter motifs drawn cleanly in vector strokes. */
@Composable
private fun TypesetterOrnament(
    variant: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val motifPath = remember { Path() }
    val motifPathAlt = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val stroke = 0.9.dp.toPx()
        val gap = 7.dp.toPx()

        if (cx > gap + 4f) {
            drawLine(color.copy(alpha = 0.65f), Offset(0f, cy), Offset(cx - gap, cy), strokeWidth = stroke)
            drawLine(color.copy(alpha = 0.65f), Offset(cx + gap, cy), Offset(w, cy), strokeWidth = stroke)
        }

        val r = (h * 0.36f).coerceAtLeast(3.dp.toPx())
        when (variant % 4) {
            0 -> drawDiamond(motifPath, cx, cy, r, color)
            1 -> {
                motifPath.reset()
                motifPath.moveTo(cx, cy)
                motifPath.quadraticTo(cx - r * 0.9f, cy - r * 0.95f, cx - r * 1.45f, cy - r * 0.1f)
                motifPath.quadraticTo(cx - r * 0.8f, cy + r * 0.55f, cx, cy)
                motifPath.close()

                motifPathAlt.reset()
                motifPathAlt.moveTo(cx, cy)
                motifPathAlt.quadraticTo(cx + r * 0.9f, cy - r * 0.95f, cx + r * 1.45f, cy - r * 0.1f)
                motifPathAlt.quadraticTo(cx + r * 0.8f, cy + r * 0.55f, cx, cy)
                motifPathAlt.close()

                drawPath(motifPath, color = color, style = Stroke(width = stroke))
                drawPath(motifPathAlt, color = color, style = Stroke(width = stroke))
                drawCircle(color = color, radius = 1.4.dp.toPx(), center = Offset(cx, cy))
            }
            2 -> {
                val inner = r * 0.32f
                motifPath.reset()
                motifPath.moveTo(cx, cy - r)
                motifPath.lineTo(cx + inner, cy - inner)
                motifPath.lineTo(cx + r, cy)
                motifPath.lineTo(cx + inner, cy + inner)
                motifPath.lineTo(cx, cy + r)
                motifPath.lineTo(cx - inner, cy + inner)
                motifPath.lineTo(cx - r, cy)
                motifPath.lineTo(cx - inner, cy - inner)
                motifPath.close()
                drawPath(motifPath, color = color)
            }
            else -> {
                drawCircle(color = color, radius = r * 0.78f, center = Offset(cx, cy), style = Stroke(width = stroke))
                drawCircle(color = color, radius = r * 0.28f, center = Offset(cx, cy))
            }
        }
    }
}

private const val MONOGRAM_BLEND_START_DP = 72f
private const val MONOGRAM_BLEND_END_DP = 100f
private val WHITESPACE_REGEX = Regex("\\s+")
