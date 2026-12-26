package com.linleon.reader.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.QuietThemePreset
import com.linleon.reader.core.ui.theme.localizedName
import com.linleon.reader.core.ui.theme.localizedSubtitle
import kotlin.math.abs
import com.linleon.reader.core.ui.R as UiR

/** Dedicated illustration ID for the 8th "Current Custom" card in Theme Studio. */
const val CUSTOM_CURRENT_ILLUSTRATION_ID = "custom-current"

/** Selectable abstract geometric artwork option for user-saved custom themes. */
data class QuietThemeArtworkOption(
    val id: String,
    val labelRes: Int,
)

/** Curated gallery of abstract shape artworks distinct from the 7 built-in preset scenes. */
val QuietThemeArtworkOptions: List<QuietThemeArtworkOption> =
    listOf(
        QuietThemeArtworkOption("abstract-bauhaus", UiR.string.theme_artwork_bauhaus),
        QuietThemeArtworkOption("abstract-ripples", UiR.string.theme_artwork_ripples),
        QuietThemeArtworkOption("abstract-prism", UiR.string.theme_artwork_prism),
        QuietThemeArtworkOption("abstract-waves", UiR.string.theme_artwork_waves),
        QuietThemeArtworkOption("abstract-orbits", UiR.string.theme_artwork_orbits),
        QuietThemeArtworkOption("abstract-pebbles", UiR.string.theme_artwork_pebbles),
        QuietThemeArtworkOption("abstract-tiles", UiR.string.theme_artwork_tiles),
        QuietThemeArtworkOption("abstract-rays", UiR.string.theme_artwork_rays),
    )

/**
 * Visual theme card shared between the Settings Theme Studio and the Reader Theme drawer.
 * Displays a parametric vector illustration tinted by the theme's paper, accent, and ink colors,
 * a 3-dot palette pill, and the theme title + subtitle.
 */
@Composable
fun QuietAmbientThemeCard(
    preset: QuietThemePreset,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bgHex: String = preset.backgroundHex,
    accentHex: String = preset.accentHex,
    inkHex: String = preset.textHex,
    illustrationHeight: Dp = 68.dp,
) {
    QuietAmbientThemeCard(
        title = preset.localizedName(),
        subtitle = preset.localizedSubtitle(),
        illustrationId = preset.id,
        bgHex = bgHex,
        accentHex = accentHex,
        inkHex = inkHex,
        selected = selected,
        chrome = chrome,
        onClick = onClick,
        modifier = modifier,
        illustrationHeight = illustrationHeight,
    )
}

@Composable
fun QuietAmbientThemeCard(
    title: String,
    subtitle: String,
    illustrationId: String,
    bgHex: String,
    accentHex: String,
    inkHex: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    illustrationHeight: Dp = 68.dp,
) {
    val shape = RoundedCornerShape(16.dp)
    val bgColor = QuietReaderPalettes.parseHexColor(bgHex)
    val accentColor = QuietReaderPalettes.parseHexColor(accentHex)
    val inkColor = QuietReaderPalettes.parseHexColor(inkHex)

    Surface(
        modifier = modifier.clip(shape).clickable(onClick = onClick),
        shape = shape,
        color = chrome.card,
        border =
            BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) chrome.accent else chrome.borderSubtle,
            ),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(illustrationHeight)
                        .clip(RoundedCornerShape(11.dp))
                        .background(bgColor),
            ) {
                QuietAmbientIllustrationCanvas(
                    illustrationId = illustrationId,
                    bgColor = bgColor,
                    accentColor = accentColor,
                    inkColor = inkColor,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.24f))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(bgColor, accentColor, inkColor).forEach { dot ->
                        Box(
                            modifier =
                                Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dot)
                                    .border(0.75.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Parametric vector artwork for built-in and user-customized themes.
 * Uses only the theme's own [bgColor], [accentColor], and [inkColor] so custom palettes
 * automatically produce cohesive miniature editorial scenes.
 */
@Composable
fun QuietAmbientIllustrationCanvas(
    illustrationId: String,
    bgColor: Color,
    accentColor: Color,
    inkColor: Color,
    modifier: Modifier = Modifier,
) {
    val isDarkPaper = QuietReaderPalettes.relativeLuminance(bgColor) < DARK_PAPER_LUMA_THRESHOLD
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (illustrationId) {
            "oat-ebony" -> {
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.12f),
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.82f),
                    cornerRadius = CornerRadius(10f, 10f),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.32f),
                    radius = h * 0.22f,
                    center = Offset(w * 0.74f, h * 0.30f),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.65f),
                    topLeft = Offset(w * 0.19f, h * 0.34f),
                    size = Size(w * 0.09f, h * 0.66f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.45f),
                    topLeft = Offset(w * 0.31f, h * 0.26f),
                    size = Size(w * 0.10f, h * 0.74f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.28f),
                    topLeft = Offset(w * 0.44f, h * 0.40f),
                    size = Size(w * 0.08f, h * 0.60f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
            "mist-blue" -> {
                // Soft rising morning sun + layered mist bands over quiet ridges
                drawCircle(
                    color = Color.White.copy(alpha = if (isDarkPaper) 0.18f else 0.46f),
                    radius = h * 0.24f,
                    center = Offset(w * 0.28f, h * 0.32f),
                )
                val farRidge =
                    Path().apply {
                        moveTo(0f, h * 0.64f)
                        quadraticTo(w * 0.30f, h * 0.38f, w * 0.62f, h * 0.60f)
                        quadraticTo(w * 0.84f, h * 0.74f, w, h * 0.56f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(farRidge, color = accentColor.copy(alpha = 0.44f))
                drawRoundRect(
                    color = bgColor.copy(alpha = 0.45f),
                    topLeft = Offset(w * 0.10f, h * 0.62f),
                    size = Size(w * 0.52f, h * 0.08f),
                    cornerRadius = CornerRadius(h * 0.04f, h * 0.04f),
                )
                val nearRidge =
                    Path().apply {
                        moveTo(0f, h * 0.84f)
                        quadraticTo(w * 0.44f, h * 0.60f, w, h * 0.82f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(nearRidge, color = inkColor.copy(alpha = 0.30f))
            }
            "old-paper" -> {
                // Archival open folio with subtle ruled lines and a vertical bookmark ribbon
                val sheetLeft = w * 0.14f
                val sheetTop = h * 0.16f
                val sheetW = w * 0.72f
                val sheetH = h * 0.84f
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.10f),
                    topLeft = Offset(sheetLeft, sheetTop),
                    size = Size(sheetW, sheetH),
                    cornerRadius = CornerRadius(8f, 8f),
                )
                // Center spine fold
                drawLine(
                    color = inkColor.copy(alpha = 0.22f),
                    start = Offset(w * 0.50f, sheetTop + h * 0.06f),
                    end = Offset(w * 0.50f, h),
                    strokeWidth = 1.4f,
                )
                // Subtle typographic lines on left & right pages
                val lineStroke = 1.6f
                listOf(0.34f, 0.48f, 0.62f).forEachIndexed { idx, yFrac ->
                    val leftEnd = if (idx == 2) 0.40f else 0.44f
                    drawLine(
                        color = inkColor.copy(alpha = 0.26f),
                        start = Offset(w * 0.21f, h * yFrac),
                        end = Offset(w * leftEnd, h * yFrac),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round,
                    )
                    val rightEnd = if (idx == 2) 0.72f else 0.79f
                    drawLine(
                        color = inkColor.copy(alpha = 0.22f),
                        start = Offset(w * 0.56f, h * yFrac),
                        end = Offset(w * rightEnd, h * yFrac),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round,
                    )
                }
                // Bookmark ribbon
                val ribbon =
                    Path().apply {
                        moveTo(w * 0.68f, sheetTop)
                        lineTo(w * 0.76f, sheetTop)
                        lineTo(w * 0.76f, h * 0.52f)
                        lineTo(w * 0.72f, h * 0.44f)
                        lineTo(w * 0.68f, h * 0.52f)
                        close()
                    }
                drawPath(ribbon, color = accentColor.copy(alpha = 0.78f))
            }
            "warm-night" -> {
                drawCircle(
                    color = accentColor.copy(alpha = 0.18f),
                    radius = h * 0.56f,
                    center = Offset(w * 0.28f, h * 0.36f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f),
                    radius = h * 0.32f,
                    center = Offset(w * 0.28f, h * 0.36f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.72f),
                    radius = h * 0.13f,
                    center = Offset(w * 0.28f, h * 0.36f),
                )
                val deskHill =
                    Path().apply {
                        moveTo(0f, h * 0.78f)
                        quadraticTo(w * 0.44f, h * 0.60f, w, h * 0.80f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(deskHill, color = Color(0xFF171310).copy(alpha = 0.55f))
            }
            "ink-night" -> {
                drawCircle(
                    color = inkColor.copy(alpha = 0.85f),
                    radius = h * 0.17f,
                    center = Offset(w * 0.72f, h * 0.32f),
                )
                drawCircle(
                    color = bgColor,
                    radius = h * 0.15f,
                    center = Offset(w * 0.76f, h * 0.29f),
                )
                // Quiet starlight dots
                drawCircle(color = inkColor.copy(alpha = 0.50f), radius = 1.6f, center = Offset(w * 0.24f, h * 0.28f))
                drawCircle(color = inkColor.copy(alpha = 0.38f), radius = 1.3f, center = Offset(w * 0.42f, h * 0.20f))
                drawCircle(color = inkColor.copy(alpha = 0.34f), radius = 1.2f, center = Offset(w * 0.34f, h * 0.42f))
                val hill =
                    Path().apply {
                        moveTo(0f, h * 0.76f)
                        quadraticTo(w * 0.38f, h * 0.56f, w, h * 0.82f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(hill, color = Color.Black.copy(alpha = 0.28f))
            }
            "mist-pink" -> {
                // Rose Clay: terracotta desert arch + warm sun orb + layered clay dunes
                val archPath =
                    Path().apply {
                        moveTo(w * 0.18f, h)
                        lineTo(w * 0.18f, h * 0.44f)
                        quadraticTo(w * 0.18f, h * 0.16f, w * 0.40f, h * 0.16f)
                        quadraticTo(w * 0.62f, h * 0.16f, w * 0.62f, h * 0.44f)
                        lineTo(w * 0.62f, h)
                        close()
                    }
                drawPath(archPath, color = accentColor.copy(alpha = 0.42f))
                drawCircle(
                    color = inkColor.copy(alpha = 0.26f),
                    radius = h * 0.15f,
                    center = Offset(w * 0.40f, h * 0.38f),
                )
                val backDune =
                    Path().apply {
                        moveTo(0f, h * 0.74f)
                        quadraticTo(w * 0.36f, h * 0.52f, w * 0.76f, h * 0.72f)
                        quadraticTo(w * 0.90f, h * 0.78f, w, h * 0.68f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(backDune, color = accentColor.copy(alpha = 0.62f))
                val frontDune =
                    Path().apply {
                        moveTo(0f, h * 0.88f)
                        quadraticTo(w * 0.52f, h * 0.66f, w, h * 0.86f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(frontDune, color = inkColor.copy(alpha = 0.30f))
            }
            "sage-slate" -> {
                // Sage Paper: calm botanical sprig over gentle rolling hills
                val hill =
                    Path().apply {
                        moveTo(0f, h * 0.78f)
                        quadraticTo(w * 0.38f, h * 0.54f, w * 0.78f, h * 0.76f)
                        quadraticTo(w * 0.90f, h * 0.82f, w, h * 0.72f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(hill, color = accentColor.copy(alpha = 0.34f))
                // Curved botanical stem
                val stem =
                    Path().apply {
                        moveTo(w * 0.28f, h * 0.88f)
                        quadraticTo(w * 0.34f, h * 0.50f, w * 0.50f, h * 0.22f)
                    }
                drawPath(
                    stem,
                    color = inkColor.copy(alpha = 0.48f),
                    style = Stroke(width = 2.0f, cap = StrokeCap.Round),
                )
                // Alternating sage leaves along the stem
                val leafLeft1 =
                    Path().apply {
                        moveTo(w * 0.33f, h * 0.64f)
                        quadraticTo(w * 0.16f, h * 0.56f, w * 0.18f, h * 0.42f)
                        quadraticTo(w * 0.30f, h * 0.46f, w * 0.33f, h * 0.64f)
                        close()
                    }
                drawPath(leafLeft1, color = accentColor.copy(alpha = 0.72f))
                val leafRight1 =
                    Path().apply {
                        moveTo(w * 0.38f, h * 0.48f)
                        quadraticTo(w * 0.54f, h * 0.44f, w * 0.56f, h * 0.32f)
                        quadraticTo(w * 0.44f, h * 0.34f, w * 0.38f, h * 0.48f)
                        close()
                    }
                drawPath(leafRight1, color = inkColor.copy(alpha = 0.34f))
                val leafTop =
                    Path().apply {
                        moveTo(w * 0.46f, h * 0.30f)
                        quadraticTo(w * 0.44f, h * 0.14f, w * 0.56f, h * 0.14f)
                        quadraticTo(w * 0.56f, h * 0.26f, w * 0.46f, h * 0.30f)
                        close()
                    }
                drawPath(leafTop, color = accentColor.copy(alpha = 0.80f))
            }
            CUSTOM_CURRENT_ILLUSTRATION_ID -> {
                // Dedicated "Current Custom" studio atelier badge: asymmetric overlapping shapes + crisp lens
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.14f),
                    topLeft = Offset(w * 0.12f, h * 0.16f),
                    size = Size(w * 0.36f, h * 0.68f),
                    cornerRadius = CornerRadius(h * 0.14f, h * 0.14f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.58f),
                    radius = h * 0.30f,
                    center = Offset(w * 0.60f, h * 0.44f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.24f),
                    radius = h * 0.38f,
                    center = Offset(w * 0.60f, h * 0.44f),
                    style = Stroke(width = 1.5f),
                )
                val starDiamond =
                    Path().apply {
                        val cx = w * 0.38f
                        val cy = h * 0.50f
                        val rx = h * 0.24f
                        val ry = h * 0.24f
                        moveTo(cx, cy - ry)
                        quadraticTo(cx, cy, cx + rx, cy)
                        quadraticTo(cx, cy, cx, cy + ry)
                        quadraticTo(cx, cy, cx - rx, cy)
                        quadraticTo(cx, cy, cx, cy - ry)
                        close()
                    }
                drawPath(starDiamond, color = inkColor.copy(alpha = 0.56f))
                drawCircle(
                    color = accentColor.copy(alpha = 0.80f),
                    radius = h * 0.08f,
                    center = Offset(w * 0.22f, h * 0.72f),
                )
            }
            "abstract-bauhaus" -> {
                // Modernist Bauhaus: bold quarter-arc sweep, vertical monolith, and floating accent disc
                drawArc(
                    color = accentColor.copy(alpha = 0.52f),
                    startAngle = 270f,
                    sweepAngle = 90f,
                    useCenter = true,
                    topLeft = Offset(-w * 0.24f, h * 0.12f),
                    size = Size(w * 1.06f, h * 1.76f),
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.34f),
                    topLeft = Offset(w * 0.58f, h * 0.14f),
                    size = Size(w * 0.16f, h * 0.72f),
                    cornerRadius = CornerRadius(h * 0.08f, h * 0.08f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.78f),
                    radius = h * 0.18f,
                    center = Offset(w * 0.80f, h * 0.34f),
                )
                drawLine(
                    color = inkColor.copy(alpha = 0.24f),
                    start = Offset(w * 0.10f, h * 0.82f),
                    end = Offset(w * 0.90f, h * 0.82f),
                    strokeWidth = 2.0f,
                    cap = StrokeCap.Round,
                )
            }
            "abstract-ripples" -> {
                // Eccentric concentric ripples radiating from an off-center core
                val center = Offset(w * 0.36f, h * 0.52f)
                drawCircle(
                    color = accentColor.copy(alpha = 0.64f),
                    radius = h * 0.16f,
                    center = center,
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.44f),
                    radius = h * 0.32f,
                    center = center,
                    style = Stroke(width = 2.0f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.28f),
                    radius = h * 0.52f,
                    center = center,
                    style = Stroke(width = 1.6f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.24f),
                    radius = h * 0.76f,
                    center = center,
                    style = Stroke(width = 1.4f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.52f),
                    radius = h * 0.07f,
                    center = Offset(w * 0.74f, h * 0.34f),
                )
            }
            "abstract-prism" -> {
                // Folded geometric crystal / origami facets
                val leftFacet =
                    Path().apply {
                        moveTo(w * 0.12f, h * 0.86f)
                        lineTo(w * 0.38f, h * 0.16f)
                        lineTo(w * 0.58f, h * 0.86f)
                        close()
                    }
                val midFacet =
                    Path().apply {
                        moveTo(w * 0.34f, h * 0.86f)
                        lineTo(w * 0.62f, h * 0.22f)
                        lineTo(w * 0.88f, h * 0.86f)
                        close()
                    }
                val topShard =
                    Path().apply {
                        moveTo(w * 0.38f, h * 0.16f)
                        lineTo(w * 0.62f, h * 0.22f)
                        lineTo(w * 0.50f, h * 0.64f)
                        close()
                    }
                drawPath(leftFacet, color = accentColor.copy(alpha = 0.42f))
                drawPath(midFacet, color = inkColor.copy(alpha = 0.24f))
                drawPath(topShard, color = accentColor.copy(alpha = 0.68f))
                drawLine(
                    color = inkColor.copy(alpha = 0.38f),
                    start = Offset(w * 0.38f, h * 0.16f),
                    end = Offset(w * 0.50f, h * 0.64f),
                    strokeWidth = 1.5f,
                    cap = StrokeCap.Round,
                )
            }
            "abstract-waves" -> {
                // Stacked rhythmic geometric ribbon waves with clean negative space
                val wave1 =
                    Path().apply {
                        moveTo(0f, h * 0.30f)
                        cubicTo(w * 0.28f, h * 0.08f, w * 0.54f, h * 0.48f, w, h * 0.22f)
                        lineTo(w, h * 0.42f)
                        cubicTo(w * 0.54f, h * 0.68f, w * 0.28f, h * 0.28f, 0f, h * 0.50f)
                        close()
                    }
                val wave2 =
                    Path().apply {
                        moveTo(0f, h * 0.58f)
                        cubicTo(w * 0.32f, h * 0.38f, w * 0.60f, h * 0.78f, w, h * 0.52f)
                        lineTo(w, h * 0.72f)
                        cubicTo(w * 0.60f, h * 0.98f, w * 0.32f, h * 0.58f, 0f, h * 0.78f)
                        close()
                    }
                val wave3 =
                    Path().apply {
                        moveTo(0f, h * 0.84f)
                        quadraticTo(w * 0.46f, h * 0.68f, w, h * 0.88f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(wave1, color = accentColor.copy(alpha = 0.42f))
                drawPath(wave2, color = accentColor.copy(alpha = 0.68f))
                drawPath(wave3, color = inkColor.copy(alpha = 0.30f))
            }
            "abstract-orbits" -> {
                // Tilted elliptical orbital rings with minimalist planetary nodes
                val cx = w * 0.50f
                val cy = h * 0.50f
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f),
                    radius = h * 0.20f,
                    center = Offset(cx, cy),
                )
                rotate(degrees = -22f, pivot = Offset(cx, cy)) {
                    drawOval(
                        color = inkColor.copy(alpha = 0.30f),
                        topLeft = Offset(w * 0.12f, h * 0.26f),
                        size = Size(w * 0.76f, h * 0.48f),
                        style = Stroke(width = 1.6f),
                    )
                }
                rotate(degrees = 24f, pivot = Offset(cx, cy)) {
                    drawOval(
                        color = accentColor.copy(alpha = 0.52f),
                        topLeft = Offset(w * 0.16f, h * 0.22f),
                        size = Size(w * 0.68f, h * 0.56f),
                        style = Stroke(width = 1.8f),
                    )
                }
                drawCircle(
                    color = accentColor.copy(alpha = 0.86f),
                    radius = h * 0.09f,
                    center = Offset(w * 0.24f, h * 0.38f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.62f),
                    radius = h * 0.07f,
                    center = Offset(w * 0.78f, h * 0.60f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.45f),
                    radius = h * 0.05f,
                    center = Offset(w * 0.56f, h * 0.22f),
                )
            }
            "abstract-pebbles" -> {
                // Smooth organic stacked stone / capsule forms
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.22f),
                    topLeft = Offset(w * 0.14f, h * 0.56f),
                    size = Size(w * 0.56f, h * 0.30f),
                    cornerRadius = CornerRadius(h * 0.15f, h * 0.15f),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.58f),
                    topLeft = Offset(w * 0.30f, h * 0.32f),
                    size = Size(w * 0.46f, h * 0.28f),
                    cornerRadius = CornerRadius(h * 0.14f, h * 0.14f),
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.38f),
                    topLeft = Offset(w * 0.44f, h * 0.14f),
                    size = Size(w * 0.24f, h * 0.22f),
                    cornerRadius = CornerRadius(h * 0.11f, h * 0.11f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.78f),
                    radius = h * 0.11f,
                    center = Offset(w * 0.80f, h * 0.68f),
                )
            }
            "abstract-tiles" -> {
                // Swiss modernist asymmetric mosaic tile grid
                val gap = 4.dp.toPx()
                val padX = w * 0.12f
                val padY = h * 0.14f
                val innerW = w - padX * 2f
                val innerH = h - padY * 2f
                val col1W = innerW * 0.42f
                val col2W = innerW * 0.28f
                val col3W = innerW - col1W - col2W - gap * 2f
                val row1H = innerH * 0.52f
                val row2H = innerH - row1H - gap
                val r = CornerRadius(6f, 6f)

                drawRoundRect(
                    color = accentColor.copy(alpha = 0.60f),
                    topLeft = Offset(padX, padY),
                    size = Size(col1W, row1H),
                    cornerRadius = r,
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.18f),
                    topLeft = Offset(padX, padY + row1H + gap),
                    size = Size(col1W, row2H),
                    cornerRadius = r,
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.34f),
                    topLeft = Offset(padX + col1W + gap, padY),
                    size = Size(col2W, innerH),
                    cornerRadius = r,
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.32f),
                    topLeft = Offset(padX + col1W + col2W + gap * 2f, padY),
                    size = Size(col3W, row2H),
                    cornerRadius = r,
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.78f),
                    topLeft = Offset(padX + col1W + col2W + gap * 2f, padY + row2H + gap),
                    size = Size(col3W, row1H),
                    cornerRadius = r,
                )
            }
            "abstract-rays" -> {
                // Minimalist geometric fan / radial sunbeam wedges from bottom-left pivot
                val pivotSize = Size(w * 1.55f, h * 1.90f)
                val pivotTopLeft = Offset(-w * 0.65f, -h * 0.05f)
                drawArc(
                    color = accentColor.copy(alpha = 0.24f),
                    startAngle = 276f,
                    sweepAngle = 22f,
                    useCenter = true,
                    topLeft = pivotTopLeft,
                    size = pivotSize,
                )
                drawArc(
                    color = accentColor.copy(alpha = 0.56f),
                    startAngle = 304f,
                    sweepAngle = 22f,
                    useCenter = true,
                    topLeft = pivotTopLeft,
                    size = pivotSize,
                )
                drawArc(
                    color = inkColor.copy(alpha = 0.28f),
                    startAngle = 332f,
                    sweepAngle = 22f,
                    useCenter = true,
                    topLeft = pivotTopLeft,
                    size = pivotSize,
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.48f),
                    radius = h * 0.26f,
                    center = Offset(w * 0.12f, h * 0.90f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.80f),
                    radius = h * 0.12f,
                    center = Offset(w * 0.12f, h * 0.90f),
                )
            }
            else -> {
                // User-customized themes: parametric SVG-like artwork leveraging the user's custom colors
                val variant = abs(illustrationId.hashCode()) % CUSTOM_MOTIF_COUNT
                when (variant) {
                    0 -> {
                        // Open book silhouette + celestial sun (light) or crescent moon (dark)
                        if (isDarkPaper) {
                            drawCircle(
                                color = inkColor.copy(alpha = 0.72f),
                                radius = h * 0.15f,
                                center = Offset(w * 0.72f, h * 0.28f),
                            )
                            drawCircle(
                                color = bgColor,
                                radius = h * 0.13f,
                                center = Offset(w * 0.76f, h * 0.25f),
                            )
                            drawCircle(
                                color = accentColor.copy(alpha = 0.55f),
                                radius = 1.5f,
                                center = Offset(w * 0.26f, h * 0.26f),
                            )
                        } else {
                            drawCircle(
                                color = accentColor.copy(alpha = 0.32f),
                                radius = h * 0.24f,
                                center = Offset(w * 0.72f, h * 0.30f),
                            )
                            drawCircle(
                                color = accentColor.copy(alpha = 0.58f),
                                radius = h * 0.12f,
                                center = Offset(w * 0.72f, h * 0.30f),
                            )
                        }
                        val horizon =
                            Path().apply {
                                moveTo(0f, h * 0.76f)
                                quadraticTo(w * 0.48f, h * 0.58f, w, h * 0.78f)
                                lineTo(w, h)
                                lineTo(0f, h)
                                close()
                            }
                        drawPath(horizon, color = accentColor.copy(alpha = 0.28f))
                        // Open book spread
                        val leftPage =
                            Path().apply {
                                moveTo(w * 0.18f, h * 0.84f)
                                quadraticTo(w * 0.34f, h * 0.72f, w * 0.50f, h * 0.82f)
                                lineTo(w * 0.50f, h * 0.52f)
                                quadraticTo(w * 0.34f, h * 0.42f, w * 0.18f, h * 0.52f)
                                close()
                            }
                        val rightPage =
                            Path().apply {
                                moveTo(w * 0.50f, h * 0.82f)
                                quadraticTo(w * 0.66f, h * 0.72f, w * 0.82f, h * 0.84f)
                                lineTo(w * 0.82f, h * 0.52f)
                                quadraticTo(w * 0.66f, h * 0.42f, w * 0.50f, h * 0.52f)
                                close()
                            }
                        drawPath(leftPage, color = inkColor.copy(alpha = 0.22f))
                        drawPath(rightPage, color = inkColor.copy(alpha = 0.14f))
                        drawLine(
                            color = accentColor.copy(alpha = 0.85f),
                            start = Offset(w * 0.50f, h * 0.52f),
                            end = Offset(w * 0.50f, h * 0.86f),
                            strokeWidth = 2.2f,
                            cap = StrokeCap.Round,
                        )
                    }
                    1 -> {
                        // Reading nook arch window + geometric ink & paper layers
                        val arch =
                            Path().apply {
                                moveTo(w * 0.24f, h)
                                lineTo(w * 0.24f, h * 0.42f)
                                quadraticTo(w * 0.24f, h * 0.14f, w * 0.50f, h * 0.14f)
                                quadraticTo(w * 0.76f, h * 0.14f, w * 0.76f, h * 0.42f)
                                lineTo(w * 0.76f, h)
                                close()
                            }
                        drawPath(arch, color = inkColor.copy(alpha = 0.13f))
                        drawCircle(
                            color = accentColor.copy(alpha = 0.56f),
                            radius = h * 0.16f,
                            center = Offset(w * 0.50f, h * 0.40f),
                        )
                        val frontWave =
                            Path().apply {
                                moveTo(0f, h * 0.76f)
                                quadraticTo(w * 0.35f, h * 0.56f, w * 0.70f, h * 0.74f)
                                quadraticTo(w * 0.86f, h * 0.82f, w, h * 0.70f)
                                lineTo(w, h)
                                lineTo(0f, h)
                                close()
                            }
                        drawPath(frontWave, color = inkColor.copy(alpha = 0.28f))
                    }
                    else -> {
                        // Layered editorial hills + minimal ink sun & horizon ring
                        drawCircle(
                            color = accentColor.copy(alpha = 0.46f),
                            radius = h * 0.20f,
                            center = Offset(w * 0.32f, h * 0.34f),
                        )
                        drawCircle(
                            color = inkColor.copy(alpha = 0.24f),
                            radius = h * 0.28f,
                            center = Offset(w * 0.32f, h * 0.34f),
                            style = Stroke(width = 1.4f),
                        )
                        val backHill =
                            Path().apply {
                                moveTo(0f, h * 0.70f)
                                quadraticTo(w * 0.32f, h * 0.44f, w * 0.68f, h * 0.70f)
                                quadraticTo(w * 0.86f, h * 0.82f, w, h * 0.64f)
                                lineTo(w, h)
                                lineTo(0f, h)
                                close()
                            }
                        drawPath(backHill, color = accentColor.copy(alpha = 0.38f))
                        val frontHill =
                            Path().apply {
                                moveTo(0f, h * 0.86f)
                                quadraticTo(w * 0.46f, h * 0.62f, w, h * 0.84f)
                                lineTo(w, h)
                                lineTo(0f, h)
                                close()
                            }
                        drawPath(frontHill, color = inkColor.copy(alpha = 0.30f))
                    }
                }
            }
        }
    }
}

private const val DARK_PAPER_LUMA_THRESHOLD = 0.24
private const val CUSTOM_MOTIF_COUNT = 3
